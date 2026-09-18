<template>
  <div class="host-page">
    <div class="header">
      <h1>{{ roomTitle }}</h1>
    </div>

    <div v-if="!isStreaming" class="start-stream-container">
      <div class="btn-container">
        <button class="start-stream-btn pulse" @click="startStream" :disabled="micCheckFailed">
          <i class="fas fa-broadcast-tower"></i> 开始直播
        </button>
        <button class="start-stream-btn pulse" @click="$emit('back')">
          <i class="fas fa-arrow-left"></i> 返回直播首页
        </button>
      </div>
      <div class="stream-settings">
        <h3>直播间设置</h3>
        <div class="setting-group">
          <label>直播标题</label>
          <input type="text" v-model="streamTitleInput" placeholder="输入直播标题">
        </div>
        <div class="setting-group">
          <label>直播描述</label>
          <textarea v-model="streamDescInput" placeholder="输入直播描述"></textarea>
        </div>
        <div class="bitrate-settings">
          <label>推流码率</label>
          <div class="bitrate-control-row">
            <input type="range" class="bitrate-slider" v-model.number="preBitrate" min="500" max="10000" step="100">
            <span class="bitrate-value-label">{{ preBitrate }} kbps</span>
          </div>
          <div class="bitrate-presets">
            <span v-for="p in bitratePresets" :key="p.value" class="bitrate-preset"
              :class="{ active: preBitrate === p.value }" @click="preBitrate = p.value">{{ p.label }}</span>
          </div>
          <div class="bitrate-tip">
            <i class="fas fa-info-circle"></i>
            <span>推流码率越高，画面越清晰，但占用带宽也越大。开播后可在控制栏实时调整。</span>
          </div>
        </div>
        <div class="mic-check">
          <i class="fas fa-microphone"></i>
          <p v-html="micStatusText"></p>
        </div>
      </div>
    </div>

    <div v-else class="stream-container">
      <div class="video-container">
        <video ref="localVideoRef" autoplay muted></video>
        <div class="network-quality" :class="networkQuality" :title="`网络质量: ${networkQuality}`"></div>
        <div class="video-info">
          <div class="video-title">{{ streamTitle }}</div>
          <div class="video-desc">{{ streamDesc }}</div>
          <div class="video-host"><i class="fas fa-user"></i><span>{{ currentUsername }}</span></div>
        </div>
        <div class="controls">
          <button class="control-btn" @click="toggleMicrophone">
            <i :class="isMicMuted ? 'fas fa-microphone-slash' : 'fas fa-microphone'"></i>
          </button>
          <button class="control-btn" @click="toggleCamera">
            <i :class="isCameraOff ? 'fas fa-video-slash' : 'fas fa-video'"></i>
          </button>
          <div class="live-bitrate-control">
            <label class="live-bitrate-label-text">{{ liveBitrateDisplay }} kbps</label>
            <div class="live-bitrate-slider-wrapper" v-show="bitrateSliderExpanded">
              <input type="range" class="live-bitrate-slider" v-model.number="liveBitrateValue" min="500" max="10000" step="100" @input="onLiveBitrateChange">
              <div class="live-bitrate-marks"><span>500</span><span>4000</span><span>10000</span></div>
            </div>
            <i :class="bitrateSliderExpanded ? 'fas fa-times' : 'fas fa-sliders-h'" class="bitrate-toggle-icon" @click="bitrateSliderExpanded = !bitrateSliderExpanded"></i>
            <span class="bitrate-mode-badge" :class="{ 'auto-mode': !isManualBitrateMode }" @click="toggleBitrateMode">{{ isManualBitrateMode ? '手动' : '自动' }}</span>
          </div>
        </div>
      </div>

      <div class="sidebar">
        <div class="sidebar-header"><h2><i class="fas fa-users"></i> 观众列表</h2></div>
        <div class="audience-list">
          <div v-if="audienceList.length === 0" class="no-audience">
            <i class="fas fa-user-friends"></i><div>暂无观众</div>
          </div>
          <div v-for="aud in audienceList" :key="aud.username" class="audience-item">
            <div
              class="audience-avatar"
              :style="getAvatarStyle(aud.username)"
            >
              <template v-if="!avatarCache[aud.username]">
                {{ getAvatarLetter(aud.username) }}
              </template>
            </div>
            <div class="audience-name">{{ aud.username }}</div>
          </div>
        </div>
        <div class="sidebar-footer">
          <div class="stats">
            <div class="stat-item"><div class="stat-value">{{ viewerCount }}</div><div class="stat-label"><i class="fas fa-eye"></i> 观众</div></div>
            <div class="stat-item"><div class="stat-value">{{ streamDuration }}</div><div class="stat-label"><i class="far fa-clock"></i> 时长</div></div>
            <div class="stat-item bitrate-stat"><div class="stat-value">{{ currentBitrateDisplay }}</div><div class="stat-label"><i class="fas fa-tachometer-alt"></i> 码率</div></div>
          </div>
          <button class="stop-btn" @click="confirmEndStream"><i class="fas fa-stop-circle"></i> 结束直播</button>
        </div>
      </div>

      <div class="chat-container">
        <div class="chat-header"><h2><i class="fas fa-comments"></i> 直播间聊天</h2></div>
        <div class="chat-messages" ref="chatMessagesRef">
          <div v-if="chatMessages.length === 0" class="no-messages"><i class="fas fa-comment-slash"></i><div>暂无聊天消息</div></div>
          <div v-for="(msg, idx) in chatMessages" :key="idx" class="message" :class="{ 'my-message': msg.isMyMessage }">
            <div
              class="message-avatar"
              :style="getAvatarStyle(msg.username)"
            >
              <template v-if="!avatarCache[msg.username]">
                {{ getAvatarLetter(msg.username) }}
              </template>
            </div>
            <div class="message-content">
              <div class="message-username" :class="{ host: msg.isHost }">{{ msg.username }}{{ msg.isHost ? ' (主播)' : '' }}</div>
              <div class="message-text">{{ msg.text }}</div>
            </div>
          </div>
        </div>
        <div class="chat-input-container">
          <input type="text" class="chat-input" v-model="chatInput" placeholder="输入聊天内容..." @keypress="onChatKeypress">
          <button class="send-message-btn" @click="sendChatMessage"><i class="fas fa-paper-plane"></i></button>
        </div>
      </div>
    </div>

    <div v-if="showEndConfirm" class="confirmation-modal" @click="showEndConfirm = false">
      <div class="modal-content" @click.stop>
        <h3><i class="fas fa-exclamation-triangle"></i> 确认结束直播</h3>
        <p>您确定要结束当前直播吗？结束后直播间全部连接将断开</p>
        <div class="modal-buttons">
          <button class="modal-btn cancel" @click="showEndConfirm = false">取消</button>
          <button class="modal-btn confirm" @click="endStream">确定结束</button>
        </div>
      </div>
    </div>

    <div v-if="errorMessage" class="error-message">{{ errorMessage }}</div>
  </div>
</template>

<script setup>
import { ref, computed, reactive, onMounted, onUnmounted, nextTick } from 'vue'
import { startHeartbeat as startHttpHeartbeat, stopHeartbeat as stopHttpHeartbeat } from '@/js/common/online.js'
import { api } from '@/js/common/api-client.js'
import { getAccessToken as _getAccessToken, ensureAccessToken } from '@/js/common/token-manager.js'
import { createSfuRequester, createMediasoupDevice, createSendTransport, produceTrack, closeProducer } from '@/composables/useSfuSession.js'

const props = defineProps({
  roomId: String
})

const emit = defineEmits(['back'])

function getAccessToken() { return _getAccessToken() }

const WS_BASE_URL = computed(() => `wss://${window.location.hostname}:8443/wss/live-stream`)

// SFU 架构开关：默认走 SFU（mediasoup）推流；URL 加 ?mesh=1 回退旧的 P2P Mesh
const SFU_MODE = !new URLSearchParams(window.location.search).has('mesh')

const ICE_SERVERS = [
  { urls: 'stun:stun.l.google.com:19302' },
  { urls: 'stun:stun1.l.google.com:19302' },
  { urls: 'stun:stun2.l.google.com:19302' },
  { urls: 'stun:stun3.l.google.com:19302' },
  { urls: 'stun:stun4.l.google.com:19302' }
]

const BANDWIDTH_CONFIG = {
  MIN_BITRATE: 500 * 1024,
  START_BITRATE: 1500 * 1024,
  MAX_BITRATE: 10000 * 1024,
  ADJUSTMENT_INTERVAL: 5000,
  LOSS_THRESHOLD_POOR: 0.1,
  LOSS_THRESHOLD_AVERAGE: 0.05,
  RTT_THRESHOLD_POOR: 300,
  RTT_THRESHOLD_AVERAGE: 150,
  BANDWIDTH_SAFETY_FACTOR: 0.8
}

