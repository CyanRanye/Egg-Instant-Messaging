<template>
  <div class="chat-container" :style="themeVars">
    <div class="chat-header">
      <div>世界大厅🌍</div>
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
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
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
let messageOffset = 50

const theme = ref('day')

const THEMES = {
  dawn: {
    '--chat-bg': 'linear-gradient(180deg, #fff7ed 0%, #fdf2f8 100%)',
    '--messages-bg': '#fefcf9',
    '--header-bg': 'linear-gradient(135deg, #ed8936, #f6ad55)',
    '--header-shadow': '0 2px 12px rgba(237, 137, 54, 0.25)',
    '--sent-bg': 'linear-gradient(135deg, #fed7aa, #fbd38d)',
    '--sent-color': '#7c2d12',
    '--sent-time-color': '#b45309',
    '--received-bg': '#ffffff',
    '--received-color': '#334155',
    '--received-border': '#e2e8f0',
    '--system-bg': '#fff7ed',
    '--system-color': '#9a3412',
    '--system-border': '#fed7aa',
    '--input-bg': '#ffffff',
    '--input-field-bg': '#f8fafc',
    '--input-field-color': '#334155',
    '--input-field-placeholder': '#94a3b8',
    '--input-field-focus-border': '#ed8936',
    '--input-field-focus-shadow': 'rgba(237, 137, 54, 0.15)',
    '--send-bg': 'linear-gradient(135deg, #ed8936, #f6ad55)',
    '--send-shadow': '0 2px 6px rgba(237, 137, 54, 0.3)',
    '--send-hover-shadow': '0 4px 14px rgba(237, 137, 54, 0.4)',
    '--send-hover-bg': 'linear-gradient(135deg, #d97706, #ed8936)',
    '--load-more-bg': 'linear-gradient(135deg, #ed8936, #f6ad55)',
    '--load-more-hover-bg': 'linear-gradient(135deg, #d97706, #ed8936)',
    '--load-more-shadow': '0 2px 6px rgba(237, 137, 54, 0.2)',
    '--load-more-hover-shadow': '0 4px 12px rgba(237, 137, 54, 0.3)',
    '--time-color': '#94a3b8',
    '--ip-region-color': '#94a3b8',
    '--message-hover-shadow': '0 4px 12px rgba(237, 137, 54, 0.12)',
    '--modal-btn-bg': 'linear-gradient(135deg, #ed8936, #f6ad55)',
    '--modal-btn-hover-bg': 'linear-gradient(135deg, #d97706, #ed8936)',
    '--modal-btn-shadow': '0 2px 6px rgba(237, 137, 54, 0.3)',
  },
  day: {
    '--chat-bg': 'linear-gradient(180deg, #e0f2fe 0%, #f8fafc 100%)',
    '--messages-bg': '#f8fafc',
    '--header-bg': 'linear-gradient(135deg, #1e88e5, #42a5f5)',
    '--header-shadow': '0 2px 12px rgba(30, 136, 229, 0.25)',
    '--sent-bg': 'linear-gradient(135deg, #e3f2fd, #bbdefb)',
    '--sent-color': '#1565c0',
    '--sent-time-color': '#64b5f6',
    '--received-bg': '#ffffff',
    '--received-color': '#334155',
    '--received-border': '#e2e8f0',
    '--system-bg': '#e8f0fe',
    '--system-color': '#1e40af',
    '--system-border': '#d0e0f8',
    '--input-bg': '#ffffff',
    '--input-field-bg': '#f8fafc',
    '--input-field-color': '#334155',
    '--input-field-placeholder': '#94a3b8',
    '--input-field-focus-border': '#42a5f5',
    '--input-field-focus-shadow': 'rgba(66, 165, 245, 0.15)',
    '--send-bg': 'linear-gradient(135deg, #1e88e5, #42a5f5)',
    '--send-shadow': '0 2px 6px rgba(30, 136, 229, 0.3)',
    '--send-hover-shadow': '0 4px 14px rgba(30, 136, 229, 0.4)',
    '--send-hover-bg': 'linear-gradient(135deg, #1976d2, #1e88e5)',
    '--load-more-bg': 'linear-gradient(135deg, #1e88e5, #42a5f5)',
    '--load-more-hover-bg': 'linear-gradient(135deg, #1976d2, #1e88e5)',
    '--load-more-shadow': '0 2px 6px rgba(30, 136, 229, 0.2)',
    '--load-more-hover-shadow': '0 4px 12px rgba(30, 136, 229, 0.3)',
    '--time-color': '#94a3b8',
    '--ip-region-color': '#94a3b8',
    '--message-hover-shadow': '0 4px 12px rgba(30, 136, 229, 0.12)',
    '--modal-btn-bg': 'linear-gradient(135deg, #1e88e5, #42a5f5)',
    '--modal-btn-hover-bg': 'linear-gradient(135deg, #1976d2, #1e88e5)',
    '--modal-btn-shadow': '0 2px 6px rgba(30, 136, 229, 0.3)',
  },
  dusk: {
    '--chat-bg': 'linear-gradient(180deg, #fef3c7 0%, #fed7aa 100%)',
    '--messages-bg': '#fffbf0',
    '--header-bg': 'linear-gradient(135deg, #d97706, #f59e0b)',
    '--header-shadow': '0 2px 12px rgba(217, 119, 6, 0.25)',
    '--sent-bg': 'linear-gradient(135deg, #fbbf24, #f59e0b)',
    '--sent-color': '#78350f',
    '--sent-time-color': '#b45309',
    '--received-bg': '#ffffff',
    '--received-color': '#334155',
    '--received-border': '#e2e8f0',
    '--system-bg': '#fef3c7',
    '--system-color': '#92400e',
    '--system-border': '#fcd34d',
    '--input-bg': '#ffffff',
    '--input-field-bg': '#f8fafc',
    '--input-field-color': '#334155',
    '--input-field-placeholder': '#94a3b8',
    '--input-field-focus-border': '#f59e0b',
    '--input-field-focus-shadow': 'rgba(245, 158, 11, 0.15)',
    '--send-bg': 'linear-gradient(135deg, #d97706, #f59e0b)',
    '--send-shadow': '0 2px 6px rgba(217, 119, 6, 0.3)',
    '--send-hover-shadow': '0 4px 14px rgba(217, 119, 6, 0.4)',
    '--send-hover-bg': 'linear-gradient(135deg, #b45309, #d97706)',
    '--load-more-bg': 'linear-gradient(135deg, #d97706, #f59e0b)',
    '--load-more-hover-bg': 'linear-gradient(135deg, #b45309, #d97706)',
    '--load-more-shadow': '0 2px 6px rgba(217, 119, 6, 0.2)',
    '--load-more-hover-shadow': '0 4px 12px rgba(217, 119, 6, 0.3)',
    '--time-color': '#94a3b8',
    '--ip-region-color': '#94a3b8',
    '--message-hover-shadow': '0 4px 12px rgba(217, 119, 6, 0.12)',
    '--modal-btn-bg': 'linear-gradient(135deg, #d97706, #f59e0b)',
    '--modal-btn-hover-bg': 'linear-gradient(135deg, #b45309, #d97706)',
    '--modal-btn-shadow': '0 2px 6px rgba(217, 119, 6, 0.3)',
  },
  night: {
    '--chat-bg': 'linear-gradient(180deg, #0f172a 0%, #1e1b4b 100%)',
    '--messages-bg': '#1a1a2e',
    '--header-bg': 'linear-gradient(135deg, #312e81, #4338ca)',
    '--header-shadow': '0 2px 12px rgba(67, 56, 202, 0.25)',
    '--sent-bg': 'linear-gradient(135deg, #4338ca, #6366f1)',
    '--sent-color': '#e0e7ff',
    '--sent-time-color': '#a5b4fc',
    '--received-bg': '#2d2d4a',
    '--received-color': '#e2e8f0',
    '--received-border': '#3e3e5c',
    '--system-bg': '#1e1b4b',
    '--system-color': '#c7d2fe',
    '--system-border': '#3730a3',
    '--input-bg': '#1e1e3a',
    '--input-field-bg': '#2d2d4a',
    '--input-field-color': '#e2e8f0',
    '--input-field-placeholder': '#64748b',
    '--input-field-focus-border': '#6366f1',
    '--input-field-focus-shadow': 'rgba(99, 102, 241, 0.15)',
    '--send-bg': 'linear-gradient(135deg, #4338ca, #6366f1)',
    '--send-shadow': '0 2px 6px rgba(99, 102, 241, 0.3)',
    '--send-hover-shadow': '0 4px 14px rgba(99, 102, 241, 0.4)',
    '--send-hover-bg': 'linear-gradient(135deg, #3730a3, #4f46e5)',
    '--load-more-bg': 'linear-gradient(135deg, #4338ca, #6366f1)',
    '--load-more-hover-bg': 'linear-gradient(135deg, #3730a3, #4f46e5)',
    '--load-more-shadow': '0 2px 6px rgba(99, 102, 241, 0.2)',
    '--load-more-hover-shadow': '0 4px 12px rgba(99, 102, 241, 0.3)',
    '--time-color': '#94a3b8',
    '--ip-region-color': '#94a3b8',
    '--message-hover-shadow': '0 4px 12px rgba(99, 102, 241, 0.12)',
    '--modal-btn-bg': 'linear-gradient(135deg, #4338ca, #6366f1)',
    '--modal-btn-hover-bg': 'linear-gradient(135deg, #3730a3, #4f46e5)',
    '--modal-btn-shadow': '0 2px 6px rgba(99, 102, 241, 0.3)',
  },
}

