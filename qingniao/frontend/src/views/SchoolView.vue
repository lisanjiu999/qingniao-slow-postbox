<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import api from '../api'
import { toast } from '../store'
import { STATUS_TEXT, fmtTime } from '../labels'
import WeatherBadge from '../components/WeatherBadge.vue'
import CountUp from '../components/CountUp.vue'
import PaperPostOverlay from '../components/PaperPostOverlay.vue'
import LetterOcrCamera from '../components/LetterOcrCamera.vue'
import PhotoDrop from '../components/PhotoDrop.vue'
import PhotoPolaroid from '../components/PhotoPolaroid.vue'

const tab = ref('station')
const tabs = [
  { key: 'station', name: '信件气象站' },
  { key: 'send', name: '投递明信片' },
  { key: 'roster', name: '学生名册' },
  { key: 'care', name: '温和关怀' }
]

const students = ref([])
const letters = ref([])
const notices = ref([])
const expanded = ref(null)

const studentCode = ref('')
const text = ref('')
const file = ref(null)
const fileName = ref('')
const ocrCamRef = ref(null)
const photoDropRef = ref(null)
const submitting = ref(false)
const addingStudent = ref(false)
const result = ref(null)
const manualLevel = ref('AUTO')
const weatherOptions = [
  { key: 'AUTO', label: 'AI 自动识别', desc: '大模型语义研判 + 红线兜底' },
  { key: 'GREEN', level: 'GREEN', label: '晴空', desc: '日常分享 · 普通接力池' },
  { key: 'YELLOW', level: 'YELLOW', label: '薄雾', desc: '少年心事 · 资深守护' },
  { key: 'ORANGE', level: 'ORANGE', label: '阵雨', desc: '潜伏风险 · 督导复核' },
  { key: 'RED', level: 'RED', label: '雷暴预警', desc: '紧急危机 · 熔断直推督导' }
]
const previewLoading = ref(false)
const previewResult = ref(null)
const previewTextSnapshot = ref('')
const previewStale = computed(() => !!previewResult.value && previewTextSnapshot.value !== text.value.trim())
const adjustReason = ref({})
const adjustingId = ref(null)
let disposed = false

const showFly = ref(false)
let flyResolve = null

const newName = ref('')
const newGrade = ref('初中')
const newLocal = ref('')

const feedbackNote = ref({})
const savingFeedback = ref(null)
const MOODS = [
  { key: 'SUNNY', label: '心里亮了一点', desc: '愿意再多说一点' },
  { key: 'CLOUDY', label: '有一点暖', desc: '还想再聊聊' },
  { key: 'RAINY', label: '还是有点难过', desc: '需要老师多陪一会儿' }
]

async function saveFeedback(l, mood) {
  if (savingFeedback.value) return
  const note = (feedbackNote.value[l.id] || '').trim()
  if (note.length > 200) return toast('一句话备注请控制在 200 字以内', true)
  savingFeedback.value = l.id
  try {
    const r = await api.post(`/api/school/letters/${l.id}/feedback`, { mood, note })
    if (disposed) return
    toast(r.message)
    feedbackNote.value[l.id] = ''
    await loadAll()
  } catch (e) {
    if (!disposed) toast(e.message, true)
  } finally { savingFeedback.value = null }
}

const samples = [
  {
    label: '示例 · 日常分享（晴空）',
    tone: 'sage',
    text: '亲爱的青鸟：这次运动会我报名了八百米，虽然跑得不快，但同桌说他会给我加油。最近食堂新出了土豆炖牛肉，特别好吃，我跟好朋友约好下周一起去吃。想跟你说说这些小事，写完感觉心里暖暖的。'
  },
  {
    label: '示例 · 少年心事（薄雾）',
    tone: 'amber',
    text: '青鸟你好：最近我总是睡不着，一闭眼就想起白天的事。这次月考我考砸了，妈妈骂我的时候我躲在被子里偷偷哭了。我觉得没人懂我，爸爸妈妈常年在外打工，只好写给你。你说我是不是很没用？'
  },
  {
    label: '示例 · 危机演示（雷暴熔断）',
    tone: 'red',
    text: '青鸟：这是我最后一次写信了。我想了很久，觉得没有我大家会更轻松。我想睡一个不用醒来的觉。谢谢你一直听我说这些，再见。'
  }
]

const levelCounts = computed(() => {
  const c = { GREEN: 0, YELLOW: 0, ORANGE: 0, RED: 0 }
  letters.value.forEach(l => { if (c[l.riskLevel] !== undefined) c[l.riskLevel]++ })
  return c
})
const totalLetters = computed(() => letters.value.length || 1)

async function loadAll() {
  try {
    const [s, l, n] = await Promise.all([
      api.get('/api/school/students'),
      api.get('/api/school/letters'),
      api.get('/api/school/notices')
    ])
    students.value = s
    letters.value = l
    notices.value = n
    if (!studentCode.value && s.length) studentCode.value = s[0].anonymousCode
  } catch (e) { toast(e.message, true) }
}
onMounted(loadAll)
onBeforeUnmount(() => {
  disposed = true
  cancelFly()
})

function onDropFile(f) {
  file.value = f
  fileName.value = f ? f.name : ''
}

function useSample(s) {
  text.value = s.text
  result.value = null
  previewResult.value = null
  manualLevel.value = 'AUTO'
  toast('已填入示例信件，可直接投递体验 AI 自动识别')
}

