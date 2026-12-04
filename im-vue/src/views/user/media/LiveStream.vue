<template>
  <div class="live-stream-page">
    <div v-if="currentView === 'list'" class="live-list-page">
      <div class="header">
        <button class="back-to-main" @click="goToMain" title="返回主页">
          <i class="fas fa-home"></i>
          <span>返回主页</span>
        </button>
        <h1><i class="fas fa-broadcast-tower"></i>实时直播</h1>
        <div class="header-actions">
          <button class="refresh-btn" @click="loadLiveRooms" :disabled="loading" title="刷新直播列表">
            <i class="fas fa-sync-alt" :class="{ 'fa-spin': loading }"></i>
            <span>刷新</span>
          </button>
          <button class="create-btn" @click="createRoom">
            <i class="fas fa-plus"></i> 创建直播
          </button>
        </div>
      </div>

      <div class="container">
        <div class="search-container">
          <div class="search-bar">
            <i class="fas fa-search search-icon"></i>
            <input
              type="text"
              v-model="searchKeyword"
              placeholder="搜索直播..."
              @input="onSearch"
            >
          </div>
          <div class="filter-tabs">
            <div
              v-for="tab in filterTabs"
              :key="tab.key"
              class="filter-tab"
              :class="{ active: currentFilter === tab.key }"
              @click="setFilter(tab.key)"
            >{{ tab.label }}</div>
          </div>
        </div>

        <div class="live-stats">
          <div class="stat-card">
            <div class="stat-value">{{ liveStats.totalLives }}</div>
            <div class="stat-label">直播间数</div>
          </div>
          <div class="stat-card">
            <div class="stat-value">{{ liveStats.totalViewers }}</div>
            <div class="stat-label">直播总观看人数</div>
          </div>
          <div class="stat-card">
            <div class="stat-value">{{ liveStats.activeHosts }}</div>
            <div class="stat-label">活跃主播</div>
          </div>
        </div>

        <div class="live-list">
          <div v-if="loading" class="no-lives">
            <div class="spinner"></div>
            <div>{{ loadingText }}</div>
          </div>
          <div v-else-if="filteredRooms.length === 0" class="no-lives">
            <i class="fas fa-video-slash"></i>
            <div>{{ searchKeyword ? '没有找到匹配的直播' : '暂无直播间开播，要不再等等吧~' }}</div>
          </div>
          <div
            v-for="(room, index) in filteredRooms"
            :key="room.id"
            class="live-item"
            :class="{ popular: (room.viewers || 0) >= 100 }"
            :style="{ animationDelay: `${index * 0.1}s` }"
          >
            <div class="live-header">
              <div class="live-title">
                {{ escapeHtml(room.title || '未命名直播') }}
              </div>
              <div class="live-status">直播中</div>
            </div>
            <div class="live-body">
              <div class="live-info">
                <div class="live-host">
                  <div
                    class="host-avatar"
                    :style="getAvatarStyle(room.host)"
                  >
                    <template v-if="!avatarCache[room.host]">
                      {{ getAvatarLetter(room.hostNickname || room.host) }}
                    </template>
                  </div>
                  {{ escapeHtml(room.hostNickname || room.host || '未知主播') }}
                </div>
                <div class="live-desc">{{ escapeHtml(room.description || '暂无描述') }}</div>
                <div class="live-time">
                  <i class="far fa-clock"></i> {{ formatTimeAgo(room.createdAt) }}
                  &bull; <i class="fas fa-user"></i> {{ formatViewers(room.viewers) }}
                </div>
              </div>
            </div>
            <div class="live-footer">
              <button class="join-btn" @click="joinRoom(room.id)">
                <i class="fas fa-play"></i> 进入直播间
              </button>
            </div>
          </div>
        </div>
      </div>

      <div v-if="errorMessage" class="error-message" v-html="errorMessage"></div>
    </div>

    <LiveStreamHost
        v-else-if="currentView === 'host'"
        :room-id="roomId"
        @back="goToList"
    />

    <LiveStreamViewer
        v-else-if="currentView === 'viewer'"
        :room-id="roomId"
        @back="goToList"
    />
  </div>
</template>

