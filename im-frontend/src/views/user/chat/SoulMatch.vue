<template>
  <div class="so-page">
    <!-- 页头 -->
    <header class="so-head">
      <div class="so-head-icon">
        <i class="fas fa-user-secret"></i>
      </div>
      <div class="so-head-text">
        <h1 class="so-title">灵魂匹配</h1>
        <p class="so-sub">与陌生人进行 3 分钟限时匿名聊天，遇见意想不到的灵魂</p>
      </div>
    </header>

    <!-- 空闲 / 匹配中：单栏居中工作台 -->
    <div v-if="matchState !== 'chatting'" class="so-body">
      <section class="card so-console">
        <!-- 空闲态 -->
        <div v-show="matchState === 'idle'" class="so-console-inner">
          <div class="so-block">
            <div class="so-block-title">
              <i class="fas fa-sliders icon-blue"></i>
              <span>匹配方式</span>
            </div>
            <div class="so-seg">
              <button
                class="so-seg-btn"
                :class="{ on: matchMode === 'random' }"
                @click="matchMode = 'random'"
              >
                <i class="fas fa-shuffle"></i>
                随机匹配
              </button>
              <button
                class="so-seg-btn"
                :class="{ on: matchMode === 'region' }"
                :disabled="isOverseas"
                @click="switchToRegionMode"
              >
                <i class="fas fa-location-dot"></i>
                按地区
              </button>
            </div>

            <p v-if="isOverseas" class="so-note warn">
              <i class="fas fa-earth-asia"></i>
              检测到海外IP，当前仅支持随机匹配
            </p>
            <div v-else-if="matchMode === 'region'" class="so-field">
              <select v-model="expectRegion" class="so-select">
                <option value="" disabled>选择想匹配的地区</option>
                <option v-for="p in provinceOptions" :key="p" :value="p">{{ p }}</option>
              </select>
            </div>
          </div>

          <div class="so-divider"></div>

          <button
            class="so-primary"
            @click="startMatch"
            :disabled="matchMode === 'region' && !expectRegion"
          >
            <i class="fas fa-wand-magic-sparkles"></i>
            <span>{{ matchButtonLabel }}</span>
          </button>

          <div class="so-meta">
            <span><i class="fas fa-clock"></i>3 分钟限时</span>
            <span><i class="fas fa-mask"></i>无需暴露身份</span>
            <span><i class="fas fa-bolt"></i>快速配对</span>
          </div>
        </div>

        <!-- 匹配中：极简呼吸环 -->
        <div v-show="matchState === 'searching'" class="so-searching">
          <div class="so-ring">
            <span class="so-ring-halo"></span>
            <span class="so-ring-halo two"></span>
            <span class="so-ring-core"><i class="fas fa-satellite-dish"></i></span>
          </div>
          <h3 class="so-search-title">正在寻找聊天伙伴</h3>
          <p class="so-search-sub">
            <i class="fas fa-spinner fa-spin spin-icon"></i>
            {{ searchSubText }}
          </p>
          <br>
          <button class="so-ghost" @click="cancelMatch">
            <i class="fas fa-xmark"></i>
            取消匹配
          </button>
        </div>
      </section>

      <!-- 玩法说明：与控制台同列，铺满栏宽 -->
      <section class="card so-rules-card">
        <div class="so-side-title">玩法说明</div>
        <ul class="so-rules">
          <li v-for="(feature, index) in featureList" :key="index">
            <span class="so-rule-icon"><i :class="feature.icon"></i></span>
            <div class="so-rule-body">
              <b>{{ feature.title }}</b>
              <span>{{ feature.desc }}</span>
            </div>
          </li>
        </ul>
      </section>
    </div>

    <!-- 聊天态：独立会话卡 -->
    <section v-if="matchState === 'chatting'" class="card so-chat">
      <header class="so-chat-head">
        <div class="so-partner">
          <div class="so-partner-avatar">
            <i class="fas fa-user-secret"></i>
          </div>
          <div class="so-partner-meta">
            <div class="so-partner-name">匿名陌生人</div>
            <div class="so-partner-region">
              {{ partnerRegion ? `来自 ${partnerRegion}` : '未知属地' }}
            </div>
          </div>
        </div>

        <div class="so-chat-actions">
          <div class="so-timer" :class="{ urgent: timerUrgent }">
            <svg class="so-timer-ring" viewBox="0 0 36 36">
              <circle class="ring-track" cx="18" cy="18" r="15.5" />
              <circle class="ring-bar" cx="18" cy="18" r="15.5" :style="timerRingStyle" />
            </svg>
            <span class="so-timer-text">{{ formattedTime }}</span>
          </div>
          <button class="so-end" @click="endChat">
            <i class="fas fa-phone-slash"></i>
            结束
          </button>
        </div>
      </header>

      <div class="so-messages" ref="messagesRef">
        <div v-for="(msg, index) in messages" :key="index" class="so-msg-row" :class="msg.type">
          <div v-if="msg.type === 'received'" class="so-msg-avatar">
            <i class="fas fa-user-secret"></i>
          </div>
          <div class="so-bubble">{{ msg.text }}</div>
        </div>
      </div>

      <div class="so-composer">
        <input
          type="text"
          class="so-input"
          v-model="messageText"
          placeholder="说点什么吧…"
          :disabled="!canSend"
          @keypress.enter="sendMessage"
        >
        <button class="so-send" :disabled="!canSend" @click="sendMessage" title="发送">
          <i class="fas fa-paper-plane"></i>
        </button>
      </div>
    </section>

    <!-- 提示浮层 -->
    <Teleport to="body">
      <transition name="so-toast">
        <div v-if="toastVisible" class="so-toast">
          <i class="fas fa-circle-info"></i>
          {{ toastMessage }}
        </div>
      </transition>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'
