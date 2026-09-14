<template>
  <div class="viewer-page">
    <div class="top-bar" v-if="!isFullscreen">
      <div class="top-bar-left">
        <button class="top-btn" @click="$emit('back')" title="返回">
          <i class="fas fa-arrow-left"></i>
        </button>
        <div class="room-info">
          <span class="live-badge">
            <span class="live-dot"></span>
            直播
          </span>
          <span class="room-title">{{ roomTitle }}</span>
          <span class="stream-desc" v-if="streamDesc">{{ streamDesc }}</span>
          <span class="room-divider">|</span>
          <span class="host-name">{{ hostUsername }}</span>
        </div>
      </div>

      <div class="top-bar-right">
        <div class="metric-item" title="观看人数">
          <i class="fas fa-user"></i>
          <span>{{ formattedViewerCount }}</span>
        </div>

        <div class="metric-item" :title="networkQualityTooltip">
          <i class="fas fa-signal"></i>
          <span class="quality-dot" :class="networkQuality"></span>
        </div>

        <div class="metric-item bitrate-metric" :title="bitrateTooltip">
          <i class="fas fa-tachometer-alt"></i>
          <span class="bitrate-value">{{ bitrateDisplay }}</span>
          <span class="unit">kbps</span>
        </div>

        <button class="top-btn" :class="{ active: isStreamPaused }" @click="toggleStreamPause" :title="isStreamPaused ? '播放' : '暂停'">
          <i :class="isStreamPaused ? 'fas fa-play' : 'fas fa-pause'"></i>
        </button>

        <div class="volume-wrapper">
          <button class="top-btn" @click="toggleMute" :title="isMuted ? '取消静音' : '静音'">
            <i :class="volumeIcon"></i>
          </button>
          <div class="volume-slider-container" :style="{ width: volumeSliderVisible ? '72px' : '0' }">
            <input type="range" class="volume-slider" v-model.number="volumeLevel" min="0" max="1" step="0.01" @input="onVolumeChange">
          </div>
        </div>

        <button class="top-btn" @click="toggleStretchMode" :title="stretchTitle">
          <i :class="stretchIcon"></i>
        </button>

        <button class="top-btn" @click="toggleFullscreen" :title="isFullscreen ? '退出全屏' : '全屏'">
          <i :class="isFullscreen ? 'fas fa-compress' : 'fas fa-expand'"></i>
        </button>
      </div>
    </div>

    <div class="main-content" ref="mainContentRef" :class="{ 'fullscreen-mode': isFullscreen }">
      <div class="video-container" ref="videoContainerRef">
        <video ref="remoteVideoRef" playsinline autoplay :class="stretchClass" @click="handleClickVideo"></video>

        <div class="loading-indicator" v-if="showLoading">
          <div class="spinner">
            <div class="double-bounce1"></div>
            <div class="double-bounce2"></div>
          </div>
          <div class="loading-text">{{ loadingText }}</div>
        </div>

        <div class="pause-overlay" v-if="isStreamPaused">
          <i class="fas fa-pause-circle"></i>
        </div>

        <div class="stream-ended" v-if="streamEnded">
          <h2>直播已结束</h2>
          <p>主播已结束本次直播</p>
          <button @click="$emit('back')">离开直播间</button>
        </div>

        <button class="reconnect-btn" v-if="showReconnectBtn" @click="manualReconnect">
          <i class="fas fa-sync-alt"></i> 重新连接
        </button>

        <button class="exit-fullscreen-btn" v-if="isFullscreen" @click="toggleFullscreen" title="退出全屏">
          <i class="fas fa-compress"></i>
        </button>
      </div>

      <div class="chat-container" v-if="!isFullscreen">
        <div class="chat-header">
          <h3><i class="fas fa-comment-dots"></i> 直播互动</h3>
        </div>

        <div class="chat-messages" ref="chatMessagesRef">
          <div v-if="chatMessages.length === 0" class="no-messages">
            <i class="fas fa-comment"></i> 发送消息与主播和其他观众互动
          </div>
          <div v-for="(msg, idx) in chatMessages" :key="idx" class="message" :class="{ 'my-message': msg.isMyMessage }">
            <div
              class="message-avatar"
              :class="{ 'host-message': msg.isHost }"
              :style="getAvatarStyle(msg.username)"
            >
              <template v-if="!avatarCache[msg.username]">
                {{ getAvatarLetter(msg.username) }}
              </template>
            </div>
            <div class="message-content">
              <div class="message-username" :class="{ 'host-message': msg.isHost }">{{ msg.username }}{{ msg.isHost ? ' (主播)' : '' }}</div>
              <div class="message-text">{{ msg.text }}</div>
            </div>
          </div>
        </div>

        <div class="chat-input-area">
          <input type="text" v-model="chatInput" placeholder="按下Enter发送消息..." maxlength="200" @keypress="onChatKeypress">
          <button class="send-btn" @click="sendChatMessage"><i class="fas fa-paper-plane"></i></button>
        </div>
      </div>
    </div>

    <div class="stream-notice" v-if="noticeMessage">{{ noticeMessage }}</div>
    <div class="error-message" v-if="errorMessage">{{ errorMessage }}</div>
  </div>
</template>

<script setup>
import { ref, computed, reactive, onMounted, onUnmounted, nextTick, watch } from 'vue'
import { startHeartbeat, stopHeartbeat } from '@/js/common/online.js'
import { api } from '@/js/common/api-client.js'
import { getAccessToken as _getAccessToken, ensureAccessToken } from '@/js/common/token-manager.js'
import { createSfuRequester, createMediasoupDevice, createRecvTransport } from '@/composables/useSfuSession.js'

const props = defineProps({
  roomId: String
})

const emit = defineEmits(['back'])

function getAccessToken() { return _getAccessToken() }

const WS_BASE_URL = computed(() => `wss://${window.location.hostname}:8443/wss/live-stream`)

// SFU 架构开关：默认走 SFU（mediasoup）拉流；URL 加 ?mesh=1 回退旧的 P2P Mesh
const SFU_MODE = !new URLSearchParams(window.location.search).has('mesh')

const ICE_SERVERS = [
  { urls: 'stun:stun.l.google.com:19302' },
  { urls: 'stun:stun1.l.google.com:19302' },
  { urls: 'stun:stun2.l.google.com:19302' },
  { urls: 'stun:stun3.l.google.com:19302' },
  { urls: 'stun:stun4.l.google.com:19302' }
]

const VIEWER_BANDWIDTH_CONFIG = {
  MIN_BITRATE: 300 * 1024,
  MAX_BITRATE: 8000 * 1024,
  MONITOR_INTERVAL: 3000,
  REPORT_INTERVAL: 10000,
  LOSS_THRESHOLD_HIGH: 0.08,
  LOSS_THRESHOLD_MEDIUM: 0.04,
  RTT_THRESHOLD_HIGH: 250,
  RTT_THRESHOLD_MEDIUM: 150,
  BUFFER_LOW_LATENCY: 500,
  BUFFER_NORMAL: 1000,
  BUFFER_HIGH: 2000
}

const ConnectionState = { DISCONNECTED: 0, CONNECTING: 1, CONNECTED: 2, RECONNECTING: 3 }

const remoteVideoRef = ref(null)
const mainContentRef = ref(null)
const videoContainerRef = ref(null)
const chatMessagesRef = ref(null)

