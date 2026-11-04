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

        <div class="quality-wrapper" v-if="showQualitySelector">
          <button
            class="top-btn quality-btn"
            :class="{ active: qualityMenuOpen }"
            :title="`清晰度：${currentQualityLabel}`"
            @click.stop="toggleQualityMenu"
          >
            <i class="fas fa-sliders-h"></i>
            <span class="quality-label">{{ currentQualityLabel }}</span>
          </button>
          <div class="quality-menu" v-if="qualityMenuOpen">
            <button
              v-for="(opt, i) in qualityOptions"
              :key="opt.key"
              class="quality-item"
              :class="{ active: i === qualityIndex, disabled: opt.disabled }"
              :title="opt.disabled ? 'TRTC 模式不支持该档位' : ''"
              @click.stop="selectQuality(i)"
            >
              <span class="quality-item-label">{{ opt.label }}</span>
              <span class="quality-item-res" v-if="opt.height">{{ opt.height }}p</span>
              <i class="fas fa-check quality-item-check" v-if="i === qualityIndex"></i>
            </button>
          </div>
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
                {{ getAvatarLetter(msg.nickname || msg.username) }}
              </template>
            </div>
            <div class="message-content">
              <div class="message-username" :class="{ 'host-message': msg.isHost }">{{ msg.nickname || msg.username }}{{ msg.isHost ? ' (主播)' : '' }}</div>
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
import { createSfuRequester, createMediasoupDevice, createRecvTransport, setPreferredLayers } from '@/composables/useSfuSession.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { loadRtcConfig } from '@/rtc/config.js'
import { attachHeartbeat } from '../../utils/wsHeartbeat'
import { buildWsUrl } from '../../js/common/ws-url.js'

const props = defineProps({
  roomId: String
})

const emit = defineEmits(['back'])

function getAccessToken() { return _getAccessToken() }

const WS_BASE_URL = computed(() => `wss://${window.location.hostname}:8443/wss/live-stream`)

// 拉流固定走 SFU（mediasoup）：观众经 WebSocket 信令向 SFU 订阅，没有 P2P Mesh 路径
const VIEWER_BANDWIDTH_CONFIG = {
  MONITOR_INTERVAL: 3000,
  LOSS_THRESHOLD_HIGH: 0.08,
  LOSS_THRESHOLD_MEDIUM: 0.04,
  RTT_THRESHOLD_HIGH: 250,
  RTT_THRESHOLD_MEDIUM: 150
}

const ConnectionState = { DISCONNECTED: 0, CONNECTING: 1, CONNECTED: 2, RECONNECTING: 3 }

/**
 * 清晰度挡位由主播上报的 tiers 实时生成（见 qualityOptions），不做硬编码。
 * 说明：spatialLayer 与主播 simulcast 层一一对应（0 = 最低层）。
 * preferredLayers 是层的「上限」而非硬锁，网络变差时 mediasoup 仍会自动掉层。
 */

/**
 * TRTC 模式的挡位：只有大流 / 小流两档。
 * 中间那档（720P）保留在菜单里但置灰，让用户清楚"不是没做，是当前模式不支持"。
 */
const TRTC_QUALITY_LEVELS = [
  { key: 'auto', label: '自动', small: false },
  { key: 'hd', label: '高清', small: false },
  { key: '720', label: '720P', disabled: true },
  { key: 'sd', label: '流畅', small: true }
]

// ---- TRTC 拉流（rtcMode === 'trtc' 时接管媒体面）----
const rtcMode = ref(RtcMode.NATIVE)
let viewerRtc = null
let viewerRtcLoading = null

async function resolveRtcMode() {
  try {
    const cfg = await loadRtcConfig({ scene: RtcScene.LIVE })
    rtcMode.value = cfg.mode === RtcMode.TRTC ? RtcMode.TRTC : RtcMode.NATIVE
  } catch (e) {
    console.warn('[live] 解析 RTC 模式失败，沿用当前模式：' + rtcMode.value, e)
  }
  return rtcMode.value
}

