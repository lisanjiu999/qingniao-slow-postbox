<script setup>
import { ref, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import api from '../api'
import { store, toast } from '../store'
import { fmtTime } from '../labels'
import WeatherBadge from '../components/WeatherBadge.vue'
import CountUp from '../components/CountUp.vue'
import OrigamiBird from '../components/OrigamiBird.vue'

const router = useRouter()
const senior = ref(false)
const pool = ref([])
const mine = ref([])
const profile = ref(null)
const claiming = ref(null)

async function load() {
  try {
    const [p, prof] = await Promise.all([api.get('/api/volunteer/pool'), api.get('/api/volunteer/profile')])
    senior.value = p.senior
    pool.value = p.pool
    mine.value = p.mine
    profile.value = prof
  } catch (e) { toast(e.message, true) }
}
onMounted(load)

async function claim(l) {
  claiming.value = l.id
  try {
    await api.post(`/api/volunteer/letters/${l.id}/claim`)
    toast('已接过这一棒，去回信台陪 ' + l.nickname + ' 说说话吧')
    router.push(`/volunteer/letter/${l.id}`)
  } catch (e) {
    toast(e.message, true)
    await load()
  } finally { claiming.value = null }
}
</script>

<template>
  <div class="page">
    <div class="vol-layout">
      <!-- 左：折纸工牌成长档案 -->
      <div class="ws-col">
        <div v-if="profile" class="badge-wrap">
          <div class="lanyard" aria-hidden="true"></div>
          <div class="card id-badge dogear">
            <div class="badge-slot"></div>
            <div class="badge-head">
              <OrigamiBird :size="68" :stage="3" />
              <div>
                <div class="serif badge-name">{{ profile.user.displayName }}</div>
                <div class="muted small">{{ profile.user.teamName || '青鸟邮局' }}</div>
              </div>
            </div>
            <div class="row" style="margin-top:10px">
              <span class="chip" :class="senior ? 'chip-sage' : 'chip-amber'">{{ senior ? '资深接力员' : '新手接力员' }}</span>
              <span class="chip">已回信 {{ profile.user.lettersReplied }} 封</span>
            </div>
            <div v-if="!senior" style="margin-top:12px">
              <div class="muted small">再回 {{ Math.max(0, 10 - profile.user.lettersReplied) }} 封即可守护「薄雾」信件</div>
              <div class="metric-bar"><i :style="{ width: Math.min(100, profile.user.lettersReplied * 10) + '%' }"></i></div>
            </div>
            <hr class="divider">
            <div class="grid grid-3" style="text-align:center; gap:8px">
              <div><div class="stat-num"><CountUp :value="Number(profile.hours) || 0" decimals="0" /></div><div class="muted small">实践学时</div></div>
              <div><div class="stat-num"><CountUp :value="Number(profile.onePassRate) || 0" suffix="%" /></div><div class="muted small">一次通过率</div></div>
              <div><div class="stat-num"><CountUp :value="Number(profile.avgScore) || 0" /></div><div class="muted small">平均批注分</div></div>
            </div>
            <hr class="divider">
            <div class="muted small" style="margin-bottom:8px">折纸勋章 · 成长印记</div>
            <div class="row">
              <span v-for="b in profile.user.badges" :key="b" class="badge-chip">
                <svg width="13" height="13" viewBox="0 0 16 16"><polygon points="8,0 10,5 16,6 12,10 13,16 8,13 3,16 4,10 0,6 6,5" fill="#CE9838"/></svg>
                {{ b }}
              </span>
              <span v-if="!profile.user.badges?.length" class="muted small">完成第一封回信即可点亮「初次回信」</span>
            </div>
            <details class="history-item" style="margin-top:14px">
              <summary>实践学时记录（{{ profile.logs.length }} 条，可导出证明）</summary>
              <table class="table" style="margin-top:8px">
                <tbody>
                  <tr v-for="log in profile.logs" :key="log.id">
                    <td class="small">{{ fmtTime(log.createdAt) }}</td>
                    <td class="small">{{ log.kind }} · 信件 #{{ log.letterId }}</td>
                    <td class="small">+{{ log.hours }}h</td>
                  </tr>
                </tbody>
              </table>
              <div v-if="!profile.logs.length" class="muted small" style="padding:8px 0">还没有记录</div>
            </details>
          </div>
        </div>

        <div class="card principles-card">
          <div class="card-title">回信四原则 · 折在心里</div>
          <div class="principle">
            <span class="fold-tag">先</span>
            <div><b>先共情，后建议</b><p>先接住情绪，再谈办法</p></div>
          </div>
          <div class="principle">
            <span class="fold-tag">不</span>
            <div><b>不评判、不说教</b><p>「你应该」是禁语</p></div>
          </div>
          <div class="principle">
            <span class="fold-tag">界</span>
            <div><b>不诊断、不承诺保密例外</b><p>危机交给持证督导</p></div>
          </div>
          <div class="principle" style="border:none; padding-bottom:0">
            <span class="fold-tag">微</span>
            <div><b>具体而微小的陪伴</b><p>给孩子一个可抓住的资源</p></div>
          </div>
        </div>
      </div>

      <!-- 右：任务与接力池 -->
      <div class="ws-col">
        <h3 class="section-title" style="margin-top:0">我的回信任务</h3>
        <div v-if="mine.length" class="grid grid-2">
          <div v-for="l in mine" :key="l.id" class="card card-band band-sun task-card">
            <div class="card-title"><span class="serif">{{ l.nickname }}</span><WeatherBadge :level="l.riskLevel" /></div>
            <div class="muted small">{{ l.anonymousCode }} · {{ fmtTime(l.createdAt) }}</div>
            <p class="small hand-excerpt">{{ (l.contentMasked || '').slice(0, 60) }}…</p>
            <button class="btn btn-warn" @click="router.push(`/volunteer/letter/${l.id}`)">继续回信</button>
          </div>
        </div>
        <div v-else class="card"><div class="empty">手上没有进行中的回信，从下面的接力池接一棒吧。</div></div>

        <h3 class="section-title">青鸟接力池</h3>
        <div class="banner banner-sage small" v-if="!senior">
          你目前是新手接力员，先守护「晴空」信件；累计回信满 10 封后，即可接过「薄雾」等更需要经验的信。
        </div>
        <div v-if="pool.length" class="grid grid-2">
          <div v-for="l in pool" :key="l.id" class="card pool-card" :class="{ locked: !senior && l.seniorOnly === 1 }">
            <!-- 3D 翻盖信封装饰头 -->
            <div class="env-top" aria-hidden="true">
              <div class="env-letter-peek" :class="'lv-' + l.riskLevel"></div>
              <div class="env-back"></div>
              <div class="env-flap"></div>
              <div class="env-front"></div>
            </div>
            <div class="pool-body">
              <div class="card-title">
                <span class="serif">{{ l.nickname }}</span>
                <WeatherBadge :level="l.riskLevel" />
                <span v-if="l.imagePath" class="chip chip-sage" title="这封信夹带了一张照片或小画">附照片</span>
                <span v-if="l.seniorOnly" class="chip chip-amber">需资深</span>
              </div>
              <div class="muted small">{{ l.anonymousCode }} · {{ l.schoolName }} · {{ fmtTime(l.createdAt) }}</div>
              <p class="small hand-excerpt">{{ (l.contentMasked || '').slice(0, 80) }}…</p>
              <button class="btn" :disabled="claiming === l.id || (!senior && l.seniorOnly === 1)" @click="claim(l)">
                {{ !senior && l.seniorOnly === 1 ? '满10封后可接' : claiming === l.id ? '接棒中…' : '接过这一棒' }}
              </button>
            </div>
          </div>
        </div>
        <div v-else class="card"><div class="empty">接力池暂时空了——每一封来信都有人在守护。</div></div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.vol-layout { display: grid; grid-template-columns: 350px minmax(0, 1fr); gap: 20px; align-items: start; }
@media (max-width: 980px) { .vol-layout { grid-template-columns: 1fr; } }

.badge-wrap { position: relative; padding-top: 18px; }
.lanyard {
  position: absolute; top: -12px; left: 50%; width: 92px; height: 36px; transform: translateX(-50%);
  background: repeating-linear-gradient(45deg, var(--bird) 0 8px, var(--bird-mid) 8px 16px);
  clip-path: polygon(14% 0, 86% 0, 100% 100%, 0 100%);
  opacity: .9; z-index: 0;
}
.id-badge { padding-top: 26px; box-shadow: var(--sh-stack); }
.badge-slot {
  position: absolute; top: 11px; left: 50%; transform: translateX(-50%);
  width: 44px; height: 7px; background: var(--desk-deep);
  border: 1px solid var(--line-strong); border-radius: 4px;
  box-shadow: inset 0 1px 2px rgba(34,51,59,.2);
}
.badge-head { display: flex; align-items: center; gap: 10px; }
.badge-name { font-size: 19px; font-weight: 900; line-height: 1.3; }

.principles-card { background: var(--paper); }
.principle { display: flex; gap: 12px; align-items: flex-start; padding: 10px 0; border-bottom: 1px dashed var(--line); }
.principle b { font-family: var(--serif); font-size: 14px; }
.principle p { margin: 2px 0 0; font-size: 12.5px; color: var(--ink-soft); }
.fold-tag {
  width: 26px; height: 30px; flex-shrink: 0; display: flex; align-items: center; justify-content: center;
  background: var(--bird); color: var(--paper-white); font-family: var(--serif); font-weight: 700; font-size: 13px;
  clip-path: polygon(0 0, 100% 0, 100% 100%, 50% 80%, 0 100%);
}

.hand-excerpt { font-family: var(--hand); font-size: 16px; line-height: 1.75; margin: 10px 0 14px; color: #33454C; }
.task-card:hover { box-shadow: var(--sh-lift); transform: translateY(-2px); transition: transform 200ms var(--ease-out), box-shadow 200ms ease; }

/* 3D 翻盖信封卡 */
.pool-card { padding: 0; overflow: hidden; perspective: 700px; transition: transform 240ms var(--ease-out), box-shadow 240ms ease; }
.pool-body { padding: 14px 20px 20px; position: relative; background: var(--paper-white); }
.env-top {
  position: relative; height: 58px; background: var(--paper-amber);
  border-bottom: 1px solid var(--line-strong);
  perspective: 420px; transform-style: preserve-3d; overflow: visible;
}
.env-back { position: absolute; inset: 0; background: #EFE3C8; }
.env-letter-peek {
  position: absolute; left: 10%; right: 10%; bottom: 6px; height: 48px;
  background: var(--paper-white); border: 1px solid var(--line-strong);
  box-shadow: 0 2px 4px rgba(34,51,59,.1);
  transition: transform 300ms var(--ease-out);
  background-image: linear-gradient(180deg, transparent 10px, var(--bird-mid) 10px 12px, transparent 12px 20px, rgba(47,102,115,.3) 20px 21px);
}
.env-flap {
  position: absolute; left: 0; right: 0; top: 0; height: 42px;
  background: #E2D0AC;
  clip-path: polygon(0 0, 100% 0, 50% 100%);
  transform-origin: top center; z-index: 4;
  transition: transform 380ms var(--ease-out);
  filter: drop-shadow(0 2px 1px rgba(34,51,59,.16));
}
.env-flap::after {
  content: ''; position: absolute; left: 50%; top: 32px; width: 14px; height: 14px;
  transform: translateX(-50%); background: var(--cinnabar);
  clip-path: polygon(50% 0, 100% 28%, 100% 72%, 50% 100%, 0 72%, 0 28%);
  opacity: .85;
}
.env-front {
  position: absolute; left: 0; right: 0; bottom: 0; height: 42px; z-index: 3;
  background: #FBF6EA;
  clip-path: polygon(0 0, 50% 62%, 100% 0, 100% 100%, 0 100%);
}
@media (hover: hover) and (pointer: fine) {
  .pool-card:not(.locked):hover { transform: translateY(-3px); box-shadow: var(--sh-lift); }
  .pool-card:not(.locked):hover .env-flap { transform: rotateX(-172deg); }
  .pool-card:not(.locked):hover .env-letter-peek { transform: translateY(-16px); }
}
.pool-card.locked { opacity: .78; }
</style>
