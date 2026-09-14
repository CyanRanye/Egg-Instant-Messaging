<template>
  <div class="app-voice">
    <!-- 顶部栏 -->
    <header class="apv-header">
      <button class="apv-back" @click="$emit('close')" aria-label="返回">
        <i class="fas fa-arrow-left"></i>
      </button>
      <div class="apv-title">
        <h1>语音通话</h1>
        <span class="apv-subtitle">高品质实时语音通话</span>
      </div>
      <span class="apv-badge" :class="{ on: isWsConnected }">
        <i class="fas fa-circle"></i>{{ isWsConnected ? '在线' : '连接中' }}
      </span>
    </header>

    <!-- 联系人列表 -->
    <div class="apv-search-box">
      <i class="fas fa-search"></i>
      <input v-model="contactSearch" type="text" placeholder="搜索联系人..." />
    </div>

    <div class="apv-contact-list">
      <div v-if="filteredContacts.length === 0" class="apv-empty">
        {{ contactSearch ? '未找到匹配的联系人' : '暂无联系人' }}
      </div>
      <div
        v-for="contact in filteredContacts"
        :key="contact.username"
        class="apv-contact-item"
        :class="{ 'contact-offline': !contact.online }"
        @click="showCallConfirmDialog(contact)"
      >
        <div class="apv-contact-avatar" :style="getAvatarStyle(contact.username)">
          <template v-if="!avatarCache[contact.username]">
            {{ getAvatarLetter(contact.username) }}
          </template>
        </div>
        <div class="apv-contact-info">
          <div class="apv-contact-name">{{ contact.username }}</div>
          <div class="apv-contact-status" :class="contact.online ? 'online' : 'offline'">
            <span class="status-dot"></span>{{ contact.online ? '在线' : '离线' }}
          </div>
        </div>
        <i class="fas fa-phone apv-call-icon" :class="{ on: contact.online }"></i>
      </div>
    </div>

    <!-- 麦克风警告 -->
    <div v-if="showNoMicWarning" class="apv-no-mic">
      <i class="fas fa-microphone-slash"></i>
      <h3>麦克风初始化失败</h3>
      <p>{{ noMicWarningMessage }}</p>
      <button class="apv-retry-btn" @click="retryMicAccess">
        <i :class="isRetryingMic ? 'fas fa-spinner fa-spin' : 'fas fa-redo'"></i>
        {{ isRetryingMic ? '检查中...' : '重试' }}
      </button>
    </div>

    <!-- ============ 全屏通话层 ============ -->
    <div v-if="isCallActive" class="apv-call-layer">
      <div class="apv-caller-info">
        <div class="apv-caller-avatar" :style="getAvatarStyle(currentContact || '')">
          <template v-if="currentContact && !avatarCache[currentContact]">{{ getAvatarLetter(currentContact) }}</template>
        </div>
        <div class="apv-caller-name">{{ currentContact }}</div>
        <div class="apv-call-status" :style="callStatusStyle">{{ callStatusText }}</div>
        <div class="apv-call-timer">{{ callTimerText }}</div>
      </div>

      <div class="apv-visualizer">
        <div class="apv-bars">
          <div
            v-for="i in barCount"
            :key="i"
            class="apv-bar"
            :class="`wave wave-delay-${i % 5}`"
            :ref="el => { if (el) audioBarEls[i - 1] = el }"
          ></div>
        </div>
      </div>

      <div class="apv-mic-status">
        <i :class="isMicMuted ? 'fas fa-microphone-slash' : 'fas fa-microphone'"></i>
        <span>麦克风: {{ isMicMuted ? '关闭' : '开启' }}</span>
      </div>

      <div class="apv-call-controls">
        <button class="apv-btn mic-toggle" @click="toggleMicrophone">
          <i :class="isMicMuted ? 'fas fa-microphone-slash' : 'fas fa-microphone'"></i>
        </button>
        <button class="apv-btn end-call" @click="endCall">
          <i class="fas fa-phone-slash"></i>
        </button>
      </div>
    </div>

    <!-- ============ 来电弹窗 ============ -->
    <div v-if="showIncomingCall" class="apv-overlay">
      <div class="apv-inc-box">
        <div class="apv-inc-avatar" :style="getAvatarStyle(incomingCaller)">
          <template v-if="!avatarCache[incomingCaller]">{{ getAvatarLetter(incomingCaller) }}</template>
        </div>
        <div class="apv-inc-name">{{ incomingCaller }}</div>
        <div class="apv-inc-text">邀请你进行语音通话</div>
        <div class="apv-inc-btns">
          <button class="apv-inc-btn accept" @click="acceptIncomingCall"><i class="fas fa-phone"></i></button>
          <button class="apv-inc-btn reject" @click="rejectIncomingCall"><i class="fas fa-phone-slash"></i></button>
        </div>
      </div>
    </div>

    <!-- ============ 呼叫确认 ============ -->
    <div v-if="showCallConfirm" class="apv-overlay">
      <div class="apv-inc-box">
        <div class="apv-inc-avatar" :style="getAvatarStyle(selectedContact?.username)">
          <template v-if="selectedContact && !avatarCache[selectedContact.username]">{{ getAvatarLetter(selectedContact.username) }}</template>
        </div>
        <div class="apv-inc-name">{{ selectedContact?.username }}</div>
        <div class="apv-inc-text">确定要呼叫该用户吗？</div>
        <div class="apv-inc-btns">
          <button class="apv-inc-btn accept" @click="confirmCall"><i class="fas fa-phone"></i></button>
          <button class="apv-inc-btn reject" @click="cancelCall"><i class="fas fa-times"></i></button>
        </div>
      </div>
    </div>

    <!-- Toast -->
    <div class="apv-toast-container">
      <div
        v-for="toast in toasts"
        :key="toast.id"
        class="apv-toast"
        :class="'toast-' + toast.type"
        :ref="el => setToastRef(toast.id, el)"
      >
        <i :class="toastIcon(toast.type)"></i>
        <span>{{ toast.message }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
defineEmits(['close'])
import { ref, reactive, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { wsBaseUrl, avatarUrl } from '@/js/common/app-asset.js'
import { onForeground } from '@/js/common/lifecycle.js'

/* ---------- 常量（与 Web 完全一致） ---------- */
const MAX_RECONNECT_ATTEMPTS = 5
const RECONNECT_DELAY = 3000
const CALL_TIMEOUT = 40000
const BAR_COUNT = 50
const ICE_CANDIDATE_INTERVAL = 100
const HEARTBEAT_INTERVAL = 20000
const HEARTBEAT_TIMEOUT = 30000
const MAX_ICE_RESTART_ATTEMPTS = 3

const PREFERRED_CODECS = ['opus/48000/2', 'G722/8000/1', 'PCMU/8000/1', 'PCMA/8000/1']

const BITRATE_ADAPTATION_CONFIG = {
  minBitrate: 10000,
  maxBitrate: 510000,
  initialBitrate: 128000,
  adaptationInterval: 4000,
}

/* ---------- 状态（与 Web 一致） ---------- */
const audioBarEls = reactive(Array(BAR_COUNT).fill(null))
const barCount = BAR_COUNT

const contactSearch = ref('')
const allContacts = ref([])
const selectedContact = ref(null)
const currentContact = ref(null)
const isCallActive = ref(false)
const isMicMuted = ref(false)
const showNoMicWarning = ref(false)
const noMicWarningMessage = ref('')
const isRetryingMic = ref(false)
const callStatusText = ref('')
const callStatusStyle = ref({})
const callTimerText = ref('00:00')
const showIncomingCall = ref(false)
const showCallConfirm = ref(false)
const incomingCaller = ref('')
const avatarCache = reactive({})
const hasMicAccess = ref(false)
const isWsConnected = ref(false)
const toasts = ref([])
let toastIdCounter = 0

let socket = null
let peerConnection = null
let localStream = null
let audioContext = null
let analyser = null
let dataArray = null
let callStartTime = null
let timerInterval = null
let callTimeoutTimer = null
let reconnectAttempts = 0
let currentCallOffer = null
let animationId = null
let lastIceCandidateTime = 0
let pendingIceCandidates = []
let currentBitrate = BITRATE_ADAPTATION_CONFIG.initialBitrate
let bitrateAdaptationInterval = null
let networkQualityMonitorInterval = null
let lastNetworkQualityReport = { packetLoss: 0, jitter: 0, rtt: 0 }
let heartbeatInterval = null
let heartbeatTimeout = null
let lastHeartbeatTime = Date.now()
let iceRestartAttempts = 0
let toastRefs = {}

let ringAudioContext = null
let ringOscillator = null
let ringGainNode = null
let ringTimeoutId = null
let isRingingActive = false
let hasRemoteDescription = false

const filteredContacts = computed(() => {
  if (!contactSearch.value.trim()) return allContacts.value
  const term = contactSearch.value.trim().toLowerCase()
  return allContacts.value.filter(c => c.username.toLowerCase().includes(term))
})

function getAvatarLetter(username) {
  return (username || '?').charAt(0).toUpperCase()
}

function getAvatarStyle(username) {
  if (avatarCache[username]) {
    return { backgroundImage: `url(${avatarCache[username]})`, backgroundSize: 'cover', backgroundPosition: 'center' }
  }
  return {}
}

async function fetchAvatar(username) {
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const response = await api.get('/profile/by-username?username=' + encodeURIComponent(username))
    if (response.ok) {
      const profile = await response.json()
      avatarCache[username] = profile.avatar ? avatarUrl(profile.avatar) : null
      return avatarCache[username]
    }
  } catch (e) {
    console.error('获取头像失败:', e)
  }
  avatarCache[username] = null
  return null
}

function setToastRef(id, el) {
  if (el) toastRefs[id] = el
}

function toastIcon(type) {
  const icons = { success: 'fas fa-check-circle', error: 'fas fa-exclamation-circle', warning: 'fas fa-exclamation-triangle', info: 'fas fa-info-circle' }
  return icons[type] || 'fas fa-info-circle'
}

function showToast(message, type = 'info') {
  const id = ++toastIdCounter
  toasts.value.push({ id, message, type })
  setTimeout(() => {
    const el = toastRefs[id]
    if (el) {
      el.classList.add('toast-slide-out')
      el.addEventListener('animationend', () => {
        toasts.value = toasts.value.filter(t => t.id !== id)
        delete toastRefs[id]
      }, { once: true })
    } else {
      toasts.value = toasts.value.filter(t => t.id !== id)
    }
  }, 3000)
}

function initAudioBars() {
  audioBarEls.forEach((el, i) => {
    if (el) {
      el.style.height = '0%'
      el.style.opacity = '0.3'
    }
  })
}

function initAudioAnalyzer() {
  return navigator.mediaDevices.getUserMedia({
    audio: {
      echoCancellation: true,
      noiseSuppression: true,
      autoGainControl: false,
      channelCount: 1,
      sampleRate: 16000,
      latency: 0.01,
      googEchoCancellation: true,
      googAutoGainControl: false,
      googNoiseSuppression: true,
      googHighpassFilter: true,
    },
    video: false,
  }).then(stream => {
    hasMicAccess.value = true
    showNoMicWarning.value = false
    audioContext = new (window.AudioContext || window.webkitAudioContext)({ sampleRate: 16000, latencyHint: 'interactive' })
    analyser = audioContext.createAnalyser()
    analyser.fftSize = 128
    dataArray = new Uint8Array(analyser.frequencyBinCount)
    const source = audioContext.createMediaStreamSource(stream)
    localStream = stream
    const highPassFilter = audioContext.createBiquadFilter()
    highPassFilter.type = 'highpass'
    highPassFilter.frequency.value = 80
    const lowPassFilter = audioContext.createBiquadFilter()
    lowPassFilter.type = 'lowpass'
    lowPassFilter.frequency.value = 4000
    const compressor = audioContext.createDynamicsCompressor()
    compressor.threshold.value = -50
    compressor.knee.value = 40
    compressor.ratio.value = 12
    compressor.attack.value = 0.003
    compressor.release.value = 0.25
    source.connect(highPassFilter)
    highPassFilter.connect(lowPassFilter)
    lowPassFilter.connect(compressor)
    compressor.connect(analyser)
    initAudioBars()
    visualizeAudio()
    monitorAudioQuality()
    return true
  }).catch(async error => {
    console.error('初始化音频分析器失败:', error)
    hasMicAccess.value = false
    showNoMicWarning.value = true
    noMicWarningMessage.value = '请检查您的设备是否连接了麦克风，并确保已授予麦克风访问权限'
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
      hasMicAccess.value = true
      showNoMicWarning.value = false
      audioContext = new (window.AudioContext || window.webkitAudioContext)()
      analyser = audioContext.createAnalyser()
      analyser.fftSize = 256
      dataArray = new Uint8Array(analyser.frequencyBinCount)
      const mic = audioContext.createMediaStreamSource(stream)
      mic.connect(analyser)
      localStream = stream
      initAudioBars()
      visualizeAudio()
      return true
    } catch (fallbackError) {
      console.error('回退音频初始化失败:', fallbackError)
      return false
    }
  })
}

