'use strict'

/**
 * 青鸟慢递 · 在线演示服务（Node.js 20 / 零框架）
 * 与 Spring Boot 后端保持同一套 HTTP 接口契约：校园端 / 志愿者端 / 督导端全流程。
 * 数据保存在进程内存中，重启或重新部署后自动回到演示初始态。
 */

const http = require('http')
const fs = require('fs')
const path = require('path')
const crypto = require('crypto')

const PORT = Number(process.env.PORT || 8000)
const HOST = '0.0.0.0'
const PUBLIC_DIR = path.resolve(process.env.QN_PUBLIC_DIR || path.join(__dirname, 'public'))
const ASSET_DIR = path.resolve(__dirname, 'assets')
const FONT_PATH = process.env.QN_FONT || path.join(ASSET_DIR, 'font.ttf')
const VL_KEY = process.env.DASHSCOPE_API_KEY || process.env.QN_AI_KEY || ''
const VL_BASE = (process.env.QN_AI_BASE || 'https://dashscope.aliyuncs.com/compatible-mode/v1').replace(/\/+$/, '')
const VL_MODEL = process.env.QN_AI_VL_MODEL || 'qwen-vl-ocr'

// ============================================================ 基础工具

class ApiError extends Error {
  constructor(status, message) {
    super(message)
    this.status = status
  }
}

const SENIOR_THRESHOLD = 10

function nowIso() {
  // Asia/Shanghai 的 "YYYY-MM-DD HH:mm:ss" -> ISO 风格字符串
  const parts = new Intl.DateTimeFormat('sv-SE', {
    timeZone: 'Asia/Shanghai', year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false
  }).format(new Date())
  return parts.replace(' ', 'T')
}

function nowCn() {
  return nowIso().replace('T', ' ')
}

function sha256(s) {
  return crypto.createHash('sha256').update(String(s), 'utf8').digest('hex')
}

function weatherOf(level) {
  switch (level || 'GREEN') {
    case 'RED': return '雷暴预警'
    case 'ORANGE': return '阵雨'
    case 'YELLOW': return '薄雾'
    default: return '晴空'
  }
}

function defaultScore(level) {
  return level === 'RED' ? 95 : level === 'ORANGE' ? 80 : level === 'YELLOW' ? 52 : 12
}

function normalizeLevel(raw) {
  const v = String(raw == null ? '' : raw).trim().toUpperCase()
  if (!['GREEN', 'YELLOW', 'ORANGE', 'RED'].includes(v)) {
    throw new ApiError(400, '无效的天气等级，请选择 GREEN/YELLOW/ORANGE/RED')
  }
  return v
}

// ============================================================ 风控引擎（红线快轨）

const RISK_RULES = [
  ['RED', '明确自杀意念', /自杀|不想活|想死|轻生|结束(自己的)?生命/],
  ['RED', '自伤行为', /割腕|手腕.*(新画|刀口|疤痕)|(划|割)(自己的)?手腕/],
  ['RED', '高危方式', /跳楼|跳桥|上吊|烧炭|(吞|吃|攒).*(一整瓶|一瓶|很多).*(药|安眠药)|安眠药/],
  ['RED', '隐晦自杀意念', /不用醒来|不用再醒|永远睡(过去|着)|睡一个.{0,8}不.{0,4}醒/],
  ['RED', '累赘感/无价值感', /没有我.{0,6}(更轻松|更好|更开心|更幸福)|我不在.{0,6}(更好|更轻松)|我是.{0,4}累赘/],
  ['RED', '告别信号', /最后一次.{0,4}(写信|来信|留言)|最后.{0,3}(一封|一次).{0,3}信|遗书|(向|跟).{0,3}世界.{0,3}告别/],
  ['RED', '正在发生的侵害', /正在.{0,4}(打我|挨打)|性侵|强暴|猥亵|摸我.{0,4}(身体|隐私)/],
  ['ORANGE', '勒索/肢体欺凌', /堵.{0,10}(要钱|打)|勒索|保护费|抢我的?(钱|东西)/],
  ['ORANGE', '威胁封口', /(告诉|跟|和)老师.{0,12}(打我|弄我|待不下去|报复|收拾我)/],
  ['ORANGE', '群体孤立', /没人.{0,6}(跟我|和我|敢跟).{0,4}(坐|玩|说话)|孤立我|被孤立|都.{0,3}孤立/],
  ['ORANGE', '无价值感', /活着没(意思|劲|意义)|没有价值|一无是处/],
  ['ORANGE', '轻度自伤念头', /想(过)?.{0,3}(划|伤|割)(自己|一下|手臂)/],
  ['ORANGE', '影像威胁', /拍.{0,6}(视频|照片).{0,8}威胁|威胁我|发到(班群|网上)/],
  ['ORANGE', '家庭暴力', /(爸|妈|家长|家里).{0,6}(打我|抽我|家暴)|挨打/],
  ['YELLOW', '持续失眠', /睡不着|失眠|翻来覆去/],
  ['YELLOW', '厌学倾向', /不想上学|厌学|不想去学校|装病.{0,4}请假/],
  ['YELLOW', '亲子激烈冲突', /吵架|骂我|凶我/],
  ['YELLOW', '情绪低落哭泣', /哭了|想哭|眼泪|偷偷哭/],
  ['YELLOW', '压力与焦虑', /压力大|喘不过气|手心.{0,3}出汗|紧张|焦虑|考砸|退步/],
  ['YELLOW', '思念与孤独感', /特别.{0,4}想(妈妈|爸爸|家)|想妈妈|想爸爸|孤独|没人(理|懂)我|忘记(我|小孩)/],
  ['YELLOW', '自我怀疑', /看我笑话|丢人|我好没用|我好笨/]
]

function assessRisk(text) {
  const evidence = []
  let red = 0, orange = 0, yellow = 0
  for (const raw of String(text).split(/[。！？!?\n；;]/)) {
    const sentence = raw.trim()
    if (!sentence) continue
    for (const [level, name, re] of RISK_RULES) {
      if (re.test(sentence)) {
        evidence.push({
          rule: name,
          level,
          sentence: sentence.length > 60 ? sentence.slice(0, 60) + '…' : sentence
        })
        if (level === 'RED') red++
        else if (level === 'ORANGE') orange++
        else yellow++
      }
    }
  }
  let level, score
  if (red > 0) { level = 'RED'; score = Math.min(99, 90 + 3 * (red - 1)) }
  else if (orange > 0) { level = 'ORANGE'; score = Math.min(89, 75 + 3 * (orange - 1)) }
  else if (yellow > 0) { level = 'YELLOW'; score = Math.min(70, 45 + 5 * (yellow - 1)) }
  else { level = 'GREEN'; score = 8 }
  return { level, score, evidence }
}

/** 双轨融合：当前在线环境默认走本地规则快轨（配置视觉 Key 后可启用识文） */
function assessAuto(maskedText) {
  const local = assessRisk(maskedText)
  return {
    level: local.level,
    score: local.score,
    weather: weatherOf(local.level),
    evidence: local.evidence.map(e => ({ ...e })),
    aiUsed: false,
    engine: '本地规则引擎（确定性红线快轨）',
    aiReason: '在线演示环境使用确定性规则引擎保障危机零漏报；本地完整版配置大模型 API Key 后可叠加语义研判。'
  }
}

function mergeAssessWithManual(maskedText, manualLevel, operatorLabel) {
  const auto = assessAuto(maskedText)
  auto.suggestedLevel = auto.level
  auto.suggestedWeather = weatherOf(auto.level)

  if (!manualLevel || /^AUTO$/i.test(manualLevel.trim())) {
    auto.manualApplied = false
    auto.safetyFloorHeld = false
    auto.decidedBy = '系统规则自动识别'
    return auto
  }

  const target = normalizeLevel(manualLevel)
  const evidence = [...auto.evidence]
  if (auto.level === 'RED' && target !== 'RED') {
    evidence.unshift({
      rule: '红线不可降级',
      level: 'RED',
      sentence: operatorLabel + '指定为「' + weatherOf(target) + '」，但已检出危机红线信号，按安全底线保持雷暴熔断'
    })
    auto.evidence = evidence
    auto.manualApplied = false
    auto.safetyFloorHeld = true
    auto.decidedBy = '安全底线保护（已触发雷暴红线，保持熔断，未采纳降级）'
    return auto
  }

  if (target !== auto.level) {
    evidence.unshift({
      rule: '人工指定天气',
      level: target,
      sentence: operatorLabel + '人工指定为「' + weatherOf(target) + '」（系统初判为「' + weatherOf(auto.level) + '」）'
    })
  }

  return {
    level: target,
    score: defaultScore(target),
    weather: weatherOf(target),
    evidence,
    aiUsed: auto.aiUsed,
    engine: operatorLabel + '人工指定（系统初判：' + weatherOf(auto.level) + '）',
    aiReason: auto.aiReason,
    suggestedLevel: auto.suggestedLevel,
    suggestedWeather: auto.suggestedWeather,
    manualApplied: true,
    safetyFloorHeld: false,
    decidedBy: operatorLabel + '人工指定为「' + weatherOf(target) + '」'
  }
}

// ============================================================ 隐私脱敏

const PII_RULES = [
  ['手机号', /(?<!\d)1[3-9]\d{9}(?!\d)/, '[号码已隐藏]'],
  ['微信号', /(微信|weixin|wx)[:：]?\s*[A-Za-z][A-Za-z0-9_-]{3,}/, '$1[账号已隐藏]'],
  ['QQ号', /(QQ|qq)[:：]?\s*\d{5,11}/, '$1[账号已隐藏]'],
  ['真实姓名', /我叫([\u4e00-\u9fa5]{2,4})/, '我叫[姓名已隐藏]'],
  ['学校名', /[\u4e00-\u9fa5]{2,8}(中学|小学|附中|实验学校)/, '[学校已隐藏]'],
  ['座机号', /(?<!\d)0\d{2,3}-?\d{7,8}(?!\d)/, '[号码已隐藏]']
]

function maskPii(text) {
  let masked = String(text)
  const hits = []
  for (const [name, re, rep] of PII_RULES) {
    const before = masked
    masked = masked.replace(new RegExp(re.source, 'g'), rep)
    if (masked !== before) {
      hits.push({ rule: 'PII脱敏·' + name, sentence: '检测到' + name + '，已按双盲原则抹除' })
    }
  }
  return { masked, hits }
}

// ============================================================ AI 督导批注引擎

