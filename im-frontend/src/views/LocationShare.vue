<template>
  <div class="app-container">
    <!-- 侧边栏 -->
    <div class="sidebar">
      <div class="sidebar-header">
        <div class="app-title">
          <span class="title-icon"><i class="fas fa-map-marker-alt"></i></span>
          <span>好友位置共享</span>
        </div>
        <div class="app-subtitle">与好友实时分享您的位置</div>
      </div>

      <div class="search-container">
        <i class="fas fa-search"></i>
        <input
          type="text"
          class="search-input"
          v-model="searchTerm"
          placeholder="搜索好友..."
        >
      </div>

      <div class="friends-container" @scroll="onFriendListScroll">
        <ul class="friends-list" v-if="filteredFriends.length > 0">
          <li
            v-for="friend in filteredFriends"
            :key="friend.username"
            class="friend-item"
            :class="{
              active: selectedFriend === friend.username,
              'share-active': currentShareWith === friend.username
            }"
            @click="selectFriend(friend.username)"
          >
            <div
              class="friend-avatar"
              :style="getAvatarStyle(friend.username)"
            >
              <template v-if="!avatarCache[friend.username]">
                {{ getAvatarLetter(friend) }}
              </template>
            </div>
            <div class="friend-info">
              <div class="friend-name-row">
                <div class="friend-name">{{ friend.nickname || friend.username }}</div>
                <span v-if="currentShareWith === friend.username" class="sharing-tag">共享中</span>
              </div>
              <div class="friend-status">
                <div class="status-dot" :class="friend.online ? 'status-online' : 'status-offline'"></div>
                <span>{{ friend.online ? '在线' : '离线' }}</span>
              </div>
            </div>
            <div class="friend-actions">
              <button
                v-if="currentShareWith === friend.username"
                class="btn btn-danger"
                @click.stop="endLocationShare(friend.username)"
              >
                结束共享
              </button>
              <button
                v-else
                class="btn btn-primary"
                @click.stop="requestLocationShare(friend.username)"
              >
                共享位置
              </button>
            </div>
          </li>
        </ul>
        <div class="no-friends" v-if="friendsLoading">
          <i class="fas fa-spinner fa-spin"></i> 加载中...
        </div>
        <div class="no-friends" v-else-if="filteredFriends.length === 0">
          {{ searchTerm ? '未找到匹配的好友' : '暂无好友，添加好友开始位置共享' }}
        </div>
        <div class="no-friends list-more" v-if="friendsLoadingMore">
          <i class="fas fa-spinner fa-spin"></i> 加载更多...
        </div>
        <div
          class="no-friends list-more"
          v-else-if="friendsHasMore && !friendsLoading"
          @click="loadMoreFriends"
        >
          加载更多
        </div>
      </div>
    </div>

    <!-- 地图区域 -->
    <div class="map-container">
      <div id="locationMap" ref="mapRef"></div>

      <div class="status-bar" :class="statusType">
        {{ statusMessage }}
      </div>

      <div class="location-info" v-show="locationInfoVisible">
        <div class="location-header">
          <div class="location-title">{{ locationInfoTitle }}</div>
          <button class="close-btn" @click="locationInfoVisible = false">&times;</button>
        </div>
        <div class="location-detail" v-html="locationInfoContent"></div>
      </div>
    </div>

    <!-- 共享请求模态框 -->
    <div class="modal" :class="{ 'modal-visible': showShareModal }">
      <div class="modal-content">
        <div class="modal-title">位置共享请求 - {{ pendingShareFrom }}</div>
        <p>{{ pendingShareFrom }} 请求与您共享位置信息，是否接受？</p>
        <div class="modal-buttons">
          <button class="btn btn-primary" @click="respondToShareRequest(true)">接受</button>
          <button class="btn btn-danger" @click="respondToShareRequest(false)">拒绝</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, reactive, nextTick } from 'vue'
import { api } from '@/js/common/api-client.js'
import { useScrollPagedList, watchDebounced } from '@/js/common/use-scroll-paged-list.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { ensureBaiduMap } from '@/js/baidu-map-loader.js'
import { attachHeartbeat } from '../utils/wsHeartbeat'
import { buildWsUrl } from '../js/common/ws-url.js'

