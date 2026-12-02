<template>
  <div class="qr-overlay" :class="{ 'is-modal': modal }">
    <button type="button" class="qr-close" title="返回账号登录" @click="close">
      <i class="fas fa-xmark"></i>
    </button>

    <header class="qr-head">
      <h2 class="qr-title">
        <i class="fas fa-qrcode"></i>
        扫码登录
      </h2>
      <p class="qr-sub">{{ subtitle }}</p>
    </header>

    <div class="qr-stage">
      <div class="qr-frame" :class="frameStateClass">
        <img v-if="qrDataUrl" :src="qrDataUrl" alt="登录二维码" class="qr-img" />
        <div v-else class="qr-skeleton"></div>

        <Transition name="qr-layer">
          <div v-if="overlayVisible" class="qr-layer">
            <span class="qr-layer-icon" :class="overlayIconClass">
              <i :class="overlayIcon"></i>
            </span>
            <p class="qr-layer-text">{{ overlayText }}</p>
            <p v-if="overlayHint" class="qr-layer-hint">{{ overlayHint }}</p>
          </div>
        </Transition>

        <div v-if="phase === 'switching'" class="qr-scanline" aria-hidden="true"></div>
      </div>

      <button v-if="phase === 'expired' || phase === 'cancelled'" type="button" class="qr-refresh" @click="refresh">
        <i class="fas fa-rotate-right"></i>
        刷新二维码
      </button>

      <p v-if="phase === 'ready' && remainSeconds > 0" class="qr-countdown">
        {{ remainSeconds }}s 后失效
      </p>
    </div>

    <ol class="qr-steps">
      <li><span>1</span>打开 EIM App</li>
      <li><span>2</span>进入「更多」→「扫一扫」</li>
      <li><span>3</span>确认后手机端将退出登录</li>
    </ol>

    <p class="qr-tip">二维码仅用于登录 EIM，请勿截图发送给他人</p>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import QRCode from 'qrcode'
import { cancelQrTicket, createQrTicket, pollQrTicket } from '@/api/qrLogin.js'

const emit = defineEmits(['close', 'success'])

/**
 * modal=true 时组件自身变成居中卡片（由父组件提供遮罩),
 * 用于容器高度不足以完整展示二维码的布局（如桌面登录卡片）。
 */
defineProps({
  modal: {
    type: Boolean,
    default: false
  }
})

/** ready / scanned / switching / success / expired / cancelled */
const phase = ref('loading')
const qrDataUrl = ref('')
const nickname = ref('')
const failMessage = ref('')
const remainSeconds = ref(0)

let ticketId = ''
let pollSecret = ''
let pollTimer = null
let countdownTimer = null
let closed = false

const subtitle = computed(() => {
  switch (phase.value) {
    case 'loading':
      return '正在生成二维码…'
    case 'scanned':
      return nickname.value ? `已在 ${nickname.value} 的设备上扫码` : '已扫码，请在手机上确认'
    case 'switching':
      return '手机端正在退出登录，请稍候'
    case 'success':
      return '登录成功，正在进入'
    case 'expired':
      return failMessage.value || '二维码已过期'
    case 'cancelled':
      return '登录已取消'
    default:
      return '请使用 EIM App 扫描二维码'
  }
})

const overlayVisible = computed(() => phase.value !== 'ready' && phase.value !== 'loading')

const overlayText = computed(() => {
  switch (phase.value) {
    case 'scanned':
      return '已扫码'
    case 'switching':
      return '正在切换设备'
    case 'success':
      return '登录成功'
    case 'expired':
      return '二维码已失效'
    case 'cancelled':
      return '已取消'
    default:
      return ''
  }
})

const overlayHint = computed(() => {
  if (phase.value === 'scanned') return '请在手机上点击「确认登录」'
  if (phase.value === 'switching') return '旧设备下线后自动完成登录'
  return ''
})

const overlayIcon = computed(() => {
  switch (phase.value) {
    case 'scanned':
      return 'fas fa-mobile-screen-button'
    case 'switching':
      return 'fas fa-arrow-right-arrow-left'
    case 'success':
      return 'fas fa-check'
    case 'expired':
      return 'fas fa-hourglass-end'
    default:
      return 'fas fa-circle-info'
  }
})

const overlayIconClass = computed(() => ({
  ok: phase.value === 'success',
  warn: phase.value === 'expired',
  busy: phase.value === 'switching'
}))

const frameStateClass = computed(() => ({
  'is-dim': phase.value === 'scanned' || phase.value === 'switching' || phase.value === 'success',
  'is-hidden': phase.value === 'cancelled'
}))

