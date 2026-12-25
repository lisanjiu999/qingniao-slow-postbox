<script setup>
import { ref, watch, onMounted, onBeforeUnmount } from 'vue'

const props = defineProps({
  value: { type: Number, default: 0 },
  suffix: { type: String, default: '' },
  decimals: { type: Number, default: 0 },
  duration: { type: Number, default: 680 }
})
const display = ref(props.decimals ? (0).toFixed(props.decimals) : '0')
let raf = null

function format(v) {
  return props.decimals ? Number(v).toFixed(props.decimals) : String(Math.round(v))
}

function animate(raw) {
  cancelAnimationFrame(raf)
  let to = Number(raw)
  if (!Number.isFinite(to)) to = 0
  const reduce = window.matchMedia('(prefers-reduced-motion: reduce)').matches
  const from = parseFloat(display.value) || 0
  if (reduce || from === to) {
    display.value = format(to)
    return
  }
  const start = performance.now()
  const step = (now) => {
    const t = Math.min(1, (now - start) / Math.max(1, props.duration))
    const eased = 1 - Math.pow(1 - t, 4) // easeOutQuart，与 --ease-out 气质一致
    const cur = from + (to - from) * eased
    display.value = format(cur)
    if (t < 1) raf = requestAnimationFrame(step)
  }
  raf = requestAnimationFrame(step)
}

onMounted(() => animate(props.value))
watch(() => props.value, v => animate(v))
onBeforeUnmount(() => cancelAnimationFrame(raf))
</script>

<template><span>{{ display }}{{ suffix }}</span></template>
