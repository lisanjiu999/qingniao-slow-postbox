<script setup>
import { ref, watch, onBeforeUnmount } from 'vue'

/**
 * 投递/寄出仪式编排（低频动作，允许 ~1.3s 完整序列）
 * 0ms      Lead: 信纸沿三道折痕上下合拢（3D rotateX）
 * 380ms    Lead: 折好的信块翻成纸飞机（两翼展开）
 * 520ms    Lead: 纸飞机沿曲线 offset-path 飞入右侧折纸邮筒
 * 1120ms   Support: 邮筒红纸旗翻起、纸屑轻跳、落戳完成
 * 1360ms   emit('done')
 */
const props = defineProps({
  show: { type: Boolean, default: false },
  mode: { type: String, default: 'post' } // 'post' 校园投递 | 'fly' 志愿者寄出
})
const emit = defineEmits(['done'])

const visible = ref(false)
const burst = ref(false)
let timer1 = null, timer2 = null, timerShow = null

function run() {
  clearTimeout(timer1); clearTimeout(timer2); clearTimeout(timerShow)
  visible.value = false
  burst.value = false
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  timerShow = setTimeout(() => { visible.value = true }, 20)
  timer1 = setTimeout(() => { burst.value = true }, reduce ? 100 : 1100)
  timer2 = setTimeout(() => {
    visible.value = false
    emit('done')
  }, reduce ? 320 : 1380)
}

function stop() {
  clearTimeout(timer1); clearTimeout(timer2); clearTimeout(timerShow)
  visible.value = false
  burst.value = false
}

watch(() => props.show, v => { if (v) run(); else stop() })
onBeforeUnmount(stop)
</script>

<template>
  <Transition name="ppo-fade">
    <div v-if="visible" class="ppo-mask" aria-live="polite">
      <div class="ppo-stage">
        <!-- 飞行轨迹虚线 -->
        <svg class="ppo-trail" width="680" height="360" viewBox="0 0 680 360" fill="none">
          <path class="ppo-trail-path" d="M 92 196 C 180 42, 360 36, 522 182"
            stroke="#2F6673" stroke-width="2" stroke-dasharray="6 8" stroke-linecap="round" opacity=".55"/>
        </svg>

        <!-- 折纸邮筒（几何折面 SVG） -->
        <div class="ppo-mailbox" :class="{ arrive: burst }">
          <svg width="180" height="190" viewBox="0 0 180 190" fill="none">
            <!-- 邮筒立柱（折纸条） -->
            <polygon points="88,142 102,142 106,184 86,184" fill="#245662"/>
            <polygon points="86,184 106,184 116,189 78,189" fill="#1E4854"/>
            <!-- 邮筒主体折面 -->
            <polygon points="30,78 86,72 86,144 30,150" fill="#2F6673" stroke="#FBF8F0" stroke-width="1.3"/>
            <polygon points="86,72 146,78 146,150 86,144" fill="#1E4854" stroke="#FBF8F0" stroke-width="1.3"/>
            <!-- 拱顶折面 -->
            <polygon points="30,78 38,52 86,42 86,72" fill="#52909B" stroke="#FBF8F0" stroke-width="1.3"/>
            <polygon points="86,42 140,52 146,78 86,72" fill="#3E7E8B" stroke="#FBF8F0" stroke-width="1.3"/>
            <polygon points="38,52 86,42 70,30 48,34" fill="#63A2AD" stroke="#FBF8F0" stroke-width="1.2"/>
            <!-- 投递口（暗槽） -->
            <polygon class="mb-slot" points="38,86 80,82 80,90 38,94" fill="#172F38"/>
            <!-- 青鸟徽标 -->
            <polygon points="52,114 64,106 74,111 62,120" fill="#F4EEE0" opacity=".92"/>
            <polygon points="62,120 74,111 70,121" fill="#D8CCB4"/>
            <!-- 红色折纸信号旗 -->
            <g class="mb-flag" :class="{ up: burst }">
              <rect x="146" y="54" width="4" height="44" fill="#B9493D"/>
              <polygon points="150,54 168,48 168,62 150,68" fill="#B9493D" stroke="#FBF8F0" stroke-width="1"/>
            </g>
            <!-- 底部文字 -->
            <text x="58" y="166" text-anchor="middle" font-size="10" fill="#2F6673" font-family="serif" letter-spacing="3">青鸟邮局</text>
          </svg>
          <!-- 邮筒落地纸屑 -->
          <div v-if="burst" class="ppo-confetti">
            <i v-for="i in 8" :key="i" :style="{ '--i': i }"></i>
          </div>
        </div>

        <!-- 折纸主角：先是一张信纸（三折） → 后是一架纸飞机 -->
        <div class="ppo-flyer">
          <!-- 平面信纸三折 -->
          <div class="ppo-letter">
            <div class="ppo-lines"></div>
            <div class="ppo-flap top"><span>青鸟慢递</span></div>
            <div class="ppo-flap bottom"></div>
          </div>
          <!-- 纸飞机：机头水平朝右(+x)，与 offset-rotate: auto 路径切线对齐 -->
          <svg class="ppo-plane" width="110" height="90" viewBox="0 0 110 90" fill="none">
            <g class="plane-wing left-wing">
              <polygon points="4,18 106,45 30,53" fill="#52909B" stroke="#FBF8F0" stroke-width="1.5" stroke-linejoin="round"/>
              <polygon points="4,18 30,53 18,42" fill="#84B6BF"/>
            </g>
            <g class="plane-wing right-wing">
              <polygon points="30,53 106,45 4,72" fill="#EFE7D5" stroke="#FBF8F0" stroke-width="1.5" stroke-linejoin="round"/>
              <polygon points="30,53 106,45 42,58" fill="#D8CCB4"/>
            </g>
          </svg>
        </div>

        <div class="ppo-caption serif">{{ mode === 'fly' ? '回信折成青鸟，正飞向孩子…' : '明信片正在折叠，投入青鸟邮筒…' }}</div>
      </div>
    </div>
  </Transition>