function visualizeAudio() {
  if (!analyser || !dataArray) return
  analyser.getByteFrequencyData(dataArray)
  for (let i = 0; i < audioBarEls.length; i++) {
    const el = audioBarEls[i]
    if (!el) continue
    const index = Math.floor(i * (dataArray.length / audioBarEls.length))
    const value = (dataArray[index] / 255) * 100
    el.style.height = value + '%'
    el.style.opacity = value > 5 ? '1' : '0.3'
  }
  animationId = requestAnimationFrame(visualizeAudio)
}

function stopAudioVisualization() {
  if (animationId) {
    cancelAnimationFrame(animationId)
    animationId = null
  }
  audioBarEls.forEach(el => {
    if (el) {
      el.style.height = '0%'
      el.style.opacity = '0.3'
    }
  })
}

function monitorAudioQuality() {
  if (!analyser || !dataArray) return
  const tempArray = new Uint8Array(analyser.frequencyBinCount)
  let silenceCount = 0
  let clippingCount = 0
  const intervalId = setInterval(() => {
    if (!isCallActive.value) { clearInterval(intervalId); return }
    analyser.getByteFrequencyData(tempArray)
    let sum = 0
    for (let i = 0; i < tempArray.length; i++) sum += tempArray[i]
    const avg = sum / tempArray.length
    if (avg < 5) {
      silenceCount++
      if (silenceCount > 5) { showToast('检测到麦克风静音', 'warning'); silenceCount = 0 }
    } else { silenceCount = 0 }
    let max = 0
    for (let i = 0; i < tempArray.length; i++) { if (tempArray[i] > max) max = tempArray[i] }
    if (max > 250) {
      clippingCount++
      if (clippingCount > 3) { showToast('检测到音频削波，请调整麦克风距离', 'warning'); clippingCount = 0 }
    } else { clippingCount = 0 }
  }, 1000)
}