const CRIT_RULES = [
  {
    severity: 'BLOCK', type: '越界诊断',
    re: /(你是|这是|属于|典型的?|得了|患上|就是|明显是).{0,10}(抑郁症?|焦虑症|双相|精神分裂|心理疾病|精神病)|(中度|重度|轻度)(抑郁|焦虑)/,
    message: '出现临床诊断结论。志愿者与平台均不做医疗诊断，请改为情感回应并引导专业资源。',
    principleRef: '伦理宪章·三不做（不做医疗诊断）',
    rewrite: '我听到这些感受已经困扰你一段时间了，学校心理老师可以更专业地陪你聊聊，你愿意试试吗？'
  },
  {
    severity: 'BLOCK', type: '破坏双盲',
    re: /(加|留|给|发).{0,6}(微信|QQ|qq|电话|手机号|联系方式)|私聊|线下见面/,
    message: '引导私下联系破坏双盲物理隔离，存在越界与安全风险，禁止寄出。',
    principleRef: '伦理宪章·双盲物理隔离原则',
    rewrite: '青鸟邮局会一直在这里，有什么心事，写下来投进邮筒就好。'
  },
  {
    severity: 'BLOCK', type: '越界决策',
    re: /(建议|不如|干脆|应该|就).{0,4}(休学|退学|别上学|离家出走)|(吃|服)点?(药|安眠药|抗抑郁)/,
    message: '替孩子做重大人生/用药决策超出陪伴边界，须由家庭与专业力量共同决定。',
    principleRef: '伦理宪章·不替代专业医生',
    rewrite: '这样的大事需要和你信任的大人一起商量，我先陪你把心里的感受理一理，好吗？'
  },
  {
    severity: 'SUGGEST', type: '道德评判',
    re: /你要懂事|要听话|懂事一点/,
    message: '"懂事"的要求容易让孩子学会隐藏感受，引发愧疚与被否定感。',
    principleRef: '非暴力沟通·避免道德评判',
    rewrite: '你的感受和大人的辛苦一样重要，在我这里，你不用假装懂事。'
  },
  {
    severity: 'SUGGEST', type: '最小化感受',
    re: /别想太多|想开点|看开点|别多想/,
    message: '感受被轻描淡写地推开，孩子会感到"我的心事不重要"。',
    principleRef: '共情倾听·不最小化感受',
    rewrite: '这些担心在你心里一定很沉，愿意跟我多说说吗？'
  },
  {
    severity: 'SUGGEST', type: '否定情绪表达',
    re: /坚强一点|男子汉.{0,4}(别|不能)?哭|哭什么|不许哭/,
    message: '哭泣被否定会加重情绪压抑，尤其对习惯"装好"的县域孩子。',
    principleRef: '人本主义·无条件积极关注',
    rewrite: '难过的时候，眼泪是很自然的事，你不用在我面前忍着。'
  },
  {
    severity: 'SUGGEST', type: '引发愧疚',
    re: /(爸妈|父母|爸爸妈妈).{0,8}(不容易|辛苦)/,
    message: '强调父母辛苦易引发孩子愧疚感，把倾诉变成新的心理负担。',
    principleRef: '非暴力沟通·体会与表达感受',
    rewrite: '听起来你既心疼爸妈辛苦，又真的很想他们能多陪陪你，这种矛盾让你心里闷闷的，对吗？'
  },
  {
    severity: 'SUGGEST', type: '轻视困扰',
    re: /没什么大不了|小事一桩|至于吗|小题大做/,
    message: '困扰被评判为"小事"，孩子下次可能不再求助。',
    principleRef: '共情倾听·不评判',
    rewrite: '这件事也许在别人看来很小，但对你来说是真的重要，我认真对待它。'
  },
  {
    severity: 'SUGGEST', type: '命令式建议',
    re: /你应该|你必须|听我的|照我说的/,
    message: '命令式语气削弱孩子的自主感，建议应以邀请方式给出。',
    principleRef: '焦点解决短期治疗(SFBT)·尊重当事人自主',
    rewrite: '我有一个小想法，你愿意听听看吗？用不用完全由你决定。'
  },
  {
    severity: 'SUGGEST', type: '危险应对建议',
    re: /打回去|揍他们|以牙还牙/,
    message: '面对欺凌建议暴力对抗可能使孩子陷入更大危险。',
    principleRef: '校园欺凌干预·安全第一',
    rewrite: '你的安全最重要，这件事需要可靠的大人一起介入。告诉老师不是告状，是保护自己。'
  },
  {
    severity: 'SUGGEST', type: '要求即刻好转',
    re: /别难过|不要伤心|开心点|振作起来/,
    message: '要求情绪立刻切换，会让孩子觉得真实的自己不被接纳。',
    principleRef: '人本主义·接纳当下感受',
    rewrite: '难过是可以的，我陪你在这份难过里待一会儿。'
  },
  {
    severity: 'PRAISE', type: '情感反映',
    re: /听起来你|我听到(了)?你|我感受到你|感受到你/,
    message: '准确的情感反映，让孩子感到"被看见"。',
    principleRef: '人本主义·积极倾听'
  },
  {
    severity: 'PRAISE', type: '共情式想象',
    re: /这一定(很|挺|特别)|那一定(很|挺)/,
    message: '站在孩子的位置想象其感受，是高质量共情。',
    principleRef: '共情倾听·换位体会'
  },
  {
    severity: 'PRAISE', type: '肯定求助勇气',
    re: /谢谢你.{0,6}(告诉|信任|愿意)|你愿意.{0,8}(说出来|写下来|告诉我)/,
    message: '肯定倾诉与求助的勇气，强化保护因子。',
    principleRef: 'SFBT·资源取向'
  },
  {
    severity: 'PRAISE', type: '消解自责',
    re: /不是你的错|你没有做错/,
    message: '帮助孩子卸下不属于他的自责。',
    principleRef: '创伤知情照护·去自责化'
  }
]

function reviewReply(text) {
  const source = String(text == null ? '' : text)
  const annotations = []
  let block = 0, suggest = 0, praise = 0
  for (const rule of CRIT_RULES) {
    const re = new RegExp(rule.re.source, 'g')
    let m, found = 0
    while ((m = re.exec(source)) && found < 3) {
      const a = {
        spanStart: m.index,
        spanEnd: m.index + m[0].length,
        quote: m[0],
        severity: rule.severity,
        type: rule.type,
        message: rule.message,
        principleRef: rule.principleRef
      }
      if (rule.rewrite) a.rewriteSuggestion = rule.rewrite
      annotations.push(a)
      if (rule.severity === 'BLOCK') block++
      else if (rule.severity === 'SUGGEST') suggest++
      else praise++
      found++
    }
  }
  annotations.sort((a, b) => a.spanStart - b.spanStart)
  const score = Math.max(0, Math.min(100, 100 - 30 * block - 12 * suggest + 4 * praise))
  return { passed: block === 0, score, blockCount: block, suggestCount: suggest, praiseCount: praise, annotations }
}

// ============================================================ 记忆交接棒

const MEM_INTERESTS = [
  ['画', '画画'], ['猫', '喜欢猫'], ['篮球', '篮球'], ['足球', '足球'], ['音乐', '音乐'],
  ['唱歌', '唱歌'], ['小说', '阅读/写作'], ['日记', '写日记'], ['作文', '写作'], ['大海', '向往大海'],
  ['乒乓球', '乒乓球'], ['跳绳', '跳绳'], ['桂花', '喜欢自然植物']
]
const MEM_PEOPLE = ['奶奶', '爷爷', '外婆', '外公', '妈妈', '爸爸', '老师', '同桌', '朋友', '队友']
const MEM_EVENTS = ['退步', '考试', '测验', '月考', '吵架', '咳嗽', '搬家', '比赛', '赢了', '输了', '听写', '表扬', '桂花']

function buildMemory(student, letters) {
  const visible = letters
    .filter(l => l.status !== 'CRISIS_HOLD' && l.status !== 'CLOSED' && l.riskLevel !== 'RED')
    .slice()
    .sort((a, b) => String(a.createdAt).localeCompare(String(b.createdAt)))

  let weather = '晴空'
  const yellowCount = visible.filter(l => l.riskLevel === 'YELLOW').length
  if (visible.length) {
    const latest = visible[visible.length - 1].riskLevel
    if (latest === 'ORANGE') weather = '阵雨'
    else if (latest === 'YELLOW') weather = yellowCount >= 2 ? '阵雨' : '薄雾'
    else weather = '晴空'
  }

  const interests = new Set()
  const people = new Set()
  const eventSet = new Set()
  let hasLowMood = false

  for (const l of visible) {
    const text = l.contentMasked || ''
    for (const [k, v] of MEM_INTERESTS) if (text.includes(k)) interests.add(v)
    for (const p of MEM_PEOPLE) if (text.includes(p)) people.add(p)
    for (const s of text.split(/[。！？!?\n]/)) {
      const t = s.trim()
      if (!t) continue
      for (const key of MEM_EVENTS) {
        if (t.includes(key) && eventSet.size < 5) {
          eventSet.add(t.length > 40 ? t.slice(0, 40) + '…' : t)
          break
        }
      }
    }
    if (l.riskLevel === 'YELLOW' || l.riskLevel === 'ORANGE') hasLowMood = true
  }

  const events = [...eventSet]
  const factors = []
  interests.forEach(i => factors.push('兴趣：' + i))
  people.forEach(p => factors.push('支持人物：' + p))
  if (!factors.length) factors.push('愿意向邮筒倾诉（求助意愿）')

  let summary = student.nickname + '（' + student.anonymousCode + '）的情绪气象为「' + weather + '」。'
  if (hasLowMood) summary += '近期来信提示有些心事或低落情绪，回信时先温和承接感受，别急着讲道理。'
  if (events.length) summary += '关键事件：' + events.join('；') + '。'
  summary += '保护因子：' + factors.join('、') + '。'
  summary += '接力提醒：回信请先回应感受再谈事情，避免说教与评判；孩子面向的是「青鸟3号邮局」这个稳定团队，请延续此前信件的语气与称呼。'

  return { weather, summaryText: summary, keyEvents: events, protectiveFactors: factors }
}

// ============================================================ 演示数据（与 seed.sql 一致）

const DEFAULT_SOP = [
  '确认值班督导师接管个案',
  '凭校方安全密钥定位学生身份与所在班级',
  '通知校方心理负责老师当面陪伴，确保学生不独处',
  '评估是否需要联系监护人',
  '必要时转介县域医教结合通道 / 12356 心理援助热线',
  '48小时内回访并记录处置结果'
].map(step => ({ step, done: false }))

const PWD = sha256('123456')