</template>

<style scoped>
.ppo-mask {
  position: fixed; inset: 0; z-index: 250;
  background: rgba(34, 51, 59, .5);
  display: flex; align-items: center; justify-content: center;
  pointer-events: none;
}
.ppo-stage { position: relative; width: 680px; max-width: 94vw; height: 360px; }
.ppo-trail { position: absolute; left: 0; top: 0; }
.ppo-trail-path { stroke-dashoffset: 520; stroke-dasharray: 0 520; animation: trailDraw 1.1s linear .42s forwards; }
@keyframes trailDraw {
  0% { stroke-dasharray: 0 520; }
  100% { stroke-dasharray: 520 520; }
}

.ppo-mailbox { position: absolute; left: 456px; top: 138px; z-index: 3; }
.ppo-mailbox.arrive { animation: mbBounce 420ms var(--ease-out); }
@keyframes mbBounce { 0%, 100% { transform: translateY(0); } 35% { transform: translateY(-5px) rotate(-2deg); } }
.mb-flag { transform-origin: 148px 60px; transition: transform 260ms var(--ease-out); }
.mb-flag.up { transform: rotate(-75deg); }

/* 飞行主容器沿 CSS 曲线路径运动，offset-rotate 让机头顺着轨迹转向 */
.ppo-flyer {
  position: absolute; left: 0; top: 0; z-index: 4;
  offset-path: path('M 92 196 C 180 42, 360 36, 522 182');
  offset-rotate: auto;
  offset-anchor: 50% 50%;
  animation: flyerMove 1.36s cubic-bezier(0.45, 0, 0.35, 1) forwards;
  will-change: offset-distance, transform;
}
@keyframes flyerMove {
  0% { offset-distance: 0%; transform: scale(1); }
  36% { offset-distance: 0%; transform: scale(.8); }   /* 原地折叠，不位移 */
  42% { offset-distance: 4%; transform: scale(.92); }  /* 抬离纸面 */
  82% { offset-distance: 100%; transform: scale(.62); }/* 飞入邮筒投递口 */
  100% { offset-distance: 100%; transform: scale(.2); }
}

