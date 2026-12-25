<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import api from '../api'
import { toast } from '../store'
import { SEV_META, sevOf, fmtTime } from '../labels'
import WeatherBadge from '../components/WeatherBadge.vue'
import OrigamiBird from '../components/OrigamiBird.vue'
import PaperPostOverlay from '../components/PaperPostOverlay.vue'
import PhotoDrop from '../components/PhotoDrop.vue'
import PhotoPolaroid from '../components/PhotoPolaroid.vue'

const route = useRoute()
const router = useRouter()
const letterId = route.params.id

const ws = ref(null)
const content = ref('')
const review = ref(null)
const reviewing = ref(false)
const submitting = ref(false)
const revisionCount = ref(0)
const sent = ref(null)
const backdrop = ref(null)
const area = ref(null)
const showFly = ref(false)
const pendingSent = ref(null)
const replyPhotoUrl = ref('')
const sentPhoto = ref('')
const lastReviewedText = ref('')

let debounceTimer = null
let seq = 0
let pendingEdit = false
let disposed = false

const annotations = computed(() => review.value?.annotations || [])
const blockCount = computed(() => review.value?.blockCount || 0)
const score = computed(() => review.value?.score ?? null)
const scoreCls = computed(() => score.value == null ? '' : score.value < 60 ? 'low' : score.value < 80 ? 'mid' : '')
const canSubmit = computed(() => content.value.trim().length >= 20 && !reviewing.value && !submitting.value
  && !pendingSent.value && blockCount.value === 0 && review.value)

// 「回信折鸟」：信纸随着文字与共情分逐级折叠成形
const birdStage = computed(() => {
  if (!review.value || !content.value.trim()) return 0
  if (blockCount.value > 0 || score.value < 45) return 1
  if (score.value < 80) return 2
  return 3
})
const birdStageText = computed(() => ['一张白纸，等待落笔', '折出雏形，仍有折痕要抚平', '雏鸟成形，再温柔一点', '青鸟折成，可以启程了'][birdStage.value])

// 荧光笔分段：按 span 渲染高亮，跳过重叠与因编辑而失配的批注
const segments = computed(() => {
  const text = content.value
  const segs = []
  let cursor = 0
  const sorted = [...annotations.value].sort((a, b) => a.spanStart - b.spanStart)
  for (const a of sorted) {
    const s = a.spanStart, e = a.spanEnd
    if (s == null || e == null || s < cursor || e > text.length || s >= e) continue
    if (text.slice(s, e) !== a.quote) continue
    if (s > cursor) segs.push({ text: text.slice(cursor, s), mark: null })
    segs.push({ text: text.slice(s, e), mark: sevOf(a) })
    cursor = e
  }
  if (cursor < text.length) segs.push({ text: text.slice(cursor), mark: null })
  return segs
})

async function load() {
  try {
    ws.value = await api.get(`/api/volunteer/letters/${letterId}/workspace`)
    content.value = `亲爱的${ws.value.nickname}：\n见字如面。`
  } catch (e) {
    toast(e.message, true)
    router.push('/volunteer')
  }
}
onMounted(load)
onBeforeUnmount(() => {
  disposed = true
  seq++
  clearTimeout(debounceTimer)
})

function onInput() {
  if (review.value && (review.value.blockCount + review.value.suggestCount) > 0) pendingEdit = true
  clearTimeout(debounceTimer)
  debounceTimer = setTimeout(runReview, 600)
}

async function runReview() {
  const mySeq = ++seq
  const text = content.value
  if (!text.trim()) { review.value = null; reviewing.value = false; return }
  reviewing.value = true
  try {
    const r = await api.post('/api/volunteer/review', { content: text })
    if (disposed || mySeq !== seq) return
    if (pendingEdit && review.value && (review.value.blockCount + review.value.suggestCount) > 0) {
      revisionCount.value++
    }
    pendingEdit = false
    review.value = r
    lastReviewedText.value = text
  } catch (e) {
    if (!disposed && mySeq === seq) toast(e.message, true)
  } finally {
    if (!disposed && mySeq === seq) reviewing.value = false
  }
}

