<script setup>
import { ref, onMounted } from 'vue'
import api from '../api'
import { toast } from '../store'
import { SEV_META, sevOf, fmtTime, LEVEL_TEXT } from '../labels'
import WeatherBadge from '../components/WeatherBadge.vue'
import CountUp from '../components/CountUp.vue'
import PhotoPolaroid from '../components/PhotoPolaroid.vue'

const tab = ref('crisis')
const tabs = [
  { key: 'crisis', name: '危机个案' },
  { key: 'orange', name: '橙灯复核' },
  { key: 'sampling', name: '回信抽检' },
  { key: 'effect', name: '成效与 SLA' }
]

const dash = ref(null)
const effect = ref(null)
const effectLoading = ref(false)
const sampling = ref([])
const revealed = ref({})
const resolveNotes = ref({})
const comments = ref({})
const reviewReason = ref({})
const adjustingId = ref(null)
const LEVEL_LABEL = { GREEN: '晴空', YELLOW: '薄雾', ORANGE: '阵雨', RED: '雷暴预警' }

async function adjustLevel(l, level) {
  if (adjustingId.value || level === l.riskLevel) return
  const reason = (reviewReason.value[l.id] || '').trim()
  const tip = level === 'RED'
    ? `确定将「${l.nickname}」这封信改判为「雷暴预警」吗？\n将立即熔断志愿者通道并生成危机个案。`
    : `确定将「${l.nickname}」这封信改判为「${LEVEL_LABEL[level]}」并重新路由吗？`
  if (!confirm(tip)) return
  adjustingId.value = l.id
  try {
    const r = await api.post(`/api/supervisor/letters/${l.id}/risk-level`, { level, reason })
    toast(r.message || '已调整天气')
    delete reviewReason.value[l.id]
    await loadDash()
  } catch (e) {
    toast(e.message, true)
    await loadDash()
  } finally { adjustingId.value = null }
}

const CASE_STATUS = {
  OPEN: { text: '待接管', cls: 'chip-red' },
  ACK: { text: '处置中', cls: 'chip-amber' },
  RESOLVED: { text: '已结案', cls: 'chip-sage' }
}

async function loadDash() {
  try { dash.value = await api.get('/api/supervisor/dashboard') }
  catch (e) { toast(e.message, true) }
}
async function loadSampling() {
  try { sampling.value = await api.get('/api/supervisor/sampling') }
  catch (e) { toast(e.message, true) }
}
async function loadEffect() {
  if (effectLoading.value) return
  effectLoading.value = true
  try { effect.value = await api.get('/api/supervisor/effectiveness') }
  catch (e) { toast(e.message, true) }
  finally { effectLoading.value = false }
}

function moodPct(fb, key) {
  const total = fb.totalFeedback || 0
  return total ? Math.round((fb.byMood[key] || 0) * 100 / total) : 0
}

onMounted(() => { loadDash(); loadSampling(); loadEffect() })

function switchTab(k) {
  tab.value = k
  if (k === 'effect') loadEffect()
}

async function ack(c) {
  try {
    await api.post(`/api/supervisor/crisis/${c.id}/ack`)
    toast('已接管个案，请按 SOP 逐项处置')
    await loadDash()
  } catch (e) { toast(e.message, true) }
}

async function reveal(c) {
  if (!confirm('保密例外确认：仅在本次危机处置中解除匿名，全程审计留痕，处置结束后恢复双盲。确定继续？')) return
  try {
    revealed.value[c.id] = await api.post(`/api/supervisor/crisis/${c.id}/reveal`)
    await loadDash()
    toast('身份已解除（已记录审计日志）')
  } catch (e) { toast(e.message, true) }
}

async function toggleSop(c, index, done) {
  try {
    await api.post(`/api/supervisor/crisis/${c.id}/sop`, { index, done })
    c.sop[index].done = done
  } catch (e) { toast(e.message, true); await loadDash() }
}

async function resolve(c) {
  const notes = (resolveNotes.value[c.id] || '').trim()
  if (!notes) return toast('请填写处置结果记录后再结案', true)
  try {
    await api.post(`/api/supervisor/crisis/${c.id}/resolve`, { notes })
    delete revealed.value[c.id]
    delete resolveNotes.value[c.id]
    toast('个案已结案，信件归档，身份恢复双盲保护')
    await loadDash()
  } catch (e) { toast(e.message, true) }
}