/** 懒加载 TRTC 拉流模块（TRTC SDK 因此不进首屏包） */
function ensureViewerRtc() {
  if (viewerRtc) return Promise.resolve(viewerRtc)
  if (!viewerRtcLoading) {
    viewerRtcLoading = import('@/rtc-trtc/liveViewerRtc.js')
      .then(({ createLiveViewerRtc }) => {
        viewerRtc = createLiveViewerRtc()
        return viewerRtc
      })
      .catch((e) => {
        viewerRtcLoading = null
        throw e
      })
  }
  return viewerRtcLoading
}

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
// 清晰度挡位（SFU 拉流）
const qualityMenuOpen = ref(false)
const qualityIndex = ref(0)
const videoLayerCount = ref(1)
const videoTiers = ref([])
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
// WebSocket 重连计数（SFU 信令链路的重建次数）
let retryCount = 0
const MAX_RETRIES = 5
let connectionState = ConnectionState.DISCONNECTED
let isHostMicMuted = false
let isHostCameraOff = false
let bandwidthMonitorInterval = null
let lastFrameCanvas = null
let noticeTimer = null
let errorTimer = null

// SFU（mediasoup）拉流相关
let sfu = null
let sfuDevice = null
let sfuRecvTransport = null
let sfuConsumers = new Map() // producerId -> consumer
let sfuMediaHintShown = false
// 观众合流：video + audio 统一挂到同一个 MediaStream，避免各自覆盖 srcObject 造成黑屏
let sfuRemoteStream = null
let sfuInitialized = false
let lastSfuBytes = null
let lastSfuBytesTs = null
/** 上一次采样的收包数/丢包数，用于算区间丢包率 */
let lastSfuPacketsReceived = null
let lastSfuPacketsLost = null

/** 自动选层的冷却间隔 */
const AUTO_LAYER_COOLDOWN_MS = 15000
/** 自动选层升档所需的连续「网络良好」次数（MONITOR_INTERVAL 3s，3 次 = 9s） */
const AUTO_GOOD_STREAK = 3
/** 「自动」挡位下是否启用自动选层。手动选过清晰度后关闭，不跟用户意图打架 */
let autoLayerEnabled = true
/** 当前自动选中的层 */
let currentAutoLayer = null
let lastLayerSwitchAt = 0
let autoGoodStreak = 0

const formattedViewerCount = computed(() => {
  return viewerCount.value > 1000 ? `${(viewerCount.value / 1000).toFixed(1)}k` : viewerCount.value
})

const volumeIcon = computed(() => {
  if (volumeLevel.value === 0 || isMuted.value) return 'fas fa-volume-mute'
  if (volumeLevel.value > 0.5) return 'fas fa-volume-up'
  return 'fas fa-volume-down'
})

// ==================== 清晰度挡位（观众端）====================

/**
 * 挡位选择器的显示条件
 * native：主播没开 simulcast（只有 1 层）时不展示
 * trtc  ：固定有大流/小流两档，与 simulcast 层数无关，必须始终展示
 */
const showQualitySelector = computed(
  () => rtcMode.value === RtcMode.TRTC || videoLayerCount.value > 1
)

/**
 * 可选的挡位列表：按主播实际推流层数裁剪，并用主播上报的 tiers 补上真实分辨率标签。
 * 「自动」在这里解析为最高层索引。
 */
const qualityOptions = computed(() => {
  // trtc 模式只有大流/小流，挡位由实现能力决定，不按主播 simulcast 层数推导
  if (rtcMode.value === RtcMode.TRTC) return TRTC_QUALITY_LEVELS

  const tiers = videoTiers.value.length ? videoTiers.value : []
  const maxLayer = Math.max(0, (tiers.length || videoLayerCount.value) - 1)

  // 挡位直接由主播上报的 tiers 生成，不依赖硬编码的层数假设。
  // 主播 simulcast 层数一变（例如三层改两层），硬编码数组就会标签错位：
  // 最高层被 filter 掉、次高层挂上并不对应的分辨率标签。
  let levels
  if (tiers.length) {
    levels = tiers
      .slice()
      .sort((a, b) => b.spatialLayer - a.spatialLayer)
      .map(t => ({
        key: `layer-${t.spatialLayer}`,
        label: t.label || `${t.height}P`,
        spatialLayer: t.spatialLayer,
        height: t.height || 0,
        maxBitrate: t.maxBitrate || 0,
      }))
  } else {
    // tiers 缺失时的兜底：只按层数生成，不猜分辨率
    levels = Array.from({ length: maxLayer + 1 }, (_, i) => {
      const layer = maxLayer - i
      return { key: `layer-${layer}`, label: i === 0 ? '高清' : `流畅${i || ''}`.trim(), spatialLayer: layer, height: 0, maxBitrate: 0 }
    })
  }

  // 「自动」排最前，解析为最高层；不显示分辨率提示，避免被误读成「自动 = 1080P」
  return [
    { key: 'auto', label: '自动', spatialLayer: maxLayer, height: 0, maxBitrate: 0 },
    ...levels,
  ]
})

