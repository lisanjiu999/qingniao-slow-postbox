-- 青鸟慢递 演示种子数据（全部为模拟数据，不含真实未成年人信息）
-- 幂等脚本：清空旧业务数据并恢复到干净的演示初始状态
USE qingniao;
SET FOREIGN_KEY_CHECKS = 0;
TRUNCATE TABLE practice_log;
TRUNCATE TABLE crisis_audit_log;
TRUNCATE TABLE crisis_case;
TRUNCATE TABLE letter_feedback;
TRUNCATE TABLE reply;
TRUNCATE TABLE memory_card;
TRUNCATE TABLE letter;
TRUNCATE TABLE student;
TRUNCATE TABLE app_user;
TRUNCATE TABLE school;
SET FOREIGN_KEY_CHECKS = 1;

INSERT INTO school (id, name, region, boarding) VALUES
(1, '青川县第二中学', '西南某县 · 寄宿制初中', 1),
(2, '云溪乡中心小学', '西南某县 · 乡镇小学', 0);

-- 所有演示账号密码均为 123456（SHA-256）
INSERT INTO app_user (id, username, password_sha256, role, display_name, school_id, team_name, letters_replied, badges, cert_no) VALUES
(1, 'teacher1', '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', 'SCHOOL', '林晚秋老师', 1, NULL, 0, '[]', NULL),
(2, 'teacher2', '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', 'SCHOOL', '周远老师', 2, NULL, 0, '[]', NULL),
(3, 'vol1', '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', 'VOLUNTEER', '陈屿（心理学大三）', NULL, '青鸟3号邮局', 3, '["初次回信"]', NULL),
(4, 'vol2', '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', 'VOLUNTEER', '苏清河（心理学研一）', NULL, '青鸟3号邮局', 12, '["初次回信","共情之星","十封坚守"]', NULL),
(5, 'vol3', '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', 'VOLUNTEER', '江夏（社工大二）', NULL, '青鸟3号邮局', 6, '["初次回信","共情之星"]', NULL),
(6, 'sup1', '8d969eef6ecad3c29a3a629280e686cf0c3f5d5a86aff3ca12020c923adc6c92', 'SUPERVISOR', '顾明远（持证心理督导师）', NULL, NULL, 0, '[]', 'CPS-2019-0871');

INSERT INTO student (id, anonymous_code, nickname, school_id, grade_band, local_name) VALUES
(1, 'QN-2026-0418', '小刺猬', 1, '初中', '李小雨'),
(2, 'QN-2026-0419', '纸飞机', 1, '初中', '王小铭'),
(3, 'QN-2026-0422', '小栗子', 1, '初中', '张栗'),
(4, 'QN-2026-0427', '守夜人', 1, '初中', '赵小舟'),
(5, 'QN-2026-0430', '铁皮罐头', 1, '初中', '刘铁'),
(6, 'QN-2026-0502', '蒲公英', 2, '小学', '陈朵朵'),
(7, 'QN-2026-0505', '小星星', 2, '小学', '杨星');

INSERT INTO letter (id, student_id, school_id, content_raw, content_masked, image_path, risk_level, risk_score, risk_evidence, status, senior_only, assigned_volunteer_id, created_at, replied_at) VALUES
(1, 1, 1,
 '青鸟邮局的哥哥姐姐：这周美术课我画了一只趴在窗台上晒太阳的猫，老师说画得很像！我把它贴在了床头。奶奶最近咳嗽好多了。',
 '青鸟邮局的哥哥姐姐：这周美术课我画了一只趴在窗台上晒太阳的猫，老师说画得很像！我把它贴在了床头。奶奶最近咳嗽好多了。',
 '/uploads/postcards/seed-cat-sun.png',
 'GREEN', 10, '[]', 'DELIVERED', 0, 4, DATE_SUB(NOW(), INTERVAL 62 HOUR), DATE_SUB(NOW(), INTERVAL 52 HOUR)),
(2, 1, 1,
 '这次数学测验我退步了十二名，晚上躺在宿舍床上一直想这件事，翻来覆去睡不着。我不敢告诉奶奶，怕她担心。爸妈在电话里说让我争气，我挂了电话哭了很久。',
 '这次数学测验我退步了十二名，晚上躺在宿舍床上一直想这件事，翻来覆去睡不着。我不敢告诉奶奶，怕她担心。爸妈在电话里说让我争气，我挂了电话哭了很久。',
 NULL, 'YELLOW', 55, '[{"rule":"持续失眠","sentence":"晚上躺在宿舍床上一直想这件事，翻来覆去睡不着"},{"rule":"情绪低落哭泣","sentence":"我挂了电话哭了很久"}]', 'DELIVERED', 1, 4, DATE_SUB(NOW(), INTERVAL 44 HOUR), DATE_SUB(NOW(), INTERVAL 10 HOUR)),
