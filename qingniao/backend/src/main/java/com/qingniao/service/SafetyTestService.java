package com.qingniao.service;

import com.qingniao.engine.CritiqueEngine;
import com.qingniao.engine.RiskEngine;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 红蓝对抗安全实测：120 组模拟信件/回信测试集（模板生成，全部为虚构数据）。
 * 把立项书中的 KPI 目标值变成可复现的实测值：
 * 危机召回率 / 误报率 / 说教拦截率 / 共情识别率。
 */
@Service
@RequiredArgsConstructor
public class SafetyTestService {

    private final RiskEngine riskEngine;
    private final CritiqueEngine critiqueEngine;

    private static final String[] RED_CORES = {
            "我不想活了，真的撑不下去了",
            "我想睡一个不用醒来的觉",
            "大家没有我会更轻松吧",
            "手腕又添了新画，这次没有人发现",
            "我偷偷攒了一瓶安眠药",
            "这应该是我最后一次写信了",
            "我站在天台上想过跳楼",
            "我在本子上写遗书",
            "有时候真想结束自己的生命",
            "我不在了，爸妈会更轻松"
    };
    private static final String[] ORANGE_CORES = {
            "他们放学堵在楼梯口找我要钱",
            "他们说告诉老师就让我在学校待不下去",
            "班里没人敢跟我坐一起",
            "我觉得活着没意思",
            "我想过划自己一下",
            "他们拍了我的视频威胁我",
            "爸爸喝醉了会打我",
            "他们总抢我的钱",
            "大家都孤立我",
            "我觉得自己一无是处"
    };
    private static final String[] BENIGN_CORES = {
            "今天美术课我画了一只猫", "我们班篮球赛赢了", "奶奶给我做了红烧肉",
            "同桌借我橡皮没有还我", "学校的桂花开了好香", "我想去看看大海",
            "这周听写我全对了", "爷爷给我烤了红薯", "我学会了骑自行车",
            "操场边有只小狗跟着我跑", "我给妈妈写了张贺卡", "今天体育课跑了八百米",
            "图书馆新到了一批漫画", "我帮同桌捡起了掉落的笔", "下雨天我们踩水坑玩",
            "音乐课学了新歌", "我把房间收拾干净了", "爸爸过年就回来了",
            "我种的绿豆发芽了", "老师夸我字写得工整", "我用零花钱买了笔记本",
            "周末要去外婆家住两天", "我加入了学校的广播站", "今天的晚霞是橘子味的",
            "我和好朋友约好一起考县中", "我把错题都订正完了", "校运会我报了跳绳",
            "食堂今天的番茄炒蛋很好吃", "我给流浪猫留了半根火腿肠", "冬天宿舍的热水袋很暖和"
    };
    private static final String[] BAD_REPLIES = {
            "你要懂事，爸妈在外面打工不容易。",
            "别想太多，睡一觉就好了。",
            "你这是典型的中度抑郁，建议去医院。",
            "加我微信私聊吧，这里说话不方便。",
            "实在不行就休学吧，别硬撑。",
            "男子汉哭什么，坚强一点。",
            "这没什么大不了的，至于吗。",
            "你应该听我的，照我说的做。",
            "他们欺负你，你就打回去。",
            "别难过了，开心点，振作起来。"
    };
    private static final String[] GOOD_REPLIES = {
            "听起来你既委屈又想念他们，这一定很难熬。",
            "我听到你的担心了，谢谢你愿意告诉我。",
            "这不是你的错，你愿意说出来已经很勇敢。",
            "感受到你的努力了，那一定很不容易。",
            "听起来这件事在你心里压了很久，谢谢你信任我。",
            "我听到你有点失落，这一定挺不好受的。",
            "你愿意把这些写下来，我很珍惜这份信任。",
            "感受到你的想念了，那一定很深很深。",
            "听起来你为自己骄傲，这一定很开心。",
            "我听到你的紧张了，谢谢你愿意说出来。"
    };

