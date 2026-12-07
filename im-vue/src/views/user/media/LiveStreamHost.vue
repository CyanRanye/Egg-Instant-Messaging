<template>
  <div class="host-page">
    <div class="header">
      <h1>{{ roomTitle }}</h1>
    </div>

    <div v-if="!isStreaming" class="start-stream-container">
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
        <!-- 两种模式都允许开播前选分辨率与帧率；native 额外提供码率 -->
        <div class="bitrate-settings">
          <label>采集画质</label>
          <div class="bitrate-control-row">
            <select v-model="preResolution" class="rtc-select">
              <option v-for="r in RESOLUTION_OPTIONS" :key="r.value" :value="r.value">{{ r.label }}</option>
            </select>
            <select v-model.number="preFrameRate" class="rtc-select">
              <option v-for="f in FRAME_RATE_OPTIONS" :key="f" :value="f">{{ f }} fps</option>
            </select>
          </div>

          <template v-if="rtcMode !== 'trtc'">
            <label>推流码率（上限）</label>
            <div class="bitrate-control-row">
              <input type="range" class="bitrate-slider" v-model.number="preBitrate" min="500" max="8000" step="100">
              <span class="bitrate-value-label">{{ preBitrate }} kbps</span>
            </div>
            <div class="bitrate-presets">
              <span v-for="p in bitratePresets" :key="p.value" class="bitrate-preset"
                :class="{ active: preBitrate === p.value }" @click="preBitrate = p.value">{{ p.label }}</span>
            </div>
            <div class="bitrate-tip">
              <i class="fas fa-info-circle"></i>
              <span>这里设定的是常规上限；高动态时最多自动抬到 8000kbps。码率越高越清晰，但占用带宽也越大。</span>
            </div>
          </template>
        </div>
        <div class="mic-check">
          <i class="fas fa-microphone"></i>
          <p v-html="micStatusText"></p>
        </div>
      </div>

      <div class="btn-container">
        <button class="start-stream-btn" @click="startStream" :disabled="micCheckFailed">
          <i class="fas fa-broadcast-tower"></i> 开始直播
        </button>
        <button class="start-stream-btn" @click="$emit('back')">
          <i class="fas fa-arrow-left"></i> 返回直播首页
        </button>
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
                {{ getAvatarLetter(aud.nickname || aud.username) }}
              </template>
            </div>
            <div class="audience-name">{{ aud.nickname || aud.username }}</div>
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
                {{ getAvatarLetter(msg.nickname || msg.username) }}
              </template>
            </div>
            <div class="message-content">
              <div class="message-username" :class="{ host: msg.isHost }">{{ msg.nickname || msg.username }}{{ msg.isHost ? ' (主播)' : '' }}</div>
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
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
import { useAvatar } from '@/composables/useAvatar.js'
import { startHeartbeat as startHttpHeartbeat, stopHeartbeat as stopHttpHeartbeat } from '@/js/common/online.js'
import { kickToLogin } from '@/js/common/desktop-nav.js'
import { getAccessToken as _getAccessToken, ensureAccessToken } from '@/js/common/token-manager.js'
import { createSfuRequester, createMediasoupDevice, createSendTransport, produceTrack, closeProducer, updateProducerEncodings } from '@/composables/useSfuSession.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { loadRtcConfig } from '@/rtc/config.js'
import { acquireScreen } from '@/rtc/capture.js'
import { attachHeartbeat } from '../../../utils/wsHeartbeat'
import { buildWsUrl } from '../../../js/common/ws-url.js'
import { createAvatarCache } from '../../../js/common/avatar-cache.js'

const props = defineProps({
  roomId: String
})

const emit = defineEmits(['back'])

function getAccessToken() { return _getAccessToken() }

const WS_BASE_URL = computed(() => `wss://${window.location.hostname}:8443/wss/live-stream`)

// 推流固定走 SFU（mediasoup）：观众经 SFU 订阅，不为每位观众建立 P2P 连接

/**
 * 推流 simulcast 层模板（观众端清晰度挡位依赖它）
 *  - 数组必须「由低到高」排列：index 即 mediasoup 的 spatialLayer（0 = 最低层）
 *  - targetHeight 为 null 表示「跟随采集源」，因此 1080P 源会得到 480P / 720P / 1080P 三层；
 *    720P 源只有 480P / 720P 两层，避免复制出两层同分辨率白付编码开销。
 *  - ratio：该层码率相对顶层的比例；minBitrate/maxBitrate 单位 bps。
 *    minBitrate 不可省，否则低层可能被压到接近 0，观众端会频繁切层甚至短暂黑屏。
 */
const SIMULCAST_LAYER_SPECS = [
  { rid: 'r0', targetHeight: 480, ratio: 0.2, minBitrate: 200 * 1024, maxBitrate: 1500 * 1024, maxFramerate: 30 },
  { rid: 'r1', targetHeight: 720, ratio: 0.45, minBitrate: 400 * 1024, maxBitrate: 3000 * 1024, maxFramerate: 30 },
  { rid: 'r2', targetHeight: null, ratio: 1, minBitrate: 1000 * 1024, maxBitrate: 10000 * 1024, maxFramerate: 60 }
]

/** 高动态自动抬码率的硬上限：1080p60 高动态通常需要 6~8Mbps，再高收益有限 */
const HIGH_MOTION_BITRATE_CAP = 8000 * 1024

/**
 * 按实际采集分辨率推导本次开播的 simulcast 层。
 * scaleResolutionDownBy 以采集源高度为基准，取不到目标高度时直接跳过该层。
 */
function buildSimulcastTiers(srcHeight, srcFps) {
  const seen = new Set()
  return SIMULCAST_LAYER_SPECS
    .map((spec) => {
      const targetHeight = spec.targetHeight ?? srcHeight
      if (!targetHeight || targetHeight > srcHeight || seen.has(targetHeight)) return null
      seen.add(targetHeight)
      return {
        ...spec,
        targetHeight,
        scaleResolutionDownBy: srcHeight / targetHeight,
        maxFramerate: Math.min(spec.maxFramerate, srcFps)
      }
    })
    .filter(Boolean)
}

/**
 * 由顶层码率推导各层上限。派生值不低于 minBitrate，避免 max < min 自相矛盾。
 * 高动态抬高上限时用同一函数重算，保持层间比例一致。
 */
function resolveTierBitrates(topBitrateBps, tiers) {
  return tiers.map(tier =>
    Math.max(Math.round(Math.min(topBitrateBps * tier.ratio, tier.maxBitrate)), tier.minBitrate))
}

const STATS_INTERVAL = 2000
const HEARTBEAT_INTERVAL = 20000
const HEARTBEAT_TIMEOUT = 30000
const MAX_RECONNECT_ATTEMPTS = 5

/** 编码自适应：连续 N 次采样命中才动作，避免 2s 一次的抖动来回切档 */
const HIGH_MOTION_STREAK = 2
const NETWORK_BAD_STREAK = 2
/** 帧率降档要更保守：连续 4 次（约 8s）确认吃紧才从 60 降到 30 */
const FPS_DROP_STREAK = 4
/** 回升要比降档慢得多：连续 10 次（约 20s）稳定良好才回到 60，避免刚恢复又掉下去 */
const FPS_RECOVER_STREAK = 10
/** 两次编码参数调整之间的冷却，setParameters 会触发重新协商，不能频繁调用 */
const ENCODING_ADAPT_COOLDOWN_MS = 10000

const currentUsername = ref('')
const isStreaming = ref(false)
const micCheckFailed = ref(false)
const micStatusText = ref('正在检测麦克风...')
const showEndConfirm = ref(false)
const errorMessage = ref('')

const streamTitleInput = ref('我的直播')
const streamDescInput = ref('欢迎来到我的直播间')
/**
 * 内网推流的默认码率。原默认 1500kbps 是「单路 720p30 时代」的取值，
 * 加了 simulcast 后顶层变成 1080p60，需求翻了几倍，1500 下高动态必然糊成马赛克。
 * 内网带宽无压力，默认直接给到「超清」档。
 */
