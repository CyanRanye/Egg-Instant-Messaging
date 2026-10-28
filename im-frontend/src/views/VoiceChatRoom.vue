<template>
  <div class="vc-layout">
    <div class="vc-sidebar" v-show="!currentRoom">
      <div class="vc-sidebar-top">
        <div class="vc-sidebar-header">
          <h2>语音聊天室</h2>
        </div>
        <div class="vc-search-box">
          <i class="fas fa-search vc-search-icon"></i>
          <input
            v-model="roomSearchKeyword"
            type="text"
            placeholder="搜索房间..."
            autocomplete="off"
          />
        </div>
        <div class="vc-connection-status">
          <span class="vc-status-dot" :class="connectionStatusClass"></span>
          {{ connectionStatusText }}
        </div>
      </div>

      <div class="vc-room-list">
        <div v-if="loading" class="vc-empty-list">
          <i class="fas fa-spinner fa-spin"></i>
          <p>正在加载房间列表...</p>
        </div>
        <div v-else-if="filteredRooms.length === 0" class="vc-empty-list">
          <i class="fas fa-door-closed"></i>
          <p>{{ roomSearchKeyword ? '未找到匹配的房间' : '暂无可用房间，创建一个吧！' }}</p>
        </div>
        <div
          v-for="room in filteredRooms"
          :key="room.name"
          class="vc-room-item"
          :class="{ active: currentRoom === room.name }"
          @click="openJoinModal(room.name)"
        >
          <div class="vc-room-avatar">
            {{ getRoomAvatarLetter(room.name) }}
          </div>
          <div class="vc-room-body">
            <div class="vc-room-row">
              <span class="vc-room-name" v-html="purify.sanitize(room.name)"></span>
            </div>
            <div class="vc-room-meta">
              <span><i class="fas fa-users"></i> {{ room.userCount || 0 }}/26</span>
              <span><i class="fas fa-fire"></i> {{ room.heat || 0 }}</span>
            </div>
          </div>
        </div>
      </div>

      <div class="vc-sidebar-footer">
        <button class="vc-create-btn" @click="openCreateRoomModal">
          <i class="fas fa-plus"></i> 创建新房间
        </button>
      </div>
    </div>

    <div class="vc-chat-area">
      <div v-if="!currentRoom" class="vc-chat-empty">
        <div class="vc-empty-icon">
          <i class="fas fa-microphone"></i>
        </div>
        <h3>语音聊天室</h3>
        <p>选择一个房间加入，开始匿名语音聊天</p>
        <div class="vc-features">
          <div class="vc-feature">
            <i class="fas fa-user-secret"></i>
            <span>完全匿名</span>
          </div>
          <div class="vc-feature">
            <i class="fas fa-clock"></i>
            <span>临时会话</span>
          </div>
          <div class="vc-feature">
            <i class="fas fa-microphone"></i>
            <span>语音交流</span>
          </div>
        </div>
      </div>

      <div v-else class="vc-chat-window">
        <div class="vc-chat-header">
          <div class="vc-chat-header-left">
            <div class="vc-room-avatar vc-avatar-sm">
              {{ getRoomAvatarLetter(currentRoom) }}
            </div>
            <div class="vc-chat-header-info">
              <div class="vc-chat-header-name" v-html="purify.sanitize(currentRoom)"></div>
              <div class="vc-chat-header-status">
                <span class="vc-status-dot" :class="connectionStatusClass"></span>
                {{ userCount }} 人在线 · {{ connectionStatusText }}
                <span v-if="isMicEnabled || isAudioEnabled" class="vc-voice-indicator">
                  <span v-if="isMicEnabled" class="vc-voice-tag mic-on"><i class="fas fa-microphone"></i> 麦克风</span>
                  <span v-if="isAudioEnabled" class="vc-voice-tag audio-on"><i class="fas fa-volume-up"></i> 接收</span>
                </span>
              </div>
            </div>
          </div>
          <div class="vc-chat-header-right">
            <button class="vc-toolbar-btn" :class="{ active: isMicEnabled }" @click="toggleMicrophone" :title="isMicEnabled ? '关闭麦克风' : '开启麦克风'">
              <i :class="isMicEnabled ? 'fas fa-microphone' : 'fas fa-microphone-slash'"></i>
            </button>
            <button class="vc-toolbar-btn" :class="{ active: isAudioEnabled }" @click="toggleAudio" :title="isAudioEnabled ? '关闭接收语音' : '开启接收语音'">
              <i :class="isAudioEnabled ? 'fas fa-volume-up' : 'fas fa-volume-mute'"></i>
            </button>
            <button class="vc-toolbar-btn" :class="{ active: showUserPanel }" @click="showUserPanel = !showUserPanel" title="在线用户">
              <i class="fas fa-users"></i>
            </button>
            <button class="vc-toolbar-btn" @click="openLeaveModal" title="离开房间">
              <i class="fas fa-sign-out-alt"></i>
            </button>
          </div>
        </div>

        <div class="vc-chat-body">
          <div class="vc-message-list" ref="messagesRef">
            <div v-if="messages.length === 0" class="vc-empty-msg">
              <i class="fas fa-comment-dots"></i>
              <p>这是新房间的开始，发送第一条消息吧！</p>
            </div>
            <div
              v-for="(msg, index) in messages"
              :key="index"
              class="vc-message-wrapper"
              :class="msg.username === currentUsername ? 'sent' : (msg.username !== '系统' ? 'received' : '')"
            >
              <div class="vc-avatar-spacer">
                <div v-if="msg.username === '系统'" class="vc-system-avatar">
                  <i class="fas fa-bell"></i>
                </div>
                <div v-else-if="msg.username !== currentUsername" class="vc-msg-avatar">
                  {{ getRoomAvatarLetter(msg.username) }}
                </div>
              </div>
              <div class="vc-message-bubble" :class="{
                sent: msg.username === currentUsername,
                received: msg.username !== '系统' && msg.username !== currentUsername,
                system: msg.username === '系统'
              }">
                <div v-if="msg.username !== '系统' && msg.username !== currentUsername" class="vc-message-sender" v-html="purify.sanitize(msg.username)"></div>
                <div class="vc-message-text" v-html="purify.sanitize(msg.content)"></div>
                <div class="vc-message-time">{{ msg.time }}</div>
              </div>
            </div>
          </div>

          <div class="vc-typing-indicator">
            <span v-if="typingUser">{{ typingUser }} 正在输入...</span>
          </div>

          <div class="vc-input-area">
            <div class="vc-input-row">
              <input
                type="text"
                class="vc-input-field"
                placeholder="输入消息..."
                maxlength="2000"
                v-model="messageInput"
                @keypress="handleKeyPress"
                @input="handleTyping"
              />
              <button class="vc-send-btn" @click="sendMessage" :disabled="!messageInput.trim()" title="发送">
                <i class="fas fa-paper-plane"></i>
              </button>
            </div>
            <div class="vc-error">{{ chatError }}</div>
          </div>
        </div>

        <transition name="vc-slide">
          <div v-if="showUserPanel" class="vc-user-panel">
            <div class="vc-user-panel-header">
              <span><i class="fas fa-users"></i> 在线用户 ({{ users.length }})</span>
              <button class="vc-user-panel-close" @click="showUserPanel = false">
                <i class="fas fa-times"></i>
              </button>
            </div>
            <ul class="vc-user-list">
              <li v-if="users.length === 0" class="vc-user-empty">暂无用户</li>
              <li v-for="user in users" :key="user" class="vc-user-item" v-html="purify.sanitize(user) + (user === currentUsername ? '&nbsp;<span class=\'vc-you-tag\'>(你)</span>' : '')"></li>
            </ul>

            <div class="vc-user-panel-section">
              <div class="vc-username-change">
                <input type="text" class="vc-input-field-sm" placeholder="新用户名" v-model="newUsername" />
                <button class="vc-panel-btn" @click="changeUsername"><i class="fas fa-check"></i></button>
              </div>
            </div>

            <div class="vc-user-panel-section">
              <div class="vc-voice-status">
                <span class="vc-voice-status-label">语音状态:</span>
                <span v-html="purify.sanitize(voiceStatus)"></span>
              </div>
              <div ref="peerConnectionsRef" class="vc-peer-connections"></div>
            </div>
          </div>
        </transition>
      </div>
    </div>

    <transition name="vc-toast">
      <div v-if="errorToast" class="vc-error-toast">
        <i class="fas fa-exclamation-circle"></i>
        {{ errorToast }}
      </div>
    </transition>

    <div class="vc-modal" :style="{ display: showCreateRoomModal ? 'flex' : 'none' }" @click.self="closeAllModals">
      <div class="vc-modal-content">
        <div class="vc-modal-header">
          <h3><i class="fas fa-plus-circle"></i> 创建新房间</h3>
          <button class="vc-modal-close" @click="closeAllModals">&times;</button>
        </div>
        <div class="vc-modal-body">
          <div class="vc-form-group">
            <label>房间名称</label>
            <input type="text" class="vc-input-field" placeholder="输入房间名称" v-model="modalRoomName" />
          </div>
          <div class="vc-form-group">
            <label>你的用户名</label>
            <input type="text" class="vc-input-field" placeholder="输入匿名用户名" v-model="modalUsername" />
          </div>
          <div class="vc-error">{{ createRoomError }}</div>
        </div>
        <div class="vc-modal-footer">
          <button class="vc-modal-btn cancel" @click="closeAllModals">取消</button>
          <button class="vc-modal-btn confirm" @click="createRoom">创建</button>
        </div>
      </div>
    </div>

    <div class="vc-modal" :style="{ display: showJoinModal ? 'flex' : 'none' }" @click.self="closeAllModals">
      <div class="vc-modal-content">
        <div class="vc-modal-header">
          <h3><i class="fas fa-door-open"></i> 加入房间</h3>
          <button class="vc-modal-close" @click="closeAllModals">&times;</button>
        </div>
        <div class="vc-modal-body">
          <p class="vc-modal-desc">你即将加入房间: <strong v-html="purify.sanitize(joinRoomNameDisplay)"></strong></p>
          <div class="vc-form-group">
            <label>你的用户名</label>
            <input type="text" class="vc-input-field" placeholder="输入匿名用户名" v-model="joinUsername" />
          </div>
          <div class="vc-error">{{ joinError }}</div>
        </div>
        <div class="vc-modal-footer">
          <button class="vc-modal-btn cancel" @click="closeAllModals">取消</button>
          <button class="vc-modal-btn confirm" @click="confirmJoinRoom">加入</button>
        </div>
      </div>
    </div>

    <div class="vc-modal" :style="{ display: showLeaveModal ? 'flex' : 'none' }" @click.self="closeAllModals">
      <div class="vc-modal-content">
        <div class="vc-modal-header">
          <h3><i class="fas fa-sign-out-alt"></i> 离开房间</h3>
          <button class="vc-modal-close" @click="closeAllModals">&times;</button>
        </div>
        <div class="vc-modal-body">
          <p>你确定要离开当前房间吗？</p>
          <p class="vc-modal-desc">离开后需要重新加入才能继续聊天</p>
        </div>
        <div class="vc-modal-footer">
          <button class="vc-modal-btn cancel" @click="closeAllModals">取消</button>
          <button class="vc-modal-btn confirm danger" @click="confirmLeaveRoom">确认离开</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { loadRtcConfig } from '@/rtc/config.js'