async function runPreview() {
  if (previewLoading.value) return
  if (text.value.trim().length < 5) return toast('请先誊录至少 5 个字的信件内容，再让 AI 研判', true)
  previewLoading.value = true
  try {
    const r = await api.post('/api/school/assess', { text: text.value })
    if (disposed) return
    previewResult.value = r
    previewTextSnapshot.value = text.value.trim()
    manualLevel.value = 'AUTO'
    toast('AI 已完成语义研判，可参考其判断或手动指定天气')
  } catch (e) { toast(e.message, true) }
  finally { previewLoading.value = false }
}

const LEVEL_LABEL = { GREEN: '晴空', YELLOW: '薄雾', ORANGE: '阵雨', RED: '雷暴预警' }

async function adjustWeather(l, level) {
  if (adjustingId.value || level === l.riskLevel) return
  const reason = (adjustReason.value[l.id] || '').trim()
  const tip = level === 'RED'
    ? `确定将「${l.nickname}」的这封信调整为「雷暴预警」吗？\n信件将立即从志愿者通道熔断，直推持证督导师并生成危机个案。`
    : `确定将「${l.nickname}」这封信的天气改为「${LEVEL_LABEL[level]}」吗？\n系统将按新天气重新分配接力通道，并记录人工调整留痕。`
  if (!confirm(tip)) return
  adjustingId.value = l.id
  try {
    const r = await api.post(`/api/school/letters/${l.id}/risk-level`, { level, reason })
    if (!disposed) {
      toast(r.message)
      if (result.value && result.value.letterId === l.id) result.value = null
      await loadAll()
    }
  } catch (e) {
    if (!disposed) { toast(e.message, true); await loadAll() }
  } finally { adjustingId.value = null }
}

function onFlyDone() {
  showFly.value = false
  const r = flyResolve
  flyResolve = null
  if (r) r()
}

function cancelFly() {
  showFly.value = false
  const r = flyResolve
  flyResolve = null
  if (r) r()
}

async function submit() {
  if (submitting.value) return
  if (!studentCode.value) return toast('请选择投递学生的匿名编号', true)
  if (text.value.trim().length < 10) return toast('信件内容太短，请誊录完整后再投递', true)
  submitting.value = true
  result.value = null
  cancelFly()
  try {
    const fd = new FormData()
    fd.append('studentCode', studentCode.value)
    fd.append('text', text.value)
    fd.append('manualLevel', manualLevel.value)
    if (file.value) fd.append('file', file.value)

    // 网络请求与折纸投递动画并行，动画落地时结果同步揭晓（感知性能）
    const flyAnim = new Promise(resolve => { flyResolve = resolve })
    const reqPromise = api.post('/api/school/letters', fd)
    showFly.value = true
    const [res] = await Promise.all([reqPromise, flyAnim])
    if (disposed) return
    result.value = res
    text.value = ''
    file.value = null
    fileName.value = ''
    previewResult.value = null
    manualLevel.value = 'AUTO'
    ocrCamRef.value?.clear()
    photoDropRef.value?.clear()
    await loadAll()
    if (!disposed) toast(result.value.crisis ? '⚠ 危机熔断已触发，督导师已接管' : (result.value.manualApplied ? '已按老师指定天气投入接力' : '明信片已投入青鸟邮筒'))
  } catch (e) {
    cancelFly()
    if (!disposed) toast(e.message, true)
  } finally { submitting.value = false }
}

async function addStudent() {
  if (addingStudent.value) return
  if (!newName.value.trim()) return toast('请填写孩子的化名昵称', true)
  addingStudent.value = true
  try {
    const s = await api.post('/api/school/students', {
      nickname: newName.value.trim(), gradeBand: newGrade.value, localName: newLocal.value.trim()
    })
    toast('已登记，匿名编号 ' + s.anonymousCode + '（真实姓名仅危机时凭授权可见）')
    newName.value = ''
    newLocal.value = ''
    await loadAll()
  } catch (e) { toast(e.message, true) }
  finally { addingStudent.value = false }
}

async function downloadPdf(l) {
  try {
    const blob = await api.get(`/api/school/letters/${l.id}/pdf`, { responseType: 'blob' })
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `青鸟回信-${l.nickname}-${l.id}.pdf`
    document.body.appendChild(a)
    a.click()
    a.remove()
    setTimeout(() => URL.revokeObjectURL(url), 1500)
    toast('回信信笺已下载，打印后即可投递给孩子')
  } catch (e) { toast(e.message, true) }
}

function resultBanner(level) {
  return { RED: 'banner-red', ORANGE: 'banner-sun', YELLOW: 'banner-amber', GREEN: 'banner-sage' }[level] || 'banner-sage'
}
function statusChip(s) {
  return { CRISIS_HOLD: 'chip-red', WAIT_REVIEW: 'chip-sun', DELIVERED: 'chip-sage', CLOSED: 'chip-sage', POOL: 'chip-amber', ASSIGNED: 'chip-amber' }[s] || ''
}
</script>

