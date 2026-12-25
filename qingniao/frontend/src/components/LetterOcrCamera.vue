<script setup>
import { ref, nextTick, onMounted, onBeforeUnmount } from 'vue'
import api from '../api'
import { toast } from '../store'
import PhotoPolaroid from './PhotoPolaroid.vue'

/**
 * 一键拍照识信组件：
 * - 一键拍照：优先调用设备摄像头实时取景（getUserMedia），拍后自动识别手写文字填入正文；
 *   无摄像头或权限被拒绝时自动回退到系统相机（手机 capture="environment"）/ 文件选择。
 * - 上传照片：支持点击选图、拖拽到本区域、组件聚焦时 Ctrl+V 粘贴（绝不劫持全局粘贴）。
 * - 安全与隐私：前端统一压缩转码为标准 JPG（≤1800px），后端再次做扩展名/MIME/魔数校验。
 */
const props = defineProps({
  text: { type: String, default: '' },
  disabled: { type: Boolean, default: false }
})
const emit = defineEmits(['update:text'])

const albumInput = ref(null)
const nativeCamInput = ref(null)
const videoRef = ref(null)

const previewUrl = ref('')
const currentFile = ref(null)
const ocrLoading = ref(false)
const ocrOk = ref(false)
const ocrNote = ref('')
const ocrError = ref('')
const mergeCandidate = ref('')
const showMergeBar = ref(false)
const dragging = ref(false)

const cameraOpen = ref(false)
const cameraStarting = ref(false)
const cameraError = ref('')
const facingMode = ref('environment')
let mediaStream = null
let alive = true
let seq = 0

function openAlbumPicker() {
  if (props.disabled || ocrLoading.value) return
  albumInput.value?.click()
}

function openAlbumFromCamera() {
  closeCamera()
  nextTick(() => openAlbumPicker())
}

async function startCamera() {
  if (props.disabled || ocrLoading.value || cameraStarting.value) return
  cameraError.value = ''
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    fallbackToNativeCamera('当前环境不支持网页取景，已为你打开系统拍照')
    return
  }
  cameraStarting.value = true
  try {
    const stream = await navigator.mediaDevices.getUserMedia({
      video: { facingMode: { ideal: facingMode.value }, width: { ideal: 1920 }, height: { ideal: 1080 } },
      audio: false
    })
    if (!alive) { stream.getTracks().forEach(t => t.stop()); return }
    stopStream()
    mediaStream = stream
    cameraOpen.value = true
    await nextTick()
    if (videoRef.value) {
      videoRef.value.srcObject = stream
      try { await videoRef.value.play() } catch { /* 浏览器自动播放策略下由用户点击快门触发 */ }
    }
  } catch (e) {
    cameraOpen.value = false
    stopStream()
    fallbackToNativeCamera('未获取到摄像头权限，已切换为系统相机 / 拍照上传')
  } finally {
    cameraStarting.value = false
  }
}

function fallbackToNativeCamera(msg) {
  if (msg) toast(msg)
  nativeCamInput.value?.click()
}

function stopStream() {
  if (mediaStream) {
    mediaStream.getTracks().forEach(t => t.stop())
    mediaStream = null
  }
  if (videoRef.value) videoRef.value.srcObject = null
}

function closeCamera() {
  cameraOpen.value = false
  stopStream()
}

async function flipCamera() {
  if (ocrLoading.value) return
  facingMode.value = facingMode.value === 'environment' ? 'user' : 'environment'
  stopStream()
  cameraOpen.value = false
  await nextTick()
  await startCamera()
}

function onGlobalKey(e) {
  if (e.key === 'Escape' && cameraOpen.value) closeCamera()
}