import { attachHeartbeat } from '../utils/wsHeartbeat'
import { buildWsUrl } from '../js/common/ws-url.js'

const purify = window.DOMPurify()
purify.setConfig({
  FORBID_TAGS: ['style', 'script', 'iframe', 'frame', 'object', 'embed', 'link', 'meta', 'base'],
  FORBID_ATTR: ['onerror', 'onload', 'onclick', 'onmouseover', 'style'],
  ALLOW_DATA_ATTR: false,
  USE_PROFILES: {
    html: true,
    svg: true,
    svgFilters: true,
    mathMl: false
  }
})

let xssAttempts = 0
const MAX_XSS_ATTEMPTS = 3
const SECURITY_WARNINGS = [
  "请不要XSS攻击，当前脚本已失效"
]

const MAX_RECONNECT_ATTEMPTS = 5
const RECONNECT_DELAY = 3000
// 这四类信令只服务于内网 mesh，trtc 模式下必须整段跳过
const VOICE_SIGNAL_TYPES = new Set(['VOICE_READY', 'VOICE_OFFER', 'VOICE_ANSWER', 'VOICE_ICE_CANDIDATE'])
let reconnectAttempts = 0
let socket = null
let currentUsername = null
let joinRoomData = null
let typingTimeout = null
let isTyping = false

let localStream = null
let peerConnections = {}
const isAudioEnabled = ref(false)
let dataChannel = null
let voiceSocket = null

// ---- TRTC 语音 ----
// rtcMode 由后端 /api/rtc/config 下发：native 走下面原有的 mesh 逻辑，trtc 由该模块接管媒体面。
// 文字消息、成员列表、房间列表等与语音无关的能力，两种模式走的是同一套 WS，不受影响。
//
// TRTC SDK 体积大（约 1.1MB），必须懒加载：模块用动态 import 按需拉取，
// 因此状态 ref 由组件持有，模块加载后写入同一批 ref，组件侧无需二次同步。
const rtcMode = ref(RtcMode.NATIVE)
const trtcRemoteUsers = ref([])
const trtcSpeakingUsers = ref([])
const trtcVoiceStatus = ref('未连接')
let trtcRtc = null
let trtcLoading = null

/** 懒加载 TRTC 语音模块（失败后可重试，不会缓存 rejected 的 promise） */
function ensureTrtcModule() {
  if (trtcRtc) return Promise.resolve(trtcRtc)
  if (!trtcLoading) {
    trtcLoading = import('@/rtc-trtc/voiceRoomRtc.js')
      .then(({ createVoiceRoomRtc }) => {
        trtcRtc = createVoiceRoomRtc({
          state: {
            remoteUsers: trtcRemoteUsers,
            speakingUsers: trtcSpeakingUsers,
            voiceStatus: trtcVoiceStatus,
          },
        })
        return trtcRtc
      })
      .catch((e) => {
        trtcLoading = null
        throw e
      })
  }
  return trtcLoading
}

const ICE_CANDIDATE_INTERVAL = 100
const ICE_SERVERS = [
  { urls: "stun:stun.l.google.com:19302" },
  { urls: "stun:stun1.l.google.com:19302" },
  { urls: "stun:stun2.l.google.com:19302" },
  { urls: "stun:stun3.l.google.com:19302" },
  { urls: "stun:stun4.l.google.com:19302" }
]
let lastIceCandidateTimers = {}
let pendingIceCandidates = {}
let iceRestartAttempts = {}
const MAX_ICE_RESTART_ATTEMPTS = 3

const HEARTBEAT_INTERVAL = 20000
const HEARTBEAT_TIMEOUT = 30000
let heartbeatInterval = null
let heartbeatTimeout = null
let lastHeartbeatTime = Date.now()

const currentRoom = ref(null)
const rooms = ref([])
const roomSearchKeyword = ref('')
const loading = ref(true)
const messages = ref([])
const users = ref([])
const userCount = ref(0)
const messageInput = ref('')
const typingUser = ref('')
const chatError = ref('')
const createRoomError = ref('')
const joinError = ref('')
const voiceStatus = ref('未连接')
const isMicEnabled = ref(false)
const connectionStatusClass = ref('connecting')
const connectionStatusText = ref('连接中...')
const showUserPanel = ref(false)
const errorToast = ref('')

// TRTC 侧的重连/异常状态由 SDK 事件推上来，这里同步到面板上的语音状态文案
watch(trtcVoiceStatus, (v) => {
  if (rtcMode.value === RtcMode.TRTC) voiceStatus.value = v
})

// 远端用户/说话状态变化时刷新面板（函数声明会提升，此处引用安全）
watch([trtcRemoteUsers, trtcSpeakingUsers], () => {
  if (rtcMode.value === RtcMode.TRTC) updatePeerConnectionsDisplay()
})

