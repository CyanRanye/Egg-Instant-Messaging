// ============================================================
// useVoiceCall —— 全局语音通话信令 + WebRTC 会话（模块级单例）
// ------------------------------------------------------------
//
// 连接管理要点：
//   1. epoch（连接代际）守卫：任何一次重连都会让上一次连接的回调全部失效，
//      不会干扰新连接，也不会重复排重连定时器。
//   2. 信令发送队列：socket 不在 OPEN 时先入队，连接恢复后 flush，
//      避免 answer / ice_candidate 被静默丢弃。
//   3. token 过期时先静默续期再握手，避免 fail-closed 之后的重连死循环。
//
// 状态机（A/B 两侧对称，同样的信号触发同样的状态）：
//   idle → outgoing/incoming → connecting → active → ending → idle
//   产品约束：phase !== idle 期间全屏锁定，除「主动挂断 / 对方挂断 / 超时」
//   之外不响应用户其他操作。
// ============================================================

import { ref, reactive, computed } from 'vue'
import { getUserProfileByUsername } from '@/api/composables/useVoiceCall.js'
import { getAccessToken, getValidAccessToken } from '@/js/common/token-manager.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { loadRtcConfig } from '@/rtc/config.js'
import { attachHeartbeat, isSessionEnded } from '../utils/wsHeartbeat'
import { buildWsUrl } from '../js/common/ws-url.js'

const WS_HOST_PORT = ':8443'
const WS_PATH = '/wss/voice-chat'

const MAX_RECONNECT_ATTEMPTS = 8
const RECONNECT_BASE_DELAY = 2000
const RECONNECT_MAX_DELAY = 15000

const CALL_TIMEOUT = 40000 // 呼出/振铃超时
const CONNECT_TIMEOUT = 20000 // offer/answer 交换完成后的建连超时
const HEARTBEAT_INTERVAL = 20000
const HEARTBEAT_TIMEOUT = 50000
const END_LINGER = 1400 // 结束态展示时长

const BAR_COUNT = 28
const ICE_THROTTLE = 100
const MAX_SIGNAL_QUEUE = 60

export const CallPhase = Object.freeze({
  IDLE: 'idle',
  OUTGOING: 'outgoing',
  INCOMING: 'incoming',
  CONNECTING: 'connecting',
  ACTIVE: 'active',
  ENDING: 'ending',
})

// ---------------- 对外状态 ----------------
const phase = ref(CallPhase.IDLE)
const peerUser = ref('')
const incomingCaller = ref('')
// 最近一次通话对方的用户名：ENDING 挂起期间 peerUser 可能被清，
// 覆盖层用它兜底，避免短暂显示「未知用户」
const lastPeerName = ref('')
const callStatusText = ref('')
const callStatusTone = ref('normal') // normal | warn | error
const callTimerText = ref('00:00')
const isMicMuted = ref(false)
const isWsConnected = ref(false)
const isSuperseded = ref(false)
const audioLevels = ref(new Array(BAR_COUNT).fill(0))
const flash = ref(null)

const hasMicAccess = ref(false)
const micPermissionChecked = ref(false)
const showNoMicWarning = ref(false)
const noMicWarningMessage = ref('')
const isRetryingMic = ref(false)

export const avatarCache = reactive({})

const isCallLocked = computed(() => phase.value !== CallPhase.IDLE)
const isInCall = computed(
  () => phase.value === CallPhase.ACTIVE || phase.value === CallPhase.CONNECTING
)

// ---------------- 内部状态 ----------------
let socket = null
let socketEpoch = 0
let reconnectTimer = null
let reconnectAttempts = 0
let superseded = false
let focusRebindBound = false
let signalQueue = []
/** 本次通话的唯一标识：服务端据此在 Redis 中定位通话，双方也据此丢弃过期信令 */
let currentCallId = null
let heartbeatTimer = null
let lastInboundAt = 0

let pc = null
let localStream = null
let remoteAudioEl = null
let remoteDescSet = false
let pendingOffer = null
let pendingIce = []
let iceOutbox = []
let iceFlushTimer = null

// ---- TRTC 媒体面（rtcMode === 'trtc' 时接管；native 时仍走 P2P 逻辑）----
// 通话状态机、信令、计时、铃声全部保留，只把 RTCPeerConnection 这一层换掉。
let rtcMode = RtcMode.NATIVE
let callRtc = null
let callRtcLoading = null

/**
 * 解析当前 RTC 模式
 *
 * 刻意不做永久缓存：loadRtcConfig 内部已有 60s 缓存，够省请求；
 * 而服务重启切换 mode 后，页面里缓存的模式不会自己失效——WS 自动重连并不会刷新页面，
 * 若永久缓存，重连成功的用户会一直用缓存的模式。
 *
 * 解析失败时保留上一次成功的值，不退回 native：
 * 网络抖动把 trtc 误判成 native 会导致双方媒体面不一致（信令通、但没声音）。
 */
async function resolveRtcMode() {
  try {
    const cfg = await loadRtcConfig({ scene: RtcScene.CALL })
    rtcMode = cfg.mode === RtcMode.TRTC ? RtcMode.TRTC : RtcMode.NATIVE
  } catch (e) {
    console.warn('[voice] 解析 RTC 模式失败，沿用上次结果：' + rtcMode, e)
  }
  return rtcMode
}