async function refresh() {
  stopTimers()
  phase.value = 'loading'
  failMessage.value = ''
  nickname.value = ''
  qrDataUrl.value = ''
  remainSeconds.value = 0

  try {
    const data = await createQrTicket()
    ticketId = data.ticketId
    pollSecret = data.pollSecret
    qrDataUrl.value = await QRCode.toDataURL(data.qrPayload, {
      width: 440,
      margin: 1,
      errorCorrectionLevel: 'M',
      color: { dark: '#1f2430', light: '#ffffff' }
    })
    startCountdown(data.expireAt)
    phase.value = 'ready'
    startPolling()
  } catch (e) {
    console.error('[扫码登录] 创建二维码失败:', e)
    // 401 通常意味着网关白名单未生效或服务未就绪，直接抛出状态码对用户没有意义
    failMessage.value = e?.status === 401
      ? '扫码登录服务暂不可用，请稍后重试'
      : (e?.message || '二维码生成失败，请重试')
    phase.value = 'expired'
  }
}

function startPolling() {
  stopPolling()
  pollTimer = window.setInterval(poll, 1500)
}

async function poll() {
  if (closed || !ticketId || !pollSecret) return
  try {
    const data = await pollQrTicket(ticketId, pollSecret)
    if (closed || !data) return

    switch (data.status) {
      case 'CREATED':
        break
      case 'SCANNED':
        if (phase.value !== 'scanned') {
          phase.value = 'scanned'
          nickname.value = data.appNickname || ''
        }
        break
      case 'SWITCHING':
        phase.value = 'switching'
        break
      case 'ISSUED':
        stopTimers()
        phase.value = 'success'
        emit('success', data)
        break
      case 'EXPIRED':
        stopTimers()
        phase.value = 'expired'
        break
      case 'CANCELLED':
        stopTimers()
        phase.value = 'cancelled'
        break
      case 'REJECTED':
        stopTimers()
        failMessage.value = data.message || '账号登录状态已变化，请重新扫码'
        phase.value = 'expired'
        break
      default:
        break
    }
  } catch (e) {
    // 轮询失败不终止：网络抖动或网关瞬时不可用不应让用户重扫
    console.warn('[扫码登录] 轮询失败，稍后重试:', e?.message)
  }
}

function startCountdown(expireAt) {
  stopCountdown()
  const tick = () => {
    const left = Math.max(0, Math.round((expireAt - Date.now()) / 1000))
    remainSeconds.value = left
    if (left <= 0) {
      stopCountdown()
      if (phase.value === 'ready') {
        stopPolling()
        failMessage.value = '二维码已过期'
        phase.value = 'expired'
      }
    }
  }
  tick()
  countdownTimer = window.setInterval(tick, 1000)
}

function stopPolling() {
  if (pollTimer) {
    window.clearInterval(pollTimer)
    pollTimer = null
  }
}

function stopCountdown() {
  if (countdownTimer) {
    window.clearInterval(countdownTimer)
    countdownTimer = null
  }
}

function stopTimers() {
  stopPolling()
  stopCountdown()
}

function close() {
  closed = true
  stopTimers()
  // 已签发的票据不再取消：那一刻 token 已归属本机，取消是无意义的
  if (ticketId && pollSecret && phase.value !== 'success') {
    cancelQrTicket(ticketId, pollSecret).catch(() => {})
  }
  emit('close')
}

onMounted(refresh)

onBeforeUnmount(() => {
  closed = true
  stopTimers()
})
</script>

<style scoped>
.qr-overlay {
  position: absolute;
  inset: 0;
  z-index: 30;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 14px;
  padding: 28px 32px;
  background: #fff;
}

/* 弹层形态：卡片居中，由父级遮罩负责暗化背景 */
.qr-overlay.is-modal {
  position: relative;
  inset: auto;
  width: 372px;
  max-width: calc(100vw - 32px);
  border-radius: 18px;
  box-shadow: 0 24px 64px rgba(15, 23, 42, 0.18);
  padding: 30px 30px 24px;
}