// 面板展开时补一次渲染：两种模式下 peerConnectionsRef 都是 v-if 内才存在
watch(showUserPanel, (open) => {
  if (!open) return
  nextTick(() => updatePeerConnectionsDisplay())
})

const showCreateRoomModal = ref(false)
const showJoinModal = ref(false)
const showLeaveModal = ref(false)

const modalRoomName = ref('')
const modalUsername = ref('')
const joinUsername = ref('')
const newUsername = ref('')
const joinRoomNameDisplay = ref('')

const messagesRef = ref(null)
const peerConnectionsRef = ref(null)

const filteredRooms = computed(() => {
  if (!roomSearchKeyword.value) return rooms.value
  const kw = roomSearchKeyword.value.toLowerCase()
  return rooms.value.filter(r => r.name.toLowerCase().includes(kw))
})

function getRoomAvatarLetter(name) {
  return name ? name.charAt(0).toUpperCase() : '?'
}

function isPotentialXSS(input) {
  if (!input || input.trim() === '') return false
  const suspiciousPatterns = [
    /<script/i,
    /javascript:/i,
    /onerror=/i,
    /onload=/i,
    /eval\(/i,
    /document\./i,
    /window\./i,
    /alert\(/i,
    /prompt\(/i,
    /confirm\(/i,
    /<iframe/i,
    /<object/i,
    /<embed/i,
    /data:/i,
    /vbscript:/i
  ]
  const cleanInput = purify.sanitize(input)
  if (cleanInput !== input) {
    console.warn('检测到可疑内容，净化前后不一致:', { original: input, clean: cleanInput })
    return true
  }
  for (const pattern of suspiciousPatterns) {
    if (pattern.test(input)) {
      console.warn(`检测到可疑内容: ${input}`)
      return true
    }
  }
  return false
}

function handleXSSAttack(inputElement) {
  xssAttempts++
  const warning = SECURITY_WARNINGS[Math.floor(Math.random() * SECURITY_WARNINGS.length)]
  alert(warning)
  if (inputElement) inputElement.value = ''
  logAttackAttempt(inputElement ? inputElement.id : 'unknown', inputElement ? inputElement.value : '')
}

function logAttackAttempt(fieldName, maliciousInput) {
  const logData = {
    timestamp: new Date().toISOString(),
    field: fieldName,
    attempts: xssAttempts,
    input: maliciousInput
  }
  console.warn('XSS攻击尝试记录:', logData)
}

function getAccessToken() {
    return _getAccessToken()
}

function initWebSocket() {
  const token = getAccessToken()
  const wsUrl = buildWsUrl(`wss://${window.location.hostname}:8443/wss/lts-chat`, { token })

  connectionStatusClass.value = 'connecting'
  connectionStatusText.value = '连接中...'

  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

  socket.onopen = () => {
    console.log('WebSocket连接已建立')
    reconnectAttempts = 0
    loading.value = true
    connectionStatusClass.value = 'connected'
    connectionStatusText.value = '已连接'
    requestRoomList()
  }

  socket.onmessage = (event) => {
    try {
      console.log('WebSocket raw data:', event.data)
      const message = JSON.parse(event.data)
      handleMessage(message)
    } catch (e) {
      console.error('解析消息失败:', e, '原始数据:', event.data)
      logAttackAttempt('websocket_message', event.data)
    }
  }

  socket.onerror = (error) => {
    console.error('WebSocket错误:', error)
    connectionStatusClass.value = 'disconnected'
    connectionStatusText.value = '连接错误'
    chatError.value = '连接服务器失败，正在重试...'
  }

  socket.onclose = (event) => {
    console.log(`WebSocket连接已关闭，代码: ${event.code}, 原因: ${event.reason}`)
    connectionStatusClass.value = 'disconnected'
    connectionStatusText.value = '已断开'

    if (reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
      const delay = RECONNECT_DELAY * Math.pow(2, reconnectAttempts)
      console.log(`将在 ${delay / 1000}秒后尝试第 ${reconnectAttempts + 1} 次重连...`)

      setTimeout(() => {
        reconnectAttempts++
        initWebSocket()
      }, delay)
    } else {
      console.log('已达到最大重连次数，停止尝试')
      chatError.value = '连接已断开，请刷新页面重试'
    }
  }
}

function requestRoomList() {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: "LIST_ROOMS" }))
  }
}

function openCreateRoomModal() {
  modalRoomName.value = ''
  modalUsername.value = ''
  createRoomError.value = ''
  showCreateRoomModal.value = true
}

function createRoom() {
  const roomName = modalRoomName.value.trim()
  const username = modalUsername.value.trim()

  if (isPotentialXSS(roomName) || isPotentialXSS(username)) {
    handleXSSAttack(document.getElementById('modalRoomName'))
    return
  }

  if (!roomName) {
    createRoomError.value = "请输入房间名称"
    return
  }

  if (!username) {
    createRoomError.value = "请输入用户名"
    return
  }

  if (socket && socket.readyState === WebSocket.OPEN) {
    const message = {
      type: "CREATE_ROOM",
      roomName: purify.sanitize(roomName),
      username: purify.sanitize(username)
    }

    socket.send(JSON.stringify(message))
    createRoomError.value = ""
    closeAllModals()
  } else {
    createRoomError.value = "连接未就绪，请稍后再试"
  }
}

function openJoinModal(roomName) {
  joinRoomData = { roomName: purify.sanitize(roomName) }
  joinRoomNameDisplay.value = purify.sanitize(roomName)
  joinUsername.value = ''
  joinError.value = ''
  showJoinModal.value = true
}

function confirmJoinRoom() {
  const username = joinUsername.value.trim()

  if (isPotentialXSS(username)) {
    handleXSSAttack(document.getElementById('joinUsername'))
    return
  }

  if (!username) {
    joinError.value = "请输入用户名"
    return
  }

  if (socket && socket.readyState === WebSocket.OPEN) {
    const message = {
      type: "JOIN_ROOM",
      roomName: joinRoomData.roomName,
      username: purify.sanitize(username)
    }

    socket.send(JSON.stringify(message))
    joinError.value = ""
    closeAllModals()
  } else {
    joinError.value = "连接未就绪，请稍后再试"
  }
}

function handleKeyPress(e) {
  if (e.key === 'Enter') sendMessage()
}

function sendMessage() {
  const message = messageInput.value.trim()

  if (isPotentialXSS(message)) {
    handleXSSAttack(document.querySelector('.vc-input-field'))
    return
  }

  if (message && socket && socket.readyState === WebSocket.OPEN) {
    const chatMessage = {
      type: "SEND_MESSAGE",
      content: purify.sanitize(message)
    }

    socket.send(JSON.stringify(chatMessage))
    messageInput.value = ""

    if (isTyping) {
      socket.send(JSON.stringify({ type: "TYPING", isTyping: false }))
      isTyping = false
      typingUser.value = ''
    }
  }
}

function handleTyping() {
  if (!isTyping) {
    isTyping = true
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: "TYPING", isTyping: true }))
    }
  }

  clearTimeout(typingTimeout)
  typingTimeout = setTimeout(() => {
    if (isTyping) {
      isTyping = false
      if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({ type: "TYPING", isTyping: false }))
      }
      typingUser.value = ''
    }
  }, 2000)
}

function changeUsername() {
  const newName = newUsername.value.trim()

  if (isPotentialXSS(newName)) {
    handleXSSAttack(document.querySelector('.vc-input-field'))
    return
  }

  if (newName && socket && socket.readyState === WebSocket.OPEN) {
    const message = {
      type: "CHANGE_USERNAME",
      newUsername: purify.sanitize(newName)
    }

    socket.send(JSON.stringify(message))
    newUsername.value = ""
  }
}

function openLeaveModal() {
  showLeaveModal.value = true
}

function confirmLeaveRoom() {
  // trtc 模式：先退出 TRTC 房间释放麦克风与连接
  if (rtcMode.value === RtcMode.TRTC) {
    if (trtcRtc) trtcRtc.leave().catch((e) => console.warn('[voice] 退出 TRTC 房间失败', e))
    isMicEnabled.value = false
    isAudioEnabled.value = false
  }

  if (isMicEnabled.value) {
    disableMicrophone()
    isMicEnabled.value = false
  }

  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: "LEAVE_ROOM" }))
    currentRoom.value = null
    currentUsername = null
    messages.value = []
    showUserPanel.value = false
    loading.value = true
    closeAllModals()
    requestRoomList()
  }
  closeAllModals()
}