const currentUsername = ref('')
const hostUsername = ref('未知主播')
const roomTitle = ref('加载中...')
const streamDesc = ref('')
const viewerCount = ref(0)
const networkQuality = ref('good')
const bitrateDisplay = ref('--')
const networkQualityTooltip = ref('网络质量: 正在检测...')
const bitrateTooltip = ref('')
const showLoading = ref(true)
const loadingText = ref('正在连接直播画面...')
const isStreamPaused = ref(false)
const isMuted = ref(false)
const lastVolume = ref(1)
const volumeLevel = ref(1)
const volumeSliderVisible = ref(false)
const isFullscreen = ref(false)
const streamEnded = ref(false)
const showReconnectBtn = ref(false)
const chatInput = ref('')
const chatMessages = ref([])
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
const noticeMessage = ref('')
const errorMessage = ref('')

const stretchModes = ['contain', 'fill', 'cover']
const stretchIndex = ref(0)
const stretchClass = ref('')
const stretchTitle = ref('画面拉伸 (原始)')
const stretchIcon = ref('fas fa-expand-arrows-alt')

let socket = null
let peerConnection = null
let offerTimeout = null
let retryCount = 0
const MAX_RETRIES = 5
let iceCandidates = []
let connectionState = ConnectionState.DISCONNECTED
let isHostMicMuted = false
let isHostCameraOff = false
let bandwidthMonitorInterval = null
let lastBandwidthReportTime = 0
let lastFrameCanvas = null
let noticeTimer = null
let errorTimer = null

// SFU（mediasoup）拉流相关
let sfu = null
let sfuDevice = null
let sfuRecvTransport = null
let sfuConsumers = new Map() // producerId -> consumer
// 观众合流：video + audio 统一挂到同一个 MediaStream，避免各自覆盖 srcObject 造成黑屏
let sfuRemoteStream = null
let sfuInitialized = false
let lastSfuBytes = null
let lastSfuBytesTs = null

const networkStats = {
  totalReceived: 0,
  packetsLost: 0,
  totalPackets: 0,
  lastBitrate: 0,
  lastBytesReceived: 0,
  lastTimestamp: 0,
  rtt: 0,
  jitter: 0,
  frameRate: 0
}

const formattedViewerCount = computed(() => {
  return viewerCount.value > 1000 ? `${(viewerCount.value / 1000).toFixed(1)}k` : viewerCount.value
})

const volumeIcon = computed(() => {
  if (volumeLevel.value === 0 || isMuted.value) return 'fas fa-volume-mute'
  if (volumeLevel.value > 0.5) return 'fas fa-volume-up'
  return 'fas fa-volume-down'
})

function getCurrentUsername() {
  try {
    const token = getAccessToken()
    if (!token) return '匿名用户'
    const payload = token.split('.')[1]
    const decoded = JSON.parse(atob(payload))
    return decoded.sub || '匿名用户'
  } catch (e) {
    return '匿名用户'
  }
}

function showNotice(msg) {
  noticeMessage.value = msg
  clearTimeout(noticeTimer)
  noticeTimer = setTimeout(() => { noticeMessage.value = '' }, 3000)
}

function showError(msg) {
  errorMessage.value = msg
  clearTimeout(errorTimer)
  errorTimer = setTimeout(() => { errorMessage.value = '' }, 3000)
}

function initWebSocket() {
  if (connectionState === ConnectionState.CONNECTED || connectionState === ConnectionState.CONNECTING) return

  connectionState = ConnectionState.CONNECTING
  const wsUrl = `${WS_BASE_URL.value}?token=${getAccessToken()}`
  socket = new WebSocket(wsUrl)

  socket.onopen = () => {
    connectionState = ConnectionState.CONNECTED
    retryCount = 0
    showReconnectBtn.value = false
    joinRoom()
  }

  socket.onerror = (e) => {
    console.error('[sfu] socket error(连接错误):', e && e.message ? e.message : e)
    if (streamEnded.value) return
    if (connectionState !== ConnectionState.RECONNECTING) {
      showError('连接服务器失败')
      handleReconnect('onerror')
    }
  }

  socket.onclose = (event) => {
    console.warn(`[sfu] socket 关闭 code=${event.code} reason=${event.reason} wasClean=${event.wasClean}`)
    if (streamEnded.value) return
    connectionState = ConnectionState.DISCONNECTED
    if (event.code !== 1000 && connectionState !== ConnectionState.RECONNECTING) {
      handleReconnect()
    }
  }

  socket.onmessage = (event) => {
    try {
      const message = JSON.parse(event.data)
      handleLiveMessage(message)
    } catch (e) {
      console.error('解析直播消息失败:', e)
    }
  }
}

function joinRoom() {
  clearTimeout(offerTimeout)
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({
      type: 'join_room',
      roomId: props.roomId,
      username: currentUsername.value,
      reconnect: connectionState === ConnectionState.RECONNECTING
    }))
    socket.send(JSON.stringify({
      type: 'get_viewer_count',
      roomId: props.roomId
    }))
    // SFU 模式下无需发起 Mesh offer，也不启用 offer 超时（否则无人响应会触发重连循环）
    if (!SFU_MODE) startOfferTimeout()
  }
}

function startOfferTimeout() {
  clearTimeout(offerTimeout)
  offerTimeout = setTimeout(() => {
    if (streamEnded.value) return
    if (!peerConnection || !peerConnection.currentRemoteDescription) {
      if (retryCount < MAX_RETRIES) {
        retryCount++
        if (socket && socket.readyState === WebSocket.OPEN) {
          socket.send(JSON.stringify({
            type: 'request_offer',
            roomId: props.roomId,
            username: currentUsername.value,
            iceRestart: !!peerConnection
          }))
        }
        startOfferTimeout()
      } else {
        showError('等待主播响应超时')
        showLoading.value = false
        showReconnectBtn.value = true
        handleReconnect()
      }
    }
  }, 10000)
}