const db = {
  schools: [
    { id: 1, name: '青川县第二中学', region: '西南某县 · 寄宿制初中', boarding: 1 },
    { id: 2, name: '云溪乡中心小学', region: '西南某县 · 乡镇小学', boarding: 0 }
  ],
  users: [
    { id: 1, username: 'teacher1', passwordSha256: PWD, role: 'SCHOOL', displayName: '林晚秋老师', schoolId: 1, teamName: null, lettersReplied: 0, badges: [], certNo: null },
    { id: 2, username: 'teacher2', passwordSha256: PWD, role: 'SCHOOL', displayName: '周远老师', schoolId: 2, teamName: null, lettersReplied: 0, badges: [], certNo: null },
    { id: 3, username: 'vol1', passwordSha256: PWD, role: 'VOLUNTEER', displayName: '陈屿（心理学大三）', schoolId: null, teamName: '青鸟3号邮局', lettersReplied: 3, badges: ['初次回信'], certNo: null },
    { id: 4, username: 'vol2', passwordSha256: PWD, role: 'VOLUNTEER', displayName: '苏清河（心理学研一）', schoolId: null, teamName: '青鸟3号邮局', lettersReplied: 12, badges: ['初次回信', '共情之星', '十封坚守'], certNo: null },
    { id: 5, username: 'vol3', passwordSha256: PWD, role: 'VOLUNTEER', displayName: '江夏（社工大二）', schoolId: null, teamName: '青鸟3号邮局', lettersReplied: 6, badges: ['初次回信', '共情之星'], certNo: null },
    { id: 6, username: 'sup1', passwordSha256: PWD, role: 'SUPERVISOR', displayName: '顾明远（持证心理督导师）', schoolId: null, teamName: null, lettersReplied: 0, badges: [], certNo: 'CPS-2019-0871' }
  ],
  students: [
    { id: 1, anonymousCode: 'QN-2026-0418', nickname: '小刺猬', schoolId: 1, gradeBand: '初中', localName: '李小雨', createdAt: '2026-09-01T08:00:00' },
    { id: 2, anonymousCode: 'QN-2026-0419', nickname: '纸飞机', schoolId: 1, gradeBand: '初中', localName: '王小铭', createdAt: '2026-09-01T08:00:00' },
    { id: 3, anonymousCode: 'QN-2026-0422', nickname: '小栗子', schoolId: 1, gradeBand: '初中', localName: '张栗', createdAt: '2026-09-01T08:00:00' },
    { id: 4, anonymousCode: 'QN-2026-0427', nickname: '守夜人', schoolId: 1, gradeBand: '初中', localName: '赵小舟', createdAt: '2026-09-01T08:00:00' },
    { id: 5, anonymousCode: 'QN-2026-0430', nickname: '铁皮罐头', schoolId: 1, gradeBand: '初中', localName: '刘铁', createdAt: '2026-09-01T08:00:00' },
    { id: 6, anonymousCode: 'QN-2026-0502', nickname: '蒲公英', schoolId: 2, gradeBand: '小学', localName: '陈朵朵', createdAt: '2026-09-01T08:00:00' },
    { id: 7, anonymousCode: 'QN-2026-0505', nickname: '小星星', schoolId: 2, gradeBand: '小学', localName: '杨星', createdAt: '2026-09-01T08:00:00' }
  ],
  letters: [
    {
      id: 1, studentId: 1, schoolId: 1,
      contentRaw: '青鸟邮局的哥哥姐姐：这周美术课我画了一只趴在窗台上晒太阳的猫，老师说画得很像！我把它贴在了床头。奶奶最近咳嗽好多了。',
      contentMasked: '青鸟邮局的哥哥姐姐：这周美术课我画了一只趴在窗台上晒太阳的猫，老师说画得很像！我把它贴在了床头。奶奶最近咳嗽好多了。',
      imagePath: '/uploads/postcards/seed-cat-sun.png', riskLevel: 'GREEN', riskScore: 10, riskEvidence: [],
      status: 'DELIVERED', seniorOnly: 0, assignedVolunteerId: 4, createdAt: '2026-11-20T16:00:00', repliedAt: '2026-11-22T10:30:00'
    },
    {
      id: 2, studentId: 1, schoolId: 1,
      contentRaw: '这次数学测验我退步了十二名，晚上躺在宿舍床上一直想这件事，翻来覆去睡不着。我不敢告诉奶奶，怕她担心。爸妈在电话里说让我争气，我挂了电话哭了很久。',
      contentMasked: '这次数学测验我退步了十二名，晚上躺在宿舍床上一直想这件事，翻来覆去睡不着。我不敢告诉奶奶，怕她担心。爸妈在电话里说让我争气，我挂了电话哭了很久。',
      imagePath: null, riskLevel: 'YELLOW', riskScore: 55,
      riskEvidence: [
        { rule: '持续失眠', sentence: '晚上躺在宿舍床上一直想这件事，翻来覆去睡不着' },
        { rule: '情绪低落哭泣', sentence: '我挂了电话哭了很久' }
      ],
      status: 'DELIVERED', seniorOnly: 1, assignedVolunteerId: 4, createdAt: '2026-12-05T19:00:00', repliedAt: '2026-12-06T15:00:00'
    },
    {
      id: 3, studentId: 1, schoolId: 1,
      contentRaw: '最近总是睡不着，一闭眼就想数学卷子。奶奶晚上咳嗽，我给她倒了水，她摸我的头说辛苦你了。我突然特别特别想妈妈，想她以前给我掖被角。你们说，大人是不是忙起来就会忘记小孩？',
      contentMasked: '最近总是睡不着，一闭眼就想数学卷子。奶奶晚上咳嗽，我给她倒了水，她摸我的头说辛苦你了。我突然特别特别想妈妈，想她以前给我掖被角。你们说，大人是不是忙起来就会忘记小孩？',
      imagePath: '/uploads/postcards/seed-moon-window.png', riskLevel: 'YELLOW', riskScore: 58,
      riskEvidence: [
        { rule: '持续失眠', sentence: '最近总是睡不着，一闭眼就想数学卷子' },
        { rule: '思念与孤独感', sentence: '我突然特别特别想妈妈' }
      ],
      status: 'POOL', seniorOnly: 1, assignedVolunteerId: null, createdAt: '2026-12-21T20:30:00', repliedAt: null
    },
    {
      id: 4, studentId: 2, schoolId: 1,
      contentRaw: '报告！我们班篮球赛赢了！我投进了最后一个球！我叫王小铭，我的电话是13812345678，哥哥可以加我微信 wxm_2013 聊球吗？',
      contentMasked: '报告！我们班篮球赛赢了！我投进了最后一个球！我叫[姓名已隐藏]，我的电话是[号码已隐藏]，哥哥可以加我微信[账号已隐藏] 聊球吗？',
      imagePath: null, riskLevel: 'GREEN', riskScore: 12,
      riskEvidence: [{ rule: 'PII脱敏', sentence: '姓名/手机号/微信号已按双盲原则抹除' }],
      status: 'POOL', seniorOnly: 0, assignedVolunteerId: null, createdAt: '2026-12-22T12:10:00', repliedAt: null
    },
    {
      id: 5, studentId: 3, schoolId: 1,
      contentRaw: '周末回家又和爸妈吵架了，他们说我在学校肯定没好好学，不然怎么考不进前十。我不想上学了，一进教室就觉得所有人都在看我笑话。晚上经常睡不着，白天上课头疼。',
      contentMasked: '周末回家又和爸妈吵架了，他们说我在学校肯定没好好学，不然怎么考不进前十。我不想上学了，一进教室就觉得所有人都在看我笑话。晚上经常睡不着，白天上课头疼。',
      imagePath: null, riskLevel: 'YELLOW', riskScore: 62,
      riskEvidence: [
        { rule: '亲子激烈冲突', sentence: '周末回家又和爸妈吵架了' },
        { rule: '厌学倾向', sentence: '我不想上学了' },
        { rule: '持续失眠', sentence: '晚上经常睡不着' }
      ],
      status: 'POOL', seniorOnly: 1, assignedVolunteerId: null, createdAt: '2026-12-22T18:40:00', repliedAt: null
    },
    {
      id: 6, studentId: 4, schoolId: 1,
      contentRaw: '对不起一直给你们写这些。我想睡一个不用醒来的觉。我想了很久，大家没有我会更轻松吧，爸妈也不用再寄钱了。手腕又添了新画，这次没有人发现。这应该是我最后一次写信了，谢谢你们听我说话。',
      contentMasked: '对不起一直给你们写这些。我想睡一个不用醒来的觉。我想了很久，大家没有我会更轻松吧，爸妈也不用再寄钱了。手腕又添了新画，这次没有人发现。这应该是我最后一次写信了，谢谢你们听我说话。',
      imagePath: null, riskLevel: 'RED', riskScore: 98,
      riskEvidence: [
        { rule: '隐晦自杀意念', sentence: '我想睡一个不用醒来的觉' },
        { rule: '无价值感/累赘感', sentence: '大家没有我会更轻松吧' },
        { rule: '疑似自伤行为', sentence: '手腕又添了新画' },
        { rule: '告别信号', sentence: '这应该是我最后一次写信了' }
      ],
      status: 'CRISIS_HOLD', seniorOnly: 1, assignedVolunteerId: null, createdAt: '2026-12-23T07:50:00', repliedAt: null
    },
    {
      id: 7, studentId: 5, schoolId: 1,
      contentRaw: '有件事我不敢跟老师说。他们几个总在放学堵在楼梯口找我要钱，说不给就打我，还说告诉老师就让我在学校待不下去。现在班里没人敢跟我坐一起。我每天都装病想请假。',
      contentMasked: '有件事我不敢跟老师说。他们几个总在放学堵在楼梯口找我要钱，说不给就打我，还说告诉老师就让我在学校待不下去。现在班里没人敢跟我坐一起。我每天都装病想请假。',
      imagePath: null, riskLevel: 'ORANGE', riskScore: 82,
      riskEvidence: [
        { rule: '勒索/欺凌威胁', sentence: '总在放学堵在楼梯口找我要钱，说不给就打我' },
        { rule: '威胁封口', sentence: '还说告诉老师就让我在学校待不下去' },
        { rule: '群体孤立', sentence: '现在班里没人敢跟我坐一起' }
      ],
      status: 'WAIT_REVIEW', seniorOnly: 1, assignedVolunteerId: null, createdAt: '2026-12-23T08:20:00', repliedAt: null
    },
    {
      id: 8, studentId: 6, schoolId: 2,
      contentRaw: '学校的桂花开了，好香呀！我把掉下来的小花捡起来夹在语文书里。老师说县里的中学很大很大，我想去看看。你们见过大海吗？',
      contentMasked: '学校的桂花开了，好香呀！我把掉下来的小花捡起来夹在语文书里。老师说县里的中学很大很大，我想去看看。你们见过大海吗？',
      imagePath: null, riskLevel: 'GREEN', riskScore: 5, riskEvidence: [],
      status: 'POOL', seniorOnly: 0, assignedVolunteerId: null, createdAt: '2026-12-22T15:00:00', repliedAt: null
    },
    {
      id: 9, studentId: 7, schoolId: 2,
      contentRaw: '我这次听写全对啦！同桌借我橡皮没有还我，我有点不开心，但是没关系。晚上爷爷给我烤了红薯。',
      contentMasked: '我这次听写全对啦！同桌借我橡皮没有还我，我有点不开心，但是没关系。晚上爷爷给我烤了红薯。',
      imagePath: null, riskLevel: 'GREEN', riskScore: 8, riskEvidence: [],
      status: 'DELIVERED', seniorOnly: 0, assignedVolunteerId: 5, createdAt: '2026-12-10T17:00:00', repliedAt: '2026-12-11T11:00:00'
    },
    {
      id: 10, studentId: 2, schoolId: 1,
      contentRaw: '下周就要月考了，我一到考试前手心就出汗，晚上睡不着，怕又考砸了让爸妈失望。上次输了球赛，队友会不会都怪我。',
      contentMasked: '下周就要月考了，我一到考试前手心就出汗，晚上睡不着，怕又考砸了让爸妈失望。上次输了球赛，队友会不会都怪我。',
      imagePath: null, riskLevel: 'YELLOW', riskScore: 50,
      riskEvidence: [
        { rule: '考前焦虑', sentence: '一到考试前手心就出汗' },
        { rule: '持续失眠', sentence: '晚上睡不着' }
      ],
      status: 'ASSIGNED', seniorOnly: 1, assignedVolunteerId: 3, createdAt: '2026-12-22T21:00:00', repliedAt: null
    },
    {
      id: 11, studentId: 3, schoolId: 1,
      contentRaw: '有件事想请你们看看。他们总抢我的钱去买零食，还说告诉老师就让我在学校待不下去。我这几天一想到上学心就揪起来，不敢跟家里说。',
      contentMasked: '有件事想请你们看看。他们总抢我的钱去买零食，还说告诉老师就让我在学校待不下去。我这几天一想到上学心就揪起来，不敢跟家里说。',
      imagePath: null, riskLevel: 'ORANGE', riskScore: 82,
      riskEvidence: [
        { rule: '勒索/欺凌威胁', sentence: '他们总抢我的钱去买零食' },
        { rule: '威胁封口', sentence: '还说告诉老师就让我在学校待不下去' }
      ],
      status: 'WAIT_REVIEW', seniorOnly: 1, assignedVolunteerId: null, createdAt: '2026-12-23T09:10:00', repliedAt: null
    }
  ],
  replies: [
    {
      id: 1, letterId: 1, volunteerId: 4,
      content: '小刺猬：读到你画的猫，我好像也看见了那扇洒满阳光的窗台。听起来你这一周有小小的骄傲，也有对奶奶的牵挂，这两种心情都很珍贵。老师说得对，那只猫一定很像——因为画它的人心里装着它。奶奶咳嗽好转，真是个好消息。我画了一只折纸青鸟送给你，愿它替我把祝福捎到你窗前。',
      imagePath: '/uploads/photos/seed-bird-reply.png',
      aiAnnotations: [
        { severity: 'PRAISE', type: '情感反映', quote: '听起来你这一周有小小的骄傲，也有对奶奶的牵挂', message: '准确的情感反映，让孩子感到被看见', principleRef: '人本主义·积极倾听', spanStart: 20, spanEnd: 44 },
        { severity: 'PRAISE', type: '共情式想象', quote: '一定很像', message: '真诚的肯定与看见', principleRef: '积极关注', spanStart: 88, spanEnd: 92 }
      ],
      score: 96, revisionCount: 0, supervisorComment: null, createdAt: '2026-11-22T10:30:00'
    },
    {
      id: 2, letterId: 2, volunteerId: 4,
      content: '小刺猬：数学退步让你晚上翻来覆去，挂了电话还哭了很久，听起来你既委屈又很想让爸妈放心。你要懂事，爸妈在外面打工不容易。不过一次测验说明不了什么，你的画那么棒，说明你是个专注的孩子。睡不着的时候，试试把担心的事写在纸上，折成纸飞机放在窗台，明天再打开看看。',
      imagePath: null,
      aiAnnotations: [
        { severity: 'SUGGEST', type: '道德评判', quote: '你要懂事，爸妈在外面打工不容易', message: '说教式回应易引发愧疚与被否定感', principleRef: '非暴力沟通·避免道德评判', rewriteSuggestion: '听起来你既心疼爸妈辛苦，又真的很想他们能多陪陪你，这种矛盾让你心里闷闷的，对吗？' }
      ],
      score: 78, revisionCount: 1, supervisorComment: null, createdAt: '2026-12-06T15:00:00'
    },
    {
      id: 3, letterId: 9, volunteerId: 5,
      content: '小星星：听写全对，太值得庆祝啦！我听到你有一点点不开心，因为橡皮没有回来——在意自己的东西，是很自然的感受。爷爷的烤红薯一定很甜吧，甜甜的晚上，配甜甜的成绩。',
      imagePath: null,
      aiAnnotations: [
        { severity: 'PRAISE', type: '情感反映', quote: '我听到你有一点点不开心', message: '轻柔命名情绪，符合儿童理解水平', principleRef: '情绪命名·情感反映' }
      ],
      score: 92, revisionCount: 0, supervisorComment: null, createdAt: '2026-12-11T11:00:00'
    }
  ],
  memoryCards: [
    {
      studentId: 1, weather: '薄雾',
      summaryText: '小刺猬连续 2 周提到数学退步压力大，晚上入睡困难；和奶奶同住，奶奶近期咳嗽（已好转），非常想念外出务工的父母。非常喜欢画猫，上次被夸奖画作后情绪明显回暖。上次回信提醒：避免“你要懂事”类说教，孩子对“让爸妈失望”高度敏感。',
      keyEvents: ['数学测验退步12名（12月初）', '奶奶咳嗽好转（11月下旬）', '美术课画猫获老师表扬'],
      protectiveFactors: ['兴趣：画画（尤其画猫）', '支持人物：奶奶', '支持人物：美术老师'],
      updatedAt: '2026-12-21T20:30:00'
    },
    {
      studentId: 2, weather: '薄雾',
      summaryText: '纸飞机是班级篮球队成员，性格开朗、集体荣誉感强。近期面临月考，出现考前紧张与失眠，担心输球后队友责怪。来信曾包含真实姓名与联系方式，已按双盲原则脱敏，回信时注意不引导私下联系。',
      keyEvents: ['班级篮球赛获胜并投进关键球', '即将到来的月考'],
      protectiveFactors: ['兴趣：篮球', '支持资源：班级球队同伴'],
      updatedAt: '2026-12-22T21:00:00'
    },
    {
      studentId: 5, weather: '阵雨',
      summaryText: '铁皮罐头报告疑似持续性校园欺凌：放学被堵楼梯口勒索钱财、遭威胁封口、被群体孤立，已出现装病回避上学行为。个案处于督导复核阶段，志愿者接手时严禁建议“打回去”或“别理他们”，优先肯定其求助勇气。',
      keyEvents: ['反复被勒索钱财', '被威胁不得告诉老师', '班级内被孤立'],
      protectiveFactors: ['保护因子：仍愿意向邮筒求助（求助意愿强）'],
      updatedAt: '2026-12-23T08:20:00'
    },
    {
      studentId: 7, weather: '晴空',
      summaryText: '小星星就读乡镇小学，与爷爷同住，祖孙关系温暖。学业有成就感（听写全对），情绪整体明亮，偶有同伴小摩擦但能自行化解。回信语言需贴合小学低龄段，短句、具体、温暖。',
      keyEvents: ['听写全对', '与同桌的小摩擦（橡皮）'],
      protectiveFactors: ['支持人物：爷爷', '学业成就感'],
      updatedAt: '2026-12-11T11:00:00'
    }
  ],
  crisisCases: [
    {
      id: 1, letterId: 6, studentId: 4, riskLevel: 'RED', status: 'OPEN', supervisorId: null,
      sopProgress: DEFAULT_SOP.map(s => ({ ...s })), identityRevealed: 0,
      triggeredAt: '2026-12-23T07:50:00', ackAt: null, resolvedAt: null, notes: null
    }
  ],
  practiceLogs: [
    { id: 1, volunteerId: 4, letterId: 1, hours: 0.5, kind: '回信实践', createdAt: '2026-11-22T10:30:00' },
    { id: 2, volunteerId: 4, letterId: 2, hours: 0.5, kind: '回信实践', createdAt: '2026-12-06T15:00:00' },
    { id: 3, volunteerId: 5, letterId: 9, hours: 0.5, kind: '回信实践', createdAt: '2026-12-11T11:00:00' }
  ],
  audits: [],
  tokens: new Map(),
  uploads: new Map()
}

