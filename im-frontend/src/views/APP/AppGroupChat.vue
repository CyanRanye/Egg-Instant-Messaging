<template>
  <div class="app-group" :class="{ 'view-chat': view === 'chat' }">
    <!-- ============================ 群列表视图 ============================ -->
    <section v-if="view === 'list'" class="apglist">
      <div class="apglist-top">
        <div class="apglist-search">
          <i class="fas fa-magnifying-glass"></i>
          <input
            v-model="searchKeyword"
            type="text"
            placeholder="搜索群聊"
            class="apglist-search-input"
          />
        </div>
        <button
          class="apglist-sound"
          :class="{ 'is-off': !soundEnabled }"
          @click="toggleSoundPanel"
          :aria-label="soundEnabled ? '消息通知已开启' : '消息通知已关闭'"
        >
          <i :class="soundEnabled ? 'fas fa-volume-up' : 'fas fa-volume-mute'"></i>
        </button>
        <button class="apglist-add" @click="openJoinGroup" aria-label="加入群聊">
          <i class="fas fa-plus"></i>
        </button>
      </div>

      <AppGroupJoin
        v-if="showJoinGroup"
        @close="showJoinGroup = false"
        @refresh="reloadGroupList"
      />

      <ul class="apglist-scroll">
        <li
          v-for="g in filteredGroups"
          :key="g.groupId"
          class="apglist-item"
          @click="openChat(g)"
        >
          <div class="apglist-avatar">{{ getAvatarLetter(g.groupName) }}</div>
          <div class="apglist-meta">
            <div class="apglist-row">
              <span class="apglist-name">{{ g.groupName }}</span>
              <span v-if="(unreadBadges[g.groupId] || 0) > 0" class="apglist-badge">
                {{ unreadBadges[g.groupId] > 99 ? '99+' : unreadBadges[g.groupId] }}
              </span>
            </div>
            <div class="apglist-sub">
              {{ g.memberCount || 0 }} 名成员{{ g.description ? ' · ' + g.description : '' }}
            </div>
          </div>
        </li>
        <li v-if="!filteredGroups.length" class="apglist-empty">
          <i class="fas fa-users"></i>
          <p>{{ searchKeyword ? '未找到匹配的群聊' : '暂无群聊，请联系管理员创建' }}</p>
        </li>
      </ul>

      <!-- 通知声音设置面板 -->
      <transition name="gcslide-up">
        <div v-if="soundPanelVisible" class="apglist-soundpanel" @click.stop>
          <div class="apglist-soundpanel-head">
            <span>消息通知声音</span>
            <button class="apglist-close" @click="soundPanelVisible = false">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <div class="apglist-soundopts">
            <label
              v-for="opt in soundOptions"
              :key="opt.value"
              class="apglist-soundopt"
              :class="{ selected: soundSetting === opt.value }"
            >
              <input type="radio" :value="opt.value" v-model="soundSetting" @change="onSoundChange" />
              <span class="apglist-soundlabel">{{ opt.label }}</span>
              <button
                v-if="opt.value !== 'off'"
                class="apglist-preview"
                @click.prevent="previewSound(opt.value)"
                aria-label="试听"
              >
                <i class="fas fa-play"></i>
              </button>
            </label>
          </div>
        </div>
      </transition>
    </section>

    <!-- ============================ 群聊聊天视图 ============================ -->
    <section v-else class="apgchat">
      <header class="apgchat-head">
        <button class="apgchat-back" @click="goBack()" aria-label="返回群列表">
          <i class="fas fa-arrow-left"></i>
        </button>
        <div class="apgchat-head-info">
          <div class="apgchat-title">{{ currentGroup }}</div>
          <div class="apgchat-sub">
            <span class="apgchat-dot" :class="socketConnected ? 'online' : 'offline'"></span>
            {{ currentGroupMemberCount || 0 }} 名成员 ·
            {{ socketConnected ? '已连接' : '连接中...' }}
          </div>
        </div>
      </header>

      <div
        ref="chatMessagesRef"
        class="apgchat-msg-wrap"
        @scroll.passive="handleScroll"
      >
        <div v-if="isLoadingMore" class="apgchat-loading">加载历史消息…</div>
        <div v-if="isLoading && !messages.length" class="apgchat-loading">加载中…</div>

        <template v-for="(msg, index) in messages" :key="msg.id || index">
          <div v-if="msg.type === 'divider'" class="apgchat-divider"><span>{{ msg.text }}</span></div>
          <div v-else-if="msg.type === 'system'" class="apgchat-system"><span>{{ msg.content }}</span></div>

          <div
            v-else
            class="apgchat-msg"
            :class="msg.type === 'sent' ? 'is-sent' : 'is-received'"
          >
            <div class="apgchat-avatar" v-if="msg.type === 'received'">
              <img v-if="msg.avatarUrl" :src="msg.avatarUrl" alt="" />
              <span v-else>{{ msg.avatarLetter }}</span>
            </div>

            <div class="apgchat-bubble-wrap">
              <div
                class="apgchat-bubble"
                :class="{ sent: msg.type === 'sent', received: msg.type === 'received', 'is-with-img': !!msg.imageUrl }"
              >
                <div v-if="msg.type === 'received'" class="apgchat-sender">{{ msg.sender }}</div>
                <template v-if="msg.imageUrl">
                  <div class="apgchat-img" :class="{ 'is-loading': msg.imageLoading }">
                    <img
                      :src="msg.imageUrl"
                      alt="图片消息"
                      loading="lazy"
                      @load="onImageLoad($event, msg)"
                      @error="onImageError(msg)"
                    />
                    <div v-if="msg.imageLoading" class="apgchat-img-loading"><span class="spinner"></span></div>
                  </div>
                </template>
                <span v-if="msg.content" class="apgchat-text">{{ msg.content }}</span>
                <div class="apgchat-time">{{ msg.time }}</div>
              </div>
            </div>

            <div v-if="msg.ipRegion" class="apgchat-ip">{{ msg.ipRegion }}</div>
          </div>
        </template>
      </div>

      <footer class="apgchat-inputbar">
        <button class="apgchat-tool" @click="triggerFileInput" aria-label="发送图片">
          <i class="fas fa-image"></i>
        </button>
        <textarea
          ref="inputRef"
          v-model="messageText"
          class="apgchat-input"
          rows="1"
          placeholder="输入消息…"
          @input="onInputChange"
          @keydown.enter.exact.prevent="sendMessage"
        ></textarea>
        <button
          class="apgchat-send"
          :disabled="!messageText.trim()"
          @click="sendMessage"
        >
          <i class="fas fa-paper-plane"></i>
        </button>
        <input
          ref="fileInputRef"
          type="file"
          accept="image/jpeg,image/png,image/gif,image/webp"
          style="display: none"
          @change="handleFileSelect"
        />
      </footer>
    </section>

    <!-- 全局错误提示 -->
    <transition name="toast">
      <div v-if="errorMessage" class="apg-error-toast">
        <i class="fas fa-exclamation-circle"></i>
        {{ errorMessage }}
      </div>
    </transition>
  </div>
