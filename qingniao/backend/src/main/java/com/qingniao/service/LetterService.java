package com.qingniao.service;

import com.qingniao.engine.MemoryEngine;
import com.qingniao.engine.PiiMasker;
import com.qingniao.engine.RiskEngine;
import com.qingniao.entity.AppUser;
import com.qingniao.entity.CrisisCase;
import com.qingniao.entity.Letter;
import com.qingniao.entity.MemoryCard;
import com.qingniao.entity.Student;
import com.qingniao.mapper.*;
import com.qingniao.util.JsonUtil;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class LetterService {

    private static final Logger log = LoggerFactory.getLogger(LetterService.class);

    private final StudentMapper studentMapper;
    private final LetterMapper letterMapper;
    private final MemoryCardMapper memoryMapper;
    private final CrisisCaseMapper crisisMapper;
    private final PiiMasker piiMasker;
    private final RiskAssessService riskAssessService;
    private final MemoryEngine memoryEngine;
    private final PlatformTransactionManager txManager;

    public static final String DEFAULT_SOP = JsonUtil.write(List.of(
            Map.of("step", "确认值班督导师接管个案", "done", false),
            Map.of("step", "凭校方安全密钥定位学生身份与所在班级", "done", false),
            Map.of("step", "通知校方心理负责老师当面陪伴，确保学生不独处", "done", false),
            Map.of("step", "评估是否需要联系监护人", "done", false),
            Map.of("step", "必要时转介县域医教结合通道 / 12356 心理援助热线", "done", false),
            Map.of("step", "48小时内回访并记录处置结果", "done", false)));

    /** 来信入库：先事务外完成 AI 研判（避免长事务横跨外部 HTTP 请求），再短事务落库更新记忆棒 */
    public Map<String, Object> ingest(Long schoolId, String studentCode, String text, String imagePath) {
        return ingest(schoolId, studentCode, text, imagePath, null);
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> ingest(Long schoolId, String studentCode, String text, String imagePath, String manualLevel) {
        if (studentCode == null || studentCode.isBlank()) throw new IllegalArgumentException("请提供学生匿名编号");
        if (text == null || text.trim().length() < 5) throw new IllegalArgumentException("信件内容太短，请誊录完整后再投递");
        if (text.length() > 10000) throw new IllegalArgumentException("单封来信请控制在 10000 字以内");
        if (imagePath != null && !imagePath.startsWith("/uploads/postcards/")) imagePath = null;
        text = text.trim();
        Student student = studentMapper.findByCode(studentCode.trim());
        if (student == null || !student.getSchoolId().equals(schoolId)) {
            throw new IllegalArgumentException("匿名编号不存在或不属于本校：" + studentCode);
        }
        Map<String, Object> pii = piiMasker.mask(text);
        String masked = (String) pii.get("masked");
        // 外部大模型调用放在事务外执行，绝不占用数据库事务与连接
        Map<String, Object> risk = riskAssessService.assessWithManual(masked, manualLevel, "老师");
        String level = (String) risk.get("level");
        List<Map<String, Object>> evidence = new ArrayList<>((List<Map<String, Object>>) risk.get("evidence"));
        evidence.addAll((List<Map<String, Object>>) pii.get("hits"));

        Letter letter = new Letter();
        letter.setStudentId(student.getId());
        letter.setSchoolId(schoolId);
        letter.setContentRaw(text);
        letter.setContentMasked(masked);
        letter.setImagePath(imagePath);
        letter.setRiskLevel(level);
        letter.setRiskScore((Integer) risk.get("score"));
        letter.setRiskEvidence(JsonUtil.write(evidence));
        applyRouting(letter, level);

        new TransactionTemplate(txManager).execute(status -> {
            letterMapper.insert(letter);
            if (RiskEngine.RED.equals(level)) {
                createCrisisCase(letter, "RED");
            }
            refreshMemory(student);
            return null;
        });

        boolean safetyFloorHeld = Boolean.TRUE.equals(risk.get("safetyFloorHeld"));
        boolean manualApplied = Boolean.TRUE.equals(risk.get("manualApplied"));
        String baseMsg = switch (level) {
            case RiskEngine.RED -> "检测到紧急危机信号，已熔断志愿通道并直推持证督导师，请校方保持该生有人陪伴。";
            case RiskEngine.ORANGE -> "检测到高风险潜伏信号，已提交督导师复核，请校方心理负责老师留意温和关注。";
            case RiskEngine.YELLOW -> "孩子近期处于情绪低谷，已优先分配资深志愿者，建议班主任日常温和关注（无需特殊对待）。";
            default -> "来信已进入青鸟邮局接力池，预计72小时内回信。";
        };
        if (safetyFloorHeld) baseMsg = "【红线安全底线】老师指定的较低天气未采纳，系统检出危机红线，已保持雷暴熔断。 " + baseMsg;
        else if (manualApplied) baseMsg = "【老师人工指定】已按您选择的「" + weatherOf(level) + "」路由（系统初判为「" + risk.get("suggestedWeather") + "」）。" + baseMsg;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("letterId", letter.getId());
        result.put("imagePath", imagePath);
        result.put("riskLevel", level);
        result.put("riskScore", letter.getRiskScore());
        result.put("weather", weatherOf(level));
        result.put("evidence", evidence);
        result.put("piiMasked", !((List<?>) pii.get("hits")).isEmpty());
        result.put("crisis", RiskEngine.RED.equals(level));
        result.put("message", baseMsg);
        result.put("engine", risk.get("engine"));
        result.put("aiReason", risk.get("aiReason"));
        result.put("decidedBy", risk.get("decidedBy"));
        result.put("suggestedLevel", risk.get("suggestedLevel"));
        result.put("suggestedWeather", risk.get("suggestedWeather"));
        result.put("manualApplied", manualApplied);
        result.put("safetyFloorHeld", safetyFloorHeld);
        return result;
    }

    /** 投递前 AI 预检：只评估不落库，方便老师先看 AI 判断再决定是否手动指定 */
    public Map<String, Object> preview(String text) {
        if (text == null || text.trim().length() < 5) throw new IllegalArgumentException("请先输入至少 5 个字的信件内容再让 AI 研判");
        if (text.length() > 10000) throw new IllegalArgumentException("单封来信请控制在 10000 字以内");
        String masked = (String) piiMasker.mask(text.trim()).get("masked");
        Map<String, Object> r = riskAssessService.assessAuto(masked);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("riskLevel", r.get("level"));
        out.put("riskScore", r.get("score"));
        out.put("weather", weatherOf((String) r.get("level")));
        out.put("evidence", r.get("evidence"));
        out.put("engine", r.get("engine"));
        out.put("aiReason", r.get("aiReason"));
        out.put("aiUsed", r.get("aiUsed"));
        return out;
    }

    /** 人工调整已入库信件的天气并重新路由（老师限本校、危机/复核中不可降级绕过；督导可复核改判并留痕） */
    @Transactional
    public Map<String, Object> adjustRiskLevel(Long letterId, String newLevel, String reason, AppUser operator) {
        return adjustRiskLevelInternal(letterId, newLevel, reason, operator, null);
    }

    /** 督导橙灯复核入口：仅处理仍处于 WAIT_REVIEW 的信件，乐观锁防并发重复复核 */
    @Transactional
    public Map<String, Object> reviewOrangeBySupervisor(Long letterId, boolean escalate, AppUser supervisor) {
        String reason = escalate ? "橙灯复核升级为危机个案" : "橙灯复核放行进入资深接力池";
        return adjustRiskLevelInternal(letterId, escalate ? "RED" : "YELLOW", reason, supervisor, "WAIT_REVIEW");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> adjustRiskLevelInternal(Long letterId, String newLevel, String reason, AppUser operator, String expectedStatus) {
        String target = RiskAssessService.normalizeLevel(newLevel);
        String cleanReason = reason == null ? "" : reason.trim();
        if (cleanReason.length() > 100) throw new IllegalArgumentException("调整原因请控制在 100 字以内");
        Letter letter = letterMapper.findById(letterId);
        if (letter == null) throw new IllegalArgumentException("信件不存在");
        if (expectedStatus != null && !expectedStatus.equals(letter.getStatus())) {
            throw new IllegalStateException("信件不在待复核状态（可能已被其他督导处理）");
        }

        boolean isSchool = "SCHOOL".equals(operator.getRole());
        if (isSchool && !operator.getSchoolId().equals(letter.getSchoolId())) {
            throw new IllegalStateException("只能调整本校学生信件的天气");
        }
        String oldStatus = letter.getStatus();
        if ("DELIVERED".equals(oldStatus) || "CLOSED".equals(oldStatus)) {
            throw new IllegalStateException("这封信已完成回信或结案归档，天气档案已封存；如需跟进可让孩子再投一封新信");
        }
        String oldWeather = weatherOf(letter.getRiskLevel());
        String newWeather = weatherOf(target);
        CrisisCase activeCase = crisisMapper.findActiveByLetterId(letterId);

        if (!"RED".equals(target) && isSchool) {
            if ("CRISIS_HOLD".equals(oldStatus) || activeCase != null) {
                throw new IllegalStateException("这封信正处于危机干预流程中，为保障孩子安全，解除或调整须由持证督导师处理");
            }
            if ("WAIT_REVIEW".equals(oldStatus)) {
                throw new IllegalStateException("这封信正在督导复核中，不能直接降级绕过复核；如风险加重可升级为「雷暴预警」，或等待督导师复核");
            }
        }

        String targetStatus = switch (target) {
            case "RED" -> "CRISIS_HOLD";
            case "ORANGE" -> "WAIT_REVIEW";
            default -> "POOL";
        };
        int seniorOnly = "GREEN".equals(target) ? 0 : 1;
        int newScore = RiskAssessService.defaultScore(target);

        List<Map<String, Object>> ev = new ArrayList<>(JsonUtil.readList(letter.getRiskEvidence()));
        String roleLabel = isSchool ? "校方老师" : "督导师";
        StringBuilder note = new StringBuilder()
                .append(roleLabel).append(operator.getDisplayName())
                .append("将天气由「").append(oldWeather).append("」调整为「").append(newWeather).append("」");
        if (!cleanReason.isEmpty()) note.append("；原因：").append(cleanReason);
        if (!"RED".equals(target) && activeCase != null) {
            note.append("（已同步结案原危机个案并恢复双盲）");
        }
        ev.add(0, evidenceOf("人工调整天气", target, note.toString()));
        if (ev.size() > 30) ev = ev.subList(0, 30);

        String lockStatus = expectedStatus != null ? expectedStatus : oldStatus;
        int rows = letterMapper.updateRiskAndRoute(letterId, target, newScore, JsonUtil.write(ev),
                targetStatus, seniorOnly, lockStatus);
        if (rows == 0) throw new IllegalStateException("信件状态刚刚已被他人更新，请刷新后重试");

        Long auditCaseId = activeCase != null ? activeCase.getId() : null;
        if ("RED".equals(target)) {
            if (activeCase == null) {
                Letter refreshed = letterMapper.findById(letterId);
                auditCaseId = createCrisisCase(refreshed, "RED");
            }
        } else if (activeCase != null && !isSchool) {
            // 仅督导师可走到此分支：人工复核降级时同步结案危机个案并恢复双盲，避免留下孤儿个案
            activeCase.setStatus("RESOLVED");
            activeCase.setResolvedAt(LocalDateTime.now());
            activeCase.setIdentityRevealed(0);
            String cNote = (activeCase.getNotes() == null || activeCase.getNotes().isBlank() ? "" : activeCase.getNotes() + "；")
                    + "督导人工复核改判为「" + newWeather + "」结案" + (cleanReason.isEmpty() ? "" : "（" + cleanReason + "）");
            activeCase.setNotes(cNote.length() > 900 ? cNote.substring(0, 900) : cNote);
            crisisMapper.update(activeCase);
        }

        refreshMemory(studentMapper.findById(letter.getStudentId()));
        String auditDetail = roleLabel + operator.getDisplayName() + "将信件 #" + letterId + " 由「" + oldWeather + "」改为「" + newWeather + "」"
                + (cleanReason.isEmpty() ? "" : "：" + cleanReason);
        auditQuietly(auditCaseId == null ? 0L : auditCaseId, operator.getId(), "LEVEL_ADJUST",
                auditDetail.length() > 240 ? auditDetail.substring(0, 240) : auditDetail);

        String msg = switch (target) {
            case "RED" -> "已调整为「雷暴预警」：信件已熔断志愿者通道，直推持证督导师并进入危机个案";
            case "ORANGE" -> "已调整为「阵雨」：信件已送入督导「橙灯复核」队列";
            case "YELLOW" -> "已调整为「薄雾」：信件已优先进入资深志愿者接力池";
            default -> "已调整为「晴空」：信件已进入普通志愿者接力池";
        };
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("riskLevel", target);
        out.put("weather", newWeather);
        out.put("status", targetStatus);
        out.put("message", msg);
        return out;
    }

    private void applyRouting(Letter letter, String level) {
        switch (level) {
            case RiskEngine.RED -> {
                letter.setStatus("CRISIS_HOLD");
                letter.setSeniorOnly(1);
            }
            case RiskEngine.ORANGE -> {
                letter.setStatus("WAIT_REVIEW");
                letter.setSeniorOnly(1);
            }
            case RiskEngine.YELLOW -> {
                letter.setStatus("POOL");
                letter.setSeniorOnly(1);
            }
            default -> {
                letter.setStatus("POOL");
                letter.setSeniorOnly(0);
            }
        }
    }

    private Long createCrisisCase(Letter letter, String riskLevel) {
        CrisisCase c = new CrisisCase();
        c.setLetterId(letter.getId());
        c.setStudentId(letter.getStudentId());
        c.setRiskLevel(riskLevel);
        c.setStatus("OPEN");
        c.setSopProgress(DEFAULT_SOP);
        crisisMapper.insert(c);
        return c.getId();
    }

    private void auditQuietly(Long caseId, Long userId, String action, String detail) {
        try {
            crisisMapper.insertAudit(caseId, userId, action, detail);
        } catch (Exception e) {
            log.warn("写入人工调整天气审计日志失败: {}", e.getMessage());
        }
    }

    private static Map<String, Object> evidenceOf(String rule, String level, String sentence) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("rule", rule);
        m.put("level", level);
        m.put("sentence", sentence);
        return m;
    }

    public void refreshMemory(Student student) {
        List<Letter> letters = letterMapper.findByStudent(student.getId());
        Map<String, Object> mem = memoryEngine.build(student, letters);
        MemoryCard card = memoryMapper.findByStudent(student.getId());
        boolean isNew = card == null;
        if (isNew) card = new MemoryCard();
        card.setStudentId(student.getId());
        card.setWeather((String) mem.get("weather"));
        card.setSummaryText((String) mem.get("summaryText"));
        card.setKeyEvents(JsonUtil.write(mem.get("keyEvents")));
        card.setProtectiveFactors(JsonUtil.write(mem.get("protectiveFactors")));
        if (isNew) memoryMapper.insert(card); else memoryMapper.update(card);
    }

    public static String weatherOf(String level) {
        return switch (level == null ? "GREEN" : level) {
            case "RED" -> "雷暴预警";
            case "ORANGE" -> "阵雨";
            case "YELLOW" -> "薄雾";
            default -> "晴空";
        };
    }
}