async function initWebRTC() {
  cleanupWebRTC()

  const configuration = {
    iceServers: ICE_SERVERS,
    iceTransportPolicy: 'all',
    iceCandidatePoolSize: 0,
    bundlePolicy: 'max-bundle',
    rtcpMuxPolicy: 'require'
  }

  peerConnection = new RTCPeerConnection(configuration)

  if (RTCRtpReceiver.getCapabilities) {
    try {
      const capabilities = RTCRtpReceiver.getCapabilities('video')
      if (capabilities) {
        const preferredOrder = ['video/H264', 'video/VP8', 'video/VP9']
        const sortedCodecs = preferredOrder
          .map(name => capabilities.codecs.find(c => c.mimeType === name && !c.mimeType.toLowerCase().includes('rtx') && !c.mimeType.toLowerCase().includes('fec')))
          .filter(Boolean)
        if (sortedCodecs.length > 0) {
          const transceiver = peerConnection.getTransceivers().find(t => t.receiver?.track?.kind === 'video')
          if (transceiver) {
            transceiver.setCodecPreferences(sortedCodecs)
          }
        }
      }
    } catch (e) { /* ignore */ }
  }

  peerConnection.onicecandidate = (event) => {
    if (event.candidate && socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({
        type: 'ice_candidate',
        roomId: props.roomId,
        username: currentUsername.value,
        data: event.candidate
      }))
    }
  }

  peerConnection.ontrack = (event) => {
    if (event.streams && event.streams.length > 0) {
      const stream = event.streams[0]
      stream.onremovetrack = () => {
        updateStreamStateUI()
        if (stream.getTracks().length === 0) {
          showNotice('主播已关闭所有媒体流')
        }
      }
      stream.onaddtrack = () => {
        updateStreamStateUI()
      }

      if (remoteVideoRef.value) {
        remoteVideoRef.value.srcObject = stream
      }
      showLoading.value = false
      showReconnectBtn.value = false
      clearTimeout(offerTimeout)
      retryCount = 0

      if (remoteVideoRef.value) {
        remoteVideoRef.value.onplaying = () => {
          adjustPlaybackBuffer(networkStats.rtt, networkStats.jitter)
          if (remoteVideoRef.value) remoteVideoRef.value.playbackRate = 1.0
          processCachedIceCandidates()
          updateStreamStateUI()
          startBandwidthMonitoring()
        }
      }
    }
  }

  peerConnection.onconnectionstatechange = () => {
    if (streamEnded.value) return
    switch (peerConnection?.connectionState) {
      case 'connected':
        connectionState = ConnectionState.CONNECTED
        showReconnectBtn.value = false
        break
      case 'disconnected':
      case 'failed':
        if (connectionState !== ConnectionState.RECONNECTING) {
          showError('与主播连接断开，正在尝试重新连接...')
          handleReconnect()
        }
        break
    }
  }

  peerConnection.oniceconnectionstatechange = () => {
    if (streamEnded.value) return
    if (peerConnection?.iceConnectionState === 'failed' && connectionState !== ConnectionState.RECONNECTING) {
      showError('ICE连接失败，正在尝试重新连接...')
      handleReconnect()
    }
  }
}

function cleanupWebRTC() {
  if (peerConnection) {
    peerConnection.close()
    peerConnection = null
  }
  iceCandidates = []
}

function cleanupConnections() {
  if (socket) {
    // 带 1000 正常码关闭：避免无参 close 产生 1005 被 onclose 误判为异常而触发重连循环
    socket.close(1000, 'cleanup')
    socket = null
  }
  closeSfuResources()
  if (peerConnection) {
    peerConnection.close()
    peerConnection = null
  }
  clearTimeout(offerTimeout)
  if (bandwidthMonitorInterval) {
    clearInterval(bandwidthMonitorInterval)
    bandwidthMonitorInterval = null
  }
  iceCandidates = []
  if (remoteVideoRef.value) {
    remoteVideoRef.value.srcObject = null
  }
}

async function performFullReconnect() {
  connectionState = ConnectionState.RECONNECTING
  cleanupConnections()
  await initWebRTC()
  initWebSocket()
}

function manualReconnect() {
  if (connectionState === ConnectionState.RECONNECTING) return
  showReconnectBtn.value = false
  showLoading.value = true
  retryCount = 0
  performFullReconnect()
}

function handleReconnect(source) {
  if (streamEnded.value) return
  if (connectionState === ConnectionState.RECONNECTING || retryCount >= MAX_RETRIES) {
    if (retryCount >= MAX_RETRIES) {
      showLoading.value = false
      showReconnectBtn.value = true
    }
    return
  }

  console.warn(`[sfu] handleReconnect 触发, source=${source || '未知'} (在房间:${!!(socket && socket.readyState === WebSocket.OPEN)}, retry=${retryCount})`)
  connectionState = ConnectionState.RECONNECTING

  if (peerConnection && iceCandidates.length >= 0) {
    try {
      showLoading.value = true
      showNotice('正在尝试 ICE 重启...')
      if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({
          type: 'request_offer',
          roomId: props.roomId,
          username: currentUsername.value,
          iceRestart: true
        }))
      }
      const delay = Math.min(3000 * Math.pow(2, retryCount), 30000)
      setTimeout(() => {
        if (streamEnded.value) return
        if (connectionState !== ConnectionState.CONNECTED) {
          retryCount++
          performFullReconnect()
        }
      }, delay)
      return
    } catch (e) { /* fall through */ }
  }

  const delay = Math.min(3000 * Math.pow(2, retryCount), 30000)
  cleanupConnections()
  showLoading.value = true
  setTimeout(() => {
    if (streamEnded.value) return
    if (connectionState !== ConnectionState.CONNECTED) {
      retryCount++
      performFullReconnect()
    }
  }, delay)
}

function startBandwidthMonitoring() {
  if (bandwidthMonitorInterval) clearInterval(bandwidthMonitorInterval)

  bandwidthMonitorInterval = setInterval(async () => {
    // SFU 模式：用 mediasoup Consumer 的统计替代 RTCPeerConnection.getStats
    if (SFU_MODE) {
      monitorSfuNetworkQuality()
      return
    }
    if (!peerConnection) return
    try {
      const stats = await peerConnection.getStats()
      let currentBitrate = 0
      let packetsLost = 0
      let totalPackets = 0
      let jitter = 0
      let rtt = 0
      let frameRate = 0

      stats.forEach(report => {
        if (report.type === 'inbound-rtp' && report.kind === 'video') {
          packetsLost = report.packetsLost || 0
          totalPackets = report.packetsReceived || 0
          const bytesReceived = report.bytesReceived || 0
          const now = performance.now()
          if (networkStats.lastTimestamp && networkStats.lastBytesReceived) {
            const timeDiff = (now - networkStats.lastTimestamp) / 1000
            const bytesDiff = bytesReceived - networkStats.lastBytesReceived
            currentBitrate = (bytesDiff * 8) / timeDiff
          }
          networkStats.lastBytesReceived = bytesReceived
          networkStats.lastTimestamp = now
        }
        if (report.type === 'remote-inbound-rtp' && report.kind === 'video') {
          rtt = report.roundTripTime || 0
          jitter = report.jitter || 0
        }
        if (report.type === 'track' && report.trackIdentifier === 'video') {
          frameRate = report.framesPerSecond || 0
        }
      })

      const lossRate = totalPackets > 0 ? packetsLost / totalPackets : 0
      networkStats.packetsLost = packetsLost
      networkStats.totalPackets = totalPackets
      networkStats.lastBitrate = currentBitrate
      networkStats.rtt = rtt
      networkStats.jitter = jitter
      networkStats.frameRate = frameRate

      updateNetworkQualityIndicator(lossRate, rtt, currentBitrate)
      updateBitrateDisplay(currentBitrate, lossRate, rtt)
      adjustPlaybackBuffer(rtt, jitter)

      const now = Date.now()
      if (now - lastBandwidthReportTime > VIEWER_BANDWIDTH_CONFIG.REPORT_INTERVAL) {
        sendBandwidthReport(lossRate, rtt, currentBitrate, frameRate)
        lastBandwidthReportTime = now
        adjustPlaybackStrategy(lossRate, rtt, frameRate)
      }
    } catch (error) {
      console.error('带宽监测失败:', error)
    }
  }, VIEWER_BANDWIDTH_CONFIG.MONITOR_INTERVAL)
}

function sendBandwidthReport(lossRate, rtt, bitrate, frameRate) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({
      type: 'bandwidth_report',
      roomId: props.roomId,
      lossRate: lossRate,
      rtt: rtt,
      bitrate: bitrate,
      frameRate: frameRate,
      timestamp: Date.now()
    }))
  }
}

