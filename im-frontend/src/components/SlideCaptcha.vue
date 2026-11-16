<template>
  <div class="sc-field">
    <button
      type="button"
      class="sc-trigger"
      :class="{ passed: modelValue, shaking }"
      @click="open"
    >
      <span class="sc-dot"><i :class="modelValue ? 'fas fa-check' : 'fas fa-shield-alt'"></i></span>
      <span class="sc-label">{{ modelValue ? verifiedLabel : '点击完成滑动验证' }}</span>
      <i v-if="!modelValue" class="fas fa-angle-right sc-arrow"></i>
    </button>

    <Teleport to="body">
      <div v-if="visible" class="sc-overlay" @click.self="close">
        <div class="sc-card" :class="{ shaking }">
          <div class="sc-head">
            <span class="sc-title"><i class="fas fa-shield-alt"></i> 安全验证</span>
            <div class="sc-head-actions">
              <button type="button" title="换一张" @click="regenerate"><i class="fas fa-redo"></i></button>
              <button type="button" title="关闭" @click="close"><i class="fas fa-times"></i></button>
            </div>
          </div>

          <div class="sc-stage">
            <canvas ref="bgRef" class="sc-bg"></canvas>
            <canvas ref="puzzleRef" class="sc-puzzle" :style="puzzleStyle"></canvas>

            <div v-if="loading" class="sc-mask">
              <i class="fas fa-spinner fa-spin"></i>
              <span>正在获取验证图</span>
            </div>
            <div v-else-if="status === 'error'" class="sc-mask error">
              <p>{{ errorText }}</p>
              <button type="button" @click="regenerate"><i class="fas fa-redo"></i> 重新获取</button>
            </div>

            <div v-if="status === 'success'" class="sc-result ok">
              <i class="fas fa-check-circle"></i> 验证通过
            </div>
            <div v-else-if="status === 'fail'" class="sc-result no">
              <i class="fas fa-times-circle"></i> {{ failText }}
            </div>
            <div v-else-if="status === 'checking'" class="sc-result checking">
              <i class="fas fa-spinner fa-spin"></i> 正在校验
            </div>
            <div v-else-if="!loading && status !== 'error'" class="sc-hint">拖动下方滑块，使拼图补齐缺口</div>
          </div>

          <div class="sc-track">
            <div class="sc-fill" :class="status" :style="{ width: x + THUMB + 'px' }"></div>
            <span class="sc-track-text">{{ trackText }}</span>
            <div
              class="sc-thumb"
              :class="{ active: dragging, done: status === 'success' }"
              :style="{ left: x + 'px' }"
              role="slider"
              tabindex="0"
              aria-label="拖动滑块完成拼图验证"
              :aria-valuenow="xRounded"
              :aria-valuemin="0"
              :aria-valuemax="MAX_X"
              @pointerdown="onDown"
              @keydown="onKeydown"
            >
              <i :class="status === 'success' ? 'fas fa-check' : 'fas fa-arrows-alt-h'"></i>
            </div>
          </div>

          <p class="sc-foot">验证图本地绘制，判卷与凭证由服务端签发</p>
        </div>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed, watch, nextTick, onMounted, onUnmounted } from 'vue'
import { api } from '@/js/common/api-client.js'
import { ensureDeviceId } from '@/js/common/device-id.js'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  alert: { type: Boolean, default: false },
  /** true：向服务端申请挑战并由服务端判卷；false：纯本地（仅用于后端未部署的联调环境） */
  serverMode: { type: Boolean, default: true },
  /** 已通过时触发条上的文案 */
  verifiedLabel: { type: String, default: '安全验证已通过' },
  /** 设备标识；不传则取本地持久化的 deviceId */
  deviceId: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue', 'success', 'fail', 'verified'])

// ---- 固定逻辑尺寸（坐标计算全部基于这套值，避免响应式带来的换算问题）----
const W = 300          // 背景宽
const H = 160          // 背景高
const L = 42           // 拼图边长
const R = 9            // 凸起半径
const PAD = R + 2      // 拼图 canvas 四周留白，避免凸起被裁掉
const PUZZLE = L + PAD * 2
const THUMB = 44       // 滑块宽
const MAX_X = W - THUMB
const TOLERANCE = 6    // 允许的像素偏差

