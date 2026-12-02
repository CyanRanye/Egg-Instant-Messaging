<template>
  <div class="ex-page">
    <!-- 背景动效 -->
    <div class="ex-bg" aria-hidden="true">
      <span class="ex-bg-blob b1"></span>
      <span class="ex-bg-blob b2"></span>
      <span class="ex-bg-dot d1"></span>
      <span class="ex-bg-dot d2"></span>
      <span class="ex-bg-dot d3"></span>
    </div>

    <!-- 页头 -->
    <header class="ex-hero">
      <div class="ex-hero-main">
        <div class="ex-hero-icon">
          <i class="fas fa-user-plus"></i>
        </div>
        <div class="ex-hero-copy">
          <h1 class="ex-title">扩列</h1>
          <p class="ex-sub">3 分钟，认识一个新朋友</p>
        </div>
      </div>

      <span class="ex-live"><i class="fas fa-bolt"></i>实时匹配</span>

      <div class="ex-hero-deco" aria-hidden="true">
        <span class="ex-pulse p1"></span>
        <span class="ex-pulse p2"></span>
        <span class="ex-pulse p3"></span>
        <span class="ex-hero-dot e1"></span>
        <span class="ex-hero-dot e2"></span>
        <span class="ex-hero-dot e3"></span>
      </div>
    </header>

    <div class="ex-body" :class="bodyClass">
      <!-- 空闲：左右分栏工作台 -->
      <template v-if="matchState === 'idle'">
        <div class="ex-workbench">
          <section class="card ex-main">
            <div class="ex-main-head">
              <div class="ex-main-copy">
                <h2 class="ex-section-title">开始匹配</h2>
                <p class="ex-section-sub">选择匹配方式，系统会为你寻找在线用户</p>
              </div>
            </div>

            <div class="ex-seg">
              <button
                class="ex-seg-btn"
                :class="{ on: matchMode === 'random' }"
                @click="matchMode = 'random'"
              >
                <i class="fas fa-shuffle"></i>
                随机匹配
              </button>
              <button
                class="ex-seg-btn"
                :class="{ on: matchMode === 'region' }"
                :disabled="isOverseas"
                @click="switchToRegionMode"
              >
                <i class="fas fa-location-dot"></i>
                按地区
              </button>
            </div>

            <p v-if="isOverseas" class="ex-note warn">
              <i class="fas fa-earth-asia"></i>
              检测到海外 IP，当前仅支持随机匹配
            </p>
            <div v-else-if="matchMode === 'region'" class="ex-region-row">
              <select v-model="expectRegion" class="ex-select">
                <option value="" disabled>选择想匹配的地区</option>
                <option v-for="p in provinceOptions" :key="p" :value="p">{{ p }}</option>
              </select>
            </div>

            <div class="ex-cta">
              <button
                class="ex-primary"
                :disabled="matchMode === 'region' && !expectRegion"
                @click="startMatch"
              >
                <i class="fas fa-wand-magic-sparkles"></i>
                <span>{{ matchButtonLabel }}</span>
              </button>
              <div class="ex-cta-meta">
                <span><i class="fas fa-shuffle"></i>{{ currentModeText }}</span>
                <span><i class="fas fa-clock"></i>约 3 分钟</span>
              </div>
            </div>

            <div class="ex-connect" aria-hidden="true">
              <span class="ex-connect-avatar"><i class="fas fa-user"></i></span>
              <span class="ex-connect-line"><i class="ex-connect-dot"></i></span>
              <span class="ex-connect-avatar alt"><i class="fas fa-user"></i></span>
            </div>

            <div class="ex-facts">
              <div class="ex-fact">
                <span class="ex-fact-icon"><i class="fas fa-id-badge"></i></span>
                <div><b>真实身份</b><span>昵称与头像可见</span></div>
              </div>
              <div class="ex-fact">
                <span class="ex-fact-icon"><i class="fas fa-clock"></i></span>
                <div><b>3 分钟</b><span>限时专注交流</span></div>
              </div>
              <div class="ex-fact">
                <span class="ex-fact-icon"><i class="fas fa-address-card"></i></span>
                <div><b>查看资料</b><span>结束后了解对方</span></div>
              </div>
              <div class="ex-fact">
                <span class="ex-fact-icon"><i class="fas fa-user-plus"></i></span>
                <div><b>申请加好友</b><span>聊得来继续联系</span></div>
              </div>
            </div>
          </section>

          <aside class="ex-side">
            <section class="card ex-history">
              <div class="ex-history-head">
                <div class="ex-card-title">历史匹配用户</div>
                <button v-if="history.length" class="ex-history-clear" @click="clearHistory">清空</button>
              </div>

              <div v-if="displayHistory.length" class="ex-history-list">
                <button
                  v-for="item in displayHistory"
                  :key="item.username"
                  class="ex-history-item"
                  @click="openProfile(item)"
                >
                  <span class="ex-history-avatar">
                    <img
                      v-if="item.avatar && !historyAvatarErrors[item.username]"
                      :src="avatarUrl(item.avatar)"
                      alt=""
                      @error="markHistoryAvatarError(item.username)"
                    >
                    <i v-else class="fas fa-user"></i>
                  </span>
                  <span class="ex-history-meta">
                    <b>{{ item.nickname || item.username }}</b>
                    <em>{{ item.region || '未知属地' }} · {{ formatHistoryTime(item.matchedAt) }}</em>
                  </span>
                  <i class="fas fa-chevron-right ex-history-arrow"></i>
                </button>
              </div>

              <div v-else class="ex-history-empty">
                <div class="ex-empty-orbit">
                  <span class="ex-empty-avatar a1"><i class="fas fa-user"></i></span>
                  <span class="ex-empty-avatar a2"><i class="fas fa-user"></i></span>
                  <span class="ex-empty-avatar a3"><i class="fas fa-user"></i></span>
                </div>
                <p>还没有匹配记录</p>
                <em>匹配成功后会自动出现在这里</em>
              </div>
            </section>
          </aside>
        </div>
      </template>

      <!-- 匹配中 -->
      <section v-else-if="matchState === 'searching'" class="card ex-searching">
        <div class="ex-ring">
          <span class="ex-ring-halo"></span>
          <span class="ex-ring-halo two"></span>
          <span class="ex-ring-core"><i class="fas fa-satellite-dish"></i></span>
        </div>
        <h3 class="ex-search-title">正在为你寻找新朋友</h3>
        <p class="ex-search-sub">
          <i class="fas fa-spinner fa-spin spin-icon"></i>
          {{ searchSubText }}
        </p>
        <button class="ex-ghost" @click="cancelMatch">
          <i class="fas fa-xmark"></i>
          取消匹配
        </button>
      </section>

      <!-- 聊天 / 结束：会话 + 对方资料栏 -->
      <template v-else>
        <section class="card ex-chat">
          <header class="ex-chat-head">
            <div class="ex-partner">
              <div class="ex-avatar">
                <img
                  v-if="partnerAvatar && !partnerAvatarError"
                  :src="partnerAvatar"
                  alt="对方头像"
                  @error="partnerAvatarError = true"
                >
                <i v-else class="fas fa-user"></i>
              </div>
              <div class="ex-partner-meta">
                <div class="ex-partner-name">{{ partnerName }}</div>
                <div class="ex-partner-region">{{ partnerRegionText }}</div>
              </div>
            </div>

            <div class="ex-chat-actions">
              <div class="ex-timer" :class="{ urgent: timerUrgent && matchState === 'chatting' }">
                <svg class="ex-timer-ring" viewBox="0 0 36 36">
                  <circle class="ring-track" cx="18" cy="18" r="15.5" />
                  <circle class="ring-bar" cx="18" cy="18" r="15.5" :style="timerRingStyle" />
                </svg>
                <span class="ex-timer-text">
                  {{ matchState === 'ended' ? '已结束' : formattedTime }}
                </span>
              </div>
              <button v-if="matchState === 'chatting'" class="ex-end" @click="endChat">
                <i class="fas fa-phone-slash"></i>
                结束
              </button>
              <button v-else class="ex-end" @click="resetToIdle">
                <i class="fas fa-rotate-right"></i>
                再匹配
              </button>
            </div>
          </header>

          <div class="ex-messages" ref="messagesRef">
            <div v-for="(msg, index) in messages" :key="index" class="ex-msg-row" :class="msg.type">
              <div v-if="msg.type === 'received'" class="ex-msg-avatar">
                <img
                  v-if="partnerAvatar && !partnerAvatarError"
                  :src="partnerAvatar"
                  alt=""
                  @error="partnerAvatarError = true"
                >
                <i v-else class="fas fa-user"></i>
              </div>
              <div class="ex-bubble">{{ msg.text }}</div>
            </div>
          </div>

          <div class="ex-composer">
            <input
              type="text"
              class="ex-input"
              v-model="messageText"
              placeholder="说点什么吧…"
              :disabled="!canSend"
              @keypress.enter="sendMessage"
            >
            <button class="ex-send" :disabled="!canSend" @click="sendMessage" title="发送">
              <i class="fas fa-paper-plane"></i>
            </button>
          </div>

          <!-- 结束浮层：查看资料 / 加好友 -->
          <div v-if="matchState === 'ended'" class="ex-end-overlay">
            <div class="ex-end-card">
              <div class="ex-end-avatar">
                <img
                  v-if="partnerAvatar && !partnerAvatarError"
                  :src="partnerAvatar"
                  alt="对方头像"
                  @error="partnerAvatarError = true"
                >
                <i v-else class="fas fa-user"></i>
              </div>
              <h3 class="ex-end-name">{{ partnerName }}</h3>
              <p class="ex-end-reason">{{ endReasonText }}</p>
              <div class="ex-end-meta">
                <span><i class="fas fa-location-dot"></i>{{ partnerRegionText }}</span>
                <span v-if="partnerUsername"><i class="fas fa-at"></i>{{ partnerUsername }}</span>
              </div>
              <div class="ex-end-actions">
                <button class="ex-btn ghost" @click="openProfile(partner)">
                  <i class="fas fa-address-card"></i>
                  查看资料
                </button>
                <button
                  class="ex-btn primary"
                  :disabled="partnerFriendState === 'sending' || partnerFriendState === 'sent'"
                  @click="addFriend(partner)"
                >
                  <i :class="partnerFriendState === 'sent' ? 'fas fa-check' : 'fas fa-user-plus'"></i>
                  {{ partnerFriendButtonText }}
                </button>
              </div>
              <button class="ex-link" @click="resetToIdle">
                继续扩列
                <i class="fas fa-arrow-right"></i>
              </button>
            </div>
          </div>
        </section>

        <aside class="ex-chat-side">
          <section class="card ex-partner-panel">
            <div class="ex-panel-avatar">
              <img
                v-if="partnerAvatar && !partnerAvatarError"
                :src="partnerAvatar"
                alt="对方头像"
                @error="partnerAvatarError = true"
              >
              <i v-else class="fas fa-user"></i>
            </div>
            <h3 class="ex-panel-name">{{ partnerName }}</h3>
            <p class="ex-panel-user">{{ partnerUsername ? `@${partnerUsername}` : '@—' }}</p>

            <div class="ex-panel-tags">
              <span><i class="fas fa-location-dot"></i>{{ partnerRegionText }}</span>
              <span><i class="fas fa-clock"></i>{{ matchState === 'ended' ? '已结束' : formattedTime }}</span>
            </div>

            <div class="ex-panel-divider"></div>

            <div v-if="matchState === 'ended'" class="ex-panel-actions">
              <button class="ex-btn ghost" @click="openProfile(partner)">
                <i class="fas fa-address-card"></i>
                查看资料
              </button>
              <button
                class="ex-btn primary"
                :disabled="partnerFriendState === 'sending' || partnerFriendState === 'sent'"
                @click="addFriend(partner)"
              >
                <i :class="partnerFriendState === 'sent' ? 'fas fa-check' : 'fas fa-user-plus'"></i>
                {{ partnerFriendButtonText }}
              </button>
            </div>
            <p v-else class="ex-panel-hint">
              <i class="fas fa-lock"></i>
              聊天结束后可查看资料并加好友
            </p>

            <ul class="ex-panel-facts">
              <li><i class="fas fa-id-badge"></i>真实昵称与头像</li>
              <li><i class="fas fa-user-clock"></i>3 分钟限时交流</li>
            </ul>
          </section>

          <section class="card ex-history ex-history--compact">
            <div class="ex-history-head">
              <div class="ex-card-title">历史匹配用户</div>
              <button v-if="history.length" class="ex-history-clear" @click="clearHistory">清空</button>
            </div>

            <div v-if="displayHistory.length" class="ex-history-list">
              <button
                v-for="item in displayHistory"
                :key="item.username"
                class="ex-history-item"
                @click="openProfile(item)"
              >
                <span class="ex-history-avatar">
                  <img
                    v-if="item.avatar && !historyAvatarErrors[item.username]"
                    :src="avatarUrl(item.avatar)"
                    alt=""
                    @error="markHistoryAvatarError(item.username)"
                  >
                  <i v-else class="fas fa-user"></i>
                </span>
                <span class="ex-history-meta">
                  <b>{{ item.nickname || item.username }}</b>
                  <em>{{ item.region || '未知属地' }} · {{ formatHistoryTime(item.matchedAt) }}</em>
                </span>
                <i class="fas fa-chevron-right ex-history-arrow"></i>
              </button>
            </div>

            <div v-else class="ex-history-empty">
              <div class="ex-empty-orbit">
                <span class="ex-empty-avatar a1"><i class="fas fa-user"></i></span>
                <span class="ex-empty-avatar a2"><i class="fas fa-user"></i></span>
                <span class="ex-empty-avatar a3"><i class="fas fa-user"></i></span>
              </div>
              <p>还没有匹配记录</p>
              <em>匹配成功后会自动出现在这里</em>
            </div>
          </section>
        </aside>
      </template>
    </div>

    <Teleport to="body">
      <transition name="ex-toast">
        <div v-if="toastVisible" class="ex-toast">
          <i class="fas fa-circle-info"></i>
          {{ toastMessage }}
        </div>
      </transition>

      <transition name="ex-fade">
        <div v-if="profileOpen" class="ex-modal-mask" @click.self="closeProfile">
          <div class="ex-modal">
            <button class="ex-modal-close" @click="closeProfile" title="关闭">
              <i class="fas fa-xmark"></i>
            </button>

            <div v-if="profileLoading" class="ex-modal-state">
              <i class="fas fa-spinner fa-spin"></i>
              正在加载资料…
            </div>
            <div v-else-if="profileError" class="ex-modal-state error">
              <i class="fas fa-circle-exclamation"></i>
              {{ profileError }}
            </div>
            <template v-else-if="profile">
              <div class="ex-modal-head">
                <div class="ex-modal-avatar">
                  <img
                    v-if="profileAvatar && !profileAvatarError"
                    :src="profileAvatar"
                    alt="用户头像"
                    @error="profileAvatarError = true"
                  >
                  <i v-else class="fas fa-user"></i>
                </div>
                <div class="ex-modal-name">
                  <h3>{{ profile.nickname || profile.username }}</h3>
                  <p>@{{ profile.username }}</p>
                </div>
              </div>

              <div class="ex-tags">
                <span v-if="profile.titleName" class="tag title">{{ profile.titleName }}</span>
                <span class="tag"><i class="fas fa-location-dot"></i>{{ profile.ipRegion || profile.region || '未知属地' }}</span>
                <span v-if="genderText(profile.gender)" class="tag">{{ genderText(profile.gender) }}</span>
                <span v-if="profile.age" class="tag">{{ profile.age }} 岁</span>
              </div>

              <p class="ex-bio">{{ profile.bio || '这个人很神秘，还没有填写简介。' }}</p>

              <div class="ex-modal-actions">
                <button
                  class="ex-btn primary"
                  :disabled="profileFriendState === 'sending' || profileFriendState === 'sent'"
                  @click="addFriend(profileSource)"
                >
                  <i :class="profileFriendState === 'sent' ? 'fas fa-check' : 'fas fa-user-plus'"></i>
                  {{ profileFriendButtonText }}
                </button>
                <button class="ex-btn ghost" @click="closeProfile">关闭</button>
              </div>
            </template>
          </div>
        </div>
      </transition>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onUnmounted, nextTick } from 'vue'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { getMyProfile, getProfileByUsername, sendFriendRequest } from '@/api/user/chat/ExpandMatch.js'