</template>

<script setup>
import { ref, computed, reactive, inject, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { wsBaseUrl, assetUrl, avatarUrl } from '@/js/common/app-asset.js'
import { onForeground } from '@/js/common/lifecycle.js'
import { syncGroupUnread } from './chat/groupStatus.js'
import AppGroupJoin from './AppGroupJoin.vue'

const view = ref('list') // 'list' | 'chat'

const groups = ref([])
const searchKeyword = ref('')
const currentGroup = ref(null)
const currentGroupId = ref(null)
const currentUserId = ref(null)
const currentGroupMemberCount = ref(0)
const messages = ref([])
const messageText = ref('')
const errorMessage = ref('')
const isLoading = ref(false)
const isLoadingMore = ref(false)
const socketConnected = ref(false)
const chatMessagesRef = ref(null)
const messageInputRef = ref(null)
const fileInputRef = ref(null)

/** 群聊管理弹层（加入 / 创建群） */
const showJoinGroup = ref(false)
function openJoinGroup() { showJoinGroup.value = true }

const unreadBadges = reactive({})
const avatarCache = reactive({})

const MAX_RECONNECT_ATTEMPTS = 5
const RECONNECT_DELAY = 3000
const PAGE_SIZE = 20

let socket = null
let currentUser = ''
let reconnectAttempts = 0
let hasMoreHistory = true
let lastDisplayedMessageId = null
let oldestMessageTime = null
let newestMessageTime = null
let isAtBottom = true
let scrollReady = false

/* ------------------- 通知声音 ------------------- */
const soundEnabled = ref(false)
const soundPanelVisible = ref(false)
const soundSetting = ref('off')
let audioContext = null
const soundOptions = [
  { value: 'chime', label: '清脆铃声' },
  { value: 'ding', label: '经典提示' },
  { value: 'soft', label: '柔和提示' },
  { value: 'off', label: '关闭声音' },
]

function initAudioContext() {
  if (!audioContext) {
    audioContext = new (window.AudioContext || window.webkitAudioContext)()
  }
  if (audioContext.state === 'suspended') audioContext.resume()
}

function playChime() {
  initAudioContext()
  const ctx = audioContext
  const now = ctx.currentTime
  const freqs = [880, 1108.73, 1318.51]
  freqs.forEach((freq, i) => {
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.type = 'sine'
    osc.frequency.value = freq
    gain.gain.setValueAtTime(0.3, now + i * 0.1)
    gain.gain.exponentialRampToValueAtTime(0.01, now + i * 0.1 + 0.3)
    osc.connect(gain)
    gain.connect(ctx.destination)
    osc.start(now + i * 0.1)
    osc.stop(now + i * 0.1 + 0.3)
  })
}

function playDing() {
  initAudioContext()
  const ctx = audioContext
  const now = ctx.currentTime
  const osc = ctx.createOscillator()
  const gain = ctx.createGain()
  osc.type = 'triangle'
  osc.frequency.setValueAtTime(800, now)
  osc.frequency.setValueAtTime(1000, now + 0.05)
  gain.gain.setValueAtTime(0.3, now)
  gain.gain.exponentialRampToValueAtTime(0.01, now + 0.4)
  osc.connect(gain)
  gain.connect(ctx.destination)
  osc.start(now)
  osc.stop(now + 0.4)
}

function playSoft() {
  initAudioContext()
  const ctx = audioContext
  const now = ctx.currentTime
  const osc = ctx.createOscillator()
  const gain = ctx.createGain()
  osc.type = 'sine'
  osc.frequency.setValueAtTime(600, now)
  osc.frequency.linearRampToValueAtTime(800, now + 0.15)
  gain.gain.setValueAtTime(0.2, now)
  gain.gain.exponentialRampToValueAtTime(0.01, now + 0.5)
  osc.connect(gain)
  gain.connect(ctx.destination)
  osc.start(now)
  osc.stop(now + 0.5)
}

function playMessageSound() {
  if (!soundEnabled.value) return
  switch (soundSetting.value) {
    case 'chime': playChime(); break
    case 'ding': playDing(); break
    case 'soft': playSoft(); break
  }
}

function previewSound(value) {
  const prevEnabled = soundEnabled.value
  const prevSetting = soundSetting.value
  soundEnabled.value = true
  soundSetting.value = value
  switch (value) {
    case 'chime': playChime(); break
    case 'ding': playDing(); break
    case 'soft': playSoft(); break
  }
  soundEnabled.value = prevEnabled
  soundSetting.value = prevSetting
}

function onSoundChange() {
  soundEnabled.value = soundSetting.value !== 'off'
  try {
    localStorage.setItem('eim_group_sound_setting', soundSetting.value)
    localStorage.setItem('eim_group_sound_enabled', soundEnabled.value ? '1' : '0')
  } catch (e) { /* ignore */ }
}

function toggleSoundPanel() {
  soundPanelVisible.value = !soundPanelVisible.value
}

function loadSoundSettings() {
  try {
    const saved = localStorage.getItem('eim_group_sound_setting')
    const enabled = localStorage.getItem('eim_group_sound_enabled')
    if (saved) soundSetting.value = saved
    if (enabled !== null) soundEnabled.value = enabled === '1'
  } catch (e) { /* ignore */ }
}

/* ------------------- 基础工具 ------------------- */
function getCurrentUsername() {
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

function sanitize(str) {
  if (!str) return ''
  const doc = new DOMParser().parseFromString(String(str), 'text/html')
  return doc.body.textContent || ''
}

function showError(msg) {
  errorMessage.value = msg
  setTimeout(() => { errorMessage.value = '' }, 3000)
}

function getAvatarLetter(name) {
  return name ? name.charAt(0).toUpperCase() : ''
}

function isSameDay(d1, d2) {
  return d1.getFullYear() === d2.getFullYear() &&
    d1.getMonth() === d2.getMonth() &&
    d1.getDate() === d2.getDate()
}

function isYesterday(date, now) {
  const y = new Date(now)
  y.setDate(y.getDate() - 1)
  return isSameDay(date, y)
}

function formatTime(timeString) {
  if (!timeString) return ''
  const d = new Date(timeString)
  const now = new Date()
  const hm = d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
  if (isSameDay(now, d)) return hm
  if (isYesterday(d, now)) return `昨天 ${hm}`
  if (now.getFullYear() === d.getFullYear()) return `${d.getMonth() + 1}月${d.getDate()}日 ${hm}`
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日 ${hm}`
}

function toLocalDateTimeString(date) {
  const p = (n) => String(n).padStart(2, '0')
  return `${date.getFullYear()}-${p(date.getMonth() + 1)}-${p(date.getDate())}` +
    `T${p(date.getHours())}:${p(date.getMinutes())}:${p(date.getSeconds())}`
}

function getDateDividerText(date) {
  const d = new Date(date)
  const now = new Date()
  if (isSameDay(now, d)) return '今天'
  if (isYesterday(d, now)) return '昨天'
  if (now.getFullYear() === d.getFullYear()) return `${d.getMonth() + 1}月${d.getDate()}日`
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日`
}

function shouldInsertDateDivider(list, date) {
  if (list.length === 0) return true
  const last = list[list.length - 1]
  if (last.type === 'divider') return false
  if (!last.timestamp) return false
  return !isSameDay(new Date(last.timestamp), new Date(date))
}

function buildImageUrl(tp) {
  if (!tp) return ''
  if (/^(https?:)?\/\//i.test(tp) || tp.startsWith('data:')) return tp
  return assetUrl(`uploads/${tp.replace(/^\/+/, '')}`)
}

async function fetchUserAvatar(username) {
  if (!username) return null
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const resp = await api.get(`/profile/by-username?username=${encodeURIComponent(username)}`)
    if (resp.ok) {
      const profile = await resp.json()
      // avatarUrl 会统一拼接 uploads/ 前缀；之前误用 buildImageUrl 导致双重 uploads/ 前缀而加载失败
      const url = avatarUrl(profile.avatar)
      avatarCache[username] = url
      return url
    }
  } catch (e) {
    console.error(`获取用户 ${username} 头像失败:`, e)
  }
  avatarCache[username] = null
  return null
}

/* ------------------- 消息 ------------------- */
function addSystemMessage(content, time) {
  messages.value.push({
    id: 'system-' + Date.now() + Math.random(),
    type: 'system',
    content: sanitize(content || ''),
    time: formatTime(time),
    timestamp: time ? new Date(time).getTime() : Date.now(),
  })
}

function addMessageToView(sender, content, time, messageId, tp, ipRegion, prepend = false) {
  if (!sender) return
  const msgDate = new Date(time)
  const isCurrentUser = sender === currentUser
  const msgObj = {
    id: messageId || Date.now() + Math.random(),
    tempId: messageId,
    type: isCurrentUser ? 'sent' : 'received',
    sender: sanitize(sender),
    content: sanitize(content || ''),
    imageUrl: null,
    imageLoading: false,
    time: formatTime(time),
    timestamp: msgDate.getTime(),
    ipRegion: ipRegion || '',
    avatarUrl: null,
    avatarLetter: getAvatarLetter(sender),
  }
  if (tp && typeof tp === 'string' && tp.trim() !== '') {
    msgObj.imageUrl = buildImageUrl(tp)
    msgObj.imageLoading = true
  }

  if (prepend) {
    const first = messages.value[0]
    let needDivider = true
    if (first) {
      if (first.type === 'divider') needDivider = false
      else if (first.timestamp && isSameDay(new Date(first.timestamp), msgDate)) needDivider = false
    }
    if (needDivider) {
      messages.value.unshift({ id: 'div-' + Date.now() + Math.random(), type: 'divider', text: getDateDividerText(msgDate) })
    }
    messages.value.unshift(msgObj)
  } else {
    if (shouldInsertDateDivider(messages.value, time)) {
      messages.value.push({ id: 'div-' + Date.now() + Math.random(), type: 'divider', text: getDateDividerText(msgDate) })
    }
    messages.value.push(msgObj)
  }

  fetchUserAvatar(sender).then((url) => {
    const idx = messages.value.findIndex((m) => String(m.id) === String(msgObj.id))
    if (idx > -1 && url) messages.value[idx].avatarUrl = url
  })
}

/* ------------------- 群列表 ------------------- */
const filteredGroups = computed(() => {
  if (!searchKeyword.value) return groups.value
  const kw = searchKeyword.value.toLowerCase()
  return groups.value.filter((g) => g.groupName.toLowerCase().includes(kw))
})

async function loadGroups() {
  try {
    const resp = await api.get('/group-chat/summary')
    if (!resp.ok) throw new Error('网络响应不正常')
    const data = await resp.json()
    groups.value = (data || []).map((g) => ({
      groupId: g.groupId,
      groupName: sanitize(g.groupName),
      memberCount: g.totalMembers || 0,
      description: sanitize(g.description || ''),
    }))
  } catch (error) {
    console.error('加载群聊列表失败:', error)
    showError('加载群聊列表失败')
  }
}

/** 加入/创建群成功后的列表刷新 */
async function reloadGroupList() {
  await loadGroups()
  syncGroupUnread()
}

function openChat(group) {
  view.value = 'chat'
  selectGroup(group)
}

function selectGroup(group) {
  currentGroup.value = group.groupName
  currentGroupId.value = group.groupId
  currentGroupMemberCount.value = group.memberCount || 0
  unreadBadges[group.groupId] = 0
  updateUnreadTotal()

  messages.value = []
  hasMoreHistory = true
  isLoading.value = false
  isLoadingMore.value = false
  oldestMessageTime = null
  newestMessageTime = null
  scrollReady = false

  joinGroup(group.groupId)
  loadChatHistory()
  scrollToBottom()

  setTimeout(() => { scrollReady = true }, 200)
}

function joinGroup(groupId) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    sendSocketMessage({ type: 'join', groupId })
  }
}