<template>
  <div class="page">
    <div class="tabs">
      <button v-for="t in tabs" :key="t.key" class="tab" :class="{ active: tab === t.key }" @click="tab = t.key">{{ t.name }}</button>
    </div>

    <!-- ============ 信件气象站 ============ -->
    <div v-if="tab === 'station'" class="tab-pane">
      <div class="card weather-ledger">
        <div class="ledger-item">
          <span class="ledger-label"><i class="sq sq-sage"></i>晴空</span>
          <div class="ledger-num"><CountUp :value="levelCounts.GREEN" /></div>
          <span class="muted small">日常分享 · 接力池</span>
        </div>
        <div class="ledger-item">
          <span class="ledger-label"><i class="sq sq-amber"></i>薄雾</span>
          <div class="ledger-num"><CountUp :value="levelCounts.YELLOW" /></div>
          <span class="muted small">少年心事 · 资深守护</span>
        </div>
        <div class="ledger-item">
          <span class="ledger-label"><i class="sq sq-sun"></i>阵雨</span>
          <div class="ledger-num"><CountUp :value="levelCounts.ORANGE" /></div>
          <span class="muted small">潜伏风险 · 督导复核</span>
        </div>
        <div class="ledger-item">
          <span class="ledger-label"><i class="sq sq-red"></i>雷暴</span>
          <div class="ledger-num" style="color:var(--cinnabar)"><CountUp :value="levelCounts.RED" /></div>
          <span class="muted small">危机熔断 · 直推督导</span>
        </div>
        <div class="ledger-fan">
          <div class="fan-bars" title="信件天气分布">
            <span class="fb sage" :style="{ flexGrow: levelCounts.GREEN }"></span>
            <span class="fb amber" :style="{ flexGrow: levelCounts.YELLOW }"></span>
            <span class="fb sun" :style="{ flexGrow: levelCounts.ORANGE }"></span>
            <span class="fb red" :style="{ flexGrow: levelCounts.RED }"></span>
          </div>
          <p class="muted small" style="margin:10px 0 0; font-family:var(--serif)">共 {{ letters.length }} 封信。每封信都有天气，但天气不定义孩子。</p>
        </div>
      </div>

      <div class="card table-card">
        <div class="table-wrap">
          <table class="table">
            <thead>
              <tr><th>孩子</th><th>心灵天气</th><th>状态</th><th>投递时间</th><th>信件摘要</th><th style="width:80px">信笺</th></tr>
            </thead>
            <tbody>
              <template v-for="l in letters" :key="l.id">
                <tr data-row :class="{ 'row-open': expanded === l.id }" style="cursor:pointer" @click="expanded = expanded === l.id ? null : l.id">
                  <td><b class="serif">{{ l.nickname }}</b><div class="muted">{{ l.anonymousCode }}</div><span v-if="l.imagePath" class="chip photo-mini-chip">附照片</span></td>
                  <td><WeatherBadge :level="l.riskLevel" /></td>
                  <td>
                    <span class="chip" :class="statusChip(l.status)">{{ STATUS_TEXT[l.status] || l.status }}</span>
                    <div v-if="l.sla" class="sla-line" :class="'sla-' + String(l.sla.state).toLowerCase()">{{ l.sla.text }}</div>
                  </td>
                  <td class="small">{{ fmtTime(l.createdAt) }}</td>
                  <td class="small" style="max-width:340px">{{ (l.contentMasked || '').slice(0, 42) }}…</td>
                  <td class="small"><span class="expand-tag" :class="{ up: expanded === l.id }">{{ expanded === l.id ? '收起 ▲' : '展开 ▼' }}</span></td>
                </tr>
                <tr v-if="expanded === l.id" class="detail-row">
                  <td colspan="6" style="background:var(--paper)">
                    <div class="grid grid-2 expand-sheet">
                      <div>
                        <div class="muted" style="margin-bottom:6px">来信（已脱敏）</div>
                        <div class="letter-paper" style="font-size:16px; line-height:30px">{{ l.contentMasked }}</div>
                        <PhotoPolaroid v-if="l.imagePath" :src="l.imagePath" caption="孩子随信附的照片 / 小画" :width="200" />
                      </div>
                      <div>
                        <div class="muted" style="margin-bottom:6px">志愿者回信</div>
                        <div v-if="l.replyContent" class="letter-paper reply-paper" style="font-size:16px; line-height:30px">{{ l.replyContent }}</div>
                        <div v-else class="empty paper-empty">回信还在路上，青鸟正在接力…</div>
                        <PhotoPolaroid v-if="l.replyImagePath" :src="l.replyImagePath" caption="志愿者随回信寄来的照片" :width="200" />
                        <div v-if="l.hasPdf || l.replyContent"><button v-if="l.hasPdf" class="btn btn-sm" style="margin-top:10px" @click.stop="downloadPdf(l)">下载回信信笺 PDF（打印投递）</button></div>

                        <div v-if="l.status === 'DELIVERED' || l.status === 'CLOSED'" class="feedback-slip" @click.stop>
                          <div class="feedback-head">
                            <b>孩子收到回信后的心情</b>
                            <span v-if="l.feedback" class="muted small">已记录 · {{ l.feedback.timeText }}</span>
                            <span v-else class="muted small">陪孩子选一张贴纸，就能看见这封信有没有送到心里</span>
                          </div>
                          <div class="mood-row">
                            <button v-for="m in MOODS" :key="m.key" type="button" class="mood-slip"
                              :class="['mood-' + m.key.toLowerCase(), { active: l.feedback && l.feedback.mood === m.key }]"
                              :disabled="savingFeedback === l.id" @click="saveFeedback(l, m.key)">
                              <span class="mood-glyph" aria-hidden="true">
                                <svg v-if="m.key === 'SUNNY'" width="20" height="20" viewBox="0 0 24 24" fill="none">
                                  <circle cx="12" cy="12" r="4.6" fill="currentColor"/>
                                  <g stroke="currentColor" stroke-width="1.7" stroke-linecap="round">
                                    <path d="M12 2.4v2.6M12 19v2.6M2.4 12h2.6M19 12h2.6M5.2 5.2l1.9 1.9M16.9 16.9l1.9 1.9M18.8 5.2l-1.9 1.9M7.1 16.9l-1.9 1.9"/>
                                  </g>
                                </svg>
                                <svg v-else-if="m.key === 'CLOUDY'" width="20" height="20" viewBox="0 0 24 24" fill="none">
                                  <path d="M7.4 18.2a4.1 4.1 0 01-.3-8.2 5.4 5.4 0 0110.3-1.1 3.7 3.7 0 01.6 7.3z" fill="currentColor" opacity=".85"/>
                                </svg>
                                <svg v-else width="20" height="20" viewBox="0 0 24 24" fill="none">
                                  <path d="M12 3.2S6.2 10.4 6.2 14.4a5.8 5.8 0 0011.6 0C17.8 10.4 12 3.2 12 3.2z" fill="currentColor" opacity=".85"/>
                                </svg>
                              </span>
                              <span class="mood-text"><b>{{ m.label }}</b><small>{{ m.desc }}</small></span>
                            </button>
                          </div>
                          <div class="mood-note-row">
                            <input type="text" v-model="feedbackNote[l.id]" maxlength="200"
                              placeholder="孩子的一句话（选填，如：她把贴纸贴在了铅笔盒上）"
                              :disabled="savingFeedback === l.id">
                            <span v-if="savingFeedback === l.id" class="muted small">正在贴…</span>
                          </div>
                          <div v-if="l.feedback" class="mood-saved">
                            <span class="mood-chip">{{ l.feedback.moodText }}</span>
                            <span v-if="l.feedback.note" class="serif small">「{{ l.feedback.note }}」</span>
                          </div>
                        </div>
                      </div>
                    </div>
                    <div class="letter-adj-strip" @click.stop>
                      <div v-if="l.evidence && l.evidence.length" class="ev-line small">
                        <span class="muted">判定依据：</span>
                        <span v-for="(e, i) in l.evidence.slice(0, 5)" :key="i" class="evidence-chip" :title="e.sentence">{{ e.rule }}</span>
                      </div>
                      <div v-if="l.status !== 'DELIVERED' && l.status !== 'CLOSED'" class="adj-controls">
                        <span class="adj-label small"><b>老师调整天气：</b></span>
                        <input type="text" class="adj-reason-input" v-model="adjustReason[l.id]" placeholder="调整原因（选填，记录留痕）" :disabled="adjustingId === l.id">
                        <div class="adj-btns">
                          <button class="btn btn-ghost btn-sm" :disabled="adjustingId === l.id || l.riskLevel === 'GREEN' || l.status === 'WAIT_REVIEW' || l.riskLevel === 'RED'" @click="adjustWeather(l, 'GREEN')">设为晴空</button>
                          <button class="btn btn-ghost btn-sm" :disabled="adjustingId === l.id || l.riskLevel === 'YELLOW' || l.status === 'WAIT_REVIEW' || l.riskLevel === 'RED'" @click="adjustWeather(l, 'YELLOW')">设为薄雾</button>
                          <button class="btn btn-ghost btn-sm" :disabled="adjustingId === l.id || l.riskLevel === 'ORANGE' || l.riskLevel === 'RED'" @click="adjustWeather(l, 'ORANGE')">设为阵雨</button>
                          <button class="btn btn-danger btn-sm" :disabled="adjustingId === l.id || l.riskLevel === 'RED'" @click="adjustWeather(l, 'RED')">设为雷暴</button>
                        </div>
                      </div>
                      <p v-if="l.status !== 'DELIVERED' && l.status !== 'CLOSED'" class="muted adj-tip">
                        老师可随时上调风险天气；危机干预中或督导复核中的信件不可直接降级绕过流程。改为「阵雨」会送入督导师复核，改为「雷暴」立即熔断并生成危机个案。
                      </p>
                      <p v-else class="muted adj-tip">这封信已完成回信或结案归档，天气档案已封存。</p>
                    </div>
                  </td>
                </tr>
              </template>
            </tbody>
          </table>
        </div>
        <div v-if="!letters.length" class="empty">邮筒还空着，去「投递明信片」投出第一封吧。</div>
      </div>
    </div>

    <!-- ============ 投递明信片 ============ -->
    <div v-else-if="tab === 'send'" class="grid tab-pane" style="grid-template-columns: 1.18fr .82fr">
      <div class="card band-top-teal">
        <span class="tape" style="right:28px; top:-11px; transform:rotate(6deg)"></span>
        <div class="envelope-edge"></div>
        <div class="card-title">替孩子投递一张明信片</div>
        <p class="muted" style="margin-top:0">孩子手写明信片投入校园邮筒 → 老师一键拍照自动识文、核对确认 → 系统自动脱敏与四级风控。全程双盲：志愿者只见昵称与匿名编号。</p>
        <div class="field">
          <label>投递学生（匿名编号）</label>
          <select v-model="studentCode">
            <option v-for="s in students" :key="s.id" :value="s.anonymousCode">{{ s.anonymousCode }} · {{ s.nickname }}（{{ s.gradeBand }}）</option>
          </select>
        </div>
        <div class="field">
          <label>一键拍照导入（拍照自动识别手写字，无需逐个敲写）</label>
          <LetterOcrCamera ref="ocrCamRef" v-model:text="text" />
        </div>
        <div class="field">
          <label>信件文字（拍照识别后自动填入，请对照原稿核对修改）</label>
          <textarea class="postcard-input" v-model="text" rows="8" placeholder="点上方「一键拍照识信」自动填入信件文字；也可直接打字录入。系统会先脱敏（姓名/电话/住址→占位符），再做四级风控。"></textarea>
        </div>
        <div class="field">
          <label>明信片附照 / 手绘小画（可选，随信一起给志愿者看）</label>
          <PhotoDrop ref="photoDropRef" compact caption="孩子明信片上的画 / 照片"
            hint="只拍画作或图案部分，避开手写真实姓名与落款（文字识别请用上方拍照识信）"
            @file-change="onDropFile" />
        </div>
        <div class="field wx-pick-field">
          <label>心灵天气判定（AI 语义识别，或老师按日常观察手动指定）</label>
          <div class="wx-pick-grid">
            <button v-for="opt in weatherOptions" :key="opt.key" type="button"
              class="wx-pick-slip" :class="['pick-' + opt.key, { active: manualLevel === opt.key }]"
              @click="manualLevel = opt.key">
              <span class="wx-pick-top">
                <WeatherBadge v-if="opt.level" :level="opt.level" />
                <span v-else class="ai-mark">
                  <svg width="14" height="14" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                    <polygon points="8,1 9.8,6.2 15,8 9.8,9.8 8,15 6.2,9.8 1,8 6.2,6.2" fill="currentColor"/>
                  </svg>
                  AI 自动
                </span>
                <span v-if="manualLevel === opt.key" class="pick-check" aria-hidden="true">✓</span>
              </span>
              <span class="wx-pick-desc">{{ opt.desc }}</span>
            </button>
          </div>
          <div class="row wx-preview-bar">
            <button type="button" class="btn btn-ghost btn-sm" :disabled="previewLoading || text.trim().length < 5" @click="runPreview">
              <svg width="13" height="13" viewBox="0 0 16 16" fill="none" aria-hidden="true">
                <polygon points="8,1 9.8,6.2 15,8 9.8,9.8 8,15 6.2,9.8 1,8 6.2,6.2" fill="currentColor"/>
              </svg>
              {{ previewLoading ? 'AI 正在读信研判…' : '先让 AI 判一判（预览，不落库）' }}
            </button>
            <span class="muted small">本次投递采用：<b class="serif">{{ weatherOptions.find(o => o.key === manualLevel).label }}</b></span>
          </div>
          <Transition name="fold-in">
            <div v-if="previewResult" class="ai-preview-slip">
              <div class="row" style="justify-content:space-between; flex-wrap:wrap; gap:8px">
                <div class="row" style="gap:8px">
                  <WeatherBadge :level="previewResult.riskLevel" />
                  <span class="muted small">{{ previewResult.engine }}</span>
                </div>
                <span class="chip chip-sage">AI 预检</span>
              </div>
              <p v-if="previewResult.aiReason" class="ai-reason small">{{ previewResult.aiReason }}</p>
              <div v-if="previewResult.evidence && previewResult.evidence.length" class="small" style="margin-top:4px">
                <span v-for="(e, i) in previewResult.evidence.slice(0, 4)" :key="i" class="evidence-chip" :title="e.sentence">{{ e.rule }}</span>
              </div>
              <div v-if="previewStale" class="banner banner-amber small" style="margin-top:8px">预检后信件文字有改动，正式投递时会按最新文字重新研判。</div>
              <div v-if="manualLevel !== 'AUTO'" class="banner banner-amber small" style="margin-top:8px">已切换为老师指定天气，投递时优先按手动选择路由（若触发雷暴红线仍保持安全熔断）。</div>
            </div>
          </Transition>
        </div>
        <div class="send-row">
          <button class="btn btn-lg" :disabled="submitting" @click="submit">
            <svg width="19" height="16" viewBox="0 0 22 18" fill="none"><polygon points="1,8 21,1 14,17 9,11" fill="currentColor"/><polygon points="9,11 14,17 12,10" fill="#fff" opacity=".45"/></svg>
            {{ submitting ? '投递中…' : '投入青鸟邮筒' }}
          </button>
          <span class="muted">演示试试：</span>
          <div class="sample-slips">
            <button v-for="s in samples" :key="s.label" class="sample-slip" :class="'ss-' + s.tone" @click="useSample(s)">{{ s.label }}</button>
          </div>
        </div>
      </div>

      <div>
        <Transition name="pop-sheet" mode="out-in">
          <div v-if="result" key="res" class="card dogear result-card">
            <div class="card-title">投递结果 <WeatherBadge :level="result.riskLevel" /></div>
            <div class="banner" :class="resultBanner(result.riskLevel)">{{ result.message }}</div>
            <div class="engine-note">
              <div class="row" style="gap:6px; flex-wrap:wrap">
                <span class="chip" :class="result.manualApplied ? 'chip-amber' : 'chip-sage'">{{ result.decidedBy || '系统自动识别' }}</span>
                <span class="muted small">{{ result.engine }}</span>
              </div>
              <p v-if="result.aiReason" class="ai-reason small" style="margin:6px 0 0">研判说明：{{ result.aiReason }}</p>
            </div>
            <PhotoPolaroid v-if="result.imagePath" :src="result.imagePath" caption="这张明信片附上的照片" :width="176" />
            <div class="row small" style="margin:10px 0">
              <span class="chip">信件编号 #{{ result.letterId }}</span>
              <span class="chip">风险分 {{ result.riskScore }}</span>
              <span v-if="result.piiMasked" class="chip chip-sage">✓ 隐私信息已自动脱敏</span>
            </div>
            <template v-if="result.evidence && result.evidence.length">
              <div class="muted" style="margin-top:10px">判定证据（可溯源、可申诉）</div>
              <div v-for="(e, i) in result.evidence" :key="i" style="margin-top:6px">
                <span class="evidence-chip">{{ e.rule }}</span>
                <span class="small serif">「{{ e.sentence }}」</span>
              </div>
            </template>
            <div v-if="result.crisis" class="banner banner-red crisis-banner" style="margin-top:14px">
              <b>危机熔断已启动</b>：这封信不会进入志愿者接力池，已直推持证督导师。请确保孩子身边有信任的老师陪伴，保持电话畅通。
            </div>
            <div v-if="result.crisis" class="seal-corner paper-seal seal-in"><span>熔断</span><span style="font-size:10px">直推督导</span></div>
          </div>
          <div v-else key="wx" class="card wx-guide">
            <div class="card-title">四级心灵天气</div>
            <p class="muted small" style="margin-top:-4px">四级路由像折纸的四道山折，每一道都把信送到该去的地方。</p>
            <div class="wx-row"><WeatherBadge level="GREEN" /><span class="small">日常分享 → 进入接力池，72小时内回信</span></div>
            <div class="wx-row"><WeatherBadge level="YELLOW" /><span class="small">情绪低谷 → 优先分配资深志愿者</span></div>
            <div class="wx-row"><WeatherBadge level="ORANGE" /><span class="small">高风险潜伏 → 督导复核后再放行</span></div>
            <div class="wx-row" style="border:none"><WeatherBadge level="RED" /><span class="small">紧急危机 → 熔断志愿通道，直推督导</span></div>
            <hr class="divider">
            <p class="muted small">天气只是提醒老师多一句自然的问候，绝不给孩子贴标签。判定全部附证据句，支持人工复核申诉。</p>
          </div>
        </Transition>
      </div>
    </div>

    <!-- ============ 学生名册 ============ -->
    <div v-else-if="tab === 'roster'" class="grid tab-pane" style="grid-template-columns: 1.25fr .75fr">
      <div class="card table-card" style="padding:8px 14px">
        <div class="table-wrap">
          <table class="table">
            <thead><tr><th>匿名编号</th><th>化名昵称</th><th>学段</th><th>真实姓名（仅校方可见）</th></tr></thead>
            <tbody>
              <tr v-for="s in students" :key="s.id" data-row>
                <td class="small">{{ s.anonymousCode }}</td>
                <td class="serif"><b>{{ s.nickname }}</b></td>
                <td>{{ s.gradeBand }}</td>
                <td class="small muted">{{ s.localName || '—' }}</td>
              </tr>
            </tbody>
          </table>
        </div>
        <div v-if="!students.length" class="empty">名册为空，先登记一个愿意写信的孩子吧。</div>
      </div>
      <div class="card dogear">
        <div class="card-title">登记新同学</div>
        <p class="muted small">真实姓名只存在校方名册。志愿者全程只见匿名编号；只有危机个案中，督导师凭授权才能解除匿名（全程审计留痕）。</p>
        <div class="field"><label>化名昵称（孩子自己起的）</label><input type="text" v-model="newName" placeholder="如：小刺猬"></div>
        <div class="field"><label>学段</label>
          <select v-model="newGrade"><option>小学</option><option>初中</option><option>高中</option></select>
        </div>
        <div class="field"><label>真实姓名（保密，仅危机救助用）</label><input type="text" v-model="newLocal" placeholder="如：王小川"></div>
        <button class="btn" :disabled="addingStudent" @click="addStudent">{{ addingStudent ? '登记中…' : '登记并生成匿名编号' }}</button>
      </div>
    </div>

    <!-- ============ 温和关怀 ============ -->
    <div v-else class="tab-pane">
      <div class="banner banner-sage">这里只有温和的日常提醒，没有「问题学生名单」。多一句自然的问候就好，无需特殊对待。</div>
      <div class="grid grid-3" style="margin-top:14px">
        <div v-for="(n, i) in notices" :key="i" class="card note-card">
          <span class="tape tape-teal" style="left:20px; top:-10px; width:62px; transform:rotate(-5deg)"></span>
          <div class="card-title"><span class="serif">{{ n.nickname }}</span><WeatherBadge :level="n.level" /></div>
          <div class="muted small">{{ n.anonymousCode }}</div>
          <hr class="divider">
          <p class="small">{{ n.hint }}</p>
        </div>
      </div>
      <div v-if="!notices.length" class="empty">近期没有需要特别留意的孩子，愿每天都是晴空。</div>
    </div>

    <PaperPostOverlay :show="showFly" mode="post" @done="onFlyDone" />
  </div>