import { avatarUrl } from '@/js/common/asset-url.js'
import { attachHeartbeat } from '../../../utils/wsHeartbeat'
import { buildWsUrl } from '../../../js/common/ws-url.js'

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
/** 排队状态控制帧，需与后端 ExpandChatHandler 保持一致 */
const QUEUE_STATUS_COMMAND = '__QUEUE_STATUS__'

const messagesRef = ref(null)
const messageText = ref('')
const matchState = ref('idle') // idle | searching | chatting | ended
const canSend = ref(false)
const timeLeft = ref(180)
const waitSeconds = ref(0)
const toastVisible = ref(false)
const toastMessage = ref('')
const messages = ref([])
const partner = ref(null)
const matchMode = ref('random') // random | region
const expectRegion = ref('')
const isOverseas = ref(false)
/** null 表示已在匹配池中；数字表示排队中前方还有多少人 */
const queueAhead = ref(null)

const endReason = ref('self')
/** 每个目标用户独立的好友申请状态：username -> sending / sent */
const friendStates = reactive({})
const partnerAvatarError = ref(false)

const profileOpen = ref(false)
const profileLoading = ref(false)
const profileError = ref('')
const profile = ref(null)
const profileAvatarError = ref(false)
const profileSource = ref(null)

/** 历史匹配用户：仅存 sessionStorage，离开页面即清除 */
const HISTORY_KEY_BASE = 'eim:expand:history'
const HISTORY_LIMIT = 12
const history = ref([])
const historyKey = ref('')
const historyAvatarErrors = reactive({})