const currentQualityLabel = computed(() => qualityOptions.value[qualityIndex.value]?.label || '自动')

function toggleQualityMenu() {
  qualityMenuOpen.value = !qualityMenuOpen.value
}

/** 下发挡位到服务端（作用于该观众自己的 consumer，不影响其他人） */
function applyPreferredLayers(consumerId, spatialLayer) {
  if (!sfu || !consumerId || typeof spatialLayer !== 'number') return Promise.resolve(null)
  return setPreferredLayers(sfu, consumerId, spatialLayer).catch(e => {
    console.warn('[sfu] 切换清晰度失败:', e)
    showError('清晰度切换失败')
    throw e
  })
}

async function selectQuality(index) {
  const opt = qualityOptions.value[index]
  if (!opt || opt.disabled) return
  qualityIndex.value = index
  qualityMenuOpen.value = false

  // 选「自动」= 把清晰度交回给自适应；选具体档位 = 手动接管，自动选层让位给用户
  if (rtcMode.value !== RtcMode.TRTC) {
    autoLayerEnabled = opt.key === 'auto'
    if (autoLayerEnabled) {
      currentAutoLayer = null
      autoGoodStreak = 0
      lastLayerSwitchAt = 0
    }
  }

  // trtc 模式：大流/小流切换，走 SDK
  if (rtcMode.value === RtcMode.TRTC) {
    if (!viewerRtc) {
      showNotice(`清晰度将在开播后生效：${opt.label}`)
      return
    }
    try {
      await viewerRtc.setSmall(!!opt.small)
      showNotice(`清晰度已切换：${opt.label}`)
      // 诊断：切流后实际画面尺寸应随之变化，用来确认大/小流真的切过去了
      setTimeout(() => {
        const el = remoteVideoRef.value
        if (el) console.log(`[trtc] 切档后画面尺寸 ${el.videoWidth}x${el.videoHeight}`)
      }, 600)
    } catch (e) {
      console.warn('[trtc] 切换清晰度失败', e)
      showError('清晰度切换失败')
    }
    return
  }

  const videoConsumers = [...sfuConsumers.values()].filter(c => c.kind === 'video')
  if (!videoConsumers.length) {
    showNotice(`清晰度将在开播后生效：${opt.label}`)
    return
  }
  await Promise.all(
    videoConsumers.map(c => applyPreferredLayers(c.id, opt.spatialLayer).catch(() => null))
  )
  showNotice(`清晰度已切换：${opt.label}`)
}

function handleClickOutsideQuality(e) {
  const wrapper = document.querySelector('.quality-wrapper')
  if (wrapper && !wrapper.contains(e.target)) {
    qualityMenuOpen.value = false
  }
}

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
  const wsUrl = buildWsUrl(WS_BASE_URL.value, { token: getAccessToken() })
  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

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
  }
}

function cleanupConnections() {
  if (socket) {
    // 带 1000 正常码关闭：避免无参 close 产生 1005 被 onclose 误判为异常而触发重连循环
    socket.close(1000, 'cleanup')
    socket = null
  }
  closeSfuResources()
  if (viewerRtc) {
    viewerRtc.leave().catch((e) => console.warn('[live] 退出 TRTC 直播房间失败', e))
  }
  clearTimeout(trtcRecoverTimer)
  trtcRecoverTimer = null
  trtcRecoverAttempts = 0
  if (bandwidthMonitorInterval) {
    clearInterval(bandwidthMonitorInterval)
    bandwidthMonitorInterval = null
  }
  if (remoteVideoRef.value) {
    remoteVideoRef.value.srcObject = null
  }
}