function updateUnreadTotal() {
  let total = 0
  for (const k in unreadBadges) total += unreadBadges[k] || 0
  syncGroupUnread(total)
}

/* ------------------- 历史分页（云端拉取） ------------------- */
async function loadChatHistory() {
  if (!currentGroup.value) return
  isLoading.value = true
  try {
    const resp = await api.get(`/group-chat/history/${currentGroupId.value}?page=0&size=${PAGE_SIZE}`)
    if (!resp.ok) throw new Error('网络响应不正常')
    const data = await resp.json()
    const msgs = data.content || []
    if (msgs.length > 0) {
      newestMessageTime = new Date(msgs[0].sentTime).toISOString()
      oldestMessageTime = new Date(msgs[msgs.length - 1].sentTime).toISOString()
      lastDisplayedMessageId = msgs[msgs.length - 1].id
      hasMoreHistory = data.hasNext === true || msgs.length === PAGE_SIZE
      const sorted = [...msgs].sort((a, b) => {
        const d = new Date(a.sentTime).getTime() - new Date(b.sentTime).getTime()
        return d !== 0 ? d : (a.id || 0) - (b.id || 0)
      })
      sorted.forEach((msg) => addMessageToView(msg.sender, msg.content || '', msg.sentTime, msg.id, msg.imagePath, msg.ipRegion))
    } else {
      hasMoreHistory = false
    }
  } catch (error) {
    console.error('加载群聊历史失败:', error)
    showError('加载群聊历史失败')
  } finally {
    isLoading.value = false
  }
}

