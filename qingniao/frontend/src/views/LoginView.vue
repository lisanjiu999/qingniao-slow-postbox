<script setup>
import { ref, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import api from '../api'
import { setSession, roleHome, toast } from '../store'
import OrigamiBird from '../components/OrigamiBird.vue'

const router = useRouter()
const role = ref('SCHOOL')
const username = ref('')
const password = ref('')
const loading = ref(false)
const folding = ref(false)
const flashU = ref(false)
const birdRef = ref(null)
const sceneRef = ref(null)

// 纸屑弹簧视差（正反相位错动，营造纸堆层次）
const scraps = ref([
  { c: '#CBE0E2', w: 210, h: 210, x: '6%', y: '8%', r: -16, depth: -28 },
  { c: '#F2D89A', w: 150, h: 150, x: '72%', y: '5%', r: 22, depth: 36 },
  { c: '#EAC2B9', w: 180, h: 180, x: '80%', y: '72%', r: -12, depth: -22 },
  { c: '#D9DEC9', w: 130, h: 130, x: '12%', y: '78%', r: 14, depth: 30 },
  { c: '#E3D7BF', w: 96, h: 96, x: '48%', y: '86%', r: 35, depth: -16 }
])
const sPos = ref({ x: 0, y: 0 })
let raf = null
const sp = { x: 0, y: 0, vx: 0, vy: 0, tx: 0, ty: 0 }

function tick() {
  sp.vx = (sp.vx + (sp.tx - sp.x) * 0.09) * 0.8
  sp.vy = (sp.vy + (sp.ty - sp.y) * 0.09) * 0.8
  sp.x += sp.vx; sp.y += sp.vy
  sPos.value = { x: sp.x, y: sp.y }
  if (Math.abs(sp.vx) > 0.002 || Math.abs(sp.vy) > 0.002 || Math.abs(sp.tx - sp.x) > 0.002 || Math.abs(sp.ty - sp.y) > 0.002) {
    raf = requestAnimationFrame(tick)
  } else raf = null
}
function onSceneMove(e) {
  if (window.matchMedia('(prefers-reduced-motion: reduce)').matches) return
  const r = sceneRef.value.getBoundingClientRect()
  sp.tx = ((e.clientX - r.left) / r.width - 0.5) * 2
  sp.ty = ((e.clientY - r.top) / r.height - 0.5) * 2
  if (!raf) raf = requestAnimationFrame(tick)
}
function onSceneLeave() {
  sp.tx = 0; sp.ty = 0
  if (!raf) raf = requestAnimationFrame(tick)
}
onBeforeUnmount(() => cancelAnimationFrame(raf))

const roles = [
  { key: 'SCHOOL', name: '校园端', desc: '老师 · 投递与关怀', icon: 'post' },
  { key: 'VOLUNTEER', name: '志愿者端', desc: '大学生 · 接力回信', icon: 'pen' },
  { key: 'SUPERVISOR', name: '督导端', desc: '持证心理师 · 守护', icon: 'shield' }
]

const demoAccounts = {
  SCHOOL: [
    { u: 'teacher1', label: '青川二中 · 林老师' },
    { u: 'teacher2', label: '云溪小学 · 周老师' }
  ],
  VOLUNTEER: [
    { u: 'vol1', label: '新手 · 3封' },
    { u: 'vol2', label: '资深 · 12封' },
    { u: 'vol3', label: '进阶 · 6封' }
  ],
  SUPERVISOR: [
    { u: 'sup1', label: '持证督导 · 顾老师' }
  ]
}

let flashTimer = null
let unmounted = false
onBeforeUnmount(() => { unmounted = true; clearTimeout(flashTimer) })

function fill(u) {
  username.value = u
  password.value = '123456'
  flashU.value = false
  requestAnimationFrame(() => { flashU.value = true })
  clearTimeout(flashTimer)
  flashTimer = setTimeout(() => { flashU.value = false }, 420)
}

async function login() {
  if (loading.value) return
  if (!username.value || !password.value) return toast('请输入账号和密码', true)
  loading.value = true
  try {
    const data = await api.post('/api/auth/login', { username: username.value, password: password.value })
    if (unmounted) return
    setSession(data.token, data.user)
    toast('欢迎回到青鸟邮局，' + data.user.displayName)
    birdRef.value?.flapNow()
    const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
    if (!reduce) {
      folding.value = true
      await new Promise(r => setTimeout(r, 420))
    }
    if (!unmounted) router.push(roleHome[data.user.role])
  } catch (e) {
    if (!unmounted) toast(e.message, true)
  } finally {
    if (!unmounted) loading.value = false
  }
}
</script>

<template>
  <div class="login-wrap" ref="sceneRef" @pointermove="onSceneMove" @pointerleave="onSceneLeave">
    <!-- 散落色纸屑：反向弹簧视差 -->
    <div v-for="(s, i) in scraps" :key="i" class="scrap"
      :style="{
        width: s.w + 'px', height: s.h + 'px', background: s.c, left: s.x, top: s.y,
        boxShadow: '0 1px 0 rgba(34,51,59,.08), 0 10px 14px -10px rgba(34,51,59,.25)',
        transform: `translate3d(${(sPos.x * s.depth).toFixed(1)}px, ${(sPos.y * s.depth).toFixed(1)}px, 0) rotate(${s.r + sPos.x * 2}deg)`,
        clipPath: i % 2 ? 'polygon(0 0, 100% 6%, 94% 100%, 0 96%)' : 'polygon(4% 0, 100% 0, 96% 100%, 0 92%)'
      }"></div>

    <div class="login-stage">
      <div class="card login-card" :class="{ folding }">
        <span class="tape" style="left:36px; top:-11px; transform:rotate(-9deg)"></span>
        <span class="tape tape-teal" style="right:36px; top:-11px; transform:rotate(8deg)"></span>

        <!-- 左：折纸英雄区 -->
        <div class="login-hero">
          <!-- 折痕图纸（Creased Pattern）背景 -->
          <svg class="crease-bg" width="460" height="460" viewBox="0 0 460 460" fill="none" aria-hidden="true">
            <g class="crease-line">
              <path d="M70 70 H390 V390 H70 Z" stroke="#2F6673" stroke-width="1.2" opacity=".35"/>
              <path d="M70 70 L390 390 M390 70 L70 390 M230 70 V390 M70 230 H390" stroke="#2F6673" stroke-width="1" stroke-dasharray="6 5" opacity=".28"/>
              <path d="M70 230 L230 70 L390 230 L230 390 Z" stroke="#B9493D" stroke-width="1" opacity=".22"/>
              <path d="M150 150 L310 310 M310 150 L150 310" stroke="#2F6673" stroke-width=".9" stroke-dasharray="2 4" opacity=".25"/>
            </g>
          </svg>

          <div class="hero-top">
            <span class="eyebrow-seal">县域青少年心灵邮局</span>
          </div>
          <h1>青鸟慢递</h1>
          <p class="hero-tag serif">把说不出口的心事，折成一只青鸟。</p>

          <div class="hero-bird-stage">
            <OrigamiBird ref="birdRef" :size="340" :stage="3" interactive idleBreath />
            <div class="bird-hint muted">轻触纸鸟，它会为你展翅</div>
          </div>

          <div class="hero-values">
            <div class="hv-item">
              <svg width="22" height="22" viewBox="0 0 24 24" fill="none"><polygon points="3,8 12,3 21,8 12,13" fill="#2F6673"/><polygon points="3,8 12,13 12,21 3,16" fill="#245662"/><polygon points="21,8 12,13 12,21 21,16" fill="#52909B"/></svg>
              <div><b>双盲匿名</b><span>姓名藏在纸折背后，心事只属于孩子</span></div>
            </div>
            <div class="hv-item">
              <svg width="22" height="22" viewBox="0 0 24 24" fill="none"><polygon points="4,19 17,4 20,7 7,22" fill="#D9A441"/><polygon points="4,19 3,22 7,22 7,21" fill="#2F6673"/></svg>
              <div><b>AI 督导共笔</b><span>荧光笔逐句批注，先接住情绪再寄出</span></div>
            </div>
            <div class="hv-item">
              <svg width="22" height="22" viewBox="0 0 24 24" fill="none"><polygon points="12,2 22,6 20,16 12,22 4,16 2,6" fill="#B9493D"/><polygon points="12,2 12,22 4,16 2,6" fill="#9A3B30"/></svg>
              <div><b>危机熔断</b><span>红灯信件不进志愿池，直达持证督导</span></div>
            </div>
          </div>
        </div>

        <!-- 右：折纸表单 -->
        <div class="login-form">
          <div class="row" style="justify-content:space-between; margin-bottom:14px">
            <h3 style="margin:0; font-size:20px">开启一张信纸</h3>
            <div class="paper-seal seal-in" style="width:44px;height:44px;padding:2px;font-size:15px">青鸟</div>
          </div>

          <div class="role-cards">
            <div v-for="r in roles" :key="r.key" class="role-card" :class="{ active: role === r.key }" @click="role = r.key">
              <svg width="26" height="26" viewBox="0 0 28 28" fill="none" style="margin-bottom:4px">
                <template v-if="r.icon === 'post'">
                  <polygon points="14,3 25,9 14,15 3,9" fill="#52909B"/>
                  <polygon points="3,9 14,15 14,25 3,19" fill="#2F6673"/>
                  <polygon points="25,9 14,15 14,25 25,19" fill="#1E4854"/>
                </template>
                <template v-else-if="r.icon === 'pen'">
                  <polygon points="5,23 19,4 23,6 9,25" fill="#2F6673"/>
                  <polygon points="5,23 7,25 10,24 9,25" fill="#B9493D"/>
                  <polygon points="19,4 23,6 24,3 21,2" fill="#D8CCB4"/>
                </template>
                <template v-else>
                  <polygon points="14,3 24,7 22,17 14,25" fill="#2F6673"/>
                  <polygon points="14,3 14,25 6,17 4,7" fill="#52909B"/>
                </template>
              </svg>
              <b>{{ r.name }}</b>
              <span class="muted">{{ r.desc }}</span>
            </div>
          </div>

          <div class="muted" style="margin-bottom:2px">演示账号 · 点纸片快速填入（密码 123456）</div>
          <div class="demo-accounts">
            <span v-for="a in demoAccounts[role]" :key="a.u" class="chip" @click="fill(a.u)">{{ a.u }} · {{ a.label }}</span>
          </div>

          <div class="field">
            <label>账号</label>
            <input type="text" v-model="username" :class="{ flash: flashU }" placeholder="如 teacher1 / vol2 / sup1" @keyup.enter="login">
          </div>
          <div class="field">
            <label>密码</label>
            <input type="password" v-model="password" placeholder="演示密码 123456" @keyup.enter="login">
          </div>
          <button class="btn btn-lg" style="width:100%; margin-top:4px" :disabled="loading" @click="login">
            {{ loading ? '正在折叠信纸…' : '进入青鸟邮局' }}
          </button>
          <p class="muted small" style="text-align:center; margin:16px 0 0; font-family:var(--serif)">有些心事说不出口，却写得出来。我们慢慢听。</p>
        </div>
      </div>
    </div>
  </div>