const ENCODING_CONFIG = {
  KEYFRAME_INTERVAL: 120,
  TEMPORAL_LAYERS: 3,
  DEGRADATION_PREFERENCE: 'maintain-framerate'
}

const STATS_INTERVAL = 2000
const HEARTBEAT_INTERVAL = 20000
const HEARTBEAT_TIMEOUT = 30000
const MAX_RECONNECT_ATTEMPTS = 5
const MAX_ICE_CANDIDATES = 20
const ICE_CANDIDATE_INTERVAL = 100
const ICE_CANDIDATE_TIMEOUT = 30000

const currentUsername = ref('')
const isStreaming = ref(false)
const micCheckFailed = ref(false)
const micStatusText = ref('正在检测麦克风...')
const showEndConfirm = ref(false)
const errorMessage = ref('')

const streamTitleInput = ref('我的直播')
const streamDescInput = ref('欢迎来到我的直播间')
const preBitrate = ref(1500)
const bitratePresets = [
  { value: 1000, label: '流畅' },
  { value: 1500, label: '标清' },
  { value: 2500, label: '高清' },
  { value: 4000, label: '超清' },
  { value: 6000, label: '蓝光' }
]

const streamTitle = ref('')
const streamDesc = ref('')
const roomTitle = ref('准备直播')

const localVideoRef = ref(null)
const chatMessagesRef = ref(null)
const networkQuality = ref('good')
const isMicMuted = ref(false)
const isCameraOff = ref(false)
const viewerCount = ref(0)
const streamDuration = ref('00:00:00')
const currentBitrateDisplay = ref('0 kbps')
const liveBitrateDisplay = ref(1500)
const liveBitrateValue = ref(1500)
const bitrateSliderExpanded = ref(false)
const isManualBitrateMode = ref(false)
const audienceList = ref([])
const chatMessages = ref([])
const chatInput = ref('')
const avatarCache = reactive({})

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

function getAvatarLetter(username) {
  return (username || '?').charAt(0).toUpperCase()
}

async function fetchAvatar(username) {
  if (!username || avatarCache[username] !== undefined) return avatarCache[username]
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

let socket = null
let connectionState = 0
let peerConnections = {}
let localStream = null
let streamStartTime = null
let timerInterval = null
let reconnectAttempts = 0
let reconnectTimer = null
let manuallyClosed = false
let lastBitrateAdjustmentTime = 0
let lastHeartbeatTime = Date.now()
let heartbeatInterval = null
let heartbeatTimeout = null
let bandwidthMonitorInterval = null
let manualBitrate = null
let lastIceCandidateTimers = {}
let beforeUnloadHandler = null

// SFU（mediasoup）推流相关
let sfu = null
let sfuDevice = null
let sfuSendTransport = null
let videoProducer = null
let audioProducer = null
let sfuInitialized = false
let lastSfuBytes = null
let lastSfuBytesTs = null

class RollingStats {
  constructor(maxSamples) {
    this.maxSamples = maxSamples
    this.samples = []
  }
  add(value) {
    this.samples.push({ value, timestamp: Date.now() })
    if (this.samples.length > this.maxSamples) this.samples.shift()
  }
  get average() {
    if (this.samples.length === 0) return 0
    return this.samples.reduce((sum, s) => sum + s.value, 0) / this.samples.length
  }
}

let performanceStats = { startTime: null, stats: { bytesSent: new RollingStats(60), packetsLost: new RollingStats(60), qualityChanges: [] }, bandwidthHistory: [] }

function getCurrentUsername() {
  try {
    const token = getAccessToken()
    if (!token) return '匿名主播'
    const payload = token.split('.')[1]
    const decoded = JSON.parse(atob(payload))
    return decoded.sub || decoded.username || decoded.name || '匿名主播'
  } catch (e) {
    return '匿名主播'
  }
}

function getUserFriendlyError(error) {
  const messages = {
    NotAllowedError: '请检查麦克风/屏幕权限',
    NotFoundError: '未找到指定的媒体设备',
    OverconstrainedError: '无法满足分辨率/帧率要求',
    NotReadableError: '设备被占用',
    AbortError: '设备访问异常',
    TypeError: '无效的参数/该设备不支持',
    SecurityError: '安全限制阻止访问设备'
  }
  return messages[error.name] || error.message || '发生未知错误'
}

function showError(msg) {
  errorMessage.value = msg
  setTimeout(() => { errorMessage.value = '' }, 3000)
}

async function checkMicrophone() {
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    if (stream.getAudioTracks().length > 0) {
      micStatusText.value = '<span class="success">麦克风检测通过 <i class="fas fa-check-circle"></i></span>'
      micCheckFailed.value = false
      stream.getTracks().forEach(track => track.stop())
    } else {
      micStatusText.value = '<span class="error">未检测到麦克风 <i class="fas fa-times-circle"></i></span>'
      micCheckFailed.value = true
      showError('未检测到麦克风，无法开始直播')
    }
  } catch (error) {
    micStatusText.value = '<span class="error">麦克风访问被拒绝 <i class="fas fa-times-circle"></i></span>'
    micCheckFailed.value = true
    showError('麦克风访问被拒绝或未拥有，请检测麦克风权限和状态')
  }
}

async function startStream() {
  try {
    const title = streamTitleInput.value || `${currentUsername.value}的直播`
    const description = streamDescInput.value || '欢迎来到我的直播间'

    roomTitle.value = title
    streamTitle.value = title
    streamDesc.value = description

    let videoStream
    let systemAudioStream = null
    let microphoneAudioStream = null

    if (window.electronAPI) {
      const sources = await window.electronAPI.getScreenSources({
        types: ['screen'],
        thumbnailSize: { width: 1920, height: 1080 }
      })
      if (!sources || sources.length === 0) {
        throw new Error('没有找到可用的屏幕源')
      }
      const constraints = {
        audio: {
          mandatory: {
            chromeMediaSource: 'desktop',
            chromeMediaSourceId: sources[0].id
          }
        },
        video: {
          mandatory: {
            chromeMediaSource: 'desktop',
            chromeMediaSourceId: sources[0].id,
            minWidth: 1600,
            maxWidth: 1920,
            minHeight: 900,
            maxHeight: 1080,
            minFrameRate: 30,
            maxFrameRate: 60
          }
        }
      }
      videoStream = await navigator.mediaDevices.getUserMedia(constraints)
      systemAudioStream = videoStream
    } else {
      const displayMediaOptions = {
        video: {
          width: { ideal: 1920 },
          height: { ideal: 1080 },
          frameRate: { ideal: 60 },
          displaySurface: 'monitor'
        },
        audio: {
          echoCancellation: false,
          noiseSuppression: false,
          autoGainControl: false,
          suppressLocalAudioPlayback: false
        }
      }
      videoStream = await navigator.mediaDevices.getDisplayMedia(displayMediaOptions)
      systemAudioStream = videoStream
      videoStream.getVideoTracks()[0].addEventListener('ended', () => {
        showError('屏幕共享已停止')
        endStream()
      })
    }

    microphoneAudioStream = await navigator.mediaDevices.getUserMedia({
      audio: {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true
      }
    })

    const audioContext = new AudioContext()
    const destination = audioContext.createMediaStreamDestination()
    // Chrome 自动播放策略会使 AudioContext 处于 suspended，不恢复则混音轨无数据（推流音频 0 字节）
    audioContext.resume().catch(() => {})

    if (systemAudioStream && systemAudioStream.getAudioTracks().length > 0) {
      const systemAudioSource = audioContext.createMediaStreamSource(systemAudioStream)
      systemAudioSource.connect(destination)
    }

    const microphoneSource = audioContext.createMediaStreamSource(microphoneAudioStream)
    microphoneSource.connect(destination)

    localStream = new MediaStream([
      ...videoStream.getVideoTracks(),
      destination.stream.getAudioTracks()[0]
    ])

    const videoTrack = localStream.getVideoTracks()[0]
    await videoTrack.applyConstraints({
      width: { ideal: 1920, min: 1600, max: 1920 },
      height: { ideal: 1080, min: 900, max: 1080 },
      frameRate: { ideal: 60, min: 30, max: 60 },
      resizeMode: 'crop-and-scale'
    })

    isStreaming.value = true
    streamStartTime = new Date()
    performanceStats.startTime = Date.now()
    startTimer()

    manualBitrate = preBitrate.value * 1024
    isManualBitrateMode.value = true
    manuallyClosed = false
    initWebSocket()
    updateBitrateDisplay(manualBitrate)
    updateNetworkQualityIndicator()

    await nextTick()
    if (localVideoRef.value) {
      localVideoRef.value.srcObject = localStream
    }
  } catch (error) {
    showError(getUserFriendlyError(error))
  }
}

