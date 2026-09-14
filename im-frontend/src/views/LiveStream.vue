<template>
  <div class="live-stream-page">
    <div v-if="currentView === 'list'" class="live-list-page">
      <div class="header">
        <button class="back-to-main" @click="goToMain" title="返回主页">
          <i class="fas fa-home"></i>
          <span>返回主页</span>
        </button>
        <h1><i class="fas fa-broadcast-tower"></i>实时直播</h1>
        <button class="create-btn" @click="createRoom">
          <i class="fas fa-plus"></i> 创建直播
        </button>
      </div>

      <div class="container">
        <div class="search-container">
          <div class="search-bar">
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
            :class="{ official: room.host === 'cyanranye', popular: (room.viewers || 0) >= 100 }"
            :style="{ animationDelay: `${index * 0.1}s` }"
          >
            <div class="live-header">
              <div class="live-title">
                {{ escapeHtml(room.title || '未命名直播') }}
                <span v-if="room.host === 'cyanranye'" class="official-badge">
                  <i class="fas fa-crown"></i>官方直播
                </span>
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
                      {{ getAvatarLetter(room.host) }}
                    </template>
                  </div>
                  {{ escapeHtml(room.host || '未知主播') }}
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
import { useRouter } from 'vue-router'
import { startHeartbeat, stopHeartbeat } from '@/js/common/online.js'
import { api } from '@/js/common/api-client.js'
import { getAccessToken as _getAccessToken, ensureAccessToken } from '@/js/common/token-manager.js'
import LiveStreamHost from '@/views/live-stream/LiveStreamHost.vue'
import LiveStreamViewer from '@/views/live-stream/LiveStreamViewer.vue'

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

function getAvatarLetter(username) {
  return (username || '?').charAt(0).toUpperCase()
}

async function fetchAvatar(username) {
  if (!username || avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const response = await api.get('/profile/by-username?username=' + encodeURIComponent(username))
    if (response.ok) {
      const profile = await response.json()
      const url = profile.avatar ? '/uploads/' + profile.avatar : null
      avatarCache[username] = url
      return url
    }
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
  { key: 'popular', label: '热门' },
  { key: 'official', label: '官方' }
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
    case 'official':
      rooms = rooms.filter(room => room.host === 'cyanranye')
      break
    default:
      rooms.sort((a, b) => new Date(b.createdAt) - new Date(a.createdAt))
  }

  return rooms
})

function initWebSocket() {
  const token = getAccessToken()
  if (!token) return

  const wsUrl = `${WS_BASE_URL.value}?token=${token}`
  if (socket) {
    socket.close()
    clearTimeout(reconnectTimer)
  }

  socket = new WebSocket(wsUrl)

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
    window.location.href = 'login'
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
  --primary: #4CAF50;
  --primary-dark: #2E7D32;
  --secondary: #2196F3;
  --secondary-dark: #1976D2;
  --accent: #FF9800;
  --accent-dark: #FB8C00;
  --text: #333;
  --text-light: #666;
  --text-lighter: #999;
  --bg: #f5f9f5;
  --card-bg: #fff;
  --shadow: 0 4px 12px rgba(0, 0, 0, 0.05);
  --shadow-hover: 0 12px 28px rgba(0, 0, 0, 0.12);
  --radius: 16px;
  --gradient-primary: linear-gradient(135deg, #4CAF50, #2E7D32);
  --gradient-secondary: linear-gradient(135deg, #2196F3, #1976D2);
  --gradient-accent: linear-gradient(135deg, #FF9800, #FB8C00);
  height: 100%;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  position: relative;
  background: #f5f9f5;
  width: 100%;
}

.live-list-page {
  background: #f5f9f5;
  font-family: 'Segoe UI', Roboto, Oxygen, Ubuntu, Cantarell, 'Open Sans', 'Helvetica Neue', sans-serif;
  color: #333;
  line-height: 1.6;
  overflow-y: auto;
  flex: 1;
  min-height: 0;
}

.header {
  background: var(--gradient-primary);
  color: #fff;
  padding: 15px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  box-shadow: 0 4px 20px rgba(0, 0, 0, 0.1);
  position: sticky;
  top: 0;
  z-index: 1000;
}

.header .back-to-main {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 8px 16px;
  background: rgba(255, 255, 255, 0.2);
  border: 1px solid rgba(255, 255, 255, 0.3);
  border-radius: 8px;
  color: #fff;
  font-size: 0.85rem;
  cursor: pointer;
  transition: all 0.25s ease;
  flex-shrink: 0;
}

.header .back-to-main:hover {
  background: rgba(255, 255, 255, 0.35);
  border-color: rgba(255, 255, 255, 0.5);
  transform: translateY(-1px);
}

.header .back-to-main i {
  font-size: 0.9rem;
}

.header h1 {
  margin: 0;
  font-size: 1.5rem;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 10px;
}

.create-btn {
  background: rgba(255, 255, 255, 0.9);
  color: #4CAF50;
  border: none;
  padding: 10px 18px;
  border-radius: 25px;
  cursor: pointer;
  font-weight: 600;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.05);
  transition: all 0.3s cubic-bezier(0.25, 0.8, 0.25, 1);
  display: flex;
  align-items: center;
  gap: 8px;
  flex-shrink: 0;
}

.create-btn:hover {
  transform: translateY(-3px);
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.15);
  background: #fff;
}

.container {
  padding: 25px 20px;
  max-width: 1200px;
  margin: 0 auto;
}

.search-container {
  display: flex;
  gap: 20px;
  margin-bottom: 30px;
  align-items: center;
}

.search-bar {
  flex: 1;
  position: relative;
}

.search-bar input {
  width: 100%;
  padding: 14px 20px 14px 50px;
  border: 2px solid transparent;
  border-radius: 30px;
  font-size: 1rem;
  transition: all 0.3s cubic-bezier(0.25, 0.8, 0.25, 1);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.05);
  background: #fff url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='18' height='18' fill='%23999' viewBox='0 0 16 16'%3E%3Cpath d='M11.742 10.344a6.5 6.5 0 1 0-1.397 1.398h-.001c.03.04.062.078.098.115l3.85 3.85a1 1 0 0 0 1.415-1.414l-3.85-3.85a1.007 1.007 0 0 0-.115-.1zM12 6.5a5.5 5.5 0 1 1-11 0 5.5 5.5 0 0 1 11 0z'/%3E%3C/svg%3E") no-repeat 20px center;
  box-sizing: border-box;
}