const visible = ref(false)
const x = ref(0)
const targetX = ref(0)
const targetY = ref(0)
const status = ref('idle') // idle | checking | success | fail | error
const dragging = ref(false)
const shaking = ref(false)
const failText = ref('验证失败，请重试')
const errorText = ref('')
const loading = ref(false)
const challengeId = ref('')
const passTtlSeconds = ref(0)
const bgRef = ref(null)
const puzzleRef = ref(null)

let trail = []             // 拖动轨迹 [{ x, t }]
let startClientX = 0
let startX = 0
let dragStartAt = 0
let keyboardUsed = false
let failTimer = null
let shakeTimer = null
let successTimer = null

const xRounded = computed(() => Math.round(x.value))
const puzzleStyle = computed(() => ({
  left: -PAD + 'px',
  top: targetY.value - PAD + 'px',
  transform: `translateX(${x.value}px)`
}))
const trackText = computed(() => {
  if (status.value === 'success') return '验证通过'
  if (status.value === 'fail') return '验证失败，请重试'
  if (status.value === 'checking') return '正在校验...'
  return '向右拖动滑块完成拼图'
})

function randInt(min, max) {
  return Math.floor(Math.random() * (max - min + 1)) + min
}
function clamp(v, min, max) {
  return Math.max(min, Math.min(max, v))
}
function now() {
  return typeof performance !== 'undefined' ? performance.now() : Date.now()
}

/** 设备标识：优先采用父级传入值，其次用本地持久化值（服务端凭证按设备绑定） */
function resolveDeviceId() {
  return props.deviceId || ensureDeviceId()
}

/**
 * 把底层异常（网络中断、网关返回非 JSON 等）收敛成可读文案，
 * 业务错误（“位置不正确”“请求过于频繁”）原样透出。
 */
function friendlyError(e) {
  const message = (e && e.message) || ''
  if (!message || /json|fetch|network|load failed|econnrefused|timeout/i.test(message)) {
    return '验证服务暂不可用，请稍后重试'
  }
  return message
}

/** 拼图形状：上方 + 右方各一个半圆凸起 */
function puzzlePath(ctx, x0, y0) {
  ctx.beginPath()
  ctx.moveTo(x0, y0)
  ctx.lineTo(x0 + L / 2 - R, y0)
  ctx.arc(x0 + L / 2, y0, R, Math.PI, Math.PI * 2)            // 上凸
  ctx.lineTo(x0 + L, y0)
  ctx.lineTo(x0 + L, y0 + L / 2 - R)
  ctx.arc(x0 + L, y0 + L / 2, R, Math.PI * 1.5, Math.PI * 2.5) // 右凸
  ctx.lineTo(x0 + L, y0 + L)
  ctx.lineTo(x0, y0 + L)
  ctx.closePath()
}

function setupCtx(canvas, w, h, dpr) {
  canvas.width = Math.round(w * dpr)
  canvas.height = Math.round(h * dpr)
  canvas.style.width = w + 'px'
  canvas.style.height = h + 'px'
  const ctx = canvas.getContext('2d')
  ctx.setTransform(dpr, 0, 0, dpr, 0, 0)
  return ctx
}

