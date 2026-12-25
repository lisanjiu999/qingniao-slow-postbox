package com.qingniao.service;

import com.qingniao.engine.CritiqueEngine;
import com.qingniao.entity.*;
import com.qingniao.mapper.*;
import com.qingniao.util.JsonUtil;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
@RequiredArgsConstructor
public class VolunteerService {

    public static final int SENIOR_THRESHOLD = 10;

    private final LetterMapper letterMapper;
    private final ReplyMapper replyMapper;
    private final StudentMapper studentMapper;
    private final MemoryCardMapper memoryMapper;
    private final AppUserMapper userMapper;
    private final PracticeLogMapper practiceMapper;
    private final CritiqueEngine critiqueEngine;
    private final LetterService letterService;

    public Map<String, Object> pool(AppUser user) {
        boolean senior = user.getLettersReplied() >= SENIOR_THRESHOLD;
        List<Map<String, Object>> pool = letterMapper.findPool().stream()
                .filter(l -> senior || !Integer.valueOf(1).equals(toInt(l.get("seniorOnly"))))
                .peek(l -> l.put("weather", LetterService.weatherOf((String) l.get("riskLevel"))))
                .toList();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("senior", senior);
        result.put("pool", pool);
        result.put("mine", letterMapper.findMyAssigned(user.getId()));
        return result;
    }

    @Transactional
    public void claim(Long letterId, AppUser user) {
        Letter letter = letterMapper.findById(letterId);
        if (letter == null) throw new IllegalArgumentException("信件不存在");
        boolean senior = user.getLettersReplied() >= SENIOR_THRESHOLD;
        if (letter.getSeniorOnly() != null && letter.getSeniorOnly() == 1 && !senior) {
            throw new IllegalStateException("这是一封需要更多经验守护的信（黄灯），累计回信满 " + SENIOR_THRESHOLD + " 封后可领取");
        }
        int rows = letterMapper.claimAtomic(letterId, user.getId(), senior);
        if (rows == 0) {
            throw new IllegalStateException("该信件已被其他接力伙伴领取或不在可领状态");
        }
    }