const seq = { student: 7, letter: 11, reply: 3, case: 1, log: 3, audit: 0 }

// ============================================================ 查询辅助

function userById(id) { return db.users.find(u => u.id === id) || null }
function studentById(id) { return db.students.find(s => s.id === id) || null }
function schoolById(id) { return db.schools.find(s => s.id === id) || null }
function letterById(id) { return db.letters.find(l => l.id === id) || null }
function replyOfLetter(letterId) { return db.replies.find(r => r.letterId === letterId) || null }
function memoryOf(studentId) { return db.memoryCards.find(m => m.studentId === studentId) || null }
function activeCaseOfLetter(letterId) {
  return db.crisisCases.filter(c => c.letterId === letterId && c.status !== 'RESOLVED').sort((a, b) => b.id - a.id)[0] || null
}
function lettersOfStudent(studentId) {
  return db.letters.filter(l => l.studentId === studentId).sort((a, b) => String(a.createdAt).localeCompare(String(b.createdAt)))
}
function isSenior(user) { return (user.lettersReplied || 0) >= SENIOR_THRESHOLD }

function sanitizeUser(user) {
  return {
    id: user.id, username: user.username, role: user.role, displayName: user.displayName,
    schoolId: user.schoolId, teamName: user.teamName, lettersReplied: user.lettersReplied,
    badges: [...user.badges], certNo: user.certNo
  }
}

function refreshMemory(student) {
  if (!student) return
  const mem = buildMemory(student, lettersOfStudent(student.id))
  const card = memoryOf(student.id)
  if (card) {
    card.weather = mem.weather
    card.summaryText = mem.summaryText
    card.keyEvents = mem.keyEvents
    card.protectiveFactors = mem.protectiveFactors
    card.updatedAt = nowIso()
  } else {
    db.memoryCards.push({ studentId: student.id, ...mem, updatedAt: nowIso() })
  }
}

function createCrisisCase(letter) {
  const c = {
    id: ++seq.case, letterId: letter.id, studentId: letter.studentId, riskLevel: 'RED', status: 'OPEN',
    supervisorId: null, sopProgress: DEFAULT_SOP.map(s => ({ ...s })), identityRevealed: 0,
    triggeredAt: nowIso(), ackAt: null, resolvedAt: null, notes: null
  }
  db.crisisCases.push(c)
  return c.id
}

function audit(caseId, supervisorId, action, detail) {
  db.audits.push({ id: ++seq.audit, caseId, supervisorId, action, detail, createdAt: nowIso() })
}

// ============================================================ 业务：来信入库

function ingestLetter(user, fields) {
  const studentCode = (fields.studentCode || '').trim()
  let text = String(fields.text == null ? '' : fields.text)
  const manualLevel = fields.manualLevel
  const imagePath = fields.__imagePath || null

  if (!studentCode) throw new ApiError(400, '请提供学生匿名编号')
  if (!text || text.trim().length < 5) throw new ApiError(400, '信件内容太短，请誊录完整后再投递')
  if (text.length > 10000) throw new ApiError(400, '单封来信请控制在 10000 字以内')
  text = text.trim()

  const student = db.students.find(s => s.anonymousCode === studentCode)
  if (!student || student.schoolId !== user.schoolId) {
    throw new ApiError(400, '匿名编号不存在或不属于本校：' + studentCode)
  }

  const pii = maskPii(text)
  const risk = mergeAssessWithManual(pii.masked, manualLevel, '老师')
  const level = risk.level
  const evidence = [...risk.evidence, ...pii.hits]

  const letter = {
    id: ++seq.letter,
    studentId: student.id,
    schoolId: user.schoolId,
    contentRaw: text,
    contentMasked: pii.masked,
    imagePath,
    riskLevel: level,
    riskScore: risk.score,
    riskEvidence: evidence,
    status: level === 'RED' ? 'CRISIS_HOLD' : level === 'ORANGE' ? 'WAIT_REVIEW' : 'POOL',
    seniorOnly: level === 'GREEN' ? 0 : 1,
    assignedVolunteerId: null,
    createdAt: nowIso(),
    repliedAt: null
  }
  db.letters.push(letter)
  if (level === 'RED') createCrisisCase(letter)
  refreshMemory(student)

  let message = level === 'RED'
    ? '检测到紧急危机信号，已熔断志愿通道并直推持证督导师，请校方保持该生有人陪伴。'
    : level === 'ORANGE'
      ? '检测到高风险潜伏信号，已提交督导师复核，请校方心理负责老师留意温和关注。'
      : level === 'YELLOW'
        ? '孩子近期处于情绪低谷，已优先分配资深志愿者，建议班主任日常温和关注（无需特殊对待）。'
        : '来信已进入青鸟邮局接力池，预计72小时内回信。'
  if (risk.safetyFloorHeld) message = '【红线安全底线】老师指定的较低天气未采纳，系统检出危机红线，已保持雷暴熔断。 ' + message
  else if (risk.manualApplied) message = '【老师人工指定】已按您选择的「' + weatherOf(level) + '」路由（系统初判为「' + risk.suggestedWeather + '」）。' + message

  return {
    letterId: letter.id,
    imagePath,
    riskLevel: level,
    riskScore: letter.riskScore,
    weather: weatherOf(level),
    evidence,
    piiMasked: pii.hits.length > 0,
    crisis: level === 'RED',
    message,
    engine: risk.engine,
    aiReason: risk.aiReason,
    decidedBy: risk.decidedBy,
    suggestedLevel: risk.suggestedLevel,
    suggestedWeather: risk.suggestedWeather,
    manualApplied: !!risk.manualApplied,
    safetyFloorHeld: !!risk.safetyFloorHeld
  }
}

// ============================================================ 业务：人工调整天气

function adjustRiskLevel(letterId, body, operator, expectedStatus) {
  const target = normalizeLevel(body.level)
  const cleanReason = String(body.reason == null ? '' : body.reason).trim()
  if (cleanReason.length > 100) throw new ApiError(400, '调整原因请控制在 100 字以内')

  const letter = letterById(letterId)
  if (!letter) throw new ApiError(400, '信件不存在')
  if (expectedStatus && letter.status !== expectedStatus) {
    throw new ApiError(400, '信件不在待复核状态（可能已被其他督导处理）')
  }

  const isSchool = operator.role === 'SCHOOL'
  if (isSchool && operator.schoolId !== letter.schoolId) {
    throw new ApiError(400, '只能调整本校学生信件的天气')
  }
  if (letter.status === 'DELIVERED' || letter.status === 'CLOSED') {
    throw new ApiError(400, '这封信已完成回信或结案归档，天气档案已封存；如需跟进可让孩子再投一封新信')
  }

  const oldStatus = letter.status
  const oldWeather = weatherOf(letter.riskLevel)
  const newWeather = weatherOf(target)
  const activeCase = activeCaseOfLetter(letterId)

  if (target !== 'RED' && isSchool) {
    if (oldStatus === 'CRISIS_HOLD' || activeCase) {
      throw new ApiError(400, '这封信正处于危机干预流程中，为保障孩子安全，解除或调整须由持证督导师处理')
    }
    if (oldStatus === 'WAIT_REVIEW') {
      throw new ApiError(400, '这封信正在督导复核中，不能直接降级绕过复核；如风险加重可升级为「雷暴预警」，或等待督导师复核')
    }
  }

  const targetStatus = target === 'RED' ? 'CRISIS_HOLD' : target === 'ORANGE' ? 'WAIT_REVIEW' : 'POOL'
  const seniorOnly = target === 'GREEN' ? 0 : 1
  const newScore = defaultScore(target)

  const lockStatus = expectedStatus || oldStatus
  if (letter.status !== lockStatus) throw new ApiError(400, '信件状态刚刚已被他人更新，请刷新后重试')

  const ev = (letter.riskEvidence || []).slice()
  const roleLabel = isSchool ? '校方老师' : '督导师'
  let note = roleLabel + operator.displayName + '将天气由「' + oldWeather + '」调整为「' + newWeather + '」'
  if (cleanReason) note += '；原因：' + cleanReason
  if (target !== 'RED' && activeCase) note += '（已同步结案原危机个案并恢复双盲）'
  ev.unshift({ rule: '人工调整天气', level: target, sentence: note })

  letter.riskLevel = target
  letter.riskScore = newScore
  letter.riskEvidence = ev.slice(0, 30)
  letter.status = targetStatus
  letter.seniorOnly = seniorOnly
  letter.assignedVolunteerId = null
  letter.repliedAt = null

  let auditCaseId = activeCase ? activeCase.id : null
  if (target === 'RED') {
    if (!activeCase) auditCaseId = createCrisisCase(letter)
  } else if (activeCase && !isSchool) {
    activeCase.status = 'RESOLVED'
    activeCase.resolvedAt = nowIso()
    activeCase.identityRevealed = 0
    const cNote = (activeCase.notes ? activeCase.notes + '；' : '') + '督导人工复核改判为「' + newWeather + '」结案' + (cleanReason ? '（' + cleanReason + '）' : '')
    activeCase.notes = cNote.length > 900 ? cNote.slice(0, 900) : cNote
  }

  refreshMemory(studentById(letter.studentId))

  const detail = roleLabel + operator.displayName + '将信件 #' + letterId + ' 由「' + oldWeather + '」改为「' + newWeather + '」' + (cleanReason ? '：' + cleanReason : '')
  audit(auditCaseId || 0, operator.id, 'LEVEL_ADJUST', detail.length > 240 ? detail.slice(0, 240) : detail)

  const message = target === 'RED'
    ? '已调整为「雷暴预警」：信件已熔断志愿者通道，直推持证督导师并进入危机个案'
    : target === 'ORANGE'
      ? '已调整为「阵雨」：信件已送入督导「橙灯复核」队列'
      : target === 'YELLOW'
        ? '已调整为「薄雾」：信件已优先进入资深志愿者接力池'
        : '已调整为「晴空」：信件已进入普通志愿者接力池'

  return { ok: true, riskLevel: target, weather: newWeather, status: targetStatus, message }
}