function toggleMicrophone() {
  if (!localStream) return
  isMicMuted.value = !isMicMuted.value
  localStream.getAudioTracks().forEach(track => { track.enabled = !isMicMuted.value })
}

async function generateCertificate() {
  try {
    return await RTCPeerConnection.generateCertificate({ name: 'ECDSA', namedCurve: 'P-256', expires: 86400000 })
  } catch (error) {
    console.error('生成证书失败:', error)
    return undefined
  }
}

function enforceDtlsSrtp(sdp) {
  if (!sdp) return sdp
  let sdpLines = sdp.split('\r\n')
  if (sdpLines.length < 2 || !sdpLines[0].startsWith('v=')) return sdp
  sdpLines = sdpLines.filter(line => !line.startsWith('a=crypto:') && !line.includes('a=fingerprint:sha-1'))
  const hasFingerprint = sdpLines.some(line => line.startsWith('a=fingerprint:sha-256'))
  if (!hasFingerprint) {
    const mediaSectionIndex = sdpLines.findIndex(line => line.startsWith('m='))
    if (mediaSectionIndex !== -1) sdpLines.splice(mediaSectionIndex, 0, 'a=fingerprint:sha-256 CD:34:55:...')
  }
  if (sdpLines[sdpLines.length - 1] !== '') sdpLines.push('')
  return sdpLines.join('\r\n')
}

function validateSdp(sdp) {
  if (!sdp) return false
  const required = ['v=', 'o=', 's=', 't=', 'm=']
  const lines = sdp.split('\r\n')
  return required.every(r => lines.some(l => l.startsWith(r)))
}

async function setCodecPreferences() {
  if (!peerConnection) return
  try {
    const transceivers = peerConnection.getTransceivers()
    for (const transceiver of transceivers) {
      if (transceiver.sender.track && transceiver.sender.track.kind === 'audio') {
        const capabilities = RTCRtpSender.getCapabilities('audio')
        if (capabilities) {
          const sortedCodecs = capabilities.codecs.sort((a, b) => {
            const aIdx = PREFERRED_CODECS.findIndex(c => a.mimeType.toLowerCase().includes(c.split('/')[0].toLowerCase()))
            const bIdx = PREFERRED_CODECS.findIndex(c => b.mimeType.toLowerCase().includes(c.split('/')[0].toLowerCase()))
            return (aIdx === -1 ? Infinity : aIdx) - (bIdx === -1 ? Infinity : bIdx)
          })
          const filtered = sortedCodecs.filter(codec => {
            const name = codec.mimeType.split('/')[1].toLowerCase()
            return PREFERRED_CODECS.some(p => p.split('/')[0].toLowerCase() === name)
          })
          await transceiver.setCodecPreferences(filtered)
        }
      }
    }
  } catch (error) {
    console.error('设置编解码器偏好失败:', error)
  }
}

function setBitrate(bitrate) {
  if (!peerConnection) return
  peerConnection.getSenders().forEach(sender => {
    if (sender.track && sender.track.kind === 'audio') {
      const parameters = sender.getParameters()
      if (!parameters.encodings) parameters.encodings = [{}]
      parameters.encodings[0].maxBitrate = bitrate
      parameters.encodings[0].priority = 'high'
      parameters.degradationPreference = 'maintain-framerate'
      try { sender.setParameters(parameters) } catch (e) { console.error('设置比特率失败:', e) }
    }
  })
}

function startBitrateAdaptation() {
  bitrateAdaptationInterval = setInterval(() => {
    if (!peerConnection || !isCallActive.value) return
    const { packetLoss, jitter, rtt } = lastNetworkQualityReport
    let newBitrate = currentBitrate
    if (packetLoss > 0.1) newBitrate = Math.max(BITRATE_ADAPTATION_CONFIG.minBitrate, currentBitrate * 0.7)
    else if (packetLoss > 0.05) newBitrate = Math.max(BITRATE_ADAPTATION_CONFIG.minBitrate, currentBitrate * 0.85)
    else if (packetLoss < 0.02 && jitter < 30) newBitrate = Math.min(BITRATE_ADAPTATION_CONFIG.maxBitrate, currentBitrate * 1.1)
    newBitrate = Math.max(BITRATE_ADAPTATION_CONFIG.minBitrate, Math.min(BITRATE_ADAPTATION_CONFIG.maxBitrate, newBitrate))
    if (newBitrate !== currentBitrate) {
      setBitrate(newBitrate)
      currentBitrate = newBitrate
    }
  }, BITRATE_ADAPTATION_CONFIG.adaptationInterval)
}