const SHARE_UPDATE_INTERVAL = 300000

const mapRef = ref(null)

let map = null
let socket = null
let currentUser = ''

// 必须在使用前声明：fetchFriendPage / watchDebounced 在 setup 阶段就会读取 searchTerm
const searchTerm = ref('')

/** 分页拉取好友（后端 /v1/contacts/list 支持 page/size/keyword） */
async function fetchFriendPage({ page, size }) {
  const body = { page, size }
  const keyword = searchTerm.value.trim()
  if (keyword) body.keyword = keyword

  const response = await api.post('/v1/contacts/list', body)
  if (!response.ok) throw new Error('加载好友列表失败')
  const data = await response.json().catch(() => null)
  // 接口可能返回数组，也可能返回分页对象
  const pageData = Array.isArray(data)
    ? { records: data, page, total: data.length, size, totalPages: 1 }
    : (data || {})

  return { ...pageData, records: pageData.records || [] }
}

const {
  items: friends,
  loading: friendsLoading,
  loadingMore: friendsLoadingMore,
  hasMore: friendsHasMore,
  reload: reloadFriends,
  loadMore: loadMoreFriends,
  onScroll: onFriendListScroll
} = useScrollPagedList({
  fetchPage: fetchFriendPage,
  keyOf: friend => friend.username,
  afterLoad: ({ items }) => {
    items.forEach(f => { if (f.username) fetchAvatar(f.username) })
  },
  onError: () => updateStatus('加载好友列表失败', 'error')
})

watchDebounced(searchTerm, () => { reloadFriends() }, 300)

const markers = reactive({})
const currentShareWith = ref(null)
let myLocationMarker = null
const selectedFriend = ref(null)
let hasLocation = false
let updateTimer = null
const statusMessage = ref('正在连接位置共享服务...')
const statusType = ref('')
const locationInfoVisible = ref(false)
const locationInfoTitle = ref('')
const locationInfoContent = ref('')
const showShareModal = ref(false)
const pendingShareFrom = ref('')
const avatarCache = reactive({})

const accessToken = computed(() => getAccessToken())

/** 从 JWT payload 中取用户名；按 base64url + UTF-8 解析，避免中文用户名乱码导致自判断失败 */
function decodeTokenUsername(token) {
  try {
    const part = String(token).split('.')[1]
    if (!part) return ''
    const base64 = part.replace(/-/g, '+').replace(/_/g, '/')
    const padded = base64.padEnd(base64.length + (4 - (base64.length % 4)) % 4, '=')
    const binary = atob(padded)
    // atob 得到的是 Latin-1 字符串，逐字节还原成 UTF-8 文本
    const json = decodeURIComponent(
      Array.from(binary).map(c => '%' + c.charCodeAt(0).toString(16).padStart(2, '0')).join('')
    )
    return JSON.parse(json).sub || ''
  } catch {
    return ''
  }
}

const filteredFriends = computed(() => {
  const term = searchTerm.value.trim().toLowerCase()
  if (!term) return friends.value
  // 后端已按 keyword 分页过滤，这里再做一层兜底：账户号与昵称都参与匹配
  return friends.value.filter(f =>
    String(f.username || '').toLowerCase().includes(term) ||
    String(f.nickname || '').toLowerCase().includes(term)
  )
})

function getAvatarLetter(target) {
  const name = (target && typeof target === 'object')
    ? (target.nickname || target.username || '')
    : (target || '')
  return Array.from(name || '?')[0].toUpperCase()
}

function getAvatarStyle(username) {
  if (avatarCache[username]) {
    return { backgroundImage: `url(${avatarCache[username]})` }
  }
  return {}
}

async function fetchAvatar(username) {
  if (avatarCache[username]) return
  try {
    const response = await api.get(`/profile/by-username?username=${encodeURIComponent(username)}`)
    if (response.ok) {
      const profile = await response.json()
      if (profile.avatar) {
        const avatarUrl = profile.avatar.startsWith('http')
          ? profile.avatar
          : `https://${window.location.hostname}:8443/uploads/${profile.avatar}`
        avatarCache[username] = avatarUrl
      }
    }
  } catch {
    // 静默处理错误
  }
}