async function reviewOrange(l, escalate) {
  if (escalate && !confirm('确认升级为危机个案？将熔断志愿通道并进入 SOP 处置流程。')) return
  try {
    await api.post(`/api/supervisor/letters/${l.id}/review`, { escalate })
    toast(escalate ? '已升级为危机个案' : '已放行至资深接力池')
    await loadDash()
  } catch (e) { toast(e.message, true) }
}

async function addComment(r) {
  const comment = (comments.value[r.id] || '').trim()
  if (!comment) return toast('请先写下抽检批注', true)
  try {
    await api.post(`/api/supervisor/replies/${r.id}/comment`, { comment })
    toast('批注已记录，将用于志愿者成长复盘')
    comments.value[r.id] = ''
    await loadSampling()
  } catch (e) { toast(e.message, true) }
}
</script>

<template>
  <div class="page">
    <!-- 全局统计：折纸账本纸条 -->
    <div v-if="dash" class="sup-ledger">
      <div class="sl-cell">
        <div class="stat-num"><CountUp :value="Number(dash.stats.totalReplies) || 0" /></div>
        <div class="sl-label">累计寄出回信</div>
      </div>
      <div class="sl-cell">
        <div class="stat-num"><CountUp :value="Number(dash.stats.avgScore) || 0" /></div>
        <div class="sl-label">平均共情表达分</div>
      </div>
      <div class="sl-cell">
        <div class="stat-num"><CountUp :value="Number(dash.stats.onePassRate) || 0" suffix="%" /></div>
        <div class="sl-label">一次通过率</div>
      </div>
      <div class="sl-cell">
        <div class="stat-num"><CountUp :value="Number(dash.stats.volunteers) || 0" /></div>
        <div class="sl-label">在册志愿者</div>
      </div>
      <div class="sl-cell" style="border-right:none">
        <div class="stat-num"><CountUp :value="Number(dash.stats.totalHours) || 0" /></div>
        <div class="sl-label">累计实践学时</div>
      </div>
    </div>
    <div class="row" style="margin:14px 0 18px" v-if="dash">
      <span class="muted small">信件天气分布：</span>
      <span v-for="b in dash.stats.byLevel" :key="b.riskLevel" class="chip"
        :class="{ GREEN: 'chip-sage', YELLOW: 'chip-amber', ORANGE: 'chip-sun', RED: 'chip-red' }[b.riskLevel]">
        {{ LEVEL_TEXT[b.riskLevel] }} {{ b.cnt }}
      </span>
    </div>

    <div class="tabs">
      <button v-for="t in tabs" :key="t.key" class="tab" :class="{ active: tab === t.key }" @click="switchTab(t.key)">
        {{ t.name }}<template v-if="t.key === 'crisis' && dash">（{{ dash.cases.filter(c => c.status !== 'RESOLVED').length }} 进行中）</template>
        <template v-if="t.key === 'orange' && dash">（{{ dash.waitReview.length }}）</template>
      </button>
    </div>

    <!-- ============ 危机个案 ============ -->
    <div v-if="tab === 'crisis' && dash" class="tab-pane">
      <div v-if="!dash.cases.length" class="card"><div class="empty">当前没有危机个案，愿一直如此。</div></div>
      <div v-for="c in dash.cases" :key="c.id" class="card case-card" :class="{ 'case-OPEN': c.status === 'OPEN' }">
        <div class="card-title">
          <span v-if="c.status === 'OPEN'" class="pulse-dot"></span>
          <span class="serif" style="font-size:18px">个案 #{{ c.id }} · {{ c.nickname }}</span>
          <WeatherBadge :level="c.riskLevel" />
          <span class="chip" :class="CASE_STATUS[c.status]?.cls">{{ CASE_STATUS[c.status]?.text }}</span>
          <span class="muted small" style="font-weight:normal">{{ c.anonymousCode }} · {{ c.schoolName }} · 触发于 {{ fmtTime(c.triggeredAt) }}</span>
        </div>
        <div class="case-grid">
          <div>
            <div class="muted small" style="margin-bottom:6px">触发信件（已脱敏，志愿者不可见）</div>
            <div class="letter-paper" style="font-size:16px; line-height:30px">{{ c.letterContent }}</div>
            <PhotoPolaroid v-if="c.imagePath" :src="c.imagePath" caption="危机信件附带照片（留意画中环境与线索）" :width="196" />
            <div style="margin-top:10px">
              <span v-for="(e, i) in c.evidence" :key="i" class="evidence-chip" :title="e.sentence">{{ e.rule }}：{{ (e.sentence || '').slice(0, 18) }}…</span>
            </div>
            <div v-if="c.status !== 'RESOLVED' && (revealed[c.id] || c.identityRevealed === 1)" class="banner banner-red small reveal-banner">
              <template v-if="revealed[c.id]">
                <b>身份已解除（保密例外）</b>：{{ revealed[c.id].localName }} · {{ revealed[c.id].schoolName }} · {{ revealed[c.id].gradeBand }}
                <div class="muted small" style="color:#8E5B4E; margin-top:4px">{{ revealed[c.id].auditNote }}</div>
              </template>
              <template v-else>本个案曾解除匿名（已留痕 {{ c.revealCount || 1 }} 次），点击右侧「解除匿名」可再次授权查看。</template>
            </div>
            <div v-if="c.status === 'RESOLVED'" class="banner banner-sage small" style="margin-top:8px">
              ✓ 双盲保护已恢复，匿名解除权限已自动关闭<template v-if="c.revealCount">（历史授权留痕 {{ c.revealCount }} 次）</template>。
            </div>
            <div v-if="c.status === 'RESOLVED' && c.notes" class="banner banner-sage small">
              处置记录：{{ c.notes }}
            </div>
          </div>
          <div style="position:relative">
            <div class="row" style="margin-bottom:10px">
              <button v-if="c.status === 'OPEN'" class="btn btn-danger" @click="ack(c)">立即接管个案</button>
              <button v-if="c.status === 'ACK' && !revealed[c.id]" class="btn btn-warn" @click="reveal(c)">解除匿名（保密例外）</button>
            </div>
            <div class="muted small" style="margin-bottom:4px">危机处置 SOP（逐项勾选折纸留痕）</div>
            <label v-for="(s, i) in c.sop" :key="i" class="sop-item" :class="{ done: s.done }">
              <input type="checkbox" :checked="s.done" :disabled="c.status !== 'ACK'" @change="toggleSop(c, i, $event.target.checked)">
              <span class="sop-cube" aria-hidden="true">
                <span class="sop-face front"></span>
                <span class="sop-face back">✓</span>
              </span>
              <span>{{ s.step }}</span>
            </label>
            <div v-if="c.status === 'ACK'" style="margin-top:12px">
              <textarea v-model="resolveNotes[c.id]" rows="2" placeholder="处置结果记录（如：心理老师已当面陪伴，家长已联系，48小时回访计划…）"></textarea>
              <button class="btn" style="margin-top:8px" @click="resolve(c)">结案归档（恢复双盲）</button>
            </div>
            <div v-if="c.status === 'OPEN'" class="banner banner-red small" style="margin-top:10px">
              请先接管个案，再按 SOP 处置。解除匿名仅在接管后可用。
            </div>
            <div v-if="c.status === 'RESOLVED'" class="paper-seal seal-in resolve-seal"><span style="font-size:17px">已结案</span><span style="font-size:9px">恢复双盲</span></div>
          </div>
        </div>
      </div>
    </div>

    <!-- ============ 橙灯复核 ============ -->
    <div v-else-if="tab === 'orange' && dash" class="tab-pane">
      <div class="banner banner-sun small">「阵雨」信件不直接进接力池：由督导判断是放行进资深池，还是升级为危机个案。</div>
      <div v-if="!dash.waitReview.length" class="card"><div class="empty">没有待复核的橙灯信件。</div></div>
      <div class="grid grid-2" style="margin-top:14px">
        <div v-for="l in dash.waitReview" :key="l.id" class="card card-band band-sun dogear">
          <div class="card-title">
            <span class="serif">{{ l.nickname }}</span><WeatherBadge :level="l.riskLevel" />
            <span class="muted small" style="font-weight:normal">{{ l.anonymousCode }} · {{ l.schoolName }}</span>
          </div>
          <div class="letter-paper" style="font-size:16px; line-height:30px">{{ l.contentMasked }}</div>
          <PhotoPolaroid v-if="l.imagePath" :src="l.imagePath" caption="随信附带的照片" :width="184" />
          <div class="row" style="margin-top:14px">
            <button class="btn" @click="reviewOrange(l, false)">✓ 放行至资深接力池</button>
            <button class="btn btn-danger" @click="reviewOrange(l, true)">升级为危机个案</button>
          </div>
        </div>
      </div>

      <hr class="divider" style="margin:24px 0 16px">
      <div class="card-title" style="font-size:16px">在池信件人工复核改判</div>
      <p class="muted small" style="margin:4px 0 10px">除橙灯外，督导也可对已在接力池（晴空 / 薄雾）的信件直接改判天气：升级风险或纠偏误判，全程记录调整依据。</p>
      <div v-if="dash.reviewable && dash.reviewable.length" class="grid grid-2">
        <div v-for="l in dash.reviewable" :key="'rv-' + l.id" class="card review-mini-card" :class="{ 'is-orange': l.riskLevel === 'ORANGE' }">
          <div class="card-title" style="font-size:15px">
            <span class="serif">{{ l.nickname }}</span>
            <WeatherBadge :level="l.riskLevel" />
            <span class="muted small" style="font-weight:normal">{{ l.anonymousCode }} · #{{ l.id }}</span>
          </div>
          <div class="letter-paper small" style="font-size:15px; line-height:26px">{{ (l.contentMasked || '').slice(0, 120) }}{{ (l.contentMasked || '').length > 120 ? '…' : '' }}</div>
          <div class="row" style="margin-top:10px; gap:8px">
            <input type="text" v-model="reviewReason[l.id]" placeholder="改判依据（选填）" style="flex:1; min-width:120px; padding:5px 9px; font-size:12.5px">
          </div>
          <div class="row" style="margin-top:8px; gap:6px; flex-wrap:wrap">
            <button class="btn btn-ghost btn-sm" :disabled="adjustingId === l.id || l.riskLevel === 'GREEN'" @click="adjustLevel(l, 'GREEN')">晴空</button>
            <button class="btn btn-ghost btn-sm" :disabled="adjustingId === l.id || l.riskLevel === 'YELLOW'" @click="adjustLevel(l, 'YELLOW')">薄雾</button>
            <button class="btn btn-ghost btn-sm" :disabled="adjustingId === l.id || l.riskLevel === 'ORANGE'" @click="adjustLevel(l, 'ORANGE')">阵雨</button>
            <button class="btn btn-danger btn-sm" :disabled="adjustingId === l.id || l.riskLevel === 'RED'" @click="adjustLevel(l, 'RED')">雷暴熔断</button>
          </div>
        </div>
      </div>
      <div v-else class="card" style="margin-top:8px"><div class="empty">当前接力池与复核队列都没有待处理信件。</div></div>
    </div>

    <!-- ============ 回信抽检 ============ -->
    <div v-else-if="tab === 'sampling'" class="tab-pane">
      <div class="banner banner-sage small">对已寄出回信抽样复盘：AI 批注 + 人工督导双保险，批注会进入志愿者成长档案。</div>
      <div v-if="!sampling.length" class="card"><div class="empty">还没有已寄出的回信。</div></div>
      <div v-for="r in sampling" :key="r.id" class="card">
        <div class="card-title">
          <span class="serif">回信 #{{ r.id }}</span>
          <span class="chip chip-sage">共情分 {{ r.score }}</span>
          <WeatherBadge :level="r.riskLevel" />
          <span class="muted small" style="font-weight:normal">{{ r.volunteerName }} → {{ r.nickname }}（{{ r.anonymousCode }}）· {{ fmtTime(r.createdAt) }}</span>
        </div>
        <div class="grid" style="grid-template-columns: 1fr 1fr">
          <div>
            <details class="history-item">
              <summary>孩子的来信</summary>
              <div class="small" style="font-family:var(--hand); font-size:16px; margin-top:6px; white-space:pre-wrap">{{ r.letterContent }}</div>
            </details>
            <div class="letter-paper" style="font-size:16px; line-height:28px; margin-top:8px">{{ r.content }}</div>
            <div class="row" style="align-items:flex-start; gap:12px; margin-top:6px">
              <PhotoPolaroid v-if="r.imagePath" :src="r.imagePath" caption="孩子来信照片" :width="146" />
              <PhotoPolaroid v-if="r.replyImagePath" :src="r.replyImagePath" caption="志愿者回信照片" :width="146" />
            </div>
          </div>
          <div>
            <div class="muted small" style="margin-bottom:6px">AI 批注（寄出时快照）</div>
            <div v-for="(a, i) in r.annotations" :key="i" class="anno-card" :class="'sev-' + sevOf(a)" style="margin-bottom:6px">
              <span class="chip" :class="SEV_META[sevOf(a)].cls">{{ SEV_META[sevOf(a)].label }}</span>
              <span class="anno-quote">「{{ a.quote }}」</span>
              <div class="small">{{ a.message }}</div>
            </div>
            <div v-if="!r.annotations?.length" class="muted small">无批注</div>
            <hr class="divider">
            <div v-if="r.supervisorComment" class="banner banner-sage small">督导批注：{{ r.supervisorComment }}</div>
            <div class="row">
              <input type="text" v-model="comments[r.id]" placeholder="写下人工抽检批注…" style="flex:1">
              <button class="btn btn-sm" @click="addComment(r)">记录批注</button>
            </div>
          </div>
        </div>
      </div>
    </div>

    <!-- ============ 成效与 SLA ============ -->
    <div v-else-if="tab === 'effect'" class="tab-pane">
      <div v-if="!effect" class="card"><div class="empty">正在汇总孩子的回音与时效账本…</div></div>
      <template v-else>
        <div class="banner banner-sage small">
          成效不靠自评：孩子读信后的心情贴纸 + 全链路时效口径。回暖率 = 「心里亮了一点」+「有一点暖」的占比；超时信件自动进入下方红点清单，形成可复盘、可追责的闭环。
        </div>

        <div class="grid grid-4" style="margin-top:14px">
          <div class="card eff-card">
            <div class="muted small">读信后回暖率</div>
            <div class="metric-num">{{ effect.feedback.warmRate }}<span class="unit">%</span></div>
            <div class="metric-bar"><i :style="{ width: effect.feedback.warmRate + '%', background: 'var(--moss)' }"></i></div>
            <div class="muted eff-note">{{ effect.feedback.warmCount }} / {{ effect.feedback.totalFeedback }} 张贴纸有回暖迹象</div>
          </div>
          <div class="card eff-card">
            <div class="muted small">反馈覆盖率</div>
            <div class="metric-num">{{ effect.feedback.coverageRate }}<span class="unit">%</span></div>
            <div class="metric-bar"><i :style="{ width: effect.feedback.coverageRate + '%', background: 'var(--bird)' }"></i></div>
            <div class="muted eff-note">{{ effect.feedback.covered }} / {{ effect.feedback.repliedLetters }} 封已回信完成读信回访</div>
          </div>
          <div class="card eff-card">
            <div class="muted small">回信准时率</div>
            <div class="metric-num">{{ effect.reply.onTimeRate }}<span class="unit">%</span></div>
            <div class="metric-bar"><i :style="{ width: effect.reply.onTimeRate + '%', background: 'var(--bird)' }"></i></div>
            <div class="muted eff-note">{{ effect.reply.onTime }} / {{ effect.reply.delivered }} 准时 · 平均 {{ effect.reply.avgHours }} 小时</div>
          </div>
          <div class="card eff-card">
            <div class="muted small">危机接管（{{ effect.crisis.ruleMinutes }} 分钟内）</div>
            <div v-if="effect.crisis.acked" class="metric-num" :style="effect.crisis.pending.some(p => p.overdue) ? 'color:var(--cinnabar)' : ''">{{ effect.crisis.ackOnTimeRate }}<span class="unit">%</span></div>
            <div v-else class="metric-num" :style="effect.crisis.pending.length ? 'color:var(--cinnabar)' : ''">{{ effect.crisis.pending.length }}<span class="unit"> 个待接管</span></div>
            <div class="metric-bar"><i :style="{ width: effect.crisis.ackOnTimeRate + '%', background: 'var(--cinnabar)' }"></i></div>
            <div v-if="effect.crisis.acked" class="muted eff-note">已接管 {{ effect.crisis.acked }} 个 · 平均 {{ effect.crisis.avgAckMinutes }} 分钟</div>
            <div v-else class="muted eff-note">尚无接管记录，请尽快在「危机个案」中接管</div>
          </div>
        </div>

        <div class="grid grid-2" style="margin-top:16px; align-items:start">
          <div class="card">
            <div class="card-title" style="font-size:16px">孩子的心情贴纸</div>
            <div class="mood-bars">
              <div v-for="k in ['SUNNY', 'CLOUDY', 'RAINY']" :key="k" class="mood-bar-row">
                <span class="mood-bar-label">{{ effect.feedback.moodTexts[k] }}</span>
                <div class="mood-bar-track"><i :class="'mb-' + k.toLowerCase()" :style="{ width: moodPct(effect.feedback, k) + '%' }"></i></div>
                <b class="mood-bar-num">{{ effect.feedback.byMood[k] }}</b>
              </div>
            </div>
            <hr class="divider">
            <div class="muted small" style="margin-bottom:6px">待跟进（读完仍有点难过，建议校内老师再自然聊一次）</div>
            <div v-if="!effect.feedback.rainy.length" class="banner banner-sage small" style="margin:0">暂无需要跟进的孩子，愿每封信都送到了心里。</div>
            <div v-for="f in effect.feedback.rainy" :key="'rainy-' + f.id" class="followup-item">
              <div class="row" style="gap:8px; flex-wrap:wrap">
                <span class="chip chip-amber">{{ f.nickname }}</span>
                <span class="muted small">{{ f.anonymousCode }} · {{ f.schoolName }} · {{ f.createdAt }}</span>
              </div>
              <div v-if="f.note" class="small serif" style="margin-top:4px">「{{ f.note }}」</div>
            </div>
            <hr class="divider">
            <div class="muted small" style="margin-bottom:6px">最近记录的贴纸</div>
            <div v-for="f in effect.feedback.recent" :key="'recent-' + f.id" class="recent-item">
              <span class="mood-chip" :class="'mb-' + f.mood.toLowerCase()">{{ f.moodText }}</span>
              <span class="small serif">{{ f.nickname }}</span>
              <span class="muted small">{{ f.schoolName }}</span>
              <span class="muted small" style="margin-left:auto">{{ f.createdAt }}</span>
            </div>
            <div v-if="!effect.feedback.recent.length" class="muted small">还没有记录任何心情贴纸。</div>
          </div>

          <div class="card">
            <div class="card-title" style="font-size:16px">时效账本（SLA）</div>
            <div class="row" style="gap:6px; flex-wrap:wrap">
              <span v-for="r in effect.reply.rules" :key="r.level" class="chip chip-sage">{{ r.weather }} {{ r.hours }}h 回信</span>
              <span class="chip chip-sun">橙灯复核 {{ effect.review.ruleHours }}h</span>
              <span class="chip chip-red">危机接管 {{ effect.crisis.ruleMinutes }}min</span>
            </div>

            <div class="sla-group">
              <div class="muted small">回信超时（{{ effect.reply.overdue.length }}）</div>
              <div v-for="x in effect.reply.overdue" :key="'od-' + x.letterId" class="sla-row">
                <span class="chip chip-red">{{ x.weather }}</span>
                <span class="small serif"><b>{{ x.nickname }}</b></span>
                <span class="muted small">{{ x.anonymousCode }}</span>
                <span class="small" style="margin-left:auto; color:var(--cinnabar)">{{ x.text }}</span>
              </div>
              <div v-if="!effect.reply.overdue.length" class="muted small">没有超时信件。</div>
            </div>

            <div class="sla-group">
              <div class="muted small">即将到期 · 12 小时内（{{ effect.reply.dueSoon.length }}）</div>
              <div v-for="x in effect.reply.dueSoon" :key="'ds-' + x.letterId" class="sla-row">
                <span class="chip chip-amber">{{ x.weather }}</span>
                <span class="small serif"><b>{{ x.nickname }}</b></span>
                <span class="muted small">{{ x.anonymousCode }}</span>
                <span class="small" style="margin-left:auto; color:var(--amber)">{{ x.text }}</span>
              </div>
              <div v-if="!effect.reply.dueSoon.length" class="muted small">暂无临期信件。</div>
            </div>

            <div class="sla-group">
              <div class="muted small">橙灯复核待办（{{ effect.review.pending }} · 超时 {{ effect.review.overdue }}）</div>
              <div v-for="x in effect.review.list" :key="'rv-' + x.letterId" class="sla-row">
                <span class="chip" :class="x.overdue ? 'chip-red' : 'chip-sun'">{{ x.overdue ? '复核超时' : '待复核' }}</span>
                <span class="small serif"><b>{{ x.nickname }}</b></span>
                <span class="muted small">{{ x.anonymousCode }} · 已等待 {{ x.usedHours }}h</span>
                <button class="btn btn-ghost btn-sm" style="margin-left:auto" @click="switchTab('orange')">去复核</button>
              </div>
              <div v-if="!effect.review.list.length" class="muted small">复核队列已清空。</div>
            </div>

            <div class="sla-group">
              <div class="muted small">危机待接管（{{ effect.crisis.pending.length }}）</div>
              <div v-for="c in effect.crisis.pending" :key="'cr-' + c.caseId" class="sla-row">
                <span class="chip" :class="c.overdue ? 'chip-red' : 'chip-amber'">个案 #{{ c.caseId }}</span>
                <span class="small serif"><b>{{ c.nickname }}</b></span>
                <span class="muted small">{{ c.schoolName }} · 触发 {{ c.triggeredText }} · 已等待 {{ c.elapsedMinutes }} 分钟</span>
                <button class="btn btn-ghost btn-sm" style="margin-left:auto" @click="switchTab('crisis')">去接管</button>
              </div>
              <div v-if="!effect.crisis.pending.length" class="muted small">所有危机个案均已接管。</div>
            </div>
          </div>
        </div>
      </template>
    </div>
  </div>
