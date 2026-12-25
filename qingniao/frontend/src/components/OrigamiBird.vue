<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'

/**
 * 青白双面折纸鸟
 * stage: 0 平面方纸(折了一个角) → 1 三角基本形 → 2 雏鸟初折 → 3 完整青鸟
 * 所有折面之间用 #FBF8F0 细描边模拟「纸张裁切厚度」，正面青蓝、背面米白。
 */
const props = defineProps({
  size: { type: Number, default: 260 },
  stage: { type: Number, default: 3 },
  interactive: { type: Boolean, default: false },
  flap: { type: Boolean, default: false },
  idleBreath: { type: Boolean, default: false }
})

const wrap = ref(null)
const rx = ref(0)
const ry = ref(0)
const burst = ref(false)

// 弹簧物理参数（阻尼比约 0.6，轻微回弹、不生硬）
let raf = null
const spring = { x: 0, y: 0, vx: 0, vy: 0, tx: 0, ty: 0, wing: 0, wv: 0, wtx: 0 }
const wingTilt = ref(0)

function tick() {
  const k = 0.12, d = 0.76
  spring.vx = (spring.vx + (spring.tx - spring.x) * k) * d
  spring.vy = (spring.vy + (spring.ty - spring.y) * k) * d
  spring.x += spring.vx
  spring.y += spring.vy
  spring.wv = (spring.wv + (spring.wtx - spring.wing) * 0.16) * 0.72
  spring.wing += spring.wv

  rx.value = spring.y * -9
  ry.value = spring.x * 13
  wingTilt.value = spring.wing

  if (Math.abs(spring.vx) > 0.002 || Math.abs(spring.vy) > 0.002 || Math.abs(spring.wv) > 0.002 ||
      Math.abs(spring.tx - spring.x) > 0.002 || Math.abs(spring.ty - spring.y) > 0.002 ||
      Math.abs(spring.wtx - spring.wing) > 0.1) {
    raf = requestAnimationFrame(tick)
  } else {
    raf = null
  }
}
function kick() { if (!raf) raf = requestAnimationFrame(tick) }

function onMove(e) {
  if (!props.interactive || !wrap.value) return
  const r = wrap.value.getBoundingClientRect()
  const nx = ((e.clientX - r.left) / r.width - 0.5) * 2
  const ny = ((e.clientY - r.top) / r.height - 0.5) * 2
  spring.tx = nx; spring.ty = ny
  spring.wtx = -8 + Math.abs(nx) * -14
  kick()
}
function onEnter() {
  if (!props.interactive) return
  spring.wtx = -24
  kick()
}
function onLeave() {
  spring.tx = 0; spring.ty = 0; spring.wtx = 0
  kick()
}
let burstTimer = null
function flapNow() {
  burst.value = true
  clearTimeout(burstTimer)
  burstTimer = setTimeout(() => { burst.value = false }, 1300)
}
function onClick() {
  if (props.interactive || props.stage === 3) flapNow()
}

defineExpose({ flapNow })
onBeforeUnmount(() => { if (raf) cancelAnimationFrame(raf); clearTimeout(burstTimer) })

const groupStyle = computed(() => ({
  transform: `rotateX(${rx.value.toFixed(2)}deg) rotateY(${ry.value.toFixed(2)}deg)`
}))
</script>

