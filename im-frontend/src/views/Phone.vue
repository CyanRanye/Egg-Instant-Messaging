<template>
  <div class="voice-call-page">
    <!-- 顶部导航 -->
    <div class="vc-header">
      <div class="header-left">
        <div class="logo-icon">
          <i class="fas fa-phone-alt"></i>
        </div>
        <div class="header-title">
          <h1>语音通话</h1>
          <span class="header-subtitle">高品质实时语音通话服务</span>
        </div>
      </div>
    </div>

    <div class="vc-container">
      <!-- 侧边栏 -->
      <div class="vc-sidebar">
        <div class="search-box">
          <i class="fas fa-search"></i>
          <input
            type="text"
            v-model="contactSearch"
            placeholder="搜索联系人..."
          >
        </div>
        <div class="contact-list">
          <div v-if="filteredContacts.length === 0" class="no-contacts">
            {{ contactSearch ? '未找到匹配的联系人' : '暂无联系人' }}
          </div>
          <div
            v-for="contact in filteredContacts"
            :key="contact.username"
            class="contact-item"
            :class="{
              active: selectedContact?.username === contact.username,
              'contact-offline': !contact.online
            }"
            @click="showCallConfirmDialog(contact)"
          >
            <div
              class="contact-avatar"
              :style="getAvatarStyle(contact.username)"
            >
              <template v-if="!avatarCache[contact.username]">
                {{ getAvatarLetter(contact.username) }}
              </template>
            </div>
            <div class="contact-info">
              <div class="contact-name">{{ contact.username }}</div>
              <div class="contact-status" :class="contact.online ? 'online' : 'offline'">
                <span class="status-dot"></span>{{ contact.online ? '在线' : '离线' }}
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- 主内容区 -->
      <div class="vc-main">
        <!-- 欢迎界面 -->
        <div v-if="!isCallActive && !showNoMicWarning" class="welcome-screen">
          <h2>欢迎使用语音通话</h2>
          <p>高品质的实时语音通话服务，让沟通更简单、更高效。</p>
          <p>从左侧选择联系人开始通话，或查看以下功能特点：</p>

          <div class="features">
            <div class="feature-card">
              <i class="fas fa-microphone"></i>
              <h3>专业级音质</h3>
              <p>16kHz采样率 + Opus编解码<br>
                <span class="tech-tag">动态压缩</span>
                <span class="tech-tag">双滤波器降噪</span>
              </p>
            </div>
            <div class="feature-card">
              <i class="fas fa-wave-square"></i>
              <h3>智能音频优化</h3>
              <p>实时检测<span class="highlight">静音/削波</span><br>
                自动<span class="highlight">回声消除</span>和<span class="highlight">噪声抑制</span>
              </p>
            </div>
            <div class="feature-card">
              <i class="fas fa-bolt"></i>
              <h3>动态调整</h3>
              <p>实时根据网络调整码率<br>
                <span class="tech-tag">比特率自适应</span>
                <span class="tech-tag">ICE优化</span>
              </p>
            </div>
          </div>
        </div>

        <!-- 麦克风警告 -->
        <div v-if="showNoMicWarning" class="no-mic-warning">
          <i class="fas fa-microphone-slash"></i>
          <h3>麦克风初始化失败</h3>
          <p>{{ noMicWarningMessage }}</p>
          <p>您需要解决此问题后才能使用语音通话功能</p>
          <button class="retry-btn" @click="retryMicAccess">
            <i :class="isRetryingMic ? 'fas fa-spinner fa-spin' : 'fas fa-redo'"></i>
            {{ isRetryingMic ? '检查中...' : '重试' }}
          </button>
        </div>

        <!-- 通话中界面 -->
        <div v-if="isCallActive" class="call-in-progress">
          <div class="call-info">
            <div class="call-status" :style="callStatusStyle">{{ callStatusText }}</div>
            <div class="call-status-hint">拨打、通话过程中请不要切换此页面</div>
            <div class="call-timer">{{ callTimerText }}</div>
          </div>

          <div class="audio-visualizer">
            <div class="audio-bars" ref="audioBarsRef">
              <div
                v-for="i in barCount"
                :key="i"
                class="audio-bar"
                :class="`wave wave-delay-${i % 5}`"
                :ref="el => { if (el) audioBarEls[i - 1] = el }"
              ></div>
            </div>
          </div>

          <div class="mic-status">
            <i :class="isMicMuted ? 'fas fa-microphone-slash' : 'fas fa-microphone'"></i>
            <span>麦克风: {{ isMicMuted ? '关闭' : '开启' }}</span>
          </div>

          <div class="call-controls">
            <button class="call-btn mic-toggle ripple" @click="toggleMicrophone">
              <i :class="isMicMuted ? 'fas fa-microphone-slash' : 'fas fa-microphone'"></i>
            </button>
            <button class="call-btn end-call ripple" @click="endCall">
              <i class="fas fa-phone-slash"></i>
            </button>
          </div>
        </div>
      </div>
    </div>

    <!-- 来电弹窗 -->
    <teleport to="body">
      <div v-if="showIncomingCall" class="incoming-call-overlay" :class="{ show: showIncomingCall }">
        <div class="incoming-call-box">
          <div
            class="incoming-call-avatar"
            :style="getAvatarStyle(incomingCaller)"
          >
            <template v-if="!avatarCache[incomingCaller]">
              {{ getAvatarLetter(incomingCaller) }}
            </template>
          </div>
          <div class="incoming-call-name">{{ incomingCaller }}</div>
          <div class="incoming-call-btns">
            <button class="incoming-call-btn accept ripple" @click="acceptIncomingCall">
              <i class="fas fa-phone"></i>
            </button>
            <button class="incoming-call-btn reject ripple" @click="rejectIncomingCall">
              <i class="fas fa-phone-slash"></i>
            </button>
          </div>
        </div>
      </div>

      <!-- 呼叫确认弹窗 -->
      <div v-if="showCallConfirm" class="incoming-call-overlay" :class="{ show: showCallConfirm }">
        <div class="incoming-call-box">
          <div
            class="incoming-call-avatar"
            :style="getAvatarStyle(selectedContact?.username)"
          >
            <template v-if="selectedContact && !avatarCache[selectedContact.username]">
              {{ getAvatarLetter(selectedContact.username) }}
            </template>
          </div>
          <div class="incoming-call-name">{{ selectedContact?.username }}</div>
          <div style="margin-bottom:20px;color:#4a5568;">确定要呼叫该用户吗？</div>
          <div class="incoming-call-btns" style="margin-top:20px">
            <button class="incoming-call-btn accept ripple" @click="confirmCall">
              <i class="fas fa-phone"></i>
            </button>
            <button class="incoming-call-btn reject ripple" @click="cancelCall">
              <i class="fas fa-times"></i>
            </button>
          </div>
        </div>
      </div>
    </teleport>

    <!-- Toast 通知容器 -->
    <div class="toast-container">
      <div
        v-for="toast in toasts"
        :key="toast.id"
        class="toast"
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
import { ref, reactive, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'

const WS_BASE_URL = 'wss://'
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

const audioBarsRef = ref(null)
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

function getAccessToken() {
    return _getAccessToken() || ''
}

function getCurrentUsername() {
  try {
    const payload = getAccessToken().split('.')[1]
    const decoded = JSON.parse(atob(payload))
    return decoded.sub || '匿名用户'
  } catch (e) {
    return '匿名用户'
  }
}

function getAvatarLetter(username) {
  return (username || '?').charAt(0).toUpperCase()
}

function getAvatarStyle(username) {
  if (avatarCache[username]) {
    return {
      backgroundImage: `url(${avatarCache[username]})`,
      backgroundSize: 'cover',
      backgroundPosition: 'center',
    }
  }
  return {}
}

async function fetchAvatar(username) {
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const response = await api.get('/profile/by-username?username=' + encodeURIComponent(username))
    if (response.ok) {
      const profile = await response.json()
      const url = profile.avatar ? '/uploads/' + profile.avatar : null
      avatarCache[username] = url
      return url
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

function initWebSocket() {
  if (socket && socket.readyState === WebSocket.OPEN) socket.close()
  isWsConnected.value = false
  const wsUrl = WS_BASE_URL + window.location.hostname + ':8443/wss/voice-chat?token=' + getAccessToken()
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
    const wsUrl = WS_BASE_URL + window.location.hostname + ':8443/wss/voice-chat?token=' + getAccessToken()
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

onBeforeUnmount(() => {
  stopAudioVisualization()
  resetCallUI()
  if (socket) socket.close()
})
</script>

<style scoped>
.voice-call-page {
  --primary-color: #2563eb;
  --primary-dark: #1d4ed8;
  --primary-light: rgba(37, 99, 235, 0.08);
  --primary-glow: rgba(37, 99, 235, 0.15);
  --accent-color: #10b981;
  --accent-light: rgba(16, 185, 129, 0.1);
  --accent-dark: #059669;
  --bg-color: #f0f4ff;
  --card-bg: #ffffff;
  --text-primary: #1e293b;
  --text-secondary: #64748b;
  --text-muted: #94a3b8;
  --border-color: #e2e8f0;
  --online-color: #10b981;
  --offline-color: #94a3b8;
  --danger-color: #ef4444;
  --danger-light: rgba(239, 68, 68, 0.1);
  --danger-dark: #dc2626;
  --success-color: #10b981;
  --warning-color: #f59e0b;
  --shadow-sm: 0 1px 2px rgba(0, 0, 0, 0.05);
  --shadow-md: 0 4px 6px -1px rgba(0, 0, 0, 0.07), 0 2px 4px -2px rgba(0, 0, 0, 0.05);
  --shadow-lg: 0 10px 15px -3px rgba(0, 0, 0, 0.08), 0 4px 6px -4px rgba(0, 0, 0, 0.04);
  --transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--bg-color);
  overflow: hidden;
}

.vc-header {
  background: linear-gradient(135deg, #2563eb 0%, #1d4ed8 50%, #1e40af 100%);
  padding: 14px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  box-shadow: 0 4px 20px rgba(37, 99, 235, 0.3);
  z-index: 10;
  flex-shrink: 0;
}

.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.logo-icon {
  width: 38px;
  height: 38px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.2);
  backdrop-filter: blur(10px);
  display: flex;
  align-items: center;
  justify-content: center;
  color: white;
  font-size: 18px;
  border: 1px solid rgba(255, 255, 255, 0.25);
}

.header-title {
  display: flex;
  flex-direction: column;
}

.header-title h1 {
  margin: 0;
  font-size: 17px;
  font-weight: 700;
  color: #ffffff;
  letter-spacing: 0.5px;
}

.header-subtitle {
  font-size: 11px;
  color: rgba(255, 255, 255, 0.75);
  margin-top: 2px;
}

.vc-container {
  flex: 1;
  display: flex;
  overflow: hidden;
}

.vc-sidebar {
  width: 280px;
  background: var(--card-bg);
  border-right: 1px solid var(--border-color);
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  box-shadow: var(--shadow-sm);
}

.search-box {
  position: relative;
  padding: 12px 16px;
  background: var(--card-bg);
  position: sticky;
  top: 0;
  z-index: 5;
}

.search-box i {
  position: absolute;
  left: 28px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--text-muted);
  font-size: 14px;
}

.search-box input {
  width: 100%;
  padding: 10px 12px 10px 36px;
  border-radius: 8px;
  border: 1px solid var(--border-color);
  background: var(--bg-color);
  color: var(--text-primary);
  font-size: 14px;
  outline: none;
  transition: var(--transition);
  box-sizing: border-box;
}

.search-box input:focus {
  border-color: var(--primary-color);
  box-shadow: 0 0 0 3px var(--primary-glow);
  background: var(--card-bg);
}

.search-box input::placeholder {
  color: var(--text-muted);
}

.contact-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
}

.no-contacts {
  padding: 40px 20px;
  text-align: center;
  color: var(--text-muted);
  font-size: 14px;
}

.contact-item {
  display: flex;
  align-items: center;
  padding: 12px;
  cursor: pointer;
  border-radius: 8px;
  margin-bottom: 2px;
  transition: var(--transition);
  gap: 12px;
  position: relative;
}

.contact-item:hover {
  background: var(--primary-light);
  transform: translateX(3px);
}

.contact-item.active {
  background: var(--primary-light);
}

.contact-item.contact-offline {
  opacity: 0.55;
  cursor: not-allowed;
}

.contact-item.contact-offline:hover {
  background: transparent;
  transform: none;
}

.contact-item.contact-offline:hover::after {
  transform: translateX(-10px);
}

.contact-item.contact-offline:hover .contact-avatar {
  transform: none;
}

.contact-item::after {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 3px;
  height: 100%;
  background: linear-gradient(to bottom, var(--primary-color), var(--primary-dark));
  transform: translateX(-10px);
  transition: var(--transition);
  border-radius: 0 3px 3px 0;
}

.contact-item:hover::after {
  transform: translateX(0);
}

.contact-avatar {
  width: 42px;
  height: 42px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--primary-color), var(--accent-color));
  color: #fff;
  display: flex;
  justify-content: center;
  align-items: center;
  font-weight: 600;
  font-size: 16px;
  background-size: cover;
  background-position: center;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.2);
  flex-shrink: 0;
  transition: var(--transition);
}

