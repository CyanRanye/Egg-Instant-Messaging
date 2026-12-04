<template>
  <div class="chat-container">
    <div class="chat-header">
      <div class="header-title">世界大厅</div>
      <div class="header-status">
        <div class="connection-status">
          <span class="status-indicator" :class="statusClass"></span>
          {{ statusText }}
        </div>
      </div>
    </div>
    <div class="chat-messages" ref="chatMessagesRef">
      <div v-for="msg in messages" :key="msg.id" class="message-wrap">
        <div v-if="msg.ipRegion" class="message-ip-region" :class="msg.type">IP属地：{{ msg.ipRegion }}</div>
        <div class="message" :class="msg.type">
          <div class="message-content">
            <div class="message-text" v-html="msg.content"></div>
          </div>
          <span class="message-time">{{ msg.time }}</span>
        </div>
      </div>
    </div>
    <div class="chat-input">
      <div class="chat-input-controls">
        <input
          type="text"
          v-model="messageText"
          placeholder="欢迎畅所欲言"
          autocomplete="off"
          maxlength="2000"
          @keypress.enter="sendMessage"
        >
        <span class="chat-input-counter">{{ messageText.length }}/2000</span>
        <button class="send-button" @click="sendMessage">发送</button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { kickToLogin } from '@/js/common/desktop-nav.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'
import { attachHeartbeat } from '../../../utils/wsHeartbeat'
import { buildWsUrl } from '../../../js/common/ws-url.js'

const messages = ref([])
const messageText = ref('')
const chatMessagesRef = ref(null)

const statusClass = ref('status-disconnected')
const statusText = ref('连接服务器中...')

let currentUser = ''
let socket = null
let reconnectAttempts = 0
let reconnectTimer = null
const MAX_RECONNECT_ATTEMPTS = 10
const INITIAL_RECONNECT_DELAY = 1000
const MAX_RECONNECT_DELAY = 60000

/** 消息列表上限：长时间停留时只保留最近 200 条，避免内存与 DOM 无限增长 */
const MAX_MESSAGES = 200
/** 每条消息的稳定 id，作为 v-for 的 key（裁剪后仍唯一，不会错位） */
let messageSeq = 0

function getAccessToken() {
    return _getAccessToken()
}

