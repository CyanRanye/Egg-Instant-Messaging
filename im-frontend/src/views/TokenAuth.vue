<template>
  <div class="token-auth-container">

    <div class="token-auth-card">
      <div class="token-ticket" :class="{ expired: expired }">
        <span v-for="(ch, i) in ticketChars" :key="i" class="token-char">{{ ch }}</span>
      </div>

      <div class="token-countdown">
        <div class="countdown-bar" :class="{ danger: countdown > 0 && countdown <= 5 }">
          <div class="countdown-fill" :style="{ width: countdownPercent + '%' }"></div>
        </div>
        <span class="countdown-text" :class="{ danger: countdown > 0 && countdown <= 5 }">
          {{ expired ? '令牌已过期，正在重新生成...' : `令牌将在 ${countdown} 秒后失效` }}
        </span>
      </div>

      <div class="token-actions">
        <button class="token-btn" :disabled="isGenerating" @click="generate">
          <i class="fas fa-sync-alt" :class="{ spinning: isGenerating }"></i>
          {{ isGenerating ? '生成中...' : '重新生成' }}
        </button>
        <button class="token-btn secondary" :disabled="!ticket" @click="copyTicket">
          <i class="fas fa-copy"></i> 复制令牌
        </button>
      </div>

      <div id="tokenResult" :class="resultClass">{{ resultMessage }}</div>
    </div>

    <div class="token-warning">
      <i class="fas fa-shield-alt"></i>
      <span>令牌仅 30 秒有效且一次性使用，请勿转发给他人</span>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { api } from '@/js/common/api-client.js'

const TTL = 30

const ticket = ref('')
const countdown = ref(0)
const isGenerating = ref(false)
const resultMessage = ref('')
const resultType = ref('')
let timer = null

const expired = computed(() => countdown.value <= 0)
const countdownPercent = computed(() => (countdown.value / TTL) * 100)
const ticketChars = computed(() => {
  const t = ticket.value || ''
  return Array.from({ length: 8 }, (_, i) => t[i] || '·')
})
const resultClass = computed(() => {
  if (!resultMessage.value) return ''
  return `${resultType.value} show`
})

function showError(message) {
  resultMessage.value = message
  resultType.value = 'error'
}

function showSuccess(message) {
  resultMessage.value = message
  resultType.value = 'success'
}

function clearMessage() {
  resultMessage.value = ''
  resultType.value = ''
}

function startCountdown() {
  stopCountdown()
  countdown.value = TTL
  timer = setInterval(() => {
    countdown.value--
    if (countdown.value <= 0) {
      stopCountdown()
      // 过期自动重新生成，保持令牌始终可用，避免用户手忙脚乱
      generate()
    }
  }, 1000)
}

function stopCountdown() {
  if (timer) {
    clearInterval(timer)
    timer = null
  }
}

async function generate() {
  if (isGenerating.value) return
  isGenerating.value = true
  clearMessage()
  try {
    const response = await api.post('/tickets/generate', null)
    const data = await response.json()
    if (response.ok && data.ticket) {
      ticket.value = data.ticket
      startCountdown()
      showSuccess('令牌已生成，请在应用登录页输入')
    } else {
      showError(data.message || '生成失败，请确认已登录 EIM')
    }
  } catch (error) {
    showError('网络错误，请稍后重试')
    console.error('[令牌授权] 生成失败:', error)
  } finally {
    isGenerating.value = false
  }
}

async function copyTicket() {
  if (!ticket.value) return
  try {
    await navigator.clipboard.writeText(ticket.value)
    showSuccess('令牌已复制')
  } catch (e) {
    showError('复制失败，请手动抄写')
  }
}

onMounted(() => {
  generate()
})

onUnmounted(() => {
  stopCountdown()
})
</script>

<style scoped>
.token-auth-container {
  --tk-bg: #f0f2f5;
  --tk-panel: #ffffff;
  --tk-border: #e8eaed;
  --tk-border-soft: #f1f3f4;
  --tk-text: #1a1a1a;
  --tk-text-2: #5f6368;
  --tk-text-3: #9aa0a6;
  --tk-accent: #1a73e8;
  --tk-accent-hover: #1765cc;
  --tk-accent-soft: #e8f0fe;
  --tk-danger: #d93025;
  --tk-danger-soft: #fce8e6;
  --tk-ok: #34a853;
  --tk-ok-soft: #e6f4ea;
  --tk-warn: #f9ab00;
  --tk-warn-soft: #fef7e0;
  --tk-hover: #f5f6f8;

  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 32px 20px;
  height: 100%;
  background: var(--tk-bg);
  overflow-x: hidden;
  overflow-y: auto;
  box-sizing: border-box;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--tk-text);
}