/** 主体布局模式：空闲双栏 / 匹配中居中 / 聊天双栏 */
const bodyClass = computed(() => {
  if (matchState.value === 'idle') return 'ex-body--idle'
  if (matchState.value === 'searching') return 'ex-body--center'
  return 'ex-body--chat'
})

const partnerName = computed(() => partner.value?.nickname || partner.value?.username || '对方')
const partnerUsername = computed(() => partner.value?.username || '')
const partnerRegionText = computed(() =>
  partner.value?.region ? `来自 ${partner.value.region}` : '属地未知'
)
const partnerAvatar = computed(() => (partner.value?.avatar ? avatarUrl(partner.value.avatar) : ''))
const profileAvatar = computed(() => {
  if (!profile.value?.avatar) return ''
  return avatarUrl(profile.value.avatar)
})

/** 聊天中隐藏当前对象，避免「历史」里重复出现正在聊的人 */
const displayHistory = computed(() =>
  history.value.filter((item) =>
    !(matchState.value === 'chatting' && partner.value?.username === item.username)
  )
)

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
  return '开始扩列'
})

const currentModeText = computed(() =>
  matchMode.value === 'region' ? '按地区匹配' : '随机匹配'
)

const endReasonText = computed(() => {
  switch (endReason.value) {
    case 'timeout':
      return '3 分钟聊天时间已到，聊得来就加个好友吧'
    case 'partner':
      return '对方结束了本次聊天'
    case 'closed':
      return '连接已断开，本次聊天结束'
    default:
      return '你结束了本次聊天'
  }
})

function friendStateOf(user) {
  const username = user?.username
  return (username && friendStates[username]) || 'idle'
}

function friendButtonTextOf(state) {
  if (state === 'sending') return '发送中…'
  if (state === 'sent') return '申请已发送'
  return '加好友'
}

const partnerFriendState = computed(() => friendStateOf(partner.value))
const partnerFriendButtonText = computed(() => friendButtonTextOf(partnerFriendState.value))
const profileFriendState = computed(() => friendStateOf(profileSource.value))
const profileFriendButtonText = computed(() => friendButtonTextOf(profileFriendState.value))

function genderText(gender) {
  if (gender === 'MALE') return '男'
  if (gender === 'FEMALE') return '女'
  return ''
}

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

function switchToRegionMode() {
  if (isOverseas.value) return
  matchMode.value = 'region'
}

// ── 历史匹配用户（仅本地临时保存） ──

