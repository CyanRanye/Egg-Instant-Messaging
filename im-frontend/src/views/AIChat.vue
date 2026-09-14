<template>
  <div class="ai-chat-wrapper">
    <div class="ai-chat-header">
      <div class="ai-chat-logo">
        <h1 class="ai-chat-title">智能对话助手</h1>
      </div>
      <div class="ai-chat-model-selector">
        <button
          v-for="model in models"
          :key="model.key"
          class="ai-chat-model-btn"
          :class="{ active: currentModel === model.key }"
          @click="switchModel(model.key)"
        >
          <i :class="model.icon"></i> {{ model.label }}
        </button>
      </div>
    </div>

    <div class="ai-chat-container">
      <div class="ai-chat-messages" ref="messagesContainerRef">
        <div
          v-if="messages.length === 0"
          class="ai-chat-welcome"
          :class="{ 'ai-chat-welcome-visible': welcomeVisible }"
        >
          <h2>欢迎使用智能对话助手</h2>
          <p>选择适合您需求的模型开始对话，优化的响应机制，确保您获得流畅的对话体验</p>

          <div class="ai-chat-features">
            <div class="ai-chat-feature">
              <i class="fas fa-brain"></i>
              <h3>智能对话</h3>
              <p>自然流畅的流式交流体验</p>
            </div>
            <div class="ai-chat-feature">
              <i class="fas fa-exchange-alt"></i>
              <h3>多模型切换</h3>
              <p>根据需求选择不同能力</p>
            </div>
            <div class="ai-chat-feature">
              <i class="fas fa-shield-alt"></i>
              <h3>满血模型</h3>
              <p>由火山方舟提供支持，多模型在线解答</p>
            </div>
          </div>
        </div>

        <template v-for="(pair, pairIdx) in messagePairs" :key="pair.pairIndex">
          <div class="ai-chat-message-group" :data-pair="pair.pairIndex">
            <div class="ai-chat-message ai-chat-user-message">
              <div>{{ pair.userContent }}</div>
              <span class="ai-chat-message-time">{{ pair.time }}</span>
              <button
                class="ai-chat-delete-btn"
                title="删除此对话"
                @click="deleteMessagePair(pair.pairIndex)"
              >&#10005;</button>
            </div>
          </div>
          <div
            v-if="pair.botContent"
            class="ai-chat-message ai-chat-bot-message"
          >
            <div
              class="ai-chat-streaming-content rendered"
              v-html="pair.botContentHtml"
            ></div>
            <span class="ai-chat-message-time">{{ pair.botTime }}</span>
          </div>
        </template>

        <div
          v-if="isStreaming && streamingContent"
          class="ai-chat-message ai-chat-bot-message"
          ref="streamingMessageRef"
        >
          <div
            class="ai-chat-streaming-content"
            :class="{ rendered: streamingFinished }"
            v-html="streamingFinished ? renderedStreamingContent : streamingRawText"
          ></div>
          <span class="ai-chat-message-time">{{ streamingTime }}</span>
        </div>

        <div v-if="isTyping" class="ai-chat-typing-indicator">
          <span></span>
          <span></span>
          <span></span>
          <div class="ai-chat-model-info">使用 {{ currentModelLabel }} 模型思考中...</div>
        </div>
      </div>

      <div class="ai-chat-input-container">
        <textarea
          v-model="userInput"
          class="ai-chat-input"
          placeholder="输入您的问题..."
          rows="1"
          :disabled="isStreaming"
          @keydown="handleKeydown"
          @input="autoResize"
          ref="inputRef"
        ></textarea>
        <button
          class="ai-chat-send-btn"
          v-show="!isStreaming"
          @click="sendMessage"
          :disabled="!userInput.trim()"
        >
          <i class="fas fa-paper-plane"></i>
        </button>
        <button
          class="ai-chat-stop-btn"
          v-show="isStreaming"
          @click="stopStreaming"
          title="停止生成"
        >
          <i class="fas fa-stop"></i>
        </button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, nextTick } from 'vue'
