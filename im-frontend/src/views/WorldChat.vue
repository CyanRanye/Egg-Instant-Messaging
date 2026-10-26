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
      <div v-for="(msg, index) in messages" :key="index" class="message-wrap">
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
      <button class="load-more-btn" @click="loadMoreMessages">加载更多历史消息</button>
      <div class="chat-input-controls">
        <input
          type="text"
          v-model="messageText"
          placeholder="欢迎畅所欲言"
          autocomplete="off"
          @keypress.enter="sendMessage"
        >
        <button class="send-button" @click="sendMessage">发送</button>
      </div>
    </div>

    <div
      class="custom-modal"
      :style="{ display: showNoMoreModal ? 'flex' : 'none' }"
      @click.self="showNoMoreModal = false"
    >
      <div class="custom-modal-content">
        <p>暂时没有更多历史消息了</p>
        <div class="custom-modal-buttons">
          <button class="custom-modal-button custom-modal-button-primary" @click="showNoMoreModal = false">确定</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'

const messages = ref([])
const messageText = ref('')
const showNoMoreModal = ref(false)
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

function getDeviceId() {
  return localStorage.getItem('deviceId') || ''
}

function scrollToBottom() {
  nextTick(() => {
    if (chatMessagesRef.value) {
      chatMessagesRef.value.scrollTop = chatMessagesRef.value.scrollHeight
    }
  })
}

// 尝试解析世界频道新 JSON 消息格式（含 IP 属地），失败返回 null（旧文本格式兼容）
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
      messageContent = `<strong>${sanitizeText(parsed.sender)}:</strong> ${content}`
    }
    messages.value.push({
      type: isSystem ? 'system' : (isCurrentUser ? 'sent' : 'received'),
      content: messageContent,
      ipRegion: parsed.ipRegion || '',
      time: parsed.time || new Date().toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
    })
    scrollToBottom()
    return
  }

  // 旧文本格式兼容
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

  messages.value.push({
    type: isSystemMessage ? 'system' : (isCurrentUser ? 'sent' : 'received'),
    content: messageContent,
    time: timeString
  })
  scrollToBottom()
}

function connectWebSocket() {
  if (socket) socket.close()

  statusClass.value = 'status-disconnected'
  statusText.value = '正在连接...'

  const token = getAccessToken()
  const publicIp = getCachedPublicIp()
  socket = new WebSocket(`wss://${window.location.hostname}:8443/wss/chat?token=${token}${publicIp ? '&cip=' + publicIp : ''}&did=${getDeviceId()}`)

  socket.onopen = () => {
    reconnectAttempts = 0
    statusClass.value = 'status-connected'
    statusText.value = '已连接至服务器'
  }

  socket.onmessage = (event) => {
    const rawMessage = event.data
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

async function loadMoreMessages() {
  try {
    const response = await fetch(`https://${window.location.hostname}:8443/api/chat/history?offset=${messageOffset}&limit=50`, {
      headers: {
        'Authorization': `Bearer ${getAccessToken()}`
      }
    })
    const historyMessages = await response.json()
    if (historyMessages.length > 0) {
      const newMessages = historyMessages.reverse().map(msg => {
        const parsed = parseWorldMessage(msg)
        if (parsed) {
          // 新 JSON 格式历史消息
          const isSystem = parsed.type === 'system'
          const isCurrentUser = !isSystem && parsed.sender === currentUser
          if (isSystem) {
            return { type: 'system', content: sanitizeText(parsed.content), ipRegion: '', time: parsed.time || '' }
          }
          if (isCurrentUser) {
            return { type: 'sent', content: sanitizeText(parsed.content), ipRegion: parsed.ipRegion || '', time: parsed.time || '' }
          }
          return {
            type: 'received',
            content: `<strong>${sanitizeText(parsed.sender)}:</strong> ${sanitizeText(parsed.content)}`,
            ipRegion: parsed.ipRegion || '',
            time: parsed.time || ''
          }
        }

        // 旧文本格式兼容
        const isSystemMessage = msg.startsWith('[系统]')
        const isCurrentUser = msg.startsWith(currentUser + ':')

        let messageContent
        if (isSystemMessage) {
          messageContent = msg
        } else if (isCurrentUser) {
          messageContent = msg.replace(new RegExp(`^${currentUser}:\\s*`), '')
        } else {
          const colonIndex = msg.indexOf(':')
          const senderName = colonIndex > -1 ? msg.substring(0, colonIndex) : msg
          messageContent = `<strong>${sanitizeText(senderName)}:</strong> ${msg.replace(/^[^:]+:\s*/, '')}`
        }

        return {
          type: isSystemMessage ? 'system' : (isCurrentUser ? 'sent' : 'received'),
          content: messageContent,
          time: ''
        }
      })
      messages.value = [...newMessages, ...messages.value]
      messageOffset += historyMessages.length
    } else {
      showNoMoreModal.value = true
    }
  } catch (error) {
    console.error('加载历史消息出错:', error)
    showNoMoreModal.value = true
  }
}

onMounted(() => {
  const token = getAccessToken()
  if (!token) {
    window.location.href = '/login'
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