function getColorForUsername(username) {
  const colors = ['#4285f4', '#34a853', '#fbbc05', '#ea4335', '#673ab7', '#ff5722', '#009688', '#795548']
  const hash = username.split('').reduce((acc, char) => char.charCodeAt(0) + acc, 0)
  return colors[hash % colors.length]
}

function isSelfUser(username) {
  if (!username || !currentUser) return false
  return String(username).toLowerCase() === String(currentUser).toLowerCase()
}

/**
 * 服务端会把自己的定位结果也回推给本人（fromUser === 自己）。
 * 本页的自身坐标统一由 myLocationMarker 表示，这里清掉可能被当作好友画出来的自身标记，
 * 避免地图上出现两个“自己”。
 */
function removeSelfOverlay() {
  if (!map) return
  Object.keys(markers).forEach((key) => {
    if (isSelfUser(key)) {
      map.removeOverlay(markers[key])
      delete markers[key]
    }
  })
}

function createColorMarker(color, username) {
  const canvas = document.createElement('canvas')
  canvas.width = 32
  canvas.height = 32
  const ctx = canvas.getContext('2d')

  ctx.beginPath()
  ctx.arc(16, 16, 14, 0, Math.PI * 2)
  ctx.fillStyle = color
  ctx.fill()
  ctx.strokeStyle = 'white'
  ctx.lineWidth = 2
  ctx.stroke()

  if (username) {
    ctx.font = 'bold 14px Arial'
    ctx.fillStyle = 'white'
    ctx.textAlign = 'center'
    ctx.textBaseline = 'middle'
    ctx.fillText(username.charAt(0).toUpperCase(), 16, 16)
  }

  return canvas.toDataURL()
}

function updateStatus(message, type = '') {
  statusMessage.value = message
  statusType.value = type
}

function stopLocationUpdates() {
  if (updateTimer) {
    clearInterval(updateTimer)
    updateTimer = null
  }
}

function startShareLocationUpdates() {
  stopLocationUpdates()
  if (currentShareWith.value) {
    updateTimer = setInterval(updateMyLocation, SHARE_UPDATE_INTERVAL)
    updateMyLocation()
  }
}

function sendLocationUpdate(lng, lat) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return
  socket.send(JSON.stringify({
    type: 'update_location',
    longitude: lng,
    latitude: lat
  }))
}

function updateMyLocation() {
  if (!window.BMapGL) return
  const geolocation = new BMapGL.Geolocation()
  geolocation.getCurrentPosition(function (r) {
    if (this.getStatus() === BMAP_STATUS_SUCCESS) {
      const pt = r.point
      if (myLocationMarker) {
        myLocationMarker.setPosition(pt)
        myLocationMarker.getLabel().setPosition(pt)
      }
      hasLocation = true
      if (socket && socket.readyState === WebSocket.OPEN) {
        sendLocationUpdate(pt.lng, pt.lat)
      }
    } else {
      updateStatus('服务器波动，定位精度可能不准确，如需要请刷新页面或稍后再试', 'error')
      hasLocation = false
    }
  })
}

function updateFriendLocation(username, latitude, longitude, address) {
  if (!map) return
  // 自己的位置只由 myLocationMarker 维护（服务端会把自身定位回推给本人）
  if (isSelfUser(username)) return
  const point = new BMapGL.Point(longitude, latitude)

  if (markers[username]) {
    markers[username].setPosition(point)
    markers[username].address = address
  } else {
    const iconColor = getColorForUsername(username)
    const friendIcon = new BMapGL.Icon(
      createColorMarker(iconColor, username),
      new BMapGL.Size(32, 32)
    )

    const marker = new BMapGL.Marker(point, { icon: friendIcon })
    marker.address = address
    map.addOverlay(marker)
    markers[username] = marker

    marker.addEventListener('click', () => {
      showLocationInfo(username, point, address)
    })
  }

  if (selectedFriend.value === username) {
    showLocationInfo(username, point, address)
  }
}