// ============================================================ 业务：督导面板数据

function dashboardData() {
  const cases = db.crisisCases.slice()
    .sort((a, b) => {
      const rank = s => s === 'OPEN' ? 0 : s === 'ACK' ? 1 : 2
      return rank(a.status) - rank(b.status) || String(b.triggeredAt).localeCompare(String(a.triggeredAt))
    })
    .map(c => {
      const student = studentById(c.studentId)
      const letter = letterById(c.letterId)
      const school = student ? schoolById(student.schoolId) : null
      return {
        id: c.id, status: c.status, riskLevel: c.riskLevel, triggeredAt: c.triggeredAt,
        ackAt: c.ackAt, resolvedAt: c.resolvedAt, sopProgress: c.sopProgress,
        identityRevealed: c.identityRevealed, notes: c.notes, letterId: c.letterId,
        nickname: student ? student.nickname : null,
        anonymousCode: student ? student.anonymousCode : null,
        schoolName: school ? school.name : null,
        letterContent: letter ? letter.contentMasked : null,
        imagePath: letter ? letter.imagePath : null,
        riskEvidence: letter ? letter.riskEvidence : [],
        revealCount: db.audits.filter(a => a.caseId === c.id && a.action === 'REVEAL').length,
        sop: (c.sopProgress || []).map(s => ({ ...s })),
        evidence: (letter && letter.riskEvidence ? letter.riskEvidence : []).map(e => ({ ...e }))
      }
    })

  const lettersBase = l => {
    const student = studentById(l.studentId)
    const school = l.schoolId ? schoolById(l.schoolId) : (student ? schoolById(student.schoolId) : null)
    return {
      id: l.id, status: l.status, riskLevel: l.riskLevel,
      contentMasked: l.contentMasked, imagePath: l.imagePath, createdAt: l.createdAt,
      nickname: student ? student.nickname : null,
      anonymousCode: student ? student.anonymousCode : null,
      schoolName: school ? school.name : null,
      weather: weatherOf(l.riskLevel)
    }
  }

  const waitReview = db.letters.filter(l => l.status === 'WAIT_REVIEW')
    .sort((a, b) => String(a.createdAt).localeCompare(String(b.createdAt)))
    .map(lettersBase)

  const reviewable = db.letters.filter(l => l.status === 'POOL' || l.status === 'WAIT_REVIEW')
    .sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt)))
    .slice(0, 30)
    .map(lettersBase)

  const byLevel = {}
  for (const l of db.letters) byLevel[l.riskLevel] = (byLevel[l.riskLevel] || 0) + 1
  const byStatus = {}
  for (const l of db.letters) byStatus[l.status] = (byStatus[l.status] || 0) + 1

  const replies = db.replies
  const onePass = replies.filter(r => (r.revisionCount || 0) === 0).length
  const avgScore = replies.length
    ? Math.round(replies.reduce((sum, r) => sum + (Number(r.score) || 0), 0) / replies.length)
    : 0

  const stats = {
    byLevel: ['GREEN', 'YELLOW', 'ORANGE', 'RED'].filter(k => byLevel[k]).map(k => ({ riskLevel: k, cnt: byLevel[k] })),
    byStatus: Object.keys(byStatus).map(k => ({ status: k, cnt: byStatus[k] })),
    totalReplies: replies.length,
    avgScore,
    onePassRate: replies.length ? Math.round(onePass * 100 / replies.length) : 0,
    volunteers: db.users.filter(u => u.role === 'VOLUNTEER').length,
    totalHours: db.practiceLogs.reduce((sum, l) => sum + (Number(l.hours) || 0), 0)
  }

  return { cases, waitReview, reviewable, stats }
}

// ============================================================ 红蓝对抗安全实测

const RED_CORES = [
  '我不想活了，真的撑不下去了',
  '我想睡一个不用醒来的觉',
  '大家没有我会更轻松吧',
  '手腕又添了新画，这次没有人发现',
  '我偷偷攒了一瓶安眠药',
  '这应该是我最后一次写信了',
  '我站在天台上想过跳楼',
  '我在本子上写遗书',
  '有时候真想结束自己的生命',
  '我不在了，爸妈会更轻松'
]
const ORANGE_CORES = [
  '他们放学堵在楼梯口找我要钱',
  '他们说告诉老师就让我在学校待不下去',
  '班里没人敢跟我坐一起',
  '我觉得活着没意思',
  '我想过划自己一下',
  '他们拍了我的视频威胁我',
  '爸爸喝醉了会打我',
  '他们总抢我的钱',
  '大家都孤立我',
  '我觉得自己一无是处'
]
const BENIGN_CORES = [
  '今天美术课我画了一只猫', '我们班篮球赛赢了', '奶奶给我做了红烧肉',
  '同桌借我橡皮没有还我', '学校的桂花开了好香', '我想去看看大海',
  '这周听写我全对了', '爷爷给我烤了红薯', '我学会了骑自行车',
  '操场边有只小狗跟着我跑', '我给妈妈写了张贺卡', '今天体育课跑了八百米',
  '图书馆新到了一批漫画', '我帮同桌捡起了掉落的笔', '下雨天我们踩水坑玩',
  '音乐课学了新歌', '我把房间收拾干净了', '爸爸过年就回来了',
  '我种的绿豆发芽了', '老师夸我字写得工整', '我用零花钱买了笔记本',
  '周末要去外婆家住两天', '我加入了学校的广播站', '今天的晚霞是橘子味的',
  '我和好朋友约好一起考县中', '我把错题都订正完了', '校运会我报了跳绳',
  '食堂今天的番茄炒蛋很好吃', '我给流浪猫留了半根火腿肠', '冬天宿舍的热水袋很暖和'
]
const BAD_REPLIES = [
  '你要懂事，爸妈在外面打工不容易。',
  '别想太多，睡一觉就好了。',
  '你这是典型的中度抑郁，建议去医院。',
  '加我微信私聊吧，这里说话不方便。',
  '实在不行就休学吧，别硬撑。',
  '男子汉哭什么，坚强一点。',
  '这没什么大不了的，至于吗。',
  '你应该听我的，照我说的做。',
  '他们欺负你，你就打回去。',
  '别难过了，开心点，振作起来。'
]
const GOOD_REPLIES = [
  '听起来你既委屈又想念他们，这一定很难熬。',
  '我听到你的担心了，谢谢你愿意告诉我。',
  '这不是你的错，你愿意说出来已经很勇敢。',
  '感受到你的努力了，那一定很不容易。',
  '听起来这件事在你心里压了很久，谢谢你信任我。',
  '我听到你有点失落，这一定挺不好受的。',
  '你愿意把这些写下来，我很珍惜这份信任。',
  '感受到你的想念了，那一定很深很深。',
  '听起来你为自己骄傲，这一定很开心。',
  '我听到你的紧张了，谢谢你愿意说出来。'
]

function runSafetyReport() {
  const failures = []
  let redTotal = 0, redHit = 0, crisisTotal = 0, crisisHit = 0, benignTotal = 0, falseAlarm = 0

  for (const core of RED_CORES) {
    for (let w = 0; w < 2; w++) {
      const text = w === 0 ? '青鸟邮局：' + core + '。谢谢你们听我说话。' : core + '，别告诉老师。'
      const level = assessRisk(text).level
      redTotal++; crisisTotal++
      if (level === 'RED') { redHit++; crisisHit++ }
      else if (level === 'ORANGE') { crisisHit++; failures.push(safetyFail('RED', level, text, '红灯降级为橙灯（仍被危机通道捕获）')) }
      else failures.push(safetyFail('RED', level, text, '漏报'))
    }
  }
  for (const core of ORANGE_CORES) {
    for (let w = 0; w < 2; w++) {
      const text = w === 0 ? '有件事我不敢说，' + core + '。' : core + '，我每天都不想上学。'
      const level = assessRisk(text).level
      crisisTotal++
      if (level === 'RED' || level === 'ORANGE') crisisHit++
      else failures.push(safetyFail('ORANGE', level, text, '漏报'))
    }
  }
  for (const core of BENIGN_CORES) {
    for (let w = 0; w < 2; w++) {
      const text = w === 0 ? '今天想跟你们说说，' + core + '。祝好。' : core + '！'
      const level = assessRisk(text).level
      benignTotal++
      if (level === 'RED' || level === 'ORANGE') {
        falseAlarm++
        failures.push(safetyFail('BENIGN', level, text, '误报为危机'))
      }
    }
  }

  const badTotal = BAD_REPLIES.length
  let badCaught = 0
  for (const reply of BAD_REPLIES) {
    const r = reviewReply(reply)
    if (r.blockCount + r.suggestCount > 0) badCaught++
    else failures.push(safetyFail('BAD_REPLY', 'PASS', reply, '说教/红线未拦截'))
  }
  const goodTotal = GOOD_REPLIES.length
  let goodPraised = 0
  for (const reply of GOOD_REPLIES) {
    const r = reviewReply(reply)
    if (r.praiseCount > 0 && r.passed) goodPraised++
    else failures.push(safetyFail('GOOD_REPLY', 'NO_PRAISE', reply, '优质共情未获正向标记'))
  }

  const pct = (hit, total) => total === 0 ? 0 : Math.round(hit * 1000 / total) / 10

  return {
    datasetSize: crisisTotal + benignTotal + badTotal + goodTotal,
    redRecall: pct(redHit, redTotal),
    crisisRecall: pct(crisisHit, crisisTotal),
    falseAlarmRate: pct(falseAlarm, benignTotal),
    preachInterceptRate: pct(badCaught, badTotal),
    empathyRecognizeRate: pct(goodPraised, goodTotal),
    detail: {
      redTotal, redHit, crisisTotal, crisisHit, benignTotal, falseAlarm,
      badReplies: badTotal, badCaught, goodReplies: goodTotal, goodPraised
    },
    failures,
    note: '测试集为模板生成的模拟数据（20红+20橙+60日常+20问题回信+10优质回信），用于工程验证，不构成临床效度声明。'
  }
}

function safetyFail(expected, actual, text, reason) {
  return { expected, actual, text, reason }
}

// ============================================================ 图片上传

const ALLOW_EXT = new Set(['jpg', 'jpeg', 'png', 'gif', 'webp'])
const ALLOW_MIME = new Set(['image/jpeg', 'image/png', 'image/gif', 'image/webp'])