async function captureShot() {
  const v = videoRef.value
  if (!v || !v.videoWidth) return toast('镜头画面还在准备中，请稍等一下再按快门', true)
  const maxSide = 1800
  const scale = Math.min(1, maxSide / Math.max(v.videoWidth, v.videoHeight))
  const canvas = document.createElement('canvas')
  canvas.width = Math.round(v.videoWidth * scale)
  canvas.height = Math.round(v.videoHeight * scale)
  const ctx = canvas.getContext('2d')
  if (facingMode.value === 'user') {
    ctx.translate(canvas.width, 0)
    ctx.scale(-1, 1)
  }
  ctx.drawImage(v, 0, 0, canvas.width, canvas.height)
  closeCamera()
  const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/jpeg', 0.9))
  if (!blob) return toast('拍照失败，请重新拍摄', true)
  const file = new File([blob], `letter-shot-${Date.now()}.jpg`, { type: 'image/jpeg' })
  processFile(file)
}

function onPickFile(e) {
  const f = e.target.files?.[0]
  e.target.value = ''
  if (f) processFile(f)
}

function onDrop(e) {
  dragging.value = false
  const f = e.dataTransfer?.files?.[0]
  if (f) processFile(f)
}

function onPaste(e) {
  // 只处理非输入控件区域聚焦时的图片粘贴，绝不拦截老师在 textarea/input 里的文字粘贴
  const t = e.target
  if (t && typeof t.closest === 'function' && t.closest('input, textarea, [contenteditable="true"]')) return
  const items = e.clipboardData?.items || []
  for (const it of items) {
    if (it.type && it.type.startsWith('image/')) {
      const f = it.getAsFile()
      if (f) { e.preventDefault(); processFile(f); break }
    }
  }
}

async function normalizeToJpeg(raw) {
  if (!raw.type || !raw.type.startsWith('image/')) throw new Error('请选择图片文件（JPG / PNG / WEBP）')
  if (raw.type === 'image/svg+xml') throw new Error('不支持 SVG 图片，请拍摄或上传 JPG / PNG 照片')

  const dataUrl = await new Promise((resolve, reject) => {
    const r = new FileReader()
    r.onload = () => resolve(r.result)
    r.onerror = () => reject(new Error('读取照片失败，请重试'))
    r.readAsDataURL(raw)
  })
  const img = await new Promise((resolve, reject) => {
    const im = new Image()
    im.onload = () => resolve(im)
    im.onerror = () => reject(new Error('图片无法解码，请换一张 JPG / PNG 照片'))
    im.src = dataUrl
  })
  const maxSide = 1800
  const scale = Math.min(1, maxSide / Math.max(img.naturalWidth || 1, img.naturalHeight || 1))
  const canvas = document.createElement('canvas')
  canvas.width = Math.max(1, Math.round((img.naturalWidth || 1) * scale))
  canvas.height = Math.max(1, Math.round((img.naturalHeight || 1) * scale))
  canvas.getContext('2d').drawImage(img, 0, 0, canvas.width, canvas.height)
  const blob = await new Promise(resolve => canvas.toBlob(resolve, 'image/jpeg', 0.92))
  if (!blob) throw new Error('照片处理失败，请重试')
  if (blob.size > 10 * 1024 * 1024) throw new Error('照片过大（超过 10MB），请裁剪后重试')
  return new File([blob], `letter-photo-${Date.now()}.jpg`, { type: 'image/jpeg' })
}

async function processFile(raw) {
  if (props.disabled) return
  try {
    const file = await normalizeToJpeg(raw)
    if (!alive) return
    releasePreview()
    currentFile.value = file
    previewUrl.value = URL.createObjectURL(file)
    await runOcr()
  } catch (e) {
    if (alive) toast(e.message || '照片处理失败', true)
  }
}

async function runOcr() {
  const file = currentFile.value
  if (!file || ocrLoading.value) return
  const mySeq = ++seq
  ocrLoading.value = true
  ocrOk.value = false
  ocrNote.value = ''
  ocrError.value = ''
  showMergeBar.value = false
  try {
    const fd = new FormData()
    fd.append('file', file)
    const r = await api.post('/api/school/ocr', fd, { timeout: 60000 })
    if (!alive || mySeq !== seq) return
    if (r.ok && r.text) {
      ocrOk.value = true
      ocrNote.value = r.note || '识别完成，请核对后投递'
      if (!props.text.trim()) {
        emit('update:text', r.text)
        toast('已识别信件文字并填入下方文本框，核对后即可投递')
      } else {
        mergeCandidate.value = r.text
        showMergeBar.value = true
      }
    } else {
      ocrOk.value = false
      ocrError.value = r.note || '未能识别出文字，请重新拍摄清晰照片'
    }
  } catch (e) {
    if (!alive || mySeq !== seq) return
    ocrOk.value = false
    ocrError.value = e.message || '识别请求失败，请点击重试'
  } finally {
    if (alive && mySeq === seq) ocrLoading.value = false
  }
}