function handleMessage(message) {
  console.log("Received message:", message)

  if (!message || typeof message !== 'object' || !message.type) {
    console.error('无效的消息格式:', message)
    return
  }

  // trtc 模式下语音面由 SDK 负责，mesh 信令直接丢弃（服务端仍可能广播给所有人）
  if (rtcMode.value === RtcMode.TRTC && VOICE_SIGNAL_TYPES.has(message.type)) {
    return
  }

  switch (message.type) {
    case "ROOM_LIST":
      if (!currentRoom.value && Array.isArray(message.rooms)) {
        loading.value = false
        rooms.value = message.rooms
      }
      break
    case "JOIN_SUCCESS":
      handleJoinSuccess(message)
      break
    case "USER_JOIN":
      handleUserJoin(message)
      break
    case "USER_LEAVE":
      handleUserLeave(message)
      break
    case "USERNAME_CHANGE":
      handleUsernameChange(message)
      break
    case "SEND_MESSAGE":
      displayMessage(message)
      break
    case "TYPING":
      handleTypingIndicator(message)
      break
    case "ERROR":
      if (message.message) {
        showErrorMessage(purify.sanitize(message.message))
      }
      break
    case "VOICE_READY":
      if (message.username !== currentUsername && (isMicEnabled.value || isAudioEnabled.value)) {
        if (message.ready) {
          initiateVoiceConnection(purify.sanitize(message.username))
        } else {
          closePeerConnection(purify.sanitize(message.username))
        }
      }
      break
    case "VOICE_OFFER":
      if (message.username !== currentUsername && (isMicEnabled.value || isAudioEnabled.value)) {
        handleVoiceOffer(message.offer, purify.sanitize(message.username))
      }
      break
    case "VOICE_ANSWER":
      if (message.username !== currentUsername && (isMicEnabled.value || isAudioEnabled.value)) {
        handleVoiceAnswer(message.answer, purify.sanitize(message.username))
      }
      break
    case "VOICE_ICE_CANDIDATE":
      if (message.username !== currentUsername && (isMicEnabled.value || isAudioEnabled.value)) {
        handleNewIceCandidate(message.candidate, purify.sanitize(message.username))
      }
      break
    default:
      console.warn('未知的消息类型:', message.type)
  }
}

function handleJoinSuccess(message) {
  if (!message.roomName || !message.username || !Array.isArray(message.users)) {
    console.error('无效的加入成功消息:', message)
    return
  }

  currentRoom.value = purify.sanitize(message.roomName)
  currentUsername = purify.sanitize(message.username)
  userCount.value = message.users.length
  users.value = message.users
  messages.value = []
  showUserPanel.value = false

  const welcomeMessage = {
    username: '系统',
    content: `欢迎加入房间 ${currentRoom.value}!`,
    timestamp: Date.now()
  }
  displayMessage(welcomeMessage)

  initVoiceConnection()
}

function handleUserJoin(message) {
  if (!message.username || !Array.isArray(message.users)) {
    console.error('无效的用户加入消息:', message)
    return
  }

  users.value = message.users
  userCount.value = message.users.length

  if (message.username !== currentUsername && isMicEnabled.value && rtcMode.value !== RtcMode.TRTC) {
    socket.send(JSON.stringify({
      type: "VOICE_READY",
      ready: isMicEnabled.value
    }))
  }

  const joinMessage = {
    username: '系统',
    content: `${purify.sanitize(message.username)} 加入了房间`,
    timestamp: Date.now()
  }
  displayMessage(joinMessage)
}

function handleUserLeave(message) {
  if (!message.username || !Array.isArray(message.users)) {
    console.error('无效的用户离开消息:', message)
    return
  }

  users.value = message.users
  userCount.value = message.users.length

  // trtc 模式没有 per-peer 连接，远端离开由 TRTC 的 REMOTE_USER_EXIT 处理
  if (rtcMode.value !== RtcMode.TRTC) {
    closePeerConnection(message.username)
  }

  const leaveMessage = {
    username: '系统',
    content: `${purify.sanitize(message.username)} 离开了房间`,
    timestamp: Date.now()
  }
  displayMessage(leaveMessage)

  if (message.username === currentUsername) {
    currentRoom.value = null
    currentUsername = null
  }
}

function handleUsernameChange(message) {
  if (!message.oldUsername || !message.newUsername || !Array.isArray(message.users)) {
    console.error('无效的用户名变更消息:', message)
    return
  }

  users.value = message.users
  userCount.value = message.users.length

  if (message.oldUsername === currentUsername) {
    currentUsername = purify.sanitize(message.newUsername)
  }

  const changeMessage = {
    username: '系统',
    content: `${purify.sanitize(message.oldUsername)} 改名为 ${purify.sanitize(message.newUsername)}`,
    timestamp: Date.now()
  }
  displayMessage(changeMessage)
}

function handleTypingIndicator(message) {
  if (!message.username || typeof message.isTyping !== 'boolean') {
    console.error('无效的输入指示消息:', message)
    return
  }

  if (message.isTyping && message.username !== currentUsername) {
    typingUser.value = purify.sanitize(message.username)
  } else {
    typingUser.value = ''
  }
}

function displayMessage(message) {
  if (!message.username || !message.content || !message.timestamp) {
    console.error('无效的消息格式:', message)
    return
  }

  const date = new Date(message.timestamp)
  const timeString = date.toLocaleTimeString()

  messages.value.push({
    username: message.username,
    content: message.content,
    time: timeString
  })

  nextTick(() => {
    if (messagesRef.value) {
      messagesRef.value.scrollTop = messagesRef.value.scrollHeight
    }
  })
}

function showErrorMessage(message) {
  if (!message) return
  const safeMessage = purify.sanitize(message)
  if (currentRoom.value) {
    chatError.value = safeMessage
  } else {
    createRoomError.value = safeMessage
  }
  errorToast.value = safeMessage
  setTimeout(() => {
    errorToast.value = ''
  }, 3000)
}

function closeAllModals() {
  showCreateRoomModal.value = false
  showJoinModal.value = false
  showLeaveModal.value = false
}

async function initVoiceConnection() {
  voiceStatus.value = '准备连接...'
  voiceSocket = socket

  // 先解析模式：只有 trtc 模式才让 TRTC 接管媒体面，其余一切照旧
  let config
  try {
    config = await loadRtcConfig({ scene: RtcScene.VOICE_ROOM, roomKey: currentRoom.value })
  } catch (e) {
    console.error('[voice] 解析 RTC 模式失败，按 native 处理', e)
    rtcMode.value = RtcMode.NATIVE
    voiceStatus.value = '使用内网语音'
    return
  }

  rtcMode.value = config.mode === RtcMode.TRTC ? RtcMode.TRTC : RtcMode.NATIVE

  if (rtcMode.value !== RtcMode.TRTC) {
    voiceStatus.value = '使用内网语音'
    return
  }

  try {
    const rtc = await ensureTrtcModule()
    await rtc.join({ roomKey: currentRoom.value, preset: config })
    // TRTC 进房即自动接收音频（autoReceiveAudio），UI 状态必须跟上，否则显示"接收已关闭"却听得见
    isAudioEnabled.value = true
    voiceStatus.value = '已加入语音'
  } catch (e) {
    console.error('[voice] 加入 TRTC 语音失败', e)
    voiceStatus.value = '语音加入失败：' + (e?.message || '未知错误')
  }
}