/** 程序化生成随机底图：不需要任何外部图片 */
function drawScene(ctx) {
  const hue = randInt(0, 359)
  const g = ctx.createLinearGradient(0, 0, W, H)
  g.addColorStop(0, `hsl(${hue}, 68%, 74%)`)
  g.addColorStop(0.55, `hsl(${(hue + 35) % 360}, 66%, 62%)`)
  g.addColorStop(1, `hsl(${(hue + 80) % 360}, 70%, 52%)`)
  ctx.fillStyle = g
  ctx.fillRect(0, 0, W, H)

  // 柔光圆
  for (let i = 0; i < 7; i++) {
    const cx = randInt(0, W)
    const cy = randInt(0, H)
    const r = randInt(24, 78)
    const rg = ctx.createRadialGradient(cx, cy, 0, cx, cy, r)
    rg.addColorStop(0, `hsla(${randInt(0, 359)}, 90%, 92%, 0.45)`)
    rg.addColorStop(1, 'rgba(255,255,255,0)')
    ctx.fillStyle = rg
    ctx.beginPath()
    ctx.arc(cx, cy, r, 0, Math.PI * 2)
    ctx.fill()
  }

  // 流动曲线
  ctx.lineWidth = 1
  for (let i = 0; i < 10; i++) {
    ctx.strokeStyle = `rgba(255,255,255,${(0.08 + Math.random() * 0.14).toFixed(2)})`
    const y = randInt(0, H)
    ctx.beginPath()
    ctx.moveTo(0, y)
    ctx.bezierCurveTo(W * 0.3, y - randInt(20, 60), W * 0.7, y + randInt(20, 60), W, y - randInt(0, 40))
    ctx.stroke()
  }

  // 几何色块
  for (let i = 0; i < 12; i++) {
    ctx.fillStyle = `rgba(255,255,255,${(0.06 + Math.random() * 0.16).toFixed(2)})`
    const s = randInt(10, 40)
    if (i % 2) {
      ctx.fillRect(randInt(0, W), randInt(0, H), s, s)
    } else {
      ctx.beginPath()
      ctx.arc(randInt(0, W), randInt(0, H), s / 2, 0, Math.PI * 2)
      ctx.fill()
    }
  }

  // 细颗粒：让拼图边缘和缺口有可辨识的纹理
  for (let i = 0; i < 700; i++) {
    ctx.fillStyle = Math.random() > 0.5 ? 'rgba(255,255,255,0.22)' : 'rgba(0,0,0,0.08)'
    ctx.fillRect(Math.random() * W, Math.random() * H, 1.2, 1.2)
  }

  // 暗角
  const vg = ctx.createRadialGradient(W / 2, H / 2, H * 0.2, W / 2, H / 2, W * 0.75)
  vg.addColorStop(0, 'rgba(0,0,0,0)')
  vg.addColorStop(1, 'rgba(15,23,42,0.22)')
  ctx.fillStyle = vg
  ctx.fillRect(0, 0, W, H)
}

/** 生成一次挑战：服务端签发缺口坐标（或本地随机），随后重绘背景/拼图 */
async function regenerate() {
  clearTimeout(failTimer)
  x.value = 0
  status.value = 'idle'
  dragging.value = false
  errorText.value = ''
  trail = []
  dragStartAt = 0
  keyboardUsed = false

  if (!props.serverMode) {
    challengeId.value = ''
    targetX.value = randInt(L + 30, W - L - 24)
    targetY.value = randInt(PAD + R + 4, H - L - PAD - 8)
  } else {
    loading.value = true
    try {
      const response = await api.post('/captcha/challenge', { deviceId: resolveDeviceId() })
      const data = await response.json()
      if (!response.ok || !data || !data.challengeId) {
        throw new Error((data && data.message) || '验证服务暂不可用')
      }
      challengeId.value = data.challengeId
      targetX.value = data.targetX
      targetY.value = data.targetY
      passTtlSeconds.value = data.passTtlSeconds || 0
    } catch (e) {
      loading.value = false
      status.value = 'error'
      errorText.value = friendlyError(e)
      return
    }
    loading.value = false
  }

  if (!bgRef.value || !puzzleRef.value) return

  const dpr = Math.min(window.devicePixelRatio || 1, 2)
  const bgCtx = setupCtx(bgRef.value, W, H, dpr)
  const pzCtx = setupCtx(puzzleRef.value, PUZZLE, PUZZLE, dpr)

  // 离屏原图：背景和拼图块都从它取，保证纹理严丝合缝
  const off = document.createElement('canvas')
  off.width = Math.round(W * dpr)
  off.height = Math.round(H * dpr)
  const offCtx = off.getContext('2d')
  offCtx.setTransform(dpr, 0, 0, dpr, 0, 0)
  drawScene(offCtx)
  const sw = off.width
  const sh = off.height

  bgCtx.clearRect(0, 0, W, H)
  bgCtx.drawImage(off, 0, 0, sw, sh, 0, 0, W, H)

  const tx = targetX.value
  const ty = targetY.value

  // 缺口：暗色凹陷 + 白色描边
  bgCtx.save()
  puzzlePath(bgCtx, tx, ty)
  bgCtx.clip()
  bgCtx.fillStyle = 'rgba(12, 20, 38, 0.45)'
  bgCtx.fillRect(tx - R - 2, ty - R - 2, L + R * 2 + 4, L + R * 2 + 4)
  bgCtx.restore()
  bgCtx.save()
  puzzlePath(bgCtx, tx, ty)
  bgCtx.strokeStyle = 'rgba(255,255,255,0.9)'
  bgCtx.lineWidth = 1.5
  bgCtx.stroke()
  bgCtx.restore()

  // 拼图块：把原图中 (tx,ty) 处的内容平移到 canvas 的 (PAD,PAD)
  pzCtx.clearRect(0, 0, PUZZLE, PUZZLE)
  pzCtx.save()
  puzzlePath(pzCtx, PAD, PAD)
  pzCtx.clip()
  pzCtx.drawImage(off, 0, 0, sw, sh, PAD - tx, PAD - ty, W, H)
  pzCtx.restore()
  pzCtx.save()
  puzzlePath(pzCtx, PAD, PAD)
  pzCtx.strokeStyle = 'rgba(255,255,255,0.95)'
  pzCtx.lineWidth = 1.5
  pzCtx.stroke()
  pzCtx.restore()
}