<script setup>
import { ref, computed, reactive, onMounted, onUnmounted } from 'vue'
import { useAvatar } from '@/composables/useAvatar.js'
import { useRouter } from 'vue-router'
import { startHeartbeat, stopHeartbeat } from '@/js/common/online.js'
import { getProfileByUsername } from '@/api/user/media/LiveStream.js'
import { kickToLogin } from '@/js/common/desktop-nav.js'
import { getAccessToken as _getAccessToken, ensureAccessToken } from '@/js/common/token-manager.js'
import LiveStreamHost from './LiveStreamHost.vue'
import LiveStreamViewer from './LiveStreamViewer.vue'
import { attachHeartbeat } from '../../../utils/wsHeartbeat'
import { buildWsUrl } from '../../../js/common/ws-url.js'

const router = useRouter()

const currentView = ref('list')
const roomId = ref('')

function goToMain() {
  router.push({ name: 'main' })
}

function joinRoom(id) {
  roomId.value = id
  currentView.value = 'viewer'
}

function createRoom() {
  const timestamp = Date.now().toString(36)
  const randomStr = Math.random().toString(36).substr(2, 6)
  roomId.value = `room_${timestamp}_${randomStr}`
  currentView.value = 'host'
}

function goToList() {
  currentView.value = 'list'
  roomId.value = ''
}

const WS_BASE_URL = computed(() => `wss://${window.location.hostname}:8443/wss/live-stream`)

function getAccessToken() { return _getAccessToken() }

const searchKeyword = ref('')
const currentFilter = ref('all')
const loading = ref(true)
const loadingText = ref('正在加载直播列表...')
const errorMessage = ref('')
const avatarCache = reactive({})
const { getAvatarLetter, getAvatarStyle } = useAvatar({ avatarCache: avatarCache })





async function fetchAvatar(username) {
  if (!username || avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const profile = await getProfileByUsername(username)
    const url = profile.avatar ? '/uploads/' + profile.avatar : null
    avatarCache[username] = url
    return url
  } catch (e) {
    console.error('获取头像失败:', e)
  }
  avatarCache[username] = null
  return null
}

const allRooms = ref([])
let socket = null
let reconnectTimer = null
let reconnectAttempts = 0
let heartbeatInterval = null

const filterTabs = [
  { key: 'all', label: '全部' },
  { key: 'new', label: '最新' },
  { key: 'popular', label: '热门' }
]

const liveStats = computed(() => {
  const rooms = filteredRooms.value
  if (!rooms || rooms.length === 0) return { totalLives: 0, totalViewers: 0, activeHosts: 0 }
  const totalViewers = rooms.reduce((sum, room) => sum + (room.viewers || 0), 0)
  const uniqueHosts = new Set(rooms.map(room => room.host || ''))
  return {
    totalLives: rooms.length,
    totalViewers: totalViewers > 1000 ? `${(totalViewers / 1000).toFixed(1)}k` : totalViewers,
    activeHosts: uniqueHosts.size - (uniqueHosts.has('') ? 1 : 0)
  }
})

const filteredRooms = computed(() => {
  let rooms = [...allRooms.value]
  const keyword = searchKeyword.value.toLowerCase()

  if (keyword) {
    rooms = rooms.filter(room => {
      const title = (room.title || '').toLowerCase()
      const desc = (room.description || '').toLowerCase()
      const host = (room.host || '').toLowerCase()
      return title.includes(keyword) || desc.includes(keyword) || host.includes(keyword)
    })
  }

  switch (currentFilter.value) {
    case 'new':
      rooms.sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt))
      break
    case 'popular':
      rooms = rooms.filter(room => (room.viewers || 0) >= 50)
      rooms.sort((a, b) => (b.viewers || 0) - (a.viewers || 0))
      break
    default:
      rooms.sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt))
  }

  return rooms
})

function initWebSocket() {
  const token = getAccessToken()
  if (!token) return

  const wsUrl = buildWsUrl(WS_BASE_URL.value, { token })
  if (socket) {
    socket.close()
    clearTimeout(reconnectTimer)
  }

  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

  socket.onopen = () => {
    reconnectAttempts = 0
    loadLiveRooms()
    heartbeatInterval = setInterval(() => {
      if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({ type: 'heartbeat' }))
      } else {
        clearInterval(heartbeatInterval)
      }
    }, 30000)
  }

  socket.onerror = () => {
    showError('连接服务器失败')
    attemptReconnect()
  }

  socket.onclose = (event) => {
    if (!event.wasClean) attemptReconnect()
  }

  socket.onmessage = (event) => {
    try {
      const message = JSON.parse(event.data)
      handleLiveMessage(message)
    } catch (e) {
      console.error('解析直播消息失败:', e)
    }
  }
}

