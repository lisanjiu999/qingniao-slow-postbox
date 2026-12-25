package com.qingniao.service;

import com.qingniao.entity.AppUser;
import com.qingniao.entity.Letter;
import com.qingniao.entity.LetterFeedback;
import com.qingniao.mapper.CrisisCaseMapper;
import com.qingniao.mapper.LetterFeedbackMapper;
import com.qingniao.mapper.LetterMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 成效闭环：孩子读信后的心情贴纸 + 回信/复核/危机接管时效（SLA）。
 * 只做统计口径与展示字段拼装，不改变原有信件流转逻辑。
 */
@Service
@RequiredArgsConstructor
public class EffectivenessService {

    public static final int REPLY_GREEN_HOURS = 72;
    public static final int REPLY_YELLOW_HOURS = 48;
    public static final int REPLY_ORANGE_HOURS = 24;
    public static final int REVIEW_ORANGE_HOURS = 4;
    public static final int CRISIS_ACK_MINUTES = 15;

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private static final List<String> MOODS = List.of("SUNNY", "CLOUDY", "RAINY");

    private final LetterMapper letterMapper;
    private final LetterFeedbackMapper feedbackMapper;
    private final CrisisCaseMapper crisisMapper;

    public static Integer replySlaHours(String level) {
        return switch (level == null ? "GREEN" : level) {
            case "GREEN" -> REPLY_GREEN_HOURS;
            case "YELLOW" -> REPLY_YELLOW_HOURS;
            case "ORANGE" -> REPLY_ORANGE_HOURS;
            default -> null; // 雷暴走危机接管时效，不计算普通回信 SLA
        };
    }

    public static String moodText(String mood) {
        return switch (mood == null ? "" : mood) {
            case "SUNNY" -> "心里亮了一点";
            case "CLOUDY" -> "有一点暖，还想再聊聊";
            case "RAINY" -> "读完还是有点难过";
            default -> "未记录";
        };
    }

    /** 校园端信件列表：附加每封信的时效进度与孩子的心情贴纸 */
    public void attachSchoolExtras(List<Map<String, Object>> letters) {
        LocalDateTime now = LocalDateTime.now();
        for (Map<String, Object> l : letters) {
            Long id = ((Number) l.get("id")).longValue();
            LetterFeedback f = feedbackMapper.findByLetter(id);
            l.put("feedback", f == null ? null : feedbackView(f));
            l.put("sla", slaView(l, now));
        }
    }

    private Map<String, Object> feedbackView(LetterFeedback f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("mood", f.getMood());
        m.put("moodText", moodText(f.getMood()));
        m.put("note", f.getNote());
        m.put("timeText", f.getCreatedAt() == null ? "" : f.getCreatedAt().format(FMT));
        return m;
    }