// SFU 模式网络质量/码率监测：基于 mediasoup Consumer 的入站统计
async function monitorSfuNetworkQuality() {
  const consumer = sfuConsumers.size > 0 ? sfuConsumers.values().next().value : null
  if (!consumer) return
  try {
    const stats = await consumer.getStats()
    let bytesReceived = 0
    let packetsReceived = 0
    let packetsLost = 0
    let currentBitrate = 0
    stats.forEach(report => {
      if (report.type === 'inbound-rtp' && report.kind === 'video') {
        bytesReceived = report.bytesReceived || 0
        packetsReceived = report.packetsReceived || 0
        packetsLost = report.packetsLost || 0
      }
    })
    const now = performance.now()
    if (lastSfuBytesTs && lastSfuBytes !== null && bytesReceived >= lastSfuBytes) {
      const dt = (now - lastSfuBytesTs) / 1000
      if (dt > 0) currentBitrate = ((bytesReceived - lastSfuBytes) * 8) / dt
    }
    lastSfuBytes = bytesReceived
    lastSfuBytesTs = now

    const lossRate = packetsReceived + packetsLost > 0 ? packetsLost / (packetsReceived + packetsLost) : 0
    updateNetworkQualityIndicator(lossRate, 0, currentBitrate)
    updateBitrateDisplay(currentBitrate, lossRate, 0)
  } catch (e) {
    // consumer 可能已关闭，忽略
  }
}

function adjustPlaybackBuffer(rtt, jitter) {
  if (!remoteVideoRef.value) return
  const totalLatency = rtt + jitter * 2
  if (totalLatency > 300) {
    remoteVideoRef.value.bufferSize = VIEWER_BANDWIDTH_CONFIG.BUFFER_HIGH
  } else if (totalLatency > 150) {
    remoteVideoRef.value.bufferSize = VIEWER_BANDWIDTH_CONFIG.BUFFER_NORMAL
  } else {
    remoteVideoRef.value.bufferSize = VIEWER_BANDWIDTH_CONFIG.BUFFER_LOW_LATENCY
  }
}

function updateNetworkQualityIndicator(lossRate, rtt = 0, bitrate = 0) {
  let quality, tooltip = '网络质量: '
  if (lossRate > VIEWER_BANDWIDTH_CONFIG.LOSS_THRESHOLD_HIGH || rtt > VIEWER_BANDWIDTH_CONFIG.RTT_THRESHOLD_HIGH) {
    quality = 'poor'
    tooltip += `差 (丢包率: ${(lossRate * 100).toFixed(1)}%, RTT: ${rtt.toFixed(0)}ms)`
  } else if (lossRate > VIEWER_BANDWIDTH_CONFIG.LOSS_THRESHOLD_MEDIUM || rtt > VIEWER_BANDWIDTH_CONFIG.RTT_THRESHOLD_MEDIUM) {
    quality = 'average'
    tooltip += `一般 (丢包率: ${(lossRate * 100).toFixed(1)}%, RTT: ${rtt.toFixed(0)}ms)`
  } else {
    quality = 'good'
    tooltip += `良好 (丢包率: ${(lossRate * 100).toFixed(1)}%, RTT: ${rtt.toFixed(0)}ms)`
  }
  tooltip += `, 比特率: ${(bitrate / 1024).toFixed(1)}kbps`
  networkQuality.value = quality
  networkQualityTooltip.value = tooltip
}

function updateBitrateDisplay(bitrate, lossRate, rtt) {
  const bitrateKbps = (bitrate / 1024)
  bitrateDisplay.value = bitrateKbps.toFixed(0)
  const lossPercent = (lossRate * 100).toFixed(1)
  bitrateTooltip.value = `当前码率: ${bitrateKbps.toFixed(0)} kbps | 丢包率: ${lossPercent}% | RTT: ${rtt.toFixed(0)}ms`
}

function adjustPlaybackStrategy(lossRate, rtt, frameRate) {
  if (!remoteVideoRef.value?.srcObject) return
  try {
    if (lossRate > 0.1 || rtt > 300) {
      requestLowerQualityStream()
    }
    if (frameRate < 15) {
      adjustDecoderPreference('H264')
    }
  } catch (error) {
    console.error('调整播放策略失败:', error)
  }
}

function requestLowerQualityStream() {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({
      type: 'quality_preference',
      roomId: props.roomId,
      preference: 'lower',
      reason: 'poor_network',
      timestamp: Date.now()
    }))
  }
}

async function adjustDecoderPreference(preferredCodec) {
  if (!peerConnection) return
  try {
    const transceiver = peerConnection.getTransceivers().find(t => t.receiver?.track?.kind === 'video')
    if (transceiver && transceiver.sender && transceiver.sender.track) {
      const params = transceiver.sender.getParameters()
      if (params.codecs) {
        params.codecs.sort((a, b) => {
          if (a.mimeType.includes(preferredCodec)) return -1
          if (b.mimeType.includes(preferredCodec)) return 1
          return 0
        })
        await transceiver.sender.setParameters(params)
      }
    }
  } catch (error) {
    console.error('调整解码器失败:', error)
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
      case 'joined_room':
        handleJoinedRoom(message)
        break
      case 'offer':
        handleOffer(message)
        break
      case 'ice_candidate':
        handleIceCandidate(message)
        break
      case 'stream_ended':
        handleStreamEnded()
        break
      case 'chat_message':
        handleChatMessage(message)
        break
      case 'stream_state':
        handleStreamState(message)
        break
      case 'viewer_count':
        updateViewerCount(message.count)
        break
      case 'error':
        handleErrorMessage(message)
        break
    }
  } catch (error) {
    console.error('处理直播消息失败:', error)
  }
}

async function handleOffer(message) {
  try {
    if (!peerConnection) {
      await initWebRTC()
    }
    await peerConnection.setRemoteDescription(new RTCSessionDescription(message.data))
    processCachedIceCandidates()
    const answer = await peerConnection.createAnswer()
    await peerConnection.setLocalDescription(answer)
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({
        type: 'answer',
        roomId: props.roomId,
        username: currentUsername.value,
        data: answer
      }))
    }
  } catch (error) {
    if (streamEnded.value) return
    showError('连接直播失败:' + error.message)
    handleReconnect()
  }
}

async function handleIceCandidate(message) {
  try {
    if (peerConnection) {
      if (peerConnection.remoteDescription) {
        if (iceCandidates.length > 0) {
          processCachedIceCandidates()
        }
        await peerConnection.addIceCandidate(new RTCIceCandidate(message.data))
      } else {
        if (iceCandidates.length < 20) {
          iceCandidates.push(message.data)
        }
      }
    }
  } catch (error) {
    console.error('添加ICE候选失败:', error)
  }
}

function processCachedIceCandidates() {
  if (iceCandidates.length > 0 && peerConnection && peerConnection.remoteDescription) {
    iceCandidates.forEach(candidate => {
      peerConnection.addIceCandidate(new RTCIceCandidate(candidate)).catch(e => {})
    })
    iceCandidates = []
  }
}