function applyMerge(mode) {
  const t = mergeCandidate.value
  if (!t) return
  emit('update:text', mode === 'append' ? `${props.text.trim()}\n${t}` : t)
  showMergeBar.value = false
  toast(mode === 'append' ? '已追加到信件末尾' : '已替换为本次识别文字')
}

function releasePreview() {
  if (previewUrl.value && previewUrl.value.startsWith('blob:')) URL.revokeObjectURL(previewUrl.value)
  previewUrl.value = ''
}

function clear() {
  ++seq
  releasePreview()
  currentFile.value = null
  ocrLoading.value = false
  ocrOk.value = false
  ocrNote.value = ''
  ocrError.value = ''
  showMergeBar.value = false
  mergeCandidate.value = ''
}

onMounted(() => window.addEventListener('keydown', onGlobalKey))
onBeforeUnmount(() => {
  alive = false
  ++seq
  window.removeEventListener('keydown', onGlobalKey)
  stopStream()
  releasePreview()
})
defineExpose({ clear })
</script>

<template>
  <div class="letter-ocr-cam" :class="{ disabled, dragging }" tabindex="0"
    @paste="onPaste"
    @dragover.prevent="dragging = true"
    @dragleave.prevent="dragging = false"
    @drop.prevent="onDrop">

    <input ref="albumInput" type="file" accept="image/jpeg,image/png,image/webp" class="cam-file-input" @change="onPickFile" />
    <input ref="nativeCamInput" type="file" accept="image/*" capture="environment" class="cam-file-input" @change="onPickFile" />

    <div class="loc-actions">
      <button type="button" class="btn loc-shot-btn" :disabled="disabled || ocrLoading || cameraStarting" @click="startCamera">
        <svg width="20" height="17" viewBox="0 0 24 20" fill="none" aria-hidden="true">
          <polygon points="2,5 8,5 10,2 15,2 17,5 22,5 22,18 2,18" stroke="currentColor" stroke-width="1.6" fill="none" stroke-linejoin="round"/>
          <polygon points="12,8 15.5,10 15.5,14 12,16 8.5,14 8.5,10" fill="currentColor"/>
        </svg>
        {{ cameraStarting ? '正在打开镜头…' : (ocrLoading ? '正在识别字迹…' : '一键拍照识信') }}
      </button>
      <button type="button" class="btn btn-ghost" :disabled="disabled || ocrLoading" @click="openAlbumPicker">
        <svg width="16" height="16" viewBox="0 0 16 16" fill="none" aria-hidden="true">
          <polygon points="1,1 15,1 15,15 1,15" stroke="currentColor" stroke-width="1.3" fill="none"/>
          <polygon points="3,12 6.5,7 9.5,10.5 11.5,8.5 13,12" fill="currentColor" opacity=".65"/>
          <circle cx="5.5" cy="4.8" r="1.3" fill="currentColor"/>
        </svg>
        上传手写信照片
      </button>
    </div>

    <p class="muted small loc-tip">
      拍下孩子写的信纸（或明信片），系统自动识别手写字填入下方文本框，核对错字即可投递，无需逐字敲写。
      也可把照片拖到这里或粘贴进来。拍照请避开孩子正脸与真实姓名、学校全称。
    </p>

    <div v-if="previewUrl || ocrLoading" class="loc-result">
      <PhotoPolaroid v-if="previewUrl" :src="previewUrl" caption="本次拍摄 / 上传的信件原稿" :width="168" />
      <div class="loc-status-col">
        <div v-if="ocrLoading" class="loc-loading-paper" aria-live="polite">
          <div class="loc-scan-line"></div>
          <span class="chip chip-sun">AI 正在逐行辨认字迹…</span>
          <p class="muted small" style="margin:8px 0 0">手写信识别通常需要 3–15 秒，请稍候</p>
        </div>
        <template v-else>
          <div v-if="ocrOk" class="banner banner-sage loc-banner">
            <b>✓ 拍照识文完成</b>
            <p style="margin:4px 0 8px">{{ ocrNote }}</p>
            <div class="row" style="gap:8px">
              <button type="button" class="btn btn-ghost btn-sm" :disabled="disabled" @click="runOcr">重新识别</button>
              <button type="button" class="btn btn-ghost btn-sm" :disabled="disabled" @click="openAlbumPicker">换一张重拍</button>
            </div>
          </div>
          <div v-else-if="ocrError" class="banner banner-amber loc-banner">
            <b>暂时未能自动填入文字</b>
            <p style="margin:4px 0 8px">{{ ocrError }}</p>
            <div class="row" style="gap:8px">
              <button type="button" class="btn btn-sm" :disabled="disabled" @click="runOcr">重新识别</button>
              <button type="button" class="btn btn-ghost btn-sm" :disabled="disabled" @click="openAlbumPicker">换一张</button>
            </div>
          </div>
          <p class="muted small" style="margin:8px 0 0">🔒 保护双盲：这张原稿照片仅供你在左侧对照字迹核对，识别完即丢弃、不会落盘也不会发给志愿者。如需随信附上手绘小画，请用下方「附照」单独上传画作部分。</p>
          <button type="button" class="btn btn-ghost btn-sm loc-remove-btn" @click="clear">清除原稿预览</button>
        </template>
      </div>
    </div>

    <Transition name="loc-fold">
      <div v-if="showMergeBar && !ocrLoading" class="loc-merge-bar">
        <span class="small"><b>本次识别出 {{ mergeCandidate.replace(/\s+/g, '').length }} 个字</b>，文本框里已有内容，要怎么放？</span>
        <div class="row" style="gap:6px; flex-wrap:wrap">
          <button type="button" class="btn btn-sm" @click="applyMerge('replace')">替换当前文字</button>
          <button type="button" class="btn btn-ghost btn-sm" @click="applyMerge('append')">追加到末尾</button>
          <button type="button" class="btn btn-ghost btn-sm" @click="showMergeBar = false">保留原文</button>
        </div>
      </div>
    </Transition>

    <!-- 实时取景拍照层（折纸相机框） -->
    <Teleport to="body">
      <div v-if="cameraOpen" class="modal-mask loc-cam-mask" @click.self="closeCamera">
        <div class="modal loc-cam-modal" role="dialog" aria-modal="true" aria-label="拍照识信">
          <span class="tape" style="left:34px; top:-11px; width:76px; transform:rotate(-4deg)"></span>
          <div class="loc-cam-head">
            <div class="card-title" style="margin:0">拍摄孩子的手写信</div>
            <button type="button" class="btn btn-ghost btn-sm" @click="closeCamera">关闭</button>
          </div>
          <p class="muted small" style="margin:6px 0 12px; text-align:left">把信纸平铺放正，让字迹清晰铺满取景框；避开逆光与手指阴影。文字识别后仍需老师核对。</p>
          <div class="loc-viewfinder">
            <video ref="videoRef" autoplay playsinline muted></video>
            <i class="vf-corner tl"></i><i class="vf-corner tr"></i><i class="vf-corner bl"></i><i class="vf-corner br"></i>
          </div>
          <div v-if="cameraError" class="banner banner-amber small" style="margin-top:10px">{{ cameraError }}</div>
          <div class="loc-shutter-bar">
            <button type="button" class="btn btn-ghost btn-sm" @click="openAlbumFromCamera">从相册选一张</button>
            <button type="button" class="btn loc-shutter-btn" @click="captureShot">
              <span class="shutter-dot"></span>拍照并识别文字
            </button>
            <button type="button" class="btn btn-ghost btn-sm" @click="flipCamera">翻转镜头</button>
          </div>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<style scoped>