function startNetworkQualityMonitoring() {
  networkQualityMonitorInterval = setInterval(async () => {
    if (!peerConnection || !isCallActive.value) return
    try {
      const stats = await peerConnection.getStats()
      let rtt = 0, packetLoss = 0, jitter = 0, packetsSent = 0, packetsReceived = 0
      stats.forEach(report => {
        if (report.type === 'candidate-pair' && report.nominated) rtt = report.currentRoundTripTime * 1000
        else if (report.type === 'outbound-rtp' && report.kind === 'audio') packetsSent = report.packetsSent
        else if (report.type === 'inbound-rtp' && report.kind === 'audio') { packetsReceived = report.packetsReceived; jitter = report.jitter * 1000 }
      })
      if (packetsSent > 0) packetLoss = (1 - (packetsReceived / packetsSent)) * 100
      lastNetworkQualityReport = { packetLoss, jitter, rtt }
      if (packetLoss > 0.1 || jitter > 50) showToast('网络状况不佳，正在优化通话质量...', 'warning')
    } catch (error) { console.error('获取网络统计信息失败:', error) }
  }, 2000)
}

function wsBaseUrlForVoice() {
  return wsBaseUrl()
}

function initWebSocket() {
  if (socket && socket.readyState === WebSocket.OPEN) socket.close()
  isWsConnected.value = false
  const wsUrl = wsBaseUrlForVoice() + '/wss/voice-chat?token=' + getAccessToken()
  socket = new WebSocket(wsUrl)
  socket.onopen = () => { reconnectAttempts = 0; isWsConnected.value = true; showToast('连接已建立', 'success') }
  socket.onerror = () => { showToast('连接服务器失败，正在重试...', 'error') }
  socket.onclose = () => {
    isWsConnected.value = false
    showToast('连接已断开', 'warning')
    if (reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
      const delay = RECONNECT_DELAY * Math.pow(2, reconnectAttempts)
      setTimeout(() => { reconnectAttempts++; initWebSocket() }, delay)
    } else {
      showToast('连接已断开，请刷新页面重试', 'error')
    }
  }
  socket.onmessage = (event) => {
    try {
      const message = JSON.parse(event.data)
      handleVoiceMessage(message)
    } catch (e) { console.error('解析语音消息失败:', e) }
  }
}

function initWebSocketAsync() {
  return new Promise((resolve) => {
    if (socket && socket.readyState === WebSocket.OPEN) { isWsConnected.value = true; resolve(); return }
    isWsConnected.value = false
    const wsUrl = wsBaseUrlForVoice() + '/wss/voice-chat?token=' + getAccessToken()
    socket = new WebSocket(wsUrl)
    socket.onopen = () => {
      reconnectAttempts = 0
      isWsConnected.value = true
      showToast('连接已建立', 'success')
      resolve()
    }
    socket.onerror = () => { showToast('连接服务器失败，正在重试...', 'error') }
    socket.onclose = () => {
      isWsConnected.value = false
      showToast('连接已断开', 'warning')
      if (reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
        const delay = RECONNECT_DELAY * Math.pow(2, reconnectAttempts)
        setTimeout(() => { reconnectAttempts++; initWebSocket() }, delay)
      } else {
        showToast('连接已断开，请刷新页面重试', 'error')
      }
    }
    socket.onmessage = (event) => {
      try {
        const message = JSON.parse(event.data)
        handleVoiceMessage(message)
      } catch (e) { console.error('解析语音消息失败:', e) }
    }
  })
}

function handleVoiceMessage(message) {
  switch (message.type) {
    case 'call_request': handleIncomingCall(message.from, message.data); break
    case 'call_response': handleCallResponse(message.from, message.data); break
    case 'call_rejected': handleCallRejected(message.from); break
    case 'ice_candidate': handleIceCandidate(message.from, message.data); break
    case 'end_call': handleEndCall(message.from); break
    case 'user_busy': handleUserBusy(message.from); break
    case 'no_response': handleNoResponse(message.from); break
    case 'call_timeout': handleCallTimeout(message.from); break
  }
}

function sendSocketMessage(message) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    try { socket.send(JSON.stringify(message)) } catch (error) { showToast('发送消息失败，正在尝试重新连接...', 'error'); initWebSocket() }
  } else { showToast('连接已断开，正在尝试重新连接...', 'error'); initWebSocket() }
}

function startHeartbeat() {
  stopHeartbeat()
  heartbeatInterval = setInterval(() => {
    if (socket && socket.readyState === WebSocket.OPEN) {
      sendSocketMessage({ type: 'keepalive' })
      lastHeartbeatTime = Date.now()
      clearTimeout(heartbeatTimeout)
      heartbeatTimeout = setTimeout(() => {
        if (Date.now() - lastHeartbeatTime > HEARTBEAT_TIMEOUT) socket.close()
      }, HEARTBEAT_TIMEOUT)
    }
  }, HEARTBEAT_INTERVAL)
}

function stopHeartbeat() {
  clearInterval(heartbeatInterval)
  clearTimeout(heartbeatTimeout)
  heartbeatInterval = null
  heartbeatTimeout = null
}

function startCallTimer() {
  callStartTime = new Date()
  timerInterval = setInterval(updateCallTimer, 1000)
  visualizeAudio()
}

function updateCallTimer() {
  const now = new Date()
  const duration = Math.floor((now - callStartTime) / 1000)
  const minutes = Math.floor(duration / 60).toString().padStart(2, '0')
  const seconds = (duration % 60).toString().padStart(2, '0')
  const prefix = callStatusText.value === '通话中' ? '通话时间: ' : '等待对方接受中: '
  callTimerText.value = prefix + minutes + ':' + seconds
}

function stopCallTimer() {
  clearInterval(timerInterval)
}

async function loadContacts() {
  try {
    const response = await api.post('/v1/contacts/list', {})
    if (!response.ok) throw new Error('网络响应不正常')
    const data = await response.json()
    allContacts.value = data || []
    allContacts.value.forEach(c => { if (c.username) fetchAvatar(c.username) })
  } catch (error) {
    console.error('加载联系人失败:', error)
    showToast('加载联系人失败', 'error')
  }
}

function showCallConfirmDialog(contact) {
  if (!hasMicAccess.value) { showToast('请先解决麦克风问题', 'error'); return }
  if (!isWsConnected.value) { showToast('正在连接服务器，请稍后再试', 'warning'); return }
  if (isCallActive.value) { showToast('请先结束当前通话', 'error'); return }
  if (!contact.online) { showToast('对方已离线，无法发起通话', 'warning'); return }
  selectedContact.value = contact
  showCallConfirm.value = true
}

function confirmCall() {
  showCallConfirm.value = false
  if (selectedContact.value) makeCall(selectedContact.value.username)
}

function cancelCall() {
  showCallConfirm.value = false
  selectedContact.value = null
}