async function loadOlderMessages() {
  if (!currentGroup.value || !oldestMessageTime || isLoadingMore.value || !hasMoreHistory) return
  isLoadingMore.value = true
  const container = chatMessagesRef.value
  const shBefore = container ? container.scrollHeight : 0
  const stBefore = container ? container.scrollTop : 0
  try {
    const beforeTime = encodeURIComponent(toLocalDateTimeString(new Date(oldestMessageTime)))
    const resp = await api.get(
      `/group-chat/history/${currentGroupId.value}/older?beforeTime=${beforeTime}&lastDisplayedId=${lastDisplayedMessageId}&size=${PAGE_SIZE}`
    )
    if (!resp.ok) throw new Error('网络响应不正常')
    const data = await resp.json()
    const msgs = data.content || []
    if (msgs.length > 0) {
      const sorted = [...msgs].sort((a, b) => {
        const d = new Date(a.sentTime).getTime() - new Date(b.sentTime).getTime()
        return d !== 0 ? d : (a.id || 0) - (b.id || 0)
      })
      for (let i = sorted.length - 1; i >= 0; i--) {
        addMessageToView(sorted[i].sender, sorted[i].content || '', sorted[i].sentTime, sorted[i].id, sorted[i].imagePath, sorted[i].ipRegion, true)
      }
      const last = msgs[msgs.length - 1]
      oldestMessageTime = new Date(last.sentTime).toISOString()
      lastDisplayedMessageId = last.id
      hasMoreHistory = data.hasMore === true || msgs.length === PAGE_SIZE
      nextTick(() => {
        if (container) container.scrollTop = stBefore + (container.scrollHeight - shBefore)
      })
    } else {
      hasMoreHistory = false
    }
  } catch (error) {
    console.error('加载更早消息失败:', error)
    showError('加载更早消息失败')
  } finally {
    isLoadingMore.value = false
  }
}