    public Map<String, Object> workspace(Long letterId, AppUser user) {
        Letter letter = letterMapper.findById(letterId);
        if (letter == null) throw new IllegalArgumentException("信件不存在");
        // 双盲隔离：志愿者只能打开分配给自己的、处于回信中的信件
        if (!"ASSIGNED".equals(letter.getStatus()) || !user.getId().equals(letter.getAssignedVolunteerId())) {
            throw new IllegalStateException("这封信不在你的回信任务中（可能已被领取、寄出或不属于你）");
        }
        Student student = studentMapper.findById(letter.getStudentId());
        MemoryCard memory = memoryMapper.findByStudent(student.getId());

        List<Map<String, Object>> history = new ArrayList<>();
        for (Letter past : letterMapper.findByStudent(student.getId())) {
            // 危机信件（含结案后的 CLOSED 危机信）不向志愿者展示原文，仅通过记忆交接棒提供必要背景
            if (past.getId().equals(letterId) || isCrisisLetter(past)) continue;
            Map<String, Object> h = new LinkedHashMap<>();
            h.put("letterId", past.getId());
            h.put("content", past.getContentMasked());
            h.put("imagePath", past.getImagePath());
            h.put("createdAt", past.getCreatedAt());
            Reply r = replyMapper.findByLetter(past.getId());
            h.put("reply", r == null ? null : r.getContent());
            h.put("replyImagePath", r == null ? null : r.getImagePath());
            history.add(h);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("letterId", letter.getId());
        result.put("content", letter.getContentMasked());
        result.put("imagePath", letter.getImagePath());
        result.put("createdAt", letter.getCreatedAt());
        result.put("riskLevel", letter.getRiskLevel());
        result.put("weather", LetterService.weatherOf(letter.getRiskLevel()));
        result.put("nickname", student.getNickname());
        result.put("anonymousCode", student.getAnonymousCode());
        result.put("gradeBand", student.getGradeBand());
        result.put("teamName", user.getTeamName());
        result.put("memory", memory == null ? null : Map.of(
                "weather", memory.getWeather(),
                "summaryText", memory.getSummaryText(),
                "keyEvents", JsonUtil.readStringList(memory.getKeyEvents()),
                "protectiveFactors", JsonUtil.readStringList(memory.getProtectiveFactors())));
        result.put("history", history);
        return result;
    }

    public static boolean isCrisisLetter(Letter l) {
        return "CRISIS_HOLD".equals(l.getStatus()) || "CLOSED".equals(l.getStatus()) || "RED".equals(l.getRiskLevel());
    }

    public Map<String, Object> review(String content) {
        return critiqueEngine.review(content == null ? "" : content);
    }

    @Transactional
    public Map<String, Object> submitReply(Long letterId, String content, int revisionCount, String imagePath, AppUser user) {
        if (content == null || content.trim().length() < 20) {
            throw new IllegalArgumentException("回信内容太短（至少 20 字），请认真写完再寄出");
        }
        if (content.length() > 5000) {
            throw new IllegalArgumentException("单封回信请控制在 5000 字以内");
        }
        Letter letter = letterMapper.findById(letterId);
        if (letter == null || !"ASSIGNED".equals(letter.getStatus())
                || !user.getId().equals(letter.getAssignedVolunteerId())) {
            throw new IllegalStateException("信件状态已变化，请刷新后重试");
        }
        if (imagePath != null && !imagePath.startsWith("/uploads/photos/")) imagePath = null;

        Map<String, Object> review = critiqueEngine.review(content);
        if (!(boolean) review.get("passed")) {
            Map<String, Object> blocked = new LinkedHashMap<>(review);
            blocked.put("delivered", false);
            blocked.put("message", "AI 督导拦截：回信触碰伦理红线，请按批注修改后重新提交");
            return blocked;
        }

        // 先原子翻转状态（配合事务回滚），并发重复提交只有一方能成功
        if (letterMapper.deliverAtomic(letterId, user.getId()) == 0) {
            throw new IllegalStateException("信件已被寄出或状态已变化，请勿重复提交");
        }

        Reply reply = new Reply();
        reply.setLetterId(letterId);
        reply.setVolunteerId(user.getId());
        reply.setContent(content);
        reply.setImagePath(imagePath);
        reply.setAiAnnotations(JsonUtil.write(review.get("annotations")));
        reply.setScore((Integer) review.get("score"));
        reply.setRevisionCount(Math.max(0, revisionCount));
        replyMapper.insert(reply);

        PracticeLog log = new PracticeLog();
        log.setVolunteerId(user.getId());
        log.setLetterId(letterId);
        log.setHours(0.5);
        log.setKind("回信实践");
        practiceMapper.insert(log);

        userMapper.incrementLettersReplied(user.getId());
        AppUser fresh = userMapper.findById(user.getId());
        List<String> badges = computeBadges(fresh);
        userMapper.updateBadges(user.getId(), JsonUtil.write(badges));
        user.setLettersReplied(fresh.getLettersReplied());
        user.setBadges(JsonUtil.write(badges));

        letterService.refreshMemory(studentMapper.findById(letter.getStudentId()));

        Map<String, Object> result = new LinkedHashMap<>(review);
        result.put("delivered", true);
        result.put("replyId", reply.getId());
        result.put("imagePath", imagePath);
        result.put("hoursEarned", 0.5);
        result.put("badges", badges);
        result.put("message", "回信已通过 AI 督导预审并寄出，校方将打印为信笺投递。实践学时 +0.5");
        return result;
    }

    private List<String> computeBadges(AppUser user) {
        Set<String> badges = new LinkedHashSet<>(JsonUtil.readStringList(user.getBadges()));
        if (user.getLettersReplied() >= 1) badges.add("初次回信");
        if (user.getLettersReplied() >= 10) badges.add("十封坚守");
        boolean empathy = replyMapper.findByVolunteer(user.getId()).stream()
                .anyMatch(r -> JsonUtil.readList(r.getAiAnnotations()).stream()
                        .filter(a -> "PRAISE".equals(a.get("severity") != null ? a.get("severity") : a.get("type"))).count() >= 2);
        if (empathy) badges.add("共情之星");
        return new ArrayList<>(badges);
    }

    public Map<String, Object> profile(AppUser user) {
        List<Reply> replies = replyMapper.findByVolunteer(user.getId());
        long onePass = replies.stream().filter(r -> r.getRevisionCount() != null && r.getRevisionCount() == 0).count();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("user", AuthService.sanitize(user));
        result.put("hours", practiceMapper.sumHours(user.getId()));
        result.put("logs", practiceMapper.findByVolunteer(user.getId()));
        result.put("replyCount", replies.size());
        result.put("onePassRate", replies.isEmpty() ? 0 : Math.round(onePass * 100.0 / replies.size()));
        result.put("avgScore", replies.isEmpty() ? 0 : Math.round(replies.stream()
                .filter(r -> r.getScore() != null).mapToInt(Reply::getScore).average().orElse(0)));
        return result;
    }

    private static Integer toInt(Object o) {
        return o == null ? 0 : ((Number) o).intValue();
    }
}