</template>

<style scoped>
.hero-top { position: relative; z-index: 2; }
.eyebrow-seal {
  display: inline-block; font-family: var(--serif); font-size: 12.5px; letter-spacing: .2em;
  color: var(--bird-deep); border-bottom: 1.5px solid var(--bird); padding-bottom: 3px;
}
.hero-tag { font-size: 17px; color: var(--ink); margin: 0; position: relative; z-index: 2; }
.crease-bg { position: absolute; left: 50%; top: 42%; transform: translate(-50%, -50%); pointer-events: none; }
.hero-bird-stage { position: relative; z-index: 2; display: flex; flex-direction: column; align-items: center; margin: 6px 0 14px; }
.bird-hint { font-family: var(--serif); font-size: 12px; margin-top: -6px; letter-spacing: .1em; opacity: .85; }
.hero-values { display: flex; flex-direction: column; gap: 10px; position: relative; z-index: 2; border-top: 1px dashed var(--line-strong); padding-top: 16px; }
.hv-item { display: flex; align-items: center; gap: 11px; }
.hv-item b { font-family: var(--serif); font-size: 14px; margin-right: 8px; }
.hv-item span { font-size: 12.5px; color: var(--ink-soft); }
input.flash { animation: inkFlash 420ms ease; }
@keyframes inkFlash { 0% { background: #F3E7CB; } 100% { background: var(--paper-white); } }
@media (max-width: 960px) {
  .login-card { grid-template-columns: 1fr; }
  .login-hero { padding: 32px 26px; }
  .login-form { padding: 30px 26px; }
  .hero-bird-stage { margin: 0; }
}
</style>
