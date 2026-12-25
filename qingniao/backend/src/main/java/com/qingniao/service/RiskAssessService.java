package com.qingniao.service;

import com.qingniao.engine.LlmClient;
import com.qingniao.engine.RiskEngine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 双轨融合风控编排：本地确定性红线快轨 + 真大模型语义慢轨 + 人工指定天气。
 * 合并纪律：
 * 1) 红/橙灯只升不降——本地规则或大模型任一方检出红/橙，就按对应高等级熔断/复核，保证危机零漏报；
 * 2) 晴空/薄雾之间信任大模型语境研判——可纠正“书里写失眠”这类关键词误报，也能识别没有固定词的少年心事；
 * 3) 大模型超时/报错/未配置 Key 时自动降级本地规则，投递链路永不中断；
 * 4) 老师/督导可人工上调天气；但已被快轨或大模型判为雷暴的红线信不可被人工降级（安全底线）。
 */
@Service
@RequiredArgsConstructor
public class RiskAssessService {

    private final RiskEngine riskEngine;
    private final LlmClient llmClient;

    @SuppressWarnings("unchecked")
    public Map<String, Object> assessAuto(String maskedText) {
        Map<String, Object> local = riskEngine.assess(maskedText);
        String localLevel = (String) local.get("level");
        List<Map<String, Object>> localEv = (List<Map<String, Object>>) local.get("evidence");

        if (llmClient.isEnabled()) {
            Map<String, Object> ai = llmClient.assessRisk(maskedText);
            if (ai != null) {
                String aiLevel = (String) ai.get("level");
                String merged = mergeLevel(localLevel, aiLevel);
                String reason = (String) ai.get("reason");
                int score = merged.equals(aiLevel) && ai.get("score") instanceof Number n
                        ? clampScore(merged, n.intValue())
                        : (merged.equals(localLevel) ? (Integer) local.get("score") : defaultScore(merged));

                List<Map<String, Object>> evidence = new ArrayList<>();
                if (reason != null && !reason.isBlank()) {
                    evidence.add(evidence("AI语义研判", merged, reason));
                }
                for (Map<String, Object> e : localEv) {
                    evidence.add(new LinkedHashMap<>(e));
                }
                Object quotesObj = ai.get("quotes");
                if (quotesObj instanceof List<?> quotes) {
                    for (Object q : quotes) {
                        String s = String.valueOf(q).trim();
                        if (s.isEmpty() || evidence.stream().anyMatch(e -> String.valueOf(e.get("sentence")).contains(s))) continue;
                        evidence.add(evidence("AI摘录线索", aiLevel, s));
                        if (evidence.size() >= 10) break;
                    }
                }
                Map<String, Object> out = baseMap(merged, score, evidence);
                out.put("aiUsed", true);
                out.put("engine", "AI 大模型语义研判（" + llmClient.modelName() + "）+ 红线快轨");
                out.put("aiReason", reason);
                out.put("aiLevel", aiLevel);
                out.put("localLevel", localLevel);
                return out;
            }
            Map<String, Object> fallback = localCopy(local, localLevel, localEv);
            fallback.put("aiReason", "大模型本次响应超时或暂不可用，已自动切换本地规则引擎兜底，投递不受影响。");
            return fallback;
        }

        Map<String, Object> localOnly = localCopy(local, localLevel, localEv);
        localOnly.put("aiReason", "当前未检测到大模型 API Key，正在使用本地规则引擎；配置 DASHSCOPE_API_KEY 或 openai-compatible 参数后即可启用 AI 语义识别。");
        return localOnly;
    }