import { attachHeartbeat } from '../../../utils/wsHeartbeat'
import { buildWsUrl } from '../../../js/common/ws-url.js'

/** 玩法说明条目（emoji 已替换为 Font Awesome 图标） */
const featureList = [
  { icon: 'fas fa-mask', title: '完全匿名', desc: '聊天双方互不可见身份，保护隐私安全' },
  { icon: 'fas fa-clock', title: '限时交流', desc: '3 分钟限时聊天，让交流更专注高效' },
  { icon: 'fas fa-shuffle', title: '随机配对', desc: '随机匹配聊天伙伴，也可按地区筛选' },
  { icon: 'fas fa-comment-dots', title: '纯粹交流', desc: '纯文字交流，回归沟通本身' }
]

/** 国内省级行政区（简称，含港澳台），与后端 DOMESTIC_REGIONS 保持一致；不在此集合内视为海外 */
const provinceOptions = [
  '北京', '天津', '河北', '山西', '内蒙古', '辽宁', '吉林', '黑龙江',
  '上海', '江苏', '浙江', '安徽', '福建', '江西', '山东', '河南',
  '湖北', '湖南', '广东', '广西', '海南', '重庆', '四川', '贵州',
  '云南', '西藏', '陕西', '甘肃', '青海', '宁夏', '新疆',
  '中国台湾', '中国香港', '中国澳门'
]

/** 倒计时圆环周长（r = 15.5） */
const RING_LENGTH = 2 * Math.PI * 15.5

let socket = null
let timerInterval = null
let waitInterval = null
let queuePollInterval = null

/** 排队状态轮询间隔：前端每 6 秒主动查询一次自己的排位 */
const QUEUE_POLL_MS = 6000
/** 排队状态控制帧，需与后端 AnonymousChatHandler 保持一致 */
const QUEUE_STATUS_COMMAND = '__QUEUE_STATUS__'

const messagesRef = ref(null)
const messageText = ref('')
const matchState = ref('idle') // idle | searching | chatting
const canSend = ref(false)
const timeLeft = ref(180)
const waitSeconds = ref(0)
const toastVisible = ref(false)
const toastMessage = ref('')
const messages = ref([])
const partnerRegion = ref('')
const matchMode = ref('random') // random | region
const expectRegion = ref('')
const isOverseas = ref(false)
/** null 表示已在匹配池中；数字表示排队中前方还有多少人 */
const queueAhead = ref(null)

const formattedTime = computed(() => {
  const minutes = Math.floor(timeLeft.value / 60)
  const seconds = timeLeft.value % 60
  return `${minutes}:${String(seconds).padStart(2, '0')}`
})

