<script setup>
import { ref, computed, watch, onBeforeUnmount } from 'vue'

const props = defineProps({
  src: { type: String, default: '' },
  caption: { type: String, default: '' },
  width: { type: Number, default: 196 },
  tilt: { type: Number, default: null }
})
const emit = defineEmits(['zoom'])
const zoomed = ref(false)

const angle = computed(() => {
  if (props.tilt !== null) return props.tilt
  let h = 0
  for (let i = 0; i < (props.src || '').length; i++) h = (h * 31 + props.src.charCodeAt(i)) % 100
  return ((h % 40) - 20) / 10 // -2.0 ~ +2.0 deg 确定性轻倾
})

let prevOverflow = ''
function open() {
  prevOverflow = document.body.style.overflow
  document.body.style.overflow = 'hidden'
  zoomed.value = true
  emit('zoom', props.src)
}
function close() {
  if (!zoomed.value) return
  zoomed.value = false
  document.body.style.overflow = prevOverflow
}
function onKey(e) { if (zoomed.value && e.key === 'Escape') close() }
watch(zoomed, v => { if (!v) document.body.style.overflow = prevOverflow })
window.addEventListener('keydown', onKey)
onBeforeUnmount(() => {
  window.removeEventListener('keydown', onKey)
  if (zoomed.value) document.body.style.overflow = prevOverflow
})
</script>

<template>
  <figure v-if="src" class="polaroid" :style="{ width: width + 'px', transform: `rotate(${angle}deg)` }" @click.stop="open">
    <span class="p-tape" aria-hidden="true"></span>
    <div class="p-img-wrap">
      <img :src="src" :alt="caption || '信件照片'" loading="lazy" />
      <div class="p-zoom-hint">点击看原图</div>
    </div>
    <figcaption class="p-caption">{{ caption }}</figcaption>
  </figure>

  <Teleport to="body">
    <Transition name="p-zoom-fade">
      <div v-if="zoomed" class="p-lightbox" @click.self="close" @click.stop>
        <div class="p-lightbox-card">
          <span class="p-tape" style="width:110px; top:-14px"></span>
          <img :src="src" :alt="caption || '信件照片原图'" />
          <div class="row" style="justify-content:space-between; margin-top:10px">
            <span class="p-lightbox-cap">{{ caption || '信件附带照片' }}</span>
            <button class="btn btn-ghost btn-sm" @click="close">收起照片（Esc）</button>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<style scoped>
.polaroid {
  position: relative; margin: 8px 4px; padding: 8px 8px 10px;
  background: #FFFDF8; border: 1px solid #DED5C2; border-radius: 1px;
  box-shadow: 0 1px 0 rgba(34,51,59,.08), 0 8px 14px -8px rgba(34,51,59,.28);
  cursor: zoom-in; user-select: none;
  transition: transform 260ms var(--ease-out), box-shadow 260ms ease;
  animation: photoFadeIn 300ms var(--ease-out);
}
@keyframes photoFadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}
@media (hover: hover) and (pointer: fine) {
  .polaroid:hover { transform: rotate(0deg) translateY(-4px) !important; box-shadow: var(--sh-lift); z-index: 4; }
}
.p-tape {
  position: absolute; left: 50%; top: -10px; width: 66px; height: 20px;
  transform: translateX(-50%) rotate(-4deg);
  background: rgba(216, 193, 138, .62);
  clip-path: polygon(0 0, 100% 0, 100% 25%, 95% 50%, 100% 75%, 100% 100%, 0 100%, 0 75%, 5% 50%, 0 25%);
  box-shadow: 0 1px 1px rgba(34,51,59,.1);
  z-index: 2;
}
.p-img-wrap { position: relative; width: 100%; aspect-ratio: 4 / 3; background: #EFE8D9; overflow: hidden; border: 1px solid rgba(34,51,59,.08); }
.p-img-wrap img { width: 100%; height: 100%; object-fit: cover; display: block; transition: transform 280ms var(--ease-out); }
.polaroid:hover .p-img-wrap img { transform: scale(1.03); }
.p-zoom-hint {
  position: absolute; right: 6px; bottom: 6px; font-size: 10.5px; padding: 1px 7px;
  background: rgba(34,51,59,.72); color: #FDFBF5; border-radius: 1px;
  opacity: 0; transition: opacity 180ms ease; pointer-events: none;
}
.polaroid:hover .p-zoom-hint { opacity: 1; }
.p-caption { font-family: var(--hand); font-size: 14.5px; color: #4A575C; text-align: center; padding-top: 8px; line-height: 1.3; }

.p-lightbox {
  position: fixed; inset: 0; z-index: 400; background: rgba(34, 51, 59, .58);
  display: flex; align-items: center; justify-content: center; padding: 24px;
  cursor: zoom-out;
}
.p-lightbox-card {
  position: relative; max-width: min(92vw, 860px); background: #FFFDF8; padding: 18px 18px 14px;
  border: 1px solid #BFB29B; box-shadow: var(--sh-stack); cursor: default;
}
.p-lightbox-card img { display: block; max-width: 100%; max-height: 76vh; object-fit: contain; margin: 0 auto; background: #F4EFE4; }
.p-lightbox-cap { font-family: var(--hand); font-size: 17px; color: var(--ink); }
.p-zoom-fade-enter-active, .p-zoom-fade-leave-active { transition: opacity 200ms ease; }
.p-zoom-fade-enter-from, .p-zoom-fade-leave-to { opacity: 0; }
</style>