.ppo-letter {
  position: absolute; left: -95px; top: -62px; width: 190px; height: 124px;
  background: #FDFBF5; border: 1px solid #BFB29B;
  box-shadow: 0 10px 18px -8px rgba(34,51,59,.3);
  transform-style: preserve-3d;
  animation: sheetFold 520ms cubic-bezier(0.77, 0, 0.175, 1) forwards;
}
.ppo-lines {
  position: absolute; inset: 42px 18px 20px;
  background: repeating-linear-gradient(180deg, rgba(47,102,115,.28) 0 2px, transparent 2px 14px);
}
.ppo-flap {
  position: absolute; left: -1px; right: -1px; height: 42px; background: #F4EDE0;
  border: 1px solid #D8CEBC; backface-visibility: hidden;
}
.ppo-flap.top {
  top: -1px; transform-origin: top center;
  display: flex; align-items: center; justify-content: center;
  font-family: var(--serif); font-size: 13px; color: #2F6673; font-weight: 700;
  animation: foldTop 420ms cubic-bezier(0.23, 1, 0.32, 1) .08s forwards;
}
.ppo-flap.bottom {
  bottom: -1px; height: 42px; transform-origin: bottom center;
  animation: foldBottom 420ms cubic-bezier(0.23, 1, 0.32, 1) .14s forwards;
}
@keyframes foldTop { to { transform: rotateX(-178deg); background: #E7DEC9; } }
@keyframes foldBottom { to { transform: rotateX(178deg); background: #D8CCB4; } }
@keyframes sheetFold {
  0%, 45% { opacity: 1; transform: rotateX(0) rotateZ(-4deg) scaleY(1); }
  75% { opacity: 1; transform: rotateX(24deg) rotateZ(0deg) scaleY(.72); }
  100% { opacity: 0; transform: rotateX(40deg) scaleY(.45); }
}

.ppo-plane {
  position: absolute; left: -55px; top: -45px;
  opacity: 0; overflow: visible;
  filter: drop-shadow(0 12px 10px rgba(34,51,59,.22));
  animation: planeAppear 240ms var(--ease-out) .34s forwards;
}
@keyframes planeAppear {
  from { opacity: 0; transform: scale(.5) rotate(-24deg); }
  to { opacity: 1; transform: scale(1) rotate(0deg); }
}
.right-wing { transform-origin: 106px 45px; animation: wingSettle .5s ease-out .36s both; }
@keyframes wingSettle { from { transform: rotate(16deg); } to { transform: rotate(0deg); } }

.ppo-confetti { position: absolute; left: 58px; top: 76px; }
.ppo-confetti i {
  position: absolute; width: 9px; height: 13px;
  background: var(--bird-mid); display: block;
  animation: confettiPop 760ms var(--ease-out) forwards;
}
.ppo-confetti i:nth-child(2n) { background: #D8A13C; }
.ppo-confetti i:nth-child(3n) { background: #B9493D; }
.ppo-confetti i:nth-child(4n) { background: #8DC0C8; }
@keyframes confettiPop {
  0% { opacity: 1; transform: translate(0, 0) rotate(0deg); }
  100% { opacity: 0; transform: translate(calc((var(--i) - 4.5) * 15px), calc(-30px - (var(--i) % 3) * 22px + 70px)) rotate(calc(var(--i) * 65deg)); }
}

.ppo-caption {
  position: absolute; left: 0; right: 0; bottom: -6px; margin: 0 auto; width: fit-content;
  background: #1E4854; color: #FDFBF5; padding: 8px 24px; border-radius: 2px;
  font-size: 15px; letter-spacing: .12em; border: 1px solid #52909B;
  box-shadow: 0 4px 0 rgba(34,51,59,.25);
}

.ppo-fade-enter-active, .ppo-fade-leave-active { transition: opacity 260ms ease; }
.ppo-fade-enter-from, .ppo-fade-leave-to { opacity: 0; }

@media (max-width: 760px) {
  .ppo-stage { transform: scale(.66); }
}

@media (prefers-reduced-motion: reduce) {
  .ppo-flyer { animation: none; offset-distance: 60%; }
  .ppo-flap, .ppo-letter { animation: none; }
  .ppo-letter { display: none; }
  .ppo-plane { opacity: 1; animation: none; }
  .ppo-trail-path { display: none; }
}
</style>