</template>

<style scoped>
.tab-pane { animation: paneIn 200ms var(--ease-out); }
@keyframes paneIn { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: translateY(0); } }

.sup-ledger {
  display: grid; grid-template-columns: repeat(5, 1fr);
  background: var(--paper); border: 1px solid var(--line-strong); border-radius: 2px;
  box-shadow: var(--sh-stack); padding: 18px 0;
  border-top: 3px solid var(--bird);
}
.sl-cell { text-align: center; border-right: 1px dashed var(--line-strong); padding: 2px 10px; }
.sl-label { font-size: 12.5px; color: var(--ink-soft); margin-top: 4px; letter-spacing: .05em; }

.case-card { margin-bottom: 16px; border-top: 3px solid var(--cinnabar); transition: box-shadow 220ms ease; }
.case-card:not(.case-OPEN) { border-top-color: var(--line-strong); }
.case-card:hover { box-shadow: var(--sh-lift); }
.case-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 22px; }
.reveal-banner { border-width: 1.5px; border-style: dashed; }
.review-mini-card { padding: 14px 16px; }
.review-mini-card.is-orange { border-top: 3px solid var(--sun); }

.resolve-seal { position: absolute; right: 0; bottom: 4px; width: 78px; height: 78px; border-radius: 50%; }

