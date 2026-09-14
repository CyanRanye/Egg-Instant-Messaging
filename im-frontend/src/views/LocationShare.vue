<template>
  <div class="app-container">
    <!-- 侧边栏 -->
    <div class="sidebar">
      <div class="sidebar-header">
        <div class="app-title">
          <span>好友位置共享</span>
        </div>
        <div class="app-subtitle">与好友实时分享您的位置</div>
      </div>

      <div class="search-container">
        <input
          type="text"
          class="search-input"
          v-model="searchTerm"
          placeholder="搜索好友..."
        >
      </div>

      <div class="friends-container">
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
                {{ getAvatarLetter(friend.username) }}
              </template>
            </div>
            <div class="friend-info">
              <div class="friend-name">{{ friend.username }}</div>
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
        <div class="no-friends" v-else>
          暂无好友，添加好友开始位置共享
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
import { getAccessToken } from '@/js/common/token-manager.js'

const SHARE_UPDATE_INTERVAL = 300000

const mapRef = ref(null)

let map = null
let socket = null
let currentUser = ''
const friends = ref([])
const markers = reactive({})
const currentShareWith = ref(null)
let myLocationMarker = null
const selectedFriend = ref(null)
let hasLocation = false
let updateTimer = null
const searchTerm = ref('')
const statusMessage = ref('正在连接位置共享服务...')
const statusType = ref('')
const locationInfoVisible = ref(false)
const locationInfoTitle = ref('')
const locationInfoContent = ref('')
const showShareModal = ref(false)
const pendingShareFrom = ref('')
const avatarCache = reactive({})

const accessToken = computed(() => getAccessToken())

const filteredFriends = computed(() => {
  if (!searchTerm.value.trim()) return friends.value
  const term = searchTerm.value.trim().toLowerCase()
  return friends.value.filter(f => f.username.toLowerCase().includes(term))
})

function getAvatarLetter(username) {
  return username.charAt(0).toUpperCase()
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

  const wsUrl = `wss://${window.location.hostname}:8443/wss/location-share?token=${accessToken.value}`
  socket = new WebSocket(wsUrl)

  socket.onopen = () => {
    updateStatus('请等待定位', 'success')
    try {
      const payload = accessToken.value.split('.')[1]
      const decoded = JSON.parse(atob(payload))
      currentUser = decoded.sub
    } catch {
      currentUser = '匿名用户'
    }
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

function waitForBMapGL() {
  return new Promise((resolve) => {
    if (window.BMapGL) {
      resolve()
      return
    }
    let attempts = 0
    const maxAttempts = 100
    const timer = setInterval(() => {
      attempts++
      if (window.BMapGL) {
        clearInterval(timer)
        resolve()
      } else if (attempts >= maxAttempts) {
        clearInterval(timer)
        updateStatus('百度地图加载失败，请刷新页面重试', 'error')
        resolve()
      }
    }, 100)
  })
}

async function initBaiduMap() {
  await waitForBMapGL()
  if (!window.BMapGL) return
  await nextTick()
  initMap()
}

async function loadFriends() {
  updateStatus('正在加载好友列表...')
  try {
    const response = await api.post('/v1/contacts/list', {})
    const data = await response.json().catch(() => [])
    friends.value = data || []
    friends.value.forEach(f => {
      if (f.username) fetchAvatar(f.username)
    })
    updateStatus('好友列表加载完成', 'success')
  } catch {
    updateStatus('加载好友列表失败', 'error')
  }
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
  display: flex;
  min-height: 100vh;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  background-color: #f8f9fa;
  color: #333;
  line-height: 1.6;
}

.sidebar {
  width: 360px;
  background: white;
  border-right: 1px solid #e0e0e0;
  display: flex;
  flex-direction: column;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.08);
  z-index: 10;
}

.sidebar-header {
  padding: 20px;
  background: linear-gradient(135deg, #4285f4, #5a93f5);
  color: white;
}

.app-title {
  font-size: 20px;
  font-weight: 600;
  margin-bottom: 5px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.app-subtitle {
  font-size: 13px;
  opacity: 0.9;
}

.search-container {
  padding: 16px;
  background-color: #f8f9fa;
  border-bottom: 1px solid #e0e0e0;
}

.search-input {
  width: 100%;
  padding: 10px 14px;
  border: 1px solid #e0e0e0;
  border-radius: 8px;
  font-size: 14px;
  background: white url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='16' height='16' fill='%23999' viewBox='0 0 16 16'%3E%3Cpath d='M11.742 10.344a6.5 6.5 0 1 0-1.397 1.398h-.001c.03.04.062.078.098.115l3.85 3.85a1 1 0 0 0 1.415-1.414l-3.85-3.85a1.007 1.007 0 0 0-.115-.1zM12 6.5a5.5 5.5 0 1 1-11 0 5.5 5.5 0 0 1 11 0z'/%3E%3C/svg%3E") no-repeat 14px center;
  padding-left: 40px;
  transition: all 0.3s;
  outline: none;
}

.search-input:focus {
  border-color: #4285f4;
  box-shadow: 0 0 0 2px rgba(66, 133, 244, 0.2);
}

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
  padding: 14px 16px;
  border-bottom: 1px solid #e0e0e0;
  cursor: pointer;
  transition: background-color 0.2s;
}

.friend-item:hover {
  background-color: #f5f7fa;
}

.friend-item.active {
  background-color: #e8f4fd;
  border-left: 3px solid #4285f4;
}

.friend-avatar {
  width: 44px;
  height: 44px;
  border-radius: 50%;
  background-color: #e0e0e0;
  margin-right: 12px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  color: #555;
  background-size: cover;
  background-position: center;
  flex-shrink: 0;
}

.friend-info {
  flex: 1;
  min-width: 0;
}

.friend-name {
  font-weight: 600;
  margin-bottom: 4px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  font-size: 15px;
}

.friend-status {
  font-size: 13px;
  color: #666;
  display: flex;
  align-items: center;
}

.status-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  margin-right: 6px;
}

.status-online {
  background-color: #34a853;
}

.status-offline {
  background-color: #9e9e9e;
}

.friend-actions {
  display: flex;
  gap: 8px;
}

.btn {
  padding: 6px 12px;
  border: none;
  border-radius: 6px;
  cursor: pointer;
  font-size: 13px;
  font-weight: 500;
  transition: all 0.2s;
}

.btn-primary {
  background-color: #4285f4;
  color: white;
}

.btn-primary:hover {
  background-color: #3367d6;
}

.btn-danger {
  background-color: #ea4335;
  color: white;
}

.btn-danger:hover {
  background-color: #d32f2f;
}

.no-friends {
  padding: 40px 20px;
  text-align: center;
  color: #666;
}

.map-container {
  flex: 1;
  position: relative;
  background: white;
}

#locationMap {
  width: 100%;
  height: 100%;
}