function attemptReconnect() {
  reconnectAttempts++
  loading.value = true
  loadingText.value = '连接断开，正在尝试重新连接...'
  clearTimeout(reconnectTimer)
  const delay = Math.min(5000, 1000 * Math.pow(2, reconnectAttempts))
  reconnectTimer = setTimeout(initWebSocket, delay)
}

function loadLiveRooms() {
  loading.value = true
  loadingText.value = '正在加载直播列表...'
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: 'get_live_rooms' }))
    setTimeout(() => {
      if (loading.value) {
        showError('加载超时，请检查网络连接')
        loading.value = false
      }
    }, 8000)
  } else {
    showError('连接未就绪，正在尝试重新连接...')
    initWebSocket()
  }
}

function handleLiveMessage(message) {
  switch (message.type) {
    case 'live_rooms':
      allRooms.value = message.rooms
      message.rooms.forEach(room => {
        if (room.host) fetchAvatar(room.host)
      })
      loading.value = false
      break
    case 'error':
      showError(message.message)
      break
    case 'room_updated':
      updateLiveRoom(message.room)
      break
    case 'room_removed':
      removeLiveRoom(message.roomId)
      break
  }
}

function updateLiveRoom(room) {
  const index = allRooms.value.findIndex(r => r.id === room.id)
  if (index !== -1) {
    allRooms.value[index] = room
  } else {
    allRooms.value.unshift(room)
  }
  if (room.host) fetchAvatar(room.host)
}

function removeLiveRoom(roomId) {
  allRooms.value = allRooms.value.filter(room => room.id !== roomId)
}

function setFilter(key) {
  currentFilter.value = key
}

function onSearch() {}

function showError(message) {
  errorMessage.value = `<i class="fas fa-exclamation-circle"></i> ${message}`
  setTimeout(() => { errorMessage.value = '' }, 3000)
}

function formatTimeAgo(date) {
  if (!date) return '刚刚'
  const d = new Date(date)
  const now = new Date()
  const diff = now - d
  const minute = 60 * 1000
  const hour = 60 * minute
  const day = 24 * hour
  if (diff < minute) return '刚刚'
  else if (diff < hour) return `${Math.floor(diff / minute)}分钟前`
  else if (diff < day) return `${Math.floor(diff / hour)}小时前`
  else return `${Math.floor(diff / day)}天前`
}

function formatViewers(viewers) {
  const v = viewers || 0
  return v > 1000 ? `${(v / 1000).toFixed(1)}k` : v
}

function escapeHtml(unsafe) {
  if (!unsafe) return ''
  return unsafe
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&#039;')
}

onMounted(async () => {
  // accessToken 仅存内存，刷新后为空；需经 refreshToken(HttpOnly Cookie) 静默换取
  let token = getAccessToken()
  if (!token) token = await ensureAccessToken()
  if (!token) {
    kickToLogin()
    return
  }
  startHeartbeat()
  initWebSocket()
})

onUnmounted(() => {
  stopHeartbeat()
  if (socket) socket.close()
  clearTimeout(reconnectTimer)
  clearInterval(heartbeatInterval)
})
</script>

<style scoped>
.live-stream-page {
  --ls-bg: #f0f2f5;
  --ls-panel: #ffffff;
  --ls-border: #e8eaed;
  --ls-border-soft: #f1f3f4;
  --ls-text: #1a1a1a;
  --ls-text-2: #5f6368;
  --ls-text-3: #9aa0a6;
  --ls-accent: #1a73e8;
  --ls-accent-hover: #1765cc;
  --ls-accent-soft: #e8f0fe;
  --ls-live: #d93025;
  --ls-live-soft: #fce8e6;
  --ls-warn: #f9ab00;
  --ls-hover: #f5f6f8;
  --ls-radius: 10px;

  height: 100%;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  position: relative;
  background: var(--ls-bg);
  width: 100%;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--ls-text);
}