/** 剩余 30 秒进入紧张态 */
const timerUrgent = computed(() => timeLeft.value <= 30)

const timerRingStyle = computed(() => {
  const ratio = Math.max(0, Math.min(1, timeLeft.value / 180))
  return {
    strokeDasharray: `${RING_LENGTH}`,
    strokeDashoffset: `${RING_LENGTH * (1 - ratio)}`
  }
})

const waitText = computed(() => {
  const seconds = waitSeconds.value
  if (seconds < 60) return `${seconds} 秒`
  return `${Math.floor(seconds / 60)} 分 ${seconds % 60} 秒`
})

/** 匹配中的状态提示：排队时展示前方人数，进入匹配池后展示匹配中 */
const searchSubText = computed(() => {
  if (queueAhead.value !== null) {
    return `前方还有 ${queueAhead.value} 人正在排队 · 已等待 ${waitText.value}`
  }
  return `已进入匹配池 · 已等待 ${waitText.value}`
})

const matchButtonLabel = computed(() => {
  if (matchMode.value === 'region') {
    return expectRegion.value ? `匹配${expectRegion.value}用户` : '请选择地区'
  }
  return '开始匹配'
})

function startWaitTimer() {
  waitSeconds.value = 0
  clearInterval(waitInterval)
  waitInterval = setInterval(() => {
    waitSeconds.value++
  }, 1000)
}

function stopWaitTimer() {
  clearInterval(waitInterval)
  waitInterval = null
  waitSeconds.value = 0
}

/** 每 6 秒查询一次排队排位；匹配成功后停止 */
function startQueuePoll() {
  stopQueuePoll()
  queuePollInterval = setInterval(() => {
    if (socket && socket.readyState === WebSocket.OPEN && matchState.value === 'searching') {
      socket.send(QUEUE_STATUS_COMMAND)
    }
  }, QUEUE_POLL_MS)
}

function stopQueuePoll() {
  clearInterval(queuePollInterval)
  queuePollInterval = null
}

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
  const extraParams = {}
  if (publicIp) extraParams.cip = publicIp
  if (matchMode.value === 'region' && expectRegion.value && !isOverseas.value) {
    extraParams.expectRegion = encodeURIComponent(expectRegion.value)
  }
  const wsUrl = buildWsUrl(`wss://${window.location.hostname}:8443/wss/anonymous-chat`, { token, ...extraParams })

  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

  socket.onopen = () => {
    matchState.value = 'searching'
    queueAhead.value = null
    startWaitTimer()
    startQueuePoll()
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
    } else if (message.startsWith('QUEUE_POSITION:')) {
      queueAhead.value = Number(message.substring(15)) || 0
    } else if (message === 'POOL_ENTERED') {
      queueAhead.value = null
    } else if (message === 'QUEUE_FULL') {
      showToast('当前匹配玩法过于火爆，请稍后尝试匹配')
      stopQueuePoll()
    } else if (message === 'MATCH_TIMEOUT') {
      showToast('匹配超时，请重新匹配')
      stopQueuePoll()
    }
    // 'WAITING' 属于历史协议，仅保留兼容，不参与新流程
  }

  socket.onclose = () => {
    stopQueuePoll()
    resetUI()
  }
}

function handleMatched() {
  // 轮询恢复 / 重复下发时保持幂等，避免重置聊天界面
  if (matchState.value === 'chatting') return
  matchState.value = 'chatting'
  canSend.value = true
  messageText.value = ''
  queueAhead.value = null
  stopWaitTimer()
  stopQueuePoll()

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
    if (socket) {
      socket.close()
      socket = null
    }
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
  queueAhead.value = null
  stopWaitTimer()
  stopQueuePoll()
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
  clearInterval(waitInterval)
  stopQueuePoll()
  if (socket) {
    socket.close()
    socket = null
  }
})
</script>