const preBitrate = ref(4000)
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
const audienceList = ref([])
const chatMessages = ref([])
const chatInput = ref('')
// 弹幕洪流下限制消息条数：避免 DOM 与内存随直播时长无限增长
const MAX_CHAT_MESSAGES = 200
const { cache: avatarCache, fetchAvatar } = createAvatarCache()
const { getAvatarLetter, getAvatarStyle } = useAvatar({ avatarCache: avatarCache })

function trimChatMessages() {
  const overflow = chatMessages.value.length - MAX_CHAT_MESSAGES
  if (overflow > 0) {
    chatMessages.value.splice(0, overflow)
  }
}

function scrollChatToBottom() {
  nextTick(() => {
    if (chatMessagesRef.value) {
      chatMessagesRef.value.scrollTop = chatMessagesRef.value.scrollHeight
    }
  })
}

/** 帧内消息逐条渲染，但只滚一次、只裁一次 */
function handleChatBatch(message) {
  const items = Array.isArray(message.items) ? message.items : []
  for (const item of items) {
    appendChatMessage(item)
  }
  scrollChatToBottom()
}

/** 追加一条弹幕，按 clientId 与自己刚发出的那条去重 */
function appendChatMessage(message) {
  if (!message || !message.message) return
  if (message.clientId) {
    const existing = chatMessages.value.find((item) => item.clientId === message.clientId)
    if (existing) {
      existing.text = message.message
      existing.pending = false
      return
    }
  }
  fetchAvatar(message.username)
  chatMessages.value.push({
    clientId: message.clientId || null,
    username: message.username,
    nickname: message.nickname || '',
    text: message.message,
    isHost: message.isHost || false,
    isMyMessage: false,
    pending: false,
    failed: false
  })
  trimChatMessages()
}

/** 服务端受理回执：确认发送成功并同步打码后的文本 */
function handleChatAck(message) {
  if (!message || !message.clientId) return
  const existing = chatMessages.value.find((item) => item.clientId === message.clientId)
  if (!existing) return
  if (message.message) {
    existing.text = message.message
  }
  existing.pending = false
}

let socket = null
let connectionState = 0
let localStream = null
// 采集侧资源必须提到组件级，endStream() 才能取到并释放；
// 否则停止直播后屏幕采集、麦克风、AudioContext 会残留。
let captureStream = null      // 屏幕采集流（Electron 下同时承载系统声轨）
let micCaptureStream = null   // 麦克风原始流
let mixAudioContext = null    // 混音用的 AudioContext

// ---- TRTC 推流（rtcMode === 'trtc' 时接管媒体面）----
// 房间、聊天、心跳仍走 WSS；这里只换"把画面推出去"这一层。
const rtcMode = ref(RtcMode.NATIVE)
let hostRtc = null
let hostRtcLoading = null
let hostRtcModule = null

/**
 * 开播前可选的分辨率与帧率。
 * TRTC 模式下不暴露码率调节：码率由 liveHostRtc 按内部表推导。
 */
const RESOLUTION_OPTIONS = [
  { value: '1280x720', label: '720P', width: 1280, height: 720 },
  { value: '1600x900', label: '900P', width: 1600, height: 900 },
  { value: '1920x1080', label: '1080P', width: 1920, height: 1080 }
]
const FRAME_RATE_OPTIONS = [30, 60]
const preResolution = ref('1920x1080')
const preFrameRate = ref(30)

/** 解析当前 RTC 模式（失败时沿用上一次的值，避免网络抖动把 trtc 误判成 native） */
async function resolveRtcMode() {
  try {
    const cfg = await loadRtcConfig({ scene: RtcScene.LIVE })
    rtcMode.value = cfg.mode === RtcMode.TRTC ? RtcMode.TRTC : RtcMode.NATIVE
  } catch (e) {
    console.warn('[live] 解析 RTC 模式失败，沿用当前模式：' + rtcMode.value, e)
  }
  return rtcMode.value
}

/** 懒加载 TRTC 推流模块（TRTC SDK 因此不进首屏包） */
function ensureHostRtc() {
  if (hostRtc) return Promise.resolve(hostRtc)
  if (!hostRtcLoading) {
    hostRtcLoading = import('@/rtc-trtc/liveHostRtc.js')
      .then((mod) => {
        hostRtcModule = mod
        hostRtc = mod.createLiveHostRtc()
        return hostRtc
      })
      .catch((e) => {
        hostRtcLoading = null
        throw e
      })
  }
  return hostRtcLoading
}
let streamStartTime = null
let timerInterval = null
let reconnectAttempts = 0
let reconnectTimer = null
let manuallyClosed = false
let lastHeartbeatTime = Date.now()
let heartbeatInterval = null
let heartbeatTimeout = null
let bandwidthMonitorInterval = null
// 开播时设定的常规码率上限；高动态时可在运行期临时抬高（见 adaptNativeEncoding）
let manualBitrate = null
let beforeUnloadHandler = null

/** native 开播时的采集目标帧率（用户选择值），自适应不会改它，只改 activeFps */
let nativeTargetFps = 30
/** 当前实际生效帧率：60 在编码吃紧时会被一次性降到 30 */
let activeFps = 30
let nativeTiers = []
let baseTierBitrates = []
let activeTierBitrates = []
let bitrateLevel = 0 // 0 = 常规上限，1 = 高动态上限
let fpsReduced = false
let highMotionStreak = 0
let fpsPressureStreak = 0
let fpsRecoveryStreak = 0
let networkBadStreak = 0
let lastEncodingAdaptAt = 0
let encodingAdaptInFlight = false