function showLocationInfo(username, point, address) {
  locationInfoTitle.value = username
  locationInfoContent.value = `
    <div>位置: ${address || '未知位置'}</div>
    <div>坐标: ${point.lat.toFixed(6)}, ${point.lng.toFixed(6)}</div>
    <div>更新时间: ${new Date().toLocaleTimeString()}</div>
  `
  locationInfoVisible.value = true
}

function updateFriendStatus(username, online) {
  const friend = friends.value.find(f => f.username === username)
  if (friend) {
    friend.online = online
  }
}

function selectFriend(username) {
  selectedFriend.value = username

  if (markers[username] && map) {
    showLocationInfo(username, markers[username].getPosition(), markers[username].address)
    map.centerAndZoom(markers[username].getPosition(), 15)
  }
}

function requestLocationShare(friendUsername) {
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    updateStatus('连接未就绪，请稍后再试', 'error')
    return
  }

  if (currentShareWith.value) {
    updateStatus(`请先结束与 ${currentShareWith.value} 的共享，再发起新的共享请求`, 'error')
    return
  }

  socket.send(JSON.stringify({
    type: 'request_share',
    toUser: friendUsername
  }))

  updateStatus(`已向 ${friendUsername} 发送位置共享请求`, 'success')
}

function endLocationShare(friendUsername) {
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    updateStatus('连接未就绪，请稍后再试', 'error')
    return
  }

  socket.send(JSON.stringify({
    type: 'end_share',
    withUser: friendUsername
  }))

  stopLocationUpdates()
  currentShareWith.value = null
  updateStatus(`已结束与 ${friendUsername} 的位置共享`, 'success')
}

function respondToShareRequest(accept) {
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    updateStatus('连接未就绪，请稍后再试', 'error')
    return
  }

  const fromUser = pendingShareFrom.value

  socket.send(JSON.stringify({
    type: 'respond_share',
    fromUser: fromUser,
    accept: accept
  }))

  if (accept) {
    currentShareWith.value = fromUser
    startShareLocationUpdates()
    updateStatus(`已接受 ${fromUser} 的位置共享请求`, 'success')
  } else {
    updateStatus(`已拒绝 ${fromUser} 的位置共享请求`, 'error')
  }

  showShareModal.value = false
  pendingShareFrom.value = ''
}

function showShareRequest(fromUser) {
  if (currentShareWith.value) {
    respondToShareRequestAuto(fromUser, false)
    updateStatus(`已自动拒绝 ${fromUser} 的共享请求，您正在与 ${currentShareWith.value} 共享位置`, 'error')
    return
  }
  pendingShareFrom.value = fromUser
  showShareModal.value = true
}

function respondToShareRequestAuto(fromUser, accept) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return
  socket.send(JSON.stringify({
    type: 'respond_share',
    fromUser: fromUser,
    accept: accept
  }))
}

function handleShareStarted(withUser) {
  currentShareWith.value = withUser
  startShareLocationUpdates()
  updateStatus(`已开始与 ${withUser} 共享位置`, 'success')

  if (selectedFriend.value === withUser && markers[withUser]) {
    showLocationInfo(withUser, markers[withUser].getPosition(), markers[withUser].address)
  }
}

function handleShareRejected(fromUser) {
  updateStatus(`${fromUser} 拒绝了您的位置共享请求`, 'error')
}

function handleShareEnded(withUser, reason) {
  stopLocationUpdates()
  currentShareWith.value = null
  updateStatus(`与 ${withUser} 的位置共享已结束${reason ? ': ' + reason : ''}`, 'error')

  if (markers[withUser] && map) {
    map.removeOverlay(markers[withUser])
    delete markers[withUser]
  }

  if (selectedFriend.value === withUser) {
    locationInfoVisible.value = false
  }
}

function handleWebSocketMessage(message) {
  switch (message.type) {
    case 'system':
      updateStatus(message.content, message.isError ? 'error' : 'success')
      break
    case 'share_request':
      showShareRequest(message.fromUser)
      break
    case 'share_started':
      handleShareStarted(message.withUser)
      break
    case 'share_rejected':
      handleShareRejected(message.fromUser)
      break
    case 'share_ended':
      handleShareEnded(message.withUser, message.reason)
      break
    case 'location_update':
      updateFriendLocation(message.fromUser, message.latitude, message.longitude, message.address)
      break
    case 'friend_status':
      updateFriendStatus(message.username, message.online)
      break
  }
}