/** 懒加载 TRTC 通话模块，TRTC SDK 因此不进首屏包 */
function ensureCallRtc() {
  if (callRtc) return Promise.resolve(callRtc)
  if (!callRtcLoading) {
    callRtcLoading = import('@/rtc-trtc/callRtc.js')
      .then(({ createCallRtc }) => {
        callRtc = createCallRtc({ state: { audioLevels } })
        return callRtc
      })
      .catch((e) => {
        callRtcLoading = null
        throw e
      })
  }
  return callRtcLoading
}

let meterCtx = null
let meterAnalyser = null
let meterData = null
let meterRaf = null

let clockTimer = null
let callStartedAt = 0
let deadlineTimer = null
let endTimer = null

let ringCtx = null
let ringOsc = null
let ringGain = null
let ringTimer = null
let ringing = false

// ============================================================
// 工具
// ============================================================
function setStatus(text, tone = 'normal') {
  callStatusText.value = text
  callStatusTone.value = tone
}

export function notify(text, type = 'info') {
  if (!text) return
  const id = Date.now() + Math.random()
  flash.value = { id, text, type }
  window.setTimeout(() => {
    if (flash.value && flash.value.id === id) flash.value = null
  }, 3000)
}

export function clearFlash() {
  flash.value = null
}

/**
 * 头像占位字：接受联系人对象或账户号，昵称优先，按 Unicode 码点取首字
 * （emoji 昵称不会被截成半个字符）。
 */
export function getAvatarLetter(target) {
  let name = ''
  if (target && typeof target === 'object') {
    name = target.nickname || target.username || ''
  } else {
    name = target || ''
  }
  return Array.from(name || '?')[0].toUpperCase()
}

export function getAvatarStyle(username) {
  const url = avatarCache[username]
  if (!url) return {}
  return { backgroundImage: `url(${url})`, backgroundSize: 'cover', backgroundPosition: 'center' }
}

export async function fetchAvatar(username) {
  if (!username) return null
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const profile = await getUserProfileByUsername(username)
    if (profile) {
      avatarCache[username] = profile.avatar ? '/uploads/' + profile.avatar : null
      return avatarCache[username]
    }
  } catch (error) {
    console.error('获取头像失败:', error)
  }
  avatarCache[username] = null
  return null
}

// ============================================================
// 信令通道（epoch 守卫 + 发送队列）
// ============================================================
let unloadGuardBound = false

/**
 * 页面卸载兜底：通话中关标签页/关窗口时，TRTC 侧会退化成"异常掉线"，
 * 服务端 90 秒后才清理该用户，而这 90 秒照样计费。
 */
function bindUnloadGuard() {
  if (unloadGuardBound || typeof window === 'undefined') return
  unloadGuardBound = true
  window.addEventListener('pagehide', () => {
    if (callRtc && phase.value !== CallPhase.IDLE) {
      callRtc.leaveOnUnload()
    }
  })
}

export function connectVoiceSocket() {
  bindFocusRebind()
  bindUnloadGuard()
  // 模式由 Nacos 决定，每次建连后重新解析一次（不阻塞建连）
  resolveRtcMode()
  if (socket && (socket.readyState === WebSocket.OPEN || socket.readyState === WebSocket.CONNECTING)) {
    return
  }
  openSocket()
}

/**
 * 被其他窗口接管后不自动重连，而是在「用户切回本窗口时」重新抢占。
 * 这样多窗口不会互相踢成乒乓，同时用户回到哪个窗口，哪个窗口就持有连接。
 */
function bindFocusRebind() {
  if (focusRebindBound || typeof window === 'undefined') return
  focusRebindBound = true
  window.addEventListener('focus', () => {
    if (!superseded) return
    superseded = false
    openSocket()
  })
}

function closeSocketQuietly() {
  const old = socket
  socket = null
  if (!old) return
  // 先摘回调再关闭：否则旧连接的 onclose 会排一个新的重连，把新连接掐死
  old.onopen = null
  old.onmessage = null
  old.onerror = null
  old.onclose = null
  try {
    old.close()
  } catch (error) {
    console.debug('[voice] 关闭旧连接失败', error)
  }
}