function toggleMicrophone() {
  // trtc 模式：媒体面交给 SDK，不再走 getUserMedia + 逐个 PeerConnection 重新协商那一套
  if (rtcMode.value === RtcMode.TRTC) {
    const next = !isMicEnabled.value
    ;(async () => {
      try {
        const rtc = await ensureTrtcModule()
        await rtc.setMic(next)
        isMicEnabled.value = next
      } catch (err) {
        console.error('麦克风切换失败:', err)
        voiceStatus.value = '麦克风操作失败: ' + (err?.message || '未知错误')
      }
    })()
    return
  }

  if (!isMicEnabled.value) {
    enableMicrophone().then(() => {
      isMicEnabled.value = true
      voiceStatus.value = '麦克风已开启'
    }).catch(err => {
      console.error('麦克风开启失败:', err)
      voiceStatus.value = '麦克风开启失败: ' + err.message
    })
  } else {
    disableMicrophone()
    isMicEnabled.value = false
    voiceStatus.value = '麦克风已关闭'
  }
}

async function enableMicrophone() {
  try {
    localStream = await navigator.mediaDevices.getUserMedia({ audio: true })
    voiceStatus.value = '麦克风已准备就绪'

    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({
        type: "VOICE_READY",
        ready: true
      }))
    }

    // 如果已有建立的语音连接，把麦克风音轨补进去并重新协商，
    // 否则"先开接收、后开麦"时对端听不到自己
    const existingPeers = Object.keys(peerConnections)
    for (const userId of existingPeers) {
      const pc = peerConnections[userId]
      if (!pc) continue

      localStream.getTracks().forEach(track => {
        const alreadyAdded = pc.getSenders().some(s => s.track && s.track.id === track.id)
        if (!alreadyAdded) {
          pc.addTrack(track, localStream)
        }
      })

      try {
        const offer = await pc.createOffer()
        await pc.setLocalDescription(offer)
        if (socket && socket.readyState === WebSocket.OPEN) {
          socket.send(JSON.stringify({
            type: "VOICE_OFFER",
            targetUserId: userId,
            offer: offer
          }))
        }
      } catch (err) {
        console.error('开启麦克风后重新协商失败:', err)
      }
    }

    startHeartbeat()
  } catch (err) {
    voiceStatus.value = '无法访问麦克风: ' + err.message
    throw err
  }
}

function disableMicrophone() {
  if (localStream) {
    localStream.getTracks().forEach(track => track.stop())
    localStream = null
  }

  Object.keys(peerConnections).forEach(userId => {
    closePeerConnection(userId)
  })

  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({
      type: "VOICE_READY",
      ready: false
    }))
  }

  stopHeartbeat()
  pendingIceCandidates = {}
}

function toggleAudio() {
  isAudioEnabled.value = !isAudioEnabled.value

  // trtc 模式：只拦播放，不重新进房
  if (rtcMode.value === RtcMode.TRTC) {
    voiceStatus.value = isAudioEnabled.value ? '已开启接收语音' : '已关闭接收语音'
    // 模块尚未加载时（还没进房）只需记住开关状态，进房后会自动接收
    if (trtcRtc) {
      trtcRtc.setReceive(isAudioEnabled.value).catch((err) => {
        console.error('切换接收语音失败:', err)
        voiceStatus.value = '切换接收语音失败: ' + (err?.message || '未知错误')
      })
    }
    return
  }

  if (isAudioEnabled.value) {
    voiceStatus.value = '已开启接收语音'

    Object.values(peerConnections).forEach(pc => {
      const audioElem = document.getElementById(`audio-${pc.remoteUserId}`)
      if (audioElem) {
        audioElem.muted = false
      }
    })

    users.value.forEach(user => {
      if (user === currentUsername) return
      if (!peerConnections[user]) {
        initiateVoiceConnection(user)
      }
    })
  } else {
    voiceStatus.value = '已关闭接收语音'

    Object.values(peerConnections).forEach(pc => {
      const audioElem = document.getElementById(`audio-${pc.remoteUserId}`)
      if (audioElem) {
        audioElem.muted = true
      }
    })
  }
}