    private Map<String, Object> slaView(Map<String, Object> l, LocalDateTime now) {
        String level = (String) l.get("riskLevel");
        String status = (String) l.get("status");
        LocalDateTime created = toLdt(l.get("createdAt"));
        LocalDateTime replied = toLdt(l.get("repliedAt"));
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("level", level);
        m.put("status", status);
        m.put("createdText", created == null ? "" : created.format(FMT));

        if ("CRISIS_HOLD".equals(status) || "RED".equals(level)) {
            m.put("ruleHours", null);
            m.put("ruleText", "危机通道 · " + CRISIS_ACK_MINUTES + " 分钟内督导接管");
            m.put("state", "CRISIS");
            m.put("text", "危机通道 · 督导" + CRISIS_ACK_MINUTES + "分钟内接管");
            return m;
        }

        if (replied != null) {
            Integer rule = replySlaHours(level);
            double used = hoursBetween(created, replied);
            boolean onTime = rule == null || used <= rule;
            m.put("ruleHours", rule);
            m.put("ruleText", rule == null ? "—" : "承诺 " + rule + " 小时内回信");
            m.put("usedHours", round1(used));
            m.put("state", onTime ? "ON_TIME" : "LATE");
            m.put("text", onTime
                    ? "已准时回信 · 用时 " + hourText(used)
                    : "回信超时 " + hourText(used - rule));
            return m;
        }

        if ("WAIT_REVIEW".equals(status)) {
            double used = hoursBetween(created, now);
            double remain = REVIEW_ORANGE_HOURS - used;
            m.put("ruleHours", REVIEW_ORANGE_HOURS);
            m.put("ruleText", "督导复核承诺 " + REVIEW_ORANGE_HOURS + " 小时内完成");
            m.put("usedHours", round1(used));
            m.put("state", remain < 0 ? "OVERDUE" : "REVIEW");
            m.put("text", remain < 0 ? "复核超时 " + hourText(-remain) : "复核中 · 剩余 " + hourText(remain));
            return m;
        }

        Integer rule = replySlaHours(level);
        double used = hoursBetween(created, now);
        double remain = rule - used;
        m.put("ruleHours", rule);
        m.put("ruleText", "承诺 " + rule + " 小时内回信");
        m.put("usedHours", round1(used));
        m.put("state", remain < 0 ? "OVERDUE" : remain <= 12 ? "DUE_SOON" : "ON_TRACK");
        m.put("text", remain < 0 ? "已超时 " + hourText(-remain) : "剩余 " + hourText(remain));
        return m;
    }

    /** 校方记录孩子读信后的心情贴纸（一封信一条，重复录入即更新） */
    @Transactional
    public Map<String, Object> recordFeedback(Long letterId, String mood, String note, AppUser user) {
        Letter letter = letterMapper.findById(letterId);
        if (letter == null) throw new IllegalArgumentException("信件不存在");
        if (!letter.getSchoolId().equals(user.getSchoolId())) {
            throw new IllegalStateException("只能为我校孩子的回信记录心情贴纸");
        }
        if (!"DELIVERED".equals(letter.getStatus()) && !"CLOSED".equals(letter.getStatus())) {
            throw new IllegalStateException("回信尚未寄出，暂不能记录孩子的读信心情");
        }
        String m = mood == null ? "" : mood.trim().toUpperCase();
        if (!MOODS.contains(m)) throw new IllegalArgumentException("请选择孩子的真实心情贴纸");
        String n = note == null ? "" : note.trim();
        if (n.length() > 200) throw new IllegalArgumentException("一句话备注请控制在 200 字以内");

        LetterFeedback f = new LetterFeedback();
        f.setLetterId(letterId);
        f.setStudentId(letter.getStudentId());
        f.setMood(m);
        f.setNote(n.isEmpty() ? null : n);
        f.setCreatedBy(user.getId());
        feedbackMapper.upsert(f);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("ok", true);
        out.put("mood", m);
        out.put("moodText", moodText(m));
        out.put("message", "已记录孩子的心情贴纸：「" + moodText(m) + "」");
        return out;
    }

    /** 督导端成效与 SLA 看板 */
    public Map<String, Object> effectiveness() {
        LocalDateTime now = LocalDateTime.now();
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("feedback", feedbackStats());
        out.put("reply", replySla(now));
        out.put("review", reviewSla(now));
        out.put("crisis", crisisSla(now));
        return out;
    }

    private Map<String, Object> feedbackStats() {
        int covered = feedbackMapper.countAll();
        int repliedLetters = letterMapper.countRepliedLetters();
        Map<String, Integer> byMood = new LinkedHashMap<>();
        for (String mood : MOODS) byMood.put(mood, 0);
        for (Map<String, Object> row : feedbackMapper.countByMood()) {
            String mood = (String) row.get("mood");
            if (mood != null && byMood.containsKey(mood)) {
                byMood.put(mood, ((Number) row.get("cnt")).intValue());
            }
        }
        int warm = byMood.get("SUNNY") + byMood.get("CLOUDY");

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("covered", covered);
        m.put("repliedLetters", repliedLetters);
        m.put("coverageRate", repliedLetters == 0 ? 0 : Math.min(100, Math.round(covered * 100f / repliedLetters)));
        m.put("warmRate", covered == 0 ? 0 : Math.round(warm * 100f / covered));
        m.put("warmCount", warm);
        m.put("totalFeedback", covered);
        m.put("byMood", byMood);
        m.put("moodTexts", Map.of(
                "SUNNY", moodText("SUNNY"),
                "CLOUDY", moodText("CLOUDY"),
                "RAINY", moodText("RAINY")));
        m.put("rainy", viewFeedbackList(feedbackMapper.findByMood("RAINY")));
        m.put("recent", viewFeedbackList(feedbackMapper.findRecent()));
        return m;
    }