async function openSocket() {
  const epoch = ++socketEpoch
  if (reconnectTimer) {
    clearTimeout(reconnectTimer)
    reconnectTimer = null
  }
  closeSocketQuietly()

  let token = getAccessToken()
  if (!token) {
    // 页面刷新后 accessToken 只在内存里，必须重新引导，否则握手会被 fail-closed 拒绝
    token = await getValidAccessToken()
  }
  if (epoch !== socketEpoch) return
  if (!token) {
    notify('登录状态已失效，无法连接语音服务', 'error')
    scheduleReconnect(epoch)
    return
  }

  const url =
    buildWsUrl('wss://' + window.location.hostname + WS_HOST_PORT + WS_PATH, { token })
  let ws
  try {
    ws = new WebSocket(url)
    attachHeartbeat(ws)
  } catch (error) {
    console.error('[voice] 创建连接失败', error)
    scheduleReconnect(epoch)
    return
  }
  socket = ws

  ws.onopen = () => {
    if (epoch !== socketEpoch) return
    reconnectAttempts = 0
    superseded = false
    isSuperseded.value = false
    isWsConnected.value = true
    lastInboundAt = Date.now()
    flushSignalQueue()
    startHeartbeat()
  }

  ws.onmessage = (event) => {
    if (epoch !== socketEpoch) return
    lastInboundAt = Date.now()
    let message
    try {
      message = JSON.parse(event.data)
    } catch (error) {
      return
    }
    handleSignal(message)
  }

  ws.onerror = () => {
    if (epoch !== socketEpoch) return
    // onclose 会紧随其后，这里不重复处理重连
  }

  ws.onclose = (event) => {
    if (epoch !== socketEpoch) return
    isWsConnected.value = false
    stopHeartbeat()

    // 4001：被同账号的其他窗口接管。不自动重连，否则两个窗口会互相踢成乒乓
    if (event && event.code === 4001) {
      superseded = true
      isSuperseded.value = true
      notify('语音服务已在其他窗口接管', 'warning')
      if (phase.value !== CallPhase.IDLE && phase.value !== CallPhase.ENDING) {
        finishCall('语音服务已在其他窗口接管', END_LINGER)
      }
      return
    }

    // 通话已建立时，短暂断线先尝试自愈；信令阶段则必须立刻结束
    if (phase.value === CallPhase.ACTIVE) {
      setStatus('网络波动，正在恢复...', 'warn')
    } else if (phase.value !== CallPhase.IDLE && phase.value !== CallPhase.ENDING) {
      finishCall('连接已中断，通话结束', END_LINGER)
    }
    scheduleReconnect(epoch)
  }
}

function scheduleReconnect(epoch) {
  if (epoch !== socketEpoch) return
  // 会话已终结：再连也是被服务端踢/拒，直接停手
  if (isSessionEnded()) return
  if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
    if (phase.value !== CallPhase.IDLE && phase.value !== CallPhase.ENDING) {
      finishCall('无法连接语音服务', END_LINGER)
    }
    notify('语音服务连接失败，请检查网络后刷新页面', 'error')
    return
  }
  const delay = Math.min(
    RECONNECT_BASE_DELAY * Math.pow(2, reconnectAttempts),
    RECONNECT_MAX_DELAY
  )
  reconnectAttempts += 1
  // 通话中连续重连失败 3 次，放弃恢复
  if (phase.value === CallPhase.ACTIVE && reconnectAttempts >= 3) {
    finishCall('网络不稳定，通话已结束', END_LINGER)
  }
  reconnectTimer = window.setTimeout(() => {
    reconnectTimer = null
    if (epoch === socketEpoch) openSocket()
  }, delay)
}

export function disconnectVoiceSocket() {
  socketEpoch += 1
  if (reconnectTimer) {
    clearTimeout(reconnectTimer)
    reconnectTimer = null
  }
  stopHeartbeat()
  closeSocketQuietly()
  isWsConnected.value = false
}

function sendSignal(payload, callIdOverride) {
  // 所有出站信令统一带上 callId，服务端据此定位 Redis 中的通话，
  // 双方也据此丢弃上一通电话的过期信令（如迟到的 answer/end_call）。
  // callIdOverride 用于「我正在通话中，却要拒接第三方的来电」：此时必须使用
  // 对方那通电话的 callId，绝不能带上自己当前通话的 id，否则会误伤正在通话的对端。
  const cid = callIdOverride !== undefined ? callIdOverride : currentCallId
  const message = cid && payload.type !== 'keepalive' ? { ...payload, callId: cid } : payload
  if (socket && socket.readyState === WebSocket.OPEN) {
    try {
      socket.send(JSON.stringify(message))
      return true
    } catch (error) {
      console.error('[voice] 信令发送失败，转入队列', error)
    }
  }
  signalQueue.push(message)
  if (signalQueue.length > MAX_SIGNAL_QUEUE) signalQueue.shift()
  connectVoiceSocket()
  return false
}

function flushSignalQueue() {
  if (!socket || socket.readyState !== WebSocket.OPEN) return
  const queued = signalQueue
  signalQueue = []
  for (const message of queued) {
    try {
      socket.send(JSON.stringify(message))
    } catch (error) {
      signalQueue.push(message)
    }
  }
}

function clearSignalQueue() {
  signalQueue = []
}

function startHeartbeat() {
  stopHeartbeat()
  lastInboundAt = Date.now()
  heartbeatTimer = window.setInterval(() => {
    sendSignal({ type: 'keepalive' })
    // 看门狗：长时间收不到任何帧说明连接已成为半开状态
    if (Date.now() - lastInboundAt > HEARTBEAT_TIMEOUT) {
      console.warn('[voice] 心跳超时，重建连接')
      socketEpoch += 1
      closeSocketQuietly()
      isWsConnected.value = false
      openSocket()
    }
  }, HEARTBEAT_INTERVAL)
}

function stopHeartbeat() {
  if (heartbeatTimer) {
    clearInterval(heartbeatTimer)
    heartbeatTimer = null
  }
}

