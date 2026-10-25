<template>
  <div class="app-private" :class="{ 'view-chat': view === 'chat' }">
    <!-- ============================ 列表视图 ============================ -->
    <section v-if="view === 'list'" class="aplist">
      <div class="aplist-search">
        <i class="fas fa-magnifying-glass"></i>
        <input
          v-model="searchKeyword"
          type="text"
          placeholder="搜索好友"
          class="aplist-search-input"
        />
        <button
          class="aplist-sound"
          :class="{ 'is-off': !soundEnabled }"
          @click="toggleSoundPanel"
          :aria-label="soundEnabled ? '消息通知已开启' : '消息通知已关闭'"
        >
          <i :class="soundEnabled ? 'fas fa-volume-up' : 'fas fa-volume-mute'"></i>
        </button>
        <button class="aplist-add" @click="showAddFriend = true" aria-label="添加好友">
          <i class="fas fa-user-plus"></i>
        </button>
      </div>

      <AppFriendSearch v-if="showAddFriend" @close="showAddFriend = false" />

      <!-- 通知声音设置面板 -->
      <transition name="gcslide-up">
        <div v-if="soundPanelVisible" class="aplist-soundpanel" @click.stop>
          <div class="aplist-soundpanel-head">
            <span>消息通知声音</span>
            <button class="aplist-close" @click="soundPanelVisible = false">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <div class="aplist-soundopts">
            <label
              v-for="opt in soundOptions"
              :key="opt.value"
              class="aplist-soundopt"
              :class="{ selected: soundSetting === opt.value }"
            >
              <input type="radio" :value="opt.value" v-model="soundSetting" @change="onSoundChange" />
              <span class="aplist-soundlabel">{{ opt.label }}</span>
              <button
                v-if="opt.value !== 'off'"
                class="aplist-preview"
                @click.prevent="previewSound(opt.value)"
                aria-label="试听"
              >
                <i class="fas fa-play"></i>
              </button>
            </label>
          </div>
        </div>
      </transition>

      <ul class="aplist-scroll">
        <li
          v-for="c in sortedContacts"
          :key="c.username"
          class="aplist-item"
          @click="openChat(c)"
        >
          <div class="aplist-avatar" :style="getAvatarStyle(c.username)">
            <img
              v-if="avatarCache[c.username]"
              :src="avatarCache[c.username]"
              alt=""
              class="aplist-avatar-img"
              @error="onAvatarErrored(c.username)"
            />
            <span v-else class="aplist-avatar-letter">{{ getAvatarLetter(c.username) }}</span>
            <span
              class="aplist-avatar-dot"
              :class="{ 'is-online': c.online }"
            ></span>
          </div>
          <div class="aplist-meta">
            <div class="aplist-row">
              <span class="aplist-name">{{ c.username }}</span>
              <span class="aplist-time">{{ c.lastMessageTime }}</span>
            </div>
            <div class="aplist-row">
              <span class="aplist-msg">{{ c.lastMessage || '开始聊天吧' }}</span>
              <span v-if="(unreadCounts[c.username] || 0) > 0" class="aplist-badge">
                {{ unreadCounts[c.username] > 99 ? '99+' : unreadCounts[c.username] }}
              </span>
            </div>
          </div>
        </li>
        <li v-if="!sortedContacts.length" class="aplist-empty">
          {{ searchKeyword ? '没有匹配的好友' : '暂无好友，先添加一个吧' }}
        </li>
      </ul>
    </section>

    <!-- ============================ 聊天视图 ============================ -->
    <section v-else class="apchat">
      <header class="apchat-head">
        <button class="apchat-back" @click="goBack()" aria-label="返回列表">
          <i class="fas fa-arrow-left"></i>
        </button>
        <div class="apchat-head-info">
          <div class="apchat-title">{{ currentContact }}</div>
          <div class="apchat-sub" v-if="currentContact">
            {{ isTyping ? '正在输入…' : currentContactOnline ? '在线' : '离线' }}
          </div>
        </div>
      </header>

      <div
        ref="chatMessagesRef"
        class="apchat-msg-wrap"
        @scroll.passive="handleScroll"
      >
        <div v-if="isLoading && !messages.length" class="apchat-loading">加载中…</div>

        <template v-for="(msg, index) in messages" :key="msg.id">
          <!-- 日期分隔 -->
          <div v-if="msg.type === 'divider'" class="apchat-divider">{{ msg.text }}</div>

          <div
            v-else
            class="apchat-msg"
            :class="msg.type === 'sent' ? 'is-sent' : 'is-received'"
            @touchstart="startRecallPress(msg, $event)"
            @touchend="clearRecallPress"
            @touchcancel="clearRecallPress"
          >
            <div class="apchat-avatar" v-if="msg.type === 'received'">
              <img v-if="avatarCache[msg.sender]" :src="avatarCache[msg.sender]" alt="" />
              <span v-else>{{ getAvatarLetter(msg.sender) }}</span>
            </div>

            <div class="apchat-bubble-wrap">
              <div class="apchat-bubble" :class="{ 'is-with-img': !!msg.imageUrl }">
                <!-- 撤回 -->
                <span v-if="msg.recalled" class="apchat-recalled">
                  {{ msg.recalledText || '消息已撤回' }}
                </span>
                <!-- 图片 -->
                <div v-else-if="msg.imageUrl" class="apchat-img" :class="{ 'is-loading': msg.imageLoading }">
                  <img
                    :src="msg.imageUrl"
                    alt="图片消息"
                    loading="lazy"
                    @load="onImageLoad($event, msg)"
                    @error="onImageError($event, msg)"
                  />
                  <div v-if="msg.imageLoading" class="apchat-img-loading">
                    <span class="spinner"></span>
                  </div>
                </div>
                <!-- 文本 -->
                <span v-else class="apchat-text">{{ msg.content }}</span>
              </div>

              <div class="apchat-bubble-meta" v-if="!msg.recalled">
                <span v-if="msg.ipRegion" class="apchat-ip">{{ msg.ipRegion }}</span>
                <span class="apchat-time">{{ msg.time }}</span>
                <template v-if="msg.type === 'sent'">
                  <span
                    class="apchat-status"
                    :class="{ 'is-read': msg.isRead }"
                    :title="msg.isRead ? '已读' : '已送达'"
                  >
                    <i v-if="msg.isRead" class="fas fa-check-double"></i>
                    <template v-else><i class="fas fa-check"></i> 已送达</template>
                  </span>
                </template>
              </div>
            </div>
          </div>
        </template>
      </div>

      <footer class="apchat-inputbar">
        <button class="apchat-tool" @click="triggerFileInput" aria-label="发送图片">
          <i class="fas fa-image"></i>
        </button>
        <textarea
          ref="messageInputRef"
          v-model="messageText"
          class="apchat-input"
          rows="1"
          placeholder="输入消息…"
          @input="onInputChange"
          @keydown.enter.exact.prevent="sendMessage"
        ></textarea>
        <button
          class="apchat-send"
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

    <!-- 撤回确认 -->
    <transition name="rafade">
      <div v-if="recallTarget" class="amask" @click="recallTarget = null">
        <div class="arecall" @click.stop>
          <p class="arecall-tip">撤回该条消息？</p>
          <div class="arecall-actions">
            <button class="arecall-btn" @click="recallTarget = null">取消</button>
            <button class="arecall-btn is-danger" @click="doRecall">撤回</button>
          </div>
        </div>
      </div>
    </transition>

    <transition name="toast">
      <div v-if="errorMessage" class="atoast">{{ errorMessage }}</div>
    </transition>
  </div>