<template>
  <div ref="wrap" class="ob-wrap" :style="{ width: size + 'px', height: size * 0.76 + 'px' }"
    :class="{ interactive, flapping: flap || burst, breathing: idleBreath && !interactive }"
    @pointermove="onMove" @pointerenter="onEnter" @pointerleave="onLeave" @click="onClick">
    <div class="ob-perspective">
      <div class="ob-group" :style="interactive ? groupStyle : null">
        <Transition name="fold-morph" mode="out-in">
          <!-- 阶段 0：青白双面方纸，折起一角 -->
          <svg v-if="stage === 0" key="s0" class="ob-svg" viewBox="0 0 240 180" fill="none">
            <ellipse cx="120" cy="162" rx="76" ry="8" fill="rgba(34,51,59,.10)"/>
            <polygon points="120,20 214,90 120,158 26,90" fill="#EFE7D5" stroke="#FBF8F0" stroke-width="1.4" stroke-linejoin="round"/>
            <polygon points="120,20 214,90 120,90" fill="#F7F1E3"/>
            <polygon points="26,90 120,90 120,158" fill="#E2D7C0"/>
            <polygon points="120,90 214,90 120,158" fill="#EDE5D3"/>
            <!-- 虚线谷折参考线 -->
            <path d="M26 90 H214 M120 20 V158" stroke="#52909B" stroke-width="1.2" stroke-dasharray="5 5" opacity=".65"/>
            <!-- 左上角折过来的蓝色纸背 -->
            <polygon points="120,20 84,49 156,49" fill="#2F6673" opacity=".0"/>
            <g class="corner-fold">
              <polygon points="120,20 78,52 120,78 162,52" fill="none"/>
              <polygon points="120,20 120,68 164,50" fill="#52909B" stroke="#FBF8F0" stroke-width="1.4" stroke-linejoin="round"/>
              <polygon points="120,20 120,68 76,50" fill="#2F6673" stroke="#FBF8F0" stroke-width="1.4" stroke-linejoin="round"/>
            </g>
            <!-- 纸上印着的小青鸟墨印 -->
            <path d="M132 104 l14 -9 6 7 -12 4 z" fill="#2F6673" opacity=".35"/>
          </svg>

          <!-- 阶段 1：三角基本形 -->
          <svg v-else-if="stage === 1" key="s1" class="ob-svg" viewBox="0 0 240 180" fill="none">
            <ellipse cx="120" cy="162" rx="82" ry="8" fill="rgba(34,51,59,.11)"/>
            <polygon points="120,16 32,150 120,150" fill="#3E7E8B" stroke="#FBF8F0" stroke-width="1.4" stroke-linejoin="round"/>
            <polygon points="120,16 120,150 208,150" fill="#EFE7D5" stroke="#FBF8F0" stroke-width="1.4" stroke-linejoin="round"/>
            <polygon points="32,150 78,116 120,150" fill="#245662" stroke="#FBF8F0" stroke-width="1.4" stroke-linejoin="round"/>
            <polygon points="120,150 162,116 208,150" fill="#D8CCB4" stroke="#FBF8F0" stroke-width="1.4" stroke-linejoin="round"/>
            <path d="M120 16 V150" stroke="#FBF8F0" stroke-width="1.6"/>
            <path d="M60 86 L120 104 L180 86" stroke="#52909B" stroke-width="1.2" stroke-dasharray="4 4" opacity=".7"/>
          </svg>

          <!-- 阶段 2：雏鸟初折（翅膀未完全张开） -->
          <svg v-else-if="stage === 2" key="s2" class="ob-svg" viewBox="0 0 240 180" fill="none">
            <ellipse cx="116" cy="156" rx="78" ry="8" fill="rgba(34,51,59,.12)"/>
            <polygon points="20,38 70,110 100,100" fill="#245662" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
            <polygon points="20,38 100,100 124,92" fill="#E2D8C3" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
            <g class="wing-far">
              <polygon points="122,88 144,26 150,96" fill="#1E4854" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
              <polygon points="144,26 172,104 150,96" fill="#52909B" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
            </g>
            <polygon points="70,110 122,90 116,140" fill="#2A616E" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
            <polygon points="122,90 172,110 116,140" fill="#52909B" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
            <g>
              <polygon points="148,112 178,40 188,50 166,116" fill="#245662" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
              <polygon points="178,40 192,45 224,62 186,56" fill="#84B6BF" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
              <polygon points="186,56 224,62 206,72" fill="#2F6673" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
            </g>
            <g class="wing-near">
              <polygon points="68,30 70,110 104,100" fill="#52909B" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
              <polygon points="68,30 104,100 122,90" fill="#F4EEE0" stroke="#FBF8F0" stroke-width="1.3" stroke-linejoin="round"/>
            </g>
          </svg>

          <!-- 阶段 3：完整折纸青鸟（青蓝 + 米白内翼） -->
          <svg v-else key="s3" class="ob-svg" viewBox="0 0 240 180" fill="none">
            <ellipse class="bird-shadow" cx="114" cy="160" rx="80" ry="8" fill="rgba(34,51,59,.12)"/>
            <!-- 尾：外侧青蓝 + 内侧米白纸背 -->
            <polygon points="12,28 66,104 92,96" fill="#245662" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>
            <polygon points="12,28 92,96 122,86" fill="#E7DCC6" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>

            <!-- 远侧翅膀 -->
            <g class="wing-far">
              <polygon points="122,86 142,6 144,88" fill="#1E4854" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>
              <polygon points="142,6 168,98 144,88" fill="#3E7E8B" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>
            </g>

            <!-- 躯干菱形折面 -->
            <polygon points="66,104 122,86 114,134" fill="#2A616E" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>
            <polygon points="122,86 170,104 142,116" fill="#63A2AD" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>
            <polygon points="122,86 142,116 114,134" fill="#3E7E8B" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>

            <!-- 颈与头喙 -->
            <polygon points="144,108 176,32 184,44 162,112" fill="#2A616E" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>
            <polygon points="176,32 190,38 222,56 184,48" fill="#8DC0C8" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>
            <polygon points="184,48 222,56 206,67 178,60" fill="#1E4854" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>

            <!-- 近侧主翼：外侧青蓝 + 内折米白 -->
            <g class="wing-near" :style="wingTilt ? { transform: `rotate(${wingTilt.toFixed(2)}deg)` } : null">
              <polygon points="48,4 66,104 94,94" fill="#52909B" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>
              <polygon points="48,4 94,94 122,86" fill="#F4EEE0" stroke="#FBF8F0" stroke-width="1.25" stroke-linejoin="round"/>
              <path d="M48 4 L122 86" stroke="rgba(255,255,255,.7)" stroke-width="1"/>
            </g>
          </svg>
        </Transition>
      </div>
    </div>
  </div>