// ============================================================
// 信令分发
// ============================================================
function handleSignal(message) {
  const from = message.from
  const callId = message.callId || null

  // 迟到信令防护：不属于当前这通电话的消息一律丢弃
  if (callId && currentCallId && callId !== currentCallId) {
    if (message.type !== 'call_request') return
  }

  switch (message.type) {
    case 'call_request':
      handleIncomingCall(from, message.data, callId)
      break
    case 'call_ringing':
      if (phase.value === CallPhase.OUTGOING && from === peerUser.value) {
        setStatus('对方振铃中，等待接听...')
      }
      break
    case 'call_response':
      handleCallAnswered(from, message.data)
      break
    case 'call_rejected':
      handleCallAborted(from, rejectText(message.data))
      break
    case 'user_busy':
      handleCallAborted(from, busyText(message.data))
      break
    case 'user_offline':
      handleCallAborted(from, '对方不在线，无法接通')
      break
    case 'user_dnd':
      handleCallAborted(from, '对方已开启勿扰模式，无法接通')
      break
    case 'delivery_failed':
      handleCallAborted(from, '呼叫未送达，请稍后重试')
      break
    case 'no_response':
      handleCallAborted(from, '对方无响应，请稍后再拨')
      break
    case 'call_timeout':
      if (phase.value === CallPhase.INCOMING) {
        handleCallAborted(from, '来电已超时')
      }
      break
    case 'ice_candidate':
      handleRemoteIce(from, message.data)
      break
    case 'end_call':
      handleRemoteHangup(from)
      break
    case 'keepalive_ack':
      break
    default:
      break
  }
}

// ============================================================
// 媒体与 RTCPeerConnection
// ============================================================
const AUDIO_CONSTRAINTS = {
  echoCancellation: true,
  noiseSuppression: true,
  autoGainControl: false,
  channelCount: 1,
  latency: 0.01,
}

async function ensureMedia() {
  if (localStream && localStream.getAudioTracks().some((t) => t.readyState === 'live')) {
    return localStream
  }
  releaseMedia()
  localStream = await navigator.mediaDevices.getUserMedia({ audio: AUDIO_CONSTRAINTS, video: false })
  hasMicAccess.value = true
  showNoMicWarning.value = false
  isMicMuted.value = false
  startMeter(localStream)
  return localStream
}

function releaseMedia() {
  if (localStream) {
    localStream.getTracks().forEach((track) => {
      try {
        track.stop()
      } catch (error) {
        /* ignore */
      }
    })
    localStream = null
  }
  stopMeter()
}

function startMeter(stream) {
  stopMeter()
  try {
    meterCtx = new (window.AudioContext || window.webkitAudioContext)()
    const source = meterCtx.createMediaStreamSource(stream)
    meterAnalyser = meterCtx.createAnalyser()
    meterAnalyser.fftSize = 64
    meterAnalyser.smoothingTimeConstant = 0.6
    source.connect(meterAnalyser)
    meterData = new Uint8Array(meterAnalyser.frequencyBinCount)
    tickMeter()
  } catch (error) {
    console.warn('[voice] 音频可视化初始化失败', error)
  }
}

function tickMeter() {
  if (!meterAnalyser || !meterData) return
  meterAnalyser.getByteFrequencyData(meterData)
  const step = Math.max(1, Math.floor(meterData.length / BAR_COUNT))
  const next = new Array(BAR_COUNT)
  for (let i = 0; i < BAR_COUNT; i++) {
    let sum = 0
    for (let j = 0; j < step; j++) sum += meterData[i * step + j] || 0
    next[i] = Math.min(100, Math.round((sum / step / 255) * 160))
  }
  audioLevels.value = next
  meterRaf = requestAnimationFrame(tickMeter)
}

function stopMeter() {
  if (meterRaf) {
    cancelAnimationFrame(meterRaf)
    meterRaf = null
  }
  if (meterCtx && meterCtx.state !== 'closed') {
    meterCtx.close().catch(() => {})
  }
  meterCtx = null
  meterAnalyser = null
  meterData = null
  audioLevels.value = new Array(BAR_COUNT).fill(0)
}

async function createPeerConnection() {
  pc = new RTCPeerConnection({
    iceServers: [
      { urls: 'stun:stun.l.google.com:19302' },
      { urls: 'stun:stun1.l.google.com:19302' },
      { urls: 'stun:stun2.l.google.com:19302' },
      { urls: 'stun:stun3.l.google.com:19302' },
      { urls: 'stun:stun4.l.google.com:19302' },
    ],
    iceTransportPolicy: 'all',
    bundlePolicy: 'max-bundle',
    rtcpMuxPolicy: 'require',
    sdpSemantics: 'unified-plan',
    iceCandidatePoolSize: 0,
  })

  localStream.getTracks().forEach((track) => pc.addTrack(track, localStream))

  pc.onicecandidate = (event) => {
    if (!event.candidate) return
    // 候选只能排队批量发，绝不能丢：ICE 候选经常几十毫秒内连发（host/srflx 多个），
    // 节流窗口里直接 return 会静默丢候选，对端收集不全 ICE 必然失败。
    iceOutbox.push(event.candidate.toJSON())
    if (iceFlushTimer) return
    iceFlushTimer = window.setTimeout(() => {
      iceFlushTimer = null
      const batch = iceOutbox.splice(0, iceOutbox.length)
      for (const candidate of batch) {
        sendSignal({ type: 'ice_candidate', target: peerUser.value, candidate })
      }
    }, ICE_THROTTLE)
  }

  pc.ontrack = (event) => {
    attachRemoteAudio(event.streams[0])
  }

  pc.onconnectionstatechange = () => {
    const state = pc ? pc.connectionState : 'closed'
    if (state === 'connected') {
      markActive()
    } else if (state === 'failed') {
      finishCall('语音连接失败', END_LINGER)
    } else if (state === 'disconnected') {
      setStatus('网络不稳定，正在恢复...', 'warn')
    }
  }

  return pc
}