.contact-item:hover .contact-avatar {
  transform: scale(1.05);
}

.contact-info {
  flex: 1;
  overflow: hidden;
}

.contact-name {
  font-weight: 600;
  color: var(--text-primary);
  margin-bottom: 2px;
  font-size: 14px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.contact-status {
  font-size: 12px;
  color: var(--text-muted);
  display: flex;
  align-items: center;
}

.contact-status.online {
  color: var(--online-color);
}

.status-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  margin-right: 5px;
  background-color: var(--offline-color);
}

.contact-status.online .status-dot {
  background-color: var(--online-color);
}

.vc-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: var(--card-bg);
  overflow: hidden;
}

.welcome-screen {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  text-align: center;
  overflow-y: auto;
}

.welcome-screen h2 {
  font-size: 1.8rem;
  color: var(--text-primary);
  margin-bottom: 20px;
  font-weight: 600;
}

.welcome-screen p {
  font-size: 1rem;
  color: var(--text-secondary);
  line-height: 1.6;
  margin-bottom: 15px;
}

.features {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 20px;
  margin-top: 30px;
  max-width: 700px;
  width: 100%;
}

.feature-card {
  background: linear-gradient(135deg, #f8f9fa 0%, #e9ecef 100%);
  border-radius: 12px;
  padding: 25px;
  box-shadow: var(--shadow-sm);
  transition: var(--transition);
  border: 1px solid var(--border-color);
}

.feature-card:hover {
  transform: translateY(-5px);
  box-shadow: var(--shadow-md);
}

.feature-card i {
  font-size: 2.2rem;
  color: var(--primary-color);
  margin-bottom: 15px;
}

.feature-card h3 {
  font-size: 1rem;
  color: var(--text-primary);
  margin-bottom: 8px;
}

.feature-card p {
  font-size: 0.85rem;
  color: var(--text-secondary);
  line-height: 1.5;
}

.tech-tag {
  display: inline-block;
  background: var(--primary-light);
  color: var(--primary-color);
  padding: 3px 8px;
  border-radius: 4px;
  font-size: 0.8em;
  margin: 2px;
}

.highlight {
  color: #d63384;
  font-weight: 600;
}

.no-mic-warning {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  text-align: center;
  background: #fff5f5;
  border: 1px solid #fed7d7;
  margin: 20px;
  border-radius: 12px;
}

.no-mic-warning i {
  font-size: 2.5rem;
  color: var(--danger-color);
  margin-bottom: 15px;
}

.no-mic-warning h3 {
  color: var(--text-primary);
  margin-bottom: 10px;
  font-size: 1.1rem;
}

.no-mic-warning p {
  color: var(--text-secondary);
  margin-bottom: 15px;
  font-size: 0.9rem;
}

.retry-btn {
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  color: #fff;
  border: none;
  padding: 10px 24px;
  border-radius: 8px;
  cursor: pointer;
  font-size: 14px;
  font-weight: 600;
  transition: var(--transition);
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.3);
}