    private List<Map<String, Object>> viewFeedbackList(List<Map<String, Object>> rows) {
        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> r : rows) {
            Map<String, Object> m = new LinkedHashMap<>(r);
            LocalDateTime t = toLdt(r.get("createdAt"));
            m.put("createdAt", t == null ? "" : t.format(FMT));
            m.put("moodText", moodText((String) r.get("mood")));
            list.add(m);
        }
        return list;
    }

    private Map<String, Object> replySla(LocalDateTime now) {
        int delivered = 0;
        int onTime = 0;
        double sumHours = 0;
        List<Map<String, Object>> overdue = new ArrayList<>();
        List<Map<String, Object>> dueSoon = new ArrayList<>();

        for (Map<String, Object> l : letterMapper.findForSla()) {
            String level = (String) l.get("riskLevel");
            String status = (String) l.get("status");
            if (replySlaHours(level) == null || "CRISIS_HOLD".equals(status)) continue;
            LocalDateTime created = toLdt(l.get("createdAt"));
            LocalDateTime replied = toLdt(l.get("repliedAt"));
            if (created == null) continue;
            int rule = replySlaHours(level);

            if (replied != null) {
                double used = hoursBetween(created, replied);
                delivered++;
                sumHours += used;
                if (used <= rule) onTime++;
                else overdue.add(letterItem(l, created, used, used - rule, "回信超时"));
            } else if (!"DELIVERED".equals(status) && !"CLOSED".equals(status) && !"WAIT_REVIEW".equals(status)) {
                double used = hoursBetween(created, now);
                double remain = rule - used;
                if (remain < 0) overdue.add(letterItem(l, created, used, -remain, "待回信已超时"));
                else if (remain <= 12) dueSoon.add(letterItem(l, created, used, remain, "即将到期"));
            }
        }
        overdue.sort(Comparator.comparingDouble((Map<String, Object> x) -> -((Number) x.get("deltaHours")).doubleValue()));
        dueSoon.sort(Comparator.comparingDouble((Map<String, Object> x) -> ((Number) x.get("deltaHours")).doubleValue()));

        Map<String, Object> m = new LinkedHashMap<>();
        List<Map<String, Object>> rules = new ArrayList<>();
        for (String level : List.of("GREEN", "YELLOW", "ORANGE")) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("level", level);
            r.put("weather", LetterService.weatherOf(level));
            r.put("hours", replySlaHours(level));
            rules.add(r);
        }
        m.put("rules", rules);
        m.put("delivered", delivered);
        m.put("onTime", onTime);
        m.put("onTimeRate", delivered == 0 ? 0 : Math.round(onTime * 100f / delivered));
        m.put("avgHours", delivered == 0 ? 0 : round1(sumHours / delivered));
        m.put("overdue", overdue);
        m.put("dueSoon", dueSoon);
        return m;
    }

    private Map<String, Object> reviewSla(LocalDateTime now) {
        List<Map<String, Object>> list = new ArrayList<>();
        int overdue = 0;
        for (Map<String, Object> l : letterMapper.findForSla()) {
            if (!"WAIT_REVIEW".equals(l.get("status"))) continue;
            LocalDateTime created = toLdt(l.get("createdAt"));
            if (created == null) continue;
            double used = hoursBetween(created, now);
            boolean late = used > REVIEW_ORANGE_HOURS;
            if (late) overdue++;
            Map<String, Object> m = letterItem(l, created, used,
                    late ? used - REVIEW_ORANGE_HOURS : REVIEW_ORANGE_HOURS - used,
                    late ? "复核超时" : "待复核");
            m.put("overdue", late);
            list.add(m);
        }
        list.sort(Comparator.comparingDouble((Map<String, Object> x) -> -((Number) x.get("usedHours")).doubleValue()));

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ruleHours", REVIEW_ORANGE_HOURS);
        m.put("pending", list.size());
        m.put("overdue", overdue);
        m.put("list", list);
        return m;
    }

    private Map<String, Object> crisisSla(LocalDateTime now) {
        int total = 0;
        int acked = 0;
        int ackOnTime = 0;
        long sumMinutes = 0;
        List<Map<String, Object>> pending = new ArrayList<>();

        for (Map<String, Object> c : crisisMapper.findAllDetailed()) {
            LocalDateTime triggered = toLdt(c.get("triggeredAt"));
            LocalDateTime ack = toLdt(c.get("ackAt"));
            total++;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("caseId", c.get("id"));
            m.put("nickname", c.get("nickname"));
            m.put("anonymousCode", c.get("anonymousCode"));
            m.put("schoolName", c.get("schoolName"));
            m.put("caseStatus", c.get("status"));
            m.put("triggeredText", triggered == null ? "" : triggered.format(FMT));
            if (ack == null) {
                long elapsed = triggered == null ? 0 : Duration.between(triggered, now).toMinutes();
                m.put("elapsedMinutes", elapsed);
                m.put("overdue", elapsed > CRISIS_ACK_MINUTES);
                pending.add(m);
            } else {
                acked++;
                long minutes = triggered == null ? 0 : Duration.between(triggered, ack).toMinutes();
                sumMinutes += minutes;
                if (minutes <= CRISIS_ACK_MINUTES) ackOnTime++;
            }
        }
        pending.sort(Comparator.comparingLong((Map<String, Object> x) -> -((Number) x.get("elapsedMinutes")).longValue()));

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("ruleMinutes", CRISIS_ACK_MINUTES);
        m.put("total", total);
        m.put("acked", acked);
        m.put("ackOnTimeRate", acked == 0 ? 0 : Math.round(ackOnTime * 100f / acked));
        m.put("avgAckMinutes", acked == 0 ? 0 : Math.round(sumMinutes / (double) acked));
        m.put("pending", pending);
        return m;
    }

    private Map<String, Object> letterItem(Map<String, Object> l, LocalDateTime created,
                                           double used, double delta, String text) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("letterId", ((Number) l.get("id")).longValue());
        m.put("nickname", l.get("nickname"));
        m.put("anonymousCode", l.get("anonymousCode"));
        m.put("schoolName", l.get("schoolName"));
        m.put("level", l.get("riskLevel"));
        m.put("weather", LetterService.weatherOf((String) l.get("riskLevel")));
        m.put("status", l.get("status"));
        m.put("createdText", created.format(FMT));
        m.put("usedHours", round1(used));
        m.put("deltaHours", round1(delta));
        m.put("text", text);
        return m;
    }

    private static double hoursBetween(LocalDateTime from, LocalDateTime to) {
        return Duration.between(from, to).toMinutes() / 60.0;
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static String hourText(double hours) {
        if (hours < 1) return "不足 1 小时";
        if (hours < 24) return round1(hours) + " 小时";
        return round1(hours / 24) + " 天";
    }

    private static LocalDateTime toLdt(Object v) {
        if (v == null) return null;
        if (v instanceof LocalDateTime l) return l;
        if (v instanceof java.sql.Timestamp t) return t.toLocalDateTime();
        if (v instanceof java.util.Date d) return LocalDateTime.ofInstant(d.toInstant(), ZoneId.systemDefault());
        if (v instanceof String s) {
            try {
                return LocalDateTime.parse(s.replace(' ', 'T'));
            } catch (Exception ignored) {
                return null;
            }
        }
        return null;
    }
}