function startHeartbeat() {
  stopHeartbeat()
  heartbeatInterval = setInterval(() => {
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: "KEEPALIVE" }))
      lastHeartbeatTime = Date.now()

      clearTimeout(heartbeatTimeout)
      heartbeatTimeout = setTimeout(() => {
        if (Date.now() - lastHeartbeatTime > HEARTBEAT_TIMEOUT) {
          console.log('心跳超时，正在重连语音...')
          socket.close()
        }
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

function updatePeerConnectionsDisplay() {
  if (!peerConnectionsRef.value) return

  const container = peerConnectionsRef.value
  container.innerHTML = ''

  // trtc 模式没有 per-peer 连接。这里只展示汇总状态：
  // TRTC 的 userId 由账号派生（防冒名顶替），直接展示会在"匿名"房间里暴露真实账号名
  if (rtcMode.value === RtcMode.TRTC) {
    const line = document.createElement('div')
    line.style.cssText = 'font-size:0.78rem;color:#5f6368;line-height:1.6;'
    line.textContent = `语音已连接 · ${trtcRemoteUsers.value.length} 人在房 · ${trtcSpeakingUsers.value.length} 人正在说话`
    container.appendChild(line)
    return
  }

  Object.entries(peerConnections).forEach(([userId, pc]) => {
    const div = document.createElement('div')
    div.style.cssText = 'display:flex;align-items:center;gap:6px;margin-bottom:4px;font-size:0.78rem;'

    const status = pc.connectionState === 'connected' ? '已连接' : '连接中'
    const color = pc.connectionState === 'connected' ? '#34a853' : '#fbbc04'
    div.innerHTML = `<i class="fas fa-user"></i> ${purify.sanitize(userId)}: <span style="color:${color}">${status}</span>`

    container.appendChild(div)
  })
}

async function createPeerConnection(remoteUserId) {
  // 已存在时复用，支持 renegotiation（如开启麦克风后重新协商音频）
  if (peerConnections[remoteUserId]) return peerConnections[remoteUserId]

  const configuration = {
    iceServers: ICE_SERVERS,
    iceTransportPolicy: 'all',
    iceCandidatePoolSize: 0,
    bundlePolicy: 'max-bundle',
    rtcpMuxPolicy: 'require'
  }

  const pc = new RTCPeerConnection(configuration)
  peerConnections[remoteUserId] = pc
  pc.remoteUserId = remoteUserId
  iceRestartAttempts[remoteUserId] = 0

  if (localStream) {
    localStream.getTracks().forEach(track => {
      pc.addTrack(track, localStream)
    })
  } else {
    // 未开启麦克风时，仍协商一条仅接收方向的音频轨，
    // 否则本端发起的 offer 不含 audio m-line，对端即使开麦也无法把声音传过来
    pc.addTransceiver('audio', { direction: 'recvonly' })
  }

  dataChannel = pc.createDataChannel('chat', {
    negotiated: true,
    id: 0,
    ordered: true
  })

  pc.onicecandidate = event => {
    if (event.candidate && socket && socket.readyState === WebSocket.OPEN) {
      const now = Date.now()
      const lastTime = lastIceCandidateTimers[remoteUserId] || 0
      if (now - lastTime > ICE_CANDIDATE_INTERVAL) {
        lastIceCandidateTimers[remoteUserId] = now
        socket.send(JSON.stringify({
          type: "VOICE_ICE_CANDIDATE",
          targetUserId: remoteUserId,
          candidate: event.candidate.toJSON()
        }))
      }
    }
  }

  pc.oniceconnectionstatechange = () => {
    if (pc.iceConnectionState === 'failed') {
      if (iceRestartAttempts[remoteUserId] < MAX_ICE_RESTART_ATTEMPTS) {
        iceRestartAttempts[remoteUserId]++
        pc.restartIce()
      } else {
        closePeerConnection(remoteUserId)
      }
    }
  }

  pc.onconnectionstatechange = () => {
    updatePeerConnectionsDisplay()
    if (pc.connectionState === 'connected') {
      iceRestartAttempts[remoteUserId] = 0
    } else if (pc.connectionState === 'failed') {
      if (iceRestartAttempts[remoteUserId] < MAX_ICE_RESTART_ATTEMPTS) {
        iceRestartAttempts[remoteUserId]++
        pc.restartIce()
      } else {
        closePeerConnection(remoteUserId)
      }
    }
  }

  pc.onicegatheringstatechange = () => {
    if (pc.iceGatheringState === 'complete') {
      delete lastIceCandidateTimers[remoteUserId]
    }
  }

  pc.ontrack = event => {
    let audioElem = document.getElementById(`audio-${remoteUserId}`)
    if (!audioElem) {
      audioElem = document.createElement('audio')
      audioElem.id = `audio-${remoteUserId}`
      audioElem.autoplay = true
      audioElem.controls = false
      audioElem.style.display = 'none'
      document.body.appendChild(audioElem)
    }

    audioElem.srcObject = event.streams[0]
    // 用 muted 跟随接收开关：即使当前关闭接收也保留元素，
    // 之后开启接收时 toggleAudio 能直接取消静音
    audioElem.muted = !isAudioEnabled.value
    if (isAudioEnabled.value) {
      voiceStatus.value = `接收到 ${remoteUserId} 的语音`
    }
  }

  return pc
}

async function closePeerConnection(userId) {
  const pc = peerConnections[userId]
  if (!pc) return

  pc.close()
  delete peerConnections[userId]

  const audioElem = document.getElementById(`audio-${userId}`)
  if (audioElem) {
    audioElem.remove()
  }

  updatePeerConnectionsDisplay()
}

async function handleVoiceOffer(offer, fromUserId) {
  const pc = await createPeerConnection(fromUserId)

  await pc.setRemoteDescription(new RTCSessionDescription(offer))

  processPendingIceCandidates(fromUserId)

  const answer = await pc.createAnswer()
  await pc.setLocalDescription(answer)

  socket.send(JSON.stringify({
    type: "VOICE_ANSWER",
    targetUserId: fromUserId,
    answer: answer
  }))
}

async function handleVoiceAnswer(answer, fromUserId) {
  const pc = peerConnections[fromUserId]
  if (!pc) return

  await pc.setRemoteDescription(new RTCSessionDescription(answer))

  processPendingIceCandidates(fromUserId)
}

async function handleNewIceCandidate(candidate, fromUserId) {
  const pc = peerConnections[fromUserId]
  if (!pc) return

  if (!pc.remoteDescription && !pc.currentRemoteDescription) {
    if (!pendingIceCandidates[fromUserId]) pendingIceCandidates[fromUserId] = []
    if (pendingIceCandidates[fromUserId].length < 20) {
      pendingIceCandidates[fromUserId].push(candidate)
    }
    return
  }

  processPendingIceCandidates(fromUserId)

  try {
    await pc.addIceCandidate(new RTCIceCandidate(candidate))
  } catch (err) {
    console.error('添加ICE候选失败:', err)
  }
}

function processPendingIceCandidates(userId) {
  const candidates = pendingIceCandidates[userId]
  if (!candidates || candidates.length === 0) return

  const pc = peerConnections[userId]
  if (!pc) {
    delete pendingIceCandidates[userId]
    return
  }

  const pending = candidates.splice(0)
  pending.forEach(c => {
    pc.addIceCandidate(new RTCIceCandidate(c)).catch(() => {})
  })
}

async function initiateVoiceConnection(remoteUserId) {
  if ((!isMicEnabled.value && !isAudioEnabled.value) || peerConnections[remoteUserId]) return

  const pc = await createPeerConnection(remoteUserId)

  try {
    const offer = await pc.createOffer()
    await pc.setLocalDescription(offer)

    socket.send(JSON.stringify({
      type: "VOICE_OFFER",
      targetUserId: remoteUserId,
      offer: offer
    }))
  } catch (err) {
    console.error('创建语音提议失败:', err)
    closePeerConnection(remoteUserId)
  }
}

/**
 * 关标签页 / 关窗口兜底
 *
 * 这两种情况下 onUnmounted 常常来不及执行，TRTC 侧会退化成"异常掉线"：
 * 服务端要等 90 秒才清理该用户，而这 90 秒照样计入在房时长（照样计费）。
 * 这里做尽力而为的主动退房。
 *
 * 刻意不设置 event.returnValue —— 否则浏览器会弹"确认离开此网站"对话框。
 */
let pageUnloadHandled = false
function handlePageUnload() {
  if (pageUnloadHandled) return
  pageUnloadHandled = true
  if (trtcRtc?.inRoom?.value) {
    trtcRtc.leaveOnUnload()
  }
}

onMounted(() => {
  initWebSocket()
  // pagehide 在移动端与 bfcache 场景比 beforeunload 可靠，两个都挂，靠 pageUnloadHandled 去重
  window.addEventListener('beforeunload', handlePageUnload)
  window.addEventListener('pagehide', handlePageUnload)
})

onUnmounted(() => {
  window.removeEventListener('beforeunload', handlePageUnload)
  window.removeEventListener('pagehide', handlePageUnload)
  stopHeartbeat()

  // trtc 模式：组件卸载必须销毁 TRTC 实例，否则麦克风指示灯会一直亮
  if (rtcMode.value === RtcMode.TRTC) {
    if (trtcRtc) trtcRtc.leave().catch((e) => console.warn('[voice] 卸载时退出 TRTC 失败', e))
  } else if (isMicEnabled.value) {
    disableMicrophone()
  }

  Object.keys(peerConnections).forEach(userId => {
    closePeerConnection(userId)
  })

  if (socket) {
    socket.close()
  }
})
</script>

<style scoped>
.vc-layout {
  display: flex;
  height: 100%;
  width: 100%;
  background: #f0f2f5;
  overflow: hidden;
}

.vc-sidebar {
  width: 320px;
  min-width: 280px;
  max-height: 100%;
  background: #fff;
  display: flex;
  flex-direction: column;
  border-right: 1px solid #e8eaed;
  position: relative;
  z-index: 2;
}

.vc-sidebar-top {
  flex-shrink: 0;
}

.vc-sidebar-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  border-bottom: 1px solid #f0f2f5;
}

.vc-sidebar-header h2 {
  font-size: 1.25rem;
  font-weight: 700;
  color: #1a1a1a;
  margin: 0;
}

.vc-search-box {
  padding: 10px 16px;
  position: relative;
  border-bottom: 1px solid #f0f2f5;
}

.vc-search-icon {
  position: absolute;
  left: 28px;
  top: 50%;
  transform: translateY(-50%);
  color: #9aa0a6;
  font-size: 0.85rem;
  pointer-events: none;
}

.vc-search-box input {
  width: 100%;
  padding: 10px 14px 10px 36px;
  border: none;
  border-radius: 8px;
  background: #f0f2f5;
  outline: none;
  font-size: 0.9rem;
  color: #1a1a1a;
  transition: all 0.2s;
}

.vc-search-box input::placeholder {
  color: #9aa0a6;
}

.vc-search-box input:focus {
  background: #e8eaed;
}

.vc-connection-status {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 20px;
  font-size: 0.78rem;
  color: #5f6368;
  border-bottom: 1px solid #f0f2f5;
}

.vc-status-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
  flex-shrink: 0;
}

.vc-status-dot.connected {
  background: #34a853;
  box-shadow: 0 0 6px rgba(52, 168, 83, 0.4);
}

.vc-status-dot.connecting {
  background: #fbbc04;
  box-shadow: 0 0 6px rgba(251, 188, 4, 0.4);
  animation: vcPulse 1.5s infinite;
}

.vc-status-dot.disconnected {
  background: #ea4335;
  animation: vcPulse 1.5s infinite;
}

@keyframes vcPulse {
  0% { opacity: 0.5; }
  50% { opacity: 1; }
  100% { opacity: 0.5; }
}

.vc-room-list {
  flex: 1;
  overflow-y: auto;
  scrollbar-width: thin;
  scrollbar-color: #c4c4c4 transparent;
}

.vc-room-list::-webkit-scrollbar {
  width: 5px;
}

.vc-room-list::-webkit-scrollbar-thumb {
  background: #c4c4c4;
  border-radius: 10px;
}

.vc-room-item {
  display: flex;
  align-items: center;
  padding: 12px 16px;
  cursor: pointer;
  transition: all 0.15s;
  gap: 12px;
  position: relative;
}

.vc-room-item:hover {
  background: #f5f6f8;
}

.vc-room-item.active {
  background: #e8f0fe;
}

.vc-room-avatar {
  width: 48px;
  height: 48px;
  border-radius: 12px;
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 1.1rem;
  flex-shrink: 0;
  box-shadow: 0 2px 8px rgba(26, 115, 232, 0.15);
}