function attachRemoteAudio(stream) {
  if (!remoteAudioEl) {
    remoteAudioEl = new Audio()
    remoteAudioEl.autoplay = true
  }
  remoteAudioEl.srcObject = stream
  remoteAudioEl.play().catch((error) => console.warn('[voice] 远端音频播放被拦截', error))
}

function sanitizeSdp(sdp) {
  if (!sdp) return sdp
  // 只剔除 SDES(a=crypto)，强制走 DTLS-SRTP。
  // 注意：绝不能伪造 a=fingerprint，握手必然失败。
  const lines = sdp.split('\r\n').filter((line) => !line.startsWith('a=crypto:'))
  if (lines[lines.length - 1] !== '') lines.push('')
  return lines.join('\r\n')
}

function validateSdp(sdp) {
  if (!sdp) return false
  const required = ['v=', 'o=', 's=', 't=', 'm=']
  const lines = sdp.split('\r\n')
  return required.every((prefix) => lines.some((line) => line.startsWith(prefix)))
}

function handleRemoteIce(from, candidate) {
  // trtc 模式没有 ICE 交换，收到也直接丢弃（理论上不会收到）
  if (rtcMode === RtcMode.TRTC) return
  if (!candidate || phase.value === CallPhase.IDLE) return
  if (from && peerUser.value && from !== peerUser.value) return
  if (!pc || !pc.remoteDescription) {
    if (pendingIce.length < 40) pendingIce.push(candidate)
    return
  }
  pc.addIceCandidate(new RTCIceCandidate(candidate)).catch(() => {})
}

function flushPendingIce() {
  if (!pc || pendingIce.length === 0) return
  const queued = pendingIce.splice(0)
  queued.forEach((candidate) => {
    pc.addIceCandidate(new RTCIceCandidate(candidate)).catch(() => {})
  })
}

function releasePeer() {
  if (pc) {
    pc.onicecandidate = null
    pc.ontrack = null
    pc.onconnectionstatechange = null
    try {
      pc.close()
    } catch (error) {
      /* ignore */
    }
    pc = null
  }
  if (remoteAudioEl) {
    try {
      remoteAudioEl.pause()
      remoteAudioEl.srcObject = null
    } catch (error) {
      /* ignore */
    }
    remoteAudioEl = null
  }
  remoteDescSet = false
  pendingIce = []
  if (iceFlushTimer) {
    window.clearTimeout(iceFlushTimer)
    iceFlushTimer = null
  }
  iceOutbox = []
}

// ============================================================
// 计时 / 超时
// ============================================================
function startClock() {
  stopClock()
  callStartedAt = Date.now()
  updateClock()
  clockTimer = window.setInterval(updateClock, 1000)
}

function updateClock() {
  const total = Math.max(0, Math.floor((Date.now() - callStartedAt) / 1000))
  const mm = String(Math.floor(total / 60)).padStart(2, '0')
  const ss = String(total % 60).padStart(2, '0')
  callTimerText.value = mm + ':' + ss
}

function stopClock() {
  if (clockTimer) {
    clearInterval(clockTimer)
    clockTimer = null
  }
  callStartedAt = 0
}

function armDeadline(ms, onTimeout) {
  clearDeadline()
  deadlineTimer = window.setTimeout(() => {
    deadlineTimer = null
    onTimeout()
  }, ms)
}

function clearDeadline() {
  if (deadlineTimer) {
    clearTimeout(deadlineTimer)
    deadlineTimer = null
  }
}

function armConnectTimeout() {
  armDeadline(CONNECT_TIMEOUT, () => {
    if (phase.value === CallPhase.CONNECTING) {
      finishCall('语音连接建立超时', END_LINGER)
    }
  })
}

// ============================================================
// 铃声
// ============================================================
function startRing(kind) {
  stopRing()
  try {
    if (!ringCtx || ringCtx.state === 'closed') {
      ringCtx = new (window.AudioContext || window.webkitAudioContext)()
    }
    if (ringCtx.state === 'suspended') ringCtx.resume().catch(() => {})
    ringGain = ringCtx.createGain()
    ringGain.gain.value = 0
    ringGain.connect(ringCtx.destination)
    ringOsc = ringCtx.createOscillator()
    ringOsc.type = 'sine'
    ringOsc.frequency.value = kind === 'incoming' ? 480 : 440
    ringOsc.connect(ringGain)
    ringOsc.start()
    ringing = true

    const burst = () => {
      if (!ringing || !ringGain || !ringCtx || ringCtx.state === 'closed') return
      const t = ringCtx.currentTime
      if (kind === 'incoming') {
        ringGain.gain.setValueAtTime(0.22, t)
        ringGain.gain.setValueAtTime(0, t + 0.35)
        ringGain.gain.setValueAtTime(0.22, t + 0.55)
        ringGain.gain.setValueAtTime(0, t + 0.9)
        ringTimer = window.setTimeout(burst, 2000)
      } else {
        ringGain.gain.setValueAtTime(0.16, t)
        ringGain.gain.setValueAtTime(0, t + 1)
        ringTimer = window.setTimeout(burst, 4000)
      }
    }
    burst()
  } catch (error) {
    console.warn('[voice] 铃声初始化失败', error)
  }
}

