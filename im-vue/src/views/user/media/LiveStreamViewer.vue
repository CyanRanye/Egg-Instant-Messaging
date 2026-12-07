<template>
  <div class="viewer-page">
    <div class="top-bar" v-if="!isFullscreen">
      <div class="top-bar-left">
        <button class="top-btn back-btn" @click="$emit('back')" title="返回">
          <i class="fas fa-arrow-left"></i>
        </button>
        <div class="room-info">
          <span class="room-title">{{ roomTitle }}</span>
          <span class="stream-desc" v-if="streamDesc">{{ streamDesc }}</span>
          <span class="room-divider"></span>
          <span class="host-name"><i class="fas fa-user-circle"></i>{{ hostUsername }}</span>
        </div>
      </div>

      <div class="top-bar-right">
        <div class="metric-item viewers" title="观看人数">
          <i class="fas fa-user"></i>
          <span class="metric-value" :key="formattedViewerCount">{{ formattedViewerCount }}</span>
        </div>

        <div class="metric-item network-metric" :title="networkQualityTooltip">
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

        <button
          class="top-btn"
          :class="{ active: danmakuEnabled }"
          @click="toggleDanmaku"
          :title="danmakuEnabled ? '关闭弹幕' : '开启弹幕'"
        >
          <i class="fas fa-comment-dots"></i>
        </button>

        <div class="volume-wrapper">
          <button class="top-btn" @click="toggleMute" :title="isMuted ? '取消静音' : '静音'">
            <i :class="volumeIcon"></i>
          </button>
          <input
            type="range"
            class="volume-slider"
            v-model.number="volumeLevel"
            min="0"
            max="1"
            step="0.01"
            :style="{ '--vol': Math.round(volumeLevel * 100) + '%' }"
            title="音量"
            @input="onVolumeChange"
          >
        </div>

        <button class="top-btn" @click="toggleStretchMode" :title="stretchTitle">
          <i :class="stretchIcon"></i>
        </button>

        <button class="top-btn" @click="toggleFullscreen" :title="isFullscreen ? '退出全屏' : '全屏'">
          <i :class="isFullscreen ? 'fas fa-compress' : 'fas fa-expand'"></i>
        </button>
      </div>
    </div>

    <div class="main-content" ref="mainContentRef" :class="{ 'fullscreen-mode': isFullscreen, 'pseudo-fullscreen': pseudoFullscreen }">
      <div class="video-container" ref="videoContainerRef">
        <video ref="remoteVideoRef" playsinline autoplay :class="stretchClass"></video>

        <!-- 弹幕飘屏层：盖在画面上、不挡交互，控件层级更高 -->
        <DanmakuOverlay
          ref="danmakuRef"
          :max-on-screen="DANMAKU_MAX_ON_SCREEN"
          :speed="DANMAKU_SPEED"
        />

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

        <!-- 全屏时顶栏隐藏，用悬浮 HUD 保留直播标识与人气 -->
        <div class="fullscreen-hud" v-if="isFullscreen">
          <span class="hud-title">{{ roomTitle }}</span>
          <span class="hud-count">
            <i class="fas fa-user"></i>{{ formattedViewerCount }}
          </span>
        </div>
      </div>

      <div class="chat-container" v-if="!isFullscreen">
        <div class="chat-header">
          <h3><i class="fas fa-comment-dots"></i> 直播互动</h3>
          <span class="chat-online">
            <i class="fas fa-circle"></i>{{ formattedViewerCount }} 人在看
          </span>
        </div>

        <div class="chat-messages" ref="chatMessagesRef">
          <div v-if="chatMessages.length === 0" class="no-messages">
            <i class="fas fa-comment"></i>
            <span>发送消息与主播和其他观众互动</span>
          </div>
          <div
            v-for="(msg, idx) in chatMessages"
            :key="msg.clientId || 'idx-' + idx"
            class="message"
            :class="{ 'my-message': msg.isMyMessage }"
          >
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
          <input type="text" v-model="chatInput" placeholder="说点什么，和大家聊聊…" maxlength="200" @keypress="onChatKeypress">
          <button class="send-btn" @click="sendChatMessage" title="发送">
            <i class="fas fa-paper-plane"></i>
          </button>
        </div>
      </div>
    </div>

    <div class="stream-notice" v-if="noticeMessage">{{ noticeMessage }}</div>
    <div class="error-message" v-if="errorMessage">{{ errorMessage }}</div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick, watch } from 'vue'
import { useAvatar } from '@/composables/useAvatar.js'
import { startHeartbeat, stopHeartbeat } from '@/js/common/online.js'
import { kickToLogin } from '@/js/common/desktop-nav.js'
import { getAccessToken as _getAccessToken, ensureAccessToken } from '@/js/common/token-manager.js'
import { createSfuRequester, createMediasoupDevice, createRecvTransport, setPreferredLayers } from '@/composables/useSfuSession.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { loadRtcConfig } from '@/rtc/config.js'
import { attachHeartbeat } from '../../../utils/wsHeartbeat'
import { buildWsUrl } from '../../../js/common/ws-url.js'
import { createAvatarCache } from '../../../js/common/avatar-cache.js'
import DanmakuOverlay from './DanmakuOverlay.vue'
import { readDanmakuDefault } from '../../../js/common/settings.js'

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
  RTT_THRESHOLD_MEDIUM: 150,
  /** 解码丢帧率超过该值说明端侧/网络已跟不上，和丢包一样要触发降层 */
  FRAME_DROP_THRESHOLD_HIGH: 0.05,
  FRAME_DROP_THRESHOLD_LOW: 0.01,
  /** 抖动单位 ms；RTP jitter 原始值是秒 */
  JITTER_THRESHOLD_HIGH: 80,
  JITTER_THRESHOLD_LOW: 30
}