function handleJoinedRoom(message) {
  roomTitle.value = message.title || '观看直播'
  hostUsername.value = message.host || '主播用户名'
  streamDesc.value = message.description || ''
  if (message.viewers !== undefined) {
    updateViewerCount(message.viewers)
  }
  if (isStreamPaused.value) {
    showLoading.value = false
    isStreamPaused.value = false
  }
  // SFU 模式：入房后初始化接收 transport 并订阅现有 Producer
  if (SFU_MODE) {
    initSfuViewer()
    return
  }
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({
      type: 'request_offer',
      roomId: props.roomId,
      username: currentUsername.value
    }))
  }
  startOfferTimeout()
}

// ==================== SFU 拉流（mediasoup consumer）====================

function handleSfuEvent(message) {
  const { sfuEvent, data } = message
  switch (sfuEvent) {
    case 'new_producer':
      // 主播开播新流：直接订阅
      if (data && data.producerId) consumeSfuProducer(data)
      break
    case 'stream_ended':
      // 由 Spring 广播的 stream_ended 消息统一收尾，此处避免重复处理
      break
    default:
      break
  }
}

async function initSfuViewer() {
  console.log(`[sfu] initSfuViewer 被调用 (sfuInitialized=${sfuInitialized}, transport=${sfuRecvTransport ? sfuRecvTransport.connectionState : '无'})`)
  if (!socket || socket.readyState !== WebSocket.OPEN) return
  // 已初始化且 transport 仍活跃则跳过（避免重连/重复入房时重复建链）
  if (sfuInitialized && sfuRecvTransport && sfuRecvTransport.connectionState !== 'closed') return
  closeSfuResources()
  try {
    sfu = createSfuRequester({ socket, roomId: props.roomId })
    sfuDevice = await createMediasoupDevice(sfu)
    sfuRecvTransport = await createRecvTransport(sfu, sfuDevice)
    sfuInitialized = true
    console.log(`[sfu] 观众 transport 已创建，等待 ICE/DTLS`)

    // 拉取当前房间内所有 Producer（晚进房也能看到已开播画面）
    const { producers } = await sfu.request('get_producers')
    producers.forEach(producer => consumeSfuProducer(producer))
  } catch (error) {
    console.error('[sfu] 观众拉流初始化失败:', error)
    showError('连接直播失败:' + error.message)
  }
}

async function consumeSfuProducer(info) {
  if (!sfuInitialized || sfuConsumers.has(info.id)) return
  try {
    const { id, producerId, kind, rtpParameters } = await sfu.request('consume', {
      transportId: sfuRecvTransport.id,
      producerId: info.id,
      rtpCapabilities: sfuDevice.rtpCapabilities
    })
    const consumer = await sfuRecvTransport.consume({ id, producerId, kind, rtpParameters })
    sfuConsumers.set(info.id, consumer)

    // 音视频轨合并进同一个 MediaStream（同 kind 的旧轨先移除，避免重复叠加）；
    // 切勿每路 consumer 各自 new MediaStream 覆盖 srcObject，否则 video 元素最终只绑到音频轨 -> 黑屏
    if (!sfuRemoteStream) sfuRemoteStream = new MediaStream()
    sfuRemoteStream.getTracks()
      .filter(t => t.kind === consumer.track.kind)
      .forEach(t => sfuRemoteStream.removeTrack(t))
    sfuRemoteStream.addTrack(consumer.track)
    if (remoteVideoRef.value) {
      remoteVideoRef.value.srcObject = sfuRemoteStream
      showLoading.value = false
      showReconnectBtn.value = false
      clearTimeout(offerTimeout)
      retryCount = 0
      remoteVideoRef.value.play().catch(() => {})
    }

    await consumer.resume()
    console.log(`[sfu] consumer resume 完成 kind=${kind} paused=${consumer.paused} muted=${consumer.track.muted}`)
    console.log(`[sfu] consumer 成功 kind=${kind} track.readyState=${consumer.track.readyState} muted=${consumer.track.muted}`)
    // ---- 黑屏诊断：3 秒后检查 video 元素是否出帧 ----
    setTimeout(async () => {
      const v = remoteVideoRef.value
      if (!v) return
      if (v.videoWidth > 0 && v.videoHeight > 0) {
        console.log(`[sfu] 画面已出帧 ${v.videoWidth}x${v.videoHeight}`)
      } else {
        // 硬数据：consumer 实际收到的字节（>0 说明服务端在转发，问题在前端；=0 说明没收到媒体）
        let bytesReceived = -1
        try {
          const stats = await consumer.getStats()
          const first = Array.isArray(stats) ? stats[0] : stats
          bytesReceived = first ? first.bytesReceived ?? first.bytesSent ?? -1 : -1
        } catch (e) {}
        console.warn(`[sfu] video 元素无帧 (readyState=${v.readyState}, paused=${v.paused}, display=${v.style.display}, videoW=${v.videoWidth}, srcObject 有 videoTrack=${!!(v.srcObject && v.srcObject.getVideoTracks().length > 0)}, consumerBytes=${bytesReceived}, consumerTrackMuted=${consumer.track.muted})`)
      }
    }, 3000)
    startBandwidthMonitoring()

    consumer.on('close', () => {
      sfuConsumers.delete(info.id)
      if (sfuConsumers.size === 0 && !streamEnded.value) {
        showNotice('主播已关闭画面')
      }
    })
  } catch (error) {
    console.error('[sfu] 订阅 Producer 失败:', info?.id, error)
  }
}

function closeSfuResources() {
  sfuConsumers.forEach(consumer => {
    try { consumer.close() } catch (e) { /* ignore */ }
  })
  sfuConsumers.clear()
  if (sfuRecvTransport) {
    try { sfuRecvTransport.close() } catch (e) { /* ignore */ }
    sfuRecvTransport = null
  }
  if (sfuRemoteStream) {
    sfuRemoteStream.getTracks().forEach(t => t.stop())
    sfuRemoteStream = null
  }
  if (remoteVideoRef.value) remoteVideoRef.value.srcObject = null
  sfuDevice = null
  sfu = null
  sfuInitialized = false
  lastSfuBytes = null
  lastSfuBytesTs = null
}

function handleStreamEnded() {
  streamEnded.value = true
  connectionState = ConnectionState.DISCONNECTED
  closeSfuResources()
  if (peerConnection) {
    peerConnection.close()
    peerConnection = null
  }
  if (bandwidthMonitorInterval) {
    clearInterval(bandwidthMonitorInterval)
    bandwidthMonitorInterval = null
  }
  clearTimeout(offerTimeout)
  if (socket) {
    socket.close(1000, '直播已结束')
    socket = null
  }
  showLoading.value = false
  showReconnectBtn.value = false
}

function handleErrorMessage(message) {
  const msg = (message.message || '').toLowerCase()
  if (msg.includes('房间不存在') || msg.includes('room not exist') || msg.includes('room not found') || msg.includes('直播已结束')) {
    handleStreamEnded()
    return
  }
  showError(message.message)
}

function handleStreamState(message) {
  isHostMicMuted = message.isMicMuted
  isHostCameraOff = message.isCameraOff
  updateStreamStateUI()
}

