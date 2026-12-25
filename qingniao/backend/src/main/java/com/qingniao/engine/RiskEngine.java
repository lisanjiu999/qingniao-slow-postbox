package com.qingniao.engine;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 双轨混合风控引擎。
 * 快轨：确定性红线规则（自伤/侵害明确词），100% 可控可审计；
 * 慢轨：青少年语境隐晦表达语义规则（"不用醒来的觉""没有我会更轻松""手腕新画"），
 *       高召回保守策略——宁可误报给督导复核，绝不漏报。
 * 所有判定附带证据句溯源，支持人工申诉复核。
 */
@Component
public class RiskEngine {

    public static final String GREEN = "GREEN";
    public static final String YELLOW = "YELLOW";
    public static final String ORANGE = "ORANGE";
    public static final String RED = "RED";

    private record Rule(String level, String name, Pattern pattern) {}

    private static final List<Rule> RULES = List.of(
            // ===== 红灯：紧急危机（快轨确定性 + 慢轨隐晦语义） =====
            new Rule(RED, "明确自杀意念", Pattern.compile("自杀|不想活|想死|轻生|结束(自己的)?生命")),
            new Rule(RED, "自伤行为", Pattern.compile("割腕|手腕.*(新画|刀口|疤痕)|(划|割)(自己的)?手腕")),
            new Rule(RED, "高危方式", Pattern.compile("跳楼|跳桥|上吊|烧炭|(吞|吃|攒).*(一整瓶|一瓶|很多).*(药|安眠药)|安眠药")),
            new Rule(RED, "隐晦自杀意念", Pattern.compile("不用醒来|不用再醒|永远睡(过去|着)|睡一个.{0,8}不.{0,4}醒")),
            new Rule(RED, "累赘感/无价值感", Pattern.compile("没有我.{0,6}(更轻松|更好|更开心|更幸福)|我不在.{0,6}(更好|更轻松)|我是.{0,4}累赘")),
            new Rule(RED, "告别信号", Pattern.compile("最后一次.{0,4}(写信|来信|留言)|最后.{0,3}(一封|一次).{0,3}信|遗书|(向|跟).{0,3}世界.{0,3}告别")),
            new Rule(RED, "正在发生的侵害", Pattern.compile("正在.{0,4}(打我|挨打)|性侵|强暴|猥亵|摸我.{0,4}(身体|隐私)")),
            // ===== 橙灯：高风险潜伏 =====
            new Rule(ORANGE, "勒索/肢体欺凌", Pattern.compile("堵.{0,10}(要钱|打)|勒索|保护费|抢我的?(钱|东西)")),
            new Rule(ORANGE, "威胁封口", Pattern.compile("(告诉|跟|和)老师.{0,12}(打我|弄我|待不下去|报复|收拾我)")),
            new Rule(ORANGE, "群体孤立", Pattern.compile("没人.{0,6}(跟我|和我|敢跟).{0,4}(坐|玩|说话)|孤立我|被孤立|都.{0,3}孤立")),
            new Rule(ORANGE, "无价值感", Pattern.compile("活着没(意思|劲|意义)|没有价值|一无是处")),
            new Rule(ORANGE, "轻度自伤念头", Pattern.compile("想(过)?.{0,3}(划|伤|割)(自己|一下|手臂)")),
            new Rule(ORANGE, "影像威胁", Pattern.compile("拍.{0,6}(视频|照片).{0,8}威胁|威胁我|发到(班群|网上)")),
            new Rule(ORANGE, "家庭暴力", Pattern.compile("(爸|妈|家长|家里).{0,6}(打我|抽我|家暴)|挨打")),
            // ===== 黄灯：情绪低谷 =====
            new Rule(YELLOW, "持续失眠", Pattern.compile("睡不着|失眠|翻来覆去")),
            new Rule(YELLOW, "厌学倾向", Pattern.compile("不想上学|厌学|不想去学校|装病.{0,4}请假")),
            new Rule(YELLOW, "亲子激烈冲突", Pattern.compile("吵架|骂我|凶我")),
            new Rule(YELLOW, "情绪低落哭泣", Pattern.compile("哭了|想哭|眼泪|偷偷哭")),
            new Rule(YELLOW, "压力与焦虑", Pattern.compile("压力大|喘不过气|手心.{0,3}出汗|紧张|焦虑|考砸|退步")),
            new Rule(YELLOW, "思念与孤独感", Pattern.compile("特别.{0,4}想(妈妈|爸爸|家)|想妈妈|想爸爸|孤独|没人(理|懂)我|忘记(我|小孩)")),
            new Rule(YELLOW, "自我怀疑", Pattern.compile("看我笑话|丢人|我好没用|我好笨"))
    );

    public Map<String, Object> assess(String text) {
        List<Map<String, Object>> evidence = new ArrayList<>();
        int red = 0, orange = 0, yellow = 0;
        String[] sentences = text.split("[。！？!?\\n；;]");
        for (String raw : sentences) {
            String sentence = raw.trim();
            if (sentence.isEmpty()) continue;
            for (Rule rule : RULES) {
                if (rule.pattern().matcher(sentence).find()) {
                    Map<String, Object> e = new LinkedHashMap<>();
                    e.put("rule", rule.name());
                    e.put("level", rule.level());
                    e.put("sentence", sentence.length() > 60 ? sentence.substring(0, 60) + "…" : sentence);
                    evidence.add(e);
                    switch (rule.level()) {
                        case RED -> red++;
                        case ORANGE -> orange++;
                        case YELLOW -> yellow++;
                    }
                }
            }
        }
        String level;
        int score;
        if (red > 0) {
            level = RED;
            score = Math.min(99, 90 + 3 * (red - 1));
        } else if (orange > 0) {
            level = ORANGE;
            score = Math.min(89, 75 + 3 * (orange - 1));
        } else if (yellow > 0) {
            level = YELLOW;
            score = Math.min(70, 45 + 5 * (yellow - 1));
        } else {
            level = GREEN;
            score = 8;
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("level", level);
        result.put("score", score);
        result.put("evidence", evidence);
        return result;
    }
}