</template>

<script setup>
import { ref, computed, reactive, inject, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { wsBaseUrl, avatarUrl, assetUrl } from '@/js/common/app-asset.js'
import { onForeground } from '@/js/common/lifecycle.js'
import { syncPrivateUnread } from './chat/privateStatus.js'
import AppFriendSearch from './AppFriendSearch.vue'

const MAX_RECONNECT_ATTEMPTS = 5
const RECONNECT_DELAY = 3000
const PAGE_SIZE = 20
const RECALL_TIME_LIMIT = 2 * 60 * 1000

/* ============================ 数据 ============================ */
const view = ref('list') // 'list' | 'chat'
const contacts = ref([])
const searchKeyword = ref('')
const showAddFriend = ref(false)
const currentContact = ref(null)
const currentContactId = ref(null)
const currentUserId = ref(null)
const currentContactOnline = ref(false)
const messages = ref([])
const messageText = ref('')
const isTyping = ref(false)
const errorMessage = ref('')
const isLoading = ref(false)
const isLoadingMore = ref(false)
const chatMessagesRef = ref(null)
const fileInputRef = ref(null)
const messageInputRef = ref(null)
const avatarCache = reactive({})
const unreadCounts = reactive({})
const recallTarget = ref(null)

let socket = null
let currentUser = ''
let reconnectAttempts = 0
let typingTimeout = null
let hasMoreHistory = true
let lastDisplayedMessageId = null
let oldestMessageTime = null
let newestMessageTime = null
let longPressTimer = null

/* 未读总数 → 同步给 AppMain 的 Tab 红点 */
watch(
  () => Object.values(unreadCounts).reduce((sum, n) => sum + (Number(n) || 0), 0),
  (total) => syncPrivateUnread(total),
  { immediate: true }
)

/* ============================ 用户 / 会话 ============================ */
function sanitize(str) {
  if (!str) return ''
  return window.DOMPurify ? window.DOMPurify.sanitize(String(str)) : String(str)
}

function getCurrentUsername() {
  const token = getAccessToken()
  if (!token) return ''
  try {
    const payload = token.split('.')[1]
    const decoded = JSON.parse(atob(payload))
    return decoded.sub || ''
  } catch (e) {
    return ''
  }
}

function getAvatarLetter(username) {
  return username ? username.charAt(0).toUpperCase() : ''
}

function getAvatarStyle(username) {
  if (avatarCache[username]) {
    return {
      backgroundImage: `url(${avatarCache[username]})`,
      backgroundSize: 'cover',
      backgroundPosition: 'center',
    }
  }
  return {}
}

async function fetchUserAvatar(username) {
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const resp = await api.get(`/profile/by-username?username=${encodeURIComponent(username)}`)
    if (resp.ok) {
      const profile = await resp.json()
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

function onAvatarErrored(username) {
  avatarCache[username] = null
}

/* ============================ 列表 ============================ */
const filteredContacts = computed(() => {
  if (!searchKeyword.value) return contacts.value
  const kw = searchKeyword.value.toLowerCase()
  return contacts.value.filter((c) => c.username.toLowerCase().includes(kw))
})

const sortedContacts = computed(() => {
  const list = [...filteredContacts.value]
  list.sort((a, b) => {
    const aUnread = unreadCounts[a.username] || 0
    const bUnread = unreadCounts[b.username] || 0
    if (aUnread > 0 && bUnread === 0) return -1
    if (bUnread > 0 && aUnread === 0) return 1
    if (a.online && !b.online) return -1
    if (!a.online && b.online) return 1
    return a.username.localeCompare(b.username)
  })
  return list
})

async function loadContacts() {
  try {
    const resp = await api.post('/v1/contacts/list', {})
    if (!resp.ok) throw new Error('网络响应不正常')
    const data = await resp.json()
    contacts.value = (data || []).map((c) => ({
      ...c,
      username: sanitize(c.username),
      lastMessage: '',
      lastMessageTime: '',
    }))
    contacts.value.forEach((c) => fetchUserAvatar(c.username))
    await updateUnreadBadges()
  } catch (e) {
    console.error('加载联系人失败:', e)
    showError('加载联系人失败')
  }
}

function updateContactLastMessage(username, content, time) {
  const contact = contacts.value.find((c) => c.username === username)
  if (contact) {
    contact.lastMessage = content || '[图片]'
    contact.lastMessageTime = formatTime(time)
    if (currentContact.value !== username) {
      if (!unreadCounts[username]) unreadCounts[username] = 0
      unreadCounts[username]++
    }
  }
}

function updateContactStatus(username, online) {
  const contact = contacts.value.find((c) => c.username === username)
  if (contact) contact.online = online
}

async function updateUnreadBadges() {
  try {
    const resp = await api.get('/v1/private-messages/unread-counts')
    if (resp.ok) {
      const counts = await resp.json()
      Object.entries(counts).forEach(([contact, count]) => {
        unreadCounts[contact] = Number(count) || 0
      })
    }
  } catch (e) {
    console.error('获取未读消息计数失败:', e)
  }
}

function openChat(contact) {
  view.value = 'chat'
  selectContact(contact)
}

/* 外部指定打开某个会话（AppMain 导航或其它入口） */
const chatTargetUser = inject('chatTargetUser', null)
watch([chatTargetUser, contacts], ([newUser, newContacts]) => {
  if (!newUser || !newContacts || !newContacts.length) return
  const contact = newContacts.find((c) => c.username === newUser)
  if (contact) {
    view.value = 'chat'
    selectContact(contact)
  }
})

/** 返回列表视图（供 AppMain 返回键调用）；返回 true 表示“里面有聊天层被关闭” */
function goBack() {
  if (showAddFriend.value) {
    showAddFriend.value = false
    return true
  }
  if (view.value === 'chat') {
    view.value = 'list'
    clearTimeout(longPressTimer)
    recallTarget.value = null
    return true
  }
  return false
}

/* ============================ 时间 / 消息 ============================ */
function isSameDay(d1, d2) {
  return (
    d1.getFullYear() === d2.getFullYear() &&
    d1.getMonth() === d2.getMonth() &&
    d1.getDate() === d2.getDate()
  )
}

function isYesterday(date, now) {
  const yesterday = new Date(now)
  yesterday.setDate(yesterday.getDate() - 1)
  return isSameDay(date, yesterday)
}

function formatTime(timeString) {
  const now = new Date()
  const d = new Date(timeString)
  if (isSameDay(now, d)) {
    return d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
  } else if (formatYesterday(d, now)) {
    return `昨天 ${d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
  } else if (now.getFullYear() === d.getFullYear()) {
    return `${d.getMonth() + 1}月${d.getDate()}日 ${d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
  }
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日 ${d.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
}

function formatYesterday(date, now) {
  const yesterday = new Date(now)
  yesterday.setDate(yesterday.getDate() - 1)
  return isSameDay(date, yesterday)
}

function toLocalDateTimeString(date) {
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  const hours = String(date.getHours()).padStart(2, '0')
  const minutes = String(date.getMinutes()).padStart(2, '0')
  const seconds = String(date.getSeconds()).padStart(2, '0')
  return `${year}-${month}-${day}T${hours}:${minutes}:${seconds}`
}

function getDateDividerText(date) {
  const now = new Date()
  const d = new Date(date)
  if (isSameDay(now, d)) return '今天'
  if (isYesterday(d, now)) return '昨天'
  if (now.getFullYear() === d.getFullYear()) return `${d.getMonth() + 1}月${d.getDate()}日`
  return `${d.getFullYear()}年${d.getMonth() + 1}月${d.getDate()}日`
}

function shouldInsertDateDivider(list, date) {
  if (list.length === 0) return true
  const lastMsg = list[list.length - 1]
  if (lastMsg.type === 'divider') return false
  if (!lastMsg.timestamp) return false
  return !isSameDay(new Date(lastMsg.timestamp), new Date(date))
}

function buildImageUrl(tp) {
  if (!tp) return ''
  if (/^(https?:)?\/\//i.test(tp) || tp.startsWith('data:')) return tp
  return assetUrl(`uploads/${tp.replace(/^\/+/, '')}`)
}

function addMessageToView(sender, content, time, isRead, messageId, tp, ipRegion, prepend = false) {
  const msgDate = new Date(time)
  const isCurrentUser = sender === currentUser
  const msgObj = {
    id: messageId || Date.now(),
    tempId: messageId,
    type: isCurrentUser ? 'sent' : 'received',
    sender,
    content: sanitize(content || ''),
    imageUrl: null,
    imageLoading: false,
    time: formatTime(time),
    isRead: isRead || false,
    recalled: false,
    recalledText: '',
    ipRegion: ipRegion || '',
    timestamp: msgDate.getTime(),
  }
  if (tp && typeof tp === 'string' && tp.trim() !== '') {
    msgObj.imageUrl = buildImageUrl(tp)
    msgObj.imageLoading = true
  }

  if (prepend) {
    const firstMsg = messages.value[0]
    let needDivider = true
    if (firstMsg) {
      if (firstMsg.type === 'divider') needDivider = false
      else if (firstMsg.timestamp && isSameDay(new Date(firstMsg.timestamp), msgDate)) needDivider = false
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
}

function scrollToBottom(smooth = true) {
  nextTick(() => {
    if (chatMessagesRef.value) {
      chatMessagesRef.value.scrollTo({ top: chatMessagesRef.value.scrollHeight, behavior: smooth ? 'smooth' : 'auto' })
    }
  })
}

function showError(msg) {
  errorMessage.value = msg
  setTimeout(() => { errorMessage.value = '' }, 3000)
}

/* ============================ 会话打开 / 分页 ============================ */
async function selectContact(contact) {
  currentContact.value = contact.username
  currentContactId.value = contact.id || null
  currentContactOnline.value = contact.online
  await fetchUserAvatar(contact.username)

  if (!currentContactId.value) {
    try {
      const resp = await api.get(`/profile/by-username?username=${encodeURIComponent(contact.username)}`)
      if (resp.ok) {
        const profile = await resp.json()
        currentContactId.value = profile.id
        contact.id = profile.id
      }
    } catch (e) { /* ignore */ }
  }

  messages.value = []
  hasMoreHistory = true
  isLoading.value = false
  oldestMessageTime = null
  newestMessageTime = null

  await loadChatHistory(currentContactId.value)

  // 打开会话即把「对方发给我的」标记已读；发送方重载历史即可看到「已读」。
  // （之前用 WS type=mark_as_read，后端不处理，导致已读从未生效）
  markAllAsRead(currentContactId.value)
  unreadCounts[contact.username] = 0
  scrollToBottom()
}

async function loadChatHistory(contactId) {
  if (!contactId) return
  isLoading.value = true
  try {
    const resp = await api.get(`/v1/private-messages/history?contactId=${contactId}&page=0&size=${PAGE_SIZE}`)
    if (!resp.ok) throw new Error('网络响应不正常')
    const data = await resp.json()
    const msgs = data.content || []
    const sorted = [...msgs].sort((a, b) => {
      const ta = new Date(a.sentTime).getTime()
      const tb = new Date(b.sentTime).getTime()
      return ta !== tb ? ta - tb : (a.id || 0) - (b.id || 0)
    })
    sorted.forEach((m) => {
      addMessageToView(sanitize(m.sender), m.content || '', m.sentTime, m.isRead, m.id, m.tp, m.ipRegion)
    })
    if (msgs.length > 0) {
      newestMessageTime = new Date(msgs[0].sentTime).toISOString()
      oldestMessageTime = new Date(msgs[msgs.length - 1].sentTime).toISOString()
      lastDisplayedMessageId = msgs[msgs.length - 1].id
      hasMoreHistory = data.hasNext || msgs.length === PAGE_SIZE
      // 列表摘要回填该会话最新一条
      const newest = msgs[0]
      updateContactLastMessage(sanitize(newest.sender), newest.tp ? '[图片]' : (newest.content || ''), newest.sentTime)
      unreadCounts[currentContact.value] = 0
    } else {
      hasMoreHistory = false
    }
  } catch (e) {
    console.error('加载历史消息失败:', e)
    showError('加载历史消息失败')
  } finally {
    isLoading.value = false
  }
}

async function loadOlderMessages() {
  if (!currentContact.value || !oldestMessageTime || isLoadingMore.value || !hasMoreHistory) return
  isLoadingMore.value = true

  const container = chatMessagesRef.value
  const scrollHeightBefore = container ? container.scrollHeight : 0
  const scrollTopBefore = container ? container.scrollTop : 0

  try {
    const beforeTime = encodeURIComponent(toLocalDateTimeString(new Date(oldestMessageTime)))
    const resp = await api.get(
      `/v1/private-messages/history/older?contactId=${currentContactId.value}` +
      `&beforeTime=${beforeTime}&lastDisplayedId=${lastDisplayedMessageId}&size=${PAGE_SIZE}`
    )
    if (!resp.ok) throw new Error('网络响应不正常')
    const data = await resp.json()
    const msgs = data.content || []
    if (msgs.length > 0) {
      const sorted = [...msgs].sort((a, b) => {
        const ta = new Date(a.sentTime).getTime()
        const tb = new Date(b.sentTime).getTime()
        return ta !== tb ? ta - tb : (a.id || 0) - (b.id || 0)
      })
      for (let i = sorted.length - 1; i >= 0; i--) {
        const m = sorted[i]
        addMessageToView(sanitize(m.sender), m.content || '', m.sentTime, m.isRead, m.id, m.tp, m.ipRegion, true)
      }
      const lastMsg = msgs[msgs.length - 1]
      oldestMessageTime = new Date(lastMsg.sentTime).toISOString()
      lastDisplayedMessageId = lastMsg.id
      hasMoreHistory = data.hasMore || msgs.length === PAGE_SIZE

      nextTick(() => {
        if (container) {
          const scrollHeightAfter = container.scrollHeight
          container.scrollTop = scrollTopBefore + (scrollHeightAfter - scrollHeightBefore)
        }
      })
    }
  } catch (e) {
    console.error('加载历史消息失败:', e)
    showError('加载历史消息失败')
  } finally {
    isLoadingMore.value = false
  }
}

function handleScroll() {
  const container = chatMessagesRef.value
  if (!container || !currentContact.value) return
  if (container.scrollTop < 50 && hasMoreHistory && !isLoadingMore.value) {
    loadOlderMessages()
  }
}

/* ============================ 撤回 ============================ */
function canRecall(msg) {
  return (
    msg.type === 'sent' &&
    !msg.recalled &&
    msg.timestamp &&
    Date.now() - msg.timestamp <= RECALL_TIME_LIMIT
  )
}

function startRecallPress(msg, e) {
  clearTimeout(longPressTimer)
  if (!canRecall(msg)) return
  longPressTimer = setTimeout(() => {
    // 轻触长按约 0.5s 弹出撤回确认
    if (socket && socket.readyState === WebSocket.OPEN) recallTarget.value = msg
  }, 500)
}

function clearRecallPress() {
  clearTimeout(longPressTimer)
}

function doRecall() {
  const msg = recallTarget.value
  recallTarget.value = null
  if (!msg) return
  msg.recalled = true
  msg.recalledText = '你撤回了一条消息'
  sendSocketMessage({
    type: 'recall',
    messageId: msg.id,
    // 后端 handleRecall 读的是 receiver 字段（ownerUsername 无效，会导致静默失败）
    receiver: currentContact.value,
    senderId: currentUserId.value,
  })
}

/* ============================ 已读回执 ============================ */
/** 把「对方发给我的」这一会话消息全部标记已读（与 Web 端一致的后端接口） */
async function markAllAsRead(contactId) {
  // 兼容 null/undefined 以及字符串 "null"/"undefined"
  if (!contactId || contactId === 'null' || contactId === 'undefined') return
  try {
    await api.post(`/v1/private-messages/mark-all-as-read?contactId=${contactId}`, {})
  } catch (e) {
    console.error('标记对方消息已读失败:', e)
  }
}

/* ============================ 发送 ============================ */
function sendSocketMessage(message) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    const clean = {
      ...message,
      receiver: sanitize(message.receiver || ''),
      content: sanitize(message.content || ''),
      tp: sanitize(message.tp || ''),
      sender: sanitize(message.sender || ''),
    }
    socket.send(JSON.stringify(clean))
  } else {
    showError('连接已断开，正在尝试重新连接…')
    initWebSocket()
  }
}

function sendMessage() {
  const content = messageText.value.trim()
  if (!content || !currentContact.value) return
  const messageId = Date.now()
  const timestamp = new Date().toISOString()
  sendSocketMessage({
    type: 'message',
    receiver: currentContact.value,
    senderId: currentUserId.value,
    receiverId: currentContactId.value,
    content,
    id: messageId,
    time: timestamp,
  })
  addMessageToView(currentUser, content, timestamp, false, messageId, undefined, '')
  updateContactLastMessage(currentContact.value, content, timestamp)
  messageText.value = ''
  scrollToBottom()
  nextTick(() => autoResize())
  clearTimeout(typingTimeout)
  sendSocketMessage({ type: 'typing_end', contact: currentContact.value })
}

function onTyping() {
  if (!currentContact.value) return
  clearTimeout(typingTimeout)
  sendSocketMessage({ type: 'typing', contact: currentContact.value })
  typingTimeout = setTimeout(() => {
    sendSocketMessage({ type: 'typing_end', contact: currentContact.value })
  }, 2000)
}

function onInputChange() {
  autoResize()
  onTyping()
}

function autoResize() {
  const el = messageInputRef.value
  if (!el) return
  el.style.height = 'auto'
  const lineHeight = parseFloat(getComputedStyle(el).lineHeight) || 22
  const maxHeight = lineHeight * 5
  el.style.height = Math.min(el.scrollHeight, maxHeight) + 'px'
  el.style.overflowY = el.scrollHeight > maxHeight ? 'auto' : 'hidden'
}

function triggerFileInput() {
  fileInputRef.value?.click()
}

async function handleFileSelect(e) {
  const file = e.target.files[0]
  if (!file) return
  try {
    const valid = ['image/jpeg', 'image/png', 'image/gif', 'image/webp']
    if (!file.type || !valid.includes(file.type.toLowerCase())) {
      showError('仅支持 JPEG/PNG/GIF/WEBP 图片')
      return
    }
    const maxSize = 20 * 1024 * 1024
    if (file.size > maxSize) {
      showError('图片大小不能超过 20MB')
      return
    }
    const processedFile = await processImageFile(file)
    const response = await uploadChatImage(processedFile)
    if (response.success) {
      const messageId = Date.now()
      const timestamp = new Date().toISOString()
      sendSocketMessage({
        type: 'message',
        receiver: currentContact.value,
        senderId: currentUserId.value,
        receiverId: currentContactId.value,
        content: '',
        tp: sanitize(response.path),
        id: messageId,
        time: timestamp,
      })
      addMessageToView(currentUser, '', timestamp, false, messageId, response.path, '')
      scrollToBottom()
    } else {
      showError(response.message || '图片上传失败')
    }
  } catch (error) {
    console.error('文件上传失败:', error)
    showError('图片上传失败')
  } finally {
    e.target.value = ''
  }
}

function processImageFile(file) {
  return new Promise((resolve) => {
    if (file.size <= 2 * 1024 * 1024) {
      resolve(file)
      return
    }
    const img = new Image()
    const reader = new FileReader()
    reader.onload = (e) => {
      img.src = e.target.result
      img.onload = () => {
        const canvas = document.createElement('canvas')
        const ctx = canvas.getContext('2d')
        let width = img.width
        let height = img.height
        const maxD = 1024
        if (width > height && width > maxD) {
          height *= maxD / width
          width = maxD
        } else if (height > maxD) {
          width *= maxD / height
          height = maxD
        }
        canvas.width = width
        canvas.height = height
        ctx.drawImage(img, 0, 0, width, height)
        canvas.toBlob((blob) => {
          resolve(new File([blob], sanitize(file.name), { type: 'image/jpeg', lastModified: Date.now() }))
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

function onImageLoad(event, msg) {
  event.target.style.opacity = '1'
  if (msg) msg.imageLoading = false
}

function onImageError(event, msg) {
  if (msg) msg.imageLoading = false
  event.target.style.opacity = '1'
  event.target.style.visibility = 'hidden'
}

/* ============================ WebSocket ============================ */
function wsUrl() {
  const token = getAccessToken()
  const base = wsBaseUrl()
  const publicIp = getCachedPublicIp()
  return `${base}/wss/private-chat?token=${encodeURIComponent(token || '')}` +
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
    if (currentContactId.value) markAllAsRead(currentContactId.value)
  }

  socket.onmessage = (event) => {
    try {
      const raw = JSON.parse(event.data)
      const message = {
        ...raw,
        sender: sanitize(raw.sender),
        receiver: sanitize(raw.receiver),
        content: sanitize(raw.content),
        tp: sanitize(raw.tp),
      }
      handleWsMessage(message)
    } catch (e) {
      console.error('解析消息失败:', e, event.data)
    }
  }

  socket.onclose = (event) => {
    if (event.code !== 1000 && reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
      const delay = RECONNECT_DELAY * Math.pow(2, reconnectAttempts)
      reconnectAttempts++
      setTimeout(() => {
        initWebSocket()
      }, delay)
    }
  }

  socket.onerror = () => { /* onclose 处理重连 */ }
}

/* ------------------- 通知声音（与群聊一致）------------------- */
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
    localStorage.setItem('eim_private_sound_setting', soundSetting.value)
    localStorage.setItem('eim_private_sound_enabled', soundEnabled.value ? '1' : '0')
  } catch (e) { /* ignore */ }
}

function toggleSoundPanel() {
  soundPanelVisible.value = !soundPanelVisible.value
}

function loadSoundSettings() {
  try {
    const saved = localStorage.getItem('eim_private_sound_setting')
    const enabled = localStorage.getItem('eim_private_sound_enabled')
    if (saved) soundSetting.value = saved
    if (enabled !== null) soundEnabled.value = enabled === '1'
  } catch (e) { /* ignore */ }
}

function handleWsMessage(message) {
  switch (message.type) {
    case 'message': {
      const fromSelf = message.sender === currentUser
      const peer = fromSelf ? message.receiver : message.sender
      // 进入当前会话的消息直接上屏
      if (currentContact.value && message.sender === currentContact.value) {
        addMessageToView(message.sender, message.content, message.time || new Date().toISOString(), message.isRead || false, message.id || Date.now(), message.tp, message.ipRegion)
        scrollToBottom()
        if (!fromSelf) {
          playMessageSound()
          updateContactLastMessage(message.sender, message.content, message.time)
          markAllAsRead(currentContactId.value)
        }
      } else if (message.receiver === currentUser || !fromSelf) {
        updateContactLastMessage(peer, message.content, message.time)
      }
      break
    }

    case 'unread_count':
      updateUnreadBadges()
      break

    case 'typing':
      if (currentContact.value && currentContact.value === message.sender) {
        isTyping.value = true
        clearTimeout(typingTimeout)
        // isTyping 由 2s 后 WS typing_end 清，若没有就用兜底
      }
      break

    case 'typing_end':
      if (currentContact.value && currentContact.value === message.sender) {
        isTyping.value = false
      }
      break

    case 'recall':
      if (currentContact.value && (message.sender === currentContact.value || message.sender === currentUser)) {
        const idx = messages.value.findIndex((m) => String(m.id) === String(message.messageId))
        if (idx > -1) {
          const isSelf = message.sender === currentUser
          messages.value[idx].recalled = true
          messages.value[idx].recalledText = isSelf ? '你撤回了一条消息' : `${message.sender} 撤回了一条消息`
        }
      }
      break

    case 'status_update':
      if (message.username === currentContact.value) {
        currentContactOnline.value = message.online
      }
      updateContactStatus(message.username, message.online)
      break

    case 'message_ack': {
      const ack = messages.value.find(
        (m) => String(m.tempId) === String(message.clientId) || String(m.id) === String(message.id)
      )
      if (ack && message.time) {
        ack.id = message.id
        ack.tempId = null
        ack.time = formatTime(message.time)
        ack.timestamp = new Date(message.time).getTime()
        if (message.ipRegion) ack.ipRegion = message.ipRegion
      }
      break
    }

    default:
      console.warn('未知的消息类型:', message.type)
  }
}

/* ============================ 生命周期 ============================ */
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
  await loadContacts()
  initWebSocket()
}

onMounted(async () => {
  // APP 端：组件挂载即建立私聊 WS（由本组件唯一持有）
  await initComponent()
  loadSoundSettings()
  offForeground = onForeground(() => {
    // 切后台后 WebView 挂起，socket 可能「表面 OPEN 实际已死」，
    // 因此回前台一律重建，保证能收到新消息。
    const st = socket ? socket.readyState : WebSocket.CLOSED
    if (st !== WebSocket.OPEN) {
      initWebSocket()
    }
  })
})

onUnmounted(() => {
  clearTimeout(typingTimeout)
  clearTimeout(longPressTimer)
  if (offForeground) offForeground()
  try {
    if (socket) socket.close(1000)
  } catch (e) { /* ignore */ }
  socket = null
  if (audioContext) {
    try { audioContext.close() } catch (e) { /* ignore */ }
    audioContext = null
  }
})

defineExpose({ goBack })
</script>

<style scoped>
/* ============================ 容器 ============================ */
.app-private {
  position: relative;
  height: 100%;
  width: 100%;
  background: #f0f2f5;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

/* ============================ 列表 ============================ */
.aplist {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: #fff;
}
.aplist-search {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 14px;
  color: #8a94a6;
  border-bottom: 1px solid #eef2f7;
}
.aplist-search-input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  font-size: 15px;
  background: transparent;
}
.aplist-add {
  flex: 0 0 auto;
  width: 30px;
  height: 30px;
  border: none;
  border-radius: 50%;
  background: transparent;
  color: #3b82f6;
  font-size: 15px;
  display: flex;
  align-items: center;
  justify-content: center;
  margin-left: 2px;
}
.aplist-add:active { background: #e6f0ff; }

.aplist-sound {
  flex: 0 0 auto;
  width: 30px;
  height: 30px;
  border: none;
  border-radius: 50%;
  background: #f2f5f9;
  color: #34a853;
  font-size: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.aplist-sound.is-off { color: #9aa3b2; }

/* 通知声音面板 */
.aplist-soundpanel {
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
.aplist-soundpanel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
  font-weight: 600;
  font-size: 14px;
  color: #1f2937;
}
.aplist-close {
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
.aplist-soundopts { display: flex; flex-direction: column; gap: 2px; }
.aplist-soundopt {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 12px;
  border-radius: 10px;
  cursor: pointer;
}
.aplist-soundopt.selected { background: #e8f4e8; }
.aplist-soundopt input[type="radio"] { accent-color: #34a853; }
.aplist-soundlabel { flex: 1; font-size: 14px; color: #1f2937; }
.aplist-preview {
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

/* 极小屏：压缩搜索栏留白，避免按钮被挤出 */
@media (max-width: 360px) {
  .aplist-search {
    padding: 8px 10px;
    gap: 6px;
  }
  .aplist-add,
  .aplist-sound {
    width: 28px;
    height: 28px;
  }
}
.aplist-scroll {
  flex: 1;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
  list-style: none;
  margin: 0;
  padding: 0;
}
.aplist-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  cursor: pointer;
}
.aplist-item:active {
  background: #f2f5f9;
}
.aplist-avatar {
  position: relative;
  width: 46px;
  height: 46px;
  flex: 0 0 46px;
  border-radius: 50%;
  background: #4299e1;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.aplist-avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.aplist-avatar-letter {
  font-size: 18px;
  font-weight: 700;
  color: #fff;
}
.aplist-avatar-dot {
  position: absolute;
  right: -1px;
  bottom: -1px;
  width: 12px;
  height: 12px;
  border-radius: 50%;
  border: 2px solid #fff;
  background: #c4cad3;
}
.aplist-avatar-dot.is-online {
  background: #34c759;
}
.aplist-meta {
  flex: 1;
  min-width: 0;
}
.aplist-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}
.aplist-name {
  font-size: 16px;
  font-weight: 600;
  color: #1f2937;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.aplist-time {
  font-size: 11px;
  color: #9aa3b2;
  flex: 0 0 auto;
}
.aplist-msg {
  font-size: 13px;
  color: #8a94a6;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.aplist-badge {
  flex: 0 0 auto;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 9px;
  background: #f5573e;
  color: #fff;
  font-size: 11px;
  line-height: 18px;
  text-align: center;
}
.aplist-empty {
  padding: 40px 0;
  text-align: center;
  color: #a5adb9;
  font-size: 14px;
}

/* ============================ 聊天 ============================ */
.apchat {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: #f0f2f5;
}
.apchat-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 10px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
}
.apchat-back {
  width: 40px;
  height: 40px;
  border: none;
  background: transparent;
  font-size: 18px;
  color: #334155;
  display: flex;
  align-items: center;
  justify-content: center;
}
.apchat-head-info {
  flex: 1;
  min-width: 0;
}
.apchat-title {
  font-size: 16px;
  font-weight: 600;
  color: #1f2937;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.apchat-sub {
  font-size: 12px;
  color: #8a94a6;
}

.apchat-msg-wrap {
  flex: 1;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
  padding: 12px 12px 8px;
}
.apchat-loading {
  text-align: center;
  color: #9aa3b2;
  padding: 20px 0;
  font-size: 13px;
}
.apchat-divider {
  text-align: center;
  color: #b3bbca;
  font-size: 12px;
  margin: 12px 0;
}
.apchat-msg {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  margin-bottom: 12px;
}
.apchat-msg.is-sent {
  flex-direction: row-reverse;
}
.apchat-avatar {
  width: 34px;
  height: 34px;
  flex: 0 0 34px;
  border-radius: 50%;
  background: #4299e1;
  color: #fff;
  font-weight: 700;
  font-size: 14px;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.apchat-avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.apchat-bubble-wrap {
  max-width: 72%;
  min-width: 0;
}
.apchat-bubble {
  border-radius: 12px;
  padding: 9px 12px;
  font-size: 15px;
  line-height: 1.45;
  word-break: break-word;
  color: #1f2937;
}
.is-received .apchat-bubble {
  background: #fff;
  border-top-left-radius: 4px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.05);
}
.is-sent .apchat-bubble {
  background: #95ec69;
  border-top-right-radius: 4px;
  margin-left: auto;
}
.is-received .apchat-bubble-wrap {
  align-items: flex-start;
}
.is-sent .apchat-bubble-wrap {
  text-align: right;
}
.apchat-recalled {
  color: #9aa3b2;
  font-size: 14px;
  font-style: italic;
}
.apchat-img {
  position: relative;
  min-width: 120px;
  max-width: 220px;
}
.apchat-img img {
  width: 100%;
  border-radius: 10px;
  display: block;
  opacity: 0.6;
}
.apchat-img-loading {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(255, 255, 255, 0.6);
  border-radius: 10px;
}
.spinner {
  width: 22px;
  height: 22px;
  border: 3px solid #d8dee7;
  border-top-color: #4299e1;
  border-radius: 50%;
  animation: rot 0.8s linear infinite;
}
@keyframes rot {
  to { transform: rotate(360deg); }
}
.apchat-bubble-meta {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  gap: 6px;
  margin-top: 3px;
  font-size: 11px;
  color: #a5adb9;
}
.is-sent .apchat-bubble-meta {
  justify-content: flex-end;
}
.apchat-ip {
  color: #7499ff;
}
.apchat-status {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  color: #9aa3b2;
  font-size: 11px;
}
.apchat-status.is-read {
  color: #2b8a3e;
}

.apchat-inputbar {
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
.apchat-tool {
  width: 38px;
  height: 38px;
  flex: 0 0 38px;
  border: none;
  background: transparent;
  font-size: 20px;
  color: #64748b;
  display: flex;
  align-items: center;
  justify-content: center;
}
.apchat-input {
  flex: 1;
  border: none;
  outline: none;
  resize: none;
  background: #f2f5f9;
  border-radius: 18px;
  padding: 9px 14px;
  font-size: 15px;
  line-height: 22px;
  max-height: 110px;
  color: #1f2937;
}
.apchat-send {
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
  border: none;
  border-radius: 50%;
  background: #4f8fe3;
  color: #fff;
  font-size: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.apchat-send:disabled {
  background: #c4d3f0;
}

/* ============================ 撤回确认 / toast ============================ */
.amask {
  position: absolute;
  inset: 0;
  z-index: 60;
  background: rgba(15, 23, 42, 0.4);
  display: flex;
  align-items: center;
  justify-content: center;
}
.arecall {
  width: 76%;
  max-width: 300px;
  background: #fff;
  border-radius: 14px;
  padding: 18px 16px;
}
.arecall-tip {
  margin: 0 0 16px;
  text-align: center;
  font-size: 16px;
  color: #1f2937;
}
.arecall-actions {
  display: flex;
  gap: 10px;
}
.arecall-btn {
  flex: 1;
  height: 42px;
  border: none;
  border-radius: 10px;
  background: #f2f5f9;
  font-size: 15px;
  color: #334155;
}
.arecall-btn.is-danger {
  background: #f5573e;
  color: #fff;
}
.atoast {
  position: absolute;
  left: 50%;
  bottom: 90px;
  transform: translateX(-50%);
  max-width: 80%;
  padding: 9px 16px;
  border-radius: 8px;
  background: rgba(17, 24, 39, 0.85);
  color: #fff;
  font-size: 13px;
  z-index: 70;
}

.rafade-enter-active,
.rafade-leave-active {
  transition: opacity 0.18s;
}
.rafade-enter-from,
.rafade-leave-to {
  opacity: 0;
}
.toast-enter-active,
.toast-leave-active {
  transition: opacity 0.2s;
}
.toast-enter-from,
.toast-leave-to {
  opacity: 0;
}

@media (display-mode: standalone) {
  .app-private {
    padding-top: env(safe-area-inset-top, 0px);
  }
}
</style>