function updateStreamStateUI() {
  if (!remoteVideoRef.value) return
  const stream = remoteVideoRef.value.srcObject
  const hasVideo = stream && stream.getVideoTracks().length > 0

  if (isHostCameraOff || !hasVideo) {
    remoteVideoRef.value.style.display = 'none'
    if (isHostCameraOff) showNotice('主播已关闭屏幕共享')
  } else {
    remoteVideoRef.value.style.display = ''
    remoteVideoRef.value.play().catch(() => {})
  }
  if (isHostMicMuted) {
    showNotice('主播已关闭音频')
  }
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
    username: currentUsername.value
  }
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify(message))
    fetchAvatar(currentUsername.value)
    chatMessages.value.push({
      username: currentUsername.value,
      text: text,
      isHost: false,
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
  }
}

function onChatKeypress(e) {
  if (e.key === 'Enter') sendChatMessage()
}

async function toggleStreamPause() {
  if (isStreamPaused.value) {
    await resumeStream()
  } else {
    await pauseStream()
  }
}

async function pauseStream() {
  try {
    captureLastFrame()
    if (remoteVideoRef.value) remoteVideoRef.value.pause()
    // SFU 模式：暂停即暂停全部 consumer
    if (SFU_MODE) {
      sfuConsumers.forEach(c => { try { c.pause() } catch (e) { /* ignore */ } })
    }
    if (peerConnection) {
      peerConnection.close()
      peerConnection = null
    }
    if (bandwidthMonitorInterval) {
      clearInterval(bandwidthMonitorInterval)
      bandwidthMonitorInterval = null
    }
    isStreamPaused.value = true
    showNotice('直播已暂停')
  } catch (error) {
    console.error('暂停流失败:', error)
    showError('暂停失败')
  }
}

function captureLastFrame() {
  const video = remoteVideoRef.value
  if (!video || !video.videoWidth || !video.videoHeight) return
  if (!lastFrameCanvas) {
    lastFrameCanvas = document.createElement('canvas')
    lastFrameCanvas.style.display = 'none'
    document.body.appendChild(lastFrameCanvas)
  }
  lastFrameCanvas.width = video.videoWidth
  lastFrameCanvas.height = video.videoHeight
  const ctx = lastFrameCanvas.getContext('2d')
  ctx.drawImage(video, 0, 0, lastFrameCanvas.width, lastFrameCanvas.height)
  video.style.backgroundImage = `url(${lastFrameCanvas.toDataURL()})`
  video.style.backgroundSize = 'cover'
  video.style.backgroundPosition = 'center'
}

async function resumeStream() {
  try {
    if (remoteVideoRef.value) {
      remoteVideoRef.value.style.backgroundImage = ''
    }
    // SFU 模式：恢复即续播全部 consumer，无需重建信令链路
    if (SFU_MODE) {
      sfuConsumers.forEach(c => { try { c.resume() } catch (e) { /* ignore */ } })
      if (remoteVideoRef.value) {
        remoteVideoRef.value.play().catch(() => {})
      }
      showLoading.value = false
      isStreamPaused.value = false
      showNotice('正在恢复直播...')
      return
    }
    await initWebRTC()
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({
        type: 'request_offer',
        roomId: props.roomId,
        username: currentUsername.value
      }))
    }
    showLoading.value = true
    isStreamPaused.value = false
    showNotice('正在恢复直播...')
  } catch (error) {
    console.error('恢复流失败:', error)
    showError('恢复失败')
  }
}

function toggleMute() {
  const video = remoteVideoRef.value
  if (!video) return
  if (isMuted.value) {
    video.volume = lastVolume.value
    volumeLevel.value = lastVolume.value
    isMuted.value = false
    showNotice(`音量已恢复: ${Math.round(lastVolume.value * 100)}%`)
  } else {
    lastVolume.value = video.volume
    video.volume = 0
    volumeLevel.value = 0
    isMuted.value = true
    showNotice('已静音')
  }
}

function onVolumeChange() {
  const video = remoteVideoRef.value
  if (!video) return
  video.volume = volumeLevel.value
  if (volumeLevel.value === 0) {
    isMuted.value = true
  } else {
    isMuted.value = false
    lastVolume.value = volumeLevel.value
  }
  if (Math.abs(volumeLevel.value - lastVolume.value) > 0.1 || volumeLevel.value === 0) {
    showNotice(`音量: ${Math.round(volumeLevel.value * 100)}%`)
  }
}

function toggleStretchMode() {
  stretchIndex.value = (stretchIndex.value + 1) % stretchModes.length
  const mode = stretchModes[stretchIndex.value]
  stretchClass.value = ''
  if (mode === 'fill') {
    stretchClass.value = 'stretch-fill'
    stretchTitle.value = '画面拉伸 (填充)'
    showNotice('画面模式: 填充')
  } else if (mode === 'cover') {
    stretchClass.value = 'stretch-cover'
    stretchTitle.value = '画面拉伸 (裁剪)'
    showNotice('画面模式: 裁剪')
  } else {
    stretchTitle.value = '画面拉伸 (原始)'
    showNotice('画面模式: 原始比例')
  }
  if (mode === 'contain') {
    stretchIcon.value = 'fas fa-expand-arrows-alt'
  } else if (mode === 'fill') {
    stretchIcon.value = 'fas fa-arrows-alt'
  } else {
    stretchIcon.value = 'fas fa-arrows-to-dot'
  }
}

function toggleFullscreen() {
  const target = mainContentRef.value
  if (!target) return
  if (!document.fullscreenElement) {
    if (target.requestFullscreen) target.requestFullscreen()
    else if (target.webkitRequestFullscreen) target.webkitRequestFullscreen()
    else if (target.mozRequestFullScreen) target.mozRequestFullScreen()
    else if (target.msRequestFullscreen) target.msRequestFullscreen()
  } else {
    if (document.exitFullscreen) document.exitFullscreen()
    else if (document.webkitExitFullscreen) document.webkitExitFullscreen()
    else if (document.mozCancelFullScreen) document.mozCancelFullScreen()
    else if (document.msExitFullscreen) document.msExitFullscreen()
  }
}

function updateFullscreenButton() {
  isFullscreen.value = !!document.fullscreenElement
}

function handleKeydown(e) {
  if (e.key === 'ArrowUp') {
    e.preventDefault()
    volumeLevel.value = Math.min((remoteVideoRef.value?.volume || 0) + 0.1, 1)
    onVolumeChange()
  }
  if (e.key === 'ArrowDown') {
    e.preventDefault()
    volumeLevel.value = Math.max((remoteVideoRef.value?.volume || 0) - 0.1, 0)
    onVolumeChange()
  }
  if (e.key === 'm' || e.key === 'M') {
    e.preventDefault()
    toggleMute()
  }
}

function handleVisibilityChange() {
  if (streamEnded.value) return
  // SFU 模式下媒体不依赖页面可见性，且在 SFU 中 peerConnection 恒为 null，
  // 若沿用下方逻辑会导致每次切回标签页都触发一次无意义重连
  if (SFU_MODE) return
  if (document.visibilityState === 'visible' && (!peerConnection || peerConnection.connectionState !== 'connected')) {
    handleReconnect()
  }
}

function handleOnline() {
  if (streamEnded.value) return
  if (connectionState !== ConnectionState.CONNECTED) {
    showNotice('网络已恢复，尝试重新连接...')
    manualReconnect()
  }
}

function handleOffline() {
  showError('网络连接已断开')
}

function handleClickVideo() {
  if (!showLoading.value) {
    toggleStreamPause()
  }
}

