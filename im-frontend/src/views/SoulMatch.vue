<template>
  <div class="sm-container">
    <!-- 顶部标题区 -->
    <header class="sm-header">
      <h1 class="sm-title">灵魂匹配</h1>
      <p class="sm-desc">与陌生人进行 3 分钟限时匿名聊天，体验纯粹的交流乐趣，遇见意想不到的灵魂</p>
    </header>

    <!-- 空闲态：特性 + 开始匹配 -->
    <section v-show="matchState === 'idle'" class="sm-idle">
      <div class="sm-features">
        <div v-for="(feature, index) in featureList" :key="index" class="sm-feature">
          <div class="sm-feature-icon">{{ feature.icon }}</div>
          <h3 class="sm-feature-title">{{ feature.title }}</h3>
          <p class="sm-feature-desc">{{ feature.desc }}</p>
        </div>
      </div>

      <div class="sm-mode-panel">
        <div class="sm-mode-tabs">
          <button
            class="sm-mode-tab"
            :class="{ active: matchMode === 'random' }"
            @click="matchMode = 'random'"
          >随机匹配</button>
          <button
            class="sm-mode-tab"
            :class="{ active: matchMode === 'region' }"
            :disabled="isOverseas"
            @click="switchToRegionMode"
          >按地区匹配</button>
        </div>
        <p v-if="isOverseas" class="sm-mode-hint sm-mode-hint-warn">
          🌍 海外用户仅支持随机匹配
        </p>
        <div v-else-if="matchMode === 'region'" class="sm-region-picker">
          <select v-model="expectRegion" class="sm-region-select">
            <option value="" disabled>选择想匹配的地区</option>
            <option v-for="p in provinceOptions" :key="p" :value="p">{{ p }}</option>
          </select>
        </div>
      </div>

      <button
        class="sm-match-button"
        @click="startMatch"
        :disabled="matchMode === 'region' && !expectRegion"
      >
        <span class="sm-match-button-text">{{ matchButtonLabel }}</span>
        <span class="sm-match-button-sub">寻找有缘的陌生人</span>
      </button>


    </section>

    <!-- 匹配中：寻找 WIFI 动态 -->
    <section v-show="matchState === 'searching'" class="sm-searching">
      <div class="wifi-search">
        <div class="wifi-radar">
          <span class="wifi-radar-ring r1"></span>
          <span class="wifi-radar-ring r2"></span>
          <span class="wifi-radar-ring r3"></span>
          <span class="wifi-radar-sweep"></span>
          <div class="wifi-icon">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round">
              <path class="wifi-wave w1" d="M5 12.55a11 11 0 0 1 14.08 0" />
              <path class="wifi-wave w2" d="M8.53 16.11a6 6 0 0 1 6.95 0" />
              <circle class="wifi-dot" cx="12" cy="19.5" r="1.4" fill="currentColor" stroke="none" />
            </svg>
          </div>
        </div>
        <h2 class="wifi-title">正在寻找聊天伙伴…</h2>
        <p class="wifi-sub">信号搜索中，已加入匹配队列，请稍候</p>
        <button class="sm-cancel-button" @click="cancelMatch">取消匹配</button>
      </div>
    </section>

    <!-- 聊天态 -->
    <section v-show="matchState === 'chatting'" class="sm-chat">
      <div class="sm-chat-header">
        <div class="sm-chat-timer" :style="timerStyle">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
            <circle cx="12" cy="12" r="10" />
            <polyline points="12 6 12 12 16 14" />
          </svg>
          <span>{{ formattedTime }}</span>
        </div>
        <button class="sm-end-button" @click="endChat">
          <svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
            <line x1="18" y1="6" x2="6" y2="18" />
            <line x1="6" y1="6" x2="18" y2="18" />
          </svg>
          结束聊天
        </button>
      </div>

      <div class="sm-messages" ref="messagesRef">
        <div v-for="(msg, index) in messages" :key="index" class="sm-message" :class="msg.type">
          <div v-if="msg.type === 'received'" class="sm-avatar">Ta</div>
          <div class="sm-bubble">{{ msg.text }}</div>
        </div>
      </div>

      <div class="sm-input-area">
        <input
          type="text"
          class="sm-message-input"
          v-model="messageText"
          placeholder="输入消息..."
          :disabled="!canSend"
          @keypress.enter="sendMessage"
        >
        <button class="sm-send-button" :disabled="!canSend" @click="sendMessage">发送</button>
      </div>
    </section>

    <!-- 提示浮层 -->
    <Teleport to="body">
      <transition name="sm-toast">
        <div v-if="toastVisible" class="sm-toast">{{ toastMessage }}</div>
      </transition>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'
