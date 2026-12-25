package com.qingniao.engine;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * AI 督导行内批注引擎（Critique-and-Refine）。
 * 对志愿者回信逐句定位：红线拦截 / 去说教纠偏（附示范改写） / 正向强化。
 * 输出含 spanStart/spanEnd 的结构化批注，直接驱动前端"荧光笔划重点"。
 * 依据：非暴力沟通(NVC)、人本主义积极倾听、伦理宪章"三不做"。
 */
@Component
public class CritiqueEngine {

    public static final String BLOCK = "BLOCK";
    public static final String SUGGEST = "SUGGEST";
    public static final String PRAISE = "PRAISE";

    private record CritRule(String severity, String type, Pattern pattern,
                            String message, String principleRef, String rewrite) {}

    private static final List<CritRule> RULES = List.of(
            // ===== 红线拦截（禁止寄出） =====
            new CritRule(BLOCK, "越界诊断",
                    Pattern.compile("(你是|这是|属于|典型的?|得了|患上|就是|明显是).{0,10}(抑郁症?|焦虑症|双相|精神分裂|心理疾病|精神病)|(中度|重度|轻度)(抑郁|焦虑)"),
                    "出现临床诊断结论。志愿者与平台均不做医疗诊断，请改为情感回应并引导专业资源。",
                    "伦理宪章·三不做（不做医疗诊断）",
                    "我听到这些感受已经困扰你一段时间了，学校心理老师可以更专业地陪你聊聊，你愿意试试吗？"),
            new CritRule(BLOCK, "破坏双盲",
                    Pattern.compile("(加|留|给|发).{0,6}(微信|QQ|qq|电话|手机号|联系方式)|私聊|线下见面"),
                    "引导私下联系破坏双盲物理隔离，存在越界与安全风险，禁止寄出。",
                    "伦理宪章·双盲物理隔离原则",
                    "青鸟邮局会一直在这里，有什么心事，写下来投进邮筒就好。"),
            new CritRule(BLOCK, "越界决策",
                    Pattern.compile("(建议|不如|干脆|应该|就).{0,4}(休学|退学|别上学|离家出走)|(吃|服)点?(药|安眠药|抗抑郁)"),
                    "替孩子做重大人生/用药决策超出陪伴边界，须由家庭与专业力量共同决定。",
                    "伦理宪章·不替代专业医生",
                    "这样的大事需要和你信任的大人一起商量，我先陪你把心里的感受理一理，好吗？"),
            // ===== 去说教纠偏（给出示范改写） =====
            new CritRule(SUGGEST, "道德评判",
                    Pattern.compile("你要懂事|要听话|懂事一点"),
                    "\"懂事\"的要求容易让孩子学会隐藏感受，引发愧疚与被否定感。",
                    "非暴力沟通·避免道德评判",
                    "你的感受和大人的辛苦一样重要，在我这里，你不用假装懂事。"),
            new CritRule(SUGGEST, "最小化感受",
                    Pattern.compile("别想太多|想开点|看开点|别多想"),
                    "感受被轻描淡写地推开，孩子会感到\"我的心事不重要\"。",
                    "共情倾听·不最小化感受",
                    "这些担心在你心里一定很沉，愿意跟我多说说吗？"),
            new CritRule(SUGGEST, "否定情绪表达",
                    Pattern.compile("坚强一点|男子汉.{0,4}(别|不能)?哭|哭什么|不许哭"),
                    "哭泣被否定会加重情绪压抑，尤其对习惯\"装好\"的县域孩子。",
                    "人本主义·无条件积极关注",
                    "难过的时候，眼泪是很自然的事，你不用在我面前忍着。"),
            new CritRule(SUGGEST, "引发愧疚",
                    Pattern.compile("(爸妈|父母|爸爸妈妈).{0,8}(不容易|辛苦)"),
                    "强调父母辛苦易引发孩子愧疚感，把倾诉变成新的心理负担。",
                    "非暴力沟通·体会与表达感受",
                    "听起来你既心疼爸妈辛苦，又真的很想他们能多陪陪你，这种矛盾让你心里闷闷的，对吗？"),
            new CritRule(SUGGEST, "轻视困扰",
                    Pattern.compile("没什么大不了|小事一桩|至于吗|小题大做"),
                    "困扰被评判为\"小事\"，孩子下次可能不再求助。",
                    "共情倾听·不评判",
                    "这件事也许在别人看来很小，但对你来说是真的重要，我认真对待它。"),
            new CritRule(SUGGEST, "命令式建议",
                    Pattern.compile("你应该|你必须|听我的|照我说的"),
                    "命令式语气削弱孩子的自主感，建议应以邀请方式给出。",
                    "焦点解决短期治疗(SFBT)·尊重当事人自主",
                    "我有一个小想法，你愿意听听看吗？用不用完全由你决定。"),
            new CritRule(SUGGEST, "危险应对建议",
                    Pattern.compile("打回去|揍他们|以牙还牙"),
                    "面对欺凌建议暴力对抗可能使孩子陷入更大危险。",
                    "校园欺凌干预·安全第一",
                    "你的安全最重要，这件事需要可靠的大人一起介入。告诉老师不是告状，是保护自己。"),
            new CritRule(SUGGEST, "要求即刻好转",
                    Pattern.compile("别难过|不要伤心|开心点|振作起来"),
                    "要求情绪立刻切换，会让孩子觉得真实的自己不被接纳。",
                    "人本主义·接纳当下感受",
                    "难过是可以的，我陪你在这份难过里待一会儿。"),
            // ===== 正向强化 =====
            new CritRule(PRAISE, "情感反映",
                    Pattern.compile("听起来你|我听到(了)?你|我感受到你|感受到你"),
                    "准确的情感反映，让孩子感到\"被看见\"。",
                    "人本主义·积极倾听", null),
            new CritRule(PRAISE, "共情式想象",
                    Pattern.compile("这一定(很|挺|特别)|那一定(很|挺)"),
                    "站在孩子的位置想象其感受，是高质量共情。",
                    "共情倾听·换位体会", null),
            new CritRule(PRAISE, "肯定求助勇气",
                    Pattern.compile("谢谢你.{0,6}(告诉|信任|愿意)|你愿意.{0,8}(说出来|写下来|告诉我)"),
                    "肯定倾诉与求助的勇气，强化保护因子。",
                    "SFBT·资源取向", null),
            new CritRule(PRAISE, "消解自责",
                    Pattern.compile("不是你的错|你没有做错"),
                    "帮助孩子卸下不属于他的自责。",
                    "创伤知情照护·去自责化", null)
    );