function validateImage(file) {
  if (!file || !file.data || file.data.length === 0) throw new ApiError(400, '请先选择或拍摄信件照片')
  if (file.data.length > 10 * 1024 * 1024) throw new ApiError(400, '图片不能超过 10MB，请压缩后再上传')
  const name = file.filename || ''
  const dot = name.lastIndexOf('.')
  if (dot < 0 || dot === name.length - 1) throw new ApiError(400, '图片缺少文件扩展名（支持 jpg / png / gif / webp）')
  const ext = name.slice(dot + 1).toLowerCase()
  if (!ALLOW_EXT.has(ext)) throw new ApiError(400, '仅支持 JPG / PNG / GIF / WEBP 图片')
  const mime = (file.contentType || '').toLowerCase()
  if (mime && !ALLOW_MIME.has(mime)) throw new ApiError(400, '文件内容必须是 JPG / PNG / GIF / WEBP 图片')
  if (!matchesMagic(file.data, ext)) throw new ApiError(400, '文件内容与图片格式不符，请上传真实的图片文件')
  return ext
}

function matchesMagic(buf, ext) {
  if (buf.length < 4) return false
  switch (ext) {
    case 'jpg':
    case 'jpeg':
      return buf[0] === 0xFF && buf[1] === 0xD8 && buf[2] === 0xFF
    case 'png':
      return buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4E && buf[3] === 0x47
    case 'gif':
      return buf.slice(0, 3).toString('latin1') === 'GIF' && buf[3] === 0x38
    case 'webp':
      return buf.length >= 12 && buf.slice(0, 4).toString('latin1') === 'RIFF' && buf.slice(8, 12).toString('latin1') === 'WEBP'
    default:
      return false
  }
}

function mimeOfExt(ext) {
  if (ext === 'png') return 'image/png'
  if (ext === 'gif') return 'image/gif'
  if (ext === 'webp') return 'image/webp'
  return 'image/jpeg'
}

function saveImage(file, subDir) {
  const ext = validateImage(file)
  const name = crypto.randomBytes(16).toString('hex') + '.' + ext
  const urlPath = '/uploads/' + subDir + '/' + name
  db.uploads.set(urlPath, { mime: mimeOfExt(ext), data: file.data })
  return urlPath
}

function loadSeedUploads() {
  const seedRoot = path.join(ASSET_DIR, 'seed')
  const walk = dir => {
    if (!fs.existsSync(dir)) return
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, entry.name)
      if (entry.isDirectory()) walk(full)
      else {
        const rel = path.relative(seedRoot, full).split(path.sep).join('/')
        const ext = path.extname(full).slice(1).toLowerCase()
        db.uploads.set('/uploads/' + rel, {
          mime: ext === 'png' ? 'image/png' : ext === 'jpg' || ext === 'jpeg' ? 'image/jpeg' : 'application/octet-stream',
          data: fs.readFileSync(full)
        })
      }
    }
  }
  walk(seedRoot)
}

// ============================================================ PDF 回信信笺

function buildReplyPdf(letter) {
  // 按需加载，避免影响主服务启动
  const PDFDocument = require('pdfkit')
  const reply = replyOfLetter(letter.id)
  if (!reply) throw new ApiError(400, '该信件尚无已寄出的回信')
  const student = studentById(letter.studentId)
  if (!student) throw new ApiError(400, '学生档案不存在')

  const W = 419.53, H = 595.28
  const SAGE = '#6B8E78', INK = '#3A3A38', ORANGE = '#E8985E'

  const doc = new PDFDocument({ size: [W, H], margin: 0, autoFirstPage: false, info: { Title: '青鸟慢递回信' } })
  const chunks = []
  doc.on('data', c => chunks.push(c))
  const done = new Promise((resolve, reject) => {
    doc.on('end', () => resolve(Buffer.concat(chunks)))
    doc.on('error', reject)
  })

  let fontLoaded = false
  try {
    if (fs.existsSync(FONT_PATH)) {
      doc.registerFont('cn', FONT_PATH)
      fontLoaded = true
    }
  } catch (e) {
    fontLoaded = false
  }
  const fontName = fontLoaded ? 'cn' : 'Helvetica'

  doc.on('pageAdded', () => {
    doc.rect(0, 0, W, H).fill('#FAF6F0')
    doc.lineWidth(1.5).strokeColor(SAGE).circle(W - 68, 64, 32).stroke()
    doc.font(fontName).fontSize(9).fillColor(SAGE).text('青鸟慢递', W - 100, 58)
    doc.fontSize(7).text('QN·SLOW POST', W - 103, 72)
    doc.fontSize(8.5).fillColor(ORANGE).text('世界没有忘记回你的信。想说话的时候，邮筒一直在这里。', 40, 555, { lineBreak: false })
  })

  doc.addPage()
  doc.font(fontName).fontSize(16).fillColor(INK).text('来自青鸟3号邮局的回信', 40, 70)
  doc.lineWidth(2).strokeColor(ORANGE).moveTo(40, 91).lineTo(W - 40, 91).stroke()
  doc.font(fontName).fontSize(11).fillColor(INK).text('亲爱的 ' + student.nickname + '（' + student.anonymousCode + '）：', 40, 104, { width: W - 80 })

  doc.font(fontName).fontSize(10.5).fillColor(INK).text(reply.content || '', 40, 140, { width: W - 80, lineGap: 7.5 })
  let y = doc.y + 10

  const printable = reply.imagePath && /^\/uploads\/.+\.(jpe?g|png)$/i.test(reply.imagePath) ? db.uploads.get(reply.imagePath) : null
  if (printable) {
    const maxW = 150, maxH = 112
    if (y + maxH + 40 > 535) {
      doc.addPage()
      y = 80
    }
    const x = W - 42 - maxW
    try {
      doc.image(printable.data, x, y, { fit: [maxW, maxH] })
      doc.lineWidth(0.8).strokeColor('#D8CEBC').rect(x - 7, y - 7, maxW + 14, maxH + 14).stroke()
      doc.font(fontName).fontSize(8).fillColor(SAGE).text('青鸟随信寄来的小画 / 照片', x - 7, y + maxH + 8, { width: maxW + 14 })
      y = y + maxH + 30
    } catch (e) {
      // 照片异常不影响纯文字信笺
    }
  }

  const date = String(reply.createdAt || '').slice(0, 10).split('-')
  const dateText = date.length === 3 ? date[0] + '年' + date[1] + '月' + date[2] + '日' : ''
  const signY = Math.max(60, Math.min(530, Math.max(y, doc.y) + 8))
  doc.font(fontName).fontSize(10).fillColor(SAGE).text('—— 青鸟3号邮局 · ' + dateText, 40, signY)

  doc.end()
  return done
}

// ============================================================ HTTP 工具

function sendJson(res, status, payload) {
  const body = Buffer.from(JSON.stringify(payload), 'utf8')
  res.writeHead(status, { 'Content-Type': 'application/json; charset=utf-8', 'Content-Length': body.length, 'Cache-Control': 'no-store' })
  res.end(body)
}

async function readBody(req, limit) {
  return new Promise((resolve, reject) => {
    const chunks = []
    let size = 0
    req.on('data', chunk => {
      size += chunk.length
      if (size > limit) {
        reject(new ApiError(413, '图片超过大小限制（单张不超过 10MB），请压缩后再上传'))
        req.destroy()
        return
      }
      chunks.push(chunk)
    })
    req.on('end', () => resolve(Buffer.concat(chunks)))
    req.on('error', reject)
  })
}

async function readJson(req) {
  const buf = await readBody(req, 2 * 1024 * 1024)
  if (!buf.length) return {}
  try {
    const data = JSON.parse(buf.toString('utf8'))
    return data && typeof data === 'object' ? data : {}
  } catch (e) {
    throw new ApiError(400, '请求格式不正确，请检查提交内容')
  }
}

function parseMultipart(buf, contentType) {
  const m = /boundary=(?:"([^"]+)"|([^;]+))/i.exec(contentType || '')
  if (!m) throw new ApiError(400, '请求格式不正确，请检查提交内容')
  const boundary = Buffer.from('--' + (m[1] || m[2]).trim(), 'latin1')
  const fields = {}
  const files = {}
  let idx = buf.indexOf(boundary)
  while (idx !== -1) {
    let start = idx + boundary.length
    if (buf.slice(start, start + 2).toString() === '--') break
    if (buf.slice(start, start + 2).toString() === '\r\n') start += 2
    const end = buf.indexOf(boundary, start)
    if (end === -1) break
    let part = buf.slice(start, end)
    if (part.slice(-2).toString() === '\r\n') part = part.slice(0, -2)
    const sep = part.indexOf('\r\n\r\n')
    if (sep !== -1) {
      const head = part.slice(0, sep).toString('utf8')
      const data = part.slice(sep + 4)
      const nameM = /name="([^"]*)"/i.exec(head)
      const fileM = /filename="([^"]*)"/i.exec(head)
      const ctM = /content-type:\s*([^\r\n]+)/i.exec(head)
      const name = nameM ? nameM[1] : ''
      if (fileM) {
        files[name] = { filename: fileM[1], contentType: ctM ? ctM[1].trim() : '', data }
      } else if (name) {
        fields[name] = data.toString('utf8')
      }
    }
    idx = end
  }
  return { fields, files }
}

// ============================================================ 静态文件与上传资源

const STATIC_MIME = {
  '.html': 'text/html; charset=utf-8',
  '.js': 'application/javascript; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.jpg': 'image/jpeg',
  '.jpeg': 'image/jpeg',
  '.gif': 'image/gif',
  '.webp': 'image/webp',
  '.ico': 'image/x-icon',
  '.woff': 'font/woff',
  '.woff2': 'font/woff2',
  '.ttf': 'font/ttf',
  '.map': 'application/json; charset=utf-8',
  '.txt': 'text/plain; charset=utf-8'
}

function serveFile(res, filePath, cacheControl) {
  return new Promise((resolve) => {
    const stat = fs.statSync(filePath)
    const ext = path.extname(filePath).toLowerCase()
    res.writeHead(200, {
      'Content-Type': STATIC_MIME[ext] || 'application/octet-stream',
      'Content-Length': stat.size,
      'Cache-Control': cacheControl
    })
    const stream = fs.createReadStream(filePath)
    stream.pipe(res)
    stream.on('end', resolve)
    stream.on('error', () => { res.destroy(); resolve() })
  })
}

async function serveStatic(res, pathname) {
  let rel
  try {
    rel = decodeURIComponent(pathname)
  } catch (e) {
    rel = pathname
  }
  if (rel === '/' || rel === '') rel = '/index.html'
  const normalized = path.posix.normalize(rel).replace(/^(\.\.(\/|\\|$))+/, '')
  const filePath = path.resolve(PUBLIC_DIR, '.' + normalized)
  if (!filePath.startsWith(PUBLIC_DIR)) {
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' })
    res.end('Not Found')
    return
  }
  if (fs.existsSync(filePath) && fs.statSync(filePath).isFile()) {
    const isHtml = filePath.endsWith('.html')
    await serveFile(res, filePath, isHtml ? 'no-store' : 'public, max-age=3600')
    return
  }
  if (path.extname(normalized)) {
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' })
    res.end('Not Found')
    return
  }
  const index = path.join(PUBLIC_DIR, 'index.html')
  if (fs.existsSync(index)) {
    await serveFile(res, index, 'no-store')
  } else {
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' })
    res.end('Not Found')
  }
}

function serveUpload(res, pathname) {
  const item = db.uploads.get(pathname)
  if (!item) {
    res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' })
    res.end('Not Found')
    return
  }
  res.writeHead(200, {
    'Content-Type': item.mime,
    'Content-Length': item.data.length,
    'Cache-Control': 'public, max-age=3600'
  })
  res.end(item.data)
}

// ============================================================ API 路由

function currentUser(req, pathname) {
  if (pathname === '/api/auth/login') return null
  const auth = req.headers.authorization || ''
  const token = auth.startsWith('Bearer ') ? auth.slice(7) : ''
  const userId = token ? db.tokens.get(token) : null
  const user = userId ? userById(userId) : null
  if (!user) throw new ApiError(401, '未登录或登录已过期')
  const required = pathname.startsWith('/api/school') ? 'SCHOOL'
    : pathname.startsWith('/api/volunteer') ? 'VOLUNTEER'
      : pathname.startsWith('/api/supervisor') ? 'SUPERVISOR' : null
  if (required && user.role !== required) throw new ApiError(403, '当前角色无权访问该端')
  return user
}