async function performFullReconnect() {
  connectionState = ConnectionState.RECONNECTING
  cleanupConnections()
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

  // SFU 链路重连：整体重建 WebSocket 与接收 transport，再由 joined_room 重新订阅 Producer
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

/** 定频采集网络质量：数据源为 mediasoup Consumer 的入站统计 */
function startBandwidthMonitoring() {
  if (bandwidthMonitorInterval) clearInterval(bandwidthMonitorInterval)
  bandwidthMonitorInterval = setInterval(() => {
    monitorSfuNetworkQuality()
  }, VIEWER_BANDWIDTH_CONFIG.MONITOR_INTERVAL)
}

// 网络质量/码率监测：基于 mediasoup Consumer 的入站统计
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

    // 丢包率取区间差值：packetsReceived / packetsLost 都是开播以来的累计量，
    // 用累计比值的话开播越久分母越大，早期丢的包会被一直摊薄却消不掉，
    // 表现就是网络质量指示一旦掉到「差」就再也回不来。
    let lossRate = 0
    if (lastSfuPacketsReceived !== null && packetsReceived >= lastSfuPacketsReceived) {
      const dRecv = packetsReceived - lastSfuPacketsReceived
      const dLost = Math.max(0, packetsLost - lastSfuPacketsLost)
      lossRate = dRecv + dLost > 0 ? dLost / (dRecv + dLost) : 0
    }
    lastSfuPacketsReceived = packetsReceived
    lastSfuPacketsLost = packetsLost

    updateNetworkQualityIndicator(lossRate, 0, currentBitrate)
    updateBitrateDisplay(currentBitrate, lossRate, 0)
    adaptQualityLayer(lossRate)
  } catch (e) {
    // consumer 可能已关闭，忽略
  }
}

/**
 * 「自动」挡位下的自动选层。
 *
 * 按丢包率动态选层：降档一步到位（弱网要快），升档要连着几次都好才动，
 * 且两次切换之间强制冷却，否则丢包率在阈值附近抖动时会来回切层，观感比一直卡着还差。
 */