.metric-bar i { transform-origin: left center; }

.eff-card { padding: 16px 18px; }
.eff-card .unit { font-size: 18px; margin-left: 2px; color: var(--ink-soft); }
.eff-note { margin-top: 8px; font-size: 11.5px; }

.mood-bars { display: flex; flex-direction: column; gap: 9px; }
.mood-bar-row { display: grid; grid-template-columns: 148px 1fr 30px; align-items: center; gap: 10px; }
.mood-bar-label { font-size: 12.5px; color: var(--ink-soft); }
.mood-bar-track { height: 9px; background: var(--paper-shade); border-radius: 1px; overflow: hidden; }
.mood-bar-track i { display: block; height: 100%; transition: width 500ms var(--ease-out); }
.mood-bar-num { font-family: var(--serif); font-size: 15px; }
.mb-sunny { background: var(--sun); }
.mb-cloudy { background: var(--bird-mid); }
.mb-rainy { background: #5C7AA6; }

.followup-item { padding: 8px 0; border-bottom: 1px dashed var(--line); }
.recent-item { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; padding: 5px 0; }
.mood-chip { padding: 1px 8px; font-size: 11.5px; color: #FDFBF5; border-radius: 2px; }

.sla-group { margin-top: 14px; }
.sla-row { display: flex; align-items: center; gap: 8px; flex-wrap: wrap; padding: 7px 0; border-bottom: 1px dashed var(--line); }
.sla-row:last-child { border-bottom: none; }

@media (prefers-reduced-motion: reduce) {
  .mood-bar-track i { transition: none; }
}

@media (max-width: 900px) {
  .case-grid, .grid[style*="1fr 1fr"] { grid-template-columns: 1fr !important; }
  .sup-ledger { grid-template-columns: repeat(2, 1fr); gap: 14px 0; }
}
</style>