.retry-btn:hover {
  transform: translateY(-2px);
  box-shadow: 0 6px 20px rgba(37, 99, 235, 0.4);
}

.call-in-progress {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
}

.call-info {
  text-align: center;
  margin-bottom: 30px;
}

.call-status {
  font-size: 1.2rem;
  color: var(--text-secondary);
  font-weight: 500;
  margin-bottom: 8px;
}

.call-status-hint {
  font-size: 0.8rem;
  color: var(--text-muted);
  margin-bottom: 15px;
}

.call-timer {
  font-size: 1.5rem;
  font-weight: 700;
  color: var(--text-primary);
  margin-bottom: 20px;
}

.audio-visualizer {
  width: 100%;
  max-width: 500px;
  height: 200px;
  background: var(--bg-color);
  border-radius: 12px;
  overflow: hidden;
  position: relative;
  margin-bottom: 30px;
  box-shadow: var(--shadow-sm);
  border: 1px solid var(--border-color);
}

.audio-visualizer::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: linear-gradient(to bottom, rgba(255, 255, 255, 0.8), rgba(255, 255, 255, 0.2));
  z-index: 1;
  pointer-events: none;
}

.audio-bars {
  position: absolute;
  bottom: 0;
  left: 0;
  right: 0;
  height: 100%;
  display: flex;
  align-items: flex-end;
  justify-content: space-around;
  padding: 0 10px;
}