import { getAccessToken } from '@/js/common/token-manager.js'

const messagesContainerRef = ref(null)
const streamingMessageRef = ref(null)
const inputRef = ref(null)

const userInput = ref('')
const currentModel = ref('flash')
const isStreaming = ref(false)
const isTyping = ref(false)
const welcomeVisible = ref(false)
const streamingContent = ref('')
const streamingRawText = ref('')
const streamingFinished = ref(false)
const renderedStreamingContent = ref('')
const streamingTime = ref('')
const currentPairId = ref(-1)

const messages = ref([])
const messagePairs = ref([])
let pairIndex = 0
let abortController = null

const models = [
  { key: 'flash', label: 'DeepSeek V4 Flash', icon: 'fas fa-leaf' },
  { key: 'pro', label: 'DeepSeek V4 Pro', icon: 'fas fa-bolt' },
  { key: 'glm5.2', label: 'GLM5.2', icon: 'fas fa-rocket' }
]

const currentModelLabel = computed(() => {
  const model = models.find(m => m.key === currentModel.value)
  return model ? model.label : ''
})

const getAuthHeaders = () => {
  const accessToken = getAccessToken()
  const headers = {}
  if (accessToken) {
    headers['Authorization'] = `Bearer ${accessToken}`
  }
  return headers
}

const buildConversationHistory = () => {
  const history = []
  for (const pair of messagePairs.value) {
    history.push({ role: 'user', content: pair.userContent })
    if (pair.botContent) {
      history.push({ role: 'assistant', content: pair.botContent })
    }
  }
  return history
}

const getTimeString = () => {
  const now = new Date()
  return now.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
}