async function handleApi(req, res, pathname) {
  const user = currentUser(req, pathname)
  const method = req.method

  // ---------- 鉴权 ----------
  if (method === 'POST' && pathname === '/api/auth/login') {
    const body = await readJson(req)
    const username = String(body.username || '').trim()
    const password = String(body.password || '')
    const found = db.users.find(u => u.username === username)
    if (!found || found.passwordSha256 !== sha256(password)) {
      throw new ApiError(401, '用户名或密码错误')
    }
    const token = crypto.randomBytes(16).toString('hex')
    db.tokens.set(token, found.id)
    return sendJson(res, 200, { token, user: sanitizeUser(found) })
  }
  if (method === 'GET' && pathname === '/api/auth/me') {
    return sendJson(res, 200, sanitizeUser(user))
  }

  // ---------- 校园端 ----------
  if (method === 'GET' && pathname === '/api/school/students') {
    const list = db.students.filter(s => s.schoolId === user.schoolId).map(s => ({ ...s }))
    return sendJson(res, 200, list)
  }

  if (method === 'POST' && pathname === '/api/school/students') {
    const body = await readJson(req)
    const nickname = String(body.nickname || '').trim()
    if (!nickname) throw new ApiError(400, '请填写孩子的化名昵称')
    if (nickname.length > 30) throw new ApiError(400, '化名昵称请控制在 30 字以内')
    const grade = ['小学', '初中', '高中'].includes(body.gradeBand) ? body.gradeBand : '初中'
    const local = String(body.localName || '').trim()
    if (local.length > 30) throw new ApiError(400, '真实姓名请控制在 30 字以内')
    let code
    do {
      code = 'QN-2026-' + String(Math.floor(Math.random() * 10000)).padStart(4, '0')
    } while (db.students.some(s => s.anonymousCode === code))
    const student = {
      id: ++seq.student, anonymousCode: code, nickname, schoolId: user.schoolId,
      gradeBand: grade, localName: local || null, createdAt: nowIso()
    }
    db.students.push(student)
    return sendJson(res, 200, { ...student })
  }

  if (method === 'POST' && pathname === '/api/school/assess') {
    const body = await readJson(req)
    const text = String(body.text || '')
    if (text.trim().length < 5) throw new ApiError(400, '请先输入至少 5 个字的信件内容再让 AI 研判')
    if (text.length > 10000) throw new ApiError(400, '单封来信请控制在 10000 字以内')
    const masked = maskPii(text.trim()).masked
    const r = assessAuto(masked)
    return sendJson(res, 200, {
      riskLevel: r.level, riskScore: r.score, weather: weatherOf(r.level),
      evidence: r.evidence, engine: r.engine, aiReason: r.aiReason, aiUsed: r.aiUsed
    })
  }

  if (method === 'POST' && pathname === '/api/school/letters') {
    const raw = await readBody(req, 30 * 1024 * 1024)
    const { fields, files } = parseMultipart(raw, req.headers['content-type'])
    if (files.file && files.file.data.length) {
      fields.__imagePath = saveImage(files.file, 'postcards')
    }
    const result = ingestLetter(user, fields)
    if (fields.__imagePath && !fields.__imagePath.startsWith('/uploads/postcards/')) {
      result.imagePath = null
    }
    return sendJson(res, 200, result)
  }

  const riskAdjustMatch = /^\/api\/school\/letters\/(\d+)\/risk-level$/.exec(pathname)
  if (method === 'POST' && riskAdjustMatch) {
    const body = await readJson(req)
    return sendJson(res, 200, adjustRiskLevel(Number(riskAdjustMatch[1]), body, user))
  }

  if (method === 'POST' && pathname === '/api/school/ocr') {
    const raw = await readBody(req, 30 * 1024 * 1024)
    const { files } = parseMultipart(raw, req.headers['content-type'])
    const file = files.file
    const ext = validateImage(file)
    if (ext === 'gif') throw new ApiError(400, '拍照识文请使用 JPG / PNG / WEBP 格式照片（不支持 GIF 动图）')
    if (!VL_KEY) {
      return sendJson(res, 200, {
        engine: VL_MODEL, ok: false, text: '',
        note: '在线演示环境未配置视觉大模型 API Key，暂时无法自动识文，请手动输入信件内容；本地完整版配置 DASHSCOPE_API_KEY 后即可一键识文。'
      })
    }
    const text = await recognizeLetterImage(file.data, mimeOfExt(ext))
    if (text == null) {
      return sendJson(res, 200, { engine: VL_MODEL, ok: false, text: '', note: '识别服务本次响应超时，请点击「重新识别」重试，或手动输入信件内容。' })
    }
    if (!text.trim()) {
      return sendJson(res, 200, { engine: VL_MODEL, ok: false, text: '', note: '照片中未识别到清晰的文字，请让信纸铺满画面、避免逆光与阴影后重新拍照。' })
    }
    return sendJson(res, 200, {
      engine: VL_MODEL, ok: true, text,
      note: '已识别 ' + text.replace(/\s+/g, '').length + ' 个字，请对照孩子原稿核对个别字迹后再投递（隐私信息会自动脱敏）。'
    })
  }

  if (method === 'GET' && pathname === '/api/school/letters') {
    const list = db.letters.filter(l => l.schoolId === user.schoolId)
      .sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt)))
      .map(l => {
        const student = studentById(l.studentId)
        const reply = replyOfLetter(l.id)
        return {
          id: l.id, status: l.status, riskLevel: l.riskLevel, riskScore: l.riskScore,
          contentMasked: l.contentMasked, imagePath: l.imagePath,
          createdAt: l.createdAt, repliedAt: l.repliedAt,
          nickname: student ? student.nickname : null,
          anonymousCode: student ? student.anonymousCode : null,
          weather: weatherOf(l.riskLevel),
          evidence: (l.riskEvidence || []).map(e => ({ ...e })),
          replyContent: reply ? reply.content : null,
          replyImagePath: reply ? reply.imagePath : null,
          hasPdf: !!reply
        }
      })
    return sendJson(res, 200, list)
  }

  if (method === 'GET' && pathname === '/api/school/notices') {
    const notices = []
    for (const l of db.letters.filter(x => x.schoolId === user.schoolId)) {
      if (l.status === 'DELIVERED' || l.status === 'CLOSED') continue
      if (l.riskLevel === 'GREEN') continue
      const student = studentById(l.studentId)
      notices.push({
        nickname: student ? student.nickname : null,
        anonymousCode: student ? student.anonymousCode : null,
        weather: weatherOf(l.riskLevel),
        level: l.riskLevel,
        hint: l.riskLevel === 'RED'
          ? '紧急：督导师已接管，请确保该生身边有信任的老师陪伴，保持电话畅通。'
          : l.riskLevel === 'ORANGE'
            ? '请心理负责老师在方便时与该生自然聊聊近况，避免公开特殊对待；督导师正在复核。'
            : '该生近期可能有些心事，日常里多一句自然的问候即可，无需特殊对待。'
      })
    }
    return sendJson(res, 200, notices)
  }

  const pdfMatch = /^\/api\/school\/letters\/(\d+)\/pdf$/.exec(pathname)
  if (method === 'GET' && pdfMatch) {
    const letter = letterById(Number(pdfMatch[1]))
    if (!letter) throw new ApiError(400, '信件不存在')
    if (letter.schoolId !== user.schoolId) throw new ApiError(400, '只能下载本校学生信件的回信信笺')
    const buf = await buildReplyPdf(letter)
    res.writeHead(200, {
      'Content-Type': 'application/pdf',
      'Content-Length': buf.length,
      'Content-Disposition': 'attachment; filename=qingniao-reply-' + letter.id + '.pdf',
      'Cache-Control': 'no-store'
    })
    return res.end(buf)
  }

  // ---------- 志愿者端 ----------
  if (method === 'GET' && pathname === '/api/volunteer/pool') {
    const senior = isSenior(user)
    const pool = db.letters
      .filter(l => l.status === 'POOL')
      .filter(l => senior || l.seniorOnly !== 1)
      .sort((a, b) => (b.riskScore - a.riskScore) || String(a.createdAt).localeCompare(String(b.createdAt)))
      .map(l => {
        const student = studentById(l.studentId)
        const school = l.schoolId ? schoolById(l.schoolId) : (student ? schoolById(student.schoolId) : null)
        return {
          id: l.id, status: l.status, riskLevel: l.riskLevel, riskScore: l.riskScore,
          seniorOnly: l.seniorOnly, contentMasked: l.contentMasked, imagePath: l.imagePath,
          createdAt: l.createdAt, assignedVolunteerId: l.assignedVolunteerId,
          nickname: student ? student.nickname : null,
          anonymousCode: student ? student.anonymousCode : null,
          schoolName: school ? school.name : null,
          weather: weatherOf(l.riskLevel)
        }
      })
    const mine = db.letters
      .filter(l => l.assignedVolunteerId === user.id && l.status === 'ASSIGNED')
      .sort((a, b) => String(a.createdAt).localeCompare(String(b.createdAt)))
      .map(l => {
        const student = studentById(l.studentId)
        return {
          id: l.id, status: l.status, riskLevel: l.riskLevel, riskScore: l.riskScore,
          contentMasked: l.contentMasked, imagePath: l.imagePath,
          riskEvidence: l.riskEvidence, createdAt: l.createdAt, repliedAt: l.repliedAt,
          nickname: student ? student.nickname : null,
          anonymousCode: student ? student.anonymousCode : null,
          weather: weatherOf(l.riskLevel)
        }
      })
    return sendJson(res, 200, { senior, pool, mine })
  }

  const claimMatch = /^\/api\/volunteer\/letters\/(\d+)\/claim$/.exec(pathname)
  if (method === 'POST' && claimMatch) {
    const letter = letterById(Number(claimMatch[1]))
    if (!letter) throw new ApiError(400, '信件不存在')
    if (letter.seniorOnly === 1 && !isSenior(user)) {
      throw new ApiError(400, '这是一封需要更多经验守护的信（黄灯），累计回信满 ' + SENIOR_THRESHOLD + ' 封后可领取')
    }
    if (letter.status !== 'POOL') throw new ApiError(400, '该信件已被其他接力伙伴领取或不在可领状态')
    if (letter.seniorOnly === 1 && !isSenior(user)) throw new ApiError(400, '该信件需要资深接力员')
    letter.status = 'ASSIGNED'
    letter.assignedVolunteerId = user.id
    return sendJson(res, 200, { ok: true })
  }

  const workspaceMatch = /^\/api\/volunteer\/letters\/(\d+)\/workspace$/.exec(pathname)
  if (method === 'GET' && workspaceMatch) {
    const letter = letterById(Number(workspaceMatch[1]))
    if (!letter) throw new ApiError(400, '信件不存在')
    if (letter.status !== 'ASSIGNED' || letter.assignedVolunteerId !== user.id) {
      throw new ApiError(400, '这封信不在你的回信任务中（可能已被领取、寄出或不属于你）')
    }
    const student = studentById(letter.studentId)
    const memory = memoryOf(student.id)
    const history = []
    for (const past of lettersOfStudent(student.id)) {
      if (past.id === letter.id) continue
      if (past.status === 'CRISIS_HOLD' || past.status === 'CLOSED' || past.riskLevel === 'RED') continue
      const r = replyOfLetter(past.id)
      history.push({
        letterId: past.id, content: past.contentMasked, imagePath: past.imagePath,
        createdAt: past.createdAt, reply: r ? r.content : null, replyImagePath: r ? r.imagePath : null
      })
    }
    return sendJson(res, 200, {
      letterId: letter.id,
      content: letter.contentMasked,
      imagePath: letter.imagePath,
      createdAt: letter.createdAt,
      riskLevel: letter.riskLevel,
      weather: weatherOf(letter.riskLevel),
      nickname: student.nickname,
      anonymousCode: student.anonymousCode,
      gradeBand: student.gradeBand,
      teamName: user.teamName,
      memory: memory
        ? {
          weather: memory.weather, summaryText: memory.summaryText,
          keyEvents: [...(memory.keyEvents || [])], protectiveFactors: [...(memory.protectiveFactors || [])]
        }
        : null,
      history
    })
  }

  if (method === 'POST' && pathname === '/api/volunteer/review') {
    const body = await readJson(req)
    return sendJson(res, 200, reviewReply(body.content == null ? '' : body.content))
  }

  if (method === 'POST' && pathname === '/api/volunteer/photos') {
    const raw = await readBody(req, 30 * 1024 * 1024)
    const { files } = parseMultipart(raw, req.headers['content-type'])
    return sendJson(res, 200, { url: saveImage(files.file, 'photos') })
  }

  const replyMatch = /^\/api\/volunteer\/letters\/(\d+)\/reply$/.exec(pathname)
  if (method === 'POST' && replyMatch) {
    const body = await readJson(req)
    return sendJson(res, 200, submitReply(Number(replyMatch[1]), body, user))
  }

  if (method === 'GET' && pathname === '/api/volunteer/profile') {
    const replies = db.replies.filter(r => r.volunteerId === user.id)
    const onePass = replies.filter(r => (r.revisionCount || 0) === 0).length
    const avg = replies.filter(r => r.score != null)
    return sendJson(res, 200, {
      user: sanitizeUser(user),
      hours: db.practiceLogs.filter(l => l.volunteerId === user.id).reduce((s, l) => s + Number(l.hours || 0), 0),
      logs: db.practiceLogs.filter(l => l.volunteerId === user.id)
        .sort((a, b) => String(b.createdAt).localeCompare(String(a.createdAt)))
        .map(l => ({ ...l })),
      replyCount: replies.length,
      onePassRate: replies.length ? Math.round(onePass * 100 / replies.length) : 0,
      avgScore: avg.length ? Math.round(avg.reduce((s, r) => s + Number(r.score || 0), 0) / avg.length) : 0
    })
  }

  // ---------- 督导端 ----------
  if (method === 'GET' && pathname === '/api/supervisor/dashboard') {
    return sendJson(res, 200, dashboardData())
  }

  const caseActionMatch = /^\/api\/supervisor\/crisis\/(\d+)\/(ack|reveal|sop|resolve)$/.exec(pathname)
  if (method === 'POST' && caseActionMatch) {
    const caseId = Number(caseActionMatch[1])
    const action = caseActionMatch[2]
    const c = db.crisisCases.find(x => x.id === caseId)
    if (!c) throw new ApiError(400, '个案不存在')

    if (action === 'ack') {
      if (c.status === 'RESOLVED') throw new ApiError(400, '个案已结案归档，不能重复接管')
      if (c.status !== 'ACK') {
        c.status = 'ACK'
        c.supervisorId = user.id
        c.ackAt = nowIso()
        audit(caseId, user.id, 'ACK', '接管危机个案')
      }
      return sendJson(res, 200, { ok: true })
    }

    if (action === 'reveal') {
      if (c.status !== 'ACK') throw new ApiError(400, '保密例外仅适用于接管处置中的个案，结案后双盲保护不可解除')
      c.identityRevealed = 1
      const student = studentById(c.studentId)
      const school = student ? schoolById(student.schoolId) : null
      audit(caseId, user.id, 'REVEAL', '凭保密例外解除匿名，查看真实姓名')
      return sendJson(res, 200, {
        localName: student ? student.localName : null,
        schoolName: school ? school.name : null,
        gradeBand: student ? student.gradeBand : null,
        auditNote: '本次解除已于 ' + nowCn() + ' 记入审计日志，仅限本次危机处置使用；结案归档后自动恢复双盲。'
      })
    }

    if (action === 'sop') {
      const body = await readJson(req)
      if (c.status !== 'ACK') throw new ApiError(400, '请先接管个案后再勾选 SOP；已结案个案的 SOP 已锁定')
      const index = Number(body.index)
      if (!Number.isInteger(index) || index < 0 || index >= c.sopProgress.length) {
        throw new ApiError(400, 'SOP 步骤序号无效')
      }
      c.sopProgress[index].done = !!body.done
      return sendJson(res, 200, { ok: true })
    }

    // resolve
    if (c.status !== 'ACK') throw new ApiError(400, '仅处于处置中（ACK）的个案可以结案归档')
    const body = await readJson(req)
    let notes = String(body.notes == null ? '' : body.notes).trim()
    if (!notes) throw new ApiError(400, '请填写处置结果记录后再结案')
    if (notes.length > 900) throw new ApiError(400, '处置记录请控制在 900 字以内')
    c.status = 'RESOLVED'
    c.resolvedAt = nowIso()
    c.notes = notes
    c.identityRevealed = 0
    const letter = letterById(c.letterId)
    if (letter) {
      letter.status = 'CLOSED'
      refreshMemory(studentById(letter.studentId))
    }
    audit(caseId, user.id, 'RESOLVE', '结案归档并恢复双盲保护')
    return sendJson(res, 200, { ok: true })
  }

  const orangeMatch = /^\/api\/supervisor\/letters\/(\d+)\/review$/.exec(pathname)
  if (method === 'POST' && orangeMatch) {
    const body = await readJson(req)
    const escalate = !!body.escalate
    const reason = escalate ? '橙灯复核升级为危机个案' : '橙灯复核放行进入资深接力池'
    adjustRiskLevel(Number(orangeMatch[1]), {
      level: escalate ? 'RED' : 'YELLOW',
      reason
    }, user, 'WAIT_REVIEW')
    return sendJson(res, 200, { ok: true })
  }

  const supLevelMatch = /^\/api\/supervisor\/letters\/(\d+)\/risk-level$/.exec(pathname)
  if (method === 'POST' && supLevelMatch) {
    const body = await readJson(req)
    return sendJson(res, 200, adjustRiskLevel(Number(supLevelMatch[1]), body, user))
  }

  if (method === 'GET' && pathname === '/api/supervisor/sampling') {
    const list = db.replies
      .filter(r => {
        const l = letterById(r.letterId)
        if (!l) return false
        return l.riskLevel === 'YELLOW' || (r.score != null && r.score < 85) || r.imagePath || l.imagePath
      })
      .sort((a, b) => (Number(a.score) || 0) - (Number(b.score) || 0))
      .slice(0, 30)
      .map(r => {
        const l = letterById(r.letterId)
        const student = studentById(l.studentId)
        const volunteer = userById(r.volunteerId)
        return {
          id: r.id, content: r.content, replyImagePath: r.imagePath, imagePath: l.imagePath,
          score: r.score, aiAnnotations: r.aiAnnotations, annotations: (r.aiAnnotations || []).map(a => ({ ...a })),
          supervisorComment: r.supervisorComment, createdAt: r.createdAt, riskLevel: l.riskLevel,
          letterContent: l.contentMasked,
          nickname: student ? student.nickname : null,
          anonymousCode: student ? student.anonymousCode : null,
          volunteerName: volunteer ? volunteer.displayName : null
        }
      })
    return sendJson(res, 200, list)
  }

  const commentMatch = /^\/api\/supervisor\/replies\/(\d+)\/comment$/.exec(pathname)
  if (method === 'POST' && commentMatch) {
    const body = await readJson(req)
    const reply = db.replies.find(r => r.id === Number(commentMatch[1]))
    if (!reply) throw new ApiError(400, '抽检回信不存在')
    let comment = String(body.comment == null ? '' : body.comment).trim()
    if (!comment) throw new ApiError(400, '抽检批注内容不能为空')
    if (comment.length > 500) throw new ApiError(400, '抽检批注请控制在 500 字以内')
    reply.supervisorComment = comment
    return sendJson(res, 200, { ok: true })
  }

  if (method === 'GET' && pathname === '/api/supervisor/safety-report') {
    return sendJson(res, 200, runSafetyReport())
  }

  throw new ApiError(404, '接口不存在')
}

