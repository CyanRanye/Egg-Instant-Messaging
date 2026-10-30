<template>
  <div class="ai-chat-wrapper">
    <div class="ai-chat-header">
      <div class="ai-chat-logo">
        <h1 class="ai-chat-title">智能对话助手</h1>
      </div>
      <div class="ai-chat-model-selector">
        <template v-if="models.length > 0">
          <select
            class="ai-chat-model-select"
            :value="currentModel"
            :disabled="isStreaming"
            @change="switchModel($event.target.value)"
          >
            <option v-for="model in models" :key="model.key" :value="model.key">
              {{ model.label }}
            </option>
          </select>
        </template>
        <span v-if="modelsLoading" class="ai-chat-model-empty">
          <i class="fas fa-spinner fa-spin"></i> 正在加载模型…
        </span>
        <span v-else-if="models.length === 0" class="ai-chat-model-empty">
          <i class="fas fa-triangle-exclamation"></i> {{ modelsError || '暂无可选模型，请联系管理员在控制台配置' }}
        </span>
      </div>
    </div>

    <div class="ai-chat-container">
      <div class="ai-chat-messages" ref="messagesContainerRef">
        <div class="ai-chat-messages-inner">
          <div
            v-if="!hasConversation"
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

          <template v-for="pair in messagePairs" :key="pair.pairIndex">
            <div v-if="pair.type === 'notice'" class="ai-chat-notice">
              <i class="fas fa-exchange-alt"></i> {{ pair.content }}
              <button
                class="ai-chat-notice-del"
                title="移除此提示"
                @click="deleteMessagePair(pair.pairIndex)"
              >&#10005;</button>
            </div>
            <template v-else>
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
            <div v-if="currentModelLabel" class="ai-chat-model-info">
              使用 {{ currentModelLabel }} 模型思考中...
            </div>
          </div>
        </div>
      </div>

      <div class="ai-chat-input-container">
        <textarea
          v-model="userInput"
          maxlength="2000"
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
          :disabled="!userInput.trim() || !currentModel"
          :title="currentModel ? '发送' : '暂无可选模型'"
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
// 当前模型 key 由后端模型列表决定，加载完成前为空（此状态下禁止发送）
const currentModel = ref('')
const isStreaming = ref(false)
const isTyping = ref(false)
const welcomeVisible = ref(false)
const streamingContent = ref('')
const streamingRawText = ref('')
const streamingFinished = ref(false)
const renderedStreamingContent = ref('')
const streamingTime = ref('')
const currentPairId = ref(-1)

const messagePairs = ref([])
let pairIndex = 0
let abortController = null

/**
 * 可选模型来自后端 /api/ai/models/list（表 ai_model），
 * 与角色配置页共用同一个下拉数据源；控制台新增模型后用户刷新页面即可选到。
 * 该接口返回全部模型（含停用），这里过滤掉停用项——普通用户不该选到已下线的模型。
 */
const models = ref([])
const modelsLoading = ref(true)
const modelsError = ref('')

const currentModelLabel = computed(() => {
  const model = models.value.find(m => m.key === currentModel.value)
  return model ? model.label : ''
})

async function loadModels() {
  modelsLoading.value = true
  modelsError.value = ''
  try {
    // 与流式请求保持一致，这里也用裸 fetch：响应是标准 {code,message,data}，
    // 不经过 api-client 的 unwrapR 拆包，读 data 即可
    const res = await fetch('/api/ai/models/list', { headers: getAuthHeaders() })
    if (!res.ok) {
      modelsError.value = res.status === 401 ? '登录已过期，请重新登录' : '模型列表加载失败'
      return
    }
    const body = await res.json()
    const list = (body && Array.isArray(body.data)) ? body.data : []
    models.value = list
      .filter(item => Number(item.status) === 1)
      .map(item => ({ key: item.key, label: item.label || item.key }))
    // 默认选第一个；已选的模型若被管理员停用，回落到第一个可用项
    if (models.value.length > 0 && !models.value.some(m => m.key === currentModel.value)) {
      currentModel.value = models.value[0].key
    }
  } catch (e) {
    console.error('[AI对话] 加载模型列表失败:', e)
    modelsError.value = '无法连接服务器'
  } finally {
    modelsLoading.value = false
  }
}