function createRoom() {
  const title = streamTitleInput.value || `${currentUsername.value}的直播`
  const description = streamDescInput.value || '欢迎来到我的直播间'
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({
      type: 'create_room',
      roomId: props.roomId,
      title: title,
      host: currentUsername.value,
      description: description
    }))
  }
}

function initWebSocket() {
  if (connectionState === 2 || connectionState === 1) return
  connectionState = 1
  const wsUrl = `${WS_BASE_URL.value}?token=${getAccessToken()}`
  socket = new WebSocket(wsUrl)

  socket.onopen = () => {
    connectionState = 2
    reconnectAttempts = 0
    // 重新建立连接后，允许后续真实掉线时再次自动重连
    manuallyClosed = false
    startHeartbeat()
    startBandwidthMonitoring()
    if (localStream && props.roomId) {
      const title = streamTitle.value
      const description = streamDesc.value
      socket.send(JSON.stringify({
        type: 'create_room',
        roomId: props.roomId,
        title: title,
        host: currentUsername.value,
        description: description,
        isReconnect: true
      }))
    }
  }

  socket.onerror = () => {
    showError('连接服务器失败')
  }

  socket.onclose = () => {
    connectionState = 0
    stopHeartbeat()
    stopBandwidthMonitoring()
    // 主动结束直播/退出页面时不自动重连
    if (manuallyClosed) return
    handleReconnect()
  }

  socket.onmessage = (event) => {
    lastHeartbeatTime = Date.now()
    const message = JSON.parse(event.data)
    if (message.type === 'heartbeat') return
    handleLiveMessage(message)
  }
}

function startHeartbeat() {
  stopHeartbeat()
  heartbeatInterval = setInterval(() => {
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: 'heartbeat' }))
      lastHeartbeatTime = Date.now()
      clearTimeout(heartbeatTimeout)
      heartbeatTimeout = setTimeout(() => {
        if (Date.now() - lastHeartbeatTime > HEARTBEAT_TIMEOUT) {
          handleReconnect()
        }
      }, HEARTBEAT_TIMEOUT)
    }
  }, HEARTBEAT_INTERVAL)
}

function stopHeartbeat() {
  clearInterval(heartbeatInterval)
  clearTimeout(heartbeatTimeout)
}

function startBandwidthMonitoring() {
  stopBandwidthMonitoring()
  bandwidthMonitorInterval = setInterval(monitorNetworkQuality, STATS_INTERVAL)
}

function stopBandwidthMonitoring() {
  clearInterval(bandwidthMonitorInterval)
}

async function monitorNetworkQuality() {
  // SFU 模式：单路 producer 统计替代多路 peerConnections 统计
  if (SFU_MODE) {
    monitorSfuNetworkQuality()
    return
  }
  try {
    let totalBytesSent = 0
    let totalPacketsLost = 0
    let totalPacketsSent = 0
    let maxRtt = 0
    let availableOutgoingBitrate = 0

    const statsPromises = Object.entries(peerConnections).map(async ([username, pc]) => {
      try {
        const stats = await pc.getStats()
        stats.forEach(report => {
          if (report.type === 'outbound-rtp' && report.kind === 'video') {
            totalBytesSent += report.bytesSent || 0
            totalPacketsLost += report.packetsLost || 0
            totalPacketsSent += report.packetsSent || 0
          }
          if (report.type === 'remote-inbound-rtp' && report.kind === 'video') {
            maxRtt = Math.max(maxRtt, report.roundTripTime || 0)
          }
          if (report.type === 'candidate-pair' && report.nominated) {
            availableOutgoingBitrate = Math.max(availableOutgoingBitrate, report.availableOutgoingBitrate || 0)
          }
        })
      } catch (error) { /* ignore */ }
    })
    await Promise.all(statsPromises)

    performanceStats.stats.bytesSent.add(totalBytesSent)
    performanceStats.stats.packetsLost.add(totalPacketsLost)
    performanceStats.bandwidthHistory.push({
      timestamp: Date.now(),
      bitrate: availableOutgoingBitrate,
      viewers: Object.keys(peerConnections).length
    })
    if (performanceStats.bandwidthHistory.length > 300) {
      performanceStats.bandwidthHistory.shift()
    }

    const lossRate = totalPacketsSent > 0 ? totalPacketsLost / totalPacketsSent : 0
    const newQuality = calculateNetworkQuality(lossRate, maxRtt, availableOutgoingBitrate)

    if (newQuality !== networkQuality.value) {
      performanceStats.stats.qualityChanges.push({
        timestamp: Date.now(),
        from: networkQuality.value,
        to: newQuality,
        lossRate: lossRate,
        rtt: maxRtt,
        availableBandwidth: availableOutgoingBitrate
      })
      networkQuality.value = newQuality
      updateNetworkQualityIndicator()
      await adjustBitrateBasedOnNetwork(availableOutgoingBitrate, lossRate, maxRtt)
    }

    const now = Date.now()
    if (now - lastBitrateAdjustmentTime > BANDWIDTH_CONFIG.ADJUSTMENT_INTERVAL) {
      await adjustBitrateBasedOnNetwork(availableOutgoingBitrate, lossRate, maxRtt)
      lastBitrateAdjustmentTime = now
    }
  } catch (error) { /* ignore */ }
}

function calculateNetworkQuality(lossRate, rtt, availableBandwidth) {
  if (lossRate > BANDWIDTH_CONFIG.LOSS_THRESHOLD_POOR || rtt > BANDWIDTH_CONFIG.RTT_THRESHOLD_POOR) return 'poor'
  if (lossRate > BANDWIDTH_CONFIG.LOSS_THRESHOLD_AVERAGE || rtt > BANDWIDTH_CONFIG.RTT_THRESHOLD_AVERAGE) return 'average'
  if (availableBandwidth > 0 && availableBandwidth < BANDWIDTH_CONFIG.START_BITRATE) return 'average'
  return 'good'
}

async function adjustBitrateBasedOnNetwork(availableBandwidth = 0, lossRate = 0, rtt = 0) {
  // SFU 模式：推流码率在 produce 时以 maxBitrate 固定，mediasoup 内部自协商带宽，无需逐观众调整
  if (SFU_MODE) return

  if (isManualBitrateMode.value && manualBitrate !== null) {
    await applyBitrateToAllPeers(manualBitrate)
    updateBitrateDisplay(manualBitrate)
    return
  }

  const currentViewers = Object.keys(peerConnections).length
  if (currentViewers === 0) return

  const promises = []
  Object.entries(peerConnections).forEach(([username, pc]) => {
    const senders = pc.getSenders()
    senders.forEach(sender => {
      if (sender.track && sender.track.kind === 'video') {
        try {
          const parameters = sender.getParameters()
          if (!parameters.encodings) parameters.encodings = [{}]
          const optimalBitrate = calculateOptimalBitrate(currentViewers, availableBandwidth, lossRate, rtt)
          parameters.encodings[0].maxBitrate = optimalBitrate
          const bitrateKbps = optimalBitrate / 1024

          if (bitrateKbps >= 6000) {
            parameters.encodings[0].scaleResolutionDownBy = 1.0
            parameters.encodings[0].maxFramerate = 60
            parameters.degradationPreference = 'maintain-framerate'
            networkQuality.value = 'good'
          } else if (bitrateKbps >= 4000) {
            parameters.encodings[0].scaleResolutionDownBy = 1.0
            parameters.encodings[0].maxFramerate = 48
            parameters.degradationPreference = 'balanced'
            networkQuality.value = 'good'
          } else if (bitrateKbps >= 2500) {
            parameters.encodings[0].scaleResolutionDownBy = 1.5
            parameters.encodings[0].maxFramerate = 45
            parameters.degradationPreference = 'maintain-resolution'
            networkQuality.value = 'average'
          } else if (bitrateKbps >= 1500) {
            parameters.encodings[0].scaleResolutionDownBy = 2.0
            parameters.encodings[0].maxFramerate = 30
            parameters.degradationPreference = 'maintain-resolution'
            networkQuality.value = 'average'
          } else {
            parameters.encodings[0].scaleResolutionDownBy = 3.0
            parameters.encodings[0].maxFramerate = 24
            parameters.degradationPreference = 'maintain-resolution'
            networkQuality.value = 'poor'
          }

          const currentFps = parameters.encodings[0].maxFramerate || 60
          parameters.encodings[0].keyFrameInterval = Math.round(ENCODING_CONFIG.KEYFRAME_INTERVAL * (currentFps / 60))
          promises.push(sender.setParameters(parameters).catch(e => { /* ignore */ }))
          updateBitrateDisplay(optimalBitrate)
        } catch (e) { /* ignore */ }
      }
    })
  })
  await Promise.all(promises)
}