const ConnectionState = { DISCONNECTED: 0, CONNECTING: 1, CONNECTED: 2, RECONNECTING: 3 }

/**
 * 清晰度挡位由主播上报的 tiers 实时生成（见 qualityOptions），不做硬编码。
 * 1080P 源对应 480P / 720P / 1080P 三层，720P 源退化为 480P / 720P 两层。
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
// 清晰度挡位（SFU 拉流）
const qualityMenuOpen = ref(false)
const qualityIndex = ref(0)
const videoLayerCount = ref(1)
const videoTiers = ref([])
const isFullscreen = ref(false)
/** 手机浏览器不支持对普通 DOM 请求全屏时，退化为页面内全屏（见 toggleFullscreen） */
const pseudoFullscreen = ref(false)
const streamEnded = ref(false)
const showReconnectBtn = ref(false)
const chatInput = ref('')
const chatMessages = ref([])
// 弹幕洪流下限制消息条数：避免 DOM 与内存随直播时长无限增长
const MAX_CHAT_MESSAGES = 200

const danmakuRef = ref(null)
// 飘屏只开放两个可调项：同屏上限与速度
const DANMAKU_MAX_ON_SCREEN = 20
const DANMAKU_SPEED = 120
// 单帧上屏节流：服务端一帧最多 20 条，全塞进去会让同屏瞬间挤爆、每条只闪一下。
// 正常弹幕量远低于这个值，不丢；洪峰时前端再抽一次样，保证飘屏可读。
const DANMAKU_MAX_PER_FRAME = 3
// 进入直播间时按系统设置里的「默认开启弹幕」初始化；页面内切换只影响本次会话
const danmakuEnabled = ref(readDanmakuDefault())

/**
 * 对齐服务端下发的弹幕状态。关闭时立刻清场，
 * 避免已上屏的弹幕继续飞完 —— 用户点关闭的预期是「现在就没了」。
 */
function syncDanmakuState(enabled) {
  if (typeof enabled !== 'boolean') return
  danmakuEnabled.value = enabled
  if (!enabled) {
    danmakuRef.value?.clear()
  }
}

/**
 * 弹幕飘屏帧。
 * 服务端已做房间级采样，这里不再二次抽样，只负责上屏；
 * 同屏上限由飘屏组件兜底（超出直接丢弃）。
 */
function handleDanmakuBatch(message) {
  if (!danmakuEnabled.value) return
  const items = Array.isArray(message.items) ? message.items : []
  let rendered = 0
  for (const item of items) {
    // 帧内节流：洪峰时只让前几条上屏，其余丢弃（服务端已采样，这里是为了渲染平滑）
    if (rendered >= DANMAKU_MAX_PER_FRAME) break
    if (!item || !item.message) continue
    danmakuRef.value?.push({
      text: item.message,
      clientId: item.clientId || null,
      isHost: item.isHost === true
    })
    rendered++
  }
}

/**
 * 开关弹幕：本地立即生效，同时通知服务端退订 / 订阅弹幕频道。
 * 关闭后后端不再为这条连接投递弹幕帧，不是前端隐藏。
 * 300ms 节流：连点只让第一次生效，避免连续退订/订阅把服务端打乱。
 */
let danmakuToggleLockedUntil = 0
function toggleDanmaku() {
  const now = Date.now()
  if (now < danmakuToggleLockedUntil) return
  danmakuToggleLockedUntil = now + 300

  const next = !danmakuEnabled.value
  syncDanmakuState(next)
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({
      type: 'set_danmaku',
      roomId: props.roomId,
      danmakuEnabled: next
    }))
  }
}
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

/** 帧内消息仍然逐条渲染，但只滚一次、只裁一次 */
function handleChatBatch(message) {
  const items = Array.isArray(message.items) ? message.items : []
  for (const item of items) {
    appendChatMessage(item)
  }
  scrollChatToBottom()
}

/**
 * 追加一条弹幕。
 * 自己发的已经在发送时本地插入，帧回显按 clientId 去重 ——
 * 这也是「自己的弹幕必见」的实现基础：即使被服务端采样丢弃，本地那条仍然在。
 */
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
/** 解码丢帧也是累计量；以及当前统计对应的 video consumer，避免取到音频轨 */
let lastSfuFramesDropped = null
let lastSfuFramesDecoded = null
let statsConsumerId = null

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
      // 偏好随 join 一起带回：服务端据此决定是否订阅弹幕频道（关闭后不再投递）
      danmakuEnabled: danmakuEnabled.value,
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

/**
 * 媒体面失败触发整体重连。
 * 与 socket.onclose 不同，SFU 进程重启/SFU 被摘除时浏览器到 Spring 的信令连接仍然正常，
 * 只靠 onclose 会永远停在最后一帧；这里补上「transport failed / 持续 disconnected」这个触发源。
 */
let sfuTransportFailedAt = 0
function handleSfuTransportFailure(state) {
  if (streamEnded.value) return
  const now = Date.now()
  // 10s 去抖：一次故障会同时影响多个 transport / consumer，避免重复排队重连
  if (now - sfuTransportFailedAt < 10000) return
  sfuTransportFailedAt = now
  console.warn(`[sfu] 媒体 transport 异常(${state})，触发整体重连`)
  showNotice('媒体连接中断，正在重连...')
  handleReconnect(`sfu-transport-${state}`)
}

/** 定频采集网络质量：数据源为 mediasoup Consumer 的入站统计 */
function startBandwidthMonitoring() {
  if (bandwidthMonitorInterval) clearInterval(bandwidthMonitorInterval)
  bandwidthMonitorInterval = setInterval(() => {
    monitorSfuNetworkQuality()
  }, VIEWER_BANDWIDTH_CONFIG.MONITOR_INTERVAL)
}