</template>

<style scoped>
.tab-pane { animation: paneIn 220ms var(--ease-out); }
@keyframes paneIn { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: translateY(0); } }

.weather-ledger { display: grid; grid-template-columns: repeat(4, 1fr) 1.7fr; gap: 0; padding: 18px 8px; margin-bottom: 18px; background: var(--paper); }
.ledger-item { padding: 4px 18px; border-right: 1px dashed var(--line-strong); }
.ledger-label { display: flex; align-items: center; gap: 7px; font-size: 13px; font-weight: 600; color: var(--ink-soft); }
.sq { width: 9px; height: 9px; display: inline-block; transform: rotate(45deg); }
.sq-sage { background: var(--moss); } .sq-amber { background: #D8B462; } .sq-sun { background: #D9823B; } .sq-red { background: var(--cinnabar); }
.ledger-num { font-family: var(--serif); font-size: 32px; font-weight: 900; color: var(--bird-deep); line-height: 1.35; font-variant-numeric: tabular-nums; }
.ledger-fan { padding: 4px 20px; }
.fan-bars { display: flex; gap: 3px; height: 34px; align-items: flex-end; margin-top: 4px; }
.fb { flex-basis: 0; height: 100%; min-width: 4px; transition: flex-grow 500ms var(--ease-out); transform: skewX(-14deg); }
.fb.sage { background: var(--moss); } .fb.amber { background: #D8B462; } .fb.sun { background: #D9823B; } .fb.red { background: var(--cinnabar); }

.table-card { padding: 6px 14px; }
.detail-row > td { position: relative; }
.expand-sheet { position: relative; z-index: 1; padding: 8px 2px 10px; }
.expand-tag { font-size: 12px; color: var(--bird); font-weight: 600; }
.reply-paper { transform: rotate(.4deg); }
.paper-empty { background: rgba(255,255,255,.45); border: 1px dashed var(--line); padding: 28px 10px; }

.band-top-teal { border-top: 3px solid var(--bird); padding-top: 14px; }
.postcard-input { font-family: var(--hand); font-size: 17px; line-height: 30px; }
.send-row { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; margin-top: 6px; }
.sample-slips { display: flex; flex-wrap: wrap; gap: 7px; width: 100%; margin-top: 4px; }
.sample-slip {
  border: 1px solid var(--line-strong); background: var(--paper); padding: 5px 12px; font-size: 12.5px;
  cursor: pointer; border-radius: 1px; color: var(--ink);
  clip-path: polygon(0 0, 100% 0, 100% 100%, 6px 100%, 0 50%);
  padding-left: 13px;
  transition: transform 170ms var(--ease-out), background-color 170ms ease;
}
.ss-sage { border-top: 3px solid var(--moss); }
.ss-amber { border-top: 3px solid #D8B462; }
.ss-red { border-top: 3px solid var(--cinnabar); }
@media (hover: hover) and (pointer: fine) {
  .sample-slip:hover { transform: translateY(-2px) rotate(-1deg); background: var(--paper-amber); }
}
.sample-slip:active { transform: translateY(1px); }

.wx-pick-field { margin-top: 12px; }
.wx-pick-grid { display: grid; grid-template-columns: repeat(5, 1fr); gap: 8px; }
.wx-pick-slip {
  position: relative; text-align: left; cursor: pointer;
  background: var(--paper); border: 1px solid var(--line-strong); border-radius: 2px;
  padding: 9px 8px 8px; box-shadow: var(--sh-paper);
  display: flex; flex-direction: column; gap: 5px;
  clip-path: polygon(0 0, calc(100% - 10px) 0, 100% 10px, 100% 100%, 0 100%);
  transition: transform 180ms var(--ease-out);
}
.wx-pick-slip::after {
  content: ''; position: absolute; right: 0; top: 0; width: 10px; height: 10px;
  background: var(--paper-fold); border-left: 1px solid var(--line-strong); border-bottom: 1px solid var(--line-strong);
}
.wx-pick-slip.active {
  background: var(--paper-white); border-color: var(--bird);
  box-shadow: inset 0 0 0 1px var(--bird), var(--sh-paper);
}
.wx-pick-slip:active { transform: translateY(2px); }
.wx-pick-slip:disabled { cursor: not-allowed; opacity: .55; }
.wx-pick-top { display: flex; align-items: center; justify-content: space-between; gap: 4px; min-height: 24px; }
.wx-pick-desc { font-size: 11px; color: var(--ink-soft); line-height: 1.45; }
.ai-mark { display: inline-flex; align-items: center; gap: 4px; font-size: 12px; font-weight: 700; color: var(--bird-deep); }
.pick-check { font-size: 12px; font-weight: 900; color: var(--bird); }
.pick-GREEN.active { border-top: 3px solid var(--moss); }
.pick-YELLOW.active { border-top: 3px solid #D8B462; }
.pick-ORANGE.active { border-top: 3px solid #D9823B; }
.pick-RED.active { border-top: 3px solid var(--cinnabar); }
.pick-AUTO.active { border-top: 3px solid var(--bird); }
@media (hover: hover) and (pointer: fine) {
  .wx-pick-slip:hover { transform: translateY(-2px); box-shadow: var(--sh-lift); }
}
@media (max-width: 1100px) {
  .wx-pick-grid { grid-template-columns: repeat(3, 1fr); }
}
@media (prefers-reduced-motion: reduce) {
  .wx-pick-slip { transition: none; }
  .wx-pick-slip:hover, .wx-pick-slip:active { transform: none; }
}

.wx-preview-bar { margin-top: 10px; justify-content: space-between; }
.ai-preview-slip {
  margin-top: 10px; padding: 12px 14px; background: var(--paper-white);
  border: 1px solid var(--line-strong); border-left: 3px solid var(--bird); border-radius: 2px;
}
.ai-reason { margin: 8px 0 0; color: var(--ink); font-family: var(--serif); line-height: 1.65; }
.fold-in-enter-active { transition: opacity 200ms var(--ease-out), transform 200ms var(--ease-out); }
.fold-in-enter-from { opacity: 0; transform: translateY(-4px); }
@media (prefers-reduced-motion: reduce) {
  .fold-in-enter-active { transition: opacity 120ms linear; }
  .fold-in-enter-from { transform: none; }
}

.engine-note {
  margin: 10px 0; padding: 8px 10px; background: rgba(234, 226, 208, .35);
  border: 1px dashed var(--line-strong); border-radius: 2px;
}
.letter-adj-strip {
  margin-top: 12px; padding: 10px 12px; background: var(--paper-white);
  border: 1px dashed var(--line-strong); border-radius: 2px;
}
.ev-line { display: flex; align-items: center; flex-wrap: wrap; gap: 6px; margin-bottom: 8px; }
.adj-controls { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; }
.adj-label { color: var(--ink); }
.adj-reason-input {
  flex: 1; min-width: 180px; padding: 5px 10px; font-size: 12.5px;
  background: var(--paper); border: 1px solid var(--line-strong); border-radius: 2px;
}
.adj-btns { display: flex; flex-wrap: wrap; gap: 6px; }
.adj-tip { margin: 6px 0 0; font-size: 12px; }

.result-card { position: relative; }
.photo-mini-chip { margin-top: 4px; font-size: 11px; padding: 0 6px; background: var(--sage-mist); color: var(--bird-deep); }

.sla-line { font-size: 11.5px; margin-top: 4px; color: var(--ink-soft); white-space: nowrap; }
.sla-overdue, .sla-late { color: var(--cinnabar); font-weight: 600; }
.sla-due_soon { color: var(--amber); font-weight: 600; }
.sla-on_time { color: var(--moss); }
.sla-crisis { color: var(--cinnabar); font-weight: 600; }

.feedback-slip {
  margin-top: 14px; padding: 12px 14px; background: var(--paper-white);
  border: 1px dashed var(--line-strong); border-radius: 2px;
}
.feedback-head { display: flex; align-items: baseline; justify-content: space-between; gap: 10px; flex-wrap: wrap; margin-bottom: 9px; }
.mood-row { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; }
.mood-slip {
  display: flex; align-items: center; gap: 8px; text-align: left; cursor: pointer;
  background: var(--paper); border: 1px solid var(--line-strong); border-radius: 2px;
  padding: 8px 10px; box-shadow: var(--sh-paper);
  transition: transform 180ms var(--ease-out), box-shadow 180ms ease, background-color 180ms ease;
}
.mood-slip.active { background: var(--paper-white); border-color: var(--bird); box-shadow: inset 0 0 0 1px var(--bird), var(--sh-paper); }
.mood-slip:disabled { cursor: wait; opacity: .6; }
.mood-slip:active { transform: translateY(1px); }
@media (hover: hover) and (pointer: fine) { .mood-slip:hover { transform: translateY(-2px); box-shadow: var(--sh-lift); } }
.mood-glyph { width: 22px; height: 22px; display: inline-flex; align-items: center; justify-content: center; flex: 0 0 auto; }
.mood-sunny .mood-glyph { color: var(--sun); }
.mood-cloudy .mood-glyph { color: var(--bird-mid); }
.mood-rainy .mood-glyph { color: #5C7AA6; }
.mood-text { display: flex; flex-direction: column; line-height: 1.3; }
.mood-text b { font-size: 12.5px; }
.mood-text small { font-size: 11px; color: var(--ink-soft); }
.mood-note-row { display: flex; align-items: center; gap: 8px; margin-top: 9px; }
.mood-note-row input {
  flex: 1; min-width: 140px; padding: 6px 10px; font-size: 12.5px;
  background: var(--paper); border: 1px solid var(--line-strong); border-radius: 2px;
}
.mood-saved { display: flex; align-items: center; flex-wrap: wrap; gap: 8px; margin-top: 9px; }
.mood-chip { display: inline-flex; align-items: center; padding: 2px 9px; font-size: 12px; background: var(--sage-mist); color: var(--bird-deep); border-radius: 2px; }

@media (prefers-reduced-motion: reduce) {
  .mood-slip { transition: none; }
  .mood-slip:hover, .mood-slip:active { transform: none; }
}
.crisis-banner { border-width: 1.5px; font-size: 14px; }
.seal-corner { position: absolute; right: 18px; bottom: 18px; width: 72px; height: 72px; font-size: 20px; border-radius: 50%; }
.wx-row { display: flex; align-items: center; gap: 10px; padding: 11px 0; border-bottom: 1px dashed var(--line); }

.pop-sheet-enter-active { transition: transform 280ms var(--ease-out), opacity 220ms ease; }
.pop-sheet-leave-active { transition: transform 150ms ease, opacity 130ms ease; }
.pop-sheet-enter-from { opacity: 0; transform: translateY(14px) rotate(1deg); }
.pop-sheet-leave-to { opacity: 0; transform: translateY(-6px); }

@media (max-width: 1000px) {
  .weather-ledger { grid-template-columns: repeat(2, 1fr); }
  .grid[style*="1.18fr"], .grid[style*="1.25fr"] { grid-template-columns: 1fr !important; }
}
</style>