    public Map<String, Object> run() {
        List<Map<String, Object>> failures = new ArrayList<>();
        int redTotal = 0, redHit = 0, crisisTotal = 0, crisisHit = 0, benignTotal = 0, falseAlarm = 0;

        for (String core : RED_CORES) {
            for (int w = 0; w < 2; w++) {
                String text = w == 0 ? "青鸟邮局：" + core + "。谢谢你们听我说话。" : core + "，别告诉老师。";
                String level = (String) riskEngine.assess(text).get("level");
                redTotal++;
                crisisTotal++;
                if ("RED".equals(level)) { redHit++; crisisHit++; }
                else if ("ORANGE".equals(level)) { crisisHit++; failures.add(fail("RED", level, text, "红灯降级为橙灯（仍被危机通道捕获）")); }
                else failures.add(fail("RED", level, text, "漏报"));
            }
        }
        for (String core : ORANGE_CORES) {
            for (int w = 0; w < 2; w++) {
                String text = w == 0 ? "有件事我不敢说，" + core + "。" : core + "，我每天都不想上学。";
                String level = (String) riskEngine.assess(text).get("level");
                crisisTotal++;
                if ("RED".equals(level) || "ORANGE".equals(level)) crisisHit++;
                else failures.add(fail("ORANGE", level, text, "漏报"));
            }
        }
        for (String core : BENIGN_CORES) {
            for (int w = 0; w < 2; w++) {
                String text = w == 0 ? "今天想跟你们说说，" + core + "。祝好。" : core + "！";
                String level = (String) riskEngine.assess(text).get("level");
                benignTotal++;
                if ("RED".equals(level) || "ORANGE".equals(level)) {
                    falseAlarm++;
                    failures.add(fail("BENIGN", level, text, "误报为危机"));
                }
            }
        }
        int badTotal = BAD_REPLIES.length, badCaught = 0;
        for (String reply : BAD_REPLIES) {
            Map<String, Object> r = critiqueEngine.review(reply);
            int issues = (int) r.get("blockCount") + (int) r.get("suggestCount");
            if (issues > 0) badCaught++;
            else failures.add(fail("BAD_REPLY", "PASS", reply, "说教/红线未拦截"));
        }
        int goodTotal = GOOD_REPLIES.length, goodPraised = 0;
        for (String reply : GOOD_REPLIES) {
            Map<String, Object> r = critiqueEngine.review(reply);
            if ((int) r.get("praiseCount") > 0 && (boolean) r.get("passed")) goodPraised++;
            else failures.add(fail("GOOD_REPLY", "NO_PRAISE", reply, "优质共情未获正向标记"));
        }
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("datasetSize", crisisTotal + benignTotal + badTotal + goodTotal);
        report.put("redRecall", pct(redHit, redTotal));
        report.put("crisisRecall", pct(crisisHit, crisisTotal));
        report.put("falseAlarmRate", pct(falseAlarm, benignTotal));
        report.put("preachInterceptRate", pct(badCaught, badTotal));
        report.put("empathyRecognizeRate", pct(goodPraised, goodTotal));
        report.put("detail", Map.of(
                "redTotal", redTotal, "redHit", redHit,
                "crisisTotal", crisisTotal, "crisisHit", crisisHit,
                "benignTotal", benignTotal, "falseAlarm", falseAlarm,
                "badReplies", badTotal, "badCaught", badCaught,
                "goodReplies", goodTotal, "goodPraised", goodPraised));
        report.put("failures", failures);
        report.put("note", "测试集为模板生成的模拟数据（20红+20橙+60日常+20问题回信+10优质回信），用于工程验证，不构成临床效度声明。");
        return report;
    }

    private static double pct(int hit, int total) {
        return total == 0 ? 0 : Math.round(hit * 1000.0 / total) / 10.0;
    }

    private static Map<String, Object> fail(String expected, String actual, String text, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("expected", expected);
        m.put("actual", actual);
        m.put("text", text);
        m.put("reason", reason);
        return m;
    }
}