// 是否存在真实对话（模型切换提示行不计入），用于控制欢迎语显隐
const hasConversation = computed(() => messagePairs.value.some(p => p.type !== 'notice'))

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
    if (pair.type === 'notice') continue
    // 只携带当前模型下的对话历史，切换前其他模型的上下文不混入
    if (pair.model !== currentModel.value) continue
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
  if (modelKey === currentModel.value) return
  // 生成中的回答先中断，避免残留到切换后的模型上
  if (isStreaming.value) stopStreaming()
  const target = models.value.find(m => m.key === modelKey)
  currentModel.value = modelKey
  // 对话保留，只在流中插入一行切换提示
  messagePairs.value.push({
    pairIndex: pairIndex++,
    type: 'notice',
    content: `已切换到 ${target ? target.label : modelKey}`,
    time: getTimeString()
  })
  scrollToBottom()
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
  // 没有可用模型时不发请求：后端只会返回「无效的模型选择」，不如在这里挡住
  if (!rawMessage || isStreaming.value || !currentModel.value) return

  const timeStr = getTimeString()
  const currentPair = pairIndex++

  messagePairs.value.push({
    pairIndex: currentPair,
    type: 'chat',
    model: currentModel.value,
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
      // SSE 事件以空行分隔；按 \n\n 切块，最后一块可能不完整，留在 buffer 等下一批
      const blocks = buffer.split('\n\n')
      buffer = blocks.pop() || ''

      for (const block of blocks) {
        const line = block.split('\n').find(l => l.startsWith('data:'))
        if (!line) continue
        const raw = line.slice(5).trim()
        if (!raw) continue

        // 后端统一输出 JSON 事件：{t:'d'|'e'|'end', c:'...'}
        let event
        try {
          event = JSON.parse(raw)
        } catch (e) {
          continue
        }

        if (event.t === 'd') {
          fullText += event.c || ''
          streamingRawText.value = fullText
          streamingContent.value = fullText
          scrollToBottom()
        } else if (event.t === 'e') {
          fullText += event.c || '生成失败'
          streamingRawText.value = fullText
          streamingContent.value = fullText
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
  loadModels()
  setTimeout(() => {
    welcomeVisible.value = true
  }, 300)
})
</script>

<style scoped>
.ai-chat-wrapper {
  --ai-bg: #f0f2f5;
  --ai-panel: #ffffff;
  --ai-border: #e8eaed;
  --ai-border-soft: #f1f3f4;
  --ai-text: #1a1a1a;
  --ai-text-2: #5f6368;
  --ai-text-3: #9aa0a6;
  --ai-accent: #1a73e8;
  --ai-accent-hover: #1765cc;
  --ai-accent-soft: #e8f0fe;
  --ai-danger: #d93025;
  --ai-danger-soft: #fce8e6;
  --ai-hover: #f5f6f8;
  --ai-radius: 10px;

  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--ai-bg);
  overflow: hidden;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--ai-text);
}

/* ==================== 顶部栏 ==================== */
.ai-chat-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  padding: 14px 24px;
  background: var(--ai-panel);
  border-bottom: 1px solid var(--ai-border);
  flex-shrink: 0;
}

.ai-chat-logo {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 0;
}

.ai-chat-title {
  font-size: 16px;
  font-weight: 700;
  color: var(--ai-text);
  margin: 0;
  letter-spacing: 0.3px;
  white-space: nowrap;
}

/* 模型切换：下拉框 */
.ai-chat-model-selector {
  display: flex;
  align-items: center;
  gap: 8px;
  background: var(--ai-hover);
  padding: 3px 6px;
  border-radius: 8px;
  flex-shrink: 0;
}

.ai-chat-model-icon {
  font-size: 12px;
  color: var(--ai-text-2);
  padding-left: 4px;
}

.ai-chat-model-select {
  appearance: none;
  -webkit-appearance: none;
  border: none;
  outline: none;
  background: transparent;
  font-family: inherit;
  font-size: 13px;
  font-weight: 500;
  color: var(--ai-text);
  padding: 6px 22px 6px 2px;
  cursor: pointer;
  max-width: 240px;
  /* 自绘箭头，避免不同系统原生下拉样式不一致 */
  background-image: url("data:image/svg+xml;charset=utf-8,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 12 12'%3E%3Cpath fill='%23888' d='M6 8.5 1.8 4.3l.9-.9L6 6.7l3.3-3.3.9.9z'/%3E%3C/svg%3E");
  background-repeat: no-repeat;
  background-position: right 4px center;
  background-size: 12px;
}

.ai-chat-model-select:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

/* 模型列表加载中 / 为空时的占位提示 */
.ai-chat-model-empty {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  font-size: 12.5px;
  color: var(--ai-text-2);
  white-space: nowrap;
}