function calculateOptimalBitrate(currentViewers, availableBandwidth, lossRate, rtt) {
  let baseBitrate = BANDWIDTH_CONFIG.START_BITRATE * (1 + Math.log(currentViewers + 1) / 3)
  if (availableBandwidth > 0) {
    const bandwidthBasedBitrate = availableBandwidth * BANDWIDTH_CONFIG.BANDWIDTH_SAFETY_FACTOR / Math.max(1, currentViewers)
    baseBitrate = Math.min(baseBitrate, bandwidthBasedBitrate)
  }
  const qualityFactor = { good: 1.0, average: 0.7, poor: 0.4 }[networkQuality.value]
  let adjustmentFactor = qualityFactor
  if (lossRate > 0.08) adjustmentFactor *= 0.8
  if (rtt > 200) adjustmentFactor *= 0.9
  const adjustedBitrate = baseBitrate * adjustmentFactor
  return Math.min(BANDWIDTH_CONFIG.MAX_BITRATE, Math.max(BANDWIDTH_CONFIG.MIN_BITRATE, adjustedBitrate))
}

function handleReconnect() {
  if (connectionState === 3 || reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) return
  connectionState = 3
  const delay = Math.min(3000 * Math.pow(2, reconnectAttempts), 30000)
  clearTimeout(reconnectTimer)
  reconnectTimer = setTimeout(async () => {
    // 排队重连期间若已被手动关闭，则放弃本次重连
    if (manuallyClosed) return
    if (connectionState !== 2) {
      reconnectAttempts++
      try {
        initWebSocket()
        if (props.roomId && localStream) {
          const title = streamTitle.value
          const description = streamDesc.value
          setTimeout(() => {
            if (socket && socket.readyState === WebSocket.OPEN) {
              socket.send(JSON.stringify({
                type: 'create_room',
                roomId: props.roomId,
                title: title,
                host: currentUsername.value,
                description: description,
                isReconnect: true
              }))
            }
          }, 1000)
        }
      } catch (error) {
        handleReconnect()
      }
    }
  }, delay)
}

async function createPeerConnection(username, iceRestart = false) {
  try {
    if (!username) throw new Error('缺少username参数')
    if (iceRestart && peerConnections[username]) return peerConnections[username]
    if (peerConnections[username]) closePeerConnection(username)

    const pc = new RTCPeerConnection({
      iceServers: ICE_SERVERS,
      iceTransportPolicy: 'all',
      iceCandidatePoolSize: 0,
      bundlePolicy: 'max-bundle',
      rtcpMuxPolicy: 'require'
    })
    peerConnections[username] = pc

    const streamClone = new MediaStream()
    if (!isCameraOff.value && localStream.getVideoTracks().length > 0) {
      streamClone.addTrack(localStream.getVideoTracks()[0].clone())
    }
    if (!isMicMuted.value && localStream.getAudioTracks().length > 0) {
      streamClone.addTrack(localStream.getAudioTracks()[0].clone())
    }

    streamClone.getTracks().forEach(track => {
      const sender = pc.addTrack(track, streamClone)
      configureSenderParameters(sender, track.kind)
    })

    try {
      const videoTransceiver = pc.getTransceivers().find(t => t.kind === 'video')
      if (videoTransceiver && RTCRtpSender.getCapabilities) {
        const caps = RTCRtpSender.getCapabilities('video')
        if (caps && caps.codecs.length > 0) {
          const preferredOrder = ['video/H264', 'video/VP8', 'video/VP9']
          const sortedCodecs = preferredOrder
            .map(name => caps.codecs.find(c => c.mimeType === name && !c.mimeType.toLowerCase().includes('rtx') && !c.mimeType.toLowerCase().includes('fec')))
            .filter(Boolean)
          if (sortedCodecs.length > 0) {
            videoTransceiver.setCodecPreferences(sortedCodecs)
          }
        }
      }
    } catch (e) { /* ignore */ }

    pc.onicecandidate = event => {
      if (event.candidate && socket && socket.readyState === WebSocket.OPEN) {
        const now = Date.now()
        const lastTime = lastIceCandidateTimers[username] || 0
        if (now - lastTime > ICE_CANDIDATE_INTERVAL) {
          lastIceCandidateTimers[username] = now
          socket.send(JSON.stringify({
            type: 'ice_candidate',
            roomId: props.roomId,
            targetUsername: username,
            data: event.candidate.toJSON()
          }))
        }
      }
    }

    pc.oniceconnectionstatechange = () => {
      if (pc.iceConnectionState === 'failed') createOffer(username, true)
    }

    pc.onconnectionstatechange = () => {
      if (pc.connectionState === 'failed') createOffer(username, true)
    }

    pc.onicegatheringstatechange = () => {
      if (pc.iceGatheringState === 'complete') delete lastIceCandidateTimers[username]
    }

    return pc
  } catch (error) {
    throw error
  }
}

async function configureSenderParameters(sender, trackKind) {
  if (trackKind === 'video') {
    const parameters = sender.getParameters()
    if (!parameters.encodings) parameters.encodings = [{}]
    let targetBitrate
    if (isManualBitrateMode.value && manualBitrate !== null) {
      targetBitrate = manualBitrate
    } else {
      targetBitrate = calculateOptimalBitrate(Object.keys(peerConnections).length)
    }
    parameters.encodings[0].maxBitrate = targetBitrate
    parameters.encodings[0].scaleResolutionDownBy = 1.0
    parameters.encodings[0].maxFramerate = 60
    parameters.degradationPreference = ENCODING_CONFIG.DEGRADATION_PREFERENCE
    parameters.encodings[0].adaptivePtime = true
    parameters.encodings[0].keyFrameInterval = ENCODING_CONFIG.KEYFRAME_INTERVAL
    parameters.encodings[0].numTemporalLayers = ENCODING_CONFIG.TEMPORAL_LAYERS
    try { await sender.setParameters(parameters) } catch (e) { /* ignore */ }
  }
}

async function createOffer(username, iceRestart = false) {
  try {
    const pc = await createPeerConnection(username, iceRestart)
    const offerOptions = { offerToReceiveAudio: true, offerToReceiveVideo: true }
    if (iceRestart && pc.iceConnectionState === 'failed') offerOptions.iceRestart = true
    const offer = await pc.createOffer(offerOptions)
    await pc.setLocalDescription(offer)
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({
        type: 'offer',
        roomId: props.roomId,
        targetUsername: username,
        data: pc.localDescription,
        iceRestart: iceRestart
      }))
    }
  } catch (error) {
    showError('创建Offer失败: ' + error.message)
  }
}

function closePeerConnection(username) {
  if (peerConnections[username]) {
    peerConnections[username].close()
    delete peerConnections[username]
  }
}

function closeAllPeerConnections() {
  Object.keys(peerConnections).forEach(username => closePeerConnection(username))
  peerConnections = {}
}

function updateNetworkQualityIndicator() {
  let currentBitrate = '自动'
  if (isManualBitrateMode.value && manualBitrate !== null) {
    currentBitrate = `${(manualBitrate / 1024).toFixed(0)} kbps`
  } else {
    const firstPc = Object.values(peerConnections)[0]
    if (firstPc) {
      const sender = firstPc.getSenders().find(s => s.track?.kind === 'video')
      if (sender) {
        try {
          const params = sender.getParameters()
          if (params.encodings && params.encodings[0] && params.encodings[0].maxBitrate) {
            currentBitrate = `${(params.encodings[0].maxBitrate / 1024).toFixed(0)} kbps`
          }
        } catch (e) { /* ignore */ }
      }
    }
  }
}

function toggleMicrophone() {
  if (!localStream) return
  isMicMuted.value = !isMicMuted.value
  localStream.getAudioTracks().forEach(track => {
    track.enabled = !isMicMuted.value
  })
  updateAllPeerConnections()
}

function toggleCamera() {
  if (!localStream) return
  isCameraOff.value = !isCameraOff.value
  localStream.getVideoTracks().forEach(track => {
    track.enabled = !isCameraOff.value
  })
  if (isCameraOff.value) {
    if (localVideoRef.value) localVideoRef.value.srcObject = null
  } else {
    if (localVideoRef.value) localVideoRef.value.srcObject = localStream
  }
  updateAllPeerConnections()
}