function getUsername() {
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

function scrollToBottom() {
  nextTick(() => {
    if (chatMessagesRef.value) {
      chatMessagesRef.value.scrollTop = chatMessagesRef.value.scrollHeight
    }
  })
}

/**
 * 追加一条消息：分配稳定 id，超出上限时裁掉最旧的若干条，再滚到底。
 * 只裁剪不重建数组，配合 :key="msg.id" 可避免整表重渲染。
 */
function appendMessage(message) {
  messages.value.push({ id: ++messageSeq, ...message })
  const overflow = messages.value.length - MAX_MESSAGES
  if (overflow > 0) {
    messages.value.splice(0, overflow)
  }
  scrollToBottom()
}

// 尝试解析世界频道的 JSON 消息（含 IP 属地），失败返回 null
function parseWorldMessage(raw) {
  try {
    const obj = JSON.parse(raw)
    if (obj && typeof obj === 'object' && obj.type) return obj
  } catch (e) {}
  return null
}

function sanitizeText(text) {
  return window.DOMPurify.sanitize(String(text || ''), {
    FORBID_TAGS: ['style', 'script', 'iframe', 'frame', 'link', 'meta'],
    FORBID_ATTR: ['onerror', 'onload', 'onclick', 'style']
  })
}

function addMessage(rawMessage) {
  const parsed = parseWorldMessage(rawMessage)
  if (parsed) {
    // 忽略服务端下发的控制类消息（如顶号 kick 通知）。
    // 世界频道只展示用户消息（message）与系统消息（system），其他类型一律不渲染为聊天消息。
    if (parsed.type !== 'message' && parsed.type !== 'system') return
    // 新 JSON 格式消息（含 IP 属地）
    const isSystem = parsed.type === 'system'
    const isCurrentUser = !isSystem && parsed.sender === currentUser
    let content = parsed.content || ''
    if (/<script.*?>|<\/script>|javascript:|onerror=|onload=/i.test(content)) {
      content = '请不要XSS攻击，当前脚本已失效'
    }
    content = sanitizeText(content)
    let messageContent
    if (isSystem) {
      messageContent = content
    } else if (isCurrentUser) {
      messageContent = content
    } else {
      // 优先显示昵称；服务端未下发 senderNickname 时回退账户号
      const senderLabel = parsed.senderNickname || parsed.sender
      messageContent = `<strong>${sanitizeText(senderLabel)}:</strong> ${content}`
    }
    appendMessage({
      type: isSystem ? 'system' : (isCurrentUser ? 'sent' : 'received'),
      content: messageContent,
      ipRegion: parsed.ipRegion || '',
      time: parsed.time || new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
    })
    return
  }

  // 纯文本消息
  let isMalicious = false
  let displayMessage = rawMessage

  if (/<script.*?>|<\/script>|javascript:|onerror=|onload=/i.test(rawMessage)) {
    isMalicious = true
    displayMessage = '请不要XSS攻击，当前脚本已失效'
  }

  const cleanMessage = sanitizeText(displayMessage)

  const finalMessage = isMalicious
    ? `${cleanMessage} <span style="color:red;font-style:italic;">（${currentUser}，请不要XSS攻击，当前脚本已失效）</span>`
    : cleanMessage

  const isSystemMessage = rawMessage.startsWith('[系统]')
  const isCurrentUser = !isSystemMessage && rawMessage.startsWith(currentUser + ':')

  const now = new Date()
  const timeString = now.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })

  let messageContent
  if (isSystemMessage) {
    messageContent = finalMessage
  } else if (isCurrentUser) {
    messageContent = finalMessage.replace(new RegExp(`^${currentUser}:\\s*`), '')
  } else {
    const colonIndex = rawMessage.indexOf(':')
    const senderName = colonIndex > -1 ? rawMessage.substring(0, colonIndex) : rawMessage
    messageContent = `<strong>${sanitizeText(senderName)}:</strong> ${finalMessage.replace(/^[^:]+:\s*/, '')}`
  }

  appendMessage({
    type: isSystemMessage ? 'system' : (isCurrentUser ? 'sent' : 'received'),
    content: messageContent,
    time: timeString
  })
}

function connectWebSocket() {
  if (socket) socket.close()

  statusClass.value = 'status-disconnected'
  statusText.value = '正在连接...'

  const token = getAccessToken()
  const publicIp = getCachedPublicIp()
  // batch: 1 声明支持合批帧（服务端据此把一窗里的多条消息合成一帧下发）
  socket = new WebSocket(buildWsUrl(`wss://${window.location.hostname}:8443/wss/chat`, { token, cip: publicIp, batch: 1 }))
  attachHeartbeat(socket)

  socket.onopen = () => {
    reconnectAttempts = 0
    statusClass.value = 'status-connected'
    statusText.value = '已连接至服务器'
  }

  socket.onmessage = (event) => {
    const rawMessage = event.data
    // 合批帧：一帧里装了多条消息，解包后逐条交给原有处理，逻辑与单帧完全一致
    if (rawMessage.indexOf('"type":"frame_batch"') >= 0) {
      try {
        const batch = JSON.parse(rawMessage)
        for (const item of batch.items || []) addMessage(JSON.stringify(item))
        return
      } catch (e) {
        console.warn('解析世界频道合批帧失败，按单帧处理', e)
      }
    }
    addMessage(rawMessage)
  }

  socket.onclose = (event) => {
    statusClass.value = 'status-disconnected'
    if (event.code !== 1000) {
      attemptReconnect()
    } else {
      statusText.value = '连接已关闭'
    }
  }

  socket.onerror = () => {
    statusClass.value = 'status-disconnected'
    statusText.value = '连接错误'
  }
}