async function loadNewerMessages() {
  if (!currentGroup.value || !newestMessageTime || isLoading.value) return
  isLoading.value = true
  try {
    const afterTime = encodeURIComponent(toLocalDateTimeString(new Date(newestMessageTime)))
    const resp = await api.get(`/group-chat/history/${currentGroupId.value}/newer?afterTime=${afterTime}`)
    if (!resp.ok) throw new Error('网络响应不正常')
    const data = await resp.json()
    const msgs = data.content || []
    if (msgs.length > 0) {
      const sorted = [...msgs].sort((a, b) => {
        const d = new Date(a.sentTime).getTime() - new Date(b.sentTime).getTime()
        return d !== 0 ? d : (a.id || 0) - (b.id || 0)
      })
      sorted.forEach((msg) => addMessageToView(msg.sender, msg.content || '', msg.sentTime, msg.id, msg.imagePath, msg.ipRegion))
      newestMessageTime = new Date(sorted[sorted.length - 1].sentTime).toISOString()
    }
  } catch (error) {
    console.error('加载新消息失败:', error)
  } finally {
    isLoading.value = false
  }
}

function handleScroll() {
  const container = chatMessagesRef.value
  if (!container || !currentGroup.value || !scrollReady) return
  isAtBottom = container.scrollTop >= container.scrollHeight - container.clientHeight - 10
  if (container.scrollTop < 50 && hasMoreHistory && !isLoadingMore.value) {
    loadOlderMessages()
  }
}

function onImageLoad(event, msg) {
  event.target.style.opacity = '1'
  if (msg) msg.imageLoading = false
}

function onImageError(msg) {
  if (msg) msg.imageLoading = false
}

function scrollToBottom(smooth = true) {
  nextTick(() => {
    if (chatMessagesRef.value) {
      chatMessagesRef.value.scrollTo({ top: chatMessagesRef.value.scrollHeight, behavior: smooth ? 'smooth' : 'auto' })
    }
  })
}

/* ------------------- WebSocket ------------------- */
function wsUrl() {
  const token = getAccessToken()
  const base = wsBaseUrl()
  const publicIp = getCachedPublicIp()
  return `${base}/wss/group-chat?token=${encodeURIComponent(token || '')}` +
    (publicIp ? `&cip=${encodeURIComponent(publicIp)}` : '')
}

function initWebSocket() {
  if (socket) {
    try {
      const st = socket.readyState
      if (st === WebSocket.OPEN || st === WebSocket.CLOSING) socket.close(1000)
    } catch (e) { /* ignore */ }
    socket = null
  }
  if (!getAccessToken()) return

  socket = new WebSocket(wsUrl())

  socket.onopen = () => {
    reconnectAttempts = 0
    socketConnected.value = true
    if (currentGroupId.value) joinGroup(currentGroupId.value)
  }

  socket.onmessage = (event) => {
    try {
      const data = JSON.parse(event.data)
      const message = {
        ...data,
        sender: sanitize(data.sender),
        content: sanitize(data.content),
        groupId: data.groupId,
        imagePath: sanitize(data.imagePath || ''),
      }

      if (message.type === 'system') {
        if (message.groupId === currentGroupId.value) {
          addSystemMessage(message.content, message.sentTime)
          if (isAtBottom) scrollToBottom()
        }
        return
      }
      if (message.type === 'joined') return
      if (message.type === 'error') { showError(message.message || '操作失败'); return }
      if (message.type !== 'message') return

      if (message.sender === currentUser) {
        // 自己发的消息：用广播回填数据库 ID 与 IP 属地（clientId 匹配本地乐观渲染的消息）
        if (message.clientId) {
          const idx = messages.value.findIndex((m) => String(m.id) === String(message.clientId))
          if (idx > -1) {
            if (message.id) messages.value[idx].id = message.id
            if (message.ipRegion) messages.value[idx].ipRegion = message.ipRegion
          }
        }
        return
      }

      if (message.groupId === currentGroupId.value) {
        addMessageToView(message.sender, message.content, message.sentTime || new Date().toISOString(), message.id || Date.now(), message.imagePath, message.ipRegion)
        if (isAtBottom) scrollToBottom()
        playMessageSound()
      } else {
        unreadBadges[message.groupId] = (unreadBadges[message.groupId] || 0) + 1
        updateUnreadTotal()
        playMessageSound()
      }
    } catch (e) {
      console.error('解析群聊消息失败:', e, event.data)
    }
  }

  socket.onclose = (event) => {
    socketConnected.value = false
    if (event.code !== 1000 && reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
      const delay = RECONNECT_DELAY * Math.pow(2, reconnectAttempts)
      reconnectAttempts++
      setTimeout(() => { initWebSocket() }, delay)
    }
  }
  socket.onerror = () => { socketConnected.value = false }
}