/** 从 JWT 取当前账户号，作为历史记录的分组键 */
function tokenUsername() {
  const token = getAccessToken()
  if (!token) return ''
  try {
    const payload = JSON.parse(atob(token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')))
    return payload.sub || payload.username || ''
  } catch (e) {
    return ''
  }
}

function initHistory(username) {
  const key = `${HISTORY_KEY_BASE}:${username || 'guest'}`
  if (historyKey.value === key) return
  historyKey.value = key
  try {
    const list = JSON.parse(sessionStorage.getItem(key) || '[]')
    history.value = Array.isArray(list) ? list : []
  } catch (e) {
    history.value = []
  }
}

function persistHistory() {
  if (!historyKey.value) return
  try {
    sessionStorage.setItem(historyKey.value, JSON.stringify(history.value))
  } catch (e) {
    // 本地存储不可用时仅保留内存数据
  }
}

/** 匹配成功即记录；同一用户只保留最新一条 */
function recordHistory(user) {
  const username = user?.username
  if (!username) return
  const item = {
    username,
    nickname: user.nickname || username,
    avatar: user.avatar || 'default_avatar.png',
    region: user.region || '',
    matchedAt: Date.now()
  }
  history.value = [item, ...history.value.filter((entry) => entry.username !== username)]
    .slice(0, HISTORY_LIMIT)
  persistHistory()
}

function clearHistory() {
  history.value = []
  if (historyKey.value) {
    try {
      sessionStorage.removeItem(historyKey.value)
    } catch (e) {
      // 忽略存储异常
    }
  }
}

/** 离开页面时清除，满足“临时保存、离开即清空” */
function clearStoredHistory() {
  if (!historyKey.value) return
  try {
    sessionStorage.removeItem(historyKey.value)
  } catch (e) {
    // 忽略存储异常
  }
}

function markHistoryAvatarError(username) {
  if (username) historyAvatarErrors[username] = true
}

function formatHistoryTime(ts) {
  const date = new Date(ts)
  if (Number.isNaN(date.getTime())) return ''
  return `${String(date.getHours()).padStart(2, '0')}:${String(date.getMinutes()).padStart(2, '0')}`
}

/** 加载自己属地，判断是否海外用户（海外只能随机匹配） */
async function loadMyRegion() {
  try {
    const me = await getMyProfile()
    if (me) {
      if (me.username) initHistory(me.username)
      const region = me.ipRegion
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
  if (!getAccessToken()) {
    showToast('登录状态已失效，请重新登录')
    return
  }

  const publicIp = getCachedPublicIp()
  const extraParams = {}
  if (publicIp) extraParams.cip = publicIp
  if (matchMode.value === 'region' && expectRegion.value && !isOverseas.value) {
    extraParams.expectRegion = encodeURIComponent(expectRegion.value)
  }
  const wsUrl = buildWsUrl(`wss://${window.location.hostname}:8443/wss/expand-chat`, {
    token: getAccessToken(),
    ...extraParams
  })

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

    if (message.startsWith('PARTNER_INFO:')) {
      applyPartnerInfo(message.substring('PARTNER_INFO:'.length))
    } else if (message === 'MATCHED') {
      handleMatched()
    } else if (message === 'PARTNER_DISCONNECTED') {
      if (matchState.value === 'chatting') {
        showToast('对方已结束聊天')
        finishChat('partner')
      }
    } else if (message.startsWith('MESSAGE:')) {
      addMessage(message.substring(8), 'received')
    } else if (message.startsWith('QUEUE_POSITION:')) {
      queueAhead.value = Number(message.substring(15)) || 0
    } else if (message === 'POOL_ENTERED') {
      queueAhead.value = null
    } else if (message === 'QUEUE_FULL') {
      showToast('当前扩列过于火爆，请稍后再试')
      stopQueuePoll()
    } else if (message === 'MATCH_TIMEOUT') {
      showToast('匹配超时，请重新匹配')
      stopQueuePoll()
    }
  }

  socket.onerror = () => {
    if (matchState.value === 'searching') {
      showToast('连接失败，请稍后重试')
      resetToIdle()
    } else if (matchState.value === 'chatting') {
      finishChat('closed')
    }
  }

  socket.onclose = () => {
    const previousState = matchState.value
    socket = null
    stopQueuePoll()
    stopWaitTimer()
    if (previousState === 'searching') {
      resetToIdle()
    } else if (previousState === 'chatting') {
      finishChat('closed')
    }
  }
}

/** 接收后端下发的对方资料帧 */
function applyPartnerInfo(raw) {
  try {
    const data = JSON.parse(raw)
    partner.value = {
      username: data.username || '',
      nickname: data.nickname || data.username || '对方',
      avatar: data.avatar || 'default_avatar.png',
      region: data.region || ''
    }
    partnerAvatarError.value = false
  } catch (e) {
    // 帧异常时保持已有资料，不影响聊天
  }
}

function handleMatched() {
  // 轮询恢复 / 重复下发时保持幂等，避免重置聊天界面
  if (matchState.value === 'chatting') return
  if (matchState.value !== 'searching') return

  matchState.value = 'chatting'
  canSend.value = true
  messageText.value = ''
  queueAhead.value = null
  stopWaitTimer()
  stopQueuePoll()

  addMessage(`已与 ${partnerName.value} 开始聊天，3 分钟后可以查看资料并加好友`, 'status-matched')
  recordHistory(partner.value)
  startTimer()
}

function startTimer() {
  timeLeft.value = 180
  clearInterval(timerInterval)
  timerInterval = setInterval(() => {
    timeLeft.value--
    if (timeLeft.value <= 0) {
      clearInterval(timerInterval)
      timerInterval = null
      finishChat('timeout')
    }
  }, 1000)
}

/** 关闭当前连接；先摘除 onclose，避免状态被重复重置 */
function closeSocket() {
  const current = socket
  socket = null
  stopQueuePoll()
  stopWaitTimer()
  if (current) {
    current.onclose = null
    try {
      current.close()
    } catch (e) {
      // 连接可能已在关闭中
    }
  }
}

/** 结束聊天：保留对方资料，进入结束态，可查看资料 / 加好友 */
function finishChat(reason) {
  if (matchState.value !== 'chatting') return
  clearInterval(timerInterval)
  timerInterval = null
  canSend.value = false
  closeSocket()
  endReason.value = reason
  matchState.value = 'ended'
}

/** 取消匹配：关闭连接即从匹配池移除 */
function cancelMatch() {
  closeSocket()
  resetToIdle()
  showToast('已取消匹配')
}

function endChat() {
  finishChat('self')
}

function resetToIdle() {
  clearInterval(timerInterval)
  timerInterval = null
  closeSocket()
  matchState.value = 'idle'
  canSend.value = false
  messages.value = []
  messageText.value = ''
  partner.value = null
  partnerAvatarError.value = false
  queueAhead.value = null
  timeLeft.value = 180
  profileOpen.value = false
}

function sendMessage() {
  const text = messageText.value.trim()
  if (text && canSend.value && socket && socket.readyState === WebSocket.OPEN) {
    socket.send(text)
    addMessage(text, 'sent')
    messageText.value = ''
  }
}

async function openProfile(user = partner.value) {
  const username = user?.username
  if (!username) {
    showToast('暂无可查看的资料')
    return
  }
  profileSource.value = { ...user }
  profileOpen.value = true
  profileLoading.value = true
  profileError.value = ''
  profile.value = null
  profileAvatarError.value = false
  try {
    profile.value = await getProfileByUsername(username)
  } catch (e) {
    profileError.value = e.message || '资料加载失败'
  } finally {
    profileLoading.value = false
  }
}

function closeProfile() {
  profileOpen.value = false
  profileSource.value = null
}

async function addFriend(target = profileSource.value || partner.value) {
  const username = target?.username
  if (!username) {
    showToast('暂无可添加的用户')
    return
  }
  const current = friendStates[username]
  if (current === 'sending' || current === 'sent') return

  friendStates[username] = 'sending'
  try {
    const result = await sendFriendRequest(username)
    friendStates[username] = 'sent'
    showToast(typeof result === 'string' && result ? result : '好友申请已发送')
  } catch (e) {
    delete friendStates[username]
    showToast(e.message || '好友申请发送失败')
  }
}

onMounted(() => {
  initHistory(tokenUsername())
  loadMyRegion()
})

onUnmounted(() => {
  clearInterval(timerInterval)
  closeSocket()
  clearStoredHistory()
})
</script>

<style scoped>
.ex-page {
  --accent: #2f6bff;
  --accent-dark: #2557d6;
  --accent-soft: #eef4ff;
  --text: #1c2333;
  --text-2: #8a92a6;
  --text-3: #aeb5c4;
  --hover: #f4f6fa;
  --line: #ecf0f6;

  position: relative;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
  box-sizing: border-box;
  padding: 18px 22px 22px;
  overflow: hidden;
  color: var(--text);
  font-family: -apple-system, BlinkMacSystemFont, 'PingFang SC', 'Microsoft YaHei', 'Segoe UI', sans-serif;
}

.card {
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 16px;
  box-shadow: 0 1px 2px rgba(20, 32, 64, 0.03);
}

/* ---------- 背景动效 ---------- */
.ex-bg {
  position: absolute;
  inset: 0;
  z-index: 0;
  overflow: hidden;
  pointer-events: none;
}

.ex-bg-blob {
  position: absolute;
  border-radius: 50%;
  filter: blur(60px);
  opacity: 0.55;
}

.ex-bg-blob.b1 {
  width: 340px;
  height: 340px;
  top: -120px;
  left: 4%;
  background: radial-gradient(circle, rgba(122, 165, 255, 0.35), rgba(122, 165, 255, 0) 68%);
  animation: ex-blob 18s ease-in-out infinite alternate;
}

.ex-bg-blob.b2 {
  width: 420px;
  height: 420px;
  right: 0;
  bottom: -180px;
  background: radial-gradient(circle, rgba(157, 140, 255, 0.28), rgba(157, 140, 255, 0) 68%);
  animation: ex-blob 24s ease-in-out infinite alternate-reverse;
}

.ex-bg-dot {
  position: absolute;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #9db9ff;
  opacity: 0.5;
  animation: ex-float 7s ease-in-out infinite;
}

.ex-bg-dot.d1 { top: 18%; left: 46%; animation-delay: 0.4s; }
.ex-bg-dot.d2 { top: 30%; right: 12%; background: #b4a7ff; animation-delay: 1.8s; }
.ex-bg-dot.d3 { bottom: 22%; left: 10%; background: #8fd8cc; animation-delay: 3s; }

/* ---------- 页头 Hero ---------- */
.ex-hero {
  position: relative;
  z-index: 1;
  flex: 0 0 auto;
  width: 100%;
  max-width: 1180px;
  min-height: 118px;
  margin: 0 auto;
  box-sizing: border-box;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 18px;
  padding: 20px 26px;
  overflow: hidden;
  border: 1px solid #e4ecfb;
  border-radius: 18px;
  background:
    radial-gradient(120% 160% at 0% 0%, #eef4ff 0%, rgba(238, 244, 255, 0) 58%),
    radial-gradient(120% 160% at 100% 100%, #f2edff 0%, rgba(242, 237, 255, 0) 58%),
    #fbfcff;
}

.ex-hero-main {
  position: relative;
  z-index: 1;
  min-width: 0;
  display: flex;
  align-items: center;
  gap: 14px;
}

.ex-hero-icon {
  flex: 0 0 46px;
  width: 46px;
  height: 46px;
  border-radius: 14px;
  background: #fff;
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  box-shadow: 0 8px 18px rgba(47, 107, 255, 0.14);
}

.ex-hero-copy {
  min-width: 0;
}

.ex-title {
  margin: 0;
  font-size: 20px;
  font-weight: 600;
  letter-spacing: 0.3px;
  color: #15203d;
}

.ex-sub {
  margin: 5px 0 0;
  font-size: 12.5px;
  color: #6b7590;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ex-live {
  position: relative;
  z-index: 1;
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border: 1px solid #dbe7fb;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.75);
  color: var(--accent);
  font-size: 11.5px;
  font-weight: 500;
}

.ex-live i {
  font-size: 10px;
  animation: ex-blink 2s ease-in-out infinite;
}

.ex-hero-deco {
  position: absolute;
  top: 50%;
  right: 12px;
  width: 180px;
  height: 180px;
  transform: translateY(-50%);
  pointer-events: none;
}

.ex-pulse {
  position: absolute;
  inset: 0;
  width: 150px;
  height: 150px;
  margin: auto;
  border: 1px solid rgba(47, 107, 255, 0.22);
  border-radius: 50%;
  animation: ex-hero-pulse 4.2s ease-out infinite;
}

.ex-pulse.p2 { animation-delay: 1.4s; }
.ex-pulse.p3 { animation-delay: 2.8s; }

.ex-hero-dot {
  position: absolute;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #7aa5ff;
  box-shadow: 0 0 0 5px rgba(122, 165, 255, 0.16);
  animation: ex-float 5.4s ease-in-out infinite;
}

.ex-hero-dot.e1 { top: 24%; left: 20%; }
.ex-hero-dot.e2 { bottom: 20%; left: 34%; background: #9d8cff; animation-delay: 1.2s; }
.ex-hero-dot.e3 { top: 38%; right: 12%; background: #67d0c4; animation-delay: 2.2s; }

/* ---------- 主体 ---------- */
.ex-body {
  position: relative;
  z-index: 1;
  flex: 1;
  min-height: 0;
  width: 100%;
  max-width: 1180px;
  margin: 0 auto;
  box-sizing: border-box;
}

/* 空闲：工作台铺满剩余高度 */
.ex-body--idle {
  display: flex;
  flex-direction: column;
  gap: 16px;
  overflow-y: auto;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.ex-body--idle::-webkit-scrollbar {
  width: 0;
  height: 0;
  display: none;
}

/* 匹配中：居中 */
.ex-body--center {
  display: flex;
  align-items: center;
  align-items: safe center;
  justify-content: center;
  overflow-y: auto;
}

/* 聊天：会话 + 资料栏 */
.ex-body--chat {
  display: flex;
  gap: 16px;
  overflow: hidden;
}

/* ---------- 空闲工作台 ---------- */
.ex-workbench {
  flex: 1;
  min-height: 420px;
  width: 100%;
  display: flex;
  align-items: stretch;
  gap: 16px;
}

.ex-main {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 22px 24px 20px;
}

.ex-main-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.ex-main-copy {
  min-width: 0;
}

.ex-section-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  letter-spacing: 0.2px;
}

.ex-section-sub {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: var(--text-2);
}

.ex-live {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 5px 10px;
  border-radius: 999px;
  background: #f0f6ff;
  color: var(--accent);
  font-size: 11.5px;
  font-weight: 500;
}

.ex-seg {
  display: flex;
  gap: 4px;
  padding: 4px;
  background: var(--hover);
  border-radius: 11px;
  width: 100%;
}

.ex-seg-btn {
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

.ex-seg-btn:hover:not(:disabled) {
  color: var(--text);
}

.ex-seg-btn.on {
  background: #fff;
  color: var(--accent);
  font-weight: 600;
  box-shadow: 0 1px 3px rgba(16, 24, 40, 0.08);
}

.ex-seg-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.ex-region-row {
  margin-top: 12px;
  width: 100%;
}

.ex-select {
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

.ex-select:focus {
  border-color: var(--accent);
  box-shadow: 0 0 0 3px rgba(47, 107, 255, 0.12);
}

.ex-note {
  display: flex;
  align-items: center;
  gap: 7px;
  margin: 12px 0 0;
  padding: 9px 12px;
  border-radius: 10px;
  font-size: 12.5px;
  line-height: 1.5;
}

.ex-note.warn {
  background: #fff8f6;
  border: 1px solid #ffd9cf;
  color: #d64533;
}

/* 主操作区 */
.ex-cta {
  margin-top: 18px;
}

/* 连接动效：填充中部空间，不增加文字 */
.ex-connect {
  flex: 1;
  min-height: 96px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.ex-connect-avatar {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  color: var(--accent);
  background: var(--accent-soft);
  border: 2px solid #fff;
  box-shadow: 0 6px 16px rgba(47, 107, 255, 0.14);
  animation: ex-float 4.4s ease-in-out infinite;
}

.ex-connect-avatar.alt {
  color: #6b52e8;
  background: #f0ebff;
  animation-delay: 1.1s;
}

.ex-connect-line {
  position: relative;
  width: 132px;
  height: 2px;
  background: repeating-linear-gradient(90deg, #dbe6fb 0 6px, transparent 6px 12px);
}

.ex-connect-dot {
  position: absolute;
  top: 50%;
  left: 0;
  width: 8px;
  height: 8px;
  margin-top: -4px;
  border-radius: 50%;
  background: var(--accent);
  box-shadow: 0 0 0 4px rgba(47, 107, 255, 0.12);
  animation: ex-travel 2.6s ease-in-out infinite;
}

.ex-primary {
  width: 100%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 9px;
  padding: 13px 0;
  border: none;
  border-radius: 11px;
  background: var(--accent);
  color: #fff;
  font-size: 14.5px;
  font-weight: 600;
  font-family: inherit;
  letter-spacing: 0.6px;
  cursor: pointer;
  box-shadow: 0 6px 16px rgba(47, 107, 255, 0.2);
  transition: background 0.2s ease, transform 0.18s ease, box-shadow 0.2s ease;
}

.ex-primary:hover:not(:disabled) {
  background: var(--accent-dark);
  transform: translateY(-1px);
  box-shadow: 0 10px 22px rgba(47, 107, 255, 0.26);
}

.ex-primary:active:not(:disabled) {
  transform: translateY(0);
}

.ex-primary:disabled {
  background: #c9d3ea;
  box-shadow: none;
  cursor: not-allowed;
}

.ex-cta-meta {
  display: flex;
  justify-content: center;
  gap: 18px;
  margin-top: 10px;
}

.ex-cta-meta span {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: var(--text-3);
}

.ex-cta-meta i {
  font-size: 10px;
}

/* 四宫格说明 */
.ex-facts {
  padding-top: 18px;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 12px;
}

.ex-fact {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--line);
  border-radius: 12px;
  background: #fafbfe;
}

.ex-fact-icon {
  flex: 0 0 32px;
  width: 32px;
  height: 32px;
  border-radius: 9px;
  background: var(--accent-soft);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
}

.ex-fact b {
  display: block;
  font-size: 12.5px;
  font-weight: 600;
  margin-bottom: 2px;
}

.ex-fact div > span {
  display: block;
  font-size: 11.5px;
  line-height: 1.4;
  color: var(--text-2);
}

/* ---------- 右侧：历史匹配用户 ---------- */
.ex-side {
  flex: 0 0 340px;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.ex-history {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  padding: 18px 16px 14px;
}

.ex-history-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 10px;
}

.ex-card-title {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text);
}

.ex-card-title::before {
  content: '';
  width: 3px;
  height: 12px;
  border-radius: 2px;
  background: var(--accent);
}

.ex-history-clear {
  border: none;
  background: transparent;
  padding: 2px 4px;
  color: var(--text-3);
  font-size: 11.5px;
  font-family: inherit;
  cursor: pointer;
  transition: color 0.2s ease;
}

.ex-history-clear:hover {
  color: #d64533;
}

.ex-history-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 2px;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.ex-history-list::-webkit-scrollbar {
  width: 0;
  display: none;
}

.ex-history-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px;
  border: none;
  border-radius: 10px;
  background: transparent;
  text-align: left;
  font-family: inherit;
  cursor: pointer;
  transition: background 0.18s ease, transform 0.18s ease;
}

.ex-history-item:hover {
  background: var(--hover);
  transform: translateX(2px);
}

.ex-history-avatar {
  flex: 0 0 36px;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  overflow: hidden;
  background: var(--accent-soft);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
}

.ex-history-avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.ex-history-meta {
  flex: 1;
  min-width: 0;
}

.ex-history-meta b {
  display: block;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ex-history-meta em {
  display: block;
  margin-top: 2px;
  font-style: normal;
  font-size: 11px;
  color: var(--text-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ex-history-arrow {
  color: var(--text-3);
  font-size: 10px;
  opacity: 0;
  transition: opacity 0.18s ease;
}

.ex-history-item:hover .ex-history-arrow {
  opacity: 1;
}

.ex-history-empty {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--text-3);
}

.ex-empty-orbit {
  position: relative;
  width: 96px;
  height: 64px;
  margin-bottom: 8px;
}

.ex-empty-avatar {
  position: absolute;
  bottom: 0;
  width: 40px;
  height: 40px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 14px;
  border: 2px solid #fff;
  background: var(--accent-soft);
  color: var(--accent);
  box-shadow: 0 6px 14px rgba(47, 107, 255, 0.12);
  animation: ex-float 4s ease-in-out infinite;
}

.ex-empty-avatar.a1 {
  left: 0;
}

.ex-empty-avatar.a2 {
  left: 28px;
  bottom: 10px;
  background: #f0ebff;
  color: #6b52e8;
  animation-delay: 0.8s;
}

.ex-empty-avatar.a3 {
  left: 56px;
  background: #e8fbf8;
  color: #2fae9f;
  animation-delay: 1.6s;
}

.ex-history-empty p {
  margin: 0;
  font-size: 12px;
  color: var(--text-2);
}

.ex-history-empty em {
  font-style: normal;
  font-size: 11px;
  color: var(--text-3);
}

/* ---------- 匹配中 ---------- */
.ex-searching {
  width: 100%;
  max-width: 460px;
  min-height: 420px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  padding: 40px 24px;
}

.ex-ring {
  position: relative;
  width: 104px;
  height: 104px;
  margin: 0 auto 20px;
}

.ex-ring-halo {
  position: absolute;
  inset: 0;
  border-radius: 50%;
  border: 1.5px solid var(--accent);
  opacity: 0;
  animation: ex-breathe 2.8s cubic-bezier(0.4, 0, 0.2, 1) infinite;
}

.ex-ring-halo.two {
  animation-delay: 1.2s;
}

.ex-ring-core {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 30px;
  animation: ex-pulse-core 2.8s ease-in-out infinite;
}

.ex-search-title {
  margin: 0 0 6px;
  font-size: 16px;
  font-weight: 600;
}

.ex-search-sub {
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

.ex-ghost {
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

.ex-ghost:hover {
  border-color: #ffc9bd;
  background: #fff8f6;
  color: #d64533;
}

/* ---------- 聊天 ---------- */
.ex-chat {
  position: relative;
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  animation: ex-fade-up 0.3s cubic-bezier(0.22, 1, 0.36, 1);
}

.ex-chat-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 13px 18px;
  border-bottom: 1px solid var(--line);
}

.ex-partner {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.ex-avatar {
  flex: 0 0 40px;
  width: 40px;
  height: 40px;
  border-radius: 50%;
  overflow: hidden;
  background: var(--accent-soft);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
}

.ex-avatar img,
.ex-msg-avatar img,
.ex-end-avatar img,
.ex-modal-avatar img,
.ex-panel-avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.ex-partner-meta {
  min-width: 0;
}

.ex-partner-name {
  font-size: 14px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ex-partner-region {
  margin-top: 2px;
  font-size: 12px;
  color: var(--text-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ex-chat-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.ex-timer {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 5px 12px 5px 6px;
  border-radius: 999px;
  background: var(--hover);
  color: var(--accent);
}

.ex-timer.urgent {
  background: #fff1ef;
  color: #d64533;
  animation: ex-pulse 1.4s ease-in-out infinite;
}

.ex-timer-ring {
  width: 22px;
  height: 22px;
  transform: rotate(-90deg);
}

.ex-timer-ring circle {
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

.ex-timer-text {
  font-size: 13px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.ex-end {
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

.ex-end:hover {
  border-color: #ffc9bd;
  background: #fff8f6;
  color: #d64533;
}

.ex-messages {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 20px 22px;
  background: #fbfcfe;
  display: flex;
  flex-direction: column;
  gap: 12px;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.ex-messages::-webkit-scrollbar {
  width: 0;
  display: none;
}

.ex-msg-row {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  max-width: 76%;
  animation: ex-fade-up 0.24s ease;
}

.ex-msg-row.sent {
  align-self: flex-end;
  flex-direction: row-reverse;
}

.ex-msg-avatar {
  flex: 0 0 30px;
  width: 30px;
  height: 30px;
  border-radius: 50%;
  overflow: hidden;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.ex-bubble {
  padding: 10px 14px;
  font-size: 13.5px;
  line-height: 1.65;
  word-break: break-word;
  border-radius: 13px;
}

.ex-msg-row.received .ex-bubble {
  background: #fff;
  border: 1px solid var(--line);
  color: var(--text);
  border-bottom-left-radius: 4px;
}

.ex-msg-row.sent .ex-bubble {
  background: var(--accent);
  color: #fff;
  border-bottom-right-radius: 4px;
}

.ex-msg-row.status-matched {
  align-self: center;
  max-width: 100%;
}

.ex-msg-row.status-matched .ex-bubble {
  background: var(--accent-soft);
  border: 1px solid #dbe7fd;
  color: var(--accent);
  font-size: 12.5px;
  border-radius: 999px;
  text-align: center;
}

.ex-composer {
  flex: 0 0 auto;
  display: flex;
  gap: 10px;
  padding: 14px 18px;
  border-top: 1px solid var(--line);
  background: #fff;
}

.ex-input {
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

.ex-input::placeholder {
  color: var(--text-3);
}

.ex-input:focus {
  background: #fff;
  border-color: var(--accent);
  box-shadow: 0 0 0 3px rgba(47, 107, 255, 0.12);
}

.ex-input:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.ex-send {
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

.ex-send:hover:not(:disabled) {
  background: var(--accent-dark);
  transform: translateY(-1px);
}

.ex-send:disabled {
  background: #c9d3ea;
  cursor: not-allowed;
}

/* ---------- 对方资料栏 ---------- */
.ex-chat-side {
  flex: 0 0 300px;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.ex-partner-panel {
  flex: 0 0 auto;
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  padding: 24px 20px 18px;
  overflow-y: auto;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.ex-chat-side .ex-history {
  flex: 1;
  min-height: 140px;
}

.ex-history--compact {
  padding: 14px 12px 12px;
}

.ex-history--compact .ex-history-head {
  margin-bottom: 8px;
}

.ex-partner-panel::-webkit-scrollbar {
  width: 0;
  display: none;
}

.ex-panel-avatar {
  width: 76px;
  height: 76px;
  border-radius: 50%;
  overflow: hidden;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 26px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 3px solid #fff;
  box-shadow: 0 8px 20px rgba(47, 107, 255, 0.16);
}

.ex-panel-name {
  margin: 12px 0 4px;
  font-size: 16px;
  font-weight: 600;
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ex-panel-user {
  margin: 0 0 12px;
  font-size: 12px;
  color: var(--text-2);
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ex-panel-tags {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px 12px;
  margin-bottom: 16px;
}

.ex-panel-tags span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 11.5px;
  color: var(--text-2);
}

.ex-panel-divider {
  width: 100%;
  height: 1px;
  background: var(--line);
  margin-bottom: 16px;
}

.ex-panel-actions {
  width: 100%;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ex-panel-actions .ex-btn {
  flex: none;
  width: 100%;
}

.ex-panel-hint {
  width: 100%;
  margin: 0;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--hover);
  font-size: 12px;
  line-height: 1.5;
  color: var(--text-2);
  box-sizing: border-box;
}

.ex-panel-hint i {
  margin-right: 5px;
  color: var(--accent);
}

.ex-panel-facts {
  width: 100%;
  list-style: none;
  margin: 18px 0 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.ex-panel-facts li {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 12px;
  color: var(--text-2);
}

.ex-panel-facts i {
  color: var(--accent);
  font-size: 12px;
}

/* ---------- 结束浮层 ---------- */
.ex-end-overlay {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: rgba(247, 249, 253, 0.86);
  backdrop-filter: blur(6px);
  animation: ex-fade-in 0.24s ease;
}

.ex-end-card {
  width: 100%;
  max-width: 340px;
  padding: 28px 24px 22px;
  border-radius: 18px;
  background: #fff;
  border: 1px solid #e8eefb;
  box-shadow: 0 18px 48px rgba(24, 44, 92, 0.14);
  text-align: center;
  animation: ex-fade-up 0.32s cubic-bezier(0.22, 1, 0.36, 1);
}

.ex-end-avatar {
  width: 68px;
  height: 68px;
  margin: 0 auto 12px;
  border-radius: 50%;
  overflow: hidden;
  background: var(--accent-soft);
  color: var(--accent);
  font-size: 24px;
  display: flex;
  align-items: center;
  justify-content: center;
  border: 3px solid #fff;
  box-shadow: 0 6px 18px rgba(47, 107, 255, 0.18);
}

.ex-end-name {
  margin: 0 0 6px;
  font-size: 17px;
  font-weight: 600;
}

.ex-end-reason {
  margin: 0 0 12px;
  font-size: 12.5px;
  line-height: 1.6;
  color: var(--text-2);
}

.ex-end-meta {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px 14px;
  margin-bottom: 20px;
}

.ex-end-meta span {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: var(--text-3);
}

.ex-end-actions {
  display: flex;
  gap: 10px;
}

.ex-btn {
  flex: 1;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  padding: 10px 14px;
  border-radius: 10px;
  font-size: 13px;
  font-weight: 500;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.2s ease;
}

.ex-btn.primary {
  border: none;
  background: linear-gradient(135deg, #3d7bff, #2f6bff);
  color: #fff;
  box-shadow: 0 6px 14px rgba(47, 107, 255, 0.2);
}

.ex-btn.primary:hover:not(:disabled) {
  transform: translateY(-1px);
  box-shadow: 0 10px 20px rgba(47, 107, 255, 0.26);
}

.ex-btn.primary:disabled {
  background: #c9d3ea;
  box-shadow: none;
  cursor: not-allowed;
}

.ex-btn.ghost {
  border: 1px solid var(--line);
  background: #fff;
  color: var(--text);
}

.ex-btn.ghost:hover {
  border-color: #cfdcf7;
  background: #f7faff;
  color: var(--accent);
}

.ex-link {
  margin-top: 16px;
  border: none;
  background: transparent;
  color: var(--text-2);
  font-size: 12.5px;
  font-family: inherit;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  transition: color 0.2s ease;
}

.ex-link:hover {
  color: var(--accent);
}

/* ---------- 资料弹窗 ---------- */
.ex-modal-mask {
  position: fixed;
  inset: 0;
  z-index: 2100;
  display: flex;
  align-items: center;
  align-items: safe center;
  justify-content: center;
  padding: 24px;
  background: rgba(17, 24, 39, 0.42);
  backdrop-filter: blur(4px);
}

.ex-modal {
  position: relative;
  width: 100%;
  max-width: 400px;
  max-height: 84vh;
  overflow-y: auto;
  padding: 26px 24px 22px;
  border-radius: 18px;
  background: #fff;
  box-shadow: 0 24px 64px rgba(15, 23, 42, 0.26);
  animation: ex-fade-up 0.28s cubic-bezier(0.22, 1, 0.36, 1);
  scrollbar-width: none;
}

.ex-modal::-webkit-scrollbar {
  width: 0;
  display: none;
}

.ex-modal-close {
  position: absolute;
  top: 14px;
  right: 14px;
  width: 30px;
  height: 30px;
  border: none;
  border-radius: 50%;
  background: var(--hover);
  color: var(--text-2);
  cursor: pointer;
  transition: all 0.2s ease;
}

.ex-modal-close:hover {
  background: #e9edf5;
  color: var(--text);
}

.ex-modal-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 9px;
  padding: 54px 0;
  font-size: 13px;
  color: var(--text-2);
}

.ex-modal-state.error {
  color: #d64533;
}

.ex-modal-head {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-bottom: 16px;
  padding-right: 24px;
}

.ex-modal-avatar {
  flex: 0 0 58px;
  width: 58px;
  height: 58px;
  border-radius: 50%;
  overflow: hidden;
  background: var(--accent-soft);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
}

.ex-modal-name {
  min-width: 0;
}

.ex-modal-name h3 {
  margin: 0 0 4px;
  font-size: 17px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ex-modal-name p {
  margin: 0;
  font-size: 12.5px;
  color: var(--text-2);
}

.ex-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 16px;
}

.ex-tags .tag {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 4px 10px;
  border-radius: 999px;
  background: var(--hover);
  color: #5c6577;
  font-size: 11.5px;
}

.ex-tags .tag.title {
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: 500;
}

.ex-bio {
  margin: 0 0 22px;
  padding: 14px 16px;
  border-radius: 12px;
  background: #f8fafd;
  border: 1px solid var(--line);
  font-size: 13px;
  line-height: 1.7;
  color: #495164;
  white-space: pre-wrap;
  word-break: break-word;
}

.ex-modal-actions {
  display: flex;
  gap: 10px;
}

/* ---------- Toast ---------- */
.ex-toast {
  position: fixed;
  top: 24px;
  left: 50%;
  transform: translateX(-50%);
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 10px 20px;
  border-radius: 10px;
  background: #1c2333;
  color: #fff;
  font-size: 13px;
  box-shadow: 0 12px 32px rgba(15, 23, 42, 0.22);
  z-index: 2200;
}

.ex-toast i {
  color: #7ea6ff;
}

.ex-toast-enter-active {
  animation: ex-toast-in 0.28s cubic-bezier(0.22, 1, 0.36, 1);
}

.ex-toast-leave-active {
  animation: ex-fade-out 0.24s ease forwards;
}

.ex-fade-enter-active,
.ex-fade-leave-active {
  transition: opacity 0.2s ease;
}

.ex-fade-enter-from,
.ex-fade-leave-to {
  opacity: 0;
}

/* ---------- 关键帧 ---------- */
@keyframes ex-blob {
  from {
    transform: translate3d(0, 0, 0) scale(1);
  }
  to {
    transform: translate3d(26px, 18px, 0) scale(1.08);
  }
}

@keyframes ex-float {
  0%, 100% {
    transform: translateY(0);
  }
  50% {
    transform: translateY(-9px);
  }
}

@keyframes ex-blink {
  0%, 100% {
    opacity: 1;
  }
  50% {
    opacity: 0.35;
  }
}

@keyframes ex-hero-pulse {
  0% {
    transform: scale(0.45);
    opacity: 0;
  }
  30% {
    opacity: 0.7;
  }
  100% {
    transform: scale(1.1);
    opacity: 0;
  }
}

@keyframes ex-travel {
  0% {
    left: 0;
    opacity: 0;
  }
  15%, 85% {
    opacity: 1;
  }
  100% {
    left: calc(100% - 8px);
    opacity: 0;
  }
}

@keyframes ex-breathe {
  0% {
    transform: scale(0.68);
    opacity: 0.55;
  }
  70%, 100% {
    transform: scale(1.16);
    opacity: 0;
  }
}

@keyframes ex-pulse-core {
  0%, 100% {
    transform: scale(0.96);
  }
  50% {
    transform: scale(1.03);
  }
}

@keyframes ex-pulse {
  0%, 100% {
    opacity: 1;
  }
  50% {
    opacity: 0.62;
  }
}

@keyframes ex-fade-up {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes ex-fade-in {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

@keyframes ex-toast-in {
  from {
    opacity: 0;
    transform: translate(-50%, -12px);
  }
  to {
    opacity: 1;
    transform: translate(-50%, 0);
  }
}

@keyframes ex-fade-out {
  to {
    opacity: 0;
  }
}

/* ---------- 响应式 ---------- */
@media (max-width: 1024px) {
  .ex-workbench {
    flex-direction: column;
  }

  .ex-side {
    flex: 0 0 auto;
  }

  .ex-history {
    min-height: 220px;
  }
}

@media (max-width: 900px) {
  .ex-body--chat {
    overflow-y: auto;
  }

  .ex-chat-side {
    display: none;
  }
}

@media (max-width: 600px) {
  .ex-page {
    padding: 14px 14px 18px;
  }

  .ex-hero {
    min-height: 96px;
    padding: 16px 18px;
  }

  .ex-hero-deco,
  .ex-live {
    display: none;
  }

  .ex-main {
    padding: 18px 16px;
  }

  .ex-facts {
    grid-template-columns: minmax(0, 1fr);
  }

  .ex-history {
    min-height: 200px;
  }

  .ex-searching {
    min-height: 380px;
  }

  .ex-modal-mask {
    align-items: flex-end;
    padding: 0;
  }

  .ex-modal {
    max-width: none;
    max-height: 88vh;
    border-radius: 18px 18px 0 0;
  }
}

@media (prefers-reduced-motion: reduce) {
  .ex-bg-blob,
  .ex-bg-dot,
  .ex-pulse,
  .ex-hero-dot,
  .ex-live i,
  .ex-connect-avatar,
  .ex-connect-dot,
  .ex-empty-avatar,
  .ex-ring-halo,
  .ex-ring-core,
  .ex-timer.urgent {
    animation: none;
  }
}
</style>