function stopRingTone() {
  isRingingActive = false
  clearTimeout(ringTimeoutId)
  ringTimeoutId = null
  if (ringOscillator) {
    try { ringOscillator.stop() } catch (e) {}
    ringOscillator = null
  }
  if (ringGainNode) {
    try { ringGainNode.disconnect() } catch (e) {}
    ringGainNode = null
  }
  if (ringAudioContext && ringAudioContext.state !== 'closed') {
    ringAudioContext.close().catch(() => {})
    ringAudioContext = null
  }
}

function createRingAudioContext() {
  if (!ringAudioContext) {
    ringAudioContext = new (window.AudioContext || window.webkitAudioContext)()
  }
  if (ringAudioContext.state === 'suspended') {
    ringAudioContext.resume().catch(() => {})
  }
  return ringAudioContext
}

function startCallerRingbackTone() {
  try {
    stopRingTone()
    const ctx = createRingAudioContext()
    ringGainNode = ctx.createGain()
    ringGainNode.gain.value = 0
    ringGainNode.connect(ctx.destination)
    ringOscillator = ctx.createOscillator()
    ringOscillator.type = 'sine'
    ringOscillator.frequency.value = 440
    ringOscillator.connect(ringGainNode)
    ringOscillator.start()
    isRingingActive = true
    ringGainNode.gain.setValueAtTime(0.3, ctx.currentTime)
    ringGainNode.gain.setValueAtTime(0, ctx.currentTime + 1)
    function scheduleRingback() {
      if (!isRingingActive || !ringGainNode) return
      ringGainNode.gain.setValueAtTime(0.3, ringAudioContext.currentTime)
      ringGainNode.gain.setValueAtTime(0, ringAudioContext.currentTime + 1)
      ringTimeoutId = setTimeout(scheduleRingback, 4000)
    }
    ringTimeoutId = setTimeout(scheduleRingback, 4000)
  } catch (error) {
    console.error('启动回铃音失败:', error)
  }
}

function startReceiverRingTone() {
  try {
    stopRingTone()
    const ctx = createRingAudioContext()
    ringGainNode = ctx.createGain()
    ringGainNode.gain.value = 0
    ringGainNode.connect(ctx.destination)
    ringOscillator = ctx.createOscillator()
    ringOscillator.type = 'sine'
    ringOscillator.frequency.value = 440
    ringOscillator.connect(ringGainNode)
    ringOscillator.start()
    isRingingActive = true
    ringGainNode.gain.setValueAtTime(0.3, ctx.currentTime)
    ringGainNode.gain.setValueAtTime(0, ctx.currentTime + 0.4)
    ringGainNode.gain.setValueAtTime(0.3, ctx.currentTime + 0.6)
    ringGainNode.gain.setValueAtTime(0, ctx.currentTime + 1.0)
    function scheduleRing() {
      if (!isRingingActive || !ringGainNode) return
      ringGainNode.gain.setValueAtTime(0.3, ringAudioContext.currentTime)
      ringGainNode.gain.setValueAtTime(0, ringAudioContext.currentTime + 0.4)
      ringGainNode.gain.setValueAtTime(0.3, ringAudioContext.currentTime + 0.6)
      ringGainNode.gain.setValueAtTime(0, ringAudioContext.currentTime + 1.0)
      ringTimeoutId = setTimeout(scheduleRing, 2000)
    }
    ringTimeoutId = setTimeout(scheduleRing, 2000)
  } catch (error) {
    console.error('启动来电铃声失败:', error)
  }
}

async function makeCall(contactUsername) {
  if (!hasMicAccess.value) { showToast('麦克风不可用，无法拨打电话', 'error'); return }
  currentContact.value = contactUsername
  isCallActive.value = true
  callStatusText.value = '正在呼叫...'
  callStatusStyle.value = {}
  isMicMuted.value = false
  startCallTimer()
  startCallerRingbackTone()
  callTimeoutTimer = setTimeout(() => {
    if (callStatusText.value === '正在呼叫...') handleCallTimeout()
  }, CALL_TIMEOUT)
  try {
    await initWebRTC()
    const offer = await peerConnection.createOffer({ offerToReceiveAudio: true, offerToReceiveVideo: false, voiceActivityDetection: false })
    const modifiedSdp = enforceDtlsSrtp(offer.sdp)
    const modifiedOffer = new RTCSessionDescription({ type: offer.type, sdp: modifiedSdp })
    await peerConnection.setLocalDescription(modifiedOffer)
    sendSocketMessage({ type: 'call_request', target: currentContact.value, offer: peerConnection.localDescription })
  } catch (error) {
    console.error('开始通话失败:', error)
    clearTimeout(callTimeoutTimer)
    endCall()
    showToast('开始通话失败: ' + error.message, 'error')
  }
}