// 网络质量/码率监测：基于 mediasoup 视频 Consumer 的入站统计
async function monitorSfuNetworkQuality() {
  // 必须显式挑视频 consumer：Map 里第一个可能是音频，之前那样会拿到全 0 统计，
  // 自动选层永远看不到真实丢包/丢帧，表现为「卡了却不降层」。
  const consumer = [...sfuConsumers.values()].find(c => c.kind === 'video')
  if (!consumer) return
  try {
    // consumer 换了（重连 / 主播重开播）就重置基线，否则累计量差值会算错
    if (statsConsumerId !== consumer.id) {
      statsConsumerId = consumer.id
      lastSfuBytes = null
      lastSfuBytesTs = null
      lastSfuPacketsReceived = null
      lastSfuPacketsLost = null
      lastSfuFramesDropped = null
      lastSfuFramesDecoded = null
    }

    const stats = await consumer.getStats()
    let bytesReceived = 0
    let packetsReceived = 0
    let packetsLost = 0
    let framesDropped = 0
    let framesDecoded = 0
    let jitterSeconds = 0
    let rttMs = 0
    let currentBitrate = 0
    stats.forEach(report => {
      if (report.type === 'inbound-rtp' && report.kind === 'video') {
        bytesReceived = report.bytesReceived || 0
        packetsReceived = report.packetsReceived || 0
        packetsLost = report.packetsLost || 0
        framesDropped = report.framesDropped || 0
        framesDecoded = report.framesDecoded ?? report.framesReceived ?? 0
        jitterSeconds = report.jitter || 0
      }
      if (report.type === 'candidate-pair' && (report.nominated || report.state === 'succeeded')) {
        const rtt = report.currentRoundTripTime ?? 0
        if (rtt > 0) rttMs = Math.max(rttMs, rtt * 1000)
      }
    })
    const now = performance.now()
    if (lastSfuBytesTs && lastSfuBytes !== null && bytesReceived >= lastSfuBytes) {
      const dt = (now - lastSfuBytesTs) / 1000
      if (dt > 0) currentBitrate = ((bytesReceived - lastSfuBytes) * 8) / dt
    }
    lastSfuBytes = bytesReceived
    lastSfuBytesTs = now

    // 丢包率取区间差值：累计比值会把早期丢包一直摊薄，质量指示一旦掉下去就回不来。
    let lossRate = 0
    if (lastSfuPacketsReceived !== null && packetsReceived >= lastSfuPacketsReceived) {
      const dRecv = packetsReceived - lastSfuPacketsReceived
      const dLost = Math.max(0, packetsLost - lastSfuPacketsLost)
      lossRate = dRecv + dLost > 0 ? dLost / (dRecv + dLost) : 0
    }
    lastSfuPacketsReceived = packetsReceived
    lastSfuPacketsLost = packetsLost

    // 解码丢帧率同样取区间差值：编码端或解码端丢帧不会算进网络丢包，
    // 但观众看到的就是卡顿，必须作为一个独立的降层信号。
    let frameDropRate = 0
    if (lastSfuFramesDropped !== null && lastSfuFramesDecoded !== null &&
        framesDropped >= lastSfuFramesDropped && framesDecoded >= lastSfuFramesDecoded) {
      const dDropped = framesDropped - lastSfuFramesDropped
      const dDecoded = framesDecoded - lastSfuFramesDecoded
      frameDropRate = dDropped + dDecoded > 0 ? dDropped / (dDropped + dDecoded) : 0
    }
    lastSfuFramesDropped = framesDropped
    lastSfuFramesDecoded = framesDecoded

    const jitterMs = jitterSeconds * 1000
    updateNetworkQualityIndicator(lossRate, rttMs, currentBitrate, frameDropRate, jitterMs)
    updateBitrateDisplay(currentBitrate, lossRate, rttMs)
    adaptQualityLayer({ lossRate, frameDropRate, jitterMs, rttMs })
  } catch (e) {
    // consumer 可能已关闭，忽略
  }
}

/**
 * 「自动」挡位下的自动选层。
 *
 * 降档信号不再只看网络丢包：解码丢帧、抖动、RTT 同样会让观众感到卡，
 * 而且编码端丢帧根本不会体现在 packetsLost 上——只看丢包就会出现「卡但不降层」。
 * 降档一步到位（弱网要快），升档要四项指标连续都好才动，且切换之间强制冷却。
 */