.search-bar input:focus {
  outline: none;
  border-color: #4CAF50;
  box-shadow: 0 5px 15px rgba(76, 175, 80, 0.2);
  transform: translateY(-2px);
}

.filter-tabs {
  display: flex;
  gap: 12px;
  flex-shrink: 0;
}

.filter-tab {
  padding: 10px 20px;
  border-radius: 25px;
  cursor: pointer;
  font-size: 0.9rem;
  font-weight: 500;
  transition: all 0.3s cubic-bezier(0.25, 0.8, 0.25, 1);
  background: rgba(0, 0, 0, 0.05);
  color: #666;
  position: relative;
  overflow: hidden;
}

.filter-tab::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: var(--gradient-primary);
  opacity: 0;
  transition: all 0.3s cubic-bezier(0.25, 0.8, 0.25, 1);
  z-index: -1;
}

.filter-tab.active {
  color: #fff;
}

.filter-tab.active::before {
  opacity: 1;
}

.filter-tab:hover {
  transform: translateY(-2px);
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.05);
}

.live-stats {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(180px, 1fr));
  gap: 20px;
  margin-bottom: 30px;
}

.stat-card {
  background: #fff;
  border-radius: 16px;
  padding: 20px;
  text-align: center;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.05);
  transition: all 0.3s cubic-bezier(0.25, 0.8, 0.25, 1);
  position: relative;
  overflow: hidden;
  border: 1px solid rgba(0, 0, 0, 0.03);
}

.stat-card:hover {
  transform: translateY(-5px);
  box-shadow: 0 12px 28px rgba(0, 0, 0, 0.12);
}

.stat-card::after {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 5px;
  background: var(--gradient-primary);
  border-radius: 5px 5px 0 0;
}

.stat-card:nth-child(2)::after {
  background: var(--gradient-secondary);
}

.stat-card:nth-child(3)::after {
  background: var(--gradient-accent);
}

.stat-value {
  font-size: 2rem;
  font-weight: 800;
  margin: 10px 0;
  color: #4CAF50;
}

.stat-card:nth-child(2) .stat-value {
  color: #2196F3;
}

.stat-card:nth-child(3) .stat-value {
  color: #FF9800;
}

.stat-label {
  font-size: 0.9rem;
  color: #666;
  font-weight: 500;
}

.live-list {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(320px, 1fr));
  gap: 25px;
}

.live-item {
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.05);
  overflow: hidden;
  transition: all 0.3s cubic-bezier(0.25, 0.8, 0.25, 1);
  position: relative;
  opacity: 0;
  transform: translateY(20px);
  animation: fadeInUp 0.5s ease forwards;
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.live-item:hover {
  transform: translateY(-8px) scale(1.02);
  box-shadow: 0 12px 28px rgba(0, 0, 0, 0.12);
}

.live-item.popular {
  border: 2px solid #FF9800;
}

.live-item.official {
  position: relative;
  z-index: 1;
  overflow: visible;
}