function attemptReconnect() {
  if (reconnectAttempts >= MAX_RECONNECT_ATTEMPTS) {
    statusText.value = '无法连接服务器，请刷新页面重试'
    return
  }

  const delay = Math.min(INITIAL_RECONNECT_DELAY * Math.pow(2, reconnectAttempts), MAX_RECONNECT_DELAY)
  reconnectAttempts++
  statusText.value = `连接断开，将在 ${Math.round(delay / 1000)} 秒后尝试重连 (${reconnectAttempts}/${MAX_RECONNECT_ATTEMPTS})...`

  clearTimeout(reconnectTimer)
  reconnectTimer = setTimeout(() => connectWebSocket(), delay)
}

function sendMessage() {
  const rawMessage = messageText.value.trim()
  if (!rawMessage) return

  if (/<script.*?>|<\/script>|javascript:|onerror=|onload=/i.test(rawMessage)) {
    alert('请不要XSS攻击，当前脚本已失效')
    messageText.value = ''
    return
  }

  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(rawMessage)
    messageText.value = ''
  } else {
    alert('连接已断开，正在尝试重新连接...')
    attemptReconnect()
  }
}

onMounted(() => {
  const token = getAccessToken()
  if (!token) {
    kickToLogin()
    return
  }

  currentUser = getUsername()
  connectWebSocket()
})

onUnmounted(() => {
  clearTimeout(reconnectTimer)
  if (socket) {
    socket.close(1000)
  }
})
</script>

<style scoped>
.chat-container {
  --wc-bg: #f0f2f5;
  --wc-panel: #ffffff;
  --wc-border: #e8eaed;
  --wc-border-soft: #f1f3f4;
  --wc-text: #1a1a1a;
  --wc-text-2: #5f6368;
  --wc-text-3: #9aa0a6;
  --wc-accent: #1a73e8;
  --wc-accent-hover: #1765cc;
  --wc-accent-soft: #e8f0fe;
  --wc-danger: #d93025;
  --wc-online: #34a853;
  --wc-hover: #f5f6f8;

  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--wc-bg);
  position: relative;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--wc-text);
}

/* ==================== 顶部栏 ==================== */
.chat-header {
  padding: 12px 20px;
  background: var(--wc-panel);
  border-bottom: 1px solid var(--wc-border);
  color: var(--wc-text);
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-shrink: 0;
}

.header-title {
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.3px;
}

.header-status {
  display: flex;
  align-items: center;
  gap: 12px;
}

.connection-status {
  display: flex;
  align-items: center;
  font-size: 12px;
  font-weight: 400;
  color: var(--wc-text-2);
}

.status-indicator {
  display: inline-block;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  margin-right: 6px;
  background: var(--wc-text-3);
  flex-shrink: 0;
}

.status-connected {
  background: var(--wc-online);
}

.status-disconnected {
  background: var(--wc-danger);
  animation: pulse 1.5s infinite;
}

@keyframes pulse {
  0% { opacity: 0.35; }
  50% { opacity: 1; }
  100% { opacity: 0.35; }
}

/* ==================== 消息区 ==================== */
.chat-messages {
  flex: 1;
  padding: 20px;
  overflow-y: auto;
  background: var(--wc-bg);
  display: flex;
  flex-direction: column;
}

.message-wrap {
  display: flex;
  flex-direction: column;
}

.message-ip-region {
  font-size: 11px;
  color: var(--wc-text-3);
  margin-bottom: 3px;
  padding: 0 4px;
}

.message-ip-region.sent {
  align-self: flex-end;
}

.message-ip-region.received {
  align-self: flex-start;
}

.message {
  margin-bottom: 12px;
  padding: 10px 16px;
  border-radius: 12px;
  word-break: break-word;
  animation: fadeIn 0.22s ease;
  max-width: 78%;
  width: fit-content;
}

.message.sent {
  margin-left: auto;
  background: var(--wc-accent-soft);
  color: var(--wc-text);
  border-bottom-right-radius: 4px;
}

.message.received {
  margin-right: auto;
  background: var(--wc-panel);
  color: var(--wc-text);
  border: 1px solid var(--wc-border);
  border-bottom-left-radius: 4px;
}