function adaptQualityLayer({ lossRate, frameDropRate, jitterMs, rttMs }) {
  if (!autoLayerEnabled || !sfu) return
  const tiers = videoTiers.value.length ? videoTiers.value : []
  const maxLayer = Math.max(0, (tiers.length || videoLayerCount.value) - 1)
  if (maxLayer <= 0) return

  const now = Date.now()
  if (now - lastLayerSwitchAt < AUTO_LAYER_COOLDOWN_MS) return

  const cfg = VIEWER_BANDWIDTH_CONFIG
  const bad = lossRate > cfg.LOSS_THRESHOLD_HIGH ||
    frameDropRate > cfg.FRAME_DROP_THRESHOLD_HIGH ||
    jitterMs > cfg.JITTER_THRESHOLD_HIGH ||
    rttMs > cfg.RTT_THRESHOLD_HIGH
  const good = lossRate < cfg.LOSS_THRESHOLD_MEDIUM &&
    frameDropRate < cfg.FRAME_DROP_THRESHOLD_LOW &&
    jitterMs < cfg.JITTER_THRESHOLD_LOW &&
    rttMs < cfg.RTT_THRESHOLD_MEDIUM

  let target = currentAutoLayer ?? maxLayer
  if (bad) {
    autoGoodStreak = 0
    target = Math.max(0, target - 1)
  } else if (good) {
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

function updateNetworkQualityIndicator(lossRate, rtt = 0, bitrate = 0, frameDropRate = 0, jitter = 0) {
  const cfg = VIEWER_BANDWIDTH_CONFIG
  let quality
  if (lossRate > cfg.LOSS_THRESHOLD_HIGH || rtt > cfg.RTT_THRESHOLD_HIGH ||
      frameDropRate > cfg.FRAME_DROP_THRESHOLD_HIGH || jitter > cfg.JITTER_THRESHOLD_HIGH) {
    quality = 'poor'
  } else if (lossRate > cfg.LOSS_THRESHOLD_MEDIUM || rtt > cfg.RTT_THRESHOLD_MEDIUM ||
             frameDropRate > cfg.FRAME_DROP_THRESHOLD_LOW || jitter > cfg.JITTER_THRESHOLD_LOW) {
    quality = 'average'
  } else {
    quality = 'good'
  }
  networkQuality.value = quality
  networkQualityTooltip.value =
    `网络质量: ${quality === 'poor' ? '差' : quality === 'average' ? '一般' : '良好'} ` +
    `(丢包率: ${(lossRate * 100).toFixed(1)}%, 解码丢帧率: ${(frameDropRate * 100).toFixed(1)}%, ` +
    `抖动: ${jitter.toFixed(0)}ms, RTT: ${rtt.toFixed(0)}ms, 比特率: ${(bitrate / 1024).toFixed(1)}kbps)`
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
      case 'danmaku_batch':
        // 飘屏通道：已被服务端采样裁剪，这里只负责上屏
        handleDanmakuBatch(message)
        break
      case 'chat_batch':
        // 聊天列表通道：高保真，不参与飘屏采样
        handleChatBatch(message)
        break
      case 'danmaku_state':
        // 服务端确认的弹幕状态，与本地偏好对齐（例如多标签页同时切换）
        syncDanmakuState(message.danmakuEnabled)
        break
      case 'chat_ack':
        handleChatAck(message)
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
  // 服务端记录的是这条连接的实际订阅状态，重连后以它为准
  if (typeof message.danmakuEnabled === 'boolean') {
    syncDanmakuState(message.danmakuEnabled)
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
    case 'producer_closed': {
      // 主播主动停流（close_producer）：服务端 producer 已关闭，这里必须主动关掉本地 consumer，
      // 否则 video 停在最后一帧、用户看不出直播已结束
      const closedId = data?.producerId || data?.id
      const stale = closedId ? sfuConsumers.get(closedId) : null
      if (stale) {
        try { stale.close() } catch (e) { /* ignore */ }
        sfuConsumers.delete(closedId)
      }
      if (sfuConsumers.size === 0 && !streamEnded.value) showNotice('主播已关闭画面')
      break
    }
    case 'stream_ended':
      // 由 Spring 广播的 stream_ended 消息统一收尾，此处避免重复处理
      break
    case 'sfu_draining':
      // SFU 主动下线（部署升级）：媒体即将关闭，提前进入重连，避免定格在最后一帧
      handleSfuTransportFailure('draining')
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
    sfuRecvTransport = await createRecvTransport(sfu, sfuDevice, {
      onFailed: handleSfuTransportFailure,
    })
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
  lastSfuFramesDropped = null
  lastSfuFramesDecoded = null
  statsConsumerId = null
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
  appendChatMessage(message)
  scrollChatToBottom()
}

function newClientId() {
  if (typeof crypto !== 'undefined' && typeof crypto.randomUUID === 'function') {
    return crypto.randomUUID()
  }
  return `c_${Date.now()}_${Math.random().toString(16).slice(2)}`
}

let lastChatSentAt = 0
function sendChatMessage() {
  // 200ms 节流：回车与发送按钮并发、双击连点都只发一条
  const now = Date.now()
  if (now - lastChatSentAt < 200) return
  const text = chatInput.value.trim()
  if (!text) return
  lastChatSentAt = now
  const clientId = newClientId()
  const message = {
    type: 'chat_message',
    roomId: props.roomId,
    message: text,
    username: currentUsername.value,
    clientId
  }
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    showError('连接已断开，无法发送消息')
    return
  }
  socket.send(JSON.stringify(message))
  fetchAvatar(currentUsername.value)
  // 乐观渲染：自己的弹幕先落地。服务端可能把这条采样掉，其他人看不到，
  // 但自己必须看得到 —— 这是弹幕洪峰下唯一可靠的「必见」保证
  chatMessages.value.push({
    clientId,
    username: currentUsername.value,
    nickname: '',
    text,
    isHost: false,
    isMyMessage: true,
    pending: true,
    failed: false
  })
  trimChatMessages()
  chatInput.value = ''
  scrollChatToBottom()
  // 自己的弹幕本地先飘一条：服务端可能把它采样掉，但发送者必须看得见。
  // 带 clientId 是为了和服务端回显去重；飘屏不显示昵称，只显示正文。
  if (danmakuEnabled.value) {
    danmakuRef.value?.push({
      text,
      clientId,
      isHost: false
    })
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

/** 当前全屏元素（兼容各前缀）；手机浏览器可能始终为 null */
function fullscreenElement() {
  return document.fullscreenElement
    || document.webkitFullscreenElement
    || document.mozFullScreenElement
    || document.msFullscreenElement
    || null
}

function toggleFullscreen() {
  // 页面内全屏（伪全屏）状态直接反向切换
  if (pseudoFullscreen.value) {
    pseudoFullscreen.value = false
    isFullscreen.value = false
    return
  }
  const target = mainContentRef.value
  if (!target) return
  if (fullscreenElement()) {
    const exit = document.exitFullscreen
      || document.webkitExitFullscreen
      || document.mozCancelFullScreen
      || document.msExitFullscreen
    if (exit) exit.call(document)
    return
  }
  const request = target.requestFullscreen
    || target.webkitRequestFullscreen
    || target.mozRequestFullScreen
    || target.msRequestFullscreen
  // iOS Safari 等不支持元素全屏：直接切到 CSS 全屏，否则点按钮毫无反应
  if (!request) {
    pseudoFullscreen.value = true
    isFullscreen.value = true
    return
  }
  try {
    const result = request.call(target)
    if (result && typeof result.catch === 'function') {
      result.catch(() => {
        pseudoFullscreen.value = true
        isFullscreen.value = true
      })
    }
  } catch (e) {
    pseudoFullscreen.value = true
    isFullscreen.value = true
  }
}

function updateFullscreenButton() {
  isFullscreen.value = pseudoFullscreen.value || !!fullscreenElement()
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

onMounted(async () => {
  // accessToken 仅存内存，刷新后为空；需经 refreshToken(HttpOnly Cookie) 静默换取
  if (!getAccessToken() && !await ensureAccessToken()) {
    kickToLogin()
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
  document.addEventListener('click', handleClickOutsideQuality)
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
  document.removeEventListener('click', handleClickOutsideQuality)
})
</script>

<style scoped>
.viewer-page {
  --blue-600: #2563eb;
  --blue-500: #3b82f6;
  --blue-100: #dbeafe;
  --blue-50: #eff6ff;
  --ink: #1e293b;
  --ink-soft: #475569;
  --muted: #7c8db5;
  position: relative;
  height: 100%;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  color: var(--ink);
  background: linear-gradient(165deg, #f5f9ff 0%, #eef4ff 48%, #f8fbff 100%);
}

/* ==================== 顶栏 ==================== */

.top-bar {
  flex-shrink: 0;
  height: 64px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 0 20px;
  background: rgba(255, 255, 255, 0.78);
  backdrop-filter: blur(18px) saturate(180%);
  -webkit-backdrop-filter: blur(18px) saturate(180%);
  border-bottom: 1px solid rgba(219, 234, 254, 0.9);
  box-shadow: 0 2px 16px rgba(37, 99, 235, 0.06);
  z-index: 20;
  animation: bar-in 0.4s ease both;
}

@keyframes bar-in {
  from {
    opacity: 0;
    transform: translateY(-12px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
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
  gap: 8px;
  flex-shrink: 0;
}

.room-info {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.room-title {
  font-size: 15px;
  font-weight: 700;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.stream-desc {
  font-size: 12px;
  color: var(--muted);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 260px;
}

.room-divider {
  width: 1px;
  height: 14px;
  background: rgba(148, 163, 184, 0.4);
  flex-shrink: 0;
}

.host-name {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--blue-600);
  white-space: nowrap;
}

.host-name i {
  font-size: 13px;
  opacity: 0.75;
}

/* 顶栏按钮 */
.top-btn {
  width: 36px;
  height: 36px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  color: #5b6b86;
  background: rgba(255, 255, 255, 0.6);
  border: 1px solid transparent;
  border-radius: 11px;
  cursor: pointer;
  transition: background 0.18s, color 0.18s, transform 0.18s, box-shadow 0.18s;
}

.top-btn:hover {
  color: var(--blue-600);
  background: var(--blue-50);
  transform: translateY(-1px);
}

.top-btn:active {
  transform: translateY(0) scale(0.96);
}

.top-btn.active {
  color: var(--blue-600);
  background: rgba(37, 99, 235, 0.1);
  border-color: rgba(37, 99, 235, 0.18);
}

.back-btn {
  background: rgba(255, 255, 255, 0.75);
  border-color: rgba(219, 234, 254, 0.9);
}

/* 指标 */
.metric-item {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 11px;
  font-size: 12px;
  color: #5b6b86;
  background: rgba(255, 255, 255, 0.66);
  border: 1px solid rgba(219, 234, 254, 0.9);
  border-radius: 999px;
  white-space: nowrap;
}

.metric-item i {
  font-size: 11px;
  color: #93a5c4;
}

.metric-item.viewers {
  color: var(--blue-600);
  font-weight: 700;
}

.metric-item.viewers i {
  color: var(--blue-500);
}

.metric-value {
  display: inline-block;
  animation: num-pop 0.32s ease;
}

@keyframes num-pop {
  0% {
    opacity: 0.4;
    transform: translateY(4px);
  }
  100% {
    opacity: 1;
    transform: translateY(0);
  }
}

.quality-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #22c55e;
  box-shadow: 0 0 0 3px rgba(34, 197, 94, 0.16);
}

.quality-dot.good {
  background: #22c55e;
  box-shadow: 0 0 0 3px rgba(34, 197, 94, 0.16);
}

.quality-dot.average {
  background: #f59e0b;
  box-shadow: 0 0 0 3px rgba(245, 158, 11, 0.16);
  animation: dot-blink 1.4s ease-in-out infinite;
}

.quality-dot.poor {
  background: #ef4444;
  box-shadow: 0 0 0 3px rgba(239, 68, 68, 0.18);
  animation: dot-blink 0.9s ease-in-out infinite;
}

@keyframes dot-blink {
  50% { opacity: 0.45; }
}

.bitrate-value {
  color: var(--ink-soft);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.unit {
  font-size: 10px;
  color: var(--muted);
}

/* 清晰度菜单 */
.quality-wrapper {
  position: relative;
}

.quality-btn {
  width: auto;
  gap: 6px;
  padding: 0 12px;
}

.quality-label {
  font-size: 12px;
  font-weight: 600;
}

.quality-menu {
  position: absolute;
  top: calc(100% + 10px);
  right: 0;
  min-width: 176px;
  padding: 6px;
  background: rgba(255, 255, 255, 0.96);
  backdrop-filter: blur(18px);
  border: 1px solid rgba(219, 234, 254, 0.95);
  border-radius: 14px;
  box-shadow: 0 18px 40px rgba(37, 99, 235, 0.16);
  z-index: 30;
  animation: menu-in 0.18s ease both;
}

@keyframes menu-in {
  from {
    opacity: 0;
    transform: translateY(-6px) scale(0.97);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

.quality-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 11px;
  font-size: 12.5px;
  color: var(--ink-soft);
  background: transparent;
  border: none;
  border-radius: 9px;
  cursor: pointer;
  transition: background 0.15s, color 0.15s;
}

.quality-item:hover {
  color: var(--blue-600);
  background: var(--blue-50);
}

.quality-item.active {
  color: var(--blue-600);
  font-weight: 700;
  background: rgba(37, 99, 235, 0.08);
}

.quality-item.disabled {
  opacity: 0.42;
  cursor: not-allowed;
}

.quality-item-label {
  flex: 1;
  text-align: left;
}

.quality-item-res {
  font-size: 11px;
  color: var(--muted);
}

.quality-item-check {
  font-size: 11px;
  color: var(--blue-500);
}

/* 音量 */
.volume-wrapper {
  display: flex;
  align-items: center;
  gap: 4px;
  padding-right: 4px;
}

.volume-slider {
  -webkit-appearance: none;
  appearance: none;
  width: 76px;
  height: 4px;
  border-radius: 999px;
  outline: none;
  cursor: pointer;
  /* 已填充部分跟随音量变蓝，剩余部分浅蓝底 */
  background: linear-gradient(
    90deg,
    #3b82f6 0%,
    #2563eb var(--vol, 100%),
    #dbeafe var(--vol, 100%),
    #dbeafe 100%
  );
  transition: filter 0.16s;
}

.volume-slider:hover {
  filter: brightness(1.06);
}

.volume-slider::-webkit-slider-thumb {
  -webkit-appearance: none;
  appearance: none;
  width: 12px;
  height: 12px;
  border-radius: 50%;
  background: #ffffff;
  border: 2px solid #2563eb;
  box-shadow: 0 2px 6px rgba(37, 99, 235, 0.35);
  cursor: pointer;
  transition: transform 0.15s, box-shadow 0.15s;
}

.volume-slider::-webkit-slider-thumb:hover {
  transform: scale(1.18);
  box-shadow: 0 3px 10px rgba(37, 99, 235, 0.45);
}

.volume-slider::-moz-range-thumb {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #ffffff;
  border: 2px solid #2563eb;
  box-shadow: 0 2px 6px rgba(37, 99, 235, 0.35);
  cursor: pointer;
}

.volume-slider::-moz-range-track {
  height: 4px;
  border-radius: 999px;
  background: #dbeafe;
}

/* ==================== 主内容 ==================== */

.main-content {
  flex: 1;
  min-height: 0;
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 16px;
  padding: 16px;
}

.main-content.fullscreen-mode {
  grid-template-columns: 1fr;
  /* 必须显式重置行模板：窄屏媒体查询里是「视频 + 42% 聊天」两行，
   * 手机横屏（宽度仍 ≤860px）全屏时只覆盖列不覆盖行，视频就被挤成半屏。
   */
  grid-template-rows: 1fr;
  gap: 0;
  padding: 0;
}

/* 页面内全屏：手机浏览器不支持元素全屏 API 时的兜底，占用整个视口 */
.main-content.pseudo-fullscreen {
  position: fixed;
  inset: 0;
  z-index: 30;
  height: 100vh;
  height: 100dvh;
  background: #0b1220;
}

.video-container {
  position: relative;
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  border-radius: 18px;
  background: #0b1220;
  box-shadow:
    0 18px 46px rgba(37, 99, 235, 0.18),
    0 2px 8px rgba(15, 23, 42, 0.08);
  animation: card-in 0.5s ease both;
}

.video-container::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: inherit;
  box-shadow: inset 0 0 0 1px rgba(147, 197, 253, 0.22);
  pointer-events: none;
}

.fullscreen-mode .video-container {
  border-radius: 0;
  box-shadow: none;
}

@keyframes card-in {
  from {
    opacity: 0;
    transform: translateY(10px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

video {
  width: 100%;
  height: 100%;
  object-fit: contain;
  background-color: #0b1220;
  transition: object-fit 0.3s ease;
  display: block;
}

video.stretch-fill {
  object-fit: fill;
}

video.stretch-cover {
  object-fit: cover;
}

/* 加载 */
.loading-indicator {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: rgba(11, 18, 32, 0.82);
  backdrop-filter: blur(4px);
  z-index: 6;
}

.spinner {
  position: relative;
  width: 46px;
  height: 46px;
}

.double-bounce1,
.double-bounce2 {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  border: 3px solid transparent;
  border-top-color: #60a5fa;
  border-right-color: rgba(96, 165, 250, 0.45);
  animation: ring-spin 0.9s linear infinite;
}

.double-bounce2 {
  inset: 7px;
  border-top-color: rgba(191, 219, 254, 0.9);
  border-right-color: rgba(191, 219, 254, 0.25);
  animation-duration: 1.4s;
  animation-direction: reverse;
}

@keyframes ring-spin {
  to { transform: rotate(360deg); }
}

.loading-text {
  margin-top: 18px;
  font-size: 13px;
  color: #c7d7f5;
  letter-spacing: 0.3px;
  animation: fadeInOut 1.5s ease-in-out infinite alternate;
}

@keyframes fadeInOut {
  from { opacity: 0.55; }
  to { opacity: 1; }
}

/* 暂停 / 结束 / 重连 */
.pause-overlay {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(11, 18, 32, 0.45);
  backdrop-filter: blur(2px);
  z-index: 7;
  animation: fade-in 0.2s ease both;
}

@keyframes fade-in {
  from { opacity: 0; }
  to { opacity: 1; }
}

.pause-overlay i {
  font-size: 56px;
  color: rgba(255, 255, 255, 0.85);
  animation: soft-pop 0.3s ease both;
}

@keyframes soft-pop {
  from {
    opacity: 0;
    transform: scale(0.85);
  }
  to {
    opacity: 1;
    transform: scale(1);
  }
}

.stream-ended {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  background: rgba(248, 251, 255, 0.94);
  backdrop-filter: blur(10px);
  z-index: 8;
  animation: fade-in 0.3s ease both;
}

.stream-ended h2 {
  margin: 0;
  font-size: 20px;
  font-weight: 700;
  color: var(--ink);
}

.stream-ended p {
  margin: 0;
  font-size: 13px;
  color: var(--muted);
}

.stream-ended button {
  margin-top: 14px;
  padding: 10px 24px;
  font-size: 13px;
  font-weight: 600;
  color: #ffffff;
  background: linear-gradient(135deg, #3b82f6, #2563eb);
  border: none;
  border-radius: 999px;
  cursor: pointer;
  box-shadow: 0 10px 22px rgba(37, 99, 235, 0.28);
  transition: transform 0.18s, box-shadow 0.18s;
}

.stream-ended button:hover {
  transform: translateY(-2px);
  box-shadow: 0 14px 28px rgba(37, 99, 235, 0.34);
}

.reconnect-btn {
  position: absolute;
  left: 50%;
  bottom: 22px;
  transform: translateX(-50%);
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 9px 20px;
  font-size: 12.5px;
  font-weight: 600;
  color: #ffffff;
  background: rgba(37, 99, 235, 0.9);
  backdrop-filter: blur(10px);
  border: 1px solid rgba(255, 255, 255, 0.25);
  border-radius: 999px;
  cursor: pointer;
  z-index: 9;
  box-shadow: 0 10px 24px rgba(37, 99, 235, 0.3);
  transition: background 0.18s, transform 0.18s;
  animation: hud-in 0.3s ease both;
}

.reconnect-btn:hover {
  background: #2563eb;
  transform: translateX(-50%) translateY(-1px);
}

.exit-fullscreen-btn {
  position: absolute;
  top: calc(18px + env(safe-area-inset-top, 0px));
  right: calc(18px + env(safe-area-inset-right, 0px));
  width: 38px;
  height: 38px;
  display: grid;
  place-items: center;
  font-size: 13px;
  color: #ffffff;
  background: rgba(255, 255, 255, 0.16);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(255, 255, 255, 0.28);
  border-radius: 11px;
  cursor: pointer;
  z-index: 12;
  opacity: 0.7;
  transition: opacity 0.18s, background 0.18s;
}

.exit-fullscreen-btn:hover {
  opacity: 1;
  background: rgba(255, 255, 255, 0.26);
}

/* 全屏 HUD */
.fullscreen-hud {
  position: absolute;
  top: calc(18px + env(safe-area-inset-top, 0px));
  left: calc(18px + env(safe-area-inset-left, 0px));
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 7px 14px 7px 8px;
  font-size: 12px;
  color: #ffffff;
  background: rgba(11, 18, 32, 0.42);
  backdrop-filter: blur(14px);
  border: 1px solid rgba(255, 255, 255, 0.18);
  border-radius: 999px;
  z-index: 12;
  animation: hud-in 0.36s 0.15s ease both;
}

@keyframes hud-in {
  from {
    opacity: 0;
    transform: translateY(-8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.hud-title {
  max-width: 260px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  font-weight: 600;
}

.hud-count {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding-left: 10px;
  border-left: 1px solid rgba(255, 255, 255, 0.22);
  color: #dbeafe;
}

.hud-count i {
  font-size: 10px;
}

/* ==================== 聊天面板 ==================== */

.chat-container {
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
  background: rgba(255, 255, 255, 0.82);
  backdrop-filter: blur(18px) saturate(170%);
  -webkit-backdrop-filter: blur(18px) saturate(170%);
  border: 1px solid rgba(219, 234, 254, 0.95);
  border-radius: 18px;
  box-shadow: 0 16px 38px rgba(37, 99, 235, 0.1);
  animation: card-in 0.5s 0.06s ease both;
}

.chat-header {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 14px 16px;
  border-bottom: 1px solid rgba(226, 232, 240, 0.9);
  background: linear-gradient(180deg, rgba(239, 246, 255, 0.85), rgba(255, 255, 255, 0));
}

.chat-header h3 {
  display: flex;
  align-items: center;
  gap: 7px;
  margin: 0;
  font-size: 13.5px;
  font-weight: 700;
  color: var(--ink);
}

.chat-header h3 i {
  font-size: 13px;
  color: var(--blue-500);
}

.chat-online {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  color: var(--muted);
  white-space: nowrap;
}

.chat-online i {
  font-size: 6px;
  color: #22c55e;
  animation: dot-blink 2s ease-in-out infinite;
}

.chat-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px 12px 6px;
  scroll-behavior: smooth;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.chat-messages::-webkit-scrollbar {
  width: 6px;
}

.chat-messages::-webkit-scrollbar-thumb {
  background: rgba(147, 197, 253, 0.55);
  border-radius: 3px;
}

.chat-messages::-webkit-scrollbar-thumb:hover {
  background: rgba(96, 165, 250, 0.8);
}

.chat-messages::-webkit-scrollbar-track {
  background: transparent;
}

.no-messages {
  margin: auto;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 20px;
  text-align: center;
  font-size: 12px;
  color: #a8b6cf;
}

.no-messages i {
  font-size: 26px;
  color: #cfe0fb;
}

.message {
  display: flex;
  gap: 9px;
  padding: 7px 8px;
  border-radius: 12px;
  transition: background 0.16s;
  animation: msg-in 0.22s ease both;
}

@keyframes msg-in {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.message:hover {
  background: rgba(239, 246, 255, 0.75);
}

.message.my-message {
  background: rgba(37, 99, 235, 0.07);
}

.message-avatar {
  width: 30px;
  height: 30px;
  flex-shrink: 0;
  display: grid;
  place-items: center;
  font-size: 12px;
  font-weight: 700;
  color: var(--blue-600);
  background: var(--blue-100);
  background-size: cover;
  background-position: center;
  border-radius: 9px;
}

.message-avatar.host-message {
  color: #ffffff;
  background: linear-gradient(135deg, #60a5fa, #2563eb);
}

.message-content {
  min-width: 0;
  flex: 1;
}

.message-username {
  margin-bottom: 2px;
  font-size: 11.5px;
  font-weight: 600;
  color: var(--muted);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.message-username.host-message {
  color: var(--blue-600);
}

.message-text {
  font-size: 13px;
  line-height: 1.55;
  color: var(--ink-soft);
  word-break: break-word;
  white-space: pre-wrap;
}

.message.my-message .message-text {
  color: #1e3a8a;
}

/* 输入区 */
.chat-input-area {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 12px 14px;
  border-top: 1px solid rgba(226, 232, 240, 0.9);
  background: rgba(255, 255, 255, 0.7);
}

.chat-input-area input {
  flex: 1;
  min-width: 0;
  height: 40px;
  padding: 0 16px;
  font-size: 13px;
  color: var(--ink);
  background: #f2f6fd;
  border: 1px solid transparent;
  border-radius: 999px;
  outline: none;
  transition: background 0.18s, border-color 0.18s, box-shadow 0.18s;
}

.chat-input-area input::placeholder {
  color: #a8b6cf;
}

.chat-input-area input:focus {
  background: #ffffff;
  border-color: rgba(59, 130, 246, 0.55);
  box-shadow: 0 0 0 3px rgba(59, 130, 246, 0.12);
}

.send-btn {
  flex-shrink: 0;
  width: 40px;
  height: 40px;
  display: grid;
  place-items: center;
  font-size: 13px;
  color: #ffffff;
  background: linear-gradient(135deg, #3b82f6, #2563eb);
  border: none;
  border-radius: 50%;
  cursor: pointer;
  box-shadow: 0 8px 18px rgba(37, 99, 235, 0.28);
  transition: transform 0.18s, box-shadow 0.18s, filter 0.18s;
}

.send-btn:hover {
  transform: translateY(-2px) scale(1.04);
  box-shadow: 0 12px 24px rgba(37, 99, 235, 0.36);
}

.send-btn:active {
  transform: translateY(0) scale(0.96);
}

/* ==================== 全局提示 ==================== */

.stream-notice,
.error-message {
  position: absolute;
  top: 78px;
  left: 50%;
  transform: translateX(-50%);
  padding: 9px 18px;
  font-size: 12.5px;
  border-radius: 999px;
  z-index: 50;
  pointer-events: none;
  animation: notice-in 0.26s ease both;
}

@keyframes notice-in {
  from {
    opacity: 0;
    transform: translate(-50%, -8px);
  }
  to {
    opacity: 1;
    transform: translate(-50%, 0);
  }
}

.stream-notice {
  color: #1e3a8a;
  background: rgba(255, 255, 255, 0.94);
  border: 1px solid rgba(191, 219, 254, 0.95);
  box-shadow: 0 10px 26px rgba(37, 99, 235, 0.16);
}

.error-message {
  color: #b91c1c;
  background: rgba(254, 242, 242, 0.96);
  border: 1px solid rgba(252, 165, 165, 0.9);
  box-shadow: 0 10px 26px rgba(220, 38, 38, 0.14);
}

/* ==================== 窄屏 ==================== */

@media (max-width: 1080px) {
  .main-content {
    grid-template-columns: minmax(0, 1fr) 300px;
    gap: 12px;
    padding: 12px;
  }

  .stream-desc,
  .bitrate-metric {
    display: none;
  }
}

@media (max-width: 860px) {
  .main-content {
    grid-template-columns: 1fr;
    /* 手机端视频按固定比例占位，其余高度全部留给聊天；
     * 不再用「1fr + 42%」硬切，避免竖屏时视频大面积黑边、聊天只剩半屏
     */
    grid-template-rows: auto minmax(0, 1fr);
  }

  .main-content:not(.fullscreen-mode) .video-container {
    aspect-ratio: 16 / 9;
    max-height: 56vh;
  }

  .chat-container {
    border-radius: 16px;
  }

  .room-divider,
  .host-name {
    display: none;
  }

  .volume-slider {
    width: 56px;
  }
}

/* ==================== 手机竖屏：收紧顶栏 ==================== */

@media (max-width: 640px) {
  .top-bar {
    height: 54px;
    padding: 0 10px;
    gap: 8px;
  }

  .top-bar-left {
    gap: 8px;
  }

  .room-title {
    font-size: 13.5px;
  }

  .top-bar-right {
    gap: 4px;
  }

  .top-btn {
    width: 32px;
    height: 32px;
    border-radius: 9px;
  }

  .metric-item {
    height: 26px;
    padding: 0 8px;
    font-size: 11px;
  }

  /* 手机上优先保证画面控制：隐藏网络指示灯与顶部人数（人数在聊天头/HUD 仍有），
   * 保留清晰度、暂停、弹幕、静音、拉伸、全屏
   */
  .network-metric,
  .metric-item.viewers {
    display: none;
  }

  .volume-slider {
    display: none;
  }

  .quality-btn {
    padding: 0 8px;
  }

  .quality-label {
    display: none;
  }

  .main-content {
    gap: 10px;
    padding: 10px;
  }

  .chat-header {
    padding: 10px 12px;
  }

  .chat-input-area {
    padding: 8px 10px;
  }

  .chat-input-area input {
    height: 36px;
  }

  .send-btn {
    width: 36px;
    height: 36px;
  }

  .stream-notice,
  .error-message {
    top: 64px;
    max-width: calc(100% - 32px);
    text-align: center;
  }
}
</style>