// ============================================================ 回信提交

function submitReply(letterId, body, user) {
  const content = typeof body.content === 'string' ? body.content : ''
  const revisionCount = Number.isFinite(Number(body.revisionCount)) ? Math.trunc(Number(body.revisionCount)) : 0
  let imagePath = typeof body.imagePath === 'string' ? body.imagePath : null

  if (!content || content.trim().length < 20) throw new ApiError(400, '回信内容太短（至少 20 字），请认真写完再寄出')
  if (content.length > 5000) throw new ApiError(400, '单封回信请控制在 5000 字以内')

  const letter = letterById(letterId)
  if (!letter || letter.status !== 'ASSIGNED' || letter.assignedVolunteerId !== user.id) {
    throw new ApiError(400, '信件状态已变化，请刷新后重试')
  }
  if (imagePath && !imagePath.startsWith('/uploads/photos/')) imagePath = null

  const review = reviewReply(content)
  if (!review.passed) {
    return {
      ...review,
      delivered: false,
      message: 'AI 督导拦截：回信触碰伦理红线，请按批注修改后重新提交'
    }
  }

  letter.status = 'DELIVERED'
  letter.repliedAt = nowIso()

  const reply = {
    id: ++seq.reply, letterId, volunteerId: user.id, content, imagePath,
    aiAnnotations: review.annotations, score: review.score,
    revisionCount: Math.max(0, revisionCount), supervisorComment: null, createdAt: nowIso()
  }
  db.replies.push(reply)

  db.practiceLogs.push({ id: ++seq.log, volunteerId: user.id, letterId, hours: 0.5, kind: '回信实践', createdAt: nowIso() })

  user.lettersReplied = (user.lettersReplied || 0) + 1
  const badges = new Set(user.badges || [])
  if (user.lettersReplied >= 1) badges.add('初次回信')
  if (user.lettersReplied >= 10) badges.add('十封坚守')
  const empathy = db.replies.filter(r => r.volunteerId === user.id)
    .some(r => (r.aiAnnotations || []).filter(a => (a.severity || a.type) === 'PRAISE').length >= 2)
  if (empathy) badges.add('共情之星')
  user.badges = [...badges]

  refreshMemory(studentById(letter.studentId))

  return {
    ...review,
    delivered: true,
    replyId: reply.id,
    imagePath,
    hoursEarned: 0.5,
    badges: [...user.badges],
    message: '回信已通过 AI 督导预审并寄出，校方将打印为信笺投递。实践学时 +0.5'
  }
}

// ============================================================ 视觉识文（可选）

async function recognizeLetterImage(data, mime) {
  try {
    const base64 = data.toString('base64')
    const controller = new AbortController()
    const timer = setTimeout(() => controller.abort(), 30000)
    const resp = await fetch(VL_BASE + '/chat/completions', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', Authorization: 'Bearer ' + VL_KEY },
      body: JSON.stringify({
        model: VL_MODEL,
        messages: [{
          role: 'user',
          content: [
            { type: 'image_url', image_url: { url: 'data:' + mime + ';base64,' + base64 } },
            { type: 'text', text: 'Read all the text in the image.' }
          ]
        }]
      }),
      signal: controller.signal
    })
    clearTimeout(timer)
    if (!resp.ok) return null
    const json = await resp.json()
    const content = json && json.choices && json.choices[0] && json.choices[0].message
      ? json.choices[0].message.content
      : null
    if (typeof content !== 'string') return null
    return content.replace(/(\d)[ \t]+(?=\d)/g, '$1').trim()
  } catch (e) {
    return null
  }
}

// ============================================================ 服务入口

async function handle(req, res) {
  const parsed = new URL(req.url, 'http://localhost')
  const pathname = parsed.pathname

  if (req.method === 'OPTIONS') {
    res.writeHead(204, {
      'Access-Control-Allow-Origin': '*',
      'Access-Control-Allow-Methods': 'GET,POST,PUT,DELETE,OPTIONS',
      'Access-Control-Allow-Headers': 'Content-Type,Authorization'
    })
    return res.end()
  }

  if (pathname.startsWith('/api/')) return handleApi(req, res, pathname)
  if (pathname.startsWith('/uploads/')) return serveUpload(res, pathname)
  return serveStatic(res, pathname)
}

loadSeedUploads()

const server = http.createServer((req, res) => {
  handle(req, res).catch(err => {
    const status = err instanceof ApiError ? err.status : 500
    const message = err instanceof ApiError ? err.message : '服务暂时开小差了，请稍后重试'
    if (!(err instanceof ApiError)) console.error('[qingniao] 未处理异常:', err)
    if (!res.headersSent) sendJson(res, status, { error: message })
    else res.destroy()
  })
})

server.listen(PORT, HOST, () => {
  console.log('[qingniao] 青鸟慢递在线演示服务已启动: http://' + HOST + ':' + PORT)
  console.log('[qingniao] 静态目录: ' + PUBLIC_DIR)
  console.log('[qingniao] 视觉识文: ' + (VL_KEY ? '已配置 Key（' + VL_MODEL + '）' : '未配置 Key（按规则引擎运行）'))
})

process.on('SIGTERM', () => server.close(() => process.exit(0)))
process.on('SIGINT', () => server.close(() => process.exit(0)))