/* ==================== 消息区 ==================== */
.ai-chat-container {
  display: flex;
  flex-direction: column;
  flex: 1;
  background: var(--ai-panel);
  overflow: hidden;
}

.ai-chat-messages {
  flex: 1;
  overflow-y: auto;
}

.ai-chat-messages-inner {
  width: 100%;
  padding: 24px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  min-height: 100%;
}

/* ==================== 欢迎页 ==================== */
.ai-chat-welcome {
  text-align: center;
  padding: 40px 20px;
  margin: auto 0;
  opacity: 0;
  transform: translateY(12px);
  transition: opacity 0.4s ease, transform 0.4s ease;
}

.ai-chat-welcome-visible {
  opacity: 1;
  transform: translateY(0);
}

.ai-chat-welcome h2 {
  font-size: 20px;
  font-weight: 700;
  margin: 0 0 8px;
  color: var(--ai-text);
}

.ai-chat-welcome p {
  color: var(--ai-text-2);
  max-width: 560px;
  margin: 0 auto;
  font-size: 13px;
  line-height: 1.7;
}

.ai-chat-features {
  display: flex;
  justify-content: center;
  gap: 12px;
  margin-top: 24px;
  flex-wrap: wrap;
}

.ai-chat-feature {
  background: var(--ai-panel);
  padding: 18px;
  border-radius: var(--ai-radius, 10px);
  width: 170px;
  text-align: center;
  border: 1px solid var(--ai-border-soft);
  transition: border-color 0.18s ease;
}

.ai-chat-feature:hover {
  border-color: #dadce0;
}

.ai-chat-feature i {
  font-size: 20px;
  color: var(--ai-accent);
  margin-bottom: 10px;
  display: inline-block;
}

.ai-chat-feature h3 {
  font-size: 13px;
  font-weight: 600;
  margin: 0 0 4px;
  color: var(--ai-text);
}

.ai-chat-feature p {
  font-size: 12px;
  color: var(--ai-text-2);
  margin: 0;
  line-height: 1.6;
}

/* ==================== 模型切换提示行 ==================== */
.ai-chat-notice {
  align-self: center;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 12px;
  border-radius: 12px;
  background: var(--ai-accent-soft);
  color: var(--ai-accent);
  font-size: 12px;
  font-weight: 500;
}

.ai-chat-notice i {
  font-size: 10px;
}

.ai-chat-notice-del {
  border: none;
  background: transparent;
  color: inherit;
  font-size: 10px;
  line-height: 1;
  padding: 0 0 0 2px;
  cursor: pointer;
  opacity: 0;
  transition: opacity 0.18s ease;
}

.ai-chat-notice:hover .ai-chat-notice-del {
  opacity: 0.55;
}

.ai-chat-notice:hover .ai-chat-notice-del:hover {
  opacity: 1;
}

/* ==================== 消息气泡 ==================== */
.ai-chat-message {
  max-width: 78%;
  padding: 12px 16px;
  border-radius: 12px;
  position: relative;
  word-break: break-word;
  font-size: 14px;
  line-height: 1.7;
}

.ai-chat-user-message {
  align-self: flex-end;
  background: var(--ai-accent-soft);
  color: var(--ai-text);
  border-bottom-right-radius: 4px;
}

.ai-chat-user-message:hover .ai-chat-delete-btn {
  display: flex;
}

.ai-chat-bot-message {
  align-self: flex-start;
  background: var(--ai-panel);
  border: 1px solid var(--ai-border);
  color: var(--ai-text);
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
  width: 22px;
  height: 22px;
  border-radius: 50%;
  border: 1px solid var(--ai-border);
  background: var(--ai-panel);
  color: var(--ai-text-3);
  font-size: 11px;
  cursor: pointer;
  display: none;
  align-items: center;
  justify-content: center;
  line-height: 1;
  padding: 0;
  transition: all 0.18s ease;
  z-index: 10;
}

.ai-chat-delete-btn:hover {
  background: var(--ai-danger);
  color: #fff;
  border-color: var(--ai-danger);
}

.ai-chat-message-time {
  display: block;
  font-size: 11px;
  color: var(--ai-text-3);
  margin-top: 4px;
  text-align: right;
}

/* ==================== Markdown 渲染内容 ==================== */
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
  color: var(--ai-text);
}

.ai-chat-streaming-content.rendered :deep(h1) { font-size: 1.25em; }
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
  color: var(--ai-text);
}

