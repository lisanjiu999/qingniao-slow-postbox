<script setup>
import { ref, watch, onMounted, onBeforeUnmount } from 'vue'
import api from '../api'
import { toast } from '../store'
import PhotoPolaroid from './PhotoPolaroid.vue'

/**
 * 照片/小画上传器：
 * - uploadUrl 为空：本地预览，File 通过 file-change 交给父组件（校园端随明信片表单一起提交）
 * - uploadUrl 非空：选择后立即上传到该接口，上传成功把 url 通过 update:modelValue 交给父组件（志愿者回信）
 */
const props = defineProps({
  modelValue: { type: String, default: '' },
  uploadUrl: { type: String, default: '' },
  caption: { type: String, default: '附上照片 / 手绘小画' },
  hint: { type: String, default: '支持点击选择、拖拽到此处；点击本区域后可 Ctrl+V 粘贴' },
  compact: { type: Boolean, default: false }
})
const emit = defineEmits(['update:modelValue', 'file-change'])

const fileInput = ref(null)
const dropzoneRef = ref(null)
const preview = ref(props.modelValue || '')
const uploading = ref(false)
const dragging = ref(false)
let alive = true

function releaseLocalPreview() {
  if (!props.uploadUrl && preview.value && preview.value.startsWith('blob:')) {
    URL.revokeObjectURL(preview.value)
  }
}

watch(() => props.modelValue, v => {
  if (!props.uploadUrl || !uploading.value) preview.value = v || ''
})

function openPicker() {
  if (!uploading.value) fileInput.value?.click()
}

function onPick(e) {
  const f = e.target.files?.[0]
  if (f) handleFile(f)
  e.target.value = ''
}

function onDrop(e) {
  dragging.value = false
  const f = e.dataTransfer?.files?.[0]
  if (f) handleFile(f)
}

function onPaste(e) {
  // 绝不劫持输入框/文本域内的粘贴（避免用户粘贴文字或图文混排时被拦截）
  const t = e.target
  if (t && typeof t.closest === 'function' && t.closest('input, textarea, [contenteditable="true"], [contenteditable=""]')) return
  // 仅当焦点位于上传区或页面非输入区域时接管剪贴板中的图片
  const items = e.clipboardData?.items || []
  for (const it of items) {
    if (it.type && it.type.startsWith('image/')) {
      const f = it.getAsFile()
      if (f) { e.preventDefault(); handleFile(f); break }
    }
  }
}

async function handleFile(file) {
  if (!file.type || !file.type.startsWith('image/')) return toast('请选择图片文件（JPG / PNG / 截图等）', true)
  if (file.type === 'image/svg+xml') return toast('不支持 SVG 矢量图，请上传 JPG / PNG 照片', true)
  if (file.size > 10 * 1024 * 1024) return toast('图片不能超过 10MB，请先压缩一下', true)

  if (!props.uploadUrl) {
    releaseLocalPreview()
    preview.value = URL.createObjectURL(file)
    emit('file-change', file)
    return
  }

  uploading.value = true
  try {
    const fd = new FormData()
    fd.append('file', file)
    const r = await api.post(props.uploadUrl, fd)
    if (!alive) return
    preview.value = r.url
    emit('update:modelValue', r.url)
    toast('照片已冲洗好，会随这封信一起寄出')
  } catch (e) {
    if (alive) toast(e.message || '照片上传失败，请重试', true)
  } finally {
    if (alive) uploading.value = false
  }
}

function clear() {
  releaseLocalPreview()
  preview.value = ''
  emit('update:modelValue', '')
  emit('file-change', null)
}

onMounted(() => window.addEventListener('paste', onPaste))
onBeforeUnmount(() => {
  alive = false
  window.removeEventListener('paste', onPaste)
  releaseLocalPreview()
})
defineExpose({ clear })
</script>

<template>
  <div class="photo-drop">
    <input ref="fileInput" type="file" class="file-input" accept="image/*" @change="onPick" />

    <div v-if="preview || uploading" class="pd-preview-row">
      <PhotoPolaroid v-if="preview" :src="preview" :caption="caption" :width="compact ? 156 : 176" />
      <div class="pd-preview-side">
        <span v-if="uploading" class="chip chip-sun">正在冲洗照片…</span>
        <span v-else class="chip chip-sage">✓ 已贴在信纸上</span>
        <button type="button" class="btn btn-ghost btn-sm" :disabled="uploading" @click.stop="clear">取下照片</button>
        <button type="button" class="btn btn-ghost btn-sm" :disabled="uploading" @click.stop="openPicker">换一张</button>
      </div>
    </div>

    <div v-else ref="dropzoneRef" class="pd-dropzone" :class="{ dragging, uploading, compact }"
      tabindex="0" role="button" aria-label="上传照片"
      @click="openPicker"
      @keydown.enter.prevent="openPicker"
      @keydown.space.prevent="openPicker"
      @dragover.prevent="dragging = true"
      @dragleave.prevent="dragging = false"
      @drop.prevent="onDrop">
      <div class="pd-crease-icon" aria-hidden="true">
        <svg width="34" height="28" viewBox="0 0 36 28" fill="none">
          <polygon points="2,4 34,4 34,24 2,24" fill="#FDFBF5" stroke="#2F6673" stroke-width="1.4"/>
          <polygon points="6,20 14,10 20,17 25,12 31,20" fill="#84B6BF"/>
          <circle cx="11" cy="9" r="2.4" fill="#D9A441"/>
          <path d="M18 1 V7" stroke="#2F6673" stroke-width="1.5" stroke-linecap="round"/>
          <polygon points="18,7 15,4 21,4" fill="#2F6673"/>
        </svg>
      </div>
      <div class="pd-text">
        <b>{{ uploading ? '正在冲洗照片…' : '贴上照片 / 手绘小画' }}</b>
        <span class="muted small">{{ hint }}</span>
      </div>
      <span class="btn btn-ghost btn-sm">选照片</span>
    </div>
  </div>
</template>

<style scoped>
.file-input { display: none; }
.photo-drop { margin: 6px 0; }
.pd-dropzone {
  display: flex; align-items: center; gap: 14px;
  padding: 12px 16px; border: 1.5px dashed var(--line-strong); border-radius: 2px;
  background: var(--paper); cursor: pointer;
  transition: background-color 180ms ease, border-color 180ms ease, transform 180ms var(--ease-out);
}
.pd-dropzone.compact { padding: 8px 12px; }
@media (hover: hover) and (pointer: fine) {
  .pd-dropzone:hover { border-color: var(--bird); background: #F2F0E6; transform: translateY(-1px); }
}
.pd-dropzone.dragging { border-color: var(--bird); border-style: solid; background: var(--sage-mist); transform: scale(1.01); }
.pd-text { flex: 1; display: flex; flex-direction: column; }
.pd-text b { font-family: var(--serif); font-size: 14px; color: var(--ink); }
.pd-preview-row { display: flex; align-items: center; gap: 16px; padding: 6px 0 2px; flex-wrap: wrap; }
.pd-preview-side { display: flex; flex-direction: column; align-items: flex-start; gap: 8px; }
</style>