import { attachHeartbeat } from '../utils/wsHeartbeat'

const featureList = [
  { icon: '🔒', title: '完全匿名', desc: '所有聊天内容完全匿名，保护您的隐私安全' },
  { icon: '⏱️', title: '限时交流', desc: '3 分钟限时聊天，让交流更专注高效' },
  { icon: '🎯', title: '随机匹配', desc: '匹配随机的聊天伙伴' },
  { icon: '💬', title: '纯粹交流', desc: '无干扰的纯文字交流，回归沟通本质' }
]

/** 国内省级行政区（简称，含港澳台），与后端 DOMESTIC_REGIONS 保持一致；不在此集合内视为海外 */
const provinceOptions = [
  '北京', '天津', '河北', '山西', '内蒙古', '辽宁', '吉林', '黑龙江',
  '上海', '江苏', '浙江', '安徽', '福建', '江西', '山东', '河南',
  '湖北', '湖南', '广东', '广西', '海南', '重庆', '四川', '贵州',
  '云南', '西藏', '陕西', '甘肃', '青海', '宁夏', '新疆',
  '中国台湾', '中国香港', '中国澳门'
]

let socket = null
let timerInterval = null

const messagesRef = ref(null)
const messageText = ref('')
const matchState = ref('idle') // idle | searching | chatting
const canSend = ref(false)
const timeLeft = ref(180)
const toastVisible = ref(false)
const toastMessage = ref('')
const messages = ref([])
const partnerRegion = ref('')
const matchMode = ref('random') // random | region
const expectRegion = ref('')
const isOverseas = ref(false)

const formattedTime = computed(() => {
  const minutes = Math.floor(timeLeft.value / 60)
  const seconds = timeLeft.value % 60
  return `${minutes}:${String(seconds).padStart(2, '0')}`
})

const matchButtonLabel = computed(() => {
  if (matchMode.value === 'region') {
    return expectRegion.value ? `匹配${expectRegion.value}用户` : '请选择地区'
  }
  return '开始匹配'
})

const timerStyle = computed(() => {
  if (timeLeft.value <= 30) {
    return { color: '#e53935', animation: 'sm-pulse 1s infinite' }
  }
  return { color: '#1e88e5', animation: 'none' }
})

function showToast(message) {
  toastMessage.value = message
  toastVisible.value = true
  setTimeout(() => {
    toastVisible.value = false
  }, 2400)
}

function addMessage(text, type) {
  messages.value.push({ text, type })
  nextTick(() => {
    if (messagesRef.value) {
      messagesRef.value.scrollTop = messagesRef.value.scrollHeight
    }
  })
}

function getAccessToken() {
    return _getAccessToken()
}

function switchToRegionMode() {
  if (isOverseas.value) return
  matchMode.value = 'region'
}

/** 加载自己属地，判断是否海外用户（海外只能随机匹配） */
async function loadMyRegion() {
  try {
    const response = await api.get('/profile')
    if (response && response.ok) {
      const profile = await response.json()
      const region = profile.ipRegion
      if (region && !provinceOptions.includes(region)) {
        isOverseas.value = true
        matchMode.value = 'random'
      }
    }
  } catch (e) {
    // 获取属地失败不影响随机匹配
  }
}

function startMatch() {
  if (matchState.value !== 'idle') return

  const token = getAccessToken()
  const publicIp = getCachedPublicIp()
  const params = []
  if (publicIp) params.push(`cip=${publicIp}`)
  if (matchMode.value === 'region' && expectRegion.value && !isOverseas.value) {
    params.push(`expectRegion=${encodeURIComponent(expectRegion.value)}`)
  }
  const wsUrl = `wss://${window.location.hostname}:8443/wss/anonymous-chat?token=${token}${params.length ? '&' + params.join('&') : ''}`

  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

  socket.onopen = () => {
    matchState.value = 'searching'
  }

  socket.onmessage = (event) => {
    const message = event.data

    if (message === 'MATCHED') {
      handleMatched()
    } else if (message.startsWith('PARTNER_REGION:')) {
      partnerRegion.value = message.substring(15)
    } else if (message === 'PARTNER_DISCONNECTED') {
      handlePartnerDisconnected()
      showToast('对方已退出聊天')
    } else if (message.startsWith('MESSAGE:')) {
      const msgContent = message.substring(8)
      addMessage(msgContent, 'received')
    }
    // 'WAITING' 表示已进入匹配队列，UI 保持 searching 状态即可
  }

  socket.onclose = () => {
    resetUI()
  }
}