async function open() {
  if (props.modelValue) return
  visible.value = true
  await nextTick()
  await regenerate()
}

function close() {
  visible.value = false
  stopDrag()
  clearTimeout(successTimer)
  if (status.value !== 'success') {
    x.value = 0
    status.value = 'idle'
  }
}

function removeListeners() {
  window.removeEventListener('pointermove', onMove)
  window.removeEventListener('pointerup', onUp)
  window.removeEventListener('pointercancel', onUp)
}

function stopDrag() {
  dragging.value = false
  removeListeners()
}

// ---- 拖动（Pointer Events：鼠标 / 触屏 / 触控笔通用）----
function onDown(e) {
  if (status.value === 'success' || status.value === 'checking' || loading.value) return
  if (status.value === 'error') return
  if (e.button !== undefined && e.button !== 0) return
  dragging.value = true
  keyboardUsed = false
  status.value = 'idle'
  startClientX = e.clientX
  startX = x.value
  dragStartAt = now()
  trail = [{ x: x.value, t: now() }]
  window.addEventListener('pointermove', onMove, { passive: false })
  window.addEventListener('pointerup', onUp)
  window.addEventListener('pointercancel', onUp)
  e.preventDefault()
}

function onMove(e) {
  if (!dragging.value) return
  const next = clamp(startX + (e.clientX - startClientX), 0, MAX_X)
  trail.push({ x: next, t: now() })
  if (trail.length > 400) trail.shift()
  x.value = next
  e.preventDefault()
}

function onUp() {
  if (!dragging.value) return
  dragging.value = false
  removeListeners()
  verify()
}

/** 键盘辅助：方向键微调，Enter / 空格提交（此时跳过轨迹检测） */
function onKeydown(e) {
  if (status.value === 'success' || status.value === 'checking' || loading.value) return
  if (e.key === 'ArrowRight' || e.key === 'ArrowLeft') {
    e.preventDefault()
    keyboardUsed = true
    if (!dragStartAt) dragStartAt = now()
    const step = e.shiftKey ? 12 : 4
    x.value = clamp(x.value + (e.key === 'ArrowRight' ? step : -step), 0, MAX_X)
  } else if (e.key === 'Enter' || e.key === ' ') {
    e.preventDefault()
    keyboardUsed = true
    verify()
  }
}

/** 校验：位置容差 + 拖动轨迹合理性（拦住「一步到位」的脚本） */
async function verify() {
  if (status.value === 'success' || status.value === 'checking' || loading.value) return

  if (Math.abs(x.value - targetX.value) > TOLERANCE) {
    return fail('位置偏差过大，请再试一次')
  }

  const duration = dragStartAt ? Math.round(now() - dragStartAt) : 0
  if (!keyboardUsed) {
    let maxJump = 0
    for (let i = 1; i < trail.length; i++) {
      maxJump = Math.max(maxJump, trail[i].x - trail[i - 1].x)
    }
    if (trail.length < 3 || duration < 90 || maxJump > MAX_X * 0.6) {
      return fail('拖动过快')
    }
  }

  if (!props.serverMode) {
    return success({ token: '', expiresAt: 0, remainSeconds: 0 })
  }

  status.value = 'checking'
  try {
    const response = await api.post('/captcha/verify', {
      challengeId: challengeId.value,
      offsetX: Math.round(x.value),
      duration,
      deviceId: resolveDeviceId()
    })
    const data = await response.json()
    if (!response.ok || !data || !data.token) {
      throw new Error((data && data.message) || '验证失败，请重试')
    }
    success(data)
  } catch (e) {
    fail(friendlyError(e))
  }
}