function sendSocketMessage(message) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify(message))
  } else {
    showError('连接已断开，正在尝试重新连接...')
    initWebSocket()
  }
}

/* ------------------- 发送 ------------------- */
function sendMessage() {
  const content = messageText.value.trim()
  if (!content || !currentGroup.value) return
  const timestamp = new Date().toISOString()
  const messageId = Date.now()
  sendSocketMessage({
    type: 'message',
    groupId: currentGroupId.value,
    senderId: currentUserId.value,
    content,
    time: timestamp,
    clientId: messageId,
  })
  addMessageToView(currentUser, content, timestamp, messageId, undefined, '')
  messageText.value = ''
  scrollToBottom()
  nextTick(() => autoResize())
}

function onInputChange() { autoResize() }

function autoResize() {
  const el = messageInputRef.value
  if (!el) return
  el.style.height = 'auto'
  const lineHeight = parseFloat(getComputedStyle(el).lineHeight) || 22
  const maxHeight = lineHeight * 5
  el.style.height = Math.min(el.scrollHeight, maxHeight) + 'px'
  el.style.overflowY = el.scrollHeight > maxHeight ? 'auto' : 'hidden'
}

function triggerFileInput() { fileInputRef.value?.click() }

async function handleFileSelect(e) {
  const file = e.target.files[0]
  if (!file) return
  try {
    const validImageTypes = ['image/jpeg', 'image/png', 'image/gif', 'image/webp']
    if (!file.type || !validImageTypes.includes(file.type.toLowerCase())) {
      showError('仅支持以下图片格式: JPEG, PNG, GIF, WEBP')
      return
    }
    const maxSize = 20 * 1024 * 1024
    if (file.size > maxSize) {
      showError(`图片大小不能超过${maxSize / 1024 / 1024}MB`)
      return
    }
    const processedFile = await processImageFile(file)
    const response = await uploadChatImage(processedFile)
    if (response.success) {
      const timestamp = new Date().toISOString()
      const messageId = Date.now()
      sendSocketMessage({
        type: 'message',
        groupId: currentGroupId.value,
        senderId: currentUserId.value,
        content: '',
        imagePath: sanitize(response.path),
        time: timestamp,
        clientId: messageId,
      })
      addMessageToView(currentUser, '', timestamp, messageId, response.path, '')
      scrollToBottom()
    } else {
      showError(response.message || '图片上传失败')
    }
  } catch (error) {
    console.error('文件上传失败:', error)
    showError('图片上传失败: ' + (error.message || '未知错误'))
  } finally {
    e.target.value = ''
  }
}

function processImageFile(file) {
  return new Promise((resolve) => {
    if (file.size <= 2 * 1024 * 1024) { resolve(file); return }
    const img = new Image()
    const reader = new FileReader()
    reader.onload = (ev) => {
      img.src = ev.target.result
      img.onload = () => {
        const canvas = document.createElement('canvas')
        const ctx = canvas.getContext('2d')
        let width = img.width
        let height = img.height
        const maxDimension = 1024
        if (width > height && width > maxDimension) { height *= maxDimension / width; width = maxDimension }
        else if (height > maxDimension) { width *= maxDimension / height; height = maxDimension }
        canvas.width = width
        canvas.height = height
        ctx.drawImage(img, 0, 0, width, height)
        canvas.toBlob((blob) => {
          resolve(new File([blob], file.name, { type: 'image/jpeg', lastModified: Date.now() }))
        }, 'image/jpeg', 0.7)
      }
    }
    reader.readAsDataURL(file)
  })
}

async function uploadChatImage(file) {
  const formData = new FormData()
  formData.append('file', file)
  const resp = await api.post('/v1/files/upload-chat-image', formData)
  const result = await resp.json()
  if (!resp.ok) throw new Error(result.error || result.message || '上传失败')
  return { success: true, path: sanitize(result.path) }
}

/* ------------------- 外部指定打开群 ------------------- */
const chatTargetGroupName = inject('chatTargetGroupName', null)
watch([chatTargetGroupName, groups], ([newName, newGroups]) => {
  if (!newName || !newGroups || !newGroups.length) return
  const group = newGroups.find((g) => g.groupName === newName)
  if (group) {
    view.value = 'chat'
    selectGroup(group)
  }
})

/** 返回群列表视图（供 AppMain 返回键调用）；返回 true 表示“里面有聊天层被关闭” */
function goBack() {
  if (showJoinGroup.value) {
    showJoinGroup.value = false
    return true
  }
  if (view.value === 'chat') {
    view.value = 'list'
    return true
  }
  return false
}

/* ------------------- 生命周期 ------------------- */
let offForeground = null

async function initComponent() {
  currentUser = getCurrentUsername()
  try {
    const profileResp = await api.get('/profile')
    if (profileResp.ok) {
      const profile = await profileResp.json()
      currentUserId.value = profile.id
    }
  } catch (e) {
    console.error('获取用户信息失败:', e)
  }
  await loadGroups()
  initWebSocket()
}