function syncScroll() {
  if (backdrop.value && area.value) {
    backdrop.value.scrollTop = area.value.scrollTop
    backdrop.value.scrollLeft = area.value.scrollLeft
  }
}

function adopt(a) {
  if (!a || !a.rewriteSuggestion || !a.quote) return
  let s = Number(a.spanStart), e = Number(a.spanEnd)
  if (!Number.isFinite(s) || !Number.isFinite(e) || s < 0 || e > content.value.length || content.value.slice(s, e) !== a.quote) {
    const idx = content.value.indexOf(a.quote)
    if (idx < 0) return toast('原文已变化，请手动修改这一处', true)
    s = idx; e = idx + a.quote.length
  }
  content.value = content.value.slice(0, s) + a.rewriteSuggestion + content.value.slice(e)
  revisionCount.value++
  pendingEdit = false
  clearTimeout(debounceTimer)
  runReview()
  toast('已采纳改写，继续打磨吧')
}

async function submit() {
  if (submitting.value || pendingSent.value || sent.value) return
  submitting.value = true
  try {
    // 防止防抖窗口内带着未预审的新改动直接寄出
    if (content.value !== lastReviewedText.value || !review.value) {
      clearTimeout(debounceTimer)
      await runReview()
    }
    if (!review.value || !review.value.passed) {
      toast(review.value?.message || '请先处理红线批注后再寄出', true)
      submitting.value = false
      return
    }
    const r = await api.post(`/api/volunteer/letters/${letterId}/reply`, {
      content: content.value, revisionCount: revisionCount.value, imagePath: replyPhotoUrl.value || null
    })
    if (disposed) return
    if (r.delivered) {
      sentPhoto.value = r.imagePath || replyPhotoUrl.value
      pendingSent.value = r
      showFly.value = true
      // submitting 保持 true 直到寄出仪式完成，避免飞行途中重复点击
    } else {
      review.value = r
      submitting.value = false
      toast(r.message, true)
    }
  } catch (e) {
    if (!disposed) toast(e.message, true)
    submitting.value = false
  }
}

function onFlyDone() {
  showFly.value = false
  submitting.value = false
  if (pendingSent.value) {
    sent.value = pendingSent.value
    pendingSent.value = null
  }
}
</script>