function success(payload = {}) {
  status.value = 'success'
  emit('update:modelValue', true)
  emit('success', payload)
  emit('verified', payload)
  clearTimeout(successTimer)
  successTimer = setTimeout(() => { visible.value = false }, 650)
}

function fail(msg) {
  failText.value = msg
  status.value = 'fail'
  emit('fail')
  triggerShake()
  clearTimeout(failTimer)
  failTimer = setTimeout(() => { if (visible.value) regenerate() }, 850)
}

function triggerShake() {
  shaking.value = false
  clearTimeout(shakeTimer)
  requestAnimationFrame(() => { shaking.value = true })
  shakeTimer = setTimeout(() => { shaking.value = false }, 450)
}

function onGlobalKeydown(e) {
  if (e.key === 'Escape' && visible.value) close()
}

// 父级把 v-model 置 false（提交消费 / 切换模式）时，验证结果立即作废
watch(() => props.modelValue, (val) => {
  if (val) return
  x.value = 0
  status.value = 'idle'
  trail = []
  keyboardUsed = false
  if (visible.value) regenerate()
})

watch(() => props.alert, (val) => {
  if (val) triggerShake()
})

onMounted(() => {
  window.addEventListener('keydown', onGlobalKeydown)
})

onUnmounted(() => {
  window.removeEventListener('keydown', onGlobalKeydown)
  stopDrag()
  clearTimeout(failTimer)
  clearTimeout(shakeTimer)
  clearTimeout(successTimer)
})
</script>

<style scoped>
/* ---- 表单内的触发条（与 .input 同高，视觉上不突兀）---- */
.sc-field {
  margin-bottom: 14px;
}

.sc-trigger {
  width: 100%;
  height: 44px;
  box-sizing: border-box;
  padding: 0 14px;
  display: flex;
  align-items: center;
  gap: 10px;
  border: 1px solid #dbe6ff;
  border-radius: 10px;
  background: #f7faff;
  color: #2f6bff;
  font-size: 13px;
  font-weight: 500;
  cursor: pointer;
  transition: border-color 0.2s ease, background 0.2s ease, color 0.2s ease;
}

.sc-trigger:hover {
  background: #eef4ff;
  border-color: #2f6bff;
}

.sc-trigger.passed {
  border-color: #bfe8cf;
  background: #f1fbf4;
  color: #15a34a;
}

.sc-dot {
  width: 22px;
  height: 22px;
  flex: 0 0 22px;
  border-radius: 7px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #e6efff;
  font-size: 11px;
}

.sc-trigger.passed .sc-dot {
  background: #d9f3e2;
}

.sc-label {
  flex: 1;
  text-align: left;
}

.sc-arrow {
  font-size: 13px;
  opacity: 0.65;
}

/* ---- 浮层 ---- */
.sc-overlay {
  position: fixed;
  inset: 0;
  z-index: 2000;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 16px;
  background: rgba(15, 23, 42, 0.38);
  backdrop-filter: blur(3px);
  animation: sc-fade 0.2s ease both;
}

@keyframes sc-fade {
  from { opacity: 0; }
  to { opacity: 1; }
}

.sc-card {
  width: 332px;
  box-sizing: border-box;
  padding: 14px 16px 12px;
  border-radius: 16px;
  background: #fff;
  box-shadow: 0 24px 60px rgba(15, 23, 42, 0.24);
  animation: sc-pop 0.26s cubic-bezier(0.22, 1, 0.36, 1) both;
}

@keyframes sc-pop {
  from { opacity: 0; transform: translateY(12px) scale(0.96); }
  to { opacity: 1; transform: translateY(0) scale(1); }
}

.sc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}

.sc-title {
  font-size: 13.5px;
  font-weight: 600;
  color: #1f2430;
}

.sc-title i {
  margin-right: 6px;
  color: #2f6bff;
}

.sc-head-actions {
  display: flex;
  gap: 6px;
}