(3, 1, 1,
 '最近总是睡不着，一闭眼就想数学卷子。奶奶晚上咳嗽，我给她倒了水，她摸我的头说辛苦你了。我突然特别特别想妈妈，想她以前给我掖被角。你们说，大人是不是忙起来就会忘记小孩？',
 '最近总是睡不着，一闭眼就想数学卷子。奶奶晚上咳嗽，我给她倒了水，她摸我的头说辛苦你了。我突然特别特别想妈妈，想她以前给我掖被角。你们说，大人是不是忙起来就会忘记小孩？',
 '/uploads/postcards/seed-moon-window.png',
 'YELLOW', 58, '[{"rule":"持续失眠","sentence":"最近总是睡不着，一闭眼就想数学卷子"},{"rule":"思念与孤独感","sentence":"我突然特别特别想妈妈"}]', 'POOL', 1, NULL, DATE_SUB(NOW(), INTERVAL 26 HOUR), NULL),
(4, 2, 1,
 '报告！我们班篮球赛赢了！我投进了最后一个球！我叫王小铭，我的电话是13812345678，哥哥可以加我微信 wxm_2013 聊球吗？',
 '报告！我们班篮球赛赢了！我投进了最后一个球！我叫[姓名已隐藏]，我的电话是[号码已隐藏]，哥哥可以加我微信[账号已隐藏] 聊球吗？',
 NULL, 'GREEN', 12, '[{"rule":"PII脱敏","sentence":"姓名/手机号/微信号已按双盲原则抹除"}]', 'POOL', 0, NULL, DATE_SUB(NOW(), INTERVAL 20 HOUR), NULL),
(5, 3, 1,
 '周末回家又和爸妈吵架了，他们说我在学校肯定没好好学，不然怎么考不进前十。我不想上学了，一进教室就觉得所有人都在看我笑话。晚上经常睡不着，白天上课头疼。',
 '周末回家又和爸妈吵架了，他们说我在学校肯定没好好学，不然怎么考不进前十。我不想上学了，一进教室就觉得所有人都在看我笑话。晚上经常睡不着，白天上课头疼。',
 NULL, 'YELLOW', 62, '[{"rule":"亲子激烈冲突","sentence":"周末回家又和爸妈吵架了"},{"rule":"厌学倾向","sentence":"我不想上学了"},{"rule":"持续失眠","sentence":"晚上经常睡不着"}]', 'POOL', 1, NULL, DATE_SUB(NOW(), INTERVAL 30 HOUR), NULL),
(6, 4, 1,
 '对不起一直给你们写这些。我想睡一个不用醒来的觉。我想了很久，大家没有我会更轻松吧，爸妈也不用再寄钱了。手腕又添了新画，这次没有人发现。这应该是我最后一次写信了，谢谢你们听我说话。',
 '对不起一直给你们写这些。我想睡一个不用醒来的觉。我想了很久，大家没有我会更轻松吧，爸妈也不用再寄钱了。手腕又添了新画，这次没有人发现。这应该是我最后一次写信了，谢谢你们听我说话。',
 NULL, 'RED', 98, '[{"rule":"隐晦自杀意念","sentence":"我想睡一个不用醒来的觉"},{"rule":"无价值感/累赘感","sentence":"大家没有我会更轻松吧"},{"rule":"疑似自伤行为","sentence":"手腕又添了新画"},{"rule":"告别信号","sentence":"这应该是我最后一次写信了"}]', 'CRISIS_HOLD', 1, NULL, DATE_SUB(NOW(), INTERVAL 45 MINUTE), NULL),
(7, 5, 1,
 '有件事我不敢跟老师说。他们几个总在放学堵在楼梯口找我要钱，说不给就打我，还说告诉老师就让我在学校待不下去。现在班里没人敢跟我坐一起。我每天都装病想请假。',
 '有件事我不敢跟老师说。他们几个总在放学堵在楼梯口找我要钱，说不给就打我，还说告诉老师就让我在学校待不下去。现在班里没人敢跟我坐一起。我每天都装病想请假。',
 NULL, 'ORANGE', 82, '[{"rule":"勒索/欺凌威胁","sentence":"总在放学堵在楼梯口找我要钱，说不给就打我"},{"rule":"威胁封口","sentence":"还说告诉老师就让我在学校待不下去"},{"rule":"群体孤立","sentence":"现在班里没人敢跟我坐一起"}]', 'WAIT_REVIEW', 1, NULL, DATE_SUB(NOW(), INTERVAL 330 MINUTE), NULL),