.message.system {
  margin: 0 auto 12px;
  background: var(--wc-panel);
  color: var(--wc-text-2);
  text-align: center;
  font-size: 12px;
  padding: 6px 14px;
  border-radius: 12px;
  border: 1px solid var(--wc-border);
  max-width: 70%;
}

.message-time {
  display: block;
  font-size: 11px;
  color: var(--wc-text-3);
  margin-top: 4px;
  text-align: right;
}

.message-content {
  display: flex;
  align-items: flex-start;
}

.message-text {
  flex: 1;
}

@keyframes fadeIn {
  from {
    opacity: 0;
    transform: translateY(6px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

/* ==================== 输入区 ==================== */
.chat-input {
  display: flex;
  flex-direction: column;
  padding: 14px 20px;
  background: var(--wc-panel);
  border-top: 1px solid var(--wc-border);
  gap: 10px;
  flex-shrink: 0;
}

.chat-input-controls {
  display: flex;
  width: 100%;
  gap: 10px;
  align-items: center;
}

/* 字数计数：接近上限时变色提醒，与 8KB 单帧上限配合避免发送失败 */
.chat-input-counter {
  flex: 0 0 auto;
  font-size: 12px;
  color: var(--wc-text-secondary, #8a8f99);
  font-variant-numeric: tabular-nums;
  user-select: none;
}

.chat-input-controls input {
  flex: 1;
  min-width: 0;
  padding: 10px 16px;
  border: 1px solid var(--wc-border);
  border-radius: 8px;
  outline: none;
  font-size: 14px;
  font-family: inherit;
  transition: all 0.18s ease;
  background: var(--wc-bg);
  color: var(--wc-text);
}

.chat-input-controls input::placeholder {
  color: var(--wc-text-3);
}

.chat-input-controls input:focus {
  border-color: var(--wc-accent);
  box-shadow: 0 0 0 3px var(--wc-accent-soft);
  background: var(--wc-panel);
}

.send-button {
  padding: 0 22px;
  background: var(--wc-accent);
  color: #fff;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  font-size: 14px;
  font-weight: 600;
  font-family: inherit;
  transition: background 0.18s ease;
  height: 42px;
  white-space: nowrap;
}

.send-button:hover {
  background: var(--wc-accent-hover);
}

.load-more-btn {
  background: var(--wc-panel);
  color: var(--wc-text-2);
  border: 1px solid var(--wc-border);
  padding: 8px 16px;
  border-radius: 8px;
  cursor: pointer;
  font-size: 13px;
  font-family: inherit;
  width: 100%;
  transition: all 0.18s ease;
}

.load-more-btn:hover {
  background: var(--wc-hover);
  color: var(--wc-text);
}

/* ==================== 弹窗（蒙层限制在本页内） ==================== */
.custom-modal {
  display: none;
  position: absolute;
  inset: 0;
  z-index: 100;
  background: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(3px);
  justify-content: center;
  align-items: center;
}

.custom-modal-content {
  background-color: var(--wc-panel);
  border: 1px solid var(--wc-border);
  padding: 24px;
  border-radius: 12px;
  max-width: 300px;
  width: 90%;
  text-align: center;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.14);
  animation: modalFadeIn 0.2s ease-out;
}

.custom-modal-content p {
  font-size: 13px;
  color: var(--wc-text-2);
}

@keyframes modalFadeIn {
  from {
    opacity: 0;
    transform: translateY(-8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.custom-modal-buttons {
  margin-top: 20px;
  display: flex;
  justify-content: center;
  gap: 10px;
}

.custom-modal-button {
  padding: 8px 22px;
  border-radius: 8px;
  border: none;
  cursor: pointer;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  transition: background 0.18s ease;
}

.custom-modal-button-primary {
  background: var(--wc-accent);
  color: #fff;
}

.custom-modal-button-primary:hover {
  background: var(--wc-accent-hover);
}

/* ==================== 滚动条 ==================== */
.chat-messages::-webkit-scrollbar {
  width: 8px;
}

.chat-messages::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.chat-messages::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.chat-messages::-webkit-scrollbar-track {
  background: transparent;
}

@media (max-width: 768px) {
  .message {
    max-width: 85%;
  }
}
</style>