.live-item.official::before {
  content: "";
  position: absolute;
  top: -3px;
  left: -3px;
  right: -3px;
  bottom: -3px;
  background: linear-gradient(45deg, #ff0000, #ff9900, #ffff00, #00ff00, #00ffff, #0000ff, #9900ff, #ff00ff, #ff0000);
  background-size: 400% 400%;
  z-index: -1;
  border-radius: 19px;
  animation: rainbowBorder 3s ease infinite;
  filter: blur(3px);
  opacity: 0.8;
}

.live-item.official::after {
  content: "";
  position: absolute;
  top: -1px;
  left: -1px;
  right: -1px;
  bottom: -1px;
  background: #fff;
  z-index: -1;
  border-radius: 16px;
}

.live-header {
  display: flex;
  justify-content: space-between;
  padding: 18px 20px;
  border-bottom: 1px solid rgba(0, 0, 0, 0.05);
  background: linear-gradient(to right, #f5f7fa, #fff);
  position: relative;
}

.live-title {
  font-weight: 700;
  font-size: 1.1rem;
  color: #333;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  flex: 1;
  padding-right: 10px;
}

.live-status {
  background: var(--gradient-primary);
  color: #fff;
  padding: 5px 14px;
  border-radius: 20px;
  font-size: 0.8rem;
  font-weight: 600;
  box-shadow: 0 3px 8px rgba(76, 175, 80, 0.3);
  animation: pulse 2s infinite;
  margin-left: 10px;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  gap: 5px;
}

.live-status::before {
  content: '';
  width: 8px;
  height: 8px;
  background: #fff;
  border-radius: 50%;
  display: inline-block;
  animation: blink 1.5s infinite;
}

.official-badge {
  background: linear-gradient(135deg, #ff3366, #ff7733, #ffcc00);
  color: #fff;
  padding: 6px 14px;
  border-radius: 20px;
  font-size: 0.8rem;
  font-weight: 700;
  margin-left: 8px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  box-shadow: 0 3px 10px rgba(255, 51, 102, 0.4);
  position: relative;
  overflow: hidden;
  animation: badgePulse 2s infinite;
}

.official-badge::before {
  content: '';
  position: absolute;
  top: 0;
  left: -100%;
  width: 100%;
  height: 100%;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.4), transparent);
  animation: badgeShine 3s infinite;
}

.official-badge i {
  font-size: 0.9rem;
  animation: badgeIconSpin 4s infinite linear;
}

.live-body {
  padding: 20px;
}

.live-host {
  color: #666;
  margin-bottom: 12px;
  font-weight: 600;
  display: flex;
  align-items: center;
}

.host-avatar {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: linear-gradient(135deg, #4CAF50, #2E7D32);
  background-size: cover;
  background-position: center;
  margin-right: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: bold;
  color: #fff;
  font-size: 0.75rem;
  flex-shrink: 0;
}

.live-desc {
  color: #666;
  font-size: 0.9rem;
  line-height: 1.5;
  margin: 12px 0;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.live-time {
  color: #999;
  font-size: 0.85rem;
  display: flex;
  align-items: center;
  gap: 12px;
}

.live-footer {
  padding: 15px 20px;
  border-top: 1px solid rgba(0, 0, 0, 0.05);
  background: #f9f9f9;
}

.join-btn {
  background: var(--gradient-primary);
  color: #fff;
  border: none;
  padding: 10px 25px;
  border-radius: 25px;
  cursor: pointer;
  font-weight: 600;
  transition: all 0.3s cubic-bezier(0.25, 0.8, 0.25, 1);
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  justify-content: center;
  position: relative;
  overflow: hidden;
}

.join-btn::before {
  content: '';
  position: absolute;
  top: 0;
  left: -100%;
  width: 100%;
  height: 100%;
  background: linear-gradient(90deg, transparent, rgba(255, 255, 255, 0.4), transparent);
  transition: 0.5s;
}

.join-btn:hover {
  transform: translateY(-3px);
  box-shadow: 0 5px 15px rgba(76, 175, 80, 0.4);
}

.join-btn:hover::before {
  left: 100%;
}

.no-lives {
  grid-column: 1 / -1;
  text-align: center;
  padding: 60px;
  color: #888;
}

.no-lives i {
  font-size: 3rem;
  margin-bottom: 15px;
  opacity: 0.5;
  color: #4CAF50;
  display: block;
}

.spinner {
  width: 40px;
  height: 40px;
  border: 3px solid rgba(76, 175, 80, 0.2);
  border-top: 3px solid #4CAF50;
  border-radius: 50%;
  margin: 0 auto 15px;
  animation: spin 1s linear infinite;
}

.error-message {
  position: fixed;
  top: 20px;
  left: 50%;
  transform: translateX(-50%);
  background: #ff6b6b;
  color: #fff;
  padding: 14px 30px;
  border-radius: 30px;
  z-index: 1001;
  animation: fadeIn 0.3s ease;
  box-shadow: 0 6px 16px rgba(255, 107, 107, 0.4);
  font-weight: 500;
}

@keyframes fadeInUp {
  from { opacity: 0; transform: translateY(20px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes pulse {
  0%, 100% { transform: scale(1); }
  50% { transform: scale(1.05); }
}

@keyframes blink {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.3; }
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

@keyframes rainbowBorder {
  0% { background-position: 0% 0%; }
  50% { background-position: 100% 100%; }
  100% { background-position: 0% 0%; }
}

@keyframes badgePulse {
  0%, 100% { transform: scale(1); }
  50% { transform: scale(1.05); }
}

@keyframes badgeShine {
  0% { left: -100%; }
  100% { left: 100%; }
}

@keyframes badgeIconSpin {
  0% { transform: rotate(0deg); }
  100% { transform: rotate(360deg); }
}
</style>