function updateAllPeerConnections() {
  Object.entries(peerConnections).forEach(([username, pc]) => {
    const senders = pc.getSenders()
    const audioSender = senders.find(s => s.track?.kind === 'audio')
    if (audioSender && audioSender.track) {
      audioSender.track.enabled = !isMicMuted.value
    }
    const videoSender = senders.find(s => s.track?.kind === 'video')
    if (videoSender && videoSender.track) {
      videoSender.track.enabled = !isCameraOff.value
    }
  })
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({
      type: 'stream_state',
      roomId: props.roomId,
      isMicMuted: isMicMuted.value,
      isCameraOff: isCameraOff.value
    }))
  }
}

function handleLiveMessage(message) {
  try {
    // SFU 模式：优先消费信令响应与 Node 事件
    if (SFU_MODE && sfu) {
      const handled = sfu.handleSfuMessage(message)
      if (handled === true) return
      if (handled === 'event') {
        handleSfuEvent(message)
        return
      }
    }
    switch (message.type) {
      case 'room_created':
        handleRoomCreated(message)
        break
      case 'answer':
        handleAnswer(message)
        break
      case 'ice_candidate':
        handleIceCandidate(message)
        break
      case 'audience_joined':
        handleAudienceJoined(message.username)
        break
      case 'audience_left':
        handleAudienceLeft(message.username)
        break
      case 'resend_offer':
        handleResendOffer(message.username, message.iceRestart)
        break
      case 'error':
        showError(message.message)
        break
      case 'chat_message':
        handleChatMessage(message)
        break
      case 'bandwidth_report':
        handleBandwidthReport(message)
        break
      case 'quality_preference':
        handleQualityPreference(message)
        break
      case 'viewer_count':
        updateViewerCount(message.count)
        break
    }
  } catch (error) {
    console.error('处理直播消息失败', error)
  }
}

function handleRoomCreated(message) {
  roomTitle.value = message.title || streamTitle.value
  streamTitle.value = message.title || streamTitle.value
  streamDesc.value = message.description || streamDesc.value
  // SFU 模式：建房成功后初始化单路推流（producer）
  if (SFU_MODE) {
    initSfuPublishing()
  }
}

// ==================== SFU 推流（mediasoup producer）====================

function handleSfuEvent(message) {
  const { sfuEvent } = message
  switch (sfuEvent) {
    case 'consumer_added':
      // 直播场景仅有主播推流，无多路订阅需求，此处仅留钩子
      break
    default:
      break
  }
}

async function initSfuPublishing() {
  if (sfuInitialized || !socket || socket.readyState !== WebSocket.OPEN || !localStream) return
  try {
    sfu = createSfuRequester({ socket, roomId: props.roomId })
    sfuDevice = await createMediasoupDevice(sfu)
    if (!sfuDevice.canProduce('audio') || !sfuDevice.canProduce('video')) {
      throw new Error('当前浏览器不支持 mediasoup 音视频推流')
    }
    sfuSendTransport = await createSendTransport(sfu, sfuDevice)

    // 手动模式直接采用滑块码率，自动模式用默认起始码率
    const targetBitrate = (manualBitrate ? manualBitrate : preBitrate.value * 1024) || 1500 * 1024
    const videoTrack = localStream.getVideoTracks()[0]
    const audioTrack = localStream.getAudioTracks()[0]

    if (videoTrack) {
      videoProducer = await produceTrack(sfu, sfuSendTransport, videoTrack, {
        kind: 'video',
        encodings: [{ maxBitrate: targetBitrate }]
      })
    }
    if (audioTrack) {
      audioProducer = await produceTrack(sfu, sfuSendTransport, audioTrack, { kind: 'audio' })
    }
    sfuInitialized = true
    updateBitrateDisplay(targetBitrate)
    console.log('[sfu] 主播推流就绪 videoProducer=', videoProducer?.id, 'audioProducer=', audioProducer?.id)

    // 立即打印一次同步状态（不依赖 getStats，必现）
    console.log(`[sfu] HOST 同步状态: transport.connectionState=${sfuSendTransport?.connectionState} producerState(videoPaused=${!!videoProducer?.paused}, audioPaused=${!!audioProducer?.paused}) track(video.enabled=${!!videoTrack?.enabled}, video.muted=${!!videoTrack?.muted}, video.readyState=${videoTrack?.readyState}, audio.enabled=${!!audioTrack?.enabled}, audio.readyState=${audioTrack?.readyState})`)
    // 3 秒后再打一次，观察 transport 是否完成连接、track 是否仍 live
    setTimeout(() => {
      const vt = localStream && localStream.getVideoTracks()[0]
      console.log(`[sfu] HOST 3s 后状态: transport.connectionState=${sfuSendTransport?.connectionState} videoTrack(enabled=${!!vt?.enabled}, muted=${!!vt?.muted}, readyState=${vt?.readyState}) videoProducerPaused=${!!videoProducer?.paused}`)
    }, 3000)

    // 推流上行观测：2 秒一次打印浏览器 RtpSender 实发字节与 track 状态（定位 0 字节问题）
    const hostStatsTimer = setInterval(async () => {
      try {
        const objs = await videoProducer.getStats()
        const bytesSent = objs.reduce((a, s) => a + (s.bytesSent || 0), 0)
        const vt = localStream && localStream.getVideoTracks()[0]
        console.log(`[sfu] HOST 上行统计 videoBytesSent=${bytesSent} track(enabled=${!!vt?.enabled}, muted=${!!vt?.muted}, readyState=${vt?.readyState}) transportState=${sfuSendTransport?.connectionState}`)
      } catch (e) {}
    }, 2000)
    videoProducer.on('close', () => clearInterval(hostStatsTimer))
  } catch (error) {
    console.error('[sfu] 推流初始化失败:', error)
    showError('SFU 推流初始化失败: ' + error.message)
  }
}

function closeSfuResources() {
  if (videoProducer) {
    closeProducer(sfu, videoProducer)
    videoProducer = null
  }
  if (audioProducer) {
    closeProducer(sfu, audioProducer)
    audioProducer = null
  }
  if (sfuSendTransport) {
    try { sfuSendTransport.close() } catch (e) { /* ignore */ }
    sfuSendTransport = null
  }
  sfuDevice = null
  sfu = null
  sfuInitialized = false
  lastSfuBytes = null
  lastSfuBytesTs = null
}

// 网络质量/码率监测：SFU 模式改用单路 producer 统计（mediasoup Producer.getStats）
async function monitorSfuNetworkQuality() {
  if (!videoProducer) return
  try {
    const stats = await videoProducer.getStats()
    let totalBytesSent = 0
    let packetsSent = 0
    let packetsLost = 0
    stats.forEach(report => {
      if (report.type === 'outbound-rtp' && report.kind === 'video') {
        totalBytesSent += report.bytesSent || 0
        packetsSent += report.packetsSent || 0
        packetsLost += report.packetsLost || 0
      }
    })
    const now = Date.now()
    let bitrateBps = 0
    if (lastSfuBytesTs && lastSfuBytes !== null && totalBytesSent >= lastSfuBytes) {
      const dt = (now - lastSfuBytesTs) / 1000
      if (dt > 0) bitrateBps = ((totalBytesSent - lastSfuBytes) * 8) / dt
    }
    lastSfuBytes = totalBytesSent
    lastSfuBytesTs = now

    const lossRate = packetsSent > 0 ? packetsLost / packetsSent : 0
    networkQuality.value = lossRate > 0.1 ? 'poor' : lossRate > 0.05 ? 'average' : 'good'
    updateNetworkQualityIndicator()
    const mode = isManualBitrateMode.value ? ' (手动)' : ''
    currentBitrateDisplay.value = `${(bitrateBps / 1024).toFixed(0)} kbps${mode}`
  } catch (e) {
    // producer 可能已关闭，忽略
  }
}

async function handleAnswer(message) {
  try {
    const username = message.username || 'unknown'
    const pc = peerConnections[username]
    if (!pc) return
    await pc.setRemoteDescription(new RTCSessionDescription(message.data))
  } catch (error) { /* ignore */ }
}

async function handleIceCandidate(message) {
  try {
    const username = message.username || 'unknown'
    const pc = peerConnections[username]
    if (!pc) return
    if (!pc.remoteDescription && !pc.currentRemoteDescription) {
      if (!pc._pendingCandidates) pc._pendingCandidates = []
      if (pc._pendingCandidates.length < MAX_ICE_CANDIDATES) {
        pc._pendingCandidates.push(message.data)
      }
      return
    }
    if (pc._pendingCandidates && pc._pendingCandidates.length > 0) {
      const pending = pc._pendingCandidates.splice(0)
      pending.forEach(c => { pc.addIceCandidate(new RTCIceCandidate(c)).catch(() => {}) })
    }
    await pc.addIceCandidate(new RTCIceCandidate(message.data))
  } catch (error) { /* ignore */ }
}

function handleResendOffer(username, iceRestart = false) {
  if (peerConnections[username]) createOffer(username, iceRestart)
}