</template>

<style scoped>
.ob-wrap { position: relative; user-select: none; }
.ob-wrap.interactive { cursor: pointer; }
.ob-perspective { width: 100%; height: 100%; perspective: 900px; }
.ob-group { width: 100%; height: 100%; transform-style: preserve-3d; transition: transform 120ms linear; }
.ob-svg { width: 100%; height: 100%; overflow: visible; display: block; }

/* 折面阶段切换：像把一张纸沿轴翻开 */
.fold-morph-enter-active { transition: transform 320ms var(--ease-out), opacity 260ms ease; transform-origin: left center; }
.fold-morph-leave-active { transition: transform 200ms var(--ease-in-out), opacity 180ms ease; transform-origin: right center; }
.fold-morph-enter-from { opacity: 0; transform: perspective(700px) rotateY(75deg); }
.fold-morph-leave-to { opacity: 0; transform: perspective(700px) rotateY(-75deg); }

.wing-near { transform-origin: 104px 92px; transform-box: view-box; }
.wing-far { transform-origin: 140px 88px; transform-box: view-box; }

/* 低频呼吸：7s 一次轻扇 */
.breathing .wing-near { animation: breathNear 7s ease-in-out infinite; }
.breathing .wing-far { animation: breathFar 7s ease-in-out infinite; }

/* 点击/寄出振翅 */
.flapping .wing-near { animation: flapNear .62s var(--ease-in-out) 2; }
.flapping .wing-far { animation: flapFar .62s var(--ease-in-out) 2; }
.flapping .bird-shadow { animation: shadowPulse .62s ease-in-out 2; }

.corner-fold { transform-origin: 120px 50px; transition: transform 300ms var(--ease-out); }
.ob-wrap:hover .corner-fold { transform: rotate(-6deg); }

@keyframes breathNear { 0%, 78%, 100% { transform: rotate(0deg); } 86% { transform: rotate(-13deg); } 93% { transform: rotate(-4deg); } }
@keyframes breathFar { 0%, 78%, 100% { transform: rotate(0deg); } 86% { transform: rotate(11deg); } 93% { transform: rotate(3deg); } }
@keyframes flapNear { 0%, 100% { transform: rotate(0deg); } 50% { transform: rotate(-24deg) translateY(-4px); } }
@keyframes flapFar { 0%, 100% { transform: rotate(0deg); } 50% { transform: rotate(18deg) translateY(-3px); } }
@keyframes shadowPulse { 0%, 100% { transform: scaleX(1); opacity: 1; } 50% { transform: scaleX(.88); opacity: .65; } }

@media (prefers-reduced-motion: reduce) {
  .wing-near, .wing-far, .bird-shadow, .corner-fold { animation: none !important; transform: none !important; }
}
</style>