const markdownToHtml = (text) => {
  let html = text
  const lines = html.split('\n')
  const result = []
  let inUl = false
  let inOl = false

  for (let i = 0; i < lines.length; i++) {
    const line = lines[i]

    if (line.trim() === '') {
      if (inUl) { result.push('</ul>'); inUl = false }
      if (inOl) { result.push('</ol>'); inOl = false }
      result.push('')
      continue
    }

    let headingMatch = line.match(/^###\s+(.+)/)
    if (headingMatch) {
      if (inUl) { result.push('</ul>'); inUl = false }
      if (inOl) { result.push('</ol>'); inOl = false }
      result.push('<h3>' + headingMatch[1] + '</h3>')
      continue
    }
    headingMatch = line.match(/^##\s+(.+)/)
    if (headingMatch) {
      if (inUl) { result.push('</ul>'); inUl = false }
      if (inOl) { result.push('</ol>'); inOl = false }
      result.push('<h2>' + headingMatch[1] + '</h2>')
      continue
    }
    headingMatch = line.match(/^#\s+(.+)/)
    if (headingMatch) {
      if (inUl) { result.push('</ul>'); inUl = false }
      if (inOl) { result.push('</ol>'); inOl = false }
      result.push('<h1>' + headingMatch[1] + '</h1>')
      continue
    }

    if (line.match(/^[-*_]{3,}\s*$/)) {
      if (inUl) { result.push('</ul>'); inUl = false }
      if (inOl) { result.push('</ol>'); inOl = false }
      result.push('<hr>')
      continue
    }

    const ulMatch = line.match(/^[-*+]\s+(.+)/)
    if (ulMatch) {
      if (inOl) { result.push('</ol>'); inOl = false }
      if (!inUl) { result.push('<ul>'); inUl = true }
      result.push('<li>' + ulMatch[1] + '</li>')
      continue
    }

    const olMatch = line.match(/^\d+[.)]\s+(.+)/)
    if (olMatch) {
      if (inUl) { result.push('</ul>'); inUl = false }
      if (!inOl) { result.push('<ol>'); inOl = true }
      result.push('<li>' + olMatch[1] + '</li>')
      continue
    }

    if (inUl) { result.push('</ul>'); inUl = false }
    if (inOl) { result.push('</ol>'); inOl = false }
    result.push('<p>' + line + '</p>')
  }

  if (inUl) result.push('</ul>')
  if (inOl) result.push('</ol>')

  html = result.join('\n')

  html = html.replace(/\*\*(.+?)\*\*/g, '<strong>$1</strong>')
  html = html.replace(/(?<!\*)\*(?!\*)(.+?)(?<!\*)\*(?!\*)/g, '<em>$1</em>')
  html = html.replace(/`([^`]+)`/g, '<code>$1</code>')

  return html
}

const sanitizeHtml = (html) => {
  if (window.DOMPurify) {
    return window.DOMPurify.sanitize(html)
  }
  return html
}

const scrollToBottom = () => {
  nextTick(() => {
    if (messagesContainerRef.value) {
      messagesContainerRef.value.scrollTop = messagesContainerRef.value.scrollHeight
    }
  })
}

const switchModel = (modelKey) => {
  currentModel.value = modelKey
  messagePairs.value = []
  messages.value = []
  streamingContent.value = ''
  streamingRawText.value = ''
  streamingFinished.value = false
  renderedStreamingContent.value = ''
}

const deleteMessagePair = (pairId) => {
  const idx = messagePairs.value.findIndex(p => p.pairIndex === pairId)
  if (idx === -1) return
  messagePairs.value.splice(idx, 1)
}

const stopStreaming = () => {
  if (abortController) {
    abortController.abort()
  }
}

const sendMessage = async () => {
  const rawMessage = userInput.value.trim()
  if (!rawMessage || isStreaming.value) return

  const timeStr = getTimeString()
  const currentPair = pairIndex++

  messagePairs.value.push({
    pairIndex: currentPair,
    userContent: rawMessage,
    botContent: '',
    botContentHtml: '',
    time: timeStr,
    botTime: ''
  })

  userInput.value = ''
  isStreaming.value = true
  isTyping.value = true
  streamingContent.value = ''
  streamingRawText.value = ''
  streamingFinished.value = false
  renderedStreamingContent.value = ''
  currentPairId.value = currentPair

  scrollToBottom()
  if (inputRef.value) {
    inputRef.value.style.height = 'auto'
  }

  abortController = new AbortController()
  let fullText = ''

  try {
    const conversationHistory = buildConversationHistory()
    const url = `/api/ai/chat/stream?model=${encodeURIComponent(currentModel.value)}`
    const headers = Object.assign(
      { 'Content-Type': 'application/json' },
      getAuthHeaders()
    )
    const body = JSON.stringify({
      message: rawMessage,
      history: conversationHistory
    })

    const response = await fetch(url, {
      method: 'POST',
      headers,
      body,
      signal: abortController.signal
    })

    if (!response.ok) throw new Error('请求失败: ' + response.status)

    isTyping.value = false
    streamingContent.value = ''
    streamingTime.value = getTimeString()

    const reader = response.body.getReader()
    const decoder = new TextDecoder()
    let buffer = ''

    while (true) {
      const { done, value } = await reader.read()
      if (done) break

      buffer += decoder.decode(value, { stream: true })
      const lines = buffer.split('\n')
      buffer = lines.pop() || ''

      for (const line of lines) {
        if (line.startsWith('data: ')) {
          let chunk = line.substring(6).trim()
          if (chunk === '[DONE]' || chunk === '') continue
          if (chunk.startsWith('[ERROR]')) {
            chunk = chunk.substring(7)
            fullText += chunk
            streamingRawText.value = fullText
            streamingContent.value = fullText
            continue
          }
          chunk = chunk.replace(/\\n/g, '\n')
          fullText += chunk
          streamingRawText.value = fullText
          streamingContent.value = fullText
          scrollToBottom()
        }
      }
    }

    if (fullText && streamingContent.value) {
      const htmlContent = markdownToHtml(fullText)
      const sanitized = sanitizeHtml(htmlContent)
      renderedStreamingContent.value = sanitized
      streamingFinished.value = true

      const pair = messagePairs.value.find(p => p.pairIndex === currentPair)
      if (pair) {
        pair.botContent = fullText
        pair.botContentHtml = sanitized
        pair.botTime = streamingTime.value
      }
    }
  } catch (error) {
    isTyping.value = false
    if (error.name === 'AbortError') {
      if (fullText && streamingContent.value) {
        const htmlContent = markdownToHtml(fullText)
        const sanitized = sanitizeHtml(htmlContent)
        renderedStreamingContent.value = sanitized
        streamingFinished.value = true

        const pair = messagePairs.value.find(p => p.pairIndex === currentPair)
        if (pair) {
          pair.botContent = fullText
          pair.botContentHtml = sanitized
          pair.botTime = streamingTime.value
        }
      } else if (!fullText) {
        const idx = messagePairs.value.findIndex(p => p.pairIndex === currentPair)
        if (idx !== -1) {
          messagePairs.value.splice(idx, 1)
        }
      }
    } else {
      alert('请求出错: ' + error.message)
    }
  } finally {
    isStreaming.value = false
    abortController = null
    streamingContent.value = ''
    streamingRawText.value = ''
    streamingFinished.value = false
    renderedStreamingContent.value = ''
    scrollToBottom()
  }
}

const handleKeydown = (e) => {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    sendMessage()
  }
}

const autoResize = () => {
  if (inputRef.value) {
    inputRef.value.style.height = 'auto'
    inputRef.value.style.height = inputRef.value.scrollHeight + 'px'
  }
}

onMounted(() => {
  setTimeout(() => {
    welcomeVisible.value = true
  }, 300)
})
</script>

<style scoped>
.ai-chat-wrapper {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: #f5f7ff;
  overflow: hidden;
}

.ai-chat-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 16px 24px;
  background: #fff;
  border-bottom: 1px solid #e0e0e0;
  flex-shrink: 0;
}

.ai-chat-logo {
  display: flex;
  align-items: center;
  gap: 10px;
}

.ai-chat-title {
  font-size: 22px;
  font-weight: 600;
  color: #1a1a2e;
  margin: 0;
  background: linear-gradient(90deg, #4a6bff, #7b4fff);
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}

.ai-chat-model-selector {
  display: flex;
  gap: 8px;
  background: #fff;
  padding: 6px;
  border-radius: 12px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
}

.ai-chat-model-btn {
  padding: 8px 16px;
  border: none;
  border-radius: 8px;
  background: transparent;
  font-weight: 500;
  font-size: 14px;
  cursor: pointer;
  transition: all 0.3s ease;
  position: relative;
  overflow: hidden;
  color: #333;
}

.ai-chat-model-btn.active {
  background: #4a6bff;
  color: #fff;
}

.ai-chat-model-btn:not(.active):hover {
  background: #f0f2ff;
}

.ai-chat-model-btn::after {
  content: '';
  position: absolute;
  bottom: 0;
  left: 50%;
  transform: translateX(-50%);
  width: 0;
  height: 2px;
  background: #4a6bff;
  transition: width 0.3s ease;
}

.ai-chat-model-btn:not(.active):hover::after {
  width: 60%;
}

.ai-chat-container {
  display: flex;
  flex-direction: column;
  flex: 1;
  background: #fff;
  margin: 16px 24px 24px;
  border-radius: 12px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.08);
  overflow: hidden;
}

.ai-chat-messages {
  flex: 1;
  padding: 20px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 16px;
  background: linear-gradient(180deg, #f9faff 0%, #ffffff 100%);
}

.ai-chat-welcome {
  text-align: center;
  padding: 30px 20px;
  opacity: 0;
  transform: translateY(20px);
  transition: all 0.5s ease;
}

.ai-chat-welcome-visible {
  opacity: 1;
  transform: translateY(0);
}

.ai-chat-welcome h2 {
  font-size: 1.6em;
  margin-bottom: 8px;
  color: #1a1a2e;
}

.ai-chat-welcome p {
  color: #6c757d;
  max-width: 600px;
  margin: 0 auto;
  font-size: 14px;
}

.ai-chat-features {
  display: flex;
  justify-content: center;
  gap: 16px;
  margin-top: 20px;
  flex-wrap: wrap;
}

.ai-chat-feature {
  background: #fff;
  padding: 15px;
  border-radius: 10px;
  width: 160px;
  text-align: center;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
  transition: transform 0.3s ease;
}

.ai-chat-feature:hover {
  transform: translateY(-4px);
}

.ai-chat-feature i {
  font-size: 22px;
  color: #4a6bff;
  margin-bottom: 8px;
  display: inline-block;
}

.ai-chat-feature h3 {
  font-size: 0.95em;
  margin-bottom: 4px;
  color: #333;
}

.ai-chat-feature p {
  font-size: 0.78em;
  color: #6c757d;
  margin: 0;
}

.ai-chat-message {
  max-width: 80%;
  padding: 14px 18px;
  border-radius: 18px;
  position: relative;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
  word-break: break-word;
}

.ai-chat-user-message {
  align-self: flex-end;
  background: #4a6bff;
  color: #fff;
  border-bottom-right-radius: 4px;
}

.ai-chat-user-message:hover .ai-chat-delete-btn {
  display: flex;
}

.ai-chat-bot-message {
  align-self: flex-start;
  background: #fff;
  border: 1px solid #e0e0e0;
  border-bottom-left-radius: 4px;
}

.ai-chat-message-group {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
}

.ai-chat-delete-btn {
  position: absolute;
  top: -8px;
  right: -8px;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  border: 2px solid #e0e0e0;
  background: #fff;
  color: #6c757d;
  font-size: 12px;
  cursor: pointer;
  display: none;
  align-items: center;
  justify-content: center;
  line-height: 1;
  padding: 0;
  transition: all 0.3s ease;
  z-index: 10;
}

.ai-chat-delete-btn:hover {
  background: #dc3545;
  color: #fff;
  border-color: #dc3545;
}

.ai-chat-message-time {
  display: block;
  font-size: 0.72em;
  opacity: 0.8;
  margin-top: 4px;
  text-align: right;
}

.ai-chat-user-message .ai-chat-message-time {
  color: rgba(255, 255, 255, 0.7);
}

.ai-chat-bot-message .ai-chat-message-time {
  color: #6c757d;
}

.ai-chat-streaming-content {
  white-space: pre-wrap;
  word-break: break-word;
}

.ai-chat-streaming-content.rendered {
  white-space: normal;
}

.ai-chat-streaming-content.rendered :deep(h1),
.ai-chat-streaming-content.rendered :deep(h2),
.ai-chat-streaming-content.rendered :deep(h3) {
  margin: 12px 0 6px 0;
  font-weight: 600;
  color: #1a1a2e;
}

.ai-chat-streaming-content.rendered :deep(h1) { font-size: 1.3em; }
.ai-chat-streaming-content.rendered :deep(h2) { font-size: 1.15em; }
.ai-chat-streaming-content.rendered :deep(h3) { font-size: 1.05em; }

.ai-chat-streaming-content.rendered :deep(p) {
  margin: 6px 0;
  line-height: 1.7;
}

.ai-chat-streaming-content.rendered :deep(ul),
.ai-chat-streaming-content.rendered :deep(ol) {
  margin: 6px 0;
  padding-left: 20px;
}

.ai-chat-streaming-content.rendered :deep(li) {
  margin: 3px 0;
  line-height: 1.6;
}

.ai-chat-streaming-content.rendered :deep(strong) {
  font-weight: 600;
  color: #2c3e50;
}

.ai-chat-streaming-content.rendered :deep(em) {
  font-style: italic;
  color: #555;
}

.ai-chat-streaming-content.rendered :deep(code) {
  background: #f0f0f0;
  padding: 2px 6px;
  border-radius: 4px;
  font-family: 'Consolas', 'Courier New', monospace;
  font-size: 0.9em;
  color: #e74c3c;
}

.ai-chat-streaming-content.rendered :deep(hr) {
  border: none;
  border-top: 1px solid #ddd;
  margin: 12px 0;
}

.ai-chat-typing-indicator {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 14px 18px;
  background: #fff;
  border-radius: 18px;
  border: 1px solid #e0e0e0;
  align-self: flex-start;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.04);
  max-width: 250px;
}

.ai-chat-typing-indicator span {
  width: 8px;
  height: 8px;
  background: #6c757d;
  border-radius: 50%;
  display: inline-block;
  animation: aiChatTyping 1.4s infinite ease-in-out;
}

.ai-chat-typing-indicator span:nth-child(1) { animation-delay: 0s; }
.ai-chat-typing-indicator span:nth-child(2) { animation-delay: 0.2s; }
.ai-chat-typing-indicator span:nth-child(3) { animation-delay: 0.4s; }

.ai-chat-model-info {
  font-size: 0.7em;
  color: #6c757d;
  margin-top: 4px;
  white-space: nowrap;
}

.ai-chat-input-container {
  display: flex;
  padding: 14px 20px;
  background: #fff;
  border-top: 1px solid #e0e0e0;
  align-items: flex-end;
  flex-shrink: 0;
}

.ai-chat-input {
  flex: 1;
  padding: 10px 18px;
  border: 1px solid #e0e0e0;
  border-radius: 22px;
  resize: none;
  max-height: 150px;
  outline: none;
  transition: all 0.3s ease;
  font-size: 14px;
  background: #f9f9f9;
  font-family: inherit;
  line-height: 1.5;
}

.ai-chat-input:focus {
  border-color: #6a85ff;
  box-shadow: 0 0 0 3px rgba(74, 107, 255, 0.15);
  background: #fff;
}

.ai-chat-send-btn {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  border: none;
  background: #4a6bff;
  color: #fff;
  margin-left: 10px;
  cursor: pointer;
  transition: all 0.3s ease;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 4px 8px rgba(74, 107, 255, 0.3);
  flex-shrink: 0;
}

.ai-chat-send-btn:hover:not(:disabled) {
  background: #6a85ff;
  transform: translateY(-2px);
}

.ai-chat-send-btn:active:not(:disabled) {
  transform: translateY(0);
}

.ai-chat-send-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.ai-chat-send-btn i {
  font-size: 18px;
}

.ai-chat-stop-btn {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  border: none;
  background: #dc3545;
  color: #fff;
  margin-left: 10px;
  cursor: pointer;
  transition: all 0.3s ease;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 4px 8px rgba(220, 53, 69, 0.3);
  animation: aiChatPulse 1.5s infinite;
  flex-shrink: 0;
}

.ai-chat-stop-btn:hover {
  background: #c82333;
  transform: scale(1.1);
}

.ai-chat-stop-btn i {
  font-size: 16px;
}

@keyframes aiChatTyping {
  0%, 60%, 100% { transform: translateY(0); }
  30% { transform: translateY(-5px); }
}

@keyframes aiChatPulse {
  0%, 100% { box-shadow: 0 4px 8px rgba(220, 53, 69, 0.3); }
  50% { box-shadow: 0 4px 16px rgba(220, 53, 69, 0.6); }
}

@media (max-width: 768px) {
  .ai-chat-header {
    flex-direction: column;
    gap: 12px;
    padding: 12px 16px;
  }

  .ai-chat-container {
    margin: 8px 12px 12px;
  }

  .ai-chat-message {
    max-width: 90%;
  }

  .ai-chat-features {
    gap: 8px;
  }

  .ai-chat-feature {
    width: calc(50% - 8px);
  }
}

@media (max-width: 480px) {
  .ai-chat-model-selector {
    flex-wrap: wrap;
    justify-content: center;
  }

  .ai-chat-feature {
    width: 100%;
  }

  .ai-chat-input {
    padding: 8px 14px;
  }

  .ai-chat-send-btn,
  .ai-chat-stop-btn {
    width: 42px;
    height: 42px;
  }
}
</style>