const themeVars = computed(() => THEMES[theme.value])

function updateTheme() {
  const hour = new Date().getHours()
  if (hour >= 6 && hour < 8) {
    theme.value = 'dawn'
  } else if (hour >= 8 && hour < 17) {
    theme.value = 'day'
  } else if (hour >= 17 && hour < 19) {
    theme.value = 'dusk'
  } else {
    theme.value = 'night'
  }
}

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

  updateTheme()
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
  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--chat-bg, #f0f4f8);
  position: relative;
  transition: background 1s ease;
}

.chat-header {
  padding: 16px 20px;
  background: var(--header-bg, linear-gradient(135deg, #1e88e5, #42a5f5));
  color: #fff;
  text-align: center;
  font-size: 18px;
  font-weight: 600;
  box-shadow: var(--header-shadow, 0 2px 12px rgba(30, 136, 229, 0.25));
  z-index: 1;
  position: relative;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-shrink: 0;
}

.header-status {
  display: flex;
  align-items: center;
  gap: 15px;
}

.connection-status,
.filter-status {
  display: flex;
  align-items: center;
  font-size: 13px;
  font-weight: 400;
  opacity: 0.9;
}

.status-indicator {
  display: inline-block;
  width: 10px;
  height: 10px;
  border-radius: 50%;
  margin-right: 8px;
  transition: all 0.3s ease;
}

.status-connected {
  background: #69f0ae;
  box-shadow: 0 0 8px rgba(105, 240, 174, 0.6);
}

.status-disconnected {
  background: #ff5252;
  animation: pulse 1.5s infinite;
}

.status-filter {
  background: #ffc107;
  box-shadow: 0 0 8px rgba(255, 193, 7, 0.5);
}

@keyframes pulse {
  0% { opacity: 0.5; }
  50% { opacity: 1; }
  100% { opacity: 0.5; }
}

.chat-messages {
  flex: 1;
  padding: 20px;
  overflow-y: auto;
  position: relative;
  z-index: 1;
  scroll-behavior: smooth;
  background: var(--messages-bg, #f8fafc);
  display: flex;
  flex-direction: column;
}

.message-wrap {
  display: flex;
  flex-direction: column;
}

.message-ip-region {
  font-size: 11px;
  color: var(--ip-region-color, #94a3b8);
  opacity: 0.85;
  margin-bottom: 2px;
  padding: 0 4px;
}

.message-ip-region.sent {
  align-self: flex-end;
}

.message-ip-region.received {
  align-self: flex-start;
}

.message {
  margin-bottom: 15px;
  padding: 12px 18px;
  border-radius: 20px;
  word-break: break-word;
  position: relative;
  animation: fadeIn 0.4s cubic-bezier(0.18, 0.89, 0.32, 1.28);
  box-shadow: 0 1px 6px rgba(0, 0, 0, 0.06);
  transition: all 0.3s;
  min-width: 80px;
  max-width: 90%;
  width: fit-content;
}

.message:hover {
  transform: translateY(-2px);
  box-shadow: var(--message-hover-shadow, 0 4px 12px rgba(30, 136, 229, 0.12));
}

.message.sent {
  margin-left: auto;
  background: var(--sent-bg, linear-gradient(135deg, #e3f2fd, #bbdefb));
  color: var(--sent-color, #1565c0);
  border-bottom-right-radius: 5px;
  border-bottom-left-radius: 20px;
}

.message.received {
  margin-right: auto;
  background: var(--received-bg, #fff);
  color: var(--received-color, #334155);
  border: 1px solid var(--received-border, #e2e8f0);
  border-bottom-left-radius: 5px;
  border-bottom-right-radius: 20px;
}

.message.system {
  margin-left: auto;
  margin-right: auto;
  background: var(--system-bg, #e8f0fe);
  color: var(--system-color, #1e40af);
  text-align: center;
  font-size: 13px;
  padding: 8px 16px;
  border-radius: 12px;
  border: 1px solid var(--system-border, #d0e0f8);
}

.message-time {
  display: block;
  font-size: 11px;
  color: var(--time-color, #94a3b8);
  margin-top: 4px;
  text-align: right;
  opacity: 0.8;
}

.message.sent .message-time {
  color: var(--sent-time-color, #64b5f6);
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
    transform: translateY(10px) scale(0.95);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

.chat-input {
  display: flex;
  padding: 15px;
  background: var(--input-bg, #fff);
  z-index: 1;
  position: relative;
  box-shadow: 0 -2px 10px rgba(0, 0, 0, 0.05);
  flex-wrap: wrap;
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
  padding: 12px 20px;
  border: 1px solid var(--received-border, #e2e8f0);
  border-radius: 25px;
  outline: none;
  font-size: 15px;
  transition: all 0.3s;
  background: var(--input-field-bg, #f8fafc);
  color: var(--input-field-color, #334155);
}

.chat-input-controls input::placeholder {
  color: var(--input-field-placeholder, #94a3b8);
}

.chat-input-controls input:focus {
  border-color: var(--input-field-focus-border, #42a5f5);
  box-shadow: 0 0 0 3px var(--input-field-focus-shadow, rgba(66, 165, 245, 0.15));
  background: var(--input-bg, #fff);
}

.send-button {
  padding: 0 22px;
  background: var(--send-bg, linear-gradient(135deg, #1e88e5, #42a5f5));
  color: #fff;
  border: none;
  border-radius: 25px;
  cursor: pointer;
  font-size: 15px;
  font-weight: 500;
  transition: all 0.3s;
  height: 44px;
  box-shadow: var(--send-shadow, 0 2px 6px rgba(30, 136, 229, 0.3));
  white-space: nowrap;
}

.send-button:hover {
  transform: translateY(-2px);
  box-shadow: var(--send-hover-shadow, 0 4px 14px rgba(30, 136, 229, 0.4));
  background: var(--send-hover-bg, linear-gradient(135deg, #1976d2, #1e88e5));
}

.send-button:active {
  transform: translateY(0);
  box-shadow: var(--send-shadow, 0 2px 6px rgba(30, 136, 229, 0.3));
}

.load-more-btn {
  background: var(--load-more-bg, linear-gradient(135deg, #1e88e5, #42a5f5));
  color: #fff;
  border: none;
  padding: 8px 16px;
  border-radius: 20px;
  cursor: pointer;
  font-size: 14px;
  transition: all 0.3s;
  width: 100%;
  box-shadow: var(--load-more-shadow, 0 2px 6px rgba(30, 136, 229, 0.2));
}

.load-more-btn:hover {
  background: var(--load-more-hover-bg, linear-gradient(135deg, #1976d2, #1e88e5));
  box-shadow: var(--load-more-hover-shadow, 0 4px 12px rgba(30, 136, 229, 0.3));
}

.custom-modal {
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
}

.custom-modal-content {
  background-color: #fff;
  padding: 24px;
  border-radius: 12px;
  max-width: 300px;
  width: 90%;
  text-align: center;
  box-shadow: 0 8px 30px rgba(0, 0, 0, 0.12);
  animation: modalFadeIn 0.3s ease-out;
}

@keyframes modalFadeIn {
  from {
    opacity: 0;
    transform: translateY(-20px);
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
  padding: 8px 20px;
  border-radius: 20px;
  border: none;
  cursor: pointer;
  font-size: 14px;
  transition: all 0.3s;
}

.custom-modal-button-primary {
  background: var(--modal-btn-bg, linear-gradient(135deg, #1e88e5, #42a5f5));
  color: #fff;
  box-shadow: var(--modal-btn-shadow, 0 2px 6px rgba(30, 136, 229, 0.3));
}

.custom-modal-button:hover {
  opacity: 0.9;
}

.custom-modal-button-primary:hover {
  background: var(--modal-btn-hover-bg, linear-gradient(135deg, #1976d2, #1e88e5));
}

@media (max-width: 768px) {
  .message {
    max-width: 85%;
  }
}
</style>