.live-list-page {
  background: var(--ls-bg);
  line-height: 1.6;
  overflow-y: auto;
  flex: 1;
  min-height: 0;
}

/* ==================== 顶栏 ==================== */
.header {
  background: var(--ls-panel);
  border-bottom: 1px solid var(--ls-border);
  padding: 12px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  position: sticky;
  top: 0;
  z-index: 100;
  flex-shrink: 0;
}

.header h1 {
  margin: 0 auto 0 4px;
  font-size: 16px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--ls-text);
  white-space: nowrap;
}

.header h1 i {
  color: var(--ls-accent);
}

.header .back-to-main {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 7px 14px;
  background: var(--ls-panel);
  border: 1px solid var(--ls-border);
  border-radius: 8px;
  color: var(--ls-text-2);
  font-size: 13px;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.18s ease;
  flex-shrink: 0;
}

.header .back-to-main:hover {
  background: var(--ls-hover);
  color: var(--ls-text);
}

.header .back-to-main i {
  font-size: 13px;
}

.create-btn {
  background: var(--ls-accent);
  color: #fff;
  border: none;
  padding: 8px 16px;
  border-radius: 8px;
  cursor: pointer;
  font-weight: 600;
  font-size: 13px;
  font-family: inherit;
  transition: background 0.18s ease;
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.create-btn:hover {
  background: var(--ls-accent-hover);
}

.header-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.refresh-btn {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 14px;
  border-radius: 8px;
  border: 1px solid var(--ls-border, #e2e8f0);
  background: #fff;
  color: var(--ls-text-2, #475569);
  font-size: 13px;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.18s ease;
  flex-shrink: 0;
}

.refresh-btn:hover:not(:disabled) {
  background: #f1f5f9;
  border-color: #cbd5e1;
}

.refresh-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.container {
  padding: 20px;
  max-width: 1200px;
  margin: 0 auto;
}

/* ==================== 搜索与筛选 ==================== */
.search-container {
  display: flex;
  gap: 16px;
  margin-bottom: 20px;
  align-items: center;
  flex-wrap: wrap;
}

.search-bar {
  flex: 1;
  min-width: 220px;
  position: relative;
  display: flex;
  align-items: center;
}

.search-icon {
  position: absolute;
  left: 15px;
  font-size: 13px;
  color: var(--ls-text-3);
  pointer-events: none;
}

.search-bar input {
  width: 100%;
  padding: 10px 16px 10px 40px;
  border: 1px solid var(--ls-border);
  border-radius: 8px;
  font-size: 14px;
  font-family: inherit;
  background: var(--ls-panel);
  color: var(--ls-text);
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
  box-sizing: border-box;
}

.search-bar input:focus {
  outline: none;
  border-color: var(--ls-accent);
  box-shadow: 0 0 0 3px var(--ls-accent-soft);
}

.search-bar input::placeholder {
  color: var(--ls-text-3);
}

.filter-tabs {
  display: flex;
  gap: 2px;
  background: var(--ls-hover);
  padding: 3px;
  border-radius: 8px;
  flex-shrink: 0;
}

.filter-tab {
  padding: 6px 14px;
  border-radius: 6px;
  cursor: pointer;
  font-size: 13px;
  font-weight: 500;
  color: var(--ls-text-2);
  transition: all 0.18s ease;
  white-space: nowrap;
}

.filter-tab:hover {
  color: var(--ls-text);
}

.filter-tab.active {
  background: var(--ls-panel);
  color: var(--ls-text);
  font-weight: 600;
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.06);
}

/* ==================== 统计 ==================== */
.live-stats {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 12px;
  margin-bottom: 20px;
}

.stat-card {
  background: var(--ls-panel);
  border-radius: var(--ls-radius);
  padding: 16px 18px;
  border: 1px solid var(--ls-border-soft);
  transition: border-color 0.18s ease;
}

.stat-card:hover {
  border-color: #dadce0;
}

.stat-value {
  font-size: 24px;
  font-weight: 700;
  margin: 0 0 4px;
  color: var(--ls-accent);
  line-height: 1.2;
}

.stat-label {
  font-size: 13px;
  color: var(--ls-text-2);
  font-weight: 500;
}

/* ==================== 直播间列表 ==================== */
.live-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 12px;
}

.live-item {
  background: var(--ls-panel);
  border-radius: var(--ls-radius);
  overflow: hidden;
  position: relative;
  opacity: 0;
  transform: translateY(12px);
  animation: fadeInUp 0.35s ease forwards;
  border: 1px solid var(--ls-border-soft);
  display: flex;
  flex-direction: column;
  transition: border-color 0.18s ease;
}

.live-item:hover {
  border-color: #dadce0;
}

.live-item.popular {
  border-color: var(--ls-warn);
}

.live-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 10px;
  padding: 14px 16px;
  border-bottom: 1px solid var(--ls-border-soft);
  background: var(--ls-panel);
}