function initWebSocket() {
  if (!accessToken.value) return

  const wsUrl = buildWsUrl(`wss://${window.location.hostname}:8443/wss/location-share`, { token: accessToken.value })
  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

  socket.onopen = () => {
    updateStatus('请等待定位', 'success')
    if (!currentUser) currentUser = decodeTokenUsername(accessToken.value)
    if (friends.value.length > 0) {
      const friendUsernames = friends.value.map(f => f.username)
      socket.send(JSON.stringify({
        type: 'subscribe_friends',
        friends: friendUsernames
      }))
    }
  }

  socket.onerror = () => {
    updateStatus('连接服务器失败，正在重试...', 'error')
  }

  socket.onclose = () => {
    updateStatus('连接已断开，正在尝试重新连接...', 'error')
    setTimeout(initWebSocket, 3000)
  }

  socket.onmessage = (event) => {
    try {
      const message = JSON.parse(event.data)
      handleWebSocketMessage(message)
    } catch {
      // 静默处理解析错误
    }
  }
}

function initMap() {
  if (!window.BMapGL) {
    updateStatus('地图加载失败，请刷新页面重试', 'error')
    return
  }

  map = new BMapGL.Map(mapRef.value)
  map.centerAndZoom(new BMapGL.Point(116.404, 39.915), 11)
  map.enableScrollWheelZoom(true)

  map.addControl(new BMapGL.NavigationControl())
  map.addControl(new BMapGL.ScaleControl())

  const geolocation = new BMapGL.Geolocation()
  geolocation.getCurrentPosition(function (r) {
    if (this.getStatus() === BMAP_STATUS_SUCCESS) {
      const pt = r.point
      map.centerAndZoom(pt, 15)
      hasLocation = true

      // 若自身位置已被当作好友标记画出，先移除，保证只有一个“自己”
      removeSelfOverlay()

      const myIcon = new BMapGL.Icon(
        createColorMarker('#4285f4', currentUser),
        new BMapGL.Size(32, 32)
      )
      myLocationMarker = new BMapGL.Marker(pt, { icon: myIcon })
      map.addOverlay(myLocationMarker)

      const label = new BMapGL.Label('我的位置', {
        position: pt,
        offset: new BMapGL.Size(20, -10)
      })
      myLocationMarker.setLabel(label)

      if (socket && socket.readyState === WebSocket.OPEN) {
        sendLocationUpdate(pt.lng, pt.lat)
      }
      updateStatus('定位成功，可以开始位置共享', 'success')
    } else {
      updateStatus('服务器波动，定位失败，请刷新页面或稍后再试', 'error')
      hasLocation = false
    }
  }, { enableHighAccuracy: true })
}

async function initBaiduMap() {
  // 地图脚本按需加载：进入本页才加载，失败会明确报错并可重试
  try {
    await ensureBaiduMap()
  } catch (e) {
    console.error('[map] 百度地图加载失败', e)
    updateStatus('地图加载失败，请检查网络后重试', 'error')
    return
  }
  if (!window.BMapGL) return
  await nextTick()
  initMap()
}

async function loadFriends() {
  updateStatus('正在加载好友列表...')
  const ok = await reloadFriends()
  if (ok) updateStatus('好友列表加载完成', 'success')
}

function handleVisibilityChange() {
  if (document.hidden) {
    stopLocationUpdates()
  } else if (currentShareWith.value) {
    startShareLocationUpdates()
  }
}

function cleanupLocationServices() {
  stopLocationUpdates()
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.close()
  }
}

onMounted(async () => {
  if (!accessToken.value) {
    window.location.href = '/login'
    return
  }

  document.addEventListener('visibilitychange', handleVisibilityChange)
  window.addEventListener('beforeunload', cleanupLocationServices)

  // 提前解析出当前用户名：服务端会把自身定位回推给本人，需要据此识别并去重
  currentUser = decodeTokenUsername(accessToken.value)

  await loadFriends()
  initWebSocket()
  initBaiduMap()
})