<style scoped>
.so-page {
  --accent: #2f6bff;
  --accent-dark: #2557d6;
  --accent-soft: #f0f5ff;
  --text: #1f2430;
  --text-2: #8a91a0;
  --text-3: #aeb4c0;
  --hover: #f4f5f8;
  --line: #edeff3;

  width: 100%;
  /* MainLayout 的 .content 是 flex 纵向容器且 overflow:hidden，
     这里用 flex:1 + min-height:0 才能在其中独立滚动 */
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  box-sizing: border-box;
  padding: 20px 22px 28px;
  color: var(--text);
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Microsoft YaHei', 'Segoe UI', sans-serif;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.so-page::-webkit-scrollbar {
  width: 0;
  height: 0;
  display: none;
}

.card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 14px;
}

/* ---------- 页头 ---------- */
.so-head {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
  max-width: 720px;
  margin: 0 auto 16px;
  box-sizing: border-box;
}

.so-head-icon {
  flex: 0 0 40px;
  width: 40px;
  height: 40px;
  border-radius: 11px;
  background: var(--accent-soft);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 17px;
}

.so-head-text {
  min-width: 0;
  flex: 1;
}

.so-title {
  margin: 0;
  font-size: 18px;
  font-weight: 600;
  letter-spacing: 0.2px;
  color: var(--text);
}

.so-sub {
  margin: 3px 0 0;
  font-size: 12.5px;
  color: var(--text-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.so-pill {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 999px;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 12px;
  font-weight: 500;
}

/* ---------- 单栏居中布局 ---------- */
.so-body {
  width: 100%;
  max-width: 720px;
  margin: 0 auto;
  box-sizing: border-box;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

/* ---------- 左：控制台 ---------- */
.so-console {
  padding: 24px 26px 22px;
}

.so-block-title {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
  margin-bottom: 12px;
}

.so-block-title .icon-blue {
  color: var(--accent);
  font-size: 12px;
}

.so-seg {
  display: flex;
  gap: 4px;
  padding: 4px;
  background: var(--hover);
  border-radius: 11px;
}

.so-seg-btn {
  flex: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  padding: 9px 0;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--text-2);
  font-size: 13px;
  font-weight: 500;
  font-family: inherit;
  cursor: pointer;
  transition: background 0.2s ease, color 0.2s ease, box-shadow 0.2s ease;
}

.so-seg-btn:hover:not(:disabled) {
  color: var(--text);
}

.so-seg-btn.on {
  background: #fff;
  color: var(--accent);
  font-weight: 600;
  box-shadow: 0 1px 3px rgba(16, 24, 40, 0.08);
}

.so-seg-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.so-field {
  margin-top: 12px;
}

.so-select {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fff;
  color: var(--text);
  font-size: 13px;
  font-family: inherit;
  outline: none;
  cursor: pointer;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}

.so-select:focus {
  border-color: var(--accent);
  box-shadow: 0 0 0 3px rgba(47, 107, 255, 0.12);
}

.so-note {
  display: flex;
  align-items: center;
  gap: 7px;
  margin: 12px 0 0;
  padding: 9px 12px;
  border-radius: 10px;
  font-size: 12.5px;
  line-height: 1.5;
}

.so-note.warn {
  background: #fff8f6;
  border: 1px solid #ffd9cf;
  color: #d64533;
}

.so-divider {
  height: 1px;
  background: var(--line);
  margin: 20px 0;
}

.so-primary {
  width: 100%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 9px;
  padding: 14px 0;
  border: none;
  border-radius: 11px;
  background: var(--accent);
  color: #fff;
  font-size: 14.5px;
  font-weight: 600;
  font-family: inherit;
  letter-spacing: 0.6px;
  cursor: pointer;
  box-shadow: 0 6px 16px rgba(47, 107, 255, 0.22);
  transition: background 0.2s ease, transform 0.18s ease, box-shadow 0.2s ease;
}

.so-primary:hover:not(:disabled) {
  background: var(--accent-dark);
  transform: translateY(-1px);
  box-shadow: 0 10px 22px rgba(47, 107, 255, 0.28);
}

.so-primary:active:not(:disabled) {
  transform: translateY(0);
}

.so-primary:disabled {
  background: #c9d3ea;
  box-shadow: none;
  cursor: not-allowed;
}

.so-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 18px;
  margin-top: 14px;
}

.so-meta span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--text-3);
}

.so-meta i,
.so-meta em {
  font-size: 11px;
  opacity: 0.9;
}

/* ---------- 匹配中 ---------- */
.so-searching {
  padding: 26px 0 14px;
  text-align: center;
}