async function initWebRTC() {
  try {
    localStream = await navigator.mediaDevices.getUserMedia({
      audio: { echoCancellation: true, noiseSuppression: true, autoGainControl: false, googEchoCancellation: true, googNoiseSuppression: true, googAutoGainControl: false, channelCount: 1, sampleRate: 16000, latency: 0.01 },
      video: false,
    })
    const configuration = {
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
      certificates: [await generateCertificate()],
      sdpSemantics: 'unified-plan',
      iceCandidatePoolSize: 0,
    }
    peerConnection = new RTCPeerConnection(configuration)
    localStream.getTracks().forEach(track => peerConnection.addTrack(track, localStream))
    await setCodecPreferences()
    currentBitrate = BITRATE_ADAPTATION_CONFIG.initialBitrate
    setBitrate(currentBitrate)
    startBitrateAdaptation()
    startNetworkQualityMonitoring()
    peerConnection.onicecandidate = event => {
      if (event.candidate) {
        const now = Date.now()
        if (now - lastIceCandidateTime > ICE_CANDIDATE_INTERVAL) {
          lastIceCandidateTime = now
          sendSocketMessage({ type: 'ice_candidate', target: currentContact.value, candidate: event.candidate.toJSON() })
        }
      }
    }
    peerConnection.ontrack = event => {
      const audio = new Audio()
      audio.srcObject = event.streams[0]
      audio.play()
    }
    peerConnection.onconnectionstatechange = () => {
      if (peerConnection.connectionState === 'connected') iceRestartAttempts = 0
      else if (peerConnection.connectionState === 'failed' && !hasRemoteDescription) {
        return
      }
      else if (['disconnected', 'failed'].includes(peerConnection.connectionState)) {
        if (iceRestartAttempts < MAX_ICE_RESTART_ATTEMPTS) { iceRestartAttempts++; showToast('正在尝试恢复连接...', 'warning'); peerConnection.restartIce() }
        else endCall()
      }
    }
    peerConnection.ondtlsstatechange = () => {
      if (peerConnection.dtlsState === 'connected') showToast('安全连接已建立', 'success')
      else if (peerConnection.dtlsState === 'failed') { showToast('安全连接失败', 'error'); endCall() }
    }
  } catch (error) {
    console.error('初始化WebRTC失败:', error)
    try {
      localStream = await navigator.mediaDevices.getUserMedia({ audio: true })
      peerConnection = new RTCPeerConnection({
        iceServers: [
          { urls: 'stun:stun.l.google.com:19302' }, { urls: 'stun:stun1.l.google.com:19302' },
          { urls: 'stun:stun2.l.google.com:19302' }, { urls: 'stun:stun3.l.google.com:19302' }, { urls: 'stun:stun4.l.google.com:19302' },
        ],
      })
      localStream.getTracks().forEach(track => peerConnection.addTrack(track, localStream))
      peerConnection.onicecandidate = event => {
        if (event.candidate) {
          const now = Date.now()
          if (now - lastIceCandidateTime > ICE_CANDIDATE_INTERVAL) {
            lastIceCandidateTime = now
            sendSocketMessage({ type: 'ice_candidate', target: currentContact.value, candidate: event.candidate.toJSON() })
          }
        }
      }
      peerConnection.ontrack = event => { const audio = new Audio(); audio.srcObject = event.streams[0]; audio.play() }
      peerConnection.onconnectionstatechange = () => {
        if (peerConnection.connectionState === 'connected') iceRestartAttempts = 0
        else if (peerConnection.connectionState === 'failed' && !hasRemoteDescription) {
          return
        }
        else if (['disconnected', 'failed'].includes(peerConnection.connectionState)) {
          if (iceRestartAttempts < MAX_ICE_RESTART_ATTEMPTS) { iceRestartAttempts++; peerConnection.restartIce() }
          else endCall()
        }
      }
    } catch (fallbackError) {
      console.error('回退WebRTC初始化失败:', fallbackError)
      endCall()
      showToast('初始化通话失败', 'error')
    }
  }
}

function handleIncomingCall(caller, offer) {
  if (!hasMicAccess.value) { sendSocketMessage({ type: 'call_response', target: caller, accepted: false, reason: 'no_mic' }); return }
  if (isCallActive.value) { sendSocketMessage({ type: 'call_response', target: caller, accepted: false, reason: 'busy' }); return }
  currentContact.value = caller
  isCallActive.value = true
  currentCallOffer = offer
  incomingCaller.value = caller
  fetchAvatar(caller)
  showIncomingCall.value = true
  startReceiverRingTone()
  callTimeoutTimer = setTimeout(() => {
    if (showIncomingCall.value) handleCallTimeout(caller)
  }, CALL_TIMEOUT)
}

async function acceptIncomingCall() {
  stopRingTone()
  if (!currentContact.value || !currentCallOffer) { showIncomingCall.value = false; showToast('无效的通话请求', 'error'); return }
  showIncomingCall.value = false
  callStatusText.value = '通话中'
  callStatusStyle.value = {}
  isMicMuted.value = false
  try {
    await initWebRTC()
    if (!validateSdp(currentCallOffer.sdp)) throw new Error('Invalid remote SDP')
    const modifiedSdp = enforceDtlsSrtp(currentCallOffer.sdp)
    const modifiedOffer = new RTCSessionDescription({ type: currentCallOffer.type, sdp: modifiedSdp })
    await peerConnection.setRemoteDescription(modifiedOffer)
    hasRemoteDescription = true
    processPendingIceCandidates()
    const answer = await peerConnection.createAnswer({ voiceActivityDetection: false })
    if (answer.sdp) answer.sdp = enforceDtlsSrtp(answer.sdp)
    await peerConnection.setLocalDescription(answer)
    sendSocketMessage({ type: 'call_response', target: currentContact.value, accepted: true, answer: peerConnection.localDescription })
    callStartTime = new Date()
    startCallTimer()
    startHeartbeat()
  } catch (error) {
    console.error('接听来电失败:', error)
    endCall()
    showToast('接听来电失败', 'error')
  }
}

function rejectIncomingCall() {
  showIncomingCall.value = false
  sendSocketMessage({ type: 'call_response', target: currentContact.value, accepted: false })
  resetCallUI()
}

async function handleCallResponse(callee, answer) {
  stopRingTone()
  clearTimeout(callTimeoutTimer)
  if (peerConnection && peerConnection.signalingState !== 'closed') {
    try {
      if (answer.sdp) answer.sdp = enforceDtlsSrtp(answer.sdp)
      await peerConnection.setRemoteDescription(new RTCSessionDescription(answer))
      hasRemoteDescription = true
      processPendingIceCandidates()
      startHeartbeat()
      callStatusText.value = '通话中'
      callStartTime = new Date()
      startCallTimer()
    } catch (error) {
      console.error('设置远程描述失败:', error)
      endCall()
      showToast('建立通话失败', 'error')
    }
  }
}

function handleCallRejected() {
  clearTimeout(callTimeoutTimer)
  callStatusText.value = '对方已拒绝通话'
  setTimeout(() => resetCallUI(), 2000)
}

function handleUserBusy() {
  clearTimeout(callTimeoutTimer)
  callStatusText.value = '对方正在通话中'
  setTimeout(() => resetCallUI(), 2000)
}

function handleNoResponse() {
  clearTimeout(callTimeoutTimer)
  callStatusText.value = '对方无响应，请稍后再拨'
  setTimeout(() => resetCallUI(), 2000)
}

function handleCallTimeout(from) {
  isCallActive.value = false
  if (showIncomingCall.value) {
    showIncomingCall.value = false
    if (from && currentContact.value) sendSocketMessage({ type: 'no_response', target: currentContact.value })
    showToast('来电已超时自动取消', 'error')
    resetCallUI()
    return
  }
  if (callStatusText.value === '正在呼叫...') {
    callStatusText.value = '对方无响应，即将挂断...'
    callStatusStyle.value = { color: '#f56565', animation: 'blink 1s 3' }
    setTimeout(() => { resetCallUI(); showToast('呼叫超时已自动挂断', 'error') }, 2000)
    return
  }
  resetCallUI()
}

function handleIceCandidate(from, candidate) {
  if (!peerConnection || peerConnection.signalingState === 'closed') return
  if (!peerConnection.remoteDescription && !peerConnection.currentRemoteDescription) {
    if (pendingIceCandidates.length < 20) pendingIceCandidates.push(candidate)
    return
  }
  processPendingIceCandidates()
  peerConnection.addIceCandidate(new RTCIceCandidate(candidate)).catch(() => {})
}