onUnmounted(() => {
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  window.removeEventListener('beforeunload', cleanupLocationServices)
  cleanupLocationServices()
})
</script>

<style scoped>
* {
  box-sizing: border-box;
  margin: 0;
  padding: 0;
}

.app-container {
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
  --ls-danger: #d93025;
  --ls-danger-soft: #fce8e6;
  --ls-online: #34a853;
  --ls-offline: #c4c4c4;
  --ls-hover: #f5f6f8;
  --ls-transition: all 0.18s ease;

  display: flex;
  height: 100%;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  background-color: var(--ls-bg);
  color: var(--ls-text);
  line-height: 1.6;
  position: relative;
  overflow: hidden;
}

/* ==================== 侧边栏 ==================== */
.sidebar {
  width: 320px;
  min-width: 260px;
  background: var(--ls-panel);
  border-right: 1px solid var(--ls-border);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.sidebar-header {
  padding: 16px 16px 12px;
  background: var(--ls-panel);
  border-bottom: 1px solid var(--ls-border-soft);
  flex-shrink: 0;
}

.app-title {
  font-size: 16px;
  font-weight: 700;
  margin-bottom: 2px;
  display: flex;
  align-items: center;
  gap: 8px;
  color: var(--ls-text);
}

.title-icon {
  width: 30px;
  height: 30px;
  border-radius: 8px;
  background: var(--ls-accent-soft);
  color: var(--ls-accent);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  flex-shrink: 0;
}

.app-subtitle {
  font-size: 12px;
  color: var(--ls-text-2);
}

/* ==================== 搜索 ==================== */
.search-container {
  position: relative;
  padding: 12px 16px;
  border-bottom: 1px solid var(--ls-border-soft);
  flex-shrink: 0;
}

.search-container > i {
  position: absolute;
  left: 28px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--ls-text-3);
  font-size: 13px;
  pointer-events: none;
}

.search-input {
  width: 100%;
  padding: 9px 12px 9px 34px;
  border: 1px solid transparent;
  border-radius: 8px;
  font-size: 13px;
  font-family: inherit;
  background: var(--ls-bg);
  color: var(--ls-text);
  outline: none;
  transition: var(--ls-transition);
}

.search-input:focus {
  border-color: var(--ls-accent);
  background: var(--ls-panel);
  box-shadow: 0 0 0 3px var(--ls-accent-soft);
}

.search-input::placeholder {
  color: var(--ls-text-3);
}

/* ==================== 好友列表 ==================== */
.friends-container {
  flex: 1;
  overflow-y: auto;
}

.friends-list {
  list-style: none;
}

.friend-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 16px;
  border-bottom: 1px solid var(--ls-border-soft);
  cursor: pointer;
  transition: background-color 0.18s ease;
  position: relative;
}

.friend-item:hover {
  background-color: var(--ls-hover);
}

.friend-item.active {
  background-color: var(--ls-accent-soft);
}

.friend-avatar {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 14px;
  background-size: cover;
  background-position: center;
  flex-shrink: 0;
}

.friend-info {
  flex: 1;
  min-width: 0;
}

.friend-name-row {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 2px;
  min-width: 0;
}

.friend-name {
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: 14px;
  color: var(--ls-text);
  flex: 1;
  min-width: 0;
}

.sharing-tag {
  flex-shrink: 0;
  padding: 1px 7px;
  border-radius: 4px;
  font-size: 11px;
  font-weight: 600;
  background: #e6f4ea;
  color: #137333;
}

.friend-status {
  font-size: 12px;
  color: var(--ls-text-2);
  display: flex;
  align-items: center;
}

.status-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  margin-right: 6px;
  flex-shrink: 0;
}

.status-online {
  background-color: var(--ls-online);
}

.status-offline {
  background-color: var(--ls-offline);
}

.friend-actions {
  display: flex;
  gap: 6px;
  flex-shrink: 0;
}

.no-friends {
  padding: 40px 20px;
  text-align: center;
  color: var(--ls-text-3);
  font-size: 13px;
}

.no-friends.list-more {
  padding: 12px;
  cursor: pointer;
  color: #1a73e8;
}

.no-friends.list-more:hover {
  text-decoration: underline;
}