.status-bar {
  position: absolute;
  bottom: 20px;
  left: 20px;
  background-color: white;
  padding: 10px 16px;
  border-radius: 8px;
  font-size: 14px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.08);
  border-left: 4px solid #4285f4;
  max-width: 400px;
}

.status-bar.error {
  border-left-color: #ea4335;
}

.status-bar.success {
  border-left-color: #34a853;
}

.location-info {
  position: absolute;
  top: 20px;
  right: 20px;
  background-color: white;
  padding: 16px;
  border-radius: 8px;
  font-size: 14px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.08);
  max-width: 300px;
}

.location-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.location-title {
  font-weight: 600;
  font-size: 16px;
}

.close-btn {
  background: none;
  border: none;
  font-size: 18px;
  cursor: pointer;
  color: #666;
}

.location-detail {
  font-size: 13px;
  color: #666;
  line-height: 1.5;
}

.modal {
  display: none;
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background-color: rgba(0, 0, 0, 0.5);
  z-index: 1000;
  align-items: center;
  justify-content: center;
}

.modal-visible {
  display: flex;
}

.modal-content {
  background-color: white;
  padding: 24px;
  border-radius: 12px;
  width: 400px;
  max-width: 90%;
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.2);
}

.modal-title {
  font-weight: 600;
  margin-bottom: 12px;
  font-size: 18px;
}

.modal-buttons {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  margin-top: 20px;
}

.share-active {
  position: relative;
}

.share-active::before {
  content: "";
  position: absolute;
  top: 0;
  left: 0;
  width: 3px;
  height: 100%;
  background-color: #34a853;
}

@media (max-width: 768px) {
  .app-container {
    flex-direction: column;
  }

  .sidebar {
    width: 100%;
    height: auto;
    max-height: 40vh;
  }

  .map-container {
    height: 60vh;
  }
}

@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

.fade-in {
  animation: fadeIn 0.3s ease-in;
}
</style>