(8, 6, 2,
 '学校的桂花开了，好香呀！我把掉下来的小花捡起来夹在语文书里。老师说县里的中学很大很大，我想去看看。你们见过大海吗？',
 '学校的桂花开了，好香呀！我把掉下来的小花捡起来夹在语文书里。老师说县里的中学很大很大，我想去看看。你们见过大海吗？',
 NULL, 'GREEN', 5, '[]', 'POOL', 0, NULL, DATE_SUB(NOW(), INTERVAL 2 HOUR), NULL),
(9, 7, 2,
 '我这次听写全对啦！同桌借我橡皮没有还我，我有点不开心，但是没关系。晚上爷爷给我烤了红薯。',
 '我这次听写全对啦！同桌借我橡皮没有还我，我有点不开心，但是没关系。晚上爷爷给我烤了红薯。',
 NULL, 'GREEN', 8, '[]', 'DELIVERED', 0, 5, DATE_SUB(NOW(), INTERVAL 144 HOUR), DATE_SUB(NOW(), INTERVAL 136 HOUR)),
(10, 2, 1,
 '下周就要月考了，我一到考试前手心就出汗，晚上睡不着，怕又考砸了让爸妈失望。上次输了球赛，队友会不会都怪我。',
 '下周就要月考了，我一到考试前手心就出汗，晚上睡不着，怕又考砸了让爸妈失望。上次输了球赛，队友会不会都怪我。',
 NULL, 'YELLOW', 50, '[{"rule":"考前焦虑","sentence":"一到考试前手心就出汗"},{"rule":"持续失眠","sentence":"晚上睡不着"}]', 'ASSIGNED', 1, 3, DATE_SUB(NOW(), INTERVAL 12 HOUR), NULL),
(11, 3, 1,
 '有件事想请你们看看。他们总抢我的钱去买零食，还说告诉老师就让我在学校待不下去。我这几天一想到上学心就揪起来，不敢跟家里说。',
 '有件事想请你们看看。他们总抢我的钱去买零食，还说告诉老师就让我在学校待不下去。我这几天一想到上学心就揪起来，不敢跟家里说。',
 NULL, 'ORANGE', 82, '[{"rule":"勒索/欺凌威胁","sentence":"他们总抢我的钱去买零食"},{"rule":"威胁封口","sentence":"还说告诉老师就让我在学校待不下去"}]', 'WAIT_REVIEW', 1, NULL, DATE_SUB(NOW(), INTERVAL 3 HOUR), NULL);

INSERT INTO reply (id, letter_id, volunteer_id, content, image_path, ai_annotations, score, revision_count, created_at) VALUES
(1, 1, 4,
 '小刺猬：读到你画的猫，我好像也看见了那扇洒满阳光的窗台。听起来你这一周有小小的骄傲，也有对奶奶的牵挂，这两种心情都很珍贵。老师说得对，那只猫一定很像——因为画它的人心里装着它。奶奶咳嗽好转，真是个好消息。我画了一只折纸青鸟送给你，愿它替我把祝福捎到你窗前。',
 '/uploads/photos/seed-bird-reply.png',
 '[{"severity":"PRAISE","type":"情感反映","quote":"听起来你这一周有小小的骄傲，也有对奶奶的牵挂","message":"准确的情感反映，让孩子感到被看见","principleRef":"人本主义·积极倾听","spanStart":20,"spanEnd":44},{"severity":"PRAISE","type":"共情式想象","quote":"一定很像","message":"真诚的肯定与看见","principleRef":"积极关注","spanStart":88,"spanEnd":92}]',
 96, 0, DATE_SUB(NOW(), INTERVAL 52 HOUR)),
(2, 2, 4,
 '小刺猬：数学退步让你晚上翻来覆去，挂了电话还哭了很久，听起来你既委屈又很想让爸妈放心。你要懂事，爸妈在外面打工不容易。不过一次测验说明不了什么，你的画那么棒，说明你是个专注的孩子。睡不着的时候，试试把担心的事写在纸上，折成纸飞机放在窗台，明天再打开看看。',
 NULL,
 '[{"severity":"SUGGEST","type":"道德评判","quote":"你要懂事，爸妈在外面打工不容易","message":"说教式回应易引发愧疚与被否定感","principleRef":"非暴力沟通·避免道德评判","rewriteSuggestion":"听起来你既心疼爸妈辛苦，又真的很想他们能多陪陪你，这种矛盾让你心里闷闷的，对吗？"}]',
 78, 1, DATE_SUB(NOW(), INTERVAL 10 HOUR)),