.live-title {
  font-weight: 600;
  font-size: 14px;
  color: var(--ls-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  flex: 1;
  min-width: 0;
}

.live-status {
  background: var(--ls-live-soft);
  color: var(--ls-live);
  padding: 3px 10px;
  border-radius: 12px;
  font-size: 11px;
  font-weight: 600;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 5px;
}

.live-status::before {
  content: '';
  width: 6px;
  height: 6px;
  background: var(--ls-live);
  border-radius: 50%;
  display: inline-block;
  animation: blink 1.5s infinite;
}

.live-body {
  padding: 14px 16px;
  flex: 1;
}

.live-host {
  color: var(--ls-text-2);
  margin-bottom: 10px;
  font-weight: 500;
  font-size: 13px;
  display: flex;
  align-items: center;
  min-width: 0;
}

.host-avatar {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  background-size: cover;
  background-position: center;
  margin-right: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  color: #fff;
  font-size: 12px;
  flex-shrink: 0;
}

.live-desc {
  color: var(--ls-text-2);
  font-size: 13px;
  line-height: 1.6;
  margin: 10px 0;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.live-time {
  color: var(--ls-text-3);
  font-size: 12px;
  display: flex;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}

.live-footer {
  padding: 12px 16px;
  border-top: 1px solid var(--ls-border-soft);
}

.join-btn {
  background: var(--ls-accent);
  color: #fff;
  border: none;
  padding: 9px 20px;
  border-radius: 8px;
  cursor: pointer;
  font-weight: 600;
  font-size: 13px;
  font-family: inherit;
  transition: background 0.18s ease;
  display: flex;
  align-items: center;
  gap: 6px;
  width: 100%;
  justify-content: center;
}

.join-btn:hover {
  background: var(--ls-accent-hover);
}

.no-lives {
  grid-column: 1 / -1;
  text-align: center;
  padding: 56px 20px;
  color: var(--ls-text-3);
}

.no-lives i {
  font-size: 40px;
  margin-bottom: 14px;
  color: #dadce0;
  display: block;
}

.no-lives div {
  font-size: 14px;
}

.spinner {
  width: 32px;
  height: 32px;
  border: 3px solid var(--ls-accent-soft);
  border-top: 3px solid var(--ls-accent);
  border-radius: 50%;
  margin: 0 auto 14px;
  animation: spin 0.8s linear infinite;
}

/* ==================== 错误提示（收进本页内） ==================== */
.error-message {
  position: absolute;
  top: 20px;
  left: 50%;
  transform: translateX(-50%);
  background: var(--ls-live-soft);
  border: 1px solid #f6c7c3;
  color: var(--ls-live);
  padding: 10px 18px;
  border-radius: 8px;
  z-index: 200;
  animation: fadeIn 0.24s ease;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
  font-size: 13px;
  font-weight: 500;
  max-width: 90%;
}

@keyframes fadeInUp {
  from { opacity: 0; transform: translateY(12px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes blink {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.3; }
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

/* ==================== 滚动条 ==================== */
.live-list-page::-webkit-scrollbar {
  width: 8px;
}

.live-list-page::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.live-list-page::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.live-list-page::-webkit-scrollbar-track {
  background: transparent;
}

@media (max-width: 768px) {
  .header {
    padding: 10px 14px;
    flex-wrap: wrap;
  }

  .header h1 {
    font-size: 15px;
  }

  .container {
    padding: 16px 14px;
  }

  .live-list {
    grid-template-columns: 1fr;
  }
}
</style>
