<template>
  <div class="ap-token">
    <!-- 顶部栏 -->
    <header class="ap-token-head">
      <button class="ap-token-back" @click="$emit('close')" aria-label="返回">
        <i class="fas fa-arrow-left"></i>
      </button>
      <span class="ap-token-title">令牌授权</span>
    </header>

    <div class="ap-token-scroll">
      <div class="ap-token-card">
        <!-- 8 位动态令牌 -->
        <div class="ap-ticket" :class="{ expired }">
          <span v-for="(ch, i) in ticketChars" :key="i" class="ap-token-char">{{ ch }}</span>
        </div>

        <!-- 倒计时 -->
        <div class="ap-countdown">
          <div class="ap-countdown-bar">
            <div class="ap-countdown-fill" :style="{ width: countdownPercent + '%' }"></div>
          </div>
          <span class="ap-countdown-text" :class="{ danger: countdown > 0 && countdown <= 5 }">
            {{ expired ? '令牌已过期，正在重新生成...' : `令牌将在 ${countdown} 秒后失效` }}
          </span>
        </div>

        <!-- 操作 -->
        <div class="ap-token-actions">
          <button class="ap-token-btn" :disabled="isGenerating" @click="generate">
            <i class="fas fa-sync-alt" :class="{ spinning: isGenerating }"></i>
            {{ isGenerating ? '生成中...' : '重新生成' }}
          </button>
          <button class="ap-token-btn secondary" :disabled="!ticket" @click="copyTicket">
            <i class="fas fa-copy"></i> 复制令牌
          </button>
        </div>

        <div v-if="resultMessage" class="ap-token-result" :class="resultType">
          {{ resultMessage }}
        </div>
      </div>

      <div class="ap-token-warning">
        <i class="fas fa-shield-alt"></i>
        <span>令牌仅 30 秒有效且一次性使用，请勿转发给他人</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { api } from '@/js/common/api-client.js'

defineEmits(['close'])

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
      // 过期自动重新生成，保持令牌始终可用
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
.ap-token {
  /* 渲染在 AppMain 内容区内：绝对定位填充内容区（上方头部、下方导航保留） */
  position: absolute;
  inset: 0;
  bottom: calc(56px + env(safe-area-inset-bottom, 0px));
  z-index: 100;
  display: flex;
  flex-direction: column;
  background: linear-gradient(180deg, #e6f7ff, #f0f8ff);
  overflow: hidden;
}

.ap-token-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 10px 8px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
  box-shadow: 0 1px 4px rgba(15, 23, 42, 0.04);
}
.ap-token-back {
  width: 34px;
  height: 34px;
  border: none;
  background: transparent;
  color: #1f2d3d;
  font-size: 17px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.ap-token-back:active { opacity: 0.6; }
.ap-token-title {
  flex: 1;
  text-align: center;
  font-size: 16px;
  font-weight: 700;
  color: #1f2d3d;
  margin-right: 34px;
}

.ap-token-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
  padding: 20px 16px;
  padding-bottom: 30px;
}

.ap-token-card {
  background: #fff;
  border-radius: 16px;
  padding: 24px 18px 20px;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.08);
  border: 1px solid rgba(0, 123, 255, 0.1);
}

.ap-ticket {
  display: flex;
  justify-content: center;
  gap: 8px;
  padding: 18px 8px;
  background: linear-gradient(135deg, #eff6ff, #e0edff);
  border-radius: 12px;
  border: 1px dashed #93c5fd;
  margin-bottom: 16px;
}
.ap-ticket.expired {
  background: #f8fafc;
  border-color: #e2e8f0;
}

.ap-token-char {
  width: 34px;
  height: 48px;
  background: #fff;
  border-radius: 8px;
  border: 1px solid #dbeafe;
  box-shadow: 0 2px 6px rgba(37, 99, 235, 0.12);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 25px;
  font-weight: 700;
  font-family: 'Consolas', 'Monaco', monospace;
  color: #1d4ed8;
  transition: all 0.2s ease;
}
.ap-ticket.expired .ap-token-char {
  color: #cbd5e1;
  border-color: #e2e8f0;
  box-shadow: none;
}

.ap-countdown { margin-bottom: 18px; }
.ap-countdown-bar {
  height: 6px;
  background: #e2e8f0;
  border-radius: 3px;
  overflow: hidden;
  margin-bottom: 8px;
}
.ap-countdown-fill {
  height: 100%;
  background: linear-gradient(90deg, #3b82f6, #60a5fa);
  border-radius: 3px;
  transition: width 1s linear;
}
.ap-countdown-text {
  display: block;
  text-align: center;
  font-size: 13px;
  color: #64748b;
}
.ap-countdown-text.danger {
  color: #dc2626;
  font-weight: 600;
}

.ap-token-actions {
  display: flex;
  gap: 10px;
}
.ap-token-btn {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 11px 0;
  border: none;
  border-radius: 10px;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
  background: linear-gradient(135deg, #3b82f6, #2563eb);
  color: #fff;
  box-shadow: 0 4px 14px rgba(37, 99, 235, 0.3);
}
.ap-token-btn:active:not(:disabled) { opacity: 0.85; }
.ap-token-btn:disabled { opacity: 0.6; }
.ap-token-btn.secondary {
  background: #fff;
  color: #3b82f6;
  border: 1px solid #bfdbfe;
  box-shadow: none;
}
.spinning { animation: tokenSpin 0.8s linear infinite; }
@keyframes tokenSpin { to { transform: rotate(360deg); } }

.ap-token-result {
  text-align: center;
  margin-top: 14px;
  padding: 8px;
  border-radius: 8px;
  font-size: 13px;
}
.ap-token-result.success { color: #16a34a; background: #f0fdf4; }
.ap-token-result.error { color: #dc2626; background: #fef2f2; }

.ap-token-warning {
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
}
.ap-token-warning i { color: #f59e0b; }
</style>