.sc-head-actions button {
  width: 26px;
  height: 26px;
  border: none;
  border-radius: 8px;
  background: #f1f3f7;
  color: #8a91a0;
  font-size: 11px;
  cursor: pointer;
  transition: background 0.2s ease, color 0.2s ease;
}

.sc-head-actions button:hover {
  background: #e7ecf7;
  color: #2f6bff;
}

/* ---- 拼图区 ---- */
.sc-stage {
  position: relative;
  width: 300px;
  height: 160px;
  border-radius: 12px;
  overflow: hidden;
  background: #e9eef7;
  user-select: none;
}

.sc-bg {
  display: block;
  position: absolute;
  top: 0;
  left: 0;
}

.sc-puzzle {
  position: absolute;
  filter: drop-shadow(0 2px 5px rgba(15, 23, 42, 0.45));
  will-change: transform;
}

.sc-hint,
.sc-result {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 7px 10px;
  font-size: 11.5px;
  text-align: center;
  color: #fff;
  background: linear-gradient(180deg, rgba(15, 23, 42, 0), rgba(15, 23, 42, 0.55));
  pointer-events: none;
}

.sc-result.ok {
  font-weight: 600;
  background: rgba(21, 163, 74, 0.88);
}

.sc-result.no {
  font-weight: 600;
  background: rgba(229, 72, 77, 0.88);
}

.sc-result.checking {
  font-weight: 600;
  background: rgba(47, 107, 255, 0.88);
}

/* 加载中 / 服务不可用的遮罩 */
.sc-mask {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 0 18px;
  font-size: 12px;
  color: #5b6270;
  text-align: center;
  background: rgba(248, 250, 253, 0.94);
  backdrop-filter: blur(2px);
}

.sc-mask i {
  font-size: 15px;
  color: #2f6bff;
}

.sc-mask.error p {
  margin: 0;
  color: #b0454a;
  line-height: 1.5;
}

.sc-mask.error button {
  margin-top: 2px;
  padding: 6px 12px;
  border: 1px solid #dbe6ff;
  border-radius: 8px;
  background: #fff;
  color: #2f6bff;
  font-size: 11.5px;
  cursor: pointer;
  transition: background 0.18s ease;
}

.sc-mask.error button:hover {
  background: #eef4ff;
}

/* ---- 滑轨 ---- */
.sc-track {
  position: relative;
  width: 300px;
  height: 44px;
  margin-top: 12px;
  border-radius: 10px;
  background: #f1f3f7;
  overflow: hidden;
  touch-action: none;
  user-select: none;
}

.sc-fill {
  position: absolute;
  top: 0;
  left: 0;
  height: 100%;
  background: rgba(47, 107, 255, 0.16);
  transition: background 0.2s ease;
}

.sc-fill.success { background: rgba(21, 163, 74, 0.22); }
.sc-fill.fail { background: rgba(229, 72, 77, 0.2); }

.sc-track-text {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  color: #8a91a0;
  pointer-events: none;
}

.sc-thumb {
  position: absolute;
  top: 3px;
  left: 0;
  width: 44px;
  height: 38px;
  box-sizing: border-box;
  border-radius: 8px;
  background: #fff;
  color: #2f6bff;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.16);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  cursor: grab;
  outline: none;
  touch-action: none;
  transition: background 0.18s ease, color 0.18s ease;
}

.sc-thumb:hover,
.sc-thumb:focus-visible,
.sc-thumb.active {
  background: #2f6bff;
  color: #fff;
}

.sc-thumb.active { cursor: grabbing; }
.sc-thumb.done { background: #15a34a; color: #fff; cursor: default; }

.sc-foot {
  margin: 10px 0 0;
  font-size: 10.5px;
  color: #adb3c0;
  text-align: center;
}

/* ---- 失败抖动 / 父级提醒 ---- */
.shaking {
  animation: sc-shake 0.4s ease both;
}

@keyframes sc-shake {
  0%, 100% { transform: translateX(0); }
  20% { transform: translateX(-6px); }
  40% { transform: translateX(6px); }
  60% { transform: translateX(-4px); }
  80% { transform: translateX(4px); }
}

@media (prefers-reduced-motion: reduce) {
  .sc-overlay,
  .sc-card,
  .sc-shaking,
  .shaking {
    animation-duration: 0.01ms !important;
  }
}
</style>