/* ==================== 按钮 ==================== */
.btn {
  padding: 5px 11px;
  border: 1px solid transparent;
  border-radius: 6px;
  cursor: pointer;
  font-size: 12px;
  font-weight: 600;
  font-family: inherit;
  white-space: nowrap;
  transition: var(--ls-transition);
}

.btn-primary {
  background-color: var(--ls-accent);
  color: #fff;
}

.btn-primary:hover {
  background-color: var(--ls-accent-hover);
}

.btn-danger {
  background-color: var(--ls-danger-soft);
  color: var(--ls-danger);
  border-color: #f6c7c3;
}

.btn-danger:hover {
  background-color: var(--ls-danger);
  color: #fff;
  border-color: var(--ls-danger);
}

/* ==================== 地图区域 ==================== */
.map-container {
  flex: 1;
  height: 100%;
  min-width: 0;
  position: relative;
  background: var(--ls-panel);
}

#locationMap {
  width: 100%;
  height: 100%;
}

.status-bar {
  position: absolute;
  bottom: 20px;
  left: 20px;
  background-color: var(--ls-panel);
  padding: 9px 14px;
  border-radius: 8px;
  font-size: 13px;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.12);
  border: 1px solid var(--ls-border);
  max-width: 400px;
  color: var(--ls-text);
}

.status-bar.error {
  border-color: #f6c7c3;
  background-color: var(--ls-danger-soft);
  color: var(--ls-danger);
}

.status-bar.success {
  border-color: #ceead6;
  background-color: #e6f4ea;
  color: #137333;
}

.location-info {
  position: absolute;
  top: 16px;
  right: 16px;
  background-color: var(--ls-panel);
  padding: 14px 16px;
  border-radius: 10px;
  font-size: 14px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.12);
  border: 1px solid var(--ls-border);
  max-width: 300px;
}

.location-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  margin-bottom: 10px;
}

.location-title {
  font-weight: 600;
  font-size: 14px;
  color: var(--ls-text);
}

.close-btn {
  background: none;
  border: none;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  font-size: 16px;
  line-height: 1;
  cursor: pointer;
  color: var(--ls-text-3);
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  transition: var(--ls-transition);
}

.close-btn:hover {
  background: var(--ls-hover);
  color: var(--ls-text);
}

.location-detail {
  font-size: 12px;
  color: var(--ls-text-2);
  line-height: 1.6;
}

/* ==================== 共享状态标记 ==================== */
.friend-item.share-active::before {
  content: "";
  position: absolute;
  top: 0;
  left: 0;
  width: 3px;
  height: 100%;
  background-color: var(--ls-online);
}

/* ==================== 共享请求弹窗（蒙层限制在本页内） ==================== */
.modal {
  display: none;
  position: absolute;
  inset: 0;
  z-index: 100;
  background-color: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(3px);
  align-items: center;
  justify-content: center;
}

.modal-visible {
  display: flex;
}

.modal-content {
  background-color: var(--ls-panel);
  padding: 24px;
  border-radius: 12px;
  width: 400px;
  max-width: 90%;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.14);
  border: 1px solid var(--ls-border);
}

.modal-title {
  font-weight: 600;
  margin-bottom: 10px;
  font-size: 15px;
  color: var(--ls-text);
}

.modal-content p {
  font-size: 13px;
  color: var(--ls-text-2);
  line-height: 1.6;
}

.modal-buttons {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 20px;
}

.modal-buttons .btn {
  padding: 8px 18px;
}

/* ==================== 滚动条 ==================== */
.friends-container::-webkit-scrollbar {
  width: 8px;
}

.friends-container::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.friends-container::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.friends-container::-webkit-scrollbar-track {
  background: transparent;
}

/* ==================== 窄屏适配 ==================== */
@media (max-width: 768px) {
  .app-container {
    flex-direction: column;
  }

  .sidebar {
    width: 100%;
    min-width: 0;
    height: 40%;
    flex-shrink: 0;
    border-right: none;
    border-bottom: 1px solid var(--ls-border);
  }

  .map-container {
    flex: 1;
    height: auto;
    min-height: 0;
  }
}
</style>
