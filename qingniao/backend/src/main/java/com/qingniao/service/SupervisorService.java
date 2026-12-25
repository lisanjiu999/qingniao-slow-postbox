package com.qingniao.service;

import com.qingniao.entity.*;
import com.qingniao.mapper.*;
import com.qingniao.util.JsonUtil;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SupervisorService {

    private static final Logger log = LoggerFactory.getLogger(SupervisorService.class);

    private final CrisisCaseMapper crisisMapper;
    private final LetterMapper letterMapper;
    private final ReplyMapper replyMapper;
    private final StudentMapper studentMapper;
    private final SchoolMapper schoolMapper;
    private final AppUserMapper userMapper;
    private final PracticeLogMapper practiceMapper;
    private final LetterService letterService;

    public Map<String, Object> dashboard() {
        List<Map<String, Object>> cases = crisisMapper.findAllDetailed();
        cases.forEach(c -> {
            c.put("sop", JsonUtil.readList((String) c.get("sopProgress")));
            c.put("evidence", JsonUtil.readList((String) c.get("riskEvidence")));
        });
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("cases", cases);
        result.put("waitReview", letterMapper.findWaitReview().stream().peek(l -> {
            // 橙灯列表无 weather 字段需求，补充一致字段便于复用徽章
            l.put("weather", LetterService.weatherOf((String) l.get("riskLevel")));
        }).toList());
        result.put("reviewable", letterMapper.findReviewable().stream().peek(l ->
                l.put("weather", LetterService.weatherOf((String) l.get("riskLevel")))).toList());
        result.put("stats", stats());
        return result;
    }

    public Map<String, Object> stats() {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("byLevel", letterMapper.countByLevel());
        s.put("byStatus", letterMapper.countByStatus());
        s.put("totalReplies", replyMapper.countAll());
        s.put("avgScore", Math.round(replyMapper.avgScore()));
        s.put("onePassRate", replyMapper.countAll() == 0 ? 0
                : Math.round(replyMapper.countOnePass() * 100.0 / replyMapper.countAll()));
        s.put("volunteers", userMapper.findByRole("VOLUNTEER").size());
        s.put("totalHours", practiceMapper.sumAllHours());
        return s;
    }

    @Transactional
    public void ack(Long caseId, AppUser supervisor) {
        CrisisCase c = requireCase(caseId);
        if ("RESOLVED".equals(c.getStatus())) {
            throw new IllegalStateException("个案已结案归档，不能重复接管");
        }
        if ("ACK".equals(c.getStatus())) return; // 幂等：重复点击不覆盖首次接管时间与责任人
        c.setStatus("ACK");
        c.setSupervisorId(supervisor.getId());
        c.setAckAt(LocalDateTime.now());
        crisisMapper.update(c);
        audit(caseId, supervisor.getId(), "ACK", "接管危机个案");
    }

    /** 保密例外：仅在督导接管处置中（ACK）可解除匿名；结案后自动恢复双盲，全程落库审计 */
    @Transactional
    public Map<String, Object> revealIdentity(Long caseId, AppUser supervisor) {
        CrisisCase c = requireCase(caseId);
        if (!"ACK".equals(c.getStatus())) {
            throw new IllegalStateException("保密例外仅适用于接管处置中的个案，结案后双盲保护不可解除");
        }
        c.setIdentityRevealed(1);
        crisisMapper.update(c);
        Student student = studentMapper.findById(c.getStudentId());
        School school = schoolMapper.findById(student.getSchoolId());
        audit(caseId, supervisor.getId(), "REVEAL", "凭保密例外解除匿名，查看真实姓名");
        log.info("[AUDIT] 危机个案 #{} 解除匿名：督导 {}({}) 于 {} 操作", caseId, supervisor.getDisplayName(), supervisor.getId(), LocalDateTime.now());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("localName", student.getLocalName());
        result.put("schoolName", school.getName());
        result.put("gradeBand", student.getGradeBand());
        result.put("auditNote", "本次解除已于 " + LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"))
                + " 记入审计日志，仅限本次危机处置使用；结案归档后自动恢复双盲。");
        return result;
    }

    @Transactional
    public void updateSop(Long caseId, int index, boolean done, AppUser supervisor) {
        CrisisCase c = requireCase(caseId);
        if (!"ACK".equals(c.getStatus())) {
            throw new IllegalStateException("请先接管个案后再勾选 SOP；已结案个案的 SOP 已锁定");
        }
        List<Map<String, Object>> sop = new java.util.ArrayList<>(JsonUtil.readList(c.getSopProgress()));
        if (index < 0 || index >= sop.size()) throw new IllegalArgumentException("SOP 步骤序号无效");
        sop.get(index).put("done", done);
        c.setSopProgress(JsonUtil.write(sop));
        crisisMapper.update(c);
    }

    @Transactional
    public void resolve(Long caseId, String notes, AppUser supervisor) {
        CrisisCase c = requireCase(caseId);
        if (!"ACK".equals(c.getStatus())) {
            throw new IllegalStateException("仅处于处置中（ACK）的个案可以结案归档");
        }
        if (notes == null || notes.isBlank()) throw new IllegalArgumentException("请填写处置结果记录后再结案");
        notes = notes.trim();
        if (notes.length() > 900) throw new IllegalArgumentException("处置记录请控制在 900 字以内");
        c.setStatus("RESOLVED");
        c.setResolvedAt(LocalDateTime.now());
        c.setNotes(notes);
        c.setIdentityRevealed(0); // 结案即恢复双盲
        crisisMapper.update(c);
        Letter letter = letterMapper.findById(c.getLetterId());
        if (letter != null) {
            letter.setStatus("CLOSED");
            letterMapper.updateFlow(letter);
            letterService.refreshMemory(studentMapper.findById(letter.getStudentId()));
        }
        audit(caseId, supervisor.getId(), "RESOLVE", "结案归档并恢复双盲保护");
        log.info("[AUDIT] 危机个案 #{} 结案恢复双盲：督导 {} 操作", caseId, supervisor.getDisplayName());
    }

    /** 橙灯复核：放行进入资深接力池（定为薄雾），或升级为雷暴危机个案；统一走天气改判与审计逻辑 */
    @Transactional
    public void reviewOrange(Long letterId, boolean escalate, AppUser supervisor) {
        letterService.reviewOrangeBySupervisor(letterId, escalate, supervisor);
    }

    public Map<String, Object> letterServiceAdjust(Long letterId, String level, String reason, AppUser supervisor) {
        return letterService.adjustRiskLevel(letterId, level, reason, supervisor);
    }

    public List<Map<String, Object>> sampling() {
        List<Map<String, Object>> list = replyMapper.findSampling();
        list.forEach(r -> r.put("annotations", JsonUtil.readList((String) r.get("aiAnnotations"))));
        return list;
    }

    @Transactional
    public void commentReply(Long replyId, String comment) {
        if (replyMapper.findById(replyId) == null) throw new IllegalArgumentException("抽检回信不存在");
        if (comment == null || comment.isBlank()) throw new IllegalArgumentException("抽检批注内容不能为空");
        comment = comment.trim();
        if (comment.length() > 500) throw new IllegalArgumentException("抽检批注请控制在 500 字以内");
        replyMapper.comment(replyId, comment);
    }

    private void audit(Long caseId, Long supervisorId, String action, String detail) {
        try {
            crisisMapper.insertAudit(caseId, supervisorId, action, detail);
        } catch (Exception e) {
            log.warn("写入危机审计日志失败 caseId={} action={}: {}", caseId, action, e.getMessage());
        }
    }

    private CrisisCase requireCase(Long caseId) {
        CrisisCase c = crisisMapper.findById(caseId);
        if (c == null) throw new IllegalArgumentException("个案不存在");
        return c;
    }
}