.vc-room-body {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}

.vc-room-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vc-room-name {
  font-weight: 600;
  font-size: 0.95rem;
  color: #1a1a1a;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vc-room-meta {
  font-size: 0.78rem;
  color: #9aa0a6;
  margin-top: 2px;
  display: flex;
  gap: 12px;
}

.vc-room-meta span {
  display: flex;
  align-items: center;
  gap: 4px;
}

.vc-empty-list {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  color: #9aa0a6;
}

.vc-empty-list i {
  font-size: 2.5rem;
  margin-bottom: 12px;
  opacity: 0.5;
}

.vc-empty-list p {
  font-size: 0.9rem;
  margin: 0;
}

.vc-sidebar-footer {
  padding: 12px 16px;
  border-top: 1px solid #f0f2f5;
  flex-shrink: 0;
}

.vc-create-btn {
  width: 100%;
  padding: 10px 16px;
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  border: none;
  border-radius: 10px;
  cursor: pointer;
  font-size: 0.9rem;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  transition: all 0.2s;
  box-shadow: 0 2px 8px rgba(26, 115, 232, 0.25);
}

.vc-create-btn:hover {
  transform: translateY(-1px);
  box-shadow: 0 4px 14px rgba(26, 115, 232, 0.35);
}

.vc-chat-area {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  background: #f0f2f5;
  overflow: hidden;
}

.vc-chat-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: #fff;
  margin: 16px;
  border-radius: 16px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
}

.vc-empty-icon {
  width: 80px;
  height: 80px;
  border-radius: 50%;
  background: linear-gradient(135deg, #e8f0fe, #d2e3fc);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 20px;
}

.vc-empty-icon i {
  font-size: 2.5rem;
  color: #1a73e8;
}

.vc-chat-empty h3 {
  font-size: 1.2rem;
  font-weight: 600;
  color: #1a1a1a;
  margin: 0 0 8px;
}

.vc-chat-empty p {
  font-size: 0.9rem;
  color: #5f6368;
  margin: 0 0 24px;
}

.vc-features {
  display: flex;
  gap: 16px;
  margin-top: 8px;
}

.vc-feature {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 16px 24px;
  background: #f8f9fb;
  border-radius: 12px;
  border: 1px solid #e8eaed;
  transition: all 0.2s;
}

.vc-feature:hover {
  background: #e8f0fe;
  border-color: #d2e3fc;
}

.vc-feature i {
  font-size: 1.5rem;
  color: #1a73e8;
}

.vc-feature span {
  font-size: 0.82rem;
  color: #5f6368;
  font-weight: 500;
}

.vc-chat-window {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: #fff;
  margin: 16px;
  margin-left: 0;
  border-radius: 16px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.04);
  overflow: hidden;
  position: relative;
}

.vc-chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 20px;
  border-bottom: 1px solid #f0f2f5;
  background: #fff;
  flex-shrink: 0;
}

.vc-chat-header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.vc-avatar-sm {
  width: 40px;
  height: 40px;
  font-size: 0.95rem;
  border-radius: 10px;
}

.vc-chat-header-info {
  display: flex;
  flex-direction: column;
}

.vc-chat-header-name {
  font-weight: 600;
  font-size: 1rem;
  color: #1a1a1a;
}

.vc-chat-header-status {
  font-size: 0.78rem;
  color: #5f6368;
  display: flex;
  align-items: center;
  gap: 5px;
  flex-wrap: wrap;
}

.vc-voice-indicator {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-left: 4px;
}

.vc-voice-tag {
  font-size: 0.7rem;
  padding: 1px 7px;
  border-radius: 4px;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 3px;
}

.vc-voice-tag.mic-on {
  background: #e8f0fe;
  color: #1a73e8;
}

.vc-voice-tag.audio-on {
  background: #e6f4ea;
  color: #137333;
}

.vc-chat-header-right {
  display: flex;
  align-items: center;
  gap: 4px;
}

.vc-toolbar-btn {
  width: 36px;
  height: 36px;
  border: none;
  background: transparent;
  border-radius: 50%;
  cursor: pointer;
  color: #5f6368;
  font-size: 1rem;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s;
}

.vc-toolbar-btn:hover {
  background: #f0f2f5;
  color: #1a73e8;
}

.vc-toolbar-btn.active {
  color: #1a73e8;
  background: #e8f0fe;
}

.vc-chat-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}

.vc-message-list {
  flex: 1;
  overflow-y: auto;
  padding: 16px 20px;
  background: linear-gradient(180deg, #f8f9fb 0%, #f0f2f5 100%);
  scrollbar-width: thin;
  scrollbar-color: #c4c4c4 transparent;
}

.vc-message-list::-webkit-scrollbar {
  width: 5px;
}

.vc-message-list::-webkit-scrollbar-thumb {
  background: #c4c4c4;
  border-radius: 10px;
}

.vc-empty-msg {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px;
  color: #9aa0a6;
}

.vc-empty-msg i {
  font-size: 2.5rem;
  margin-bottom: 12px;
  opacity: 0.4;
}

.vc-empty-msg p {
  font-size: 0.9rem;
  margin: 0;
}

.vc-message-wrapper {
  display: flex;
  align-items: flex-end;
  margin-bottom: 12px;
  gap: 8px;
  animation: vcMsgIn 0.2s ease;
}

.vc-message-wrapper.sent {
  flex-direction: row-reverse;
}

.vc-message-wrapper.received {
  flex-direction: row;
}

.vc-avatar-spacer {
  flex-shrink: 0;
}

.vc-msg-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  font-size: 0.8rem;
  flex-shrink: 0;
}

.vc-system-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: #e8f0fe;
  color: #1a73e8;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 0.8rem;
  flex-shrink: 0;
}

.vc-message-bubble {
  max-width: 60%;
  padding: 10px 14px;
  border-radius: 14px;
  position: relative;
  word-break: break-word;
  line-height: 1.5;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.06);
}

.vc-message-bubble.sent {
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  border-bottom-right-radius: 4px;
  box-shadow: 0 1px 4px rgba(26, 115, 232, 0.25);
}

.vc-message-bubble.received {
  background: #fff;
  color: #1a1a1a;
  border-bottom-left-radius: 4px;
}

.vc-message-bubble.system {
  align-self: center;
  background: #e8f0fe;
  color: #1a56db;
  text-align: center;
  font-size: 0.78rem;
  padding: 6px 14px;
  border-radius: 10px;
  max-width: 80%;
  margin: 0 auto;
}

.vc-message-sender {
  font-size: 0.75rem;
  font-weight: 600;
  margin-bottom: 3px;
}

.vc-message-bubble.received .vc-message-sender {
  color: #1a73e8;
}

.vc-message-bubble.sent .vc-message-sender {
  display: none;
}

.vc-message-text {
  font-size: 0.93rem;
  line-height: 1.55;
}

.vc-message-time {
  font-size: 0.68rem;
  margin-top: 4px;
  opacity: 0.8;
}

.vc-message-bubble.sent .vc-message-time {
  color: rgba(255, 255, 255, 0.85);
  text-align: right;
}

.vc-message-bubble.received .vc-message-time {
  color: #9aa0a6;
  text-align: left;
}

.vc-message-bubble.system .vc-message-time {
  display: none;
}

.vc-typing-indicator {
  height: 20px;
  padding: 0 20px;
  font-size: 0.75rem;
  color: #9aa0a6;
}

.vc-input-area {
  flex-shrink: 0;
  border-top: 1px solid #f0f2f5;
  background: #fff;
  padding: 8px 16px 12px;
}

.vc-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.vc-input-field {
  flex: 1;
  padding: 10px 14px;
  border: 1px solid #e8eaed;
  border-radius: 12px;
  outline: none;
  font-size: 0.93rem;
  font-family: inherit;
  color: #1a1a1a;
  background: #f8f9fb;
  transition: all 0.2s;
}

.vc-input-field::placeholder {
  color: #9aa0a6;
}

.vc-input-field:focus {
  border-color: #1a73e8;
  background: #fff;
  box-shadow: 0 0 0 3px rgba(26, 115, 232, 0.08);
}