function stopRing() {
  ringing = false
  if (ringTimer) {
    clearTimeout(ringTimer)
    ringTimer = null
  }
  if (ringOsc) {
    try {
      ringOsc.stop()
    } catch (error) {
      /* ignore */
    }
    ringOsc = null
  }
  if (ringGain) {
    try {
      ringGain.disconnect()
    } catch (error) {
      /* ignore */
    }
    ringGain = null
  }
  if (ringCtx && ringCtx.state !== 'closed') {
    ringCtx.close().catch(() => {})
    ringCtx = null
  }
}

// ============================================================
// 对外动作
// ============================================================
function generateCallId() {
  try {
    if (window.crypto && typeof window.crypto.randomUUID === 'function') {
      return window.crypto.randomUUID()
    }
  } catch (error) {
    /* ignore，回退到时间戳方案 */
  }
  return 'c-' + Date.now().toString(36) + '-' + Math.random().toString(36).slice(2, 10)
}

export async function makeCall(username) {
  if (!username) return
  if (phase.value !== CallPhase.IDLE) {
    notify('请先结束当前通话', 'warning')
    return
  }

  await resolveRtcMode()

  currentCallId = generateCallId()
  peerUser.value = username
  lastPeerName.value = username
  incomingCaller.value = ''
  phase.value = CallPhase.OUTGOING
  setStatus('正在呼叫...')
  isMicMuted.value = false
  startClock()
  startRing('ringback')
  armDeadline(CALL_TIMEOUT, () => {
    if (phase.value !== CallPhase.OUTGOING) return
    sendSignal({ type: 'end_call', target: peerUser.value })
    finishCall('对方无响应，已自动挂断', END_LINGER, false)
  })

  try {
    if (rtcMode === RtcMode.TRTC) {
      // 媒体面交给 TRTC：不发 SDP，只带一个模式标记（后端只做转发，不解析 offer 内容）
      if (!hasMicAccess.value) {
        const ok = await tryAcquireMic()
        if (!ok) {
          finishCall('麦克风不可用，无法发起通话', END_LINGER)
          return
        }
      }
      sendSignal({ type: 'call_request', target: username, offer: { media: 'trtc' } })
      return
    }

    await ensureMedia()
    if (phase.value !== CallPhase.OUTGOING) return
    await createPeerConnection()
    const offer = await pc.createOffer({ offerToReceiveAudio: true, offerToReceiveVideo: false })
    offer.sdp = sanitizeSdp(offer.sdp)
    await pc.setLocalDescription(offer)
    sendSignal({ type: 'call_request', target: username, offer: pc.localDescription })
  } catch (error) {
    console.error('[voice] 发起通话失败', error)
    finishCall('发起通话失败：' + (error && error.message ? error.message : '未知错误'), END_LINGER)
  }
}

/** 勿扰开关的唯一本地事实源（messagePopup store 每次切换都会同步写这里） */
function isDndLocally() {
  return localStorage.getItem('eim_dnd_enabled') === '1'
}

async function handleIncomingCall(caller, offer, callId) {
  if (!caller) return
  // 勿扰兜底：正常路径下勿扰用户已断开常驻语音连接，服务端会直接拒绝主叫；
  // 这里覆盖「连接残留 / 多端在线」时信令仍然送进来的情况——不弹来电、直接拒接
  if (isDndLocally()) {
    sendSignal(
      { type: 'call_response', target: caller, accepted: false, reason: 'dnd' },
      callId || null
    )
    return
  }
  // 必须在判断前拿到模式：trtc 模式下 offer 只是标记、没有 SDP
  await resolveRtcMode()
  if (phase.value !== CallPhase.IDLE && phase.value !== CallPhase.ENDING) {
    // 拒接第三方来电：callId 必须用对方的，不能用自己当前通话的
    sendSignal(
      { type: 'call_response', target: caller, accepted: false, reason: 'busy' },
      callId || null
    )
    return
  }
  if (rtcMode !== RtcMode.TRTC && (!offer || !offer.sdp)) return

  if (!hasMicAccess.value) {
    const ok = await tryAcquireMic()
    if (!ok) {
      sendSignal(
        { type: 'call_response', target: caller, accepted: false, reason: 'no_mic' },
        callId || null
      )
      notify('麦克风不可用，已自动拒接来电', 'error')
      return
    }
  }

  currentCallId = callId || generateCallId()
  peerUser.value = caller
  lastPeerName.value = caller
  incomingCaller.value = caller
  pendingOffer = offer
  isMicMuted.value = false
  callTimerText.value = '00:00'
  phase.value = CallPhase.INCOMING
  setStatus('邀请你语音通话')
  fetchAvatar(caller)
  startRing('incoming')
  armDeadline(CALL_TIMEOUT, () => {
    if (phase.value !== CallPhase.INCOMING) return
    sendSignal({ type: 'call_response', target: peerUser.value, accepted: false, reason: 'timeout' })
    finishCall('来电已超时', END_LINGER, false)
  })
}

