package com.qingniao.engine;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 隐私网关：PII 实体脱敏（双盲物理隔离原则的确定性兜底）。
 * 快轨规则，零延迟、100% 可审计。
 */
@Component
public class PiiMasker {

    private record PiiRule(String name, Pattern pattern, String replacement) {}

    private static final List<PiiRule> RULES = List.of(
            new PiiRule("手机号", Pattern.compile("(?<!\\d)1[3-9]\\d{9}(?!\\d)"), "[号码已隐藏]"),
            new PiiRule("微信号", Pattern.compile("(微信|weixin|wx)[:：]?\\s*[A-Za-z][A-Za-z0-9_-]{3,}"), "$1[账号已隐藏]"),
            new PiiRule("QQ号", Pattern.compile("(QQ|qq)[:：]?\\s*\\d{5,11}"), "$1[账号已隐藏]"),
            new PiiRule("真实姓名", Pattern.compile("我叫([\\u4e00-\\u9fa5]{2,4})"), "我叫[姓名已隐藏]"),
            new PiiRule("学校名", Pattern.compile("[\\u4e00-\\u9fa5]{2,8}(中学|小学|附中|实验学校)"), "[学校已隐藏]"),
            new PiiRule("座机号", Pattern.compile("(?<!\\d)0\\d{2,3}-?\\d{7,8}(?!\\d)"), "[号码已隐藏]")
    );

    public Map<String, Object> mask(String text) {
        String masked = text;
        List<Map<String, Object>> hits = new ArrayList<>();
        for (PiiRule rule : RULES) {
            Matcher m = rule.pattern().matcher(masked);
            if (m.find()) {
                Map<String, Object> hit = new LinkedHashMap<>();
                hit.put("rule", "PII脱敏·" + rule.name());
                hit.put("sentence", "检测到" + rule.name() + "，已按双盲原则抹除");
                hits.add(hit);
                masked = m.replaceAll(rule.replacement());
            }
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("masked", masked);
        result.put("hits", hits);
        return result;
    }
}