<template>
  <div class="page page-wide" v-if="ws">
    <div class="row" style="margin-bottom:16px">
      <button class="btn btn-ghost btn-sm" @click="router.push('/volunteer')">← 返回接力池</button>
      <span class="serif" style="font-size:19px; font-weight:700">回信台 · 写给 {{ ws.nickname }}</span>
      <WeatherBadge :level="ws.riskLevel" />
      <span class="muted small">AI 督导实时预审 · 用荧光笔划出每一处值得注意的表达</span>
    </div>

    <div class="ws-grid">
      <!-- ===== 左栏：来信 + 记忆交接棒 ===== -->
      <div class="ws-col">
        <div class="letter-tilt">
          <div class="envelope-edge"></div>
          <div class="letter-paper dogear">
            <div class="stamp">
              <div class="stamp-inner">
                <svg width="26" height="22" viewBox="0 0 32 26" fill="none">
                  <polygon points="2,22 12,3 20,11" fill="#2F6673"/>
                  <polygon points="12,3 28,8 20,11" fill="#52909B"/>
                  <polygon points="2,22 12,3 13,14" fill="#1E4854"/>
                </svg>
                <span>青鸟</span><span style="font-size:8.5px">0.5 元</span>
              </div>
            </div>
            <div class="postmark">青鸟邮局<br>{{ fmtTime(ws.createdAt).slice(0, 10) }}</div>
            <div style="padding-right:64px">
              <b>{{ ws.nickname }}</b>
              <div class="muted small" style="font-family:var(--sans)">{{ ws.anonymousCode }} · {{ ws.gradeBand }}</div>
            </div>
            <hr class="divider">
            <div style="white-space:pre-wrap">{{ ws.content }}</div>
            <div v-if="ws.imagePath" style="margin-top:14px">
              <div class="muted small" style="font-family:var(--sans); margin-bottom:4px">随信夹带的照片 / 小画</div>
              <PhotoPolaroid :src="ws.imagePath" caption="孩子随信夹带的照片 / 小画" :width="204" />
            </div>
          </div>
        </div>

        <div class="card memory-card" v-if="ws.memory">
          <span class="tape tape-teal" style="left:24px; top:-11px; transform:rotate(-6deg)"></span>
          <div class="card-title">记忆交接棒 <span class="chip chip-sage">{{ ws.memory.weather }}</span></div>
          <p class="small">{{ ws.memory.summaryText }}</p>
          <template v-if="ws.memory.keyEvents?.length">
            <div class="muted small" style="margin-top:8px">关键事件</div>
            <ul class="small mem-list">
              <li v-for="(k, i) in ws.memory.keyEvents" :key="i">{{ k }}</li>
            </ul>
          </template>
          <template v-if="ws.memory.protectiveFactors?.length">
            <div class="muted small" style="margin-top:8px">保护性因素（回信时可以轻轻提起）</div>
            <div class="row" style="margin-top:6px">
              <span v-for="(p, i) in ws.memory.protectiveFactors" :key="i" class="chip chip-sage">{{ p }}</span>
            </div>
          </template>
        </div>

        <div class="card" v-if="ws.history?.length">
          <div class="card-title">往期通信（{{ ws.history.length }} 封）</div>
          <details v-for="h in ws.history" :key="h.letterId" class="history-item" style="margin-bottom:8px">
            <summary>{{ fmtTime(h.createdAt) }} 的来信{{ h.reply ? ' · 已回信' : ' · 未回信' }}</summary>
            <div class="small" style="font-family:var(--hand); font-size:16px; margin-top:8px; white-space:pre-wrap">{{ h.content }}</div>
            <template v-if="h.reply">
              <hr class="divider">
              <div class="muted small">当时的回信</div>
              <div class="small" style="font-family:var(--hand); font-size:16px; white-space:pre-wrap">{{ h.reply }}</div>
            </template>
            <div v-if="h.imagePath || h.replyImagePath" class="row" style="align-items:flex-start; gap:14px; margin-top:6px">
              <PhotoPolaroid v-if="h.imagePath" :src="h.imagePath" caption="当时的来信照片" :width="126" />
              <PhotoPolaroid v-if="h.replyImagePath" :src="h.replyImagePath" caption="当时的回信照片" :width="126" />
            </div>
          </details>
        </div>
      </div>

      <!-- ===== 中栏：回信编辑器 ===== -->
      <div class="ws-col">
        <!-- 回信折鸟进度小景 -->
        <div class="fold-meter-card">
          <div class="fm-bird">
            <OrigamiBird :size="104" :stage="birdStage" :flap="birdStage === 3" />
          </div>
          <div style="flex:1; min-width:0">
            <div class="fm-title serif">{{ birdStageText }}</div>
            <div class="muted small">一封信也是一张纸，写着写着，就折成了青鸟。</div>
          </div>
          <div class="fm-steps">
            <span v-for="i in 4" :key="i" class="fm-step" :class="{ on: i - 1 <= birdStage }"></span>
          </div>
        </div>

        <div class="card editor-card">
          <div class="card-title">
            你的回信
            <span class="muted small" style="font-weight:normal; font-family:var(--sans)">{{ reviewing ? 'AI 督导正在阅读…' : review ? '预审已更新' : '写下第一段后自动预审' }}</span>
          </div>
          <div class="editor-wrap">
            <pre class="editor-backdrop" ref="backdrop" aria-hidden="true"><template v-for="(seg, i) in segments" :key="i"><mark v-if="seg.mark" :class="'mk-' + seg.mark">{{ seg.text }}</mark><template v-else>{{ seg.text }}</template></template>{{ '\n' }}</pre>
            <textarea class="editor-area" ref="area" v-model="content" @input="onInput" @scroll="syncScroll"
              placeholder="先接住情绪，再谈办法。比如：&#10;「读到你说……，我能感觉到那有多难受。」"></textarea>
          </div>
          <div class="attach-photo-box">
            <div class="attach-photo-head">
              <span class="serif">随信贴一张照片或小画给 {{ ws.nickname }} <span class="muted" style="font-family:var(--sans); font-weight:normal; font-size:12px">（可选）</span></span>
            </div>
            <PhotoDrop v-model="replyPhotoUrl" upload-url="/api/volunteer/photos" compact
              :caption="'寄给' + ws.nickname + '的小画 / 照片'"
              hint="拍一张窗外的云、校园一角，或画一幅小画（请勿拍到人脸与真实姓名）" />
          </div>
          <div class="row" style="margin-top:12px">
            <span class="muted small">{{ content.length }} 字 · 修改 {{ revisionCount }} 次</span>
            <span class="legend-tag lg-block">红 = 红线拦截</span>
            <span class="legend-tag lg-sug">橙 = 建议修改</span>
            <span class="legend-tag lg-ok">绿 = 写得真好</span>
            <div class="header-spacer"></div>
            <button class="btn btn-lg" :disabled="!canSubmit" @click="submit">
              {{ submitting ? '寄出中…' : blockCount > 0 ? '有红线待修改' : '通过预审并寄出' }}
            </button>
          </div>
          <div v-if="blockCount > 0" class="banner banner-red small">
            回信触碰了 {{ blockCount }} 处伦理红线（如越界诊断/破坏双盲/替孩子做重大决定）。请按右侧批注修改——这是保护孩子，也是保护你。
          </div>
          <div v-else-if="content.trim().length < 20" class="muted small" style="margin-top:8px">写满 20 字后即可提交预审。</div>
        </div>
      </div>

      <!-- ===== 右栏：AI 督导批注 ===== -->
      <div class="ws-col">
        <div class="card" :class="blockCount > 0 ? 'card-band band-red' : review && review.passed ? 'card-band band-sage' : 'card-band band-sun'">
          <div class="card-title">AI 督导预审</div>
          <div v-if="review" class="row" style="align-items:flex-end; justify-content:space-between">
            <div>
              <div class="score-dial" :class="scoreCls">{{ score }}</div>
              <div class="muted small">共情表达分</div>
            </div>
            <div class="row">
              <span class="chip chip-red">拦截 {{ review.blockCount }}</span>
              <span class="chip chip-sun">建议 {{ review.suggestCount }}</span>
              <span class="chip chip-sage">点赞 {{ review.praiseCount }}</span>
            </div>
          </div>
          <div v-else class="empty" style="padding:18px 0">开始书写后，AI 督导会在这里逐句陪伴你。</div>
          <div v-if="review" class="banner small" :class="review.passed ? 'banner-sage' : 'banner-red'" style="margin-bottom:0">
            {{ review.passed ? '✓ 无红线问题，可以寄出。建议项不阻塞，但值得看看。' : '✗ 存在红线批注，修改后才能寄出。' }}
          </div>
        </div>

        <TransitionGroup name="anno" tag="div" class="anno-list">
          <div v-for="(a, i) in annotations" :key="a.spanStart + '-' + a.quote" class="anno-card" :class="'sev-' + sevOf(a)">
            <div class="row" style="justify-content:space-between">
              <span class="chip" :class="SEV_META[sevOf(a)].cls">{{ SEV_META[sevOf(a)].label }}</span>
              <span class="muted" style="font-size:11.5px">{{ a.principleRef }}</span>
            </div>
            <div class="anno-quote">「{{ a.quote }}」</div>
            <div>{{ a.message }}</div>
            <div v-if="a.rewriteSuggestion" class="anno-rewrite">
              <div class="muted small" style="margin-bottom:2px">示范改写</div>
              <div class="serif">{{ a.rewriteSuggestion }}</div>
              <button class="btn btn-ghost btn-sm" style="margin-top:8px" @click="adopt(a)">一键采纳改写</button>
            </div>
          </div>
        </TransitionGroup>
      </div>
    </div>

    <!-- 寄出纸飞机过场 -->
    <PaperPostOverlay :show="showFly" mode="fly" @done="onFlyDone" />

    <!-- ===== 寄出成功弹窗（纸屑 + 朱砂邮戳） ===== -->
    <Transition name="fade-only">
      <div v-if="sent" class="modal-mask" @click.self="router.push('/volunteer')">
        <div class="modal dogear">
          <span class="tape" style="left:32px; top:-11px; transform:rotate(-8deg)"></span>
          <div class="modal-bird"><OrigamiBird :size="132" :stage="3" flap /></div>
          <div class="sent-stamp" style="margin-top:-12px; position:relative; z-index:2"><span style="font-size:22px">已寄出</span><span class="small" style="font-family:var(--sans); font-weight:400">青鸟邮局</span></div>
          <h3 style="margin:10px 0 6px; font-size:22px">回信已踏上旅程</h3>
          <p class="small">{{ sent.message }}</p>
          <div class="row" style="justify-content:center; margin:12px 0">
            <span class="chip chip-sage">共情表达分 {{ sent.score }}</span>
            <span class="chip chip-sun">学时 +{{ sent.hoursEarned }}</span>
            <span v-for="b in sent.badges" :key="b" class="badge-chip">{{ b }}</span>
          </div>
          <p class="muted small">校方将把这封回信打印成信笺{{ sentPhoto ? '（含附上的照片）' : '' }}，投递到 {{ ws.nickname }} 手中。</p>
          <PhotoPolaroid v-if="sentPhoto" :src="sentPhoto" :caption="'随信寄给' + ws.nickname + '的照片 / 小画'" :width="164" style="margin:12px auto" />
          <button class="btn btn-lg" @click="router.push('/volunteer')">返回接力池</button>
        </div>
      </div>
    </Transition>
  </div>