function handleBandwidthReport(message) {
  if (isManualBitrateMode.value) return
  const { lossRate, rtt, bitrate, frameRate } = message
  if (lossRate > 0.1 || rtt > 300) networkQuality.value = 'poor'
  else if (lossRate > 0.05 || rtt > 150) networkQuality.value = 'average'
  else networkQuality.value = 'good'
  updateNetworkQualityIndicator()
  adjustBitrateBasedOnNetwork()
}

function handleQualityPreference(message) {
  if (message.preference === 'lower') adjustBitrateBasedOnNetwork(0, 0.1, 300)
}

function handleAudienceJoined(username) {
  if (!audienceList.value.find(a => a.username === username)) {
    audienceList.value.push({ username })
    fetchAvatar(username)
  }
  viewerCount.value = audienceList.value.length
  // SFU 模式：观众经 SFU 订阅，无需为每位观众创建对等连接
  if (!SFU_MODE) createOffer(username)
}

function handleAudienceLeft(username) {
  audienceList.value = audienceList.value.filter(a => a.username !== username)
  viewerCount.value = audienceList.value.length
  closePeerConnection(username)
}

function updateViewerCount(count) {
  viewerCount.value = count
}

function handleChatMessage(message) {
  if (message.username === currentUsername.value) return
  fetchAvatar(message.username)
  chatMessages.value.push({
    username: message.username,
    text: message.message,
    isHost: message.isHost || false,
    isMyMessage: false
  })
  nextTick(() => {
    if (chatMessagesRef.value) {
      chatMessagesRef.value.scrollTop = chatMessagesRef.value.scrollHeight
    }
  })
}

function sendChatMessage() {
  const text = chatInput.value.trim()
  if (!text) return
  const message = {
    type: 'chat_message',
    roomId: props.roomId,
    message: text,
    username: currentUsername.value,
    isHost: true
  }
  try {
    if (socket && socket.readyState === WebSocket.OPEN) {
      if (connectionState !== 2) {
        showError('连接已断开，正在尝试重新连接...')
        handleReconnect()
        return
      }
      socket.send(JSON.stringify(message))
      fetchAvatar(currentUsername.value)
      chatMessages.value.push({
        username: currentUsername.value,
        text: text,
        isHost: true,
        isMyMessage: true
      })
      chatInput.value = ''
      nextTick(() => {
        if (chatMessagesRef.value) {
          chatMessagesRef.value.scrollTop = chatMessagesRef.value.scrollHeight
        }
      })
    } else {
      showError('连接已断开，无法发送消息')
      handleReconnect()
    }
  } catch (error) {
    showError('发送消息失败，正在尝试重新连接...')
    handleReconnect()
  }
}

function onChatKeypress(e) {
  if (e.key === 'Enter') sendChatMessage()
}

function confirmEndStream() {
  showEndConfirm.value = true
}

// 标记为“主动关闭”，终止任一排队中的自动重连，避免结束/退出后 WSS 重连保持存活
function manualClose() {
  manuallyClosed = true
  clearTimeout(reconnectTimer)
  reconnectTimer = null
}

function endStream() {
  showEndConfirm.value = false
  if (socket && socket.readyState === WebSocket.OPEN) {
    const duration = Math.floor((Date.now() - performanceStats.startTime) / 1000)
    socket.send(JSON.stringify({ type: 'end_stream', roomId: props.roomId, duration: duration, stats: getPerformanceStats() }))
  }
  closeSfuResources()
  closeAllPeerConnections()
  if (localStream) {
    localStream.getTracks().forEach(track => track.stop())
    localStream = null
  }
  clearInterval(timerInterval)
  stopHeartbeat()
  stopBandwidthMonitoring()
  connectionState = 0
  manualClose()
  if (socket) {
    socket.close()
    socket = null
  }
  isStreaming.value = false
  emit('back')
}

function startTimer() {
  updateTimer()
  timerInterval = setInterval(updateTimer, 1000)
}

function updateTimer() {
  if (!streamStartTime) return
  const now = new Date()
  const duration = Math.floor((now - streamStartTime) / 1000)
  const hours = Math.floor(duration / 3600).toString().padStart(2, '0')
  const minutes = Math.floor((duration % 3600) / 60).toString().padStart(2, '0')
  const seconds = (duration % 60).toString().padStart(2, '0')
  streamDuration.value = `${hours}:${minutes}:${seconds}`
}

async function applyBitrateToAllPeers(bitrateBps) {
  if (!bitrateBps || bitrateBps <= 0) return
  // SFU 模式：通过 SendTransport.setMaxSendingBitrate 实时调整推流码率
  //（编解码器不会被打断，mediasoup 平滑重协商目标码率）
  if (SFU_MODE) {
    if (sfuSendTransport) {
      try {
        await sfuSendTransport.setMaxSendingBitrate(bitrateBps)
        updateBitrateDisplay(bitrateBps)
      } catch (e) { /* ignore */ }
    }
    return
  }
  const promises = []
  Object.entries(peerConnections).forEach(([username, pc]) => {
    const senders = pc.getSenders()
    senders.forEach(sender => {
      if (sender.track && sender.track.kind === 'video') {
        try {
          const parameters = sender.getParameters()
          if (!parameters.encodings) parameters.encodings = [{}]
          parameters.encodings[0].maxBitrate = bitrateBps
          promises.push(sender.setParameters(parameters).catch(e => { /* ignore */ }))
        } catch (e) { /* ignore */ }
      }
    })
  })
  await Promise.all(promises)
}

function updateBitrateDisplay(bitrateBps) {
  const kbps = (bitrateBps / 1024).toFixed(0)
  const mode = isManualBitrateMode.value ? ' (手动)' : ''
  currentBitrateDisplay.value = kbps + ' kbps' + mode
  liveBitrateDisplay.value = kbps
  liveBitrateValue.value = parseInt(kbps)
}

function toggleBitrateMode() {
  isManualBitrateMode.value = !isManualBitrateMode.value
  if (!isManualBitrateMode.value) {
    manualBitrate = null
    bitrateSliderExpanded.value = false
    monitorNetworkQuality()
  }
  updateBitrateDisplay(manualBitrate || BANDWIDTH_CONFIG.START_BITRATE)
}

async function onLiveBitrateChange() {
  const bitrateBps = liveBitrateValue.value * 1024
  manualBitrate = bitrateBps
  isManualBitrateMode.value = true
  await applyBitrateToAllPeers(bitrateBps)
  updateBitrateDisplay(bitrateBps)
  updateNetworkQualityIndicator()
}

function getPerformanceStats() {
  const duration = (Date.now() - performanceStats.startTime) / 1000
  const avgBytesSent = performanceStats.stats.bytesSent.average
  const avgPacketsLost = performanceStats.stats.packetsLost.average
  return {
    duration: duration,
    avgBytesSent: avgBytesSent,
    avgPacketLossRate: avgBytesSent > 0 ? avgPacketsLost / (avgBytesSent / 1200) : 0,
    qualityChanges: performanceStats.stats.qualityChanges,
    bandwidthHistory: performanceStats.bandwidthHistory
  }
}

onMounted(async () => {
  // accessToken 仅存内存，刷新后为空；需经 refreshToken(HttpOnly Cookie) 静默换取
  if (!getAccessToken() && !await ensureAccessToken()) {
    window.location.href = 'login.html'
    return
  }
  startHttpHeartbeat()
  currentUsername.value = getCurrentUsername()
  checkMicrophone()

  beforeUnloadHandler = (e) => {
    if (Object.keys(peerConnections).length > 0) {
      e.preventDefault()
      e.returnValue = '您正在直播中，确定要离开吗？'
      return e.returnValue
    }
  }
  window.addEventListener('beforeunload', beforeUnloadHandler)
})

onUnmounted(() => {
  stopHttpHeartbeat()
  if (beforeUnloadHandler) {
    window.removeEventListener('beforeunload', beforeUnloadHandler)
    beforeUnloadHandler = null
  }
  manualClose()
  closeSfuResources()
  if (socket) socket.close()
  clearInterval(timerInterval)
  clearInterval(heartbeatInterval)
  clearTimeout(heartbeatTimeout)
  stopBandwidthMonitoring()
  closeAllPeerConnections()
  if (localStream) {
    localStream.getTracks().forEach(track => track.stop())
  }
})
</script>

<style scoped>
.host-page {
  height: 100vh;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  font-family: 'Segoe UI', Roboto, Oxygen, Ubuntu, Cantarell, 'Open Sans', 'Helvetica Neue', sans-serif;
  background: #f5f9f5;
}

.header {
  background: linear-gradient(135deg, #6e45e2, #88d3ce);
  color: #fff;
  padding: 10px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.1);
  position: relative;
}