/* ==================== 令牌卡片 ==================== */
.token-auth-card {
  width: 100%;
  max-width: 520px;
  background: var(--tk-panel);
  border-radius: 12px;
  padding: 28px 24px 22px;
  border: 1px solid var(--tk-border-soft);
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.06);
  animation: tokenFadeInUp 0.32s ease-out both;
}

.token-ticket {
  display: flex;
  justify-content: center;
  gap: 8px;
  padding: 20px 12px;
  background: var(--tk-bg);
  border-radius: 10px;
  border: 1px dashed var(--tk-border);
  margin-bottom: 18px;
}

.token-ticket.expired {
  background: var(--tk-border-soft);
}

.token-char {
  width: 40px;
  height: 50px;
  background: var(--tk-panel);
  border-radius: 8px;
  border: 1px solid var(--tk-border);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 26px;
  font-weight: 700;
  font-family: 'Consolas', 'Monaco', monospace;
  color: var(--tk-accent);
  transition: color 0.18s ease, border-color 0.18s ease;
}

.token-ticket.expired .token-char {
  color: var(--tk-text-3);
  border-color: var(--tk-border-soft);
}

/* ==================== 倒计时 ==================== */
.token-countdown {
  margin-bottom: 20px;
}

.countdown-bar {
  height: 5px;
  background: var(--tk-border);
  border-radius: 3px;
  overflow: hidden;
  margin-bottom: 10px;
}

.countdown-fill {
  height: 100%;
  background: var(--tk-accent);
  border-radius: 3px;
  transition: width 1s linear;
}

.countdown-bar.danger .countdown-fill {
  background: var(--tk-danger);
}

.token-ticket.expired + .token-countdown .countdown-fill {
  background: var(--tk-danger);
}

.countdown-text {
  display: block;
  text-align: center;
  font-size: 13px;
  color: var(--tk-text-2);
}

.countdown-text.danger {
  color: var(--tk-danger);
  font-weight: 600;
}

/* ==================== 操作按钮 ==================== */
.token-actions {
  display: flex;
  gap: 10px;
}

.token-btn {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 10px 0;
  border: 1px solid transparent;
  border-radius: 8px;
  font-size: 14px;
  font-weight: 600;
  font-family: inherit;
  cursor: pointer;
  background: var(--tk-accent);
  color: #fff;
  transition: background 0.18s ease;
}

.token-btn:hover:not(:disabled) {
  background: var(--tk-accent-hover);
}

.token-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.token-btn.secondary {
  background: var(--tk-panel);
  color: var(--tk-accent);
  border-color: var(--tk-border);
}

.token-btn.secondary:hover:not(:disabled) {
  background: var(--tk-accent-soft);
}

.spinning {
  animation: tokenSpin 0.8s linear infinite;
}

@keyframes tokenSpin {
  to { transform: rotate(360deg); }
}

/* ==================== 结果提示 ==================== */
#tokenResult {
  text-align: center;
  margin-top: 14px;
  padding: 9px 12px;
  border-radius: 8px;
  font-size: 13px;
  opacity: 0;
  transition: opacity 0.24s ease;
}

#tokenResult.show {
  opacity: 1;
}

#tokenResult.success {
  color: #137333;
  background: var(--tk-ok-soft);
  border: 1px solid #ceead6;
}

#tokenResult.error {
  color: var(--tk-danger);
  background: var(--tk-danger-soft);
  border: 1px solid #f6c7c3;
}

/* ==================== 安全提示 ==================== */
.token-warning {
  width: 100%;
  max-width: 520px;
  margin-top: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 13px;
  color: #7a4b00;
  background: var(--tk-warn-soft);
  border: 1px solid #fde8c8;
  border-radius: 10px;
  padding: 10px 14px;
  animation: tokenFadeInUp 0.32s ease-out 0.12s both;
}

.token-warning i {
  color: var(--tk-warn);
  flex-shrink: 0;
}

@keyframes tokenFadeInDown {
  from { opacity: 0; transform: translateY(-8px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes tokenFadeInUp {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}

@media (max-width: 520px) {
  .token-auth-container { padding: 24px 14px; }
  .token-char { width: 34px; height: 44px; font-size: 22px; }
  .token-actions { flex-direction: column; }
}
</style>