.letter-ocr-cam {
  border: 1.5px dashed var(--line-strong);
  background: var(--paper);
  padding: 14px 16px;
  border-radius: 2px;
  transition: border-color 180ms ease, transform 180ms var(--ease-out);
}
.letter-ocr-cam.dragging { border-color: var(--bird); border-style: solid; background: var(--moss-mist); transform: scale(1.005); }
.letter-ocr-cam.disabled { opacity: .65; pointer-events: none; }
.cam-file-input { display: none; }

.loc-actions { display: flex; flex-wrap: wrap; gap: 10px; }
.loc-shot-btn { display: inline-flex; align-items: center; gap: 8px; padding: 9px 20px; font-size: 15px; }
.loc-actions .btn-ghost { display: inline-flex; align-items: center; gap: 6px; padding: 9px 14px; font-size: 13.5px; }
.loc-tip { margin: 8px 0 0; line-height: 1.6; }

.loc-result { display: flex; align-items: flex-start; gap: 16px; margin-top: 12px; flex-wrap: wrap; }
.loc-status-col { flex: 1; min-width: 210px; }
.loc-banner { margin: 0; padding: 10px 12px; font-size: 12.5px; }
.loc-remove-btn { margin-top: 4px; font-size: 12px; }
.loc-loading-paper {
  position: relative; overflow: hidden;
  border: 1px solid var(--line-strong); background: var(--paper-white);
  padding: 14px; border-radius: 2px; min-height: 86px;
}
.loc-scan-line {
  position: absolute; left: 0; right: 0; top: 0; height: 2px; background: var(--bird-mid);
  animation: scanMove 1.6s var(--ease-in-out) infinite alternate;
}
@keyframes scanMove { from { transform: translateY(0); } to { transform: translateY(84px); } }