export async function acceptIncomingCall() {
  if (phase.value !== CallPhase.INCOMING || !pendingOffer) return
  stopRing()
  clearDeadline()
  phase.value = CallPhase.CONNECTING
  setStatus('正在接通...')

  try {
    if (rtcMode === RtcMode.TRTC) {
      const rtc = await ensureCallRtc()
      await rtc.join({
        roomKey: currentCallId,
        onConnected: markActive,
        onStateChange: (text) => { if (text) setStatus(text, 'warn') },
        onError: () => finishCall('语音连接失败', END_LINGER),
      })
      isMicMuted.value = false
      // 后端只在 answer 非空时 markEstablished，这里保留契约但不携带 SDP
      sendSignal({
        type: 'call_response',
        target: peerUser.value,
        accepted: true,
        answer: { media: 'trtc' },
      })
      startClock()
      armConnectTimeout()
      return
    }

    await ensureMedia()
    await createPeerConnection()
    if (!validateSdp(pendingOffer.sdp)) throw new Error('对方语音参数无效')
    await pc.setRemoteDescription(
      new RTCSessionDescription({ type: pendingOffer.type, sdp: sanitizeSdp(pendingOffer.sdp) })
    )
    remoteDescSet = true
    flushPendingIce()
    const answer = await pc.createAnswer()
    answer.sdp = sanitizeSdp(answer.sdp)
    await pc.setLocalDescription(answer)
    // 必须确认 answer 真的登上信道，否则对端会一直停在“正在呼叫”
    sendSignal({
      type: 'call_response',
      target: peerUser.value,
      accepted: true,
      answer: pc.localDescription,
    })
    startClock()
    armConnectTimeout()
  } catch (error) {
    console.error('[voice] 接听失败', error)
    sendSignal({ type: 'call_response', target: peerUser.value, accepted: false, reason: 'error' })
    finishCall('接听失败，通话已结束', END_LINGER, false)
  }
}

export function rejectIncomingCall() {
  if (phase.value !== CallPhase.INCOMING) return
  sendSignal({ type: 'call_response', target: peerUser.value, accepted: false })
  finishCall('', 0, false)
}

async function handleCallAnswered(from, answer) {
  if (phase.value !== CallPhase.OUTGOING) return
  if (from && peerUser.value && from !== peerUser.value) return

  if (rtcMode === RtcMode.TRTC) {
    if (!answer) {
      finishCall('对方返回的语音参数无效', END_LINGER)
      return
    }
    stopRing()
    clearDeadline()
    phase.value = CallPhase.CONNECTING
    setStatus('正在接通...')

    try {
      const rtc = await ensureCallRtc()
      await rtc.join({
        roomKey: currentCallId,
        onConnected: markActive,
        onStateChange: (text) => { if (text) setStatus(text, 'warn') },
        onError: () => finishCall('语音连接失败', END_LINGER),
      })
      isMicMuted.value = false
      startClock()
      armConnectTimeout()
    } catch (error) {
      console.error('[voice] TRTC 接通失败', error)
      finishCall('建立通话失败', END_LINGER)
    }
    return
  }

  if (!answer || !answer.sdp) {
    finishCall('对方返回的语音参数无效', END_LINGER)
    return
  }

  stopRing()
  clearDeadline()
  phase.value = CallPhase.CONNECTING
  setStatus('正在接通...')

  try {
    if (!pc || pc.signalingState === 'closed') throw new Error('呼叫已失效')
    await pc.setRemoteDescription(
      new RTCSessionDescription({ type: answer.type, sdp: sanitizeSdp(answer.sdp) })
    )
    remoteDescSet = true
    flushPendingIce()
    startClock()
    armConnectTimeout()
  } catch (error) {
    console.error('[voice] 处理接听失败', error)
    finishCall('建立通话失败', END_LINGER)
  }
}

function handleCallAborted(from, text) {
  if (phase.value === CallPhase.IDLE || phase.value === CallPhase.ENDING) return
  if (from && peerUser.value && from !== peerUser.value) return
  finishCall(text, END_LINGER)
}

/** 服务端会把「被叫为什么不能接」告诉主叫，三种状态给三种文案 */
function busyText(data) {
  const reason = data && data.reason
  if (reason === 'calling') return '对方正在呼叫其他用户'
  if (reason === 'ringing') return '对方正在响铃，请稍后再拨'
  return '对方正在通话中'
}

/** 主动拒接的原因文案（勿拒来自勿扰兜底自动拒接） */
function rejectText(data) {
  if (data && data.reason === 'dnd') return '对方已开启勿扰模式，无法接通'
  return '对方已拒绝通话'
}

function handleRemoteHangup(from) {
  if (phase.value === CallPhase.IDLE || phase.value === CallPhase.ENDING) return
  if (from && peerUser.value && from !== peerUser.value) return
  finishCall('对方已挂断', END_LINGER)
}