.audio-bar {
  width: 8px;
  background: linear-gradient(to top, var(--primary-color), var(--accent-color));
  border-radius: 4px 4px 0 0;
  transition: height 0.1s ease;
  margin: 0 2px;
}

.mic-status {
  display: flex;
  align-items: center;
  justify-content: center;
  margin-top: 20px;
  font-size: 0.9rem;
  color: var(--text-secondary);
  margin-bottom: 20px;
}

.mic-status i {
  margin-right: 8px;
}

.call-controls {
  display: flex;
  justify-content: center;
  gap: 20px;
}

.call-btn {
  width: 60px;
  height: 60px;
  border-radius: 50%;
  border: none;
  color: #fff;
  font-size: 1.5rem;
  cursor: pointer;
  display: flex;
  justify-content: center;
  align-items: center;
  transition: var(--transition);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
}

.call-btn:hover {
  transform: scale(1.05);
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.2);
}

.call-btn.mic-toggle {
  background: linear-gradient(135deg, #4299e1, #3182ce);
}

.call-btn.end-call {
  background: linear-gradient(135deg, #ef4444, #dc2626);
}

.incoming-call-overlay {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(15, 23, 42, 0.7);
  backdrop-filter: blur(4px);
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  z-index: 1000;
  opacity: 0;
  visibility: hidden;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
}

.incoming-call-overlay.show {
  opacity: 1;
  visibility: visible;
}

.incoming-call-box {
  background: #ffffff;
  padding: 30px;
  border-radius: 16px;
  text-align: center;
  max-width: 400px;
  width: 90%;
  transform: translateY(20px);
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  box-shadow: 0 25px 50px rgba(0, 0, 0, 0.15);
}

.incoming-call-overlay.show .incoming-call-box {
  transform: translateY(0);
}

.incoming-call-avatar {
  width: 80px;
  height: 80px;
  border-radius: 50%;
  background: linear-gradient(135deg, #2563eb, #10b981);
  color: #fff;
  display: flex;
  justify-content: center;
  align-items: center;
  margin: 0 auto 20px;
  font-size: 2rem;
  background-size: cover;
  background-position: center;
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.3);
}

.incoming-call-name {
  font-size: 1.5rem;
  margin-bottom: 20px;
  color: #1e293b;
  font-weight: 600;
}

.incoming-call-btns {
  display: flex;
  justify-content: center;
  gap: 20px;
}

.incoming-call-btn {
  width: 60px;
  height: 60px;
  border-radius: 50%;
  border: none;
  color: #fff;
  font-size: 1.5rem;
  cursor: pointer;
  display: flex;
  justify-content: center;
  align-items: center;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
}

.incoming-call-btn:hover {
  transform: scale(1.05);
}

.incoming-call-btn.accept {
  background: linear-gradient(135deg, #10b981, #059669);
}

.incoming-call-btn.reject {
  background: linear-gradient(135deg, #ef4444, #dc2626);
}

.toast-container {
  position: fixed;
  bottom: 30px;
  left: 0;
  right: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  z-index: 9999;
  pointer-events: none;
  gap: 10px;
}

.toast {
  padding: 14px 24px;
  border-radius: 12px;
  color: white;
  font-size: 14px;
  font-weight: 500;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.15);
  display: flex;
  align-items: center;
  max-width: 90%;
  width: fit-content;
  transform: translateY(20px);
  opacity: 0;
  animation: toastSlideIn 0.3s ease-out forwards;
  backdrop-filter: blur(10px);
  border: 1px solid rgba(255, 255, 255, 0.1);
}

.toast i {
  margin-right: 10px;
  font-size: 16px;
}

.toast-success {
  background: linear-gradient(135deg, var(--success-color), var(--accent-dark));
}

.toast-error {
  background: linear-gradient(135deg, var(--danger-color), var(--danger-dark));
}

.toast-warning {
  background: linear-gradient(135deg, #ed8936, #dd6b20);
}

.toast-info {
  background: linear-gradient(135deg, #4299e1, #3182ce);
}

.toast-slide-out {
  animation: toastSlideOut 0.3s ease-in forwards;
}

@keyframes toastSlideIn {
  to { transform: translateY(0); opacity: 1; }
}

@keyframes toastSlideOut {
  from { transform: translateY(0); opacity: 1; }
  to { transform: translateY(-20px); opacity: 0; }
}

@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes pulse {
  0%, 100% { transform: scale(1); }
  50% { transform: scale(1.05); }
}

@keyframes wave {
  0% { transform: translateY(0); }
  50% { transform: translateY(-5px); }
  100% { transform: translateY(0); }
}

@keyframes blink {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.5; }
}

.wave {
  animation: wave 1.5s ease-in-out infinite;
}

.wave-delay-1 { animation-delay: 0.1s; }
.wave-delay-2 { animation-delay: 0.2s; }
.wave-delay-3 { animation-delay: 0.3s; }
.wave-delay-4 { animation-delay: 0.4s; }
.wave-delay-5 { animation-delay: 0.5s; }

.ripple {
  position: relative;
  overflow: hidden;
}
</style>