    /** 投递入库时的最终判定：AUTO 走 AI 自动识别；指定 GREEN/YELLOW/ORANGE/RED 时按人工选择（红线不可降级） */
    public Map<String, Object> assessWithManual(String maskedText, String manualLevel, String operatorLabel) {
        Map<String, Object> auto = assessAuto(maskedText);
        String autoLevel = (String) auto.get("level");
        auto.put("suggestedLevel", autoLevel);
        auto.put("suggestedWeather", weatherOf(autoLevel));

        if (manualLevel == null || manualLevel.isBlank() || "AUTO".equalsIgnoreCase(manualLevel.trim())) {
            auto.put("manualApplied", false);
            auto.put("safetyFloorHeld", false);
            auto.put("decidedBy", Boolean.TRUE.equals(auto.get("aiUsed")) ? "AI 语义自动识别" : "系统规则自动识别");
            return auto;
        }

        String target = normalizeLevel(manualLevel);
        List<Map<String, Object>> evidence = new ArrayList<>((List<Map<String, Object>>) auto.get("evidence"));
        if (RiskEngine.RED.equals(autoLevel) && !RiskEngine.RED.equals(target)) {
            // 安全底线：红线信不可降级，保持雷暴熔断
            evidence.add(0, evidence("红线不可降级", "RED",
                    operatorLabel + "指定为「" + weatherOf(target) + "」，但已检出危机红线信号，按安全底线保持雷暴熔断"));
            auto.put("evidence", evidence);
            auto.put("manualApplied", false);
            auto.put("safetyFloorHeld", true);
            auto.put("decidedBy", "安全底线保护（已触发雷暴红线，保持熔断，未采纳降级）");
            return auto;
        }

        if (!target.equals(autoLevel)) {
            evidence.add(0, evidence("人工指定天气", target,
                    operatorLabel + "人工指定为「" + weatherOf(target) + "」（AI/系统初判为「" + weatherOf(autoLevel) + "」）"));
        }
        Map<String, Object> out = baseMap(target, defaultScore(target), evidence);
        out.put("aiUsed", auto.get("aiUsed"));
        out.put("engine", operatorLabel + "人工指定（系统初判：" + weatherOf(autoLevel) + "）");
        out.put("aiReason", auto.get("aiReason"));
        out.put("suggestedLevel", auto.get("suggestedLevel"));
        out.put("suggestedWeather", auto.get("suggestedWeather"));
        out.put("manualApplied", true);
        out.put("safetyFloorHeld", false);
        out.put("decidedBy", operatorLabel + "人工指定为「" + weatherOf(target) + "」");
        return out;
    }

    public static String normalizeLevel(String raw) {
        String v = raw == null ? "" : raw.trim().toUpperCase();
        if (!List.of("GREEN", "YELLOW", "ORANGE", "RED").contains(v)) {
            throw new IllegalArgumentException("无效的天气等级，请选择 GREEN/YELLOW/ORANGE/RED");
        }
        return v;
    }

    public static String weatherOf(String level) {
        return LetterService.weatherOf(level);
    }

    public static int defaultScore(String level) {
        return switch (level) {
            case "RED" -> 95;
            case "ORANGE" -> 80;
            case "YELLOW" -> 52;
            default -> 12;
        };
    }

    private static String mergeLevel(String localLevel, String aiLevel) {
        if (RiskEngine.RED.equals(localLevel) || RiskEngine.RED.equals(aiLevel)) return RiskEngine.RED;
        if (RiskEngine.ORANGE.equals(localLevel) || RiskEngine.ORANGE.equals(aiLevel)) return RiskEngine.ORANGE;
        return RiskEngine.YELLOW.equals(aiLevel) ? RiskEngine.YELLOW : RiskEngine.GREEN;
    }

    private static int clampScore(String level, int score) {
        return switch (level) {
            case "RED" -> Math.max(90, Math.min(99, score));
            case "ORANGE" -> Math.max(70, Math.min(89, score));
            case "YELLOW" -> Math.max(40, Math.min(65, score));
            default -> Math.max(5, Math.min(30, score));
        };
    }

    private static Map<String, Object> baseMap(String level, int score, List<Map<String, Object>> evidence) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("level", level);
        m.put("score", score);
        m.put("weather", weatherOf(level));
        m.put("evidence", evidence);
        return m;
    }

    private static Map<String, Object> localCopy(Map<String, Object> local, String level, List<Map<String, Object>> ev) {
        Map<String, Object> m = baseMap(level, (Integer) local.get("score"), new ArrayList<>(ev));
        m.put("aiUsed", false);
        m.put("engine", "本地规则引擎（未启用或已降级）");
        return m;
    }

    private static Map<String, Object> evidence(String rule, String level, String sentence) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("rule", rule);
        e.put("level", level);
        e.put("sentence", sentence != null && sentence.length() > 120 ? sentence.substring(0, 120) + "…" : sentence);
        return e;
    }
}