.header h1 {
  margin: 0;
  font-size: 1.6rem;
  font-weight: 600;
  text-shadow: 0 2px 4px rgba(0, 0, 0, 0.1);
  letter-spacing: 1px;
}

.stream-container {
  width: 100%;
  display: flex;
  flex: 1;
  min-height: 0;
  background: #f5f9f5;
  position: relative;
}

.video-container {
  flex: 2;
  background: #000;
  position: relative;
  overflow: hidden;
  border-radius: 12px;
  margin: 8px;
  box-shadow: 0 8px 30px rgba(0, 0, 0, 0.2);
}

.video-container video {
  width: 100%;
  height: 100%;
  object-fit: contain;
}

.video-info {
  position: absolute;
  bottom: 0;
  left: 0;
  right: 0;
  background: linear-gradient(transparent, rgba(0, 0, 0, 0.7));
  color: #fff;
  padding: 20px;
  backdrop-filter: blur(5px);
}

.video-title {
  font-size: 1.3rem;
  margin-bottom: 8px;
  font-weight: 600;
  text-shadow: 0 1px 3px rgba(0, 0, 0, 0.5);
}

.video-desc {
  font-size: 1rem;
  opacity: 0.9;
  margin-bottom: 8px;
  text-shadow: 0 1px 2px rgba(0, 0, 0, 0.5);
}

.video-host {
  font-size: 0.9rem;
  opacity: 0.9;
  display: flex;
  align-items: center;
}

.video-host i {
  margin-right: 8px;
}

