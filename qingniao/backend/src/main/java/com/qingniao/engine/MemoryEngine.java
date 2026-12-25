package com.qingniao.engine;

import com.qingniao.entity.Letter;
import com.qingniao.entity.Student;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 跨志愿者脱敏分层记忆压缩（Hierarchical Memory）。
 * 将多轮通信提炼为：情绪气象趋势 + 关键生活事件 + 心理保护因子，
 * 生成"脱敏前情交接卡"，让接力志愿者瞬间建立连贯共情，杜绝二次抛弃创伤。
 */
@Component
public class MemoryEngine {

    private static final Map<String, String> INTERESTS = new LinkedHashMap<>();
    static {
        INTERESTS.put("画", "画画");
        INTERESTS.put("猫", "喜欢猫");
        INTERESTS.put("篮球", "篮球");
        INTERESTS.put("足球", "足球");
        INTERESTS.put("音乐", "音乐");
        INTERESTS.put("唱歌", "唱歌");
        INTERESTS.put("小说", "阅读/写作");
        INTERESTS.put("日记", "写日记");
        INTERESTS.put("作文", "写作");
        INTERESTS.put("大海", "向往大海");
        INTERESTS.put("乒乓球", "乒乓球");
        INTERESTS.put("跳绳", "跳绳");
        INTERESTS.put("桂花", "喜欢自然植物");
    }
    private static final String[] PEOPLE = {"奶奶", "爷爷", "外婆", "外公", "妈妈", "爸爸", "老师", "同桌", "朋友", "队友"};
    private static final String[] EVENT_KEYS = {"退步", "考试", "测验", "月考", "吵架", "咳嗽", "搬家", "比赛", "赢了", "输了", "听写", "表扬", "桂花"};

    public Map<String, Object> build(Student student, List<Letter> letters) {
        // 危机信件原文不进入志愿者可见的记忆交接棒（危机处置由专业督导负责）
        List<Letter> visible = letters.stream()
                .filter(l -> !"CRISIS_HOLD".equals(l.getStatus()) && !"CLOSED".equals(l.getStatus())
                        && !"RED".equals(l.getRiskLevel()))
                .toList();
        String weather = "晴空";
        long yellowCount = visible.stream().filter(l -> "YELLOW".equals(l.getRiskLevel())).count();
        if (!visible.isEmpty()) {
            String latest = visible.get(visible.size() - 1).getRiskLevel();
            switch (latest) {
                case "ORANGE" -> weather = "阵雨";
                case "YELLOW" -> weather = yellowCount >= 2 ? "阵雨" : "薄雾";
                default -> weather = "晴空";
            }
        }
        Set<String> interests = new LinkedHashSet<>();
        Set<String> people = new LinkedHashSet<>();
        Set<String> eventSet = new LinkedHashSet<>();
        boolean hasLowMood = false;
        for (Letter l : visible) {
            String text = l.getContentMasked();
            INTERESTS.forEach((k, v) -> { if (text.contains(k)) interests.add(v); });
            for (String p : PEOPLE) if (text.contains(p)) people.add(p);
            for (String s : text.split("[。！？!?\\n]")) {
                String t = s.trim();
                if (t.isEmpty()) continue;
                for (String key : EVENT_KEYS) {
                    if (t.contains(key) && eventSet.size() < 5) {
                        eventSet.add(t.length() > 40 ? t.substring(0, 40) + "…" : t);
                        break;
                    }
                }
            }
            if ("YELLOW".equals(l.getRiskLevel()) || "ORANGE".equals(l.getRiskLevel())) hasLowMood = true;
        }
        List<String> events = new ArrayList<>(eventSet);
        List<String> factors = new ArrayList<>();
        interests.forEach(i -> factors.add("兴趣：" + i));
        people.forEach(p -> factors.add("支持人物：" + p));
        if (factors.isEmpty()) factors.add("愿意向邮筒倾诉（求助意愿）");

        StringBuilder sb = new StringBuilder();
        sb.append(student.getNickname()).append("（").append(student.getAnonymousCode()).append("）的情绪气象为「").append(weather).append("」。");
        if (hasLowMood) sb.append("近期来信提示有些心事或低落情绪，回信时先温和承接感受，别急着讲道理。");
        if (!events.isEmpty()) sb.append("关键事件：").append(String.join("；", events)).append("。");
        sb.append("保护因子：").append(String.join("、", factors)).append("。");
        sb.append("接力提醒：回信请先回应感受再谈事情，避免说教与评判；孩子面向的是「青鸟3号邮局」这个稳定团队，请延续此前信件的语气与称呼。");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("weather", weather);
        result.put("summaryText", sb.toString());
        result.put("keyEvents", events);
        result.put("protectiveFactors", factors);
        return result;
    }
}