function processPendingIceCandidates() {
  if (pendingIceCandidates.length === 0) return
  const candidates = pendingIceCandidates.splice(0)
  candidates.forEach(candidate => {
    if (peerConnection && peerConnection.signalingState !== 'closed') {
      peerConnection.addIceCandidate(new RTCIceCandidate(candidate)).catch(() => {})
    }
  })
}

function handleEndCall() {
  callStatusText.value = '通话已结束'
  stopCallTimer()
  setTimeout(() => resetCallUI(), 2000)
}

function endCall() {
  isCallActive.value = false
  if (currentContact.value) sendSocketMessage({ type: 'end_call', target: currentContact.value })
  resetCallUI()
}

function resetCallUI() {
  stopRingTone()
  hasRemoteDescription = false
  isCallActive.value = false
  clearTimeout(callTimeoutTimer)
  clearInterval(bitrateAdaptationInterval)
  clearInterval(networkQualityMonitorInterval)
  stopCallTimer()
  stopAudioVisualization()
  if (showIncomingCall.value) showIncomingCall.value = false
  if (showCallConfirm.value) showCallConfirm.value = false
  if (localStream) { localStream.getTracks().forEach(t => { t.stop(); t.enabled = false }); localStream = null }
  if (audioContext && audioContext.state !== 'closed') { audioContext.close().catch(() => {}); audioContext = null }
  analyser = null
  dataArray = null
  if (peerConnection) {
    peerConnection.onicecandidate = null
    peerConnection.ontrack = null
    peerConnection.onconnectionstatechange = null
    peerConnection.close()
    peerConnection = null
  }
  callStatusStyle.value = {}
  currentContact.value = null
  selectedContact.value = null
  currentCallOffer = null
  callTimerText.value = '00:00'
  stopHeartbeat()
  pendingIceCandidates = []
  iceRestartAttempts = 0
}

async function checkMicPermission() {
  try {
    const devices = await navigator.mediaDevices.enumerateDevices()
    const hasMic = devices.some(device => device.kind === 'audioinput')
    if (!hasMic) { showNoMicWarning.value = true; noMicWarningMessage.value = '未检测到麦克风设备'; return }
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    stream.getTracks().forEach(track => track.stop())
    hasMicAccess.value = true
    initAudioAnalyzer()
  } catch (error) {
    console.error('检查麦克风权限失败:', error)
    showNoMicWarning.value = true
    noMicWarningMessage.value = '麦克风访问被拒绝'
  }
}

async function retryMicAccess() {
  isRetryingMic.value = true
  const success = await initAudioAnalyzer()
  if (success) {
    showNoMicWarning.value = false
    showToast('麦克风已准备好', 'success')
  } else {
    showToast('麦克风初始化失败', 'error')
  }
  isRetryingMic.value = false
}

function reconnect() {
  if (socket) { try { socket.close() } catch (e) {} }
  reconnectAttempts = 0
  initWebSocket()
}

onMounted(async () => {
  initWebSocket()
  if (!isWsConnected.value) {
    socket.onopen = () => {
      reconnectAttempts = 0
      isWsConnected.value = true
      showToast('连接已建立', 'success')
      loadContacts()
      checkMicPermission()
    }
  } else {
    loadContacts()
    checkMicPermission()
  }
})

onForeground(() => {
  reconnect()
})

onBeforeUnmount(() => {
  stopAudioVisualization()
  resetCallUI()
  if (socket) socket.close()
})
</script>

<style scoped>
.app-voice {
  /* 作为侧边栏子页渲染在 AppMain 内容区（保留头部与底部导航） */
  position: absolute;
  inset: 0;
  bottom: calc(56px + env(safe-area-inset-bottom, 0px));
  z-index: 100;
  --primary: #2563eb;
  --primary-dark: #1d4ed8;
  --bg: #f0f4ff;
  --card: #fff;
  --text: #1e293b;
  --text-secondary: #64748b;
  --text-muted: #94a3b8;
  --online: #10b981;
  --offline: #94a3b8;
  --danger: #ef4444;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--bg);
  overflow: hidden;
}