onMounted(async () => {
  await initComponent()
  offForeground = onForeground(() => {
    // 切后台后 WebView 挂起，socket 可能「表面 OPEN 实际已死」，回前台一律重建
    const st = socket ? socket.readyState : WebSocket.CLOSED
    if (st !== WebSocket.OPEN) {
      initWebSocket()
    }
  })
})

onUnmounted(() => {
  if (offForeground) offForeground()
  try { if (socket) socket.close(1000) } catch (e) { /* ignore */ }
  socket = null
  if (audioContext) { try { audioContext.close() } catch (e) { /* ignore */ } audioContext = null }
})

defineExpose({ goBack })
</script>

<style scoped>
/* ============================ 容器 ============================ */
.app-group {
  position: relative;
  height: 100%;
  width: 100%;
  background: #f0f2f5;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

/* ============================ 群列表 ============================ */
.apglist {
  display: flex;
  flex-direction: column;
  height: 100%;
  width: 100%;
  background: #fff;
}
.apglist-top {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  border-bottom: 1px solid #f0f2f5;
}
.apglist-search {
  flex: 1;
  position: relative;
}
.apglist-search i {
  position: absolute;
  left: 12px;
  top: 50%;
  transform: translateY(-50%);
  color: #9aa3b2;
  font-size: 13px;
  pointer-events: none;
}
.apglist-search-input {
  width: 100%;
  padding: 9px 12px 9px 34px;
  border: none;
  border-radius: 10px;
  background: #f2f5f9;
  outline: none;
  font-size: 14px;
  color: #1f2937;
}
.apglist-search-input::placeholder { color: #9aa3b2; }
.apglist-sound {
  width: 36px;
  height: 36px;
  border: none;
  border-radius: 50%;
  background: #f2f5f9;
  color: #34a853;
  font-size: 15px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.apglist-sound.is-off { color: #9aa3b2; }
.apglist-add {
  width: 36px;
  height: 36px;
  border: none;
  border-radius: 50%;
  background: #e6f0ff;
  color: #3b82f6;
  font-size: 15px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.apglist-add:active { background: #d3e4ff; }

.apglist-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  list-style: none;
  margin: 0;
  padding: 0;
}
.apglist-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  cursor: pointer;
  transition: background 0.15s;
}
.apglist-item:active { background: #f2f5f9; }
.apglist-avatar {
  width: 46px;
  height: 46px;
  border-radius: 12px;
  flex-shrink: 0;
  background: linear-gradient(135deg, #34a853, #0f9d58);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 18px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
}
.apglist-meta {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}
.apglist-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.apglist-name {
  font-weight: 600;
  font-size: 15px;
  color: #1f2937;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.apglist-badge {
  min-width: 20px;
  height: 20px;
  padding: 0 6px;
  border-radius: 10px;
  background: #f5573e;
  color: #fff;
  font-size: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}
.apglist-sub {
  font-size: 12px;
  color: #9aa3b2;
  margin-top: 2px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.apglist-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 44px 20px;
  color: #9aa3b2;
}
.apglist-empty i { font-size: 38px; margin-bottom: 12px; opacity: 0.5; }
.apglist-empty p { font-size: 14px; margin: 0; }

/* 通知声音面板 */
.apglist-soundpanel {
  position: absolute;
  left: 10px;
  right: 10px;
  bottom: calc(10px + env(safe-area-inset-bottom, 0px));
  background: #fff;
  border-radius: 14px;
  box-shadow: 0 6px 24px rgba(15, 23, 42, 0.16);
  padding: 14px;
  z-index: 60;
}
.apglist-soundpanel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
  font-weight: 600;
  font-size: 14px;
  color: #1f2937;
}
.apglist-close {
  width: 30px;
  height: 30px;
  border: none;
  background: transparent;
  border-radius: 50%;
  color: #64748b;
  display: flex;
  align-items: center;
  justify-content: center;
}
.apglist-soundopts { display: flex; flex-direction: column; gap: 2px; }
.apglist-soundopt {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 10px;
  cursor: pointer;
}
.apglist-soundopt.selected { background: #e8f4e8; }
.apglist-soundopt input[type="radio"] { accent-color: #34a853; }
.apglist-soundlabel { flex: 1; font-size: 14px; color: #1f2937; }
.apglist-preview {
  width: 32px;
  height: 32px;
  border: none;
  border-radius: 50%;
  background: #f2f5f9;
  color: #64748b;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
}
.gcslide-up-enter-active, .gcslide-up-leave-active { transition: all 0.2s ease; }
.gcslide-up-enter-from, .gcslide-up-leave-to { opacity: 0; transform: translateY(16px); }

/* ============================ 群聊聊天视图 ============================ */
.apgchat {
  display: flex;
  flex-direction: column;
  height: 100%;
  width: 100%;
  background: linear-gradient(180deg, #f6f7f9, #f0f2f5);
}
.apgchat-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 8px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
}
.apgchat-back {
  width: 38px;
  height: 38px;
  border: none;
  background: transparent;
  border-radius: 50%;
  color: #3b82f6;
  font-size: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.apgchat-head-info { flex: 1; min-width: 0; }
.apgchat-title {
  font-weight: 600;
  font-size: 16px;
  color: #1f2937;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.apgchat-sub {
  font-size: 12px;
  color: #64748b;
  display: flex;
  align-items: center;
  gap: 5px;
  margin-top: 1px;
}
.apgchat-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  display: inline-block;
}
.apgchat-dot.online { background: #34a853; box-shadow: 0 0 4px rgba(52, 168, 83, 0.4); }
.apgchat-dot.offline { background: #fbbc04; }

.apgchat-msg-wrap {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 14px 12px;
}
.apgchat-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 14px;
  color: #9aa3b2;
  font-size: 12px;
  gap: 8px;
}
.apgchat-divider {
  text-align: center;
  margin: 14px 0;
}
.apgchat-divider span { background: #eef0f4; padding: 3px 12px; border-radius: 10px; font-size: 11px; color: #9aa3b2; }
.apgchat-system {
  display: flex;
  justify-content: center;
  padding: 6px 10px;
  margin-bottom: 8px;
}
.apgchat-system span { background: rgba(0, 0, 0, 0.05); color: #6b7280; font-size: 12px; padding: 4px 14px; border-radius: 10px; max-width: 80%; text-align: center; line-height: 1.6; }

.apgchat-msg {
  display: flex;
  align-items: flex-end;
  margin-bottom: 12px;
  gap: 8px;
  flex-wrap: wrap;
}
.apgchat-msg.is-sent { flex-direction: row-reverse; }
.apgchat-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  flex-shrink: 0;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: #fff;
  font-weight: 600;
  font-size: 13px;
}
.apgchat-avatar img { width: 100%; height: 100%; object-fit: cover; }
.apgchat-bubble-wrap { max-width: 72%; }
.apgchat-bubble {
  position: relative;
  padding: 9px 12px;
  border-radius: 14px;
  line-height: 1.5;
  word-break: break-word;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.06);
}
.apgchat-bubble.sent {
  background: linear-gradient(135deg, #3b82f6, #60a5fa);
  color: #fff;
  border-bottom-right-radius: 4px;
}
.apgchat-bubble.received {
  background: #fff;
  color: #1f2937;
  border-bottom-left-radius: 4px;
}
.apgchat-sender {
  font-size: 11px;
  font-weight: 600;
  color: #3b82f6;
  margin-bottom: 3px;
}
.apgchat-text { font-size: 14px; line-height: 1.55; }
.apgchat-time { font-size: 11px; margin-top: 4px; opacity: 0.8; }
.apgchat-bubble.sent .apgchat-time { color: rgba(255, 255, 255, 0.85); text-align: right; }
.apgchat-bubble.received .apgchat-time { color: #9aa3b2; }
.apgchat-ip {
  width: 100%;
  font-size: 11px;
  color: #9aa3b2;
  margin-bottom: 1px;
  padding: 0 2px;
}
.apgchat-msg.is-sent .apgchat-ip { text-align: right; }

.apgchat-img {
  position: relative;
  margin: 3px 0;
  border-radius: 10px;
  overflow: hidden;
  max-width: 240px;
}
.apgchat-img img {
  width: 100%;
  max-height: 240px;
  display: block;
  object-fit: cover;
  border-radius: 10px;
  opacity: 0;
  transition: opacity 0.3s;
}
.apgchat-img.is-loading { min-height: 80px; min-width: 120px; background: rgba(0, 0, 0, 0.05); display: flex; align-items: center; justify-content: center; }
.apgchat-img-loading { position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; color: #64748b; }
.spinner {
  width: 22px;
  height: 22px;
  border: 2px solid rgba(59, 130, 246, 0.2);
  border-top-color: #3b82f6;
  border-radius: 50%;
  animation: apgSpin 0.8s linear infinite;
}
@keyframes apgSpin { to { transform: rotate(360deg); } }

.apgchat-inputbar {
  flex: 0 0 auto;
  position: relative;
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 8px 10px;
  padding-bottom: calc(8px + env(safe-area-inset-bottom, 0px));
  background: #fff;
  border-top: 1px solid #eef2f7;
}
.apgchat-tool {
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
  border: none;
  border-radius: 50%;
  background: #eef2f7;
  color: #64748b;
  font-size: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.apgchat-input {
  flex: 1;
  min-height: 40px;
  max-height: 110px;
  border: none;
  resize: none;
  overflow-y: hidden;
  outline: none;
  background: #f2f5f9;
  border-radius: 12px;
  padding: 10px 12px;
  font-size: 14px;
  line-height: 1.5;
  font-family: inherit;
  color: #1f2937;
}
.apgchat-send {
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
  border: none;
  border-radius: 12px;
  background: linear-gradient(135deg, #3b82f6, #60a5fa);
  color: #fff;
  font-size: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 2px 8px rgba(59, 130, 246, 0.25);
}
.apgchat-send:disabled { background: #c4d3f0; box-shadow: none; }

/* 错误提示 */
.apg-error-toast {
  position: fixed;
  top: 24px;
  left: 50%;
  transform: translateX(-50%);
  background: #f5573e;
  color: #fff;
  padding: 10px 20px;
  border-radius: 10px;
  font-size: 13px;
  box-shadow: 0 4px 16px rgba(245, 87, 62, 0.3);
  z-index: 2000;
  display: flex;
  align-items: center;
  gap: 8px;
  white-space: nowrap;
}
.toast-enter-active { animation: apgToast 0.25s ease; }
.toast-leave-active { animation: apgToast 0.25s ease reverse; }
@keyframes apgToast {
  from { opacity: 0; transform: translate(-50%, -16px); }
  to { opacity: 1; transform: translate(-50%, 0); }
}

/* 非全屏容器（兜底：直接作为页面时占满可视区） */
@media (min-width: 768px) {
  .app-group { height: 100vh; }
}
</style>