</template>

<style scoped>
.letter-tilt { transform: rotate(-.5deg); transition: transform 250ms var(--ease-out); }
@media (hover: hover) and (pointer: fine) {
  .letter-tilt:hover { transform: rotate(0deg) translateY(-2px); }
}

.memory-card { background: var(--paper); border-top: 2px solid var(--bird-mid); }
.mem-list { margin: 6px 0 8px; padding-left: 20px; line-height: 1.8; }

.fold-meter-card {
  display: flex; align-items: center; gap: 12px;
  background: var(--paper); border: 1px solid var(--line-strong); border-radius: 2px;
  padding: 6px 18px 6px 6px; box-shadow: var(--sh-paper);
  position: relative; overflow: hidden;
}
.fold-meter-card::before {
  content: ''; position: absolute; inset: 0; pointer-events: none;
  background: repeating-linear-gradient(-45deg, transparent 0 18px, rgba(47,102,115,.035) 18px 19px);
}
.fm-bird { flex-shrink: 0; }
.fm-title { font-size: 16.5px; font-weight: 700; color: var(--bird-deep); }
.fm-steps { display: flex; gap: 5px; align-items: center; }
.fm-step {
  width: 18px; height: 18px; display: block;
  background: var(--paper-shade); border: 1px solid var(--line-strong);
  transform: rotate(45deg) scale(.72); transition: background-color 260ms ease, transform 300ms var(--ease-out);
}
.fm-step.on { background: var(--bird-mid); border-color: var(--bird); transform: rotate(45deg) scale(1); }

.legend-tag { font-size: 11.5px; padding: 2px 8px; border: 1px solid; border-radius: 1px; font-weight: 600; }
.lg-block { color: var(--cinnabar); background: var(--red-mist); border-color: #E4B7AF; }
.lg-sug { color: #8E5B16; background: var(--sun-mist); border-color: #E7CD9B; }
.lg-ok { color: #356044; background: var(--moss-mist); border-color: #B7D0BC; }

.anno-leave-active { position: relative !important; transition: opacity 180ms ease, transform 200ms var(--ease-in-out); transform-origin: top center; }
.anno-leave-to { opacity: 0; transform: perspective(600px) rotateX(-50deg); }

.modal-bird { margin-bottom: -6px; }
.attach-photo-box {
  margin-top: 12px; padding: 10px 12px; border: 1px dashed var(--line-strong);
  background: var(--paper); border-radius: 2px;
}
.attach-photo-head { display: flex; align-items: center; justify-content: space-between; font-size: 14px; color: var(--bird-deep); font-weight: 700; }
.fade-only-enter-active { transition: opacity 220ms ease; }
.fade-only-leave-active { transition: opacity 160ms ease; }
.fade-only-enter-from, .fade-only-leave-to { opacity: 0; }
</style>