function handleMatched() {
  matchState.value = 'chatting'
  canSend.value = true
  messageText.value = ''

  const regionText = partnerRegion.value ? `，对方来自：${partnerRegion.value}` : ''
  addMessage(`已成功匹配${regionText}，现在可以开始聊天了！`, 'status-matched')

  startTimer()
}

function handlePartnerDisconnected() {
  clearInterval(timerInterval)
  canSend.value = false
  addMessage('聊天已结束', 'status-disconnected')

  setTimeout(() => {
    resetChatUI()
    matchState.value = 'idle'
  }, 2500)
}

function startTimer() {
  timeLeft.value = 180
  clearInterval(timerInterval)
  timerInterval = setInterval(() => {
    timeLeft.value--
    if (timeLeft.value <= 0) {
      clearInterval(timerInterval)
      canSend.value = false
      addMessage('聊天时间已结束', 'status-disconnected')

      setTimeout(() => {
        resetChatUI()
        matchState.value = 'idle'
        if (socket) {
          socket.close()
        }
      }, 2500)
    }
  }, 1000)
}

/** 取消匹配：关闭连接即从匹配池移除，由 onclose 统一重置 UI */
function cancelMatch() {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.close()
  }
  showToast('已取消匹配')
}

/** 结束聊天：主动断开，对方会收到 PARTNER_DISCONNECTED */
function endChat() {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.close()
  }
  showToast('聊天已结束')
}

function resetChatUI() {
  canSend.value = false
  messages.value = []
  messageText.value = ''
  partnerRegion.value = ''
}

function resetUI() {
  resetChatUI()
  matchState.value = 'idle'
}

function sendMessage() {
  const text = messageText.value.trim()
  if (text && socket && socket.readyState === WebSocket.OPEN) {
    socket.send(text)
    addMessage(text, 'sent')
    messageText.value = ''
  }
}

onMounted(() => {
  loadMyRegion()
})

onUnmounted(() => {
  clearInterval(timerInterval)
  if (socket) {
    socket.close()
    socket = null
  }
})
</script>