function adaptQualityLayer(lossRate) {
  if (!autoLayerEnabled || !sfu) return
  const tiers = videoTiers.value.length ? videoTiers.value : []
  const maxLayer = Math.max(0, (tiers.length || videoLayerCount.value) - 1)
  if (maxLayer <= 0) return

  const now = Date.now()
  if (now - lastLayerSwitchAt < AUTO_LAYER_COOLDOWN_MS) return

  let target = currentAutoLayer ?? maxLayer
  if (lossRate > VIEWER_BANDWIDTH_CONFIG.LOSS_THRESHOLD_HIGH) {
    autoGoodStreak = 0
    target = Math.max(0, target - 1)
  } else if (lossRate < VIEWER_BANDWIDTH_CONFIG.LOSS_THRESHOLD_MEDIUM) {
    autoGoodStreak++
    if (autoGoodStreak < AUTO_GOOD_STREAK) return
    autoGoodStreak = 0
    target = Math.min(maxLayer, target + 1)
  } else {
    autoGoodStreak = 0
    return
  }

  if (target === currentAutoLayer) return
  currentAutoLayer = target
  lastLayerSwitchAt = now
  for (const c of sfuConsumers.values()) {
    if (c.kind !== 'video') continue
    // 自动切层失败不该弹错误打扰观众，静默忽略即可
    setPreferredLayers(sfu, c.id, target).catch(() => {})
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

function handleLiveMessage(message) {
  try {
    // SFU 信令响应与 Node 主动事件优先消费
    if (sfu) {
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
  // 入房后按模式初始化拉流：trtc 走 SDK，native 走 mediasoup consumer
  if (rtcMode.value === RtcMode.TRTC) {
    initTrtcViewing()
  } else {
    initSfuViewer()
  }
}

// ==================== TRTC 拉流 ====================

/** 断线恢复：TRTC 连接彻底断开后重新进房（重新进房会拿到新签发的 userSig） */
const TRTC_MAX_RECOVER_ATTEMPTS = 3
let trtcRecoverTimer = null
let trtcRecoverAttempts = 0

function scheduleTrtcRecover(reason) {
  if (streamEnded.value) return
  if (trtcRecoverAttempts >= TRTC_MAX_RECOVER_ATTEMPTS) {
    showError('直播连接已断开，请刷新重试')
    return
  }
  trtcRecoverAttempts++
  clearTimeout(trtcRecoverTimer)
  const delay = 3000 * trtcRecoverAttempts
  console.warn(`[live] TRTC ${reason}，${delay}ms 后第 ${trtcRecoverAttempts} 次尝试恢复拉流`)
  trtcRecoverTimer = setTimeout(() => {
    trtcRecoverTimer = null
    if (streamEnded.value) return
    initTrtcViewing()
  }, delay)
}

async function initTrtcViewing() {
  try {
    const rtc = await ensureViewerRtc()
    await rtc.join({
      roomKey: props.roomId,
      // 自行渲染：把 SDK 交出的轨道塞进组件已有的 <video>，
      // 这样全屏、暂停、末帧快照等既有逻辑全部保留
      onVideoTrack: (track) => {
        const el = remoteVideoRef.value
        if (!el) return
        el.srcObject = new MediaStream([track])
        el.play().catch(() => {})
        showLoading.value = false
        showReconnectBtn.value = false
        retryCount = 0
        trtcRecoverAttempts = 0
      },
      onVideoGone: () => {
        if (!streamEnded.value) showNotice('主播已关闭画面')
      },
      onStateChange: (state) => {
        console.log('[trtc] 观众连接状态', state)
        if (state === 'CONNECTED') trtcRecoverAttempts = 0
      },
      onDisconnected: () => scheduleTrtcRecover('连接已断开'),
      onError: (err) => showError('拉流异常：' + (err?.message || '未知错误'))
    })
    // 进房时若用户已选了小流，保持选择
    const opt = qualityOptions.value[qualityIndex.value]
    if (opt && typeof opt.small === 'boolean') {
      await rtc.setSmall(opt.small)
    }
  } catch (e) {
    console.error('[live] TRTC 拉流初始化失败', e)
    showError('连接直播失败：' + (e?.message || '未知错误'))
  }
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
  // new_producer 推送只带 producerId，get_producers 返回的是 id，这里统一取值
  const producerId = info?.id || info?.producerId
  if (!producerId || !sfuInitialized || sfuConsumers.has(producerId)) return
  const isVideo = info?.kind === 'video'
  const layerCount = info?.layerCount || 1
  if (isVideo && layerCount > 1) {
    // 主播启用了 simulcast：记录层信息，挡位选择器据此渲染
    videoLayerCount.value = layerCount
    videoTiers.value = info.tiers || []
  }
  try {
    // 入房即按当前挡位拉流，避免「先拉最高层再降」的一次画质抖动
    const wantLayer = isVideo ? qualityOptions.value[qualityIndex.value]?.spatialLayer : undefined
    const { id, producerId: serverProducerId, kind, rtpParameters } = await sfu.request('consume', {
      transportId: sfuRecvTransport.id,
      producerId,
      rtpCapabilities: sfuDevice.rtpCapabilities,
      ...(typeof wantLayer === 'number' ? { preferredLayers: { spatialLayer: wantLayer } } : {})
    })
    const consumer = await sfuRecvTransport.consume({ id, producerId: serverProducerId, kind, rtpParameters })
    sfuConsumers.set(producerId, consumer)
    if (isVideo && consumer.rtpParameters?.encodings?.length > 1) {
      videoLayerCount.value = consumer.rtpParameters.encodings.length
    }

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
        // 一条 track 但没收到任何媒体字节 = 媒体面没通（典型是 SFU ICE 候选为 127.0.0.1 或 UDP 被防火墙拦）
        if (!sfuMediaHintShown && bytesReceived <= 0 && consumer.track.muted) {
          sfuMediaHintShown = true
          showNotice('未收到直播媒体数据：请确认 SFU 的 SFU_ANNOUNCED_IP 是服务器局域网 IP，并放行 UDP 40000-49999')
        }
      }
    }, 3000)
    startBandwidthMonitoring()

    consumer.on('close', () => {
      sfuConsumers.delete(producerId)
      if (sfuConsumers.size === 0 && !streamEnded.value) {
        showNotice('主播已关闭画面')
      }
    })
  } catch (error) {
    console.error('[sfu] 订阅 Producer 失败:', producerId, error)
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
  lastSfuPacketsReceived = null
  lastSfuPacketsLost = null
  currentAutoLayer = null
  lastLayerSwitchAt = 0
  autoGoodStreak = 0
  // 层信息随 consumer 一起失效；挡位选择保留，重新订阅时按当前挡位拉流
  videoLayerCount.value = 1
  videoTiers.value = []
  qualityMenuOpen.value = false
}

function handleStreamEnded() {
  streamEnded.value = true
  connectionState = ConnectionState.DISCONNECTED
  closeSfuResources()
  if (bandwidthMonitorInterval) {
    clearInterval(bandwidthMonitorInterval)
    bandwidthMonitorInterval = null
  }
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
    // 暂停即暂停全部 consumer（保留 transport，恢复时无需重建信令链路）
    sfuConsumers.forEach(c => { try { c.pause() } catch (e) { /* ignore */ } })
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
    // 续播全部 consumer，无需重建信令链路
    sfuConsumers.forEach(c => { try { c.resume() } catch (e) { /* ignore */ } })
    if (remoteVideoRef.value) {
      remoteVideoRef.value.play().catch(() => {})
    }
    showLoading.value = false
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
  // 先解析模式：handleJoinedRoom 会据此决定走 TRTC 还是 mediasoup
  await resolveRtcMode()
  initWebSocket()

  document.addEventListener('fullscreenchange', updateFullscreenButton)
  document.addEventListener('webkitfullscreenchange', updateFullscreenButton)
  document.addEventListener('mozfullscreenchange', updateFullscreenButton)
  document.addEventListener('MSFullscreenChange', updateFullscreenButton)
  document.addEventListener('keydown', handleKeydown)
  window.addEventListener('online', handleOnline)
  window.addEventListener('offline', handleOffline)
  document.addEventListener('click', handleClickOutsideVolume)
  document.addEventListener('click', handleClickOutsideQuality)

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
  window.removeEventListener('online', handleOnline)
  window.removeEventListener('offline', handleOffline)
  document.removeEventListener('click', handleClickOutsideVolume)
  document.removeEventListener('click', handleClickOutsideQuality)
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

.quality-wrapper {
  position: relative;
  display: flex;
  align-items: center;
}

.quality-btn {
  width: auto;
  padding: 0 10px;
  gap: 5px;
}

.quality-label {
  font-size: 0.8rem;
  font-weight: 500;
}

.quality-menu {
  position: absolute;
  top: calc(100% + 6px);
  right: 0;
  min-width: 134px;
  padding: 4px;
  background: var(--bg-white);
  border: 1px solid var(--border-color);
  border-radius: var(--radius);
  box-shadow: var(--shadow-hover);
  z-index: 200;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.quality-item {
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  padding: 7px 10px;
  border: none;
  border-radius: 6px;
  background: none;
  color: var(--text-secondary);
  font-size: 0.82rem;
  font-family: inherit;
  cursor: pointer;
  text-align: left;
  transition: var(--transition);
}

.quality-item:hover {
  background: var(--bg-hover);
  color: var(--primary-color);
}

.quality-item.active {
  background: var(--primary-light);
  color: var(--primary-color);
}

/* TRTC 模式下不支持的档位：置灰且不可点 */
.quality-item.disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.quality-item.disabled:hover {
  background: transparent;
  color: inherit;
}

.quality-item-label {
  flex: 1;
}

.quality-item-res {
  font-size: 0.72rem;
  color: var(--text-light);
}

.quality-item.active .quality-item-res {
  color: var(--primary-dark);
}

.quality-item-check {
  font-size: 0.72rem;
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