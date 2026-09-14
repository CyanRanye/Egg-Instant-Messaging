<template>
  <div class="token-auth-container">

    <div class="token-auth-card">
      <div class="token-ticket" :class="{ expired: expired }">
        <span v-for="(ch, i) in ticketChars" :key="i" class="token-char">{{ ch }}</span>
      </div>

      <div class="token-countdown">
        <div class="countdown-bar">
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
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  min-height: 100vh;
  background: linear-gradient(135deg, #e6f7ff, #f0f8ff);
  overflow-x: hidden;
  overflow-y: auto;
  box-sizing: border-box;
}

.token-auth-card {
  width: 100%;
  max-width: 560px;
  background: #fff;
  border-radius: 16px;
  padding: 30px 28px 22px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.08);
  border: 1px solid rgba(0, 123, 255, 0.1);
  animation: tokenFadeInUp 0.8s ease-out 0.15s both;
}

.token-ticket {
  display: flex;
  justify-content: center;
  gap: 10px;
  padding: 22px 10px;
  background: linear-gradient(135deg, #eff6ff, #e0edff);
  border-radius: 12px;
  border: 1px dashed #93c5fd;
  margin-bottom: 18px;
}

.token-ticket.expired {
  background: #f8fafc;
  border-color: #e2e8f0;
}

.token-char {
  width: 42px;
  height: 52px;
  background: #fff;
  border-radius: 8px;
  border: 1px solid #dbeafe;
  box-shadow: 0 2px 6px rgba(37, 99, 235, 0.12);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 28px;
  font-weight: 700;
  font-family: 'Consolas', 'Monaco', monospace;
  color: #1d4ed8;
  transition: all 0.2s ease;
}

.token-ticket.expired .token-char {
  color: #cbd5e1;
  border-color: #e2e8f0;
  box-shadow: none;
}

.token-countdown {
  margin-bottom: 20px;
}

.countdown-bar {
  height: 6px;
  background: #e2e8f0;
  border-radius: 3px;
  overflow: hidden;
  margin-bottom: 8px;
}

.countdown-fill {
  height: 100%;
  background: linear-gradient(90deg, #3b82f6, #60a5fa);
  border-radius: 3px;
  transition: width 1s linear;
}

.countdown-text {
  display: block;
  text-align: center;
  font-size: 13px;
  color: #64748b;
}

.countdown-text.danger {
  color: #dc2626;
  font-weight: 600;
}

.token-actions {
  display: flex;
  gap: 12px;
}

.token-btn {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 11px 0;
  border: none;
  border-radius: 10px;
  font-size: 15px;
  font-weight: 600;
  cursor: pointer;
  background: linear-gradient(135deg, #3b82f6, #2563eb);
  color: #fff;
  box-shadow: 0 4px 14px rgba(37, 99, 235, 0.3);
  transition: all 0.25s ease;
}

.token-btn:hover:not(:disabled) {
  transform: translateY(-2px);
  box-shadow: 0 6px 18px rgba(37, 99, 235, 0.4);
}

.token-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.token-btn.secondary {
  background: #fff;
  color: #3b82f6;
  border: 1px solid #bfdbfe;
  box-shadow: none;
}

.token-btn.secondary:hover:not(:disabled) {
  background: #eff6ff;
  border-color: #93c5fd;
}

.spinning {
  animation: tokenSpin 0.8s linear infinite;
}

@keyframes tokenSpin {
  to { transform: rotate(360deg); }
}

#tokenResult {
  text-align: center;
  margin-top: 14px;
  padding: 8px;
  border-radius: 8px;
  font-size: 13px;
  opacity: 0;
  transition: all 0.3s;
}

#tokenResult.show {
  opacity: 1;
}

#tokenResult.success {
  color: #16a34a;
  background: #f0fdf4;
}

#tokenResult.error {
  color: #dc2626;
  background: #fef2f2;
}

.token-warning {
  width: 100%;
  max-width: 560px;
  margin-top: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  font-size: 13px;
  color: #b45309;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 10px;
  padding: 10px 14px;
  animation: tokenFadeInUp 0.8s ease-out 0.4s both;
}

.token-warning i {
  color: #f59e0b;
}

@keyframes tokenFadeInDown {
  from { opacity: 0; transform: translateY(-16px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes tokenFadeInUp {
  from { opacity: 0; transform: translateY(16px); }
  to { opacity: 1; transform: translateY(0); }
}

@media (max-width: 520px) {
  .token-auth-container { padding: 24px 14px; }
  .token-char { width: 34px; height: 46px; font-size: 22px; }
  .token-actions { flex-direction: column; }
}
</style>