.qr-close {
  position: absolute;
  top: 10px;
  right: 10px;
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border: none;
  border-radius: 10px;
  background: transparent;
  color: var(--text-2, #8a91a0);
  cursor: pointer;
  transition: background 0.18s ease, color 0.18s ease;
}

.qr-close:hover {
  background: var(--hover, #f4f5f8);
  color: var(--text, #1f2430);
}

.qr-head {
  text-align: center;
}

.qr-title {
  margin: 0;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  font-size: 19px;
  font-weight: 600;
  color: var(--text, #1f2430);
}

.qr-title i {
  font-size: 16px;
  color: var(--accent, #2f6bff);
}

.qr-sub {
  margin: 6px 0 0;
  min-height: 18px;
  font-size: 12.5px;
  color: var(--text-2, #8a91a0);
}

.qr-stage {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
}

.qr-frame {
  position: relative;
  width: 188px;
  height: 188px;
  padding: 10px;
  box-sizing: border-box;
  border-radius: 14px;
  background: #fff;
  border: 1px solid var(--line, #edeff3);
  box-shadow: 0 8px 24px rgba(31, 36, 48, 0.07);
  overflow: hidden;
  transition: filter 0.25s ease;
}

.qr-frame.is-dim .qr-img {
  filter: blur(3px) saturate(0.6);
  opacity: 0.45;
}

.qr-frame.is-hidden .qr-img {
  opacity: 0;
}

.qr-img {
  width: 100%;
  height: 100%;
  display: block;
  border-radius: 8px;
  transition: filter 0.25s ease, opacity 0.25s ease;
}

.qr-skeleton {
  width: 100%;
  height: 100%;
  border-radius: 8px;
  background: linear-gradient(90deg, #f4f5f8 25%, #eceef4 37%, #f4f5f8 63%);
  background-size: 400% 100%;
  animation: qr-shimmer 1.2s ease infinite;
}

@keyframes qr-shimmer {
  0% { background-position: 100% 50%; }
  100% { background-position: 0 50%; }
}

.qr-layer {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 12px;
  text-align: center;
  background: rgba(255, 255, 255, 0.86);
  backdrop-filter: blur(2px);
}

.qr-layer-icon {
  width: 38px;
  height: 38px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: var(--accent-soft, #f0f5ff);
  color: var(--accent, #2f6bff);
  font-size: 15px;
}

.qr-layer-icon.ok {
  background: #e9f8ef;
  color: #1a9c53;
}

.qr-layer-icon.warn {
  background: #fff4e8;
  color: #c8791a;
}

.qr-layer-icon.busy {
  animation: qr-breathe 1.4s ease-in-out infinite;
}

@keyframes qr-breathe {
  0%, 100% { transform: scale(1); opacity: 0.85; }
  50% { transform: scale(1.08); opacity: 1; }
}

.qr-layer-text {
  margin: 0;
  font-size: 13px;
  font-weight: 500;
  color: var(--text, #1f2430);
}

.qr-layer-hint {
  margin: 0;
  font-size: 11.5px;
  line-height: 1.5;
  color: var(--text-2, #8a91a0);
}

.qr-scanline {
  position: absolute;
  left: 10px;
  right: 10px;
  height: 2px;
  border-radius: 2px;
  background: linear-gradient(90deg, transparent, rgba(47, 107, 255, 0.55), transparent);
  animation: qr-scan 1.5s ease-in-out infinite;
}

@keyframes qr-scan {
  0% { top: 12px; opacity: 0; }
  20% { opacity: 1; }
  80% { opacity: 1; }
  100% { top: 174px; opacity: 0; }
}

.qr-refresh {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 16px;
  border: 1px solid var(--line, #edeff3);
  border-radius: 10px;
  background: #fff;
  color: var(--text, #1f2430);
  font-size: 12.5px;
  cursor: pointer;
  transition: border-color 0.18s ease, color 0.18s ease;
}

.qr-refresh:hover {
  border-color: var(--accent, #2f6bff);
  color: var(--accent, #2f6bff);
}

.qr-countdown {
  margin: 0;
  font-size: 11.5px;
  color: var(--text-3, #adb3c0);
}

.qr-steps {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 2px 0 0;
  padding: 0;
  list-style: none;
  flex-wrap: wrap;
  justify-content: center;
}

.qr-steps li {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  color: var(--text-2, #8a91a0);
  white-space: nowrap;
}

.qr-steps li span {
  width: 15px;
  height: 15px;
  display: grid;
  place-items: center;
  border-radius: 50%;
  background: var(--accent-soft, #f0f5ff);
  color: var(--accent, #2f6bff);
  font-size: 9.5px;
  font-weight: 600;
}

.qr-tip {
  margin: 0;
  font-size: 11px;
  color: var(--text-3, #adb3c0);
}

.qr-layer-enter-active,
.qr-layer-leave-active {
  transition: opacity 0.22s ease;
}

.qr-layer-enter-from,
.qr-layer-leave-to {
  opacity: 0;
}

@media (max-width: 420px) {
  .qr-steps {
    display: none;
  }

  .qr-frame {
    width: 164px;
    height: 164px;
  }
}
</style>