function handleClickOutsideVolume(e) {
  const volumeWrapper = document.querySelector('.volume-wrapper')
  if (volumeWrapper && !volumeWrapper.contains(e.target)) {
    volumeSliderVisible.value = false
  }
}

onMounted(async () => {
  // accessToken 仅存内存，刷新后为空；需经 refreshToken(HttpOnly Cookie) 静默换取
  if (!getAccessToken() && !await ensureAccessToken()) {
    window.location.href = 'login.html'
    return
  }
  startHeartbeat()
  currentUsername.value = getCurrentUsername()
  showLoading.value = true
  initWebSocket()

  document.addEventListener('fullscreenchange', updateFullscreenButton)
  document.addEventListener('webkitfullscreenchange', updateFullscreenButton)
  document.addEventListener('mozfullscreenchange', updateFullscreenButton)
  document.addEventListener('MSFullscreenChange', updateFullscreenButton)
  document.addEventListener('keydown', handleKeydown)
  document.addEventListener('visibilitychange', handleVisibilityChange)
  window.addEventListener('online', handleOnline)
  window.addEventListener('offline', handleOffline)
  document.addEventListener('click', handleClickOutsideVolume)

  if ('ontouchstart' in window) {
    volumeSliderVisible.value = true
  }
})

onUnmounted(() => {
  stopHeartbeat()
  cleanupConnections()
  if (lastFrameCanvas) {
    lastFrameCanvas.remove()
    lastFrameCanvas = null
  }
  clearTimeout(noticeTimer)
  clearTimeout(errorTimer)

  document.removeEventListener('fullscreenchange', updateFullscreenButton)
  document.removeEventListener('webkitfullscreenchange', updateFullscreenButton)
  document.removeEventListener('mozfullscreenchange', updateFullscreenButton)
  document.removeEventListener('MSFullscreenChange', updateFullscreenButton)
  document.removeEventListener('keydown', handleKeydown)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  window.removeEventListener('online', handleOnline)
  window.removeEventListener('offline', handleOffline)
  document.removeEventListener('click', handleClickOutsideVolume)
})
</script>

<style scoped>
.viewer-page {
  --primary-color: #00b578;
  --primary-dark: #009a64;
  --primary-light: #e8f5e9;
  --primary-bg: #f0faf4;
  --accent-color: #00c853;
  --bg-body: #f5f9f5;
  --bg-white: #ffffff;
  --bg-hover: #f0f0f0;
  --text-primary: #333333;
  --text-secondary: #666666;
  --text-light: #999999;
  --border-color: #e0e0e0;
  --border-light: #f0f0f0;
  --error-color: #f44336;
  --success-color: #4caf50;
  --warning-color: #ff9800;
  --shadow: 0 2px 8px rgba(0, 0, 0, 0.1);
  --shadow-hover: 0 4px 16px rgba(0, 0, 0, 0.1);
  --transition: all 0.3s ease;
  --radius: 8px;

  font-family: 'Segoe UI', 'Noto Sans SC', -apple-system, sans-serif;
  background-color: var(--bg-body);
  color: var(--text-primary);
  height: 100%;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.top-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 56px;
  padding: 0 16px;
  background: var(--bg-white);
  border-bottom: 1px solid var(--border-color);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
  z-index: 100;
  flex-shrink: 0;
  user-select: none;
}

.top-bar-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  flex: 1;
}

.top-bar-right {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.top-btn {
  background: none;
  border: none;
  width: 34px;
  height: 34px;
  border-radius: var(--radius);
  color: var(--text-secondary);
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: var(--transition);
  font-size: 0.95rem;
}

.top-btn:hover {
  background: var(--bg-hover);
  color: var(--primary-color);
}

.top-btn.active {
  color: var(--primary-color);
  background: var(--primary-light);
}

.room-info {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 0;
  overflow: hidden;
}

.live-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border-radius: 3px;
  background: #fa3c3c;
  color: #fff;
  font-size: 0.75rem;
  font-weight: 600;
  flex-shrink: 0;
  letter-spacing: 0.5px;
}

.live-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #fff;
  animation: livePulse 1.5s infinite;
}

@keyframes livePulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.3; }
}

.room-title {
  font-size: 1rem;
  font-weight: 600;
  color: var(--text-primary);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.stream-desc {
  font-size: 0.8rem;
  color: var(--text-light);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 200px;
}

.room-divider {
  color: var(--border-color);
  font-size: 0.85rem;
  flex-shrink: 0;
}

.host-name {
  font-size: 0.85rem;
  color: var(--text-light);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.metric-item {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 10px;
  border-radius: var(--radius);
  font-size: 0.8rem;
  color: var(--text-secondary);
  cursor: default;
  transition: var(--transition);
}

.metric-item i {
  font-size: 0.8rem;
  color: var(--text-light);
}

.quality-dot {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  transition: var(--transition);
}

.quality-dot.good {
  background: var(--success-color);
  box-shadow: 0 0 6px var(--success-color);
}

.quality-dot.average {
  background: var(--warning-color);
  box-shadow: 0 0 6px var(--warning-color);
}

.quality-dot.poor {
  background: var(--error-color);
  box-shadow: 0 0 6px var(--error-color);
}

.bitrate-metric {
  font-family: 'Courier New', monospace;
  font-size: 0.78rem;
}

.bitrate-metric .unit {
  font-size: 0.65rem;
  opacity: 0.6;
}

.volume-wrapper {
  display: flex;
  align-items: center;
  position: relative;
}

.volume-slider-container {
  width: 0;
  overflow: hidden;
  transition: width 0.25s ease;
  margin-left: 4px;
}

.volume-wrapper:hover .volume-slider-container {
  width: 72px;
}

.volume-slider {
  -webkit-appearance: none;
  appearance: none;
  width: 100%;
  height: 4px;
  border-radius: 2px;
  background: var(--border-color);
  outline: none;
  opacity: 0;
  transition: opacity 0.2s ease;
}

.volume-wrapper:hover .volume-slider {
  opacity: 1;
}

.volume-slider::-webkit-slider-thumb {
  -webkit-appearance: none;
  appearance: none;
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: var(--primary-color);
  cursor: pointer;
  transition: var(--transition);
  box-shadow: 0 0 4px rgba(0, 181, 120, 0.4);
}

.volume-slider::-webkit-slider-thumb:hover {
  transform: scale(1.2);
  box-shadow: 0 0 8px rgba(0, 181, 120, 0.6);
}

.volume-slider::-moz-range-thumb {
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: var(--primary-color);
  cursor: pointer;
  border: none;
  transition: var(--transition);
}

.main-content {
  display: flex;
  height: calc(100% - 56px);
  position: relative;
  flex: 1;
}

.main-content.fullscreen-mode {
  height: 100%;
}

.video-container {
  flex: 1;
  position: relative;
  background-color: #000;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  min-width: 0;
}

video {
  width: 100%;
  height: 100%;
  object-fit: contain;
  background-color: #000;
  transition: all 0.3s ease;
  display: block;
}

video.stretch-fill {
  object-fit: fill;
}

video.stretch-cover {
  object-fit: cover;
}

.loading-indicator {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.85);
  z-index: 5;
}

.loading-text {
  margin-top: 20px;
  color: #ccc;
  font-size: 1rem;
  animation: fadeInOut 1.5s infinite alternate;
}

@keyframes fadeInOut {
  0% { opacity: 0.6; }
  100% { opacity: 1; }
}

.spinner {
  width: 48px;
  height: 48px;
  position: relative;
}

.double-bounce1, .double-bounce2 {
  width: 100%;
  height: 100%;
  border-radius: 50%;
  background-color: var(--primary-color);
  opacity: 0.5;
  position: absolute;
  top: 0;
  left: 0;
  animation: sk-bounce 2.0s infinite ease-in-out;
}

.double-bounce2 {
  animation-delay: -1.0s;
}

@keyframes sk-bounce {
  0%, 100% { transform: scale(0); }
  50% { transform: scale(1); }
}

.pause-overlay {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.5);
  z-index: 6;
  pointer-events: none;
}