.vc-send-btn {
  width: 42px;
  height: 42px;
  border: none;
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  border-radius: 12px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 1.1rem;
  transition: all 0.2s;
  flex-shrink: 0;
  box-shadow: 0 2px 8px rgba(26, 115, 232, 0.25);
}

.vc-send-btn:hover {
  transform: translateY(-1px);
  box-shadow: 0 4px 12px rgba(26, 115, 232, 0.35);
}

.vc-send-btn:disabled {
  background: #e8eaed;
  color: #9aa0a6;
  box-shadow: none;
  cursor: not-allowed;
  transform: none;
}

.vc-error {
  color: #ea4335;
  font-size: 0.78rem;
  margin-top: 4px;
  padding: 0 4px;
}

.vc-user-panel {
  position: absolute;
  right: 0;
  top: 0;
  bottom: 0;
  width: 260px;
  background: #fff;
  border-left: 1px solid #e8eaed;
  box-shadow: -4px 0 20px rgba(0, 0, 0, 0.06);
  display: flex;
  flex-direction: column;
  z-index: 10;
  overflow-y: auto;
}

.vc-user-panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px;
  border-bottom: 1px solid #f0f2f5;
  font-weight: 600;
  font-size: 0.9rem;
  color: #1a1a1a;
}

.vc-user-panel-header i {
  color: #1a73e8;
  margin-right: 6px;
}

.vc-user-panel-close {
  width: 28px;
  height: 28px;
  border: none;
  background: transparent;
  border-radius: 50%;
  cursor: pointer;
  color: #5f6368;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s;
}

.vc-user-panel-close:hover {
  background: #f0f2f5;
}

.vc-user-list {
  list-style: none;
  padding: 8px;
  margin: 0;
  max-height: 200px;
  overflow-y: auto;
}

.vc-user-item {
  padding: 8px 12px;
  border-radius: 8px;
  font-size: 0.85rem;
  color: #1a1a1a;
  transition: background 0.15s;
}

.vc-user-item:hover {
  background: #f0f2f5;
}

.vc-you-tag {
  color: #1a73e8;
  font-weight: 600;
}

.vc-user-empty {
  padding: 12px;
  text-align: center;
  color: #9aa0a6;
  font-size: 0.85rem;
}

.vc-user-panel-section {
  padding: 12px 16px;
  border-top: 1px solid #f0f2f5;
}

.vc-username-change {
  display: flex;
  gap: 8px;
}

.vc-input-field-sm {
  flex: 1;
  padding: 8px 12px;
  border: 1px solid #e8eaed;
  border-radius: 8px;
  outline: none;
  font-size: 0.82rem;
  font-family: inherit;
  color: #1a1a1a;
  background: #f8f9fb;
  transition: all 0.2s;
}

.vc-input-field-sm::placeholder {
  color: #9aa0a6;
}

.vc-input-field-sm:focus {
  border-color: #1a73e8;
  background: #fff;
}

.vc-panel-btn {
  padding: 8px 12px;
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  font-size: 0.82rem;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s;
  box-shadow: 0 1px 4px rgba(26, 115, 232, 0.2);
}

.vc-panel-btn:hover {
  transform: translateY(-1px);
  box-shadow: 0 3px 10px rgba(26, 115, 232, 0.3);
}

.vc-voice-status {
  padding: 8px 10px;
  background: #f8f9fb;
  border-radius: 6px;
  font-size: 0.8rem;
  color: #5f6368;
}

.vc-voice-status-label {
  font-weight: 600;
  margin-right: 4px;
}

.vc-peer-connections {
  margin-top: 8px;
  max-height: 120px;
  overflow-y: auto;
  padding: 6px;
  background: #f8f9fb;
  border-radius: 6px;
  border: 1px solid #e8eaed;
}

.vc-slide-enter-active,
.vc-slide-leave-active {
  transition: all 0.25s ease;
}

.vc-slide-enter-from,
.vc-slide-leave-to {
  transform: translateX(100%);
  opacity: 0;
}

.vc-error-toast {
  position: fixed;
  top: 24px;
  left: 50%;
  transform: translateX(-50%);
  background: #ea4335;
  color: #fff;
  padding: 10px 24px;
  border-radius: 10px;
  font-size: 0.88rem;
  box-shadow: 0 4px 16px rgba(234, 67, 53, 0.3);
  z-index: 2000;
  display: flex;
  align-items: center;
  gap: 8px;
  white-space: nowrap;
}

.vc-toast-enter-active {
  animation: vcSlideDown 0.3s ease;
}

.vc-toast-leave-active {
  animation: vcSlideDown 0.3s ease reverse;
}

.vc-modal {
  display: none;
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background-color: rgba(0, 0, 0, 0.4);
  z-index: 1000;
  justify-content: center;
  align-items: center;
  backdrop-filter: blur(3px);
}

.vc-modal-content {
  background: #fff;
  border-radius: 14px;
  width: 90%;
  max-width: 420px;
  box-shadow: 0 10px 40px rgba(0, 0, 0, 0.15);
  animation: vcModalIn 0.25s ease-out;
}

@keyframes vcModalIn {
  from {
    opacity: 0;
    transform: translateY(-20px) scale(0.96);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

.vc-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 18px 24px;
  border-bottom: 1px solid #f0f2f5;
}

.vc-modal-header h3 {
  font-size: 1.1rem;
  font-weight: 600;
  color: #1a1a1a;
  margin: 0;
  display: flex;
  align-items: center;
  gap: 8px;
}

.vc-modal-header h3 i {
  color: #1a73e8;
}

.vc-modal-close {
  background: none;
  border: none;
  font-size: 1.5rem;
  color: #9aa0a6;
  cursor: pointer;
  padding: 0 4px;
  line-height: 1;
  transition: color 0.2s;
}

.vc-modal-close:hover {
  color: #1a1a1a;
}

.vc-modal-body {
  padding: 20px 24px;
}

.vc-modal-desc {
  font-size: 0.88rem;
  color: #5f6368;
  margin: 0 0 16px;
}

.vc-form-group {
  margin-bottom: 16px;
}

.vc-form-group label {
  display: block;
  margin-bottom: 6px;
  font-weight: 500;
  font-size: 0.85rem;
  color: #5f6368;
}

.vc-form-group .vc-input-field {
  width: 100%;
}

.vc-modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  padding: 16px 24px;
  border-top: 1px solid #f0f2f5;
}

.vc-modal-btn {
  padding: 8px 20px;
  border-radius: 8px;
  border: none;
  cursor: pointer;
  font-size: 0.88rem;
  font-weight: 500;
  transition: all 0.2s;
}

.vc-modal-btn.cancel {
  background: #f0f2f5;
  color: #5f6368;
}

.vc-modal-btn.cancel:hover {
  background: #e8eaed;
}

.vc-modal-btn.confirm {
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  box-shadow: 0 2px 6px rgba(26, 115, 232, 0.25);
}

.vc-modal-btn.confirm:hover {
  transform: translateY(-1px);
  box-shadow: 0 4px 12px rgba(26, 115, 232, 0.35);
}

.vc-modal-btn.confirm.danger {
  background: linear-gradient(135deg, #ea4335, #ff6b6b);
  box-shadow: 0 2px 6px rgba(234, 67, 53, 0.25);
}

.vc-modal-btn.confirm.danger:hover {
  box-shadow: 0 4px 12px rgba(234, 67, 53, 0.35);
}

@keyframes vcMsgIn {
  from { opacity: 0; transform: translateY(6px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes vcSlideDown {
  from { opacity: 0; transform: translate(-50%, -16px); }
  to { opacity: 1; transform: translate(-50%, 0); }
}

@media (max-width: 768px) {
  .vc-layout {
    flex-direction: column;
  }

  .vc-sidebar {
    width: 100%;
    min-width: 0;
    max-height: 40%;
  }

  .vc-chat-window {
    margin: 0;
    border-radius: 0;
  }

  .vc-user-panel {
    width: 100%;
    max-width: 280px;
  }

  .vc-features {
    flex-wrap: wrap;
    justify-content: center;
  }
}
</style>