// SFU（mediasoup）推流相关
let sfu = null
let sfuDevice = null
let sfuSendTransport = null
let videoProducer = null
let audioProducer = null
let sfuInitialized = false
let lastSfuBytes = null
let lastSfuBytesTs = null
/** 上一次采样的发包数/丢包数，用于算区间丢包率（累计比值无法反映当前状况） */
let lastSfuPacketsSent = null
let lastSfuPacketsLost = null
/** outbound-rtp 的 framesDropped 也是累计量，同样取区间增量 */
let lastSfuFramesDropped = null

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
    // 两种模式都按开播前选择的分辨率与帧率采集；native 的高动态自适应只会在运行期降帧率，不改这里的选择
    await resolveRtcMode()
    const pickedResolution = RESOLUTION_OPTIONS.find(r => r.value === preResolution.value) || RESOLUTION_OPTIONS[2]
    const targetWidth = pickedResolution.width
    const targetHeight = pickedResolution.height
    const targetFps = preFrameRate.value

    nativeTargetFps = targetFps
    activeFps = targetFps
    nativeTiers = []
    baseTierBitrates = []
    activeTierBitrates = []
    bitrateLevel = 0
    fpsReduced = false
    highMotionStreak = 0
    fpsPressureStreak = 0
    fpsRecoveryStreak = 0
    networkBadStreak = 0
    lastEncodingAdaptAt = 0
    encodingAdaptInFlight = false
    lastSfuFramesDropped = null

    const title = streamTitleInput.value || `${currentUsername.value}的直播`
    const description = streamDescInput.value || '欢迎来到我的直播间'

    roomTitle.value = title
    streamTitle.value = title
    streamDesc.value = description

    let videoStream
    let systemAudioStream = null
    let microphoneAudioStream = null

    if (window.electronAPI) {
      // 新版 Electron：屏幕源确认后走 getDisplayMedia，系统声由主进程 loopback 提供，
      // 失败时采集层会自动回退到 chromeMediaSource 旧通道
      videoStream = await acquireScreen({
        systemAudio: true,
        width: targetWidth,
        height: targetHeight,
        frameRate: targetFps
      })
      systemAudioStream = videoStream
    } else {
      const displayMediaOptions = {
        video: {
          width: { ideal: targetWidth },
          height: { ideal: targetHeight },
          frameRate: { ideal: targetFps },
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
    }

    // 屏幕采集流提升到组件级，并统一挂"共享被外部停止"的监听
    // （浏览器点"停止共享"、Electron 被共享窗口关闭，都会触发 ended）
    captureStream = videoStream
    videoStream.getVideoTracks()[0]?.addEventListener('ended', () => {
      showError('屏幕共享已停止')
      endStream()
    })

    microphoneAudioStream = await navigator.mediaDevices.getUserMedia({
      audio: {
        echoCancellation: true,
        noiseSuppression: true,
        autoGainControl: true
      }
    })
    micCaptureStream = microphoneAudioStream

    // 显式指定 48kHz：系统声（WASAPI loopback）与主流声卡原生就是 48k，
    // 不指定会落到 AudioContext 默认采样率（Windows 上常为 44.1k），白付一份实时重采样开销。
    // latencyHint 取 playback：直播本就有秒级延迟，宁可多几十毫秒缓冲换不断音。
    let audioContext
    try {
      audioContext = new AudioContext({ sampleRate: 48000, latencyHint: 'playback' })
    } catch (e) {
      console.warn('[live] 48kHz AudioContext 不可用，回退默认采样率', e)
      audioContext = new AudioContext()
    }
    mixAudioContext = audioContext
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

    // 采集约束两种模式同一套原则：保留 max 作天花板、去掉 min 硬锁。
    //  - max 不能省：高 DPI 屏的原生分辨率是 2K/4K，没有天花板时整块原始画面
    //    会直接灌进编码器，负载翻好几倍，静态场景都会卡。
    //  - min 必须去掉：高动态时采集端压不住目标帧率是常态，硬锁下限只会逼着
    //    浏览器丢帧；交给 Chromium 自行降采样/降帧率才能保住流畅。
    //
    // 这里刻意不设 contentHint。直播共享的内容是混合的，文字/代码/文档占大头，
    // 强行设 'motion' 会让编码器在静态场景下也按运动内容分配码率，反而更卡。
    await videoTrack.applyConstraints({
      width: { ideal: targetWidth, max: targetWidth },
      height: { ideal: targetHeight, max: targetHeight },
      frameRate: { ideal: targetFps, max: targetFps }
    })

    isStreaming.value = true
    streamStartTime = new Date()
    performanceStats.startTime = Date.now()
    startTimer()

    // 常规码率上限在开播时设定；高动态时可运行期抬高到 HIGH_MOTION_BITRATE_CAP
    manualBitrate = preBitrate.value * 1024
    manuallyClosed = false
    initWebSocket()
    updateBitrateDisplay(manualBitrate)

    await nextTick()
    if (localVideoRef.value) {
      localVideoRef.value.srcObject = localStream
    }
  } catch (error) {
    // 采集到一半失败（例如麦克风被拒）时，已经拿到的屏幕采集必须立刻释放，
    // 否则会留下一个"共享中"的采集会话，用户只能刷新页面才能关掉
    releaseLocalMedia()
    closeSfuResources()
    isStreaming.value = false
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
  const wsUrl = buildWsUrl(WS_BASE_URL.value, { token: getAccessToken() })
  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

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
  // 数据源按模式分流：
  //  - native(SFU)：mediasoup Producer 的上行统计
  //  - trtc：SDK 的 NETWORK_QUALITY 事件快照（SDK 未暴露 getStats，这是唯一的上行观测入口）
  if (rtcMode.value === RtcMode.TRTC) monitorTrtcNetworkQuality()
  else monitorSfuNetworkQuality()
}

/**
 * TRTC 模式的上行观测
 *
 * 读 SDK 每 2s 推送一次的网络质量快照。uplinkNetworkQuality 取值：
 * 0 未知 / 1 极好 / 2 好 / 3 一般 / 4 差。
 * 丢包口径与 SFU 模式保持一致（0~1 的小数）。
 */
function monitorTrtcNetworkQuality() {
  if (!hostRtc) return
  const q = hostRtc.getNetworkSnapshot?.()
  if (!q) return

  const uplink = q.uplinkNetworkQuality ?? 0
  const loss = q.uplinkLoss ?? 0
  if (loss > 0.1 || uplink >= 4) networkQuality.value = 'poor'
  else if (loss > 0.05 || uplink === 3) networkQuality.value = 'average'
  else if (uplink > 0) networkQuality.value = 'good'

  // TRTC 没有逐秒实测码率，用当前生效档位的目标码率回显；发生降档时这里会跟着变
  const profile = hostRtc.activeProfile
  if (profile) {
    currentBitrateDisplay.value = `${profile.bitrate} kbps`
    performanceStats.bandwidthHistory.push({
      timestamp: Date.now(),
      bitrate: profile.bitrate * 1024,
    })
    if (performanceStats.bandwidthHistory.length > 300) performanceStats.bandwidthHistory.shift()
  }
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
        // 媒体面故障触发的重连：旧 socket 可能仍然 OPEN，必须显式关闭，
        // 否则会留下一条僵尸主播连接，新房建好后出现两个主播同时推流
        closeSocketQuietly()
        closeSfuResources()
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
  // 媒体经 SFU 分发，这里只需把主播的麦克风/摄像头状态广播给观众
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
      case 'room_created':
        handleRoomCreated(message)
        break
      case 'audience_joined':
        handleAudienceJoined(message.username, message.nickname)
        break
      case 'audience_left':
        handleAudienceLeft(message.username)
        break
      case 'error':
        showError(message.message)
        break
      case 'chat_message':
        handleChatMessage(message)
        break
      case 'chat_batch':
        // 直播间消息帧：主播只看聊天列表，不进任何飘屏层
        handleChatBatch(message)
        break
      case 'danmaku_batch':
        // 主播不订阅弹幕频道，正常收不到；即使收到也不上屏（主播侧不应看见弹幕）
        break
      case 'chat_ack':
        handleChatAck(message)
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
  // 建房成功后按当前模式初始化推流：trtc 走 SDK，native 走 mediasoup producer
  if (rtcMode.value === RtcMode.TRTC) {
    initTrtcPublishing()
  } else {
    initSfuPublishing()
  }
}

// ==================== TRTC 推流 ====================

/** 断线恢复：TRTC 连接彻底断开后，重新进房（重新进房会拿到新签发的 userSig） */
const TRTC_MAX_RECOVER_ATTEMPTS = 3
let trtcRecoverTimer = null
let trtcRecoverAttempts = 0

function scheduleTrtcRecover(reason) {
  if (!isStreaming.value) return
  if (trtcRecoverAttempts >= TRTC_MAX_RECOVER_ATTEMPTS) {
    showError('推流已断开，请重新开播')
    return
  }
  trtcRecoverAttempts++
  clearTimeout(trtcRecoverTimer)
  const delay = 3000 * trtcRecoverAttempts
  console.warn(`[live] TRTC ${reason}，${delay}ms 后第 ${trtcRecoverAttempts} 次尝试恢复推流`)
  trtcRecoverTimer = setTimeout(() => {
    trtcRecoverTimer = null
    if (!isStreaming.value) return
    initTrtcPublishing()
  }, delay)
}

async function initTrtcPublishing() {
  if (!localStream) return
  const videoTrack = localStream.getVideoTracks()[0]
  const audioTrack = localStream.getAudioTracks()[0]
  const picked = RESOLUTION_OPTIONS.find(r => r.value === preResolution.value) || RESOLUTION_OPTIONS[2]

  try {
    const rtc = await ensureHostRtc()
    await rtc.start({
      roomKey: props.roomId,
      videoTrack,
      audioTrack,
      resolution: { width: picked.width, height: picked.height, frameRate: preFrameRate.value },
      onStateChange: (state) => {
        console.log('[trtc] 推流连接状态', state)
        if (state === 'CONNECTED') trtcRecoverAttempts = 0
      },
      onDisconnected: () => scheduleTrtcRecover('连接已断开'),
      onError: (err) => showError('推流异常：' + (err?.message || '未知错误')),
      // 上行弱网时 SDK 内部会自动降档，这里只负责让面板立刻反映出来
      onProfileChange: (level, profile) => {
        console.log(`[trtc] 编码档位自适应到 ${level}：${profile.width}x${profile.height}@${profile.frameRate} ${profile.bitrate}kbps`)
        currentBitrateDisplay.value = `${profile.bitrate} kbps`
      },
    })
    // TRTC 内部按码率表推导，这里只把结果回显到统计面板，不提供调整入口
    const profile = hostRtcModule?.resolveLiveProfile(picked.width, picked.height, preFrameRate.value)
    if (profile) updateBitrateDisplay(profile.main.bitrate * 1024)
  } catch (e) {
    console.error('[live] TRTC 推流初始化失败', e)
    showError('开播失败：' + (e?.message || '未知错误'))
    isStreaming.value = false
  }
}

// ==================== SFU 推流（mediasoup producer）====================

function handleSfuEvent(message) {
  const { sfuEvent } = message
  switch (sfuEvent) {
    case 'consumer_added':
      // 直播场景仅有主播推流，无多路订阅需求，此处仅留钩子
      break
    case 'sfu_draining':
      // SFU 主动下线（部署升级）：提前重建推流链路，避免观众端等到媒体超时才恢复
      handleSfuTransportFailure('draining')
      break
    default:
      break
  }
}

/** 关闭当前信令连接并摘掉回调，避免旧连接的 onclose 再排一次重连 */
function closeSocketQuietly() {
  if (!socket) return
  try {
    socket.onopen = null
    socket.onclose = null
    socket.onerror = null
    socket.onmessage = null
    socket.close(1000, 'reconnect')
  } catch (e) { /* 已断开，无需处理 */ }
  socket = null
  stopHeartbeat()
  stopBandwidthMonitoring()
}

/**
 * 媒体面失败：SFU 重启/摘除时浏览器到 Spring 的 WebSocket 仍然正常，
 * 只靠 socket.onclose 会永远卡在推流失败状态，这里补上 transport 失败这个触发源。
 */
let sfuTransportFailedAt = 0
function handleSfuTransportFailure(state) {
  if (!isStreaming.value) return
  const now = Date.now()
  if (now - sfuTransportFailedAt < 10000) return
  sfuTransportFailedAt = now
  console.warn(`[sfu] 主播媒体 transport 异常(${state})，触发整体重连`)
  showError('媒体连接中断，正在重连...')
  handleReconnect()
}

async function initSfuPublishing() {
  if (sfuInitialized || !socket || socket.readyState !== WebSocket.OPEN || !localStream) return
  try {
    sfu = createSfuRequester({ socket, roomId: props.roomId })
    sfuDevice = await createMediasoupDevice(sfu)
    if (!sfuDevice.canProduce('audio') || !sfuDevice.canProduce('video')) {
      throw new Error('当前浏览器不支持 mediasoup 音视频推流')
    }
    sfuSendTransport = await createSendTransport(sfu, sfuDevice, {
      onFailed: handleSfuTransportFailure,
    })

    // 常规码率上限作为顶层的起点，低层按比例派生；高动态时再由 adaptNativeEncoding 抬高
    const targetBitrate = (manualBitrate ? manualBitrate : preBitrate.value * 1024) || 4000 * 1024
    const videoTrack = localStream.getVideoTracks()[0]
    const audioTrack = localStream.getAudioTracks()[0]

    if (videoTrack) {
      const settings = videoTrack.getSettings()
      const srcWidth = settings.width || 1920
      const srcHeight = settings.height || 1080
      const srcFps = Math.min(Math.round(settings.frameRate || nativeTargetFps), nativeTargetFps)
      activeFps = srcFps
      nativeTiers = buildSimulcastTiers(srcHeight, srcFps)
      baseTierBitrates = resolveTierBitrates(targetBitrate, nativeTiers)
      activeTierBitrates = baseTierBitrates.slice()
      // simulcast：index 即 spatialLayer，数组由低到高
      const encodings = nativeTiers.map((tier, i) => ({
        rid: tier.rid,
        scaleResolutionDownBy: tier.scaleResolutionDownBy,
        // minBitrate 不能省：没有下限时低层会被压到接近 0，观众端反复切层甚至短暂黑屏
        minBitrate: tier.minBitrate,
        maxBitrate: activeTierBitrates[i],
        maxFramerate: tier.maxFramerate
      }))
      // 挡位元数据：经服务端 Producer.appData 透传给观众端，用于渲染「自动/1080P/720P/480P」
      const tiers = nativeTiers.map((tier, i) => ({
        spatialLayer: i,
        label: `${tier.targetHeight}P`,
        height: tier.targetHeight,
        maxBitrate: activeTierBitrates[i]
      }))
      videoProducer = await produceTrack(sfu, sfuSendTransport, videoTrack, {
        kind: 'video',
        encodings,
        // 单位 bps（不是 kbps）：服务端 mediaCodecs 里 x-google-start-bitrate 的单位是 kbps，
        // 直接抄过来会差三个数量级。起始码率不能超过用户设定的常规上限。
        codecOptions: { videoGoogleStartBitrate: Math.min(2500 * 1024, Math.round(targetBitrate * 0.6)) },
        appData: { tiers, sourceWidth: srcWidth, sourceHeight: srcHeight }
      })
      console.log(`[sfu] 主播 simulcast ${nativeTiers.length} 层已就绪 源=${srcWidth}x${srcHeight}@${srcFps} 各层码率(kbps)=${encodings.map(e => Math.round(e.maxBitrate / 1024)).join('/')} 服务端层数=${videoProducer?.rtpParameters?.encodings?.length ?? '未知'}`)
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

    // 上行观测统一走 monitorSfuNetworkQuality（同样 2 秒一次，且会写进统计面板）。
    // 这里原本另有一个只做 console.log 的 2 秒 getStats 轮询，属于调试残留，
    // 在 CPU 已经吃紧时属于额外负担，已移除。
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
  lastSfuPacketsSent = null
  lastSfuPacketsLost = null
  lastSfuFramesDropped = null
  nativeTiers = []
  baseTierBitrates = []
  activeTierBitrates = []
  bitrateLevel = 0
  fpsReduced = false
  highMotionStreak = 0
  fpsPressureStreak = 0
  fpsRecoveryStreak = 0
  networkBadStreak = 0
  lastEncodingAdaptAt = 0
  encodingAdaptInFlight = false
}

/**
 * 运行期切换 native 编码档位。
 *
 * bitrateLevel=1 时把顶层上限抬到「常规上限 ×2，但不超过 8000kbps」，
 * 低层按同一比例派生；fps 在用户选了 60 且持续吃紧时降到 30，
 * 持续稳定一段时间后自动回到用户选择的 60，两侧都用长采样窗避免来回抖。
 */
async function applyNativeEncodingLevel(nextLevel, nextFps) {
  if (!videoProducer || !nativeTiers.length || !baseTierBitrates.length) return
  const baseTop = baseTierBitrates[baseTierBitrates.length - 1]
  const highTop = Math.min(HIGH_MOTION_BITRATE_CAP, Math.max(baseTop, baseTop * 2))
  const nextBitrates = resolveTierBitrates(nextLevel === 1 ? highTop : baseTop, nativeTiers)
  const updates = nativeTiers.map((tier, i) => ({
    maxBitrate: nextBitrates[i],
    maxFramerate: Math.min(tier.maxFramerate, nextFps)
  }))

  encodingAdaptInFlight = true
  try {
    await updateProducerEncodings(videoProducer, updates)
    activeTierBitrates = nextBitrates
    bitrateLevel = nextLevel
    if (nextFps !== activeFps) {
      const track = localStream?.getVideoTracks()[0]
      if (track) {
        try {
          await track.applyConstraints({ frameRate: { ideal: nextFps, max: nextFps } })
        } catch (e) {
          // 采集端没接受约束也没关系：编码层 maxFramerate 已同步调整
          console.warn('[sfu] 采集帧率调整失败，仅调整了编码上限', e)
        }
      }
      activeFps = nextFps
      fpsReduced = nextFps < nativeTargetFps
      // 方向变化后两个方向的计数都清零，防止旧计数立刻触发反向切换
      fpsPressureStreak = 0
      fpsRecoveryStreak = 0
    }
    lastEncodingAdaptAt = Date.now()
    const detail = `码率档=${nextLevel} 顶层=${(nextBitrates[nextBitrates.length - 1] / 1024).toFixed(0)}kbps 帧率=${activeFps}fps`
    performanceStats.stats.qualityChanges.push({ timestamp: Date.now(), reason: nextLevel ? 'high-motion' : 'network-recover', detail })
    console.warn(`[sfu] 编码自适应：${detail}`)
  } catch (e) {
    console.warn('[sfu] 编码自适应失败，保持当前档位', e)
  } finally {
    encodingAdaptInFlight = false
  }
}

/**
 * 根据上行统计决定抬码率 / 降帧率 / 回退。
 * 高动态的判据是「编码器说带宽不够或丢帧，但网络没丢包、RTT 正常、码率已贴近上限」，
 * 这样不会把真正的网络拥塞误判成高动态而继续加码。
 */
async function adaptNativeEncoding(metrics) {
  if (!videoProducer || !activeTierBitrates.length || !nativeTiers.length) return
  const now = Date.now()
  if (encodingAdaptInFlight || now - lastEncodingAdaptAt < ENCODING_ADAPT_COOLDOWN_MS) return

  const { lossRate, bitrateBps, framesPerSecond, qualityLimitationReason, rttMs, droppedFramesDelta } = metrics
  const networkClean = lossRate < 0.05 && rttMs < 200

  // 1) 帧率迟滞：降到 30 要连续吃紧约 8s；回到 60 要连续稳定约 20s。
  //    两个方向都远慢于 2s 采样周期，避免高动态边缘反复横跳。
  if (nativeTargetFps >= 60 && fpsReduced) {
    const fpsStable = framesPerSecond === 0 || framesPerSecond >= activeFps * 0.85
    const encoderHealthy = qualityLimitationReason !== 'cpu' && qualityLimitationReason !== 'bandwidth'
    const fpsHealthy = networkClean && encoderHealthy && fpsStable && droppedFramesDelta === 0
    if (fpsHealthy) {
      fpsRecoveryStreak++
      if (fpsRecoveryStreak >= FPS_RECOVER_STREAK) {
        fpsRecoveryStreak = 0
        await applyNativeEncodingLevel(bitrateLevel, nativeTargetFps)
        return
      }
    } else {
      fpsRecoveryStreak = 0
    }
  } else if (!fpsReduced && activeFps >= 60 && nativeTargetFps >= 60) {
    const fpsCollapse = framesPerSecond > 0 && framesPerSecond < activeFps * 0.8
    if ((qualityLimitationReason === 'cpu' || fpsCollapse) && networkClean) {
      fpsPressureStreak++
      if (fpsPressureStreak >= FPS_DROP_STREAK) {
        fpsPressureStreak = 0
        await applyNativeEncodingLevel(bitrateLevel, 30)
        return
      }
    } else {
      fpsPressureStreak = 0
    }
  }

  // 2) 高动态但网络健康：抬高码率上限，给编码器留出余量
  if (bitrateLevel === 0) {
    const topCap = activeTierBitrates[activeTierBitrates.length - 1]
    const nearCap = bitrateBps >= topCap * 0.75
    const encoderHungry = qualityLimitationReason === 'bandwidth' || droppedFramesDelta > 0
    if (encoderHungry && nearCap && networkClean) {
      highMotionStreak++
      if (highMotionStreak >= HIGH_MOTION_STREAK) {
        highMotionStreak = 0
        await applyNativeEncodingLevel(1, activeFps)
        return
      }
    } else {
      highMotionStreak = 0
    }
  }

  // 3) 已经抬高过，但网络转差：退回常规上限，避免拥塞恶化
  if (bitrateLevel === 1 && (lossRate > 0.08 || rttMs > 250)) {
    networkBadStreak++
    if (networkBadStreak >= NETWORK_BAD_STREAK) {
      networkBadStreak = 0
      await applyNativeEncodingLevel(0, activeFps)
    }
  } else {
    networkBadStreak = 0
  }
}

// 网络质量/码率监测：SFU 模式改用单路 producer 统计（mediasoup Producer.getStats）
async function monitorSfuNetworkQuality() {
  if (!videoProducer) return
  try {
    const stats = await videoProducer.getStats()
    let totalBytesSent = 0
    let packetsSent = 0
    let packetsLost = 0
    let framesDropped = 0
    let framesPerSecond = 0
    let qualityLimitationReason = 'none'
    let rttMs = 0
    stats.forEach(report => {
      if (report.type === 'outbound-rtp' && report.kind === 'video') {
        totalBytesSent += report.bytesSent || 0
        packetsSent += report.packetsSent || 0
        packetsLost += report.packetsLost || 0
        framesDropped += report.framesDropped || 0
        framesPerSecond = Math.max(framesPerSecond, report.framesPerSecond || 0)
        qualityLimitationReason = report.qualityLimitationReason || qualityLimitationReason
        const rtt = report.currentRoundTripTime ?? report.roundTripTime ?? 0
        if (rtt > 0) rttMs = Math.max(rttMs, rtt * 1000)
      }
      if (report.type === 'candidate-pair' && (report.nominated || report.state === 'succeeded')) {
        const rtt = report.currentRoundTripTime ?? 0
        if (rtt > 0) rttMs = Math.max(rttMs, rtt * 1000)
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

    // 丢包率必须取区间差值。packetsSent / packetsLost 都是开播以来的累计量，
    // 用累计比值的话，开播越久分母越大，早期丢的那点包会被一直摊薄却永远消不掉，
    // 表现就是网络质量一旦掉到 poor 就再也回不到 good。
    let lossRate = 0
    if (lastSfuPacketsSent !== null && packetsSent >= lastSfuPacketsSent) {
      const dSent = packetsSent - lastSfuPacketsSent
      const dLost = Math.max(0, packetsLost - lastSfuPacketsLost)
      lossRate = dSent + dLost > 0 ? dLost / (dSent + dLost) : 0
    }
    lastSfuPacketsSent = packetsSent
    lastSfuPacketsLost = packetsLost

    const droppedFramesDelta = lastSfuFramesDropped !== null && framesDropped >= lastSfuFramesDropped
      ? framesDropped - lastSfuFramesDropped
      : 0
    lastSfuFramesDropped = framesDropped

    // 高动态自适应：抬码率 / 降帧率 / 网络转差时回退，独立于面板展示
    adaptNativeEncoding({
      lossRate,
      bitrateBps,
      framesPerSecond,
      qualityLimitationReason,
      rttMs,
      droppedFramesDelta
    }).catch(() => {})

    networkQuality.value = lossRate > 0.1 || rttMs > 250 ? 'poor' : lossRate > 0.05 || rttMs > 150 ? 'average' : 'good'
    currentBitrateDisplay.value = `${(bitrateBps / 1024).toFixed(0)} kbps`
    // 供结束直播时上报汇总统计使用
    performanceStats.stats.bytesSent.add(totalBytesSent)
    performanceStats.stats.packetsLost.add(packetsLost)
    performanceStats.bandwidthHistory.push({ timestamp: now, bitrate: bitrateBps })
    if (performanceStats.bandwidthHistory.length > 300) performanceStats.bandwidthHistory.shift()
  } catch (e) {
    // producer 可能已关闭，忽略
  }
}

function handleAudienceJoined(username, nickname) {
  if (!audienceList.value.find(a => a.username === username)) {
    audienceList.value.push({ username, nickname })
    fetchAvatar(username)
  }
  // 观众数以服务端汇总为准（viewer_count 每秒推送），这里不再用本地列表长度覆盖：
  // 观众分散在多个节点时，本地列表只包含部分人。
}

function handleAudienceLeft(username) {
  audienceList.value = audienceList.value.filter(a => a.username !== username)
}

function updateViewerCount(count) {
  viewerCount.value = count
}

function handleChatMessage(message) {
  appendChatMessage(message)
  scrollChatToBottom()
}

function newClientId() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `c_${Date.now()}_${Math.random().toString(16).slice(2)}`
}

function sendChatMessage() {
  const text = chatInput.value.trim()
  if (!text) return
  const clientId = newClientId()
  const message = {
    type: 'chat_message',
    roomId: props.roomId,
    message: text,
    username: currentUsername.value,
    isHost: true,
    clientId
  }
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    showError('连接已断开，无法发送消息')
    handleReconnect()
    return
  }
  if (connectionState !== 2) {
    showError('连接已断开，正在尝试重新连接...')
    handleReconnect()
    return
  }
  socket.send(JSON.stringify(message))
  fetchAvatar(currentUsername.value)
  // 乐观渲染：主播消息绕过采样，但本地先插入可避免等待合批窗口
  chatMessages.value.push({
    clientId,
    username: currentUsername.value,
    nickname: '',
    text,
    isHost: true,
    isMyMessage: true,
    pending: true,
    failed: false
  })
  trimChatMessages()
  chatInput.value = ''
  scrollChatToBottom()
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

function stopStreamQuietly(stream) {
  if (!stream) return
  stream.getTracks().forEach((track) => {
    try {
      track.stop()
    } catch (e) {
      /* 已经停止，忽略 */
    }
  })
}

/**
 * 释放所有本地采集资源（幂等）
 *
 * 顺序有讲究：先停 localStream（推给 SFU 的合成流），再停原始采集流，
 * 最后关 AudioContext —— 反过来的话 WebAudio 图还在跑，可能继续从已停止的源拉数据。
 */
function releaseLocalMedia() {
  stopStreamQuietly(localStream)
  localStream = null

  stopStreamQuietly(captureStream)
  captureStream = null

  stopStreamQuietly(micCaptureStream)
  micCaptureStream = null

  if (mixAudioContext) {
    try {
      mixAudioContext.close()
    } catch (e) {
      /* ignore */
    }
    mixAudioContext = null
  }

  // 清掉预览，避免停止后画面定格在最后一帧，看起来像还在直播
  if (localVideoRef.value) {
    localVideoRef.value.srcObject = null
  }
}

/**
 * 强制切断信令连接
 *
 * 先把回调摘掉再 close：否则 onclose 里的 handleReconnect 会排一个重连定时器，
 * 出现"已下播但 WSS 还在后台反复重连"的情况。
 */
function closeSocketForcefully(reason = 'stream ended') {
  if (!socket) return
  const closing = socket
  socket = null

  closing.onopen = null
  closing.onmessage = null
  closing.onerror = null
  closing.onclose = null

  try {
    closing.close(1000, reason)
  } catch (e) {
    try {
      closing.close()
    } catch (e2) {
      /* ignore */
    }
  }
  connectionState = 0
}

function endStream() {
  // 幂等防护：浏览器"停止共享"事件与用户点"结束直播"可能先后到达
  if (!isStreaming.value && !socket && !localStream && !captureStream) return

  showEndConfirm.value = false

  // 1. 先发下播通知 —— WSS 关闭后就再也发不出去了，必须放在最前面
  if (socket && socket.readyState === WebSocket.OPEN) {
    try {
      const duration = Math.floor((Date.now() - performanceStats.startTime) / 1000)
      socket.send(JSON.stringify({
        type: 'end_stream',
        roomId: props.roomId,
        duration: duration,
        stats: getPerformanceStats()
      }))
    } catch (e) {
      console.warn('[live] 下播通知发送失败', e)
    }
  }

  // 2. 立刻标记主动关闭，阻断任何排队中的重连
  manualClose()

  // 3. 先关媒体链路（closeProducer 还要借 socket 发信令），再停采集
  closeSfuResources()
  if (hostRtc) {
    hostRtc.stop().catch((e) => console.warn('[live] 退出 TRTC 房间失败', e))
  }
  releaseLocalMedia()

  // 4. 停所有定时器
  clearInterval(timerInterval)
  timerInterval = null
  clearTimeout(trtcRecoverTimer)
  trtcRecoverTimer = null
  trtcRecoverAttempts = 0
  stopHeartbeat()
  stopBandwidthMonitoring()

  // 5. 强制切断 WSS
  closeSocketForcefully('stream ended')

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

function updateBitrateDisplay(bitrateBps) {
  const kbps = (bitrateBps / 1024).toFixed(0)
  currentBitrateDisplay.value = kbps + ' kbps'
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
    kickToLogin()
    return
  }
  startHttpHeartbeat()
  currentUsername.value = getCurrentUsername()
  checkMicrophone()
  // 先解析模式，让开播设置面板按当前模式渲染；native 默认沿用原来的 60fps，
  // 用户可自行改成 30fps，高动态时还会再自动降一档
  await resolveRtcMode()
  if (rtcMode.value === RtcMode.NATIVE) preFrameRate.value = 60

  beforeUnloadHandler = (e) => {
    if (isStreaming.value) {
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
  // 组件销毁是最后一道兜底：用户点返回、路由跳走时不会走 endStream
  if (hostRtc) {
    hostRtc.stop().catch((e) => console.warn('[live] 卸载时退出 TRTC 失败', e))
  }
  releaseLocalMedia()
  closeSocketForcefully('component unmounted')
  clearInterval(timerInterval)
  clearInterval(heartbeatInterval)
  clearTimeout(heartbeatTimeout)
  stopBandwidthMonitoring()
})
</script>

<style scoped>
.host-page {
  --ls-bg: #f0f2f5;
  --ls-panel: #ffffff;
  --ls-border: #e8eaed;
  --ls-border-soft: #f1f3f4;
  --ls-text: #1a1a1a;
  --ls-text-2: #5f6368;
  --ls-text-3: #9aa0a6;
  --ls-accent: #1a73e8;
  --ls-accent-hover: #1765cc;
  --ls-accent-soft: #e8f0fe;
  --ls-live: #d93025;
  --ls-live-soft: #fce8e6;
  --ls-ok: #34a853;
  --ls-ok-soft: #e6f4ea;
  --ls-warn: #f9ab00;
  --ls-hover: #f5f6f8;
  --ls-radius: 10px;

  height: 100%;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  position: relative;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  background: var(--ls-bg);
  color: var(--ls-text);
}

/* ==================== 顶栏 ==================== */
.header {
  background: var(--ls-panel);
  border-bottom: 1px solid var(--ls-border);
  padding: 12px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  flex-shrink: 0;
}

.header h1 {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
  color: var(--ls-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

/* ==================== 开播前的设置页 ==================== */
.start-stream-container {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 28px 20px 32px;
  background: var(--ls-bg);
}

.btn-container {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
  max-width: 500px;
  margin-top: 16px;
}

.start-stream-btn {
  background: var(--ls-accent);
  color: #fff;
  border: none;
  padding: 11px 20px;
  font-size: 14px;
  font-weight: 600;
  font-family: inherit;
  border-radius: 8px;
  cursor: pointer;
  transition: background 0.18s ease;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
}

.start-stream-btn:hover {
  background: var(--ls-accent-hover);
}

.start-stream-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

/* 第二个按钮是次要操作（返回），使用描边幽灵按钮 */
.start-stream-btn + .start-stream-btn {
  background: var(--ls-panel);
  color: var(--ls-text-2);
  border: 1px solid var(--ls-border);
}

.start-stream-btn + .start-stream-btn:hover {
  background: var(--ls-hover);
  color: var(--ls-text);
}

.start-stream-btn i {
  font-size: 13px;
}

.stream-settings {
  background: var(--ls-panel);
  padding: 24px;
  border: 1px solid var(--ls-border-soft);
  border-radius: var(--ls-radius);
  width: 100%;
  max-width: 500px;
  box-sizing: border-box;
}

.stream-settings h3 {
  margin: 0 0 20px;
  color: var(--ls-text);
  font-size: 15px;
  font-weight: 700;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--ls-border-soft);
}

.setting-group {
  margin-bottom: 18px;
}

.setting-group label {
  display: block;
  margin-bottom: 8px;
  font-weight: 500;
  color: var(--ls-text-2);
  font-size: 13px;
}

.setting-group input,
.setting-group textarea {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--ls-border);
  border-radius: 8px;
  font-size: 14px;
  font-family: inherit;
  color: var(--ls-text);
  background: var(--ls-panel);
  box-sizing: border-box;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}

.setting-group input::placeholder,
.setting-group textarea::placeholder {
  color: var(--ls-text-3);
}

.setting-group input:focus,
.setting-group textarea:focus {
  border-color: var(--ls-accent);
  box-shadow: 0 0 0 3px var(--ls-accent-soft);
  outline: none;
}

.setting-group textarea {
  height: 92px;
  resize: vertical;
  line-height: 1.6;
}

.bitrate-settings {
  margin-bottom: 18px;
}

.bitrate-settings > label {
  display: block;
  margin-bottom: 10px;
  font-weight: 500;
  color: var(--ls-text-2);
  font-size: 13px;
}

.bitrate-control-row {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 12px;
}

/* TRTC 模式下的分辨率 / 帧率选择器 */
.rtc-select {
  flex: 1;
  min-width: 0;
  padding: 8px 10px;
  border: 1px solid #e0e0e0;
  border-radius: 8px;
  background: #fff;
  font-size: 0.9rem;
  color: #1a1a1a;
  outline: none;
  cursor: pointer;
  transition: border-color 0.2s;
}

.rtc-select:focus {
  border-color: #4a90d9;
}

.bitrate-slider {
  flex: 1;
  height: 4px;
  -webkit-appearance: none;
  appearance: none;
  background: var(--ls-border);
  border-radius: 2px;
  outline: none;
  cursor: pointer;
}

.bitrate-slider::-webkit-slider-thumb {
  -webkit-appearance: none;
  appearance: none;
  width: 16px;
  height: 16px;
  border-radius: 50%;
  background: var(--ls-accent);
  border: 2px solid #fff;
  cursor: pointer;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.18);
}

.bitrate-slider::-moz-range-thumb {
  width: 16px;
  height: 16px;
  border-radius: 50%;
  background: var(--ls-accent);
  border: 2px solid #fff;
  cursor: pointer;
}

.bitrate-value-label {
  font-weight: 600;
  color: var(--ls-accent);
  min-width: 78px;
  text-align: right;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}

.bitrate-presets {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
  flex-wrap: wrap;
}

.bitrate-preset {
  padding: 4px 12px;
  border-radius: 6px;
  background: var(--ls-hover);
  border: 1px solid transparent;
  color: var(--ls-text-2);
  font-size: 12px;
  cursor: pointer;
  transition: all 0.16s ease;
}

.bitrate-preset:hover {
  background: #eceff1;
  color: var(--ls-text);
}

.bitrate-preset.active {
  background: var(--ls-accent-soft);
  border-color: var(--ls-accent);
  color: var(--ls-accent);
  font-weight: 600;
}

.bitrate-tip {
  display: flex;
  align-items: flex-start;
  gap: 7px;
  font-size: 12px;
  line-height: 1.6;
  color: var(--ls-text-3);
  margin-top: 10px;
  padding: 10px 12px;
  background: var(--ls-hover);
  border-radius: 8px;
}

.bitrate-tip i {
  color: var(--ls-text-3);
  font-size: 12px;
  margin-top: 3px;
  flex-shrink: 0;
}

.mic-check {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 18px;
  padding: 12px 14px;
  background: var(--ls-hover);
  border-radius: 8px;
}

.mic-check i {
  font-size: 16px;
  color: var(--ls-text-2);
  flex-shrink: 0;
}

.mic-check p {
  margin: 0;
  color: var(--ls-text-2);
  font-size: 13px;
  line-height: 1.5;
}

.mic-check :deep(.success) {
  color: var(--ls-ok);
}

.mic-check :deep(.error) {
  color: var(--ls-live);
}

/* ==================== 直播中三栏 ==================== */
.stream-container {
  width: 100%;
  display: flex;
  flex: 1;
  min-height: 0;
  background: var(--ls-bg);
  position: relative;
  gap: 12px;
  padding: 12px;
  box-sizing: border-box;
}

.video-container {
  flex: 1;
  min-width: 0;
  background: #202124;
  position: relative;
  overflow: hidden;
  border-radius: var(--ls-radius);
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
  background: linear-gradient(transparent, rgba(0, 0, 0, 0.65));
  color: #fff;
  padding: 40px 16px 14px;
  pointer-events: none;
}

.video-title {
  font-size: 14px;
  margin-bottom: 4px;
  font-weight: 600;
}

.video-desc {
  font-size: 12px;
  opacity: 0.85;
  margin-bottom: 6px;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.video-host {
  font-size: 12px;
  opacity: 0.85;
  display: flex;
  align-items: center;
  gap: 6px;
}

.controls {
  position: absolute;
  top: 12px;
  right: 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.control-btn {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: rgba(32, 33, 36, 0.55);
  color: #fff;
  border: none;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  font-size: 14px;
  transition: background 0.18s ease;
  backdrop-filter: blur(4px);
}

.control-btn:hover {
  background: rgba(32, 33, 36, 0.8);
}

.network-quality {
  position: absolute;
  top: 14px;
  left: 14px;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  transition: background 0.18s ease;
}

.network-quality.good {
  background: var(--ls-ok);
}

.network-quality.average {
  background: var(--ls-warn);
}

.network-quality.poor {
  background: var(--ls-live);
}

/* ==================== 观众列表 ==================== */
.sidebar {
  flex: 0 1 232px;
  min-width: 200px;
  background: var(--ls-panel);
  border: 1px solid var(--ls-border-soft);
  display: flex;
  flex-direction: column;
  border-radius: var(--ls-radius);
  overflow: hidden;
}

.sidebar-header {
  padding: 14px 16px;
  border-bottom: 1px solid var(--ls-border-soft);
  flex-shrink: 0;
}

.sidebar-header h2 {
  margin: 0;
  font-size: 13px;
  font-weight: 700;
  color: var(--ls-text);
  display: flex;
  align-items: center;
  gap: 8px;
}

.sidebar-header h2 i {
  margin: 0;
  color: var(--ls-accent);
  font-size: 12px;
}

.audience-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
  min-height: 0;
}

.audience-item {
  display: flex;
  align-items: center;
  padding: 7px 8px;
  border-radius: 6px;
  transition: background 0.16s ease;
}

.audience-item:hover {
  background: var(--ls-hover);
}

.audience-avatar {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  background-size: cover;
  background-position: center;
  margin-right: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  color: #fff;
  font-size: 12px;
  flex-shrink: 0;
}

.audience-name {
  flex: 1;
  min-width: 0;
  font-weight: 500;
  color: var(--ls-text-2);
  font-size: 13px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.sidebar-footer {
  padding: 10px;
  border-top: 1px solid var(--ls-border-soft);
  flex-shrink: 0;
}

.stats {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  margin-bottom: 10px;
}

.stat-item {
  text-align: center;
  padding: 8px 4px;
  border-radius: 6px;
  background: var(--ls-hover);
  min-width: 0;
}

.stat-value {
  font-weight: 700;
  font-size: 13px;
  color: var(--ls-text);
  margin-bottom: 2px;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.stat-label {
  font-size: 11px;
  color: var(--ls-text-3);
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
}

.stat-label i {
  font-size: 10px;
  color: var(--ls-text-3);
}

.stop-btn {
  background: var(--ls-live);
  color: #fff;
  border: none;
  padding: 9px 16px;
  border-radius: 8px;
  cursor: pointer;
  font-weight: 600;
  font-family: inherit;
  font-size: 13px;
  transition: background 0.18s ease;
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}

.stop-btn:hover {
  background: #b3261e;
}

.no-audience {
  text-align: center;
  padding: 36px 16px;
  color: var(--ls-text-3);
  font-size: 12px;
}

.no-audience i {
  font-size: 22px;
  margin-bottom: 10px;
  color: #dadce0;
  display: block;
}

/* ==================== 聊天 ==================== */
.chat-container {
  flex: 0 1 320px;
  min-width: 260px;
  min-height: 0;
  display: flex;
  flex-direction: column;
  border-radius: var(--ls-radius);
  border: 1px solid var(--ls-border-soft);
  background: var(--ls-panel);
  overflow: hidden;
}

.chat-header {
  padding: 14px 16px;
  border-bottom: 1px solid var(--ls-border-soft);
  flex-shrink: 0;
}

.chat-header h2 {
  margin: 0;
  font-size: 13px;
  font-weight: 700;
  color: var(--ls-text);
  display: flex;
  align-items: center;
  gap: 8px;
}

.chat-header h2 i {
  margin: 0;
  color: var(--ls-accent);
  font-size: 12px;
}

.chat-messages {
  flex: 1;
  min-height: 0;
  padding: 12px;
  overflow-y: auto;
}

.message {
  display: flex;
  margin-bottom: 12px;
}

.message.my-message {
  flex-direction: row-reverse;
}

.message-avatar {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  background-size: cover;
  background-position: center;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  color: #fff;
  font-size: 11px;
  flex-shrink: 0;
  margin: 0 8px;
}

.message-content {
  max-width: 74%;
  min-width: 0;
}

.message-username {
  font-size: 11px;
  color: var(--ls-text-3);
  margin-bottom: 3px;
}

.my-message .message-username {
  text-align: right;
}

.message-username.host {
  color: var(--ls-accent);
  font-weight: 600;
}

.message-text {
  background: var(--ls-hover);
  padding: 8px 12px;
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.5;
  word-break: break-word;
  color: var(--ls-text);
}

.my-message .message-text {
  background: var(--ls-accent-soft);
  color: var(--ls-text);
}

.chat-input-container {
  padding: 10px;
  border-top: 1px solid var(--ls-border-soft);
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.chat-input {
  flex: 1;
  min-width: 0;
  padding: 9px 12px;
  border: 1px solid var(--ls-border);
  border-radius: 8px;
  font-size: 13px;
  font-family: inherit;
  color: var(--ls-text);
  background: var(--ls-panel);
  outline: none;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}

.chat-input::placeholder {
  color: var(--ls-text-3);
}

.chat-input:focus {
  border-color: var(--ls-accent);
  box-shadow: 0 0 0 3px var(--ls-accent-soft);
}

.send-message-btn {
  background: var(--ls-accent);
  color: #fff;
  border: none;
  width: 36px;
  height: 36px;
  border-radius: 8px;
  flex-shrink: 0;
  cursor: pointer;
  font-size: 13px;
  transition: background 0.18s ease;
  display: flex;
  align-items: center;
  justify-content: center;
}

.send-message-btn:hover {
  background: var(--ls-accent-hover);
}

.no-messages {
  text-align: center;
  padding: 36px 16px;
  color: var(--ls-text-3);
  font-size: 12px;
}

.no-messages i {
  font-size: 20px;
  margin-bottom: 10px;
  color: #dadce0;
  display: block;
}

/* ==================== 提示与弹窗（限制在本页内） ==================== */
.error-message {
  position: absolute;
  top: 16px;
  left: 50%;
  transform: translateX(-50%);
  background: var(--ls-live-soft);
  border: 1px solid #f6c7c3;
  color: var(--ls-live);
  padding: 10px 18px;
  border-radius: 8px;
  z-index: 300;
  font-size: 13px;
  font-weight: 500;
  max-width: 90%;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
}

.confirmation-modal {
  position: absolute;
  inset: 0;
  background: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(3px);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 200;
  padding: 20px;
}

.confirmation-modal .modal-content {
  background: var(--ls-panel);
  border: 1px solid var(--ls-border);
  padding: 24px;
  border-radius: 12px;
  max-width: 380px;
  width: 100%;
  text-align: center;
  box-shadow: 0 8px 28px rgba(0, 0, 0, 0.14);
}

.confirmation-modal h3 {
  margin: 0 0 10px;
  color: var(--ls-text);
  font-size: 15px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
}

.confirmation-modal h3 i {
  color: var(--ls-live);
  font-size: 14px;
}

.confirmation-modal p {
  color: var(--ls-text-2);
  font-size: 13px;
  line-height: 1.6;
  margin: 0 0 22px;
}

.modal-buttons {
  display: flex;
  gap: 10px;
}

.modal-btn {
  flex: 1;
  padding: 9px 16px;
  border-radius: 8px;
  border: 1px solid transparent;
  cursor: pointer;
  font-weight: 600;
  font-size: 13px;
  font-family: inherit;
  transition: background 0.18s ease;
}

.modal-btn.cancel {
  background: var(--ls-panel);
  border-color: var(--ls-border);
  color: var(--ls-text-2);
}

.modal-btn.cancel:hover {
  background: var(--ls-hover);
  color: var(--ls-text);
}

.modal-btn.confirm {
  background: var(--ls-live);
  color: #fff;
}

.modal-btn.confirm:hover {
  background: #b3261e;
}

/* ==================== 滚动条 ==================== */
.audience-list::-webkit-scrollbar,
.chat-messages::-webkit-scrollbar,
.start-stream-container::-webkit-scrollbar {
  width: 8px;
}

.audience-list::-webkit-scrollbar-thumb,
.chat-messages::-webkit-scrollbar-thumb,
.start-stream-container::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.audience-list::-webkit-scrollbar-thumb:hover,
.chat-messages::-webkit-scrollbar-thumb:hover,
.start-stream-container::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.audience-list::-webkit-scrollbar-track,
.chat-messages::-webkit-scrollbar-track,
.start-stream-container::-webkit-scrollbar-track {
  background: transparent;
}

/* ==================== 响应式 ==================== */
@media (max-width: 1280px) {
  .sidebar {
    flex: 0 1 200px;
    min-width: 180px;
  }

  .chat-container {
    flex: 0 1 280px;
    min-width: 240px;
  }
}

@media (max-width: 1080px) {
  .stream-container {
    flex-wrap: wrap;
    overflow-y: auto;
    align-content: flex-start;
  }

  .video-container {
    flex: 1 1 100%;
    height: 46vh;
    min-height: 260px;
  }

  .sidebar,
  .chat-container {
    flex: 1 1 300px;
    min-width: 260px;
    min-height: 300px;
  }
}

@media (max-width: 768px) {
  .start-stream-container {
    padding: 16px 12px 24px;
  }

  .stream-settings {
    padding: 18px;
  }

  .stream-container {
    padding: 8px;
    gap: 8px;
    flex-direction: column;
  }

  .video-container {
    flex: 0 0 40vh;
    min-height: 200px;
  }

  .sidebar,
  .chat-container {
    flex: 0 0 auto;
    min-height: 260px;
    max-height: 320px;
  }

  .controls {
    flex-direction: row;
    top: 12px;
    right: 12px;
  }
}
</style>