.loc-merge-bar {
  margin-top: 10px; padding: 10px 12px; background: var(--paper-amber);
  border: 1px solid var(--line-strong); border-left: 3px solid var(--bird);
  display: flex; flex-direction: column; gap: 8px;
}

.loc-cam-modal { width: 680px; text-align: left; padding: 28px 26px 22px; }
.loc-cam-head { display: flex; align-items: center; justify-content: space-between; }
.loc-viewfinder {
  position: relative; background: #18252B; border: 1px solid var(--line-strong);
  aspect-ratio: 4 / 3; max-height: 56vh; display: flex; align-items: center; justify-content: center; overflow: hidden;
}
.loc-viewfinder video { width: 100%; height: 100%; object-fit: contain; display: block; }
.vf-corner { position: absolute; width: 26px; height: 26px; border-color: var(--paper-white); border-style: solid; border-width: 0; pointer-events: none; }
.vf-corner.tl { top: 14px; left: 14px; border-top-width: 3px; border-left-width: 3px; }
.vf-corner.tr { top: 14px; right: 14px; border-top-width: 3px; border-right-width: 3px; }
.vf-corner.bl { bottom: 14px; left: 14px; border-bottom-width: 3px; border-left-width: 3px; }
.vf-corner.br { bottom: 14px; right: 14px; border-bottom-width: 3px; border-right-width: 3px; }

.loc-shutter-bar { display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-top: 16px; flex-wrap: wrap; }
.loc-shutter-btn { display: inline-flex; align-items: center; gap: 8px; padding: 11px 26px; font-size: 16px; }
.shutter-dot { width: 12px; height: 12px; border-radius: 50%; background: var(--paper-white); border: 1.5px solid var(--bird-deep); display: inline-block; }

.loc-fold-enter-active { transition: opacity 180ms var(--ease-out), transform 180ms var(--ease-out); }
.loc-fold-enter-from { opacity: 0; transform: translateY(-4px); }

@media (hover: hover) and (pointer: fine) {
  .letter-ocr-cam:hover { border-color: var(--bird); }
}
@media (prefers-reduced-motion: reduce) {
  .loc-scan-line { animation: none; opacity: 0; }
  .loc-fold-enter-active { transition: opacity 120ms linear; transform: none; }
}
@media (max-width: 640px) {
  .loc-shutter-bar { justify-content: center; }
  .loc-shutter-bar .btn:first-child, .loc-shutter-bar .btn:last-child { order: 2; }
  .loc-shutter-btn { order: 1; width: 100%; justify-content: center; }
}
</style>