.pause-overlay i {
  font-size: 4rem;
  color: rgba(255, 255, 255, 0.7);
  animation: fadeIn 0.3s ease;
}

@keyframes fadeIn {
  from { opacity: 0; transform: scale(0.8); }
  to { opacity: 1; transform: scale(1); }
}

.stream-ended {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: rgba(0, 0, 0, 0.88);
  color: white;
  z-index: 20;
  text-align: center;
  padding: 20px;
}

.stream-ended h2 {
  font-size: 1.4rem;
  margin-bottom: 8px;
}

.stream-ended p {
  margin-bottom: 20px;
  color: #aaa;
}

.stream-ended button {
  background: var(--primary-color);
  border: none;
  padding: 10px 24px;
  border-radius: var(--radius);
  color: white;
  cursor: pointer;
  transition: var(--transition);
}

.stream-ended button:hover {
  background: var(--primary-dark);
  transform: translateY(-1px);
  box-shadow: var(--shadow);
}

.reconnect-btn {
  position: absolute;
  bottom: 60px;
  left: 50%;
  transform: translateX(-50%);
  padding: 8px 20px;
  background: var(--primary-color);
  color: white;
  border: none;
  border-radius: 20px;
  cursor: pointer;
  z-index: 30;
  font-size: 0.85rem;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.3);
  display: flex;
  align-items: center;
  gap: 6px;
}

.reconnect-btn:hover {
  background: var(--primary-dark);
}

.exit-fullscreen-btn {
  position: absolute;
  top: 12px;
  right: 12px;
  width: 40px;
  height: 40px;
  background: rgba(0, 0, 0, 0.5);
  color: white;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  z-index: 30;
  font-size: 1rem;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: var(--transition);
  opacity: 0;
}

.video-container:hover .exit-fullscreen-btn {
  opacity: 1;
}

.exit-fullscreen-btn:hover {
  background: rgba(0, 0, 0, 0.75);
}

.chat-container {
  width: 340px;
  background: var(--bg-body);
  display: flex;
  flex-direction: column;
  border-left: 1px solid var(--border-color);
  flex-shrink: 0;
}

.chat-header {
  padding: 12px 16px;
  display: flex;
  align-items: center;
  border-bottom: 1px solid var(--border-light);
  background: var(--bg-white);
}

.chat-header h3 {
  font-size: 0.95rem;
  font-weight: 600;
  color: var(--text-primary);
  display: flex;
  align-items: center;
  gap: 6px;
  margin: 0;
}

.chat-header h3 i {
  color: var(--primary-color);
}

.chat-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px 16px;
  scroll-behavior: smooth;
  background: var(--bg-body);
}

.chat-messages::-webkit-scrollbar {
  width: 5px;
}

.chat-messages::-webkit-scrollbar-track {
  background: transparent;
}

.chat-messages::-webkit-scrollbar-thumb {
  background: #ccc;
  border-radius: 10px;
}

.no-messages {
  color: var(--text-light);
  text-align: center;
  padding: 40px 0;
  font-size: 0.85rem;
}

.no-messages i {
  display: block;
  font-size: 2rem;
  margin-bottom: 8px;
  opacity: 0.4;
}

.message {
  display: flex;
  margin-bottom: 14px;
  animation: msgIn 0.25s ease-out;
}

@keyframes msgIn {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}

.message-avatar {
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  background-size: cover;
  background-position: center;
  color: white;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 0.8rem;
  font-weight: 600;
  margin-right: 8px;
  flex-shrink: 0;
}

.message-avatar.host-message {
  background: linear-gradient(135deg, #ff9800, #f57c00);
}

.message-content {
  flex: 1;
  min-width: 0;
}

.message-username {
  font-size: 0.78rem;
  font-weight: 500;
  margin-bottom: 2px;
  color: var(--text-light);
}

.message-username.host-message {
  color: #ff9800;
}

.message-text {
  background: var(--bg-white);
  padding: 7px 12px;
  border-radius: 16px;
  font-size: 0.85rem;
  word-break: break-word;
  display: inline-block;
  max-width: 100%;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.06);
  border: 1px solid var(--border-light);
}

.my-message {
  flex-direction: row-reverse;
}

.my-message .message-avatar {
  background: linear-gradient(135deg, #2196F3, #1976D2);
  margin-right: 0;
  margin-left: 8px;
}

.my-message .message-text {
  background: var(--primary-color);
  color: white;
  border-color: var(--primary-color);
}

.my-message .message-content {
  text-align: right;
}

.chat-input-area {
  display: flex;
  align-items: center;
  padding: 10px 12px;
  border-top: 1px solid var(--border-light);
  background: var(--bg-white);
  gap: 8px;
}

.chat-input-area input {
  flex: 1;
  padding: 8px 14px;
  border: 1px solid var(--border-color);
  border-radius: 20px;
  background: var(--bg-body);
  color: var(--text-primary);
  font-size: 0.85rem;
  outline: none;
  transition: var(--transition);
}

.chat-input-area input::placeholder {
  color: var(--text-light);
}

.chat-input-area input:focus {
  border-color: var(--primary-color);
  box-shadow: 0 0 0 2px rgba(0, 181, 120, 0.15);
}

.send-btn {
  background: var(--primary-color);
  border: none;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  color: white;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: var(--transition);
  flex-shrink: 0;
}

.send-btn:hover {
  background: var(--primary-dark);
  transform: scale(1.05);
}

.stream-notice {
  position: fixed;
  top: 70px;
  left: 50%;
  transform: translateX(-50%);
  background: rgba(0, 0, 0, 0.8);
  color: #fff;
  padding: 8px 20px;
  border-radius: 20px;
  font-size: 0.85rem;
  z-index: 1000;
  pointer-events: none;
  animation: fadeIn 0.3s ease;
}

.error-message {
  position: fixed;
  top: 20px;
  right: 20px;
  background: #f44336;
  color: white;
  padding: 12px 24px;
  border-radius: 8px;
  font-size: 0.9rem;
  z-index: 1000;
  box-shadow: 0 4px 12px rgba(244, 67, 54, 0.3);
  animation: fadeIn 0.3s ease;
}

@media (max-width: 768px) {
  .main-content {
    flex-direction: column;
  }
  .chat-container {
    width: 100%;
    height: 40%;
  }
  .video-container {
    height: 60%;
  }
  .top-bar-right .metric-item {
    display: none;
  }
  .top-bar-right .bitrate-metric {
    display: none;
  }
}
</style>