function markActive() {
  if (phase.value === CallPhase.ACTIVE) return
  if (phase.value !== CallPhase.CONNECTING && phase.value !== CallPhase.OUTGOING) return
  clearDeadline()
  phase.value = CallPhase.ACTIVE
  setStatus('通话中')
  // 计时从真正接通开始，不含振铃时长
  if (clockTimer) {
    callStartedAt = Date.now()
    updateClock()
  } else {
    startClock()
  }
}

export function hangUp() {
  if (phase.value === CallPhase.IDLE || phase.value === CallPhase.ENDING) return
  if (peerUser.value) sendSignal({ type: 'end_call', target: peerUser.value })
  finishCall('', 0, false)
}

export function toggleMicrophone() {
  // trtc 模式：静音走 SDK（停止上行），对端是真的听不到
  if (rtcMode === RtcMode.TRTC) {
    isMicMuted.value = !isMicMuted.value
    const muted = isMicMuted.value
    if (callRtc) {
      callRtc.setMuted(muted).catch((e) => console.warn('[voice] 静音切换失败', e))
    }
    return
  }

  if (!localStream) return
  isMicMuted.value = !isMicMuted.value
  localStream.getAudioTracks().forEach((track) => {
    track.enabled = !isMicMuted.value
  })
}

// ============================================================
// 收尾（唯一出口，幂等）
// ============================================================
function finishCall(reason = '', linger = 0, notifyPeer = true) {
  if (phase.value === CallPhase.IDLE) return
  if (phase.value === CallPhase.ENDING && !reason) return

  // 异常结束（建连失败/媒体错误等）必须告知对端并让服务端清通话状态，
  // 否则 VoiceCallRegistry 里双方永远"在通话中"，之后谁拨谁被秒拒。
  // hangUp / 拒接 / 超时等已主动发过信令的路径传 notifyPeer=false 防重发。
  if (notifyPeer && peerUser.value && currentCallId) {
    sendSignal({ type: 'end_call', target: peerUser.value })
  }

  clearDeadline()
  stopRing()
  stopClock()
  stopMeter()
  releasePeer()
  releaseMedia()
  // trtc 模式：必须退房释放连接，否则用户在 TRTC 房间里的时长会继续计费
  if (callRtc) {
    callRtc.leave().catch((e) => console.warn('[voice] 退出 TRTC 通话失败', e))
  }
  clearSignalQueue()
  pendingOffer = null
  remoteDescSet = false
  isMicMuted.value = false

  if (linger > 0 && reason) {
    phase.value = CallPhase.ENDING
    setStatus(reason, 'error')
    if (endTimer) clearTimeout(endTimer)
    endTimer = window.setTimeout(() => {
      endTimer = null
      if (phase.value === CallPhase.ENDING) resetToIdle()
    }, linger)
    return
  }
  resetToIdle()
}

function resetToIdle() {
  phase.value = CallPhase.IDLE
  peerUser.value = ''
  incomingCaller.value = ''
  lastPeerName.value = ''
  currentCallId = null
  setStatus('')
  callTimerText.value = '00:00'
  isMicMuted.value = false
}

// ============================================================
// 麦克风权限
// ============================================================
async function tryAcquireMic() {
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: AUDIO_CONSTRAINTS })
    stream.getTracks().forEach((track) => track.stop())
    hasMicAccess.value = true
    showNoMicWarning.value = false
    return true
  } catch (error) {
    console.warn('[voice] 麦克风不可用', error)
    hasMicAccess.value = false
    showNoMicWarning.value = true
    noMicWarningMessage.value = '请检查麦克风设备，并确保已授予麦克风访问权限'
    return false
  }
}

export async function checkMicPermission() {
  if (micPermissionChecked.value && hasMicAccess.value) return true
  micPermissionChecked.value = true
  try {
    const devices = await navigator.mediaDevices.enumerateDevices()
    if (!devices.some((device) => device.kind === 'audioinput')) {
      showNoMicWarning.value = true
      noMicWarningMessage.value = '未检测到麦克风设备'
      hasMicAccess.value = false
      return false
    }
  } catch (error) {
    console.warn('[voice] 枚举音频设备失败', error)
  }
  return tryAcquireMic()
}

export async function retryMicAccess() {
  isRetryingMic.value = true
  const ok = await tryAcquireMic()
  isRetryingMic.value = false
  notify(ok ? '麦克风已准备好' : '麦克风初始化失败', ok ? 'success' : 'error')
  return ok
}

// ============================================================
// 组合式入口
// ============================================================
export function useVoiceCall() {
  return {
    // 状态
    phase,
    peerUser,
    incomingCaller,
    lastPeerName,
    callStatusText,
    callStatusTone,
    callTimerText,
    isMicMuted,
    isWsConnected,
    isSuperseded,
    isCallLocked,
    isInCall,
    audioLevels,
    flash,
    hasMicAccess,
    showNoMicWarning,
    noMicWarningMessage,
    isRetryingMic,
    avatarCache,
    // 动作
    connectVoiceSocket,
    disconnectVoiceSocket,
    makeCall,
    acceptIncomingCall,
    rejectIncomingCall,
    hangUp,
    toggleMicrophone,
    checkMicPermission,
    retryMicAccess,
    notify,
    clearFlash,
    fetchAvatar,
    getAvatarLetter,
    getAvatarStyle,
    CallPhase,
  }
}