.apv-header {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 10px 8px;
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
  color: #fff;
}
.apv-back {
  width: 36px; height: 36px; border: none; background: rgba(255,255,255,0.15);
  border-radius: 50%; color: #fff; font-size: 16px;
  display: flex; align-items: center; justify-content: center;
}
.apv-title { flex: 1; display: flex; flex-direction: column; }
.apv-title h1 { margin: 0; font-size: 16px; font-weight: 700; }
.apv-subtitle { font-size: 10px; color: rgba(255,255,255,0.75); }
.apv-badge { display: flex; align-items: center; gap: 4px; font-size: 11px; color: rgba(255,255,255,0.85); padding-right: 6px; }
.apv-badge i { font-size: 8px; color: #f59e0b; }
.apv-badge.on i { color: #4ade80; }

.apv-search-box {
  flex: 0 0 auto; position: relative; padding: 10px 12px; background: var(--card);
}
.apv-search-box i { position: absolute; left: 26px; top: 50%; transform: translateY(-50%); color: var(--text-muted); font-size: 13px; }
.apv-search-box input {
  width: 100%; padding: 9px 12px 9px 34px; border: none; outline: none;
  border-radius: 12px; background: var(--bg); color: var(--text); font-size: 14px; box-sizing: border-box;
}
.apv-search-box input::placeholder { color: var(--text-muted); }

.apv-contact-list { flex: 1; min-height: 0; overflow-y: auto; -webkit-overflow-scrolling: touch; padding: 6px 8px; }
.apv-empty { padding: 40px 20px; text-align: center; color: var(--text-muted); font-size: 14px; }
.apv-contact-item {
  display: flex; align-items: center; gap: 12px; padding: 11px 12px;
  background: var(--card); border-radius: 12px; margin-bottom: 6px;
}
.apv-contact-item.contact-offline { opacity: 0.55; }
.apv-contact-avatar {
  width: 42px; height: 42px; border-radius: 50%; flex-shrink: 0;
  background: linear-gradient(135deg, #2563eb, #10b981); color: #fff;
  display: flex; justify-content: center; align-items: center; font-weight: 600; font-size: 16px;
  background-size: cover; background-position: center;
}
.apv-contact-info { flex: 1; min-width: 0; }
.apv-contact-name { font-weight: 600; color: var(--text); font-size: 14px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.apv-contact-status { font-size: 12px; color: var(--text-muted); display: flex; align-items: center; margin-top: 2px; }
.apv-contact-status.online { color: var(--online); }
.status-dot { display: inline-block; width: 8px; height: 8px; border-radius: 50%; margin-right: 5px; background-color: var(--offline); }
.apv-contact-status.online .status-dot { background-color: var(--online); }
.apv-call-icon { font-size: 16px; color: var(--text-muted); }
.apv-call-icon.on { color: var(--primary); }

.apv-no-mic {
  flex: 1; display: flex; flex-direction: column; align-items: center; justify-content: center;
  padding: 24px; text-align: center; background: #fff5f5; border: 1px solid #fed7d7; margin: 12px;
  border-radius: 12px;
}
.apv-no-mic i { font-size: 2.4rem; color: var(--danger); margin-bottom: 12px; }
.apv-no-mic h3 { color: var(--text); margin-bottom: 8px; }
.apv-no-mic p { color: var(--text-secondary); margin-bottom: 14px; font-size: 13px; }
.apv-retry-btn {
  background: linear-gradient(135deg, var(--primary), var(--primary-dark)); color: #fff;
  border: none; padding: 10px 24px; border-radius: 10px; font-size: 14px; font-weight: 600;
}

/* === 全屏通话层 === */
.apv-call-layer {
  position: fixed; inset: 0; z-index: 1500; background: linear-gradient(160deg, #1e40af, #0f2a6b);
  display: flex; flex-direction: column; align-items: center; justify-content: center; padding: 24px;
}
.apv-caller-info { text-align: center; margin-bottom: 24px; }
.apv-caller-avatar {
  width: 96px; height: 96px; border-radius: 50%; margin: 0 auto 16px;
  background: linear-gradient(135deg, #2563eb, #10b981); color: #fff;
  display: flex; justify-content: center; align-items: center; font-size: 2.4rem; font-weight: 700;
  background-size: cover; background-position: center;
  box-shadow: 0 8px 30px rgba(0,0,0,0.35);
}
.apv-caller-name { color: #fff; font-size: 1.6rem; font-weight: 700; margin-bottom: 6px; }
.apv-call-status { color: rgba(255,255,255,0.8); font-size: 1rem; margin-bottom: 8px; }
.apv-call-timer { color: #fff; font-size: 1.4rem; font-weight: 700; }

.apv-visualizer {
  width: 100%; height: 140px; background: rgba(255,255,255,0.08); border-radius: 16px;
  overflow: hidden; position: relative; margin-bottom: 20px;
}
.apv-bars { position: absolute; inset: 0; display: flex; align-items: flex-end; justify-content: space-around; padding: 0 8px; }
.apv-bar {
  width: 6px; background: linear-gradient(to top, #60a5fa, #4ade80); border-radius: 3px 3px 0 0;
  transition: height 0.1s ease; margin: 0 1px;
}

.apv-mic-status { display: flex; align-items: center; color: rgba(255,255,255,0.85); font-size: 13px; margin-bottom: 20px; }
.apv-mic-status i { margin-right: 8px; }

.apv-call-controls { display: flex; gap: 24px; }
.apv-btn {
  width: 64px; height: 64px; border-radius: 50%; border: none; color: #fff; font-size: 1.5rem;
  display: flex; justify-content: center; align-items: center; box-shadow: 0 6px 20px rgba(0,0,0,0.3);
}
.apv-btn.mic-toggle { background: linear-gradient(135deg, #4299e1, #3182ce); }
.apv-btn.end-call { background: linear-gradient(135deg, #ef4444, #dc2626); }

/* === 弹窗层 === */
.apv-overlay {
  position: fixed; inset: 0; z-index: 1600; background: rgba(15,23,42,0.7);
  backdrop-filter: blur(4px); display: flex; align-items: center; justify-content: center;
}
.apv-inc-box {
  background: #fff; padding: 28px; border-radius: 18px; text-align: center;
  width: 86%; max-width: 360px; box-shadow: 0 25px 50px rgba(0,0,0,0.15);
}
.apv-inc-avatar {
  width: 84px; height: 84px; border-radius: 50%; margin: 0 auto 14px;
  background: linear-gradient(135deg, #2563eb, #10b981); color: #fff;
  display: flex; justify-content: center; align-items: center; font-size: 2rem; font-weight: 600;
  background-size: cover; background-position: center;
}
.apv-inc-name { font-size: 1.4rem; color: #1e293b; font-weight: 600; margin-bottom: 6px; }
.apv-inc-text { color: #64748b; font-size: 14px; margin-bottom: 24px; }
.apv-inc-btns { display: flex; justify-content: center; gap: 28px; }
.apv-inc-btn {
  width: 62px; height: 62px; border-radius: 50%; border: none; color: #fff; font-size: 1.5rem;
  box-shadow: 0 6px 18px rgba(0,0,0,0.2);
}
.apv-inc-btn.accept { background: linear-gradient(135deg, #10b981, #059669); }
.apv-inc-btn.reject { background: linear-gradient(135deg, #ef4444, #dc2626); }

/* === toast === */
.apv-toast-container { position: fixed; top: 56px; left: 0; right: 0; display: flex; flex-direction: column; align-items: center; gap: 8px; z-index: 5000; pointer-events: none; }
.apv-toast {
  padding: 11px 18px; border-radius: 12px; color: #fff; font-size: 13px; font-weight: 500;
  box-shadow: 0 4px 16px rgba(0,0,0,0.18); display: flex; align-items: center; max-width: 88%;
  transform: translateY(-10px); opacity: 0; animation: apvToastIn 0.3s ease-out forwards;
}
.apv-toast i { margin-right: 8px; }
.toast-success { background: linear-gradient(135deg, #10b981, #059669); }
.toast-error { background: linear-gradient(135deg, #ef4444, #dc2626); }
.toast-warning { background: linear-gradient(135deg, #ed8936, #dd6b20); }
.toast-info { background: linear-gradient(135deg, #4299e1, #3182ce); }
.toast-slide-out { animation: apvToastOut 0.3s ease-in forwards; }
@keyframes apvToastIn { to { transform: translateY(0); opacity: 1; } }
@keyframes apvToastOut { from { transform: translateY(0); opacity: 1; } to { transform: translateY(-14px); opacity: 0; } }

@keyframes wave {
  0% { transform: translateY(0); }
  50% { transform: translateY(-5px); }
  100% { transform: translateY(0); }
}
.wave { animation: wave 1.5s ease-in-out infinite; }
.wave-delay-1 { animation-delay: 0.1s; }
.wave-delay-2 { animation-delay: 0.2s; }
.wave-delay-3 { animation-delay: 0.3s; }
.wave-delay-4 { animation-delay: 0.4s; }
.wave-delay-5 { animation-delay: 0.5s; }

@keyframes blink {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.5; }
}
</style>