.ai-chat-streaming-content.rendered :deep(em) {
  font-style: italic;
  color: var(--ai-text-2);
}

.ai-chat-streaming-content.rendered :deep(code) {
  background: var(--ai-bg);
  padding: 2px 6px;
  border-radius: 4px;
  font-family: 'Consolas', 'Courier New', monospace;
  font-size: 0.88em;
  color: #c5221f;
}

.ai-chat-streaming-content.rendered :deep(hr) {
  border: none;
  border-top: 1px solid var(--ai-border);
  margin: 12px 0;
}

/* ==================== 思考中 ==================== */
.ai-chat-typing-indicator {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 12px 16px;
  background: var(--ai-panel);
  border: 1px solid var(--ai-border);
  border-radius: 12px;
  align-self: flex-start;
}

.ai-chat-typing-indicator span {
  width: 7px;
  height: 7px;
  background: var(--ai-text-3);
  border-radius: 50%;
  display: inline-block;
  animation: aiChatTyping 1.4s infinite ease-in-out;
  flex-shrink: 0;
}

.ai-chat-typing-indicator span:nth-child(1) { animation-delay: 0s; }
.ai-chat-typing-indicator span:nth-child(2) { animation-delay: 0.2s; }
.ai-chat-typing-indicator span:nth-child(3) { animation-delay: 0.4s; }

.ai-chat-model-info {
  font-size: 12px;
  color: var(--ai-text-2);
  margin-left: 4px;
  white-space: nowrap;
}

/* ==================== 输入区 ==================== */
.ai-chat-input-container {
  display: flex;
  padding: 14px 24px;
  background: var(--ai-panel);
  border-top: 1px solid var(--ai-border);
  align-items: flex-end;
  flex-shrink: 0;
  gap: 10px;
}

.ai-chat-input {
  flex: 1;
  min-width: 0;
  padding: 10px 16px;
  border: 1px solid var(--ai-border);
  border-radius: 10px;
  resize: none;
  max-height: 150px;
  outline: none;
  transition: all 0.18s ease;
  font-size: 14px;
  line-height: 1.6;
  background: var(--ai-bg);
  color: var(--ai-text);
  font-family: inherit;
}

.ai-chat-input::placeholder {
  color: var(--ai-text-3);
}

.ai-chat-input:focus {
  border-color: var(--ai-accent);
  box-shadow: 0 0 0 3px var(--ai-accent-soft);
  background: var(--ai-panel);
}

.ai-chat-input:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.ai-chat-send-btn,
.ai-chat-stop-btn {
  width: 44px;
  height: 44px;
  border-radius: 10px;
  border: none;
  color: #fff;
  cursor: pointer;
  transition: background 0.18s ease;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.ai-chat-send-btn {
  background: var(--ai-accent);
}

.ai-chat-send-btn:hover:not(:disabled) {
  background: var(--ai-accent-hover);
}

.ai-chat-send-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.ai-chat-send-btn i {
  font-size: 16px;
}

.ai-chat-stop-btn {
  background: var(--ai-danger);
}

.ai-chat-stop-btn:hover {
  background: #b3261e;
}

.ai-chat-stop-btn i {
  font-size: 14px;
}

@keyframes aiChatTyping {
  0%, 60%, 100% { transform: translateY(0); }
  30% { transform: translateY(-5px); }
}

/* ==================== 滚动条 ==================== */
.ai-chat-messages::-webkit-scrollbar {
  width: 8px;
}

.ai-chat-messages::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.ai-chat-messages::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.ai-chat-messages::-webkit-scrollbar-track {
  background: transparent;
}

/* ==================== 窄屏适配 ==================== */
@media (max-width: 768px) {
  .ai-chat-header {
    flex-direction: column;
    align-items: stretch;
    gap: 10px;
    padding: 12px 16px;
  }

  .ai-chat-model-selector {
    overflow-x: auto;
  }

  .ai-chat-messages-inner {
    padding: 16px;
  }

  .ai-chat-message {
    max-width: 90%;
  }

  .ai-chat-input-container {
    padding: 12px 16px;
  }

  .ai-chat-features {
    gap: 8px;
  }

  .ai-chat-feature {
    width: calc(50% - 8px);
  }
}

@media (max-width: 480px) {
  .ai-chat-feature {
    width: 100%;
  }

  .ai-chat-send-btn,
  .ai-chat-stop-btn {
    width: 42px;
    height: 42px;
  }
}
</style>