<style scoped>
.sm-container {
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  min-height: 100%;
  width: 100%;
  padding: 36px 24px 48px;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  align-items: center;
  background:
    radial-gradient(1200px 400px at 50% -100px, rgba(30, 136, 229, 0.10), transparent 70%),
    linear-gradient(180deg, #f4f9ff 0%, #ffffff 100%);
  color: #1a2b3c;
}

/* ---------- 头部 ---------- */
.sm-header {
  text-align: center;
  margin-bottom: 40px;
}

.sm-title {
  font-size: 2.4rem;
  font-weight: 700;
  letter-spacing: 2px;
  margin: 0 0 12px;
  background: linear-gradient(135deg, #0d47a1, #1e88e5 60%, #42a5f5);
  -webkit-background-clip: text;
  background-clip: text;
  color: transparent;
}

.sm-desc {
  font-size: 1.02rem;
  color: #6b7f96;
  margin: 0 auto;
  max-width: 620px;
  line-height: 1.8;
}

/* ---------- 空闲态 ---------- */
.sm-idle {
  width: 100%;
  max-width: 960px;
  display: flex;
  flex-direction: column;
  align-items: center;
}

.sm-features {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 18px;
  width: 100%;
  margin-bottom: 44px;
}

.sm-feature {
  background: #ffffff;
  border: 1px solid #e4eefb;
  border-radius: 16px;
  padding: 26px 20px 22px;
  text-align: center;
  transition: transform 0.3s ease, box-shadow 0.3s ease, border-color 0.3s ease;
}

.sm-feature:hover {
  transform: translateY(-6px);
  border-color: #9ec5f0;
  box-shadow: 0 12px 28px rgba(30, 136, 229, 0.12);
}

.sm-feature-icon {
  width: 52px;
  height: 52px;
  line-height: 52px;
  margin: 0 auto 14px;
  font-size: 1.6rem;
  background: #e8f3fe;
  border-radius: 14px;
}

.sm-feature-title {
  font-size: 1.02rem;
  font-weight: 600;
  margin: 0 0 8px;
  color: #1a2b3c;
}

.sm-feature-desc {
  font-size: 0.85rem;
  color: #7a8fa6;
  line-height: 1.6;
  margin: 0;
}

/* 匹配模式选择 */
.sm-mode-panel {
  width: 100%;
  max-width: 420px;
  margin-bottom: 30px;
  text-align: center;
}

.sm-mode-tabs {
  display: flex;
  gap: 6px;
  padding: 5px;
  background: #e8f3fe;
  border-radius: 32px;
}

.sm-mode-tab {
  flex: 1;
  padding: 10px 0;
  border: none;
  border-radius: 28px;
  background: transparent;
  color: #5c7896;
  font-size: 0.95rem;
  font-weight: 500;
  cursor: pointer;
  transition: all 0.3s ease;
}

.sm-mode-tab.active {
  background: #ffffff;
  color: #1e88e5;
  font-weight: 600;
  box-shadow: 0 3px 10px rgba(30, 136, 229, 0.18);
}

.sm-mode-tab:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.sm-region-picker {
  margin-top: 18px;
}

.sm-region-select {
  width: 100%;
  padding: 11px 16px;
  border: 1px solid #d5e6f8;
  border-radius: 12px;
  font-size: 0.95rem;
  color: #1a2b3c;
  background: #ffffff;
  outline: none;
  cursor: pointer;
  transition: border-color 0.3s ease, box-shadow 0.3s ease;
}

.sm-region-select:focus {
  border-color: #1e88e5;
  box-shadow: 0 0 0 3px rgba(30, 136, 229, 0.12);
}

.sm-mode-hint-warn {
  color: #e53935;
  background: #fff5f5;
  border: 1px solid #f5c6c6;
  border-radius: 10px;
  padding: 10px;
  margin-top: 16px;
}

/* 开始匹配按钮 */
.sm-match-button {
  width: 220px;
  padding: 18px 0 16px;
  border: none;
  border-radius: 56px;
  background: linear-gradient(135deg, #1e88e5, #42a5f5);
  color: #ffffff;
  cursor: pointer;
  box-shadow: 0 10px 30px rgba(30, 136, 229, 0.35);
  transition: transform 0.3s ease, box-shadow 0.3s ease, filter 0.3s ease;
  margin-bottom: 36px;
}

.sm-match-button:hover {
  transform: translateY(-3px);
  box-shadow: 0 16px 36px rgba(30, 136, 229, 0.42);
  filter: brightness(1.04);
}

.sm-match-button:active {
  transform: translateY(0);
}

.sm-match-button:disabled {
  opacity: 0.65;
  cursor: not-allowed;
  transform: none;
  box-shadow: none;
}

.sm-match-button-text {
  display: block;
  font-size: 1.18rem;
  font-weight: 600;
  letter-spacing: 4px;
}

.sm-match-button-sub {
  display: block;
  font-size: 0.75rem;
  opacity: 0.82;
  margin-top: 5px;
  letter-spacing: 1px;
}

/* 统计 */
.sm-stats {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 40px;
  width: 100%;
  padding: 24px 0 8px;
}

.sm-stat-item {
  text-align: center;
  min-width: 110px;
}

.sm-stat-number {
  font-size: 2rem;
  font-weight: 700;
  color: #1e88e5;
  margin-bottom: 6px;
  line-height: 1;
}

.sm-stat-number small {
  font-size: 1rem;
  font-weight: 500;
  margin-left: 2px;
}

.sm-stat-label {
  font-size: 0.88rem;
  color: #6b7f96;
}

.sm-stat-divider {
  width: 1px;
  height: 34px;
  background: linear-gradient(180deg, transparent, #cfe3f7, transparent);
}

/* ---------- 匹配中：寻找 WIFI ---------- */
.sm-searching {
  width: 100%;
  max-width: 960px;
  display: flex;
  justify-content: center;
  padding: 30px 0;
}

.wifi-search {
  text-align: center;
  padding: 48px 60px;
  background: #ffffff;
  border: 1px solid #e4eefb;
  border-radius: 24px;
  box-shadow: 0 16px 44px rgba(30, 136, 229, 0.10);
}

.wifi-radar {
  position: relative;
  width: 190px;
  height: 190px;
  margin: 0 auto 26px;
  border-radius: 50%;
  background: radial-gradient(circle, #eaf4fe 0%, #f8fbff 60%, #ffffff 100%);
}

.wifi-radar-ring {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  border: 1.5px solid rgba(30, 136, 229, 0.55);
  animation: wifi-ping 2.4s cubic-bezier(0, 0, 0.2, 1) infinite;
}

.wifi-radar-ring.r2 {
  animation-delay: 0.8s;
}

.wifi-radar-ring.r3 {
  animation-delay: 1.6s;
}

.wifi-radar-sweep {
  position: absolute;
  inset: 6px;
  border-radius: 50%;
  background: conic-gradient(from 0deg, rgba(30, 136, 229, 0.30), transparent 90deg);
  animation: wifi-sweep 2.2s linear infinite;
  pointer-events: none;
}

.wifi-icon {
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  width: 64px;
  height: 64px;
  color: #1e88e5;
  background: #ffffff;
  border-radius: 50%;
  box-shadow: 0 4px 14px rgba(30, 136, 229, 0.22);
  display: flex;
  align-items: center;
  justify-content: center;
}

.wifi-icon svg {
  width: 34px;
  height: 34px;
}

.wifi-wave,
.wifi-dot {
  opacity: 0.15;
}

.wifi-wave.w1 {
  animation: wifi-signal 1.6s ease-in-out infinite;
}

.wifi-wave.w2 {
  animation: wifi-signal 1.6s ease-in-out 0.5s infinite;
}

.wifi-dot {
  animation: wifi-signal 1.6s ease-in-out 1.0s infinite;
}

.wifi-title {
  font-size: 1.3rem;
  font-weight: 600;
  color: #1a2b3c;
  margin: 0 0 8px;
}

.wifi-sub {
  font-size: 0.9rem;
  color: #7a8fa6;
  margin: 0 0 26px;
}

/* 取消匹配 */
.sm-cancel-button {
  padding: 10px 34px;
  border: 1px solid #cfe3f7;
  border-radius: 32px;
  background: #ffffff;
  color: #5c7896;
  font-size: 0.92rem;
  cursor: pointer;
  transition: all 0.3s ease;
}

.sm-cancel-button:hover {
  border-color: #e53935;
  color: #e53935;
  background: #fff5f5;
}

/* ---------- 聊天态 ---------- */
.sm-chat {
  width: 100%;
  max-width: 720px;
  background: #ffffff;
  border: 1px solid #e4eefb;
  border-radius: 20px;
  box-shadow: 0 16px 44px rgba(30, 136, 229, 0.10);
  overflow: hidden;
  animation: sm-fade-in-up 0.4s ease;
}

.sm-chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 20px;
  background: #eef6ff;
  border-bottom: 1px solid #dbe9fa;
}

.sm-chat-timer {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 1.05rem;
  font-weight: 600;
}

.sm-end-button {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 16px;
  border: 1px solid #f3c2c2;
  border-radius: 18px;
  background: #ffffff;
  color: #e53935;
  font-size: 0.85rem;
  cursor: pointer;
  transition: all 0.3s ease;
}

.sm-end-button:hover {
  background: #e53935;
  border-color: #e53935;
  color: #ffffff;
}

.sm-messages {
  height: 430px;
  overflow-y: auto;
  padding: 22px;
  background: #f8fbff;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.sm-messages::-webkit-scrollbar {
  width: 8px;
}

.sm-messages::-webkit-scrollbar-track {
  background: transparent;
}

.sm-messages::-webkit-scrollbar-thumb {
  background: #cfe3f7;
  border-radius: 4px;
}

.sm-message {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  max-width: 78%;
  animation: sm-fade-in-up 0.3s ease;
}

.sm-message.sent {
  align-self: flex-end;
  flex-direction: row-reverse;
}

.sm-message.received .sm-avatar {
  flex-shrink: 0;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: #d6e9fb;
  color: #1e88e5;
  font-size: 0.72rem;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
}

.sm-bubble {
  padding: 11px 16px;
  font-size: 0.95rem;
  line-height: 1.6;
  word-break: break-word;
  border-radius: 14px;
}

.sm-message.received .sm-bubble {
  background: #ffffff;
  border: 1px solid #e4eefb;
  color: #1a2b3c;
  border-bottom-left-radius: 4px;
}

.sm-message.sent .sm-bubble {
  background: linear-gradient(135deg, #1e88e5, #42a5f5);
  color: #ffffff;
  border-bottom-right-radius: 4px;
}

.sm-message.status-matched,
.sm-message.status-disconnected {
  align-self: center;
  max-width: 100%;
}

.sm-message.status-matched .sm-bubble {
  background: #e6f4ea;
  border: 1px solid #b7e0c3;
  color: #2e7d32;
  border-radius: 14px;
}

.sm-message.status-disconnected .sm-bubble {
  background: #fdeeee;
  border: 1px solid #f5c6c6;
  color: #c62828;
  border-radius: 14px;
}

.sm-input-area {
  display: flex;
  gap: 12px;
  padding: 16px 20px;
  background: #ffffff;
  border-top: 1px solid #e4eefb;
}

.sm-message-input {
  flex: 1;
  padding: 12px 18px;
  border: 1px solid #d5e6f8;
  border-radius: 24px;
  font-size: 0.95rem;
  outline: none;
  transition: border-color 0.3s ease, box-shadow 0.3s ease;
  color: #1a2b3c;
  background: #f8fbff;
}

.sm-message-input:focus {
  border-color: #1e88e5;
  background: #ffffff;
  box-shadow: 0 0 0 3px rgba(30, 136, 229, 0.12);
}

.sm-send-button {
  padding: 0 26px;
  border: none;
  border-radius: 24px;
  background: linear-gradient(135deg, #1e88e5, #42a5f5);
  color: #ffffff;
  font-size: 0.95rem;
  cursor: pointer;
  transition: filter 0.3s ease, transform 0.2s ease;
}

.sm-send-button:hover:not(:disabled) {
  filter: brightness(1.06);
  transform: translateY(-1px);
}

.sm-send-button:disabled {
  background: #c3d4e6;
  cursor: not-allowed;
}

/* ---------- Toast ---------- */
.sm-toast {
  position: fixed;
  top: 30px;
  left: 50%;
  transform: translateX(-50%);
  background: #1a2b3c;
  color: #ffffff;
  padding: 12px 28px;
  border-radius: 28px;
  font-size: 0.92rem;
  box-shadow: 0 10px 30px rgba(10, 30, 60, 0.25);
  z-index: 1000;
}

.sm-toast-enter-active {
  animation: sm-slide-in 0.35s ease;
}

.sm-toast-leave-active {
  animation: sm-fade-out 0.35s ease forwards;
}

/* ---------- 关键帧 ---------- */
@keyframes wifi-ping {
  0% {
    transform: scale(0.55);
    opacity: 0.9;
  }
  80%, 100% {
    transform: scale(1.6);
    opacity: 0;
  }
}

@keyframes wifi-sweep {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

@keyframes wifi-signal {
  0%, 15% { opacity: 0.15; }
  45%, 70% { opacity: 1; }
  100% { opacity: 0.15; }
}

@keyframes sm-fade-in-up {
  from { opacity: 0; transform: translateY(14px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes sm-slide-in {
  from { top: -50px; opacity: 0; }
  to { top: 30px; opacity: 1; }
}

@keyframes sm-fade-out {
  to { opacity: 0; }
}

@keyframes sm-pulse {
  0%, 100% { transform: scale(1); }
  50% { transform: scale(1.06); }
}

/* ---------- 响应式 ---------- */
@media (max-width: 860px) {
  .sm-features {
    grid-template-columns: repeat(2, 1fr);
  }

  .sm-stats {
    gap: 20px;
    flex-wrap: wrap;
  }

  .sm-stat-divider {
    display: none;
  }
}

@media (max-width: 560px) {
  .sm-container {
    padding: 24px 14px 36px;
  }

  .sm-title {
    font-size: 1.8rem;
  }

  .sm-features {
    grid-template-columns: 1fr;
  }

  .wifi-search {
    padding: 36px 20px;
  }
}
</style>