.so-ring {
  position: relative;
  width: 104px;
  height: 104px;
  margin: 0 auto 20px;
}

.so-ring-halo {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  border: 1.5px solid var(--accent);
  opacity: 0;
  animation: so-breathe 2.8s cubic-bezier(0.4, 0, 0.2, 1) infinite;
}

.so-ring-halo.two {
  animation-delay: 1.2s;
}

.so-ring-core {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 30px;
  animation: so-pulse-core 2.8s ease-in-out infinite;
}

.so-search-title {
  margin: 0 0 6px;
  font-size: 16px;
  font-weight: 600;
  color: var(--text);
}

.so-search-sub {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  margin: 0 0 22px;
  font-size: 12.5px;
  color: var(--text-2);
}

.spin-icon {
  font-size: 11px;
  color: var(--accent);
}

.so-ghost {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 9px 22px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: #fff;
  color: var(--text-2);
  font-size: 13px;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.2s ease;
}

.so-ghost:hover {
  border-color: #ffc9bd;
  background: #fff8f6;
  color: #d64533;
}

/* ---------- 玩法说明 ---------- */
.so-rules-card {
  padding: 16px 18px 18px;
}

.so-side-title {
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
  margin-bottom: 14px;
}

.so-rules {
  list-style: none;
  margin: 0;
  padding: 0;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px 22px;
}

.so-rules li {
  display: flex;
  gap: 11px;
}

.so-rule-icon {
  flex: 0 0 30px;
  width: 30px;
  height: 30px;
  border-radius: 9px;
  background: var(--accent-soft);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
}

.so-rule-body {
  min-width: 0;
}

.so-rule-body b {
  display: block;
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
  margin-bottom: 3px;
}

.so-rule-body span {
  display: block;
  font-size: 12px;
  line-height: 1.6;
  color: var(--text-2);
}

/* ---------- 聊天态 ---------- */
.so-chat {
  display: flex;
  flex-direction: column;
  width: 100%;
  max-width: 720px;
  margin: 0 auto;
  height: calc(100% - 56px);
  min-height: 520px;
  overflow: hidden;
  animation: so-fade-up 0.32s cubic-bezier(0.22, 1, 0.36, 1);
}

.so-chat-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 13px 18px;
  border-bottom: 1px solid var(--line);
}

.so-partner {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.so-partner-avatar {
  flex: 0 0 38px;
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: var(--accent-soft);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
}

.so-partner-meta {
  min-width: 0;
}

.so-partner-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--text);
}