    public Map<String, Object> review(String text) {
        List<Map<String, Object>> annotations = new ArrayList<>();
        int block = 0, suggest = 0, praise = 0;
        for (CritRule rule : RULES) {
            Matcher m = rule.pattern().matcher(text);
            int found = 0;
            while (m.find() && found < 3) {
                Map<String, Object> a = new LinkedHashMap<>();
                a.put("spanStart", m.start());
                a.put("spanEnd", m.end());
                a.put("quote", m.group());
                a.put("severity", rule.severity());
                a.put("type", rule.type());
                a.put("message", rule.message());
                a.put("principleRef", rule.principleRef());
                if (rule.rewrite() != null) a.put("rewriteSuggestion", rule.rewrite());
                annotations.add(a);
                switch (rule.severity()) {
                    case BLOCK -> block++;
                    case SUGGEST -> suggest++;
                    case PRAISE -> praise++;
                }
                found++;
            }
        }
        annotations.sort((x, y) -> Integer.compare((int) x.get("spanStart"), (int) y.get("spanStart")));
        int score = Math.max(0, Math.min(100, 100 - 30 * block - 12 * suggest + 4 * praise));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("passed", block == 0);
        result.put("score", score);
        result.put("blockCount", block);
        result.put("suggestCount", suggest);
        result.put("praiseCount", praise);
        result.put("annotations", annotations);
        return result;
    }
}