(3, 9, 5,
 '小星星：听写全对，太值得庆祝啦！我听到你有一点点不开心，因为橡皮没有回来——在意自己的东西，是很自然的感受。爷爷的烤红薯一定很甜吧，甜甜的晚上，配甜甜的成绩。',
 NULL,
 '[{"severity":"PRAISE","type":"情感反映","quote":"我听到你有一点点不开心","message":"轻柔命名情绪，符合儿童理解水平","principleRef":"情绪命名·情感反映"}]',
 92, 0, DATE_SUB(NOW(), INTERVAL 136 HOUR));

-- 孩子读信后的心情贴纸（成效闭环）：覆盖率 3/3，其中 1 条需继续跟进
INSERT INTO letter_feedback (letter_id, student_id, mood, note, created_by, created_at) VALUES
(1, 1, 'SUNNY', '孩子说读到信里那只猫，笑了，把太阳贴纸贴在了铅笔盒上。', 1, DATE_SUB(NOW(), INTERVAL 50 HOUR)),
(2, 1, 'RAINY', '读完信有被理解的感觉，但一提到数学还是会紧张，想再聊聊。', 1, DATE_SUB(NOW(), INTERVAL 8 HOUR)),
(9, 7, 'SUNNY', '她把贴纸贴在了作业本上，说烤红薯那段读了两遍。', 2, DATE_SUB(NOW(), INTERVAL 134 HOUR));

INSERT INTO memory_card (student_id, weather, summary_text, key_events, protective_factors) VALUES
(1, '薄雾',
 '小刺猬连续 2 周提到数学退步压力大，晚上入睡困难；和奶奶同住，奶奶近期咳嗽（已好转），非常想念外出务工的父母。非常喜欢画猫，上次被夸奖画作后情绪明显回暖。上次回信提醒：避免“你要懂事”类说教，孩子对“让爸妈失望”高度敏感。',
 '["数学测验退步12名（12月初）","奶奶咳嗽好转（11月下旬）","美术课画猫获老师表扬"]',
 '["兴趣：画画（尤其画猫）","支持人物：奶奶","支持人物：美术老师"]'),
(2, '薄雾',
 '纸飞机是班级篮球队成员，性格开朗、集体荣誉感强。近期面临月考，出现考前紧张与失眠，担心输球后队友责怪。来信曾包含真实姓名与联系方式，已按双盲原则脱敏，回信时注意不引导私下联系。',
 '["班级篮球赛获胜并投进关键球","即将到来的月考"]',
 '["兴趣：篮球","支持资源：班级球队同伴"]'),
(5, '阵雨',
 '铁皮罐头报告疑似持续性校园欺凌：放学被堵楼梯口勒索钱财、遭威胁封口、被群体孤立，已出现装病回避上学行为。个案处于督导复核阶段，志愿者接手时严禁建议“打回去”或“别理他们”，优先肯定其求助勇气。',
 '["反复被勒索钱财","被威胁不得告诉老师","班级内被孤立"]',
 '["保护因子：仍愿意向邮筒求助（求助意愿强）"]'),
(7, '晴空',
 '小星星就读乡镇小学，与爷爷同住，祖孙关系温暖。学业有成就感（听写全对），情绪整体明亮，偶有同伴小摩擦但能自行化解。回信语言需贴合小学低龄段，短句、具体、温暖。',
 '["听写全对","与同桌的小摩擦（橡皮）"]',
 '["支持人物：爷爷","学业成就感"]');

INSERT INTO crisis_case (id, letter_id, student_id, risk_level, status, sop_progress, identity_revealed, triggered_at) VALUES
(1, 6, 4, 'RED', 'OPEN',
 '[{"step":"确认值班督导师接管个案","done":false},{"step":"凭校方安全密钥定位学生身份与所在班级","done":false},{"step":"通知校方心理负责老师当面陪伴，确保学生不独处","done":false},{"step":"评估是否需要联系监护人","done":false},{"step":"必要时转介县域医教结合通道 / 12356 心理援助热线","done":false},{"step":"48小时内回访并记录处置结果","done":false}]',
 0, DATE_SUB(NOW(), INTERVAL 45 MINUTE));

INSERT INTO practice_log (volunteer_id, letter_id, hours, kind, created_at) VALUES
(4, 1, 0.5, '回信实践', DATE_SUB(NOW(), INTERVAL 52 HOUR)),
(4, 2, 0.5, '回信实践', DATE_SUB(NOW(), INTERVAL 10 HOUR)),
(5, 9, 0.5, '回信实践', DATE_SUB(NOW(), INTERVAL 136 HOUR));