.so-partner-region {
  margin-top: 2px;
  font-size: 12px;
  color: var(--text-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.so-chat-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.so-timer {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 5px 12px 5px 6px;
  border-radius: 999px;
  background: var(--hover);
  color: var(--accent);
}

.so-timer.urgent {
  background: #fff1ef;
  color: #d64533;
  animation: so-pulse 1.4s ease-in-out infinite;
}

.so-timer-ring {
  width: 22px;
  height: 22px;
  transform: rotate(-90deg);
}

.so-timer-ring circle {
  fill: none;
  stroke-width: 2.6;
}

.ring-track {
  stroke: rgba(47, 107, 255, 0.14);
}

.ring-bar {
  stroke: currentColor;
  stroke-linecap: round;
  transition: stroke-dashoffset 0.95s linear;
}

.so-timer-text {
  font-size: 13px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.so-end {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 8px 14px;
  border: 1px solid var(--line);
  border-radius: 9px;
  background: #fff;
  color: var(--text-2);
  font-size: 12.5px;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.2s ease;
}

.so-end:hover {
  border-color: #ffc9bd;
  background: #fff8f6;
  color: #d64533;
}

.so-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 20px 22px;
  background: #fbfcfd;
  display: flex;
  flex-direction: column;
  gap: 12px;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.so-messages::-webkit-scrollbar {
  width: 0;
  display: none;
}

.so-msg-row {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  max-width: 76%;
  animation: so-fade-up 0.26s ease;
}

.so-msg-row.sent {
  align-self: flex-end;
  flex-direction: row-reverse;
}

.so-msg-avatar {
  flex: 0 0 30px;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.so-bubble {
  padding: 10px 14px;
  font-size: 13.5px;
  line-height: 1.65;
  word-break: break-word;
  border-radius: 13px;
}

.so-msg-row.received .so-bubble {
  background: #fff;
  border: 1px solid var(--line);
  color: var(--text);
  border-bottom-left-radius: 4px;
}

.so-msg-row.sent .so-bubble {
  background: var(--accent);
  color: #fff;
  border-bottom-right-radius: 4px;
}

.so-msg-row.status-matched,
.so-msg-row.status-disconnected {
  align-self: center;
  max-width: 100%;
}

.so-msg-row.status-matched .so-bubble {
  background: var(--accent-soft);
  border: 1px solid #d9e6fd;
  color: var(--accent);
  font-size: 12.5px;
  border-radius: 999px;
}

.so-msg-row.status-disconnected .so-bubble {
  background: var(--hover);
  border: 1px solid var(--line);
  color: var(--text-2);
  font-size: 12.5px;
  border-radius: 999px;
}

.so-composer {
  flex: 0 0 auto;
  display: flex;
  gap: 10px;
  padding: 14px 18px;
  border-top: 1px solid var(--line);
  background: #fff;
}

.so-input {
  flex: 1;
  min-width: 0;
  padding: 11px 16px;
  border: 1px solid var(--line);
  border-radius: 10px;
  background: var(--hover);
  color: var(--text);
  font-size: 13.5px;
  font-family: inherit;
  outline: none;
  transition: border-color 0.2s ease, background 0.2s ease, box-shadow 0.2s ease;
}

.so-input::placeholder {
  color: var(--text-3);
}

.so-input:focus {
  background: #fff;
  border-color: var(--accent);
  box-shadow: 0 0 0 3px rgba(47, 107, 255, 0.12);
}

.so-input:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.so-send {
  flex: 0 0 44px;
  width: 44px;
  height: 40px;
  border: none;
  border-radius: 10px;
  background: var(--accent);
  color: #fff;
  font-size: 14px;
  cursor: pointer;
  transition: background 0.2s ease, transform 0.18s ease;
}

.so-send:hover:not(:disabled) {
  background: var(--accent-dark);
  transform: translateY(-1px);
}

.so-send:disabled {
  background: #c9d3ea;
  cursor: not-allowed;
}

/* ---------- Toast ---------- */
.so-toast {
  position: fixed;
  top: 24px;
  left: 50%;
  transform: translateX(-50%);
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 10px 20px;
  border-radius: 10px;
  background: #1f2430;
  color: #fff;
  font-size: 13px;
  box-shadow: 0 12px 32px rgba(15, 23, 42, 0.22);
  z-index: 2000;
}

.so-toast i {
  color: #7ea6ff;
}

.so-toast-enter-active {
  animation: so-toast-in 0.28s cubic-bezier(0.22, 1, 0.36, 1);
}

.so-toast-leave-active {
  animation: so-fade-out 0.24s ease forwards;
}

/* ---------- 关键帧 ---------- */
@keyframes so-breathe {
  0% {
    transform: scale(0.68);
    opacity: 0.55;
  }
  70%, 100% {
    transform: scale(1.16);
    opacity: 0;
  }
}

@keyframes so-pulse-core {
  0%, 100% {
    transform: scale(0.96);
  }
  50% {
    transform: scale(1.03);
  }
}

@keyframes so-pulse {
  0%, 100% {
    opacity: 1;
  }
  50% {
    opacity: 0.62;
  }
}

@keyframes so-fade-up {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes so-toast-in {
  from {
    opacity: 0;
    transform: translate(-50%, -12px);
  }
  to {
    opacity: 1;
    transform: translate(-50%, 0);
  }
}

@keyframes so-fade-out {
  to {
    opacity: 0;
  }
}

/* ---------- 响应式 ---------- */
@media (max-width: 600px) {
  .so-page {
    padding: 16px 14px 22px;
  }

  .so-head-text .so-sub {
    display: none;
  }

  .so-console {
    padding: 20px 18px;
  }

  .so-rules {
    grid-template-columns: minmax(0, 1fr);
  }

  .so-chat {
    height: calc(100% - 48px);
    min-height: 460px;
  }
}
</style>