.controls {
  position: absolute;
  top: 20px;
  right: 20px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.control-btn {
  width: 48px;
  height: 48px;
  border-radius: 50%;
  background: rgba(0, 0, 0, 0.5);
  color: #fff;
  border: none;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  font-size: 1.2rem;
  transition: all 0.3s cubic-bezier(0.25, 0.8, 0.25, 1);
  box-shadow: 0 4px 10px rgba(0, 0, 0, 0.2);
  backdrop-filter: blur(5px);
}

.control-btn:hover {
  transform: scale(1.1);
  background: rgba(0, 0, 0, 0.7);
}

.sidebar {
  flex: 1;
  background: #f5f9f5;
  border-left: 1px solid rgba(0, 0, 0, 0.05);
  display: flex;
  flex-direction: column;
  border-radius: 12px;
  margin: 8px;
  box-shadow: 0 8px 30px rgba(0, 0, 0, 0.05);
  overflow: hidden;
}

.sidebar-header {
  padding: 18px;
  border-bottom: 1px solid rgba(0, 0, 0, 0.05);
  background: linear-gradient(135deg, #f8f9fa, #fff);
}

.sidebar-header h2 {
  margin: 0;
  font-size: 1.3rem;
  color: #333;
  display: flex;
  align-items: center;
}

.sidebar-header h2 i {
  margin-right: 10px;
  color: #6e45e2;
}

.audience-list {
  flex: 1;
  overflow-y: auto;
  padding: 15px;
}

.audience-list::-webkit-scrollbar {
  width: 6px;
}

.audience-list::-webkit-scrollbar-track {
  background: #f1f1f1;
  border-radius: 10px;
}

.audience-list::-webkit-scrollbar-thumb {
  background-color: #6e45e2;
  border-radius: 10px;
}

.audience-item {
  display: flex;
  align-items: center;
  padding: 12px 15px;
  border-radius: 10px;
  margin-bottom: 8px;
  transition: all 0.3s ease;
  background: #fff;
  box-shadow: 0 2px 8px rgba(110, 69, 226, 0.05);
}

.audience-item:hover {
  background: #f5f7ff;
  transform: translateX(5px);
  box-shadow: 0 4px 12px rgba(110, 69, 226, 0.1);
}

.audience-avatar {
  width: 42px;
  height: 42px;
  border-radius: 50%;
  background: linear-gradient(135deg, #6e45e2, #88d3ce);
  background-size: cover;
  background-position: center;
  margin-right: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: bold;
  color: #fff;
  font-size: 1.1rem;
}

.audience-name {
  flex: 1;
  font-weight: 500;
  color: #444;
}

.sidebar-footer {
  padding: 18px;
  border-top: 1px solid rgba(0, 0, 0, 0.05);
  text-align: center;
  background: #f8f9fa;
}

.stop-btn {
  background: linear-gradient(135deg, #ff6b6b, #ff8e8e);
  color: #fff;
  border: none;
  padding: 12px 30px;
  border-radius: 30px;
  cursor: pointer;
  font-weight: 600;
  box-shadow: 0 4px 12px rgba(255, 107, 107, 0.3);
  transition: all 0.4s cubic-bezier(0.25, 0.8, 0.25, 1);
  font-size: 0.95rem;
  width: 80%;
  max-width: 250px;
  margin: 0 auto;
}

.stop-btn:hover {
  transform: translateY(-3px);
  box-shadow: 0 6px 16px rgba(255, 107, 107, 0.4);
}

.stats {
  display: flex;
  justify-content: space-around;
  margin-bottom: 20px;
}

.stat-item {
  text-align: center;
  padding: 12px;
  border-radius: 10px;
  background: #fff;
  flex: 1;
  margin: 0 8px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.05);
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.stat-value {
  font-weight: 700;
  font-size: 1.3rem;
  color: #6e45e2;
  margin-bottom: 5px;
}

.stat-label {
  font-size: 0.85rem;
  color: #666;
}

.stat-label i {
  margin-right: 5px;
  color: #6e45e2;
}

.no-audience {
  text-align: center;
  padding: 50px;
  color: #888;
}

.no-audience i {
  font-size: 2.5rem;
  margin-bottom: 15px;
  opacity: 0.5;
  color: #6e45e2;
}

.start-stream-container {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(0, 0, 0, 0.9);
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  z-index: 1000;
  backdrop-filter: blur(5px);
}

.btn-container {
  display: flex;
  gap: 20px;
}

.start-stream-btn {
  background: linear-gradient(135deg, #6e45e2, #88d3ce);
  color: white;
  border: none;
  padding: 16px 40px;
  font-size: 1.3rem;
  border-radius: 30px;
  cursor: pointer;
  box-shadow: 0 8px 25px rgba(110, 69, 226, 0.4);
  transition: all 0.4s cubic-bezier(0.25, 0.8, 0.25, 1);
  margin-bottom: 30px;
  position: relative;
  overflow: hidden;
}

.start-stream-btn:hover {
  transform: translateY(-5px);
  box-shadow: 0 12px 30px rgba(110, 69, 226, 0.6);
}

.start-stream-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.start-stream-btn i {
  margin-right: 12px;
}

.pulse {
  animation: pulse 2s infinite;
}

@keyframes pulse {
  0% { transform: scale(1); box-shadow: 0 0 0 0 rgba(110, 69, 226, 0.4); }
  70% { transform: scale(1.05); box-shadow: 0 0 0 10px rgba(110, 69, 226, 0); }
  100% { transform: scale(1); box-shadow: 0 0 0 0 rgba(110, 69, 226, 0); }
}

.stream-settings {
  background: white;
  padding: 30px;
  border-radius: 15px;
  width: 90%;
  max-width: 500px;
  box-shadow: 0 15px 40px rgba(0, 0, 0, 0.15);
  animation: fadeInUp 0.5s ease 0.2s forwards;
}

@keyframes fadeInUp {
  from { opacity: 0; transform: translateY(20px); }
  to { opacity: 1; transform: translateY(0); }
}

.stream-settings h3 {
  margin-top: 0;
  color: #333;
  font-size: 1.4rem;
  margin-bottom: 20px;
  text-align: center;
}

.setting-group {
  margin-bottom: 20px;
}

.setting-group label {
  display: block;
  margin-bottom: 8px;
  font-weight: 500;
  color: #555;
  font-size: 0.95rem;
}

.setting-group input,
.setting-group textarea {
  width: 95%;
  padding: 12px;
  border: 1px solid #ddd;
  border-radius: 8px;
  font-size: 0.95rem;
  transition: all 0.3s ease;
}

.setting-group input:focus,
.setting-group textarea:focus {
  border-color: #6e45e2;
  box-shadow: 0 0 0 3px rgba(110, 69, 226, 0.2);
  outline: none;
}

.setting-group textarea {
  height: 100px;
  resize: vertical;
}

.mic-check {
  text-align: center;
  margin-top: 30px;
  padding: 20px;
  background: #f8f9fa;
  border-radius: 10px;
}

.mic-check i {
  font-size: 2rem;
  color: #6e45e2;
  margin-bottom: 15px;
}

.mic-check p {
  margin: 0;
  color: #666;
  font-size: 0.95rem;
}

.mic-check :deep(.success) {
  color: #4caf50;
}

.mic-check :deep(.error) {
  color: #f44336;
}

.bitrate-settings {
  margin-bottom: 20px;
}

.bitrate-settings > label {
  display: block;
  margin-bottom: 8px;
  font-weight: 500;
  color: #555;
  font-size: 0.95rem;
}

.bitrate-control-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
}

.bitrate-slider {
  flex: 1;
  height: 6px;
  -webkit-appearance: none;
  appearance: none;
  background: linear-gradient(to right, #6e45e2, #88d3ce);
  border-radius: 3px;
  outline: none;
}

.bitrate-slider::-webkit-slider-thumb {
  -webkit-appearance: none;
  appearance: none;
  width: 18px;
  height: 18px;
  border-radius: 50%;
  background: #6e45e2;
  cursor: pointer;
  box-shadow: 0 2px 6px rgba(0, 0, 0, 0.2);
}

.bitrate-value-label {
  font-weight: 600;
  color: #6e45e2;
  min-width: 80px;
  text-align: right;
  font-size: 0.9rem;
}

.bitrate-presets {
  display: flex;
  gap: 8px;
  margin-bottom: 10px;
  flex-wrap: wrap;
}

.bitrate-preset {
  padding: 4px 12px;
  border-radius: 15px;
  background: #f0f0f0;
  color: #666;
  font-size: 0.8rem;
  cursor: pointer;
  transition: all 0.3s ease;
}

.bitrate-preset.active {
  background: #6e45e2;
  color: #fff;
}

.bitrate-preset:hover {
  background: #e0e0e0;
}

.bitrate-preset.active:hover {
  background: #5a36c9;
}

.bitrate-tip {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 0.8rem;
  color: #999;
  margin-top: 8px;
}

.bitrate-tip i {
  color: #6e45e2;
  font-size: 0.9rem;
}

.live-bitrate-control {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  background: rgba(0, 0, 0, 0.5);
  padding: 10px;
  border-radius: 25px;
  backdrop-filter: blur(5px);
}

.live-bitrate-label-text {
  color: #fff;
  font-size: 0.8rem;
  font-weight: 600;
  cursor: pointer;
}

.live-bitrate-slider-wrapper {
  width: 140px;
  padding: 0 5px;
}

.live-bitrate-slider {
  width: 100%;
  height: 4px;
  -webkit-appearance: none;
  appearance: none;
  background: linear-gradient(to right, #6e45e2, #88d3ce);
  border-radius: 2px;
  outline: none;
}

.live-bitrate-slider::-webkit-slider-thumb {
  -webkit-appearance: none;
  appearance: none;
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: #fff;
  cursor: pointer;
}

.live-bitrate-marks {
  display: flex;
  justify-content: space-between;
  font-size: 0.6rem;
  color: #ccc;
  margin-top: 2px;
}

.bitrate-toggle-icon {
  color: #fff;
  font-size: 0.9rem;
  cursor: pointer;
}

.bitrate-mode-badge {
  color: #fff;
  font-size: 0.7rem;
  padding: 2px 8px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.2);
  cursor: pointer;
}

.bitrate-mode-badge.auto-mode {
  background: rgba(76, 175, 80, 0.6);
}

.network-quality {
  position: absolute;
  top: 20px;
  left: 20px;
  width: 16px;
  height: 16px;
  border-radius: 50%;
  transition: all 0.3s ease;
}

.network-quality.good {
  background: #4caf50;
  box-shadow: 0 0 8px #4caf50;
}

.network-quality.average {
  background: #ff9800;
  box-shadow: 0 0 8px #ff9800;
}

.network-quality.poor {
  background: #f44336;
  box-shadow: 0 0 8px #f44336;
}

.chat-container {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-radius: 12px;
  margin: 8px;
  background: #f5f9f5;
  box-shadow: 0 8px 30px rgba(0, 0, 0, 0.05);
  overflow: hidden;
}

.chat-header {
  padding: 18px;
  border-bottom: 1px solid rgba(0, 0, 0, 0.05);
  background: linear-gradient(135deg, #f8f9fa, #fff);
}

.chat-header h2 {
  margin: 0;
  font-size: 1.3rem;
  color: #333;
  display: flex;
  align-items: center;
}

.chat-header h2 i {
  margin-right: 10px;
  color: #6e45e2;
}

.chat-messages {
  flex: 1;
  min-height: 0;
  padding: 15px;
  overflow-y: auto;
}

.chat-messages::-webkit-scrollbar {
  width: 6px;
}

.chat-messages::-webkit-scrollbar-track {
  background: #f1f1f1;
  border-radius: 10px;
}

.chat-messages::-webkit-scrollbar-thumb {
  background-color: #6e45e2;
  border-radius: 10px;
}

.message {
  display: flex;
  margin-bottom: 15px;
  animation: fadeIn 0.3s ease;
}

.message.my-message {
  flex-direction: row-reverse;
}

.message-avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: linear-gradient(135deg, #6e45e2, #88d3ce);
  background-size: cover;
  background-position: center;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: bold;
  color: #fff;
  font-size: 0.9rem;
  flex-shrink: 0;
  margin: 0 10px;
}

.message-content {
  max-width: 70%;
}

.message-username {
  font-size: 0.8rem;
  color: #666;
  margin-bottom: 4px;
}

.message-username.host {
  color: #6e45e2;
  font-weight: 600;
}

.message-text {
  background: #f5f7ff;
  padding: 10px 15px;
  border-radius: 18px;
  font-size: 0.9rem;
  line-height: 1.4;
  word-break: break-word;
}

.my-message .message-text {
  background: #6e45e2;
  color: #fff;
}

.chat-input-container {
  padding: 15px;
  border-top: 1px solid rgba(0, 0, 0, 0.05);
  background: #f8f9fa;
  display: flex;
}

.chat-input {
  flex: 1;
  padding: 12px 15px;
  border: 1px solid #ddd;
  border-radius: 25px;
  font-size: 0.95rem;
  outline: none;
  transition: all 0.3s ease;
}

.chat-input:focus {
  border-color: #6e45e2;
  box-shadow: 0 0 0 3px rgba(110, 69, 226, 0.1);
}

.send-message-btn {
  background: #6e45e2;
  color: white;
  border: none;
  width: 45px;
  height: 45px;
  border-radius: 50%;
  margin-left: 10px;
  cursor: pointer;
  transition: all 0.3s ease;
}

.send-message-btn:hover {
  background: #5a36c9;
  transform: scale(1.05);
}

.no-messages {
  text-align: center;
  padding: 50px;
  color: #888;
}

.no-messages i {
  font-size: 2rem;
  margin-bottom: 15px;
  opacity: 0.5;
  color: #6e45e2;
}

.error-message {
  position: fixed;
  top: 20px;
  left: 50%;
  transform: translateX(-50%);
  background: #ff6b6b;
  color: #fff;
  padding: 14px 30px;
  border-radius: 30px;
  z-index: 1001;
  animation: fadeIn 0.3s ease;
  box-shadow: 0 6px 16px rgba(255, 107, 107, 0.4);
  font-weight: 500;
}

@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

.confirmation-modal {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(0, 0, 0, 0.5);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 2000;
}

.confirmation-modal .modal-content {
  background: #fff;
  padding: 30px;
  border-radius: 15px;
  max-width: 400px;
  width: 90%;
  text-align: center;
}

.confirmation-modal h3 {
  margin-top: 0;
  color: #333;
}

.confirmation-modal p {
  color: #666;
  margin-bottom: 20px;
}

.modal-buttons {
  display: flex;
  gap: 12px;
  justify-content: center;
}

.modal-btn {
  padding: 10px 25px;
  border-radius: 25px;
  border: none;
  cursor: pointer;
  font-weight: 600;
  transition: all 0.3s ease;
}

.modal-btn.cancel {
  background: #f0f0f0;
  color: #666;
}

.modal-btn.confirm {
  background: linear-gradient(135deg, #ff6b6b, #ff8e8e);
  color: #fff;
}

@media (max-width: 1200px) {
  .stream-container {
    flex-wrap: wrap;
    height: auto;
    min-height: calc(100% - 50px);
  }
  .video-container {
    flex: 100%;
    height: 50vh;
  }
  .sidebar, .chat-container {
    flex: 1;
    min-width: 300px;
  }
}

@media (max-width: 768px) {
  .stream-container {
    flex-direction: column;
  }
  .video-container {
    flex: 1;
    margin: 0 0 15px 0;
  }
  .sidebar {
    flex: 0 0 280px;
    margin: 0;
  }
  .controls {
    flex-direction: row;
    bottom: 20px;
    top: auto;
    left: 20px;
    right: 20px;
  }
  .sidebar, .chat-container {
    flex: 100%;
  }
}
</style>