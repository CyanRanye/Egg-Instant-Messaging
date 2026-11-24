<template>
  <div class="rc-page">
    <!-- 顶部导航栏 -->
    <nav class="rc-navbar">
      <div class="rc-navbar-left">
        <button class="rc-back-btn" @click="goBack">
          <i class="fas fa-arrow-left"></i> 返回
        </button>
        <span class="rc-navbar-title">
          <i class="fas fa-desktop"></i> 远程控屏
        </span>
        <span class="rc-status-badge" :class="connectionBadgeClass">
          <i class="fas fa-circle"></i> {{ connectionStatusText }}
        </span>
      </div>
      <div>
        <span class="rc-role-display" v-html="roleDisplayHtml"></span>
      </div>
    </nav>

    <!-- 主容器 -->
    <div class="rc-main-container">
      <!-- 左侧好友列表 -->
      <div class="rc-sidebar" :class="{ hidden: sidebarHidden }">
        <div class="rc-sidebar-header">
          <h3><i class="fas fa-users"></i> 在线好友</h3>
          <input class="rc-contact-search" type="text" v-model="contactSearch"
                 placeholder="搜索好友..." @input="filterContacts">
        </div>
        <div class="rc-contact-list" @scroll="onContactListScroll">
          <div v-if="showContactLoading" class="rc-contact-empty">
            <i class="fas fa-spinner fa-spin"></i> 加载中...
          </div>
          <div v-else-if="contactLoadError" class="rc-contact-empty rc-contact-error">
            <i class="fas fa-exclamation-circle"></i> 加载失败
          </div>
          <div v-else-if="filteredContacts.length === 0" class="rc-contact-empty">
            {{ contactSearch ? '未找到匹配的好友' : '暂无在线好友' }}
          </div>
          <div v-for="contact in filteredContacts" :key="contact.username"
               class="rc-contact-item"
               :class="{ selected: selectedContact === contact.username }"
               @click="selectedContact = contact.username">
            <div
               class="rc-contact-avatar"
               :style="getAvatarStyle(contact.username)"
            >
              <template v-if="!avatarCache[contact.username]">
                {{ getAvatarLetter(contact) }}
              </template>
            </div>
            <div class="rc-contact-info">
              <div class="rc-contact-name">{{ contact.nickname || contact.username }}</div>
            </div>
            <button class="rc-btn rc-btn-primary rc-btn-sm"
                    @click.stop="requestRemoteControl(contact.username)">
              <i class="fas fa-play"></i> 控制
            </button>
          </div>
          <div v-if="contactsLoadingMore" class="rc-contact-empty">
            <i class="fas fa-spinner fa-spin"></i> 加载更多...
          </div>
          <div
            v-else-if="contactsHasMore && !showContactLoading"
            class="rc-contact-empty rc-contact-more"
            @click="loadMoreContacts"
          >
            加载更多
          </div>
        </div>
      </div>

      <!-- 右侧内容区 -->
      <div class="rc-content">
        <!-- 空状态 -->
        <div class="rc-empty-state" v-if="showEmptyState" v-html="emptyStateHtml"></div>

        <!-- 被控中状态 -->
        <div class="rc-host-state" :class="{ active: showHostState }">
          <i class="fas fa-shield-alt"></i>
          <h2>正在被控制</h2>
          <p>{{ hostStateInfo }}</p>
          <div class="rc-host-state-tips">
            <div class="rc-tip-item">
              <span>请勿最小化 EIM 窗口，否则控制方将无法继续操作</span>
            </div>
            <div class="rc-tip-item">
              <span>控制方可操作你的鼠标和键盘</span>
            </div>
            <div class="rc-tip-item">
              <span>可按 ESC 键紧急断开连接</span>
            </div>
          </div>
        </div>

        <!-- 视频容器 -->
        <div class="rc-video-container" :class="{ active: showVideo }">
          <video ref="remoteVideoRef" autoplay playsinline muted
                 @loadedmetadata="onVideoLayoutChange"
                 @resize="onVideoLayoutChange"></video>
          <div class="rc-control-overlay" :class="{ active: showOverlay }"
               @pointerdown="onPointerDown"
               @pointermove="onPointerMove"
               @pointerup="onPointerUp"
               @pointercancel="onPointerCancel"
               @wheel.prevent="onWheel"
               @contextmenu.prevent>
            <span class="rc-overlay-hint"><i class="fas fa-mouse-pointer"></i> 按 ESC 断开</span>
          </div>
        </div>

        <!-- 状态栏 -->
        <div class="rc-status-bar" :class="{ active: showStatusBar }">{{ statusText }}</div>

        <!-- 工具栏 -->
        <div class="rc-toolbar" :class="{ active: showToolbar }">
          <button class="rc-tool-btn" @click="toggleFullscreen" title="全屏">
            <i class="fas fa-expand"></i> <span>全屏</span>
          </button>
          <button class="rc-tool-btn" @click="showHelp" title="帮助">
            <i class="fas fa-question-circle"></i> <span>帮助</span>
          </button>
          <div class="rc-toolbar-divider"></div>
          <button class="rc-tool-btn rc-tool-btn-danger" @click="disconnectControl" title="断开连接">
            <i class="fas fa-power-off"></i> <span>断开</span>
          </button>
        </div>
      </div>
    </div>

    <!-- 被控端预览悬浮窗 -->
    <div class="rc-host-preview" :class="{ active: showPreview }">
      <div class="rc-preview-label"><i class="fas fa-eye"></i> 正在共享</div>
      <video ref="localPreviewRef" autoplay playsinline muted></video>
      <div class="rc-minimize-hint">被控端窗口最小化后控制方将无法操作</div>
    </div>

    <!-- 控制请求弹窗 -->
    <div class="rc-modal-overlay" :class="{ active: showRequestModal }">
      <div class="rc-modal-box">
        <div
          class="rc-modal-avatar"
          :style="getAvatarStyle(requestorName)"
        >
          <template v-if="!avatarCache[requestorName]">
            {{ requestorAvatar }}
          </template>
        </div>
        <h3>{{ requestorName }}</h3>
        <p>想要远程控制你的电脑屏幕</p>
        <p class="rc-modal-warning">
          <i class="fas fa-exclamation-triangle"></i>
          接受后对方将能查看并操作你的屏幕
        </p>
        <div class="rc-modal-buttons">
          <button class="rc-btn rc-btn-success" @click="acceptControl">
            <i class="fas fa-check"></i> 接受
          </button>
          <button class="rc-btn rc-btn-danger" @click="rejectControl">
            <i class="fas fa-times"></i> 拒绝
          </button>
        </div>
      </div>
    </div>

    <!-- Web端环境提示 -->
    <div class="rc-web-warning" :class="{ active: showWebWarning }">
      <div class="rc-web-warning-box">
        <i class="fas fa-desktop"></i>
        <h2>远程控屏 - Web 端</h2>
        <p>您正在使用浏览器访问远程控屏。<br>
          Web 端<strong>只能作为控制端</strong>查看远程屏幕，<br />
          无法作为<strong>被控端</strong>共享屏幕。
        </p>
        <p class="rc-web-warning-hint">如需完整功能，请使用桌面版 EIM</p>
        <button class="rc-btn rc-btn-primary" @click="showWebWarning = false">知道了</button>
      </div>
    </div>

    <!-- 被控中红色横幅 -->
    <div class="rc-controlled-banner" :class="{ active: showBanner }">
      <i class="fas fa-exclamation-triangle"></i>
      <span>{{ controllerInfo }}</span>
      <button class="rc-emergency-btn" @click="emergencyStop">
        <i class="fas fa-stop"></i> 紧急停止 (ESC)
      </button>
    </div>

    <!-- Toast 容器 -->
    <div class="rc-toast-container">
      <div v-for="toast in toasts" :key="toast.id"
           class="rc-toast" :class="'rc-toast-' + toast.type"
           :style="{ opacity: toast.opacity }">
        <i :class="toast.iconClass"></i> {{ toast.message }}
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useAvatar } from '@/composables/useAvatar.js'
import { useRouter } from 'vue-router'
import { startHeartbeat, stopHeartbeat } from '@/js/common/online.js'
import { api } from '@/js/common/api-client.js'
import { useScrollPagedList, watchDebounced } from '@/js/common/use-scroll-paged-list.js'
import { getAccessToken, getValidAccessToken } from '@/js/common/token-manager.js'
import { returnToLogin } from '@/js/common/desktop-nav.js'
import { RemoteControl } from '@/js/remote-control.js'

const router = useRouter()

const currentUsername = ref(localStorage.getItem('username') || '我')

let rcInstance = null
const contactSearch = ref('')
const selectedContact = ref(null)
const sidebarHidden = ref(false)
const showEmptyState = ref(true)
const emptyStateHtml = ref('')
const showHostState = ref(false)
const hostStateInfo = ref('对方正在远程控制你的电脑屏幕，请保持 EIM 窗口在前台可见')
const showVideo = ref(false)
const showOverlay = ref(false)
const showStatusBar = ref(false)
const showToolbar = ref(false)
const statusText = ref('')
const showPreview = ref(false)
const showRequestModal = ref(false)
const requestorName = ref('')
const requestorAvatar = ref('?')

const avatarCache = reactive({})
/** 账户号 -> 昵称：提示文案里统一显示昵称，取不到再回退账户号 */
const nicknameCache = reactive({})
const { getAvatarLetter, getAvatarStyle } = useAvatar({ avatarCache: avatarCache, nicknames: nicknameCache })

function nameOf(username) {
  if (!username) return ''
  return nicknameCache[username] || username
}

async function fetchAvatar(username) {
  if (!username || avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const response = await api.get('/profile/by-username?username=' + encodeURIComponent(username))
    if (response.ok) {
      const profile = await response.json()
      if (profile.nickname) nicknameCache[username] = profile.nickname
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
const showBanner = ref(false)
const controllerInfo = ref('')
const showWebWarning = ref(false)
const roleDisplayHtml = ref('')
const connectionStatusText = ref('未连接')
const connectionBadgeClass = ref('idle')
const showContactLoading = ref(true)
const contactLoadError = ref(false)

/** 分页拉取好友（后端 /v1/contacts/list 支持 page/size/keyword） */
async function fetchContactPage({ page, size }) {
  const body = { page, size }
  const kw = contactSearch.value.trim()
  if (kw) body.keyword = kw

  const resp = await api.post('/v1/contacts/list', body)
  if (!resp.ok) throw new Error('加载好友列表失败')
  const data = await resp.json().catch(() => null)
  // 接口可能返回数组，也可能返回分页对象
  const pageData = Array.isArray(data)
    ? { records: data, page, total: data.length, size, totalPages: 1 }
    : (data || {})

  return {
    ...pageData,
    // 自己不作为可被控好友展示
    records: (pageData.records || []).filter(c => c && c.username !== currentUsername.value)
  }
}

const {
  items: allContacts,
  loading: contactsLoading,
  loadingMore: contactsLoadingMore,
  hasMore: contactsHasMore,
  reload: reloadContacts,
  loadMore: loadMoreContacts,
  onScroll: onContactListScroll
} = useScrollPagedList({
  fetchPage: fetchContactPage,
  keyOf: contact => contact.username,
  afterLoad: ({ items }) => {
    contactLoadError.value = false
    showContactLoading.value = false
    items.forEach(c => { if (c.username) fetchAvatar(c.username) })
  },
  onError: () => {
    contactLoadError.value = true
    showContactLoading.value = false
  }
})

watchDebounced(contactSearch, () => { reloadContacts() }, 300)
const toasts = reactive([])
let toastIdCounter = 0
let pendingController = null
/** 服务端签发的控制会话凭据，接受/拒绝时原样带回 */
let pendingSessionId = null
let isControlling = false
const btnMap = { 0: 'left', 1: 'middle', 2: 'right' }

// 鼠标移动 / 滚轮合并发送，避免每个事件都走一次 IPC + PowerShell
const MOVE_FLUSH_INTERVAL = 8
let moveTimer = null
let pendingMove = null

// RC-METRICS-START（临时测量：控制端，测试后删除）
const rcCtlMetrics = { pointerMoves: 0, mergedOverwrites: 0, movesSent: 0, downs: 0 }
if (typeof window !== 'undefined') {
  window.__rcCtlMetrics = rcCtlMetrics
  setInterval(() => {
    try { window.electronAPI?.rcMetricsReport?.({ controller: { ...rcCtlMetrics } }) } catch (e) { /* ignore */ }
  }, 5000)
}
// RC-METRICS-END
let wheelTimer = null
let wheelAccumY = 0
let wheelAccumX = 0
let wheelMode = 0

const remoteVideoRef = ref(null)
const localPreviewRef = ref(null)

const filteredContacts = computed(() => {
  if (!contactSearch.value.trim()) return allContacts.value
  const q = contactSearch.value.trim().toLowerCase()
  return allContacts.value.filter(c => c.username.toLowerCase().includes(q))
})

function showToast(message, type = 'info', duration = 4000) {
  const icons = { info: 'fa-info-circle', success: 'fa-check-circle', warning: 'fa-exclamation-triangle', error: 'fa-times-circle' }
  const id = ++toastIdCounter
  const toast = reactive({ id, message, type, opacity: 1, iconClass: 'fas ' + (icons[type] || icons.info) })
  toasts.push(toast)
  setTimeout(() => {
    toast.opacity = 0
    setTimeout(() => {
      const idx = toasts.findIndex(t => t.id === id)
      if (idx !== -1) toasts.splice(idx, 1)
    }, 300)
  }, duration)
}

async function init() {
  // accessToken 只存在内存里，刷新页面后必为空；此时必须先用 HttpOnly Cookie 静默续期，
  // 否则会在 App.vue 引导完成之前就被误判为“未登录”直接踢回登录页
  let accessToken = getAccessToken()
  if (!accessToken) {
    accessToken = await getValidAccessToken()
  }
  if (!accessToken) {
    returnToLogin(router)
    return
  }

  const isElectron = !!(window.electronAPI && window.electronAPI.rcMouseMove)
  if (!isElectron) {
    showWebWarning.value = true
  }

  rcInstance = new RemoteControl()
  // 把 video 元素交给实例（原先从未调用，导致 ontrack 时无元素可赋值、画面始终为空）
  rcInstance.setVideoElement(remoteVideoRef.value)
  rcInstance.setLocalPreviewElement(localPreviewRef.value)

  rcInstance.onConnected = () => {
    connectionBadgeClass.value = 'active'
    connectionStatusText.value = '服务器已连接'
    loadContacts()
  }

  rcInstance.onControlRequest = (from, sessionId) => {
    const isElectron = !!(window.electronAPI && window.electronAPI.rcMouseMove)
    if (!isElectron) {
      showToast('Web 端无法作为被控端，已自动拒绝', 'warning', 5000)
      rcInstance.rejectControl(from, sessionId)
      return
    }
    pendingController = from
    pendingSessionId = sessionId || null
    requestorName.value = nameOf(from) + ' 请求远程控制你的屏幕'
    requestorAvatar.value = getAvatarLetter(from)
    fetchAvatar(from)
    showRequestModal.value = true
  }

  rcInstance.onControlAccepted = () => {
    showToast('对方已接受控制请求', 'success')
    rcInstance.startControllerConnection().catch(err => {
      showToast('建立连接失败: ' + (err?.message || '未知错误'), 'error')
      resetUI()
    })
    switchToControlView()
  }

  rcInstance.onControlRejected = (from) => {
    showToast(nameOf(from) + ' 拒绝了你的控制请求', 'warning')
    resetUI()
  }

  rcInstance.onControlError = (reason) => {
    showToast('控制失败: ' + reason, 'error')
    resetUI()
  }

  rcInstance.onControlEnded = (reason) => {
    if (rcInstance.role === 'host') {
      showBanner.value = false
      showPreview.value = false
      showToast('控制已结束' + (reason ? ': ' + reason : ''), 'info', 5000)
    } else if (rcInstance.role === 'controller') {
      showToast('远程连接已断开' + (reason ? ': ' + reason : ''), 'warning', 5000)
    }
    isControlling = false
    resetUI()
  }

  rcInstance.onRemoteVideoReady = (stream) => {
    nextTick(() => {
      if (remoteVideoRef.value) {
        remoteVideoRef.value.srcObject = stream
        rcInstance && rcInstance.invalidateVideoRect()
      }
    })
  }

  rcInstance.onLog = (msg) => {
    statusText.value = msg
  }

  rcInstance.onStatusChange = (type, data) => {
    if (type === 'connected') {
      if (rcInstance.role === 'controller') {
        showToolbar.value = true
        showOverlay.value = true
      }
    }
  }

  // 顶部状态徽标直接显示当前媒体形态，便于内网/公网部署时排查
  rcInstance.onMediaModeChange = (mode) => {
    connectionStatusText.value = mode === 'trtc'
      ? '服务器已连接 · TRTC 中继'
      : '服务器已连接 · 内网直连'
  }

  rcInstance.connectSocket(accessToken)
  updateRoleDisplay()
  startHeartbeat()

  setDefaultEmptyState()
}

function setDefaultEmptyState() {
  emptyStateHtml.value = `
    <i class="fas fa-hand-pointer"></i>
    <h2>远程控屏</h2>
    <p>选择一个在线好友，点击「控制」按钮即可远程查看并控制对方的电脑屏幕。
      被控端需要安装桌面版 EIM 并授予屏幕捕获权限。</p>
    <p style="margin-top:16px;font-size:12px;">被控端可随时按 ESC 断开连接</p>
  `
}

async function loadContacts() {
  showContactLoading.value = true
  contactLoadError.value = false
  await reloadContacts()
}

function filterContacts() {
  // computed 自动响应 contactSearch.value 的变化
}

function requestRemoteControl(username) {
  if (!rcInstance || !rcInstance.socket || rcInstance.socket.readyState !== WebSocket.OPEN) {
    showToast('信令连接未就绪，请稍后重试', 'error')
    return
  }
  rcInstance.requestControl(username).catch(err => {
    showToast('发送控制请求失败: ' + err.message, 'error')
  })
  emptyStateHtml.value = `
    <i class="fas fa-spinner fa-spin"></i>
    <h2>正在请求控制...</h2>
    <p>等待 <strong>${nameOf(username)}</strong> 接受控制请求</p>
    <p style="margin-top:16px;font-size:12px;color:var(--text-secondary);">按 ESC 可取消请求</p>
  `
  statusText.value = '等待 ' + nameOf(username) + ' 接受控制请求...'
  showStatusBar.value = true
}

function acceptControl() {
  showRequestModal.value = false
  if (pendingController && rcInstance) {
    rcInstance.acceptControl(pendingController, pendingSessionId)
    showBanner.value = true
    controllerInfo.value = nameOf(pendingController) + ' 正在控制你的屏幕'
    showPreview.value = true
    nextTick(() => {
      if (localPreviewRef.value && rcInstance.localStream) {
        localPreviewRef.value.srcObject = rcInstance.localStream
      }
    })
    switchToHostView()
  }
  pendingController = null
  pendingSessionId = null
}

function rejectControl() {
  showRequestModal.value = false
  if (pendingController && rcInstance) {
    rcInstance.rejectControl(pendingController, pendingSessionId)
  }
  pendingController = null
  pendingSessionId = null
}

function emergencyStop() {
  if (rcInstance) {
    rcInstance.stopControl('被控端紧急停止')
    showBanner.value = false
    showPreview.value = false
    resetUI()
  }
}

function disconnectControl() {
  if (rcInstance) {
    rcInstance.stopControl('用户主动断开')
    resetUI()
  }
}

function toggleFullscreen() {
  if (!document.fullscreenElement) {
    document.documentElement.requestFullscreen().catch(() => {})
  } else {
    document.exitFullscreen().catch(() => {})
  }
  // 全屏切换后容器尺寸会变，稍等布局稳定再让坐标缓存失效
  setTimeout(onVideoLayoutChange, 120)
}

function showHelp() {
  showToast('鼠标操作：直接操作远程屏幕 | 键盘输入：按键将发送到远程电脑 | 滚轮：支持远程页面滚动 | ESC：断开连接', 'info', 6000)
}

function switchToControlView() {
  showEmptyState.value = false
  showVideo.value = true
  showOverlay.value = true
  showToolbar.value = true
  showStatusBar.value = true
  statusText.value = '正在控制远程电脑...'
  roleDisplayHtml.value = '<i class="fas fa-hand-pointer"></i> 控制中'
  sidebarHidden.value = true
  isControlling = true
  // 收起侧边栏会改变视频容器尺寸，布局稳定后让坐标缓存失效
  nextTick(() => { rcInstance && rcInstance.invalidateVideoRect() })
}

function switchToHostView() {
  showEmptyState.value = false
  showHostState.value = true
  roleDisplayHtml.value = '<i class="fas fa-shield-alt" style="color:#f44336"></i> 被控中'
  statusText.value = '等待连接...'
  showStatusBar.value = true
  sidebarHidden.value = true
}

function resetUI() {
  showEmptyState.value = true
  showHostState.value = false
  showVideo.value = false
  showOverlay.value = false
  showToolbar.value = false
  showStatusBar.value = false
  showPreview.value = false
  showBanner.value = false
  sidebarHidden.value = false
  isControlling = false
  clearControlTimers()
  setDefaultEmptyState()
  updateRoleDisplay()
  if (remoteVideoRef.value) {
    remoteVideoRef.value.srcObject = null
  }
  if (localPreviewRef.value) {
    localPreviewRef.value.srcObject = null
  }
}

function updateRoleDisplay() {
  const isElectron = !!(window.electronAPI && window.electronAPI.rcMouseMove)
  roleDisplayHtml.value = isElectron
      ? '<i class="fas fa-desktop"></i> 桌面端'
      : '<i class="fas fa-globe"></i> web 端'
}

function sendControl(msg) {
  // 统一输入通道：内网 native 走 WebRTC DataChannel，公网 TRTC 走自建 WSS 信令。
  // 页面不感知媒体形态，也不需要判断 dataChannel 是否打开。
  if (rcInstance) rcInstance.sendControlInput(msg)
}

function canControl() {
  return !!(isControlling && rcInstance && rcInstance.role === 'controller')
}

function mapToScreen(clientX, clientY) {
  if (!rcInstance || !remoteVideoRef.value) return null
  // 返回 { x, y, inside }；inside=false 表示落在黑边/画面之外，事件应丢弃
  return rcInstance.mapToScreen(clientX, clientY, remoteVideoRef.value)
}

/** 取消待发的移动并立即发送当前坐标（保证 down 发生在正确位置） */
function sendMoveNow(pos) {
  if (moveTimer) {
    clearTimeout(moveTimer)
    moveTimer = null
  }
  pendingMove = null
  if (pos && pos.inside) {
    rcCtlMetrics.movesSent++ // RC-METRICS
    sendControl({ type: 'mouse_move', x: pos.x, y: pos.y })
  }
}

function queueMove(pos) {
  if (!pos) return
  rcCtlMetrics.pointerMoves++ // RC-METRICS
  if (!pos.inside) {
    pendingMove = null
    return
  }
  if (pendingMove) rcCtlMetrics.mergedOverwrites++ // RC-METRICS
  pendingMove = { x: pos.x, y: pos.y }
  if (moveTimer) return
  moveTimer = setTimeout(() => {
    moveTimer = null
    const move = pendingMove
    pendingMove = null
    if (move) {
      rcCtlMetrics.movesSent++ // RC-METRICS
      sendControl({ type: 'mouse_move', x: move.x, y: move.y })
    }
  }, MOVE_FLUSH_INTERVAL)
}

function onPointerDown(e) {
  if (!canControl()) return
  if (e.pointerType === 'mouse' && e.button !== 0 && e.button !== 1 && e.button !== 2) return
  const pos = mapToScreen(e.clientX, e.clientY)
  if (!pos || !pos.inside) return
  e.preventDefault()
  // 指针捕获：拖出覆盖层/窗口后仍然能收到 pointerup，避免被控端按钮卡在按下状态
  try { e.currentTarget.setPointerCapture(e.pointerId) } catch (err) { /* ignore */ }
  sendMoveNow(pos)
  rcCtlMetrics.downs++ // RC-METRICS
  sendControl({ type: 'mouse_down', button: btnMap[e.button] || 'left' })
}

function onPointerMove(e) {
  if (!canControl()) return
  // 指针捕获后即使移出画面也会收到事件，这里用 inside 过滤
  queueMove(mapToScreen(e.clientX, e.clientY))
}

function onPointerUp(e) {
  if (!canControl()) return
  sendControl({ type: 'mouse_up', button: btnMap[e.button] || 'left' })
  try { e.currentTarget.releasePointerCapture(e.pointerId) } catch (err) { /* ignore */ }
}

function onPointerCancel(e) {
  if (!canControl()) return
  sendControl({ type: 'mouse_up', button: btnMap[e.button] || 'left' })
}

/** 滚轮：16ms 内合并，交给被控端换算成 120/格的 Windows 滚轮增量 */
function onWheel(e) {
  if (!canControl()) return
  wheelAccumY += e.deltaY || 0
  wheelAccumX += e.deltaX || 0
  wheelMode = e.deltaMode || 0
  if (wheelTimer) return
  wheelTimer = setTimeout(() => {
    wheelTimer = null
    const deltaY = wheelAccumY
    const deltaX = wheelAccumX
    const deltaMode = wheelMode
    wheelAccumY = 0
    wheelAccumX = 0
    wheelMode = 0
    if (!deltaY && !deltaX) return
    sendControl({ type: 'mouse_scroll', deltaY, deltaX, deltaMode })
  }, 16)
}

/** 通知被控端释放所有按下的键与鼠标按钮 */
function releaseRemoteInput() {
  if (!rcInstance) return
  sendControl({ type: 'release_all' })
}

function clearControlTimers() {
  if (moveTimer) { clearTimeout(moveTimer); moveTimer = null }
  if (wheelTimer) { clearTimeout(wheelTimer); wheelTimer = null }
  pendingMove = null
  wheelAccumY = 0
  wheelAccumX = 0
  wheelMode = 0
}

/** 这些快捷键会销毁/刷新控制端自己的页面（Ctrl+W 直接关窗口），只在本地拦截，仍然发给被控端 */
function shouldBlockLocalShortcut(e) {
  const key = e.key
  if (!key) return false
  if (['F5', 'F11', 'F12', 'Tab', 'PrintScreen'].includes(key)) return true
  if (e.altKey && key === 'F4') return true
  if (e.ctrlKey || e.metaKey) {
    return ['w', 'r', 't', 'n', 'p', 's', 'o', 'j'].includes(key.toLowerCase())
  }
  return false
}

let keyDownHandler = null
let keyUpHandler = null
let hostEscapeHandler = null

function onVisibilityChange() {
  if (document.hidden && canControl()) releaseRemoteInput()
}

function onWindowBlur() {
  if (canControl()) releaseRemoteInput()
}

/** 视频布局/窗口尺寸变化后让坐标缓存失效 */
function onVideoLayoutChange() {
  if (rcInstance) rcInstance.invalidateVideoRect()
}

function onViewportChange() {
  onVideoLayoutChange()
}

function setupKeyboardEvents() {
  keyDownHandler = (e) => {
    if (!canControl()) return
    if (e.key === 'Escape') {
      disconnectControl()
      return
    }
    if (shouldBlockLocalShortcut(e)) e.preventDefault()
    // code 是物理键，能正确处理右 Ctrl/Alt、小键盘和需要 Shift 的符号；key 作为回退
    sendControl({ type: 'key_down', key: e.key, code: e.code })
  }

  keyUpHandler = (e) => {
    if (!canControl()) return
    sendControl({ type: 'key_up', key: e.key, code: e.code })
  }

  document.addEventListener('keydown', keyDownHandler)
  document.addEventListener('keyup', keyUpHandler)
  document.addEventListener('visibilitychange', onVisibilityChange)
  window.addEventListener('blur', onWindowBlur)
  window.addEventListener('pagehide', releaseRemoteInput)
}

function goBack() {
  if (rcInstance) {
    rcInstance.disconnect()
  }
  stopHeartbeat()
  router.push({ name: 'main' })
}

onMounted(() => {
  init()
  setupKeyboardEvents()
  window.addEventListener('resize', onViewportChange)
  document.addEventListener('fullscreenchange', onViewportChange)

  // 被控端紧急停止；用具名函数注册，卸载时移除（原先匿名监听会泄漏并持有旧实例）
  hostEscapeHandler = (e) => {
    if (e.key === 'Escape' && rcInstance && rcInstance.role === 'host' && rcInstance.isActive) {
      emergencyStop()
    }
  }
  document.addEventListener('keydown', hostEscapeHandler)
})

onBeforeUnmount(() => {
  // 先让被控端释放输入，再断开
  releaseRemoteInput()
  clearControlTimers()
  if (rcInstance) rcInstance.disconnect()
  stopHeartbeat()
  if (keyDownHandler) document.removeEventListener('keydown', keyDownHandler)
  if (keyUpHandler) document.removeEventListener('keyup', keyUpHandler)
  document.removeEventListener('visibilitychange', onVisibilityChange)
  window.removeEventListener('blur', onWindowBlur)
  window.removeEventListener('pagehide', releaseRemoteInput)
  window.removeEventListener('resize', onViewportChange)
  document.removeEventListener('fullscreenchange', onViewportChange)
  if (hostEscapeHandler) document.removeEventListener('keydown', hostEscapeHandler)
})
</script>

<style scoped>
.rc-page {
  --bg-primary: #f0f5ff;
  --bg-secondary: #ffffff;
  --bg-card: #e8f0fe;
  --text-primary: #1a2332;
  --text-secondary: #5a6a7a;
  --accent-blue: #2979ff;
  --accent-green: #43a047;
  --accent-red: #e53935;
  --accent-orange: #ff6d00;
  --border-color: #d0dce8;
  --shadow: 0 8px 32px rgba(41,121,255,0.12);

  font-family: 'Segoe UI', Tahoma, Geneva, Verdana, sans-serif;
  background: var(--bg-primary);
  color: var(--text-primary);
  height: 100vh;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.rc-navbar {
  background: var(--bg-secondary);
  padding: 10px 20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid var(--border-color);
  z-index: 100;
  height: 56px;
  flex-shrink: 0;
}

.rc-navbar-left { display: flex; align-items: center; gap: 16px; }

.rc-navbar-title { font-size: 18px; font-weight: 600; }
.rc-navbar-title i { color: var(--accent-blue); margin-right: 8px; }

.rc-back-btn {
  background: transparent;
  border: 1px solid var(--border-color);
  color: var(--text-primary);
  padding: 6px 14px;
  border-radius: 6px;
  cursor: pointer;
  font-size: 14px;
  transition: all 0.2s;
}
.rc-back-btn:hover { background: rgba(41,121,255,0.08); }

.rc-status-badge {
  padding: 4px 12px;
  border-radius: 12px;
  font-size: 13px;
  background: var(--bg-card);
  border: 1px solid var(--border-color);
}
.rc-status-badge.active { border-color: var(--accent-green); color: var(--accent-green); }
.rc-status-badge.idle { border-color: var(--text-secondary); color: var(--text-secondary); }

.rc-main-container {
  display: flex;
  flex: 1;
  overflow: hidden;
}

.rc-sidebar {
  width: 280px;
  background: var(--bg-secondary);
  border-right: 1px solid var(--border-color);
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
}
.rc-sidebar.hidden { display: none; }

.rc-sidebar-header {
  padding: 16px;
  border-bottom: 1px solid var(--border-color);
}
.rc-sidebar-header h3 { font-size: 15px; color: var(--text-secondary); }

.rc-contact-search {
  width: 100%;
  padding: 8px 12px;
  background: var(--bg-primary);
  border: 1px solid var(--border-color);
  border-radius: 6px;
  color: var(--text-primary);
  font-size: 13px;
  margin-top: 10px;
  outline: none;
  box-sizing: border-box;
}
.rc-contact-search:focus { border-color: var(--accent-blue); }

.rc-contact-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
}

.rc-contact-empty {
  text-align: center;
  padding: 30px;
  color: var(--text-secondary);
  font-size: 13px;
}

.rc-contact-more {
  padding: 12px;
  cursor: pointer;
  color: var(--accent-blue);
}

.rc-contact-more:hover {
  text-decoration: underline;
}

.rc-contact-item {
  display: flex;
  align-items: center;
  padding: 10px 12px;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.2s;
  gap: 10px;
}
.rc-contact-item:hover { background: rgba(74,158,255,0.1); }
.rc-contact-item.selected { background: rgba(74,158,255,0.2); border: 1px solid var(--accent-blue); }

.rc-contact-avatar {
  width: 36px; height: 36px;
  border-radius: 50%;
  background: var(--accent-blue);
  background-size: cover;
  background-position: center;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
  font-weight: 600;
  flex-shrink: 0;
  color: #fff;
}

.rc-contact-info { flex: 1; min-width: 0; }
.rc-contact-name { font-size: 14px; font-weight: 500; }

.rc-content {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  position: relative;
  background: var(--bg-primary);
  overflow: hidden;
}

.rc-empty-state { text-align: center; color: var(--text-secondary); padding: 40px 20px; }
.rc-empty-state :deep(i) { font-size: 64px; margin-bottom: 20px; opacity: 0.5; }
.rc-empty-state :deep(h2) { font-size: 22px; margin-bottom: 8px; color: var(--text-primary); }
.rc-empty-state :deep(p) { font-size: 14px; max-width: 400px; line-height: 1.6; }

.rc-video-container {
  position: absolute;
  top: 0; left: 0; right: 0; bottom: 0;
  width: 100%; height: 100%;
  display: none;
}
.rc-video-container.active { display: block; }
.rc-video-container video { width: 100%; height: 100%; object-fit: contain; background: #000; }

.rc-control-overlay {
  position: absolute;
  top: 0; left: 0; right: 0; bottom: 0;
  cursor: crosshair;
  z-index: 10;
  display: none;
  /* 交给 pointer 事件，避免触摸时触发页面滚动/浏览器手势 */
  touch-action: none;
}
.rc-control-overlay.active { display: block; }

.rc-overlay-hint {
  position: absolute; top: 16px; left: 50%;
  transform: translateX(-50%);
  background: rgba(255,255,255,0.9);
  padding: 6px 16px; border-radius: 6px;
  font-size: 13px; color: var(--accent-blue);
  pointer-events: none;
}

.rc-toolbar {
  position: absolute; bottom: 20px; left: 50%;
  transform: translateX(-50%);
  background: var(--bg-secondary);
  border: 1px solid var(--border-color);
  border-radius: 12px;
  padding: 8px 16px;
  display: none; gap: 8px;
  z-index: 20;
  box-shadow: var(--shadow);
}
.rc-toolbar.active { display: flex; }

.rc-tool-btn {
  background: transparent; border: none;
  color: var(--text-secondary);
  padding: 8px 12px; border-radius: 6px;
  cursor: pointer; font-size: 13px;
  transition: all 0.2s;
  display: flex; align-items: center; gap: 6px;
}
.rc-tool-btn:hover { background: rgba(41,121,255,0.08); color: var(--text-primary); }
.rc-tool-btn-danger:hover { background: rgba(244,67,54,0.2); color: var(--accent-red); }
.rc-tool-btn i { font-size: 16px; white-space: nowrap; }

.rc-toolbar-divider { width: 1px; background: var(--border-color); margin: 4px 4px; }

.rc-status-bar {
  position: absolute; bottom: 70px; left: 50%;
  transform: translateX(-50%);
  color: var(--text-primary); font-size: 13px;
  background: rgba(255,255,255,0.88);
  padding: 4px 12px; border-radius: 6px;
  z-index: 15; display: none;
  box-shadow: 0 2px 8px rgba(41,121,255,0.08);
  white-space: nowrap;
}
.rc-status-bar.active { display: block; }

.rc-host-state {
  display: none;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  text-align: center;
  color: var(--text-secondary);
  padding: 40px 20px;
}
.rc-host-state.active { display: flex; }
.rc-host-state > i {
  font-size: 64px;
  color: var(--accent-red);
  margin-bottom: 16px;
}
.rc-host-state h2 {
  font-size: 22px;
  color: var(--text-primary);
  margin-bottom: 8px;
}
.rc-host-state p {
  font-size: 14px;
  max-width: 420px;
  line-height: 1.6;
  margin-bottom: 24px;
}

.rc-host-state-tips {
  display: flex;
  flex-direction: column;
  gap: 12px;
  text-align: left;
}

.rc-tip-item {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 13px;
  color: var(--text-primary);
  background: var(--bg-card);
  padding: 10px 18px;
  border-radius: 8px;
  border: 1px solid var(--border-color);
}
.rc-tip-item i {
  font-size: 16px;
  color: var(--accent-orange);
  width: 20px;
  text-align: center;
}

.rc-host-preview {
  position: fixed; bottom: 80px; right: 20px;
  width: 240px; height: 135px;
  border-radius: 8px; overflow: hidden;
  border: 2px solid var(--accent-blue);
  box-shadow: var(--shadow);
  z-index: 50;
  display: none; background: #000;
}
.rc-host-preview.active { display: block; }
.rc-host-preview video { width: 100%; height: 100%; object-fit: contain; }

.rc-preview-label {
  position: absolute; top: 4px; left: 8px;
  font-size: 11px; color: var(--accent-orange);
  background: rgba(0,0,0,0.6);
  padding: 2px 8px; border-radius: 4px;
  z-index: 1;
}

.rc-minimize-hint {
  position: absolute; bottom: 4px; left: 4px; right: 4px;
  font-size: 10px; color: #fff; text-align: center;
  background: rgba(0,0,0,0.65);
  padding: 3px 6px; border-radius: 4px;
  line-height: 1.3;
  pointer-events: none;
  z-index: 1;
}

.rc-modal-overlay {
  position: fixed; top: 0; left: 0; right: 0; bottom: 0;
  background: rgba(41,50,70,0.4);
  display: none; align-items: center; justify-content: center;
  z-index: 1000;
}
.rc-modal-overlay.active { display: flex; }

.rc-modal-box {
  background: var(--bg-secondary);
  border: 1px solid var(--border-color);
  border-radius: 16px; padding: 32px;
  width: 380px; text-align: center;
  box-shadow: var(--shadow);
}

.rc-modal-avatar {
  width: 64px; height: 64px; border-radius: 50%;
  background: var(--accent-blue);
  background-size: cover;
  background-position: center;
  display: flex; align-items: center; justify-content: center;
  font-size: 28px; font-weight: 600;
  margin: 0 auto 16px;
  color: #fff;
}

.rc-modal-box h3 { font-size: 18px; margin-bottom: 8px; }
.rc-modal-box p { color: var(--text-secondary); font-size: 14px; margin-bottom: 8px; }

.rc-modal-warning {
  font-size: 12px !important;
  color: var(--accent-orange) !important;
  margin-bottom: 24px !important;
}

.rc-modal-buttons { display: flex; gap: 12px; justify-content: center; }

.rc-btn {
  padding: 10px 28px; border-radius: 8px;
  border: none; cursor: pointer;
  font-size: 15px; font-weight: 500;
  transition: all 0.2s;
}
.rc-btn-primary { background: var(--accent-blue); color: #fff; }
.rc-btn-primary:hover { background: #3a8ef5; }
.rc-btn-danger { background: var(--accent-red); color: #fff; }
.rc-btn-danger:hover { background: #e53935; }
.rc-btn-secondary { background: var(--bg-card); color: var(--text-primary); border: 1px solid var(--border-color); }
.rc-btn-secondary:hover { background: rgba(41,121,255,0.08); }
.rc-btn-success { background: var(--accent-green); color: #fff; }
.rc-btn-success:hover { background: #43a047; }
.rc-btn-sm { padding: 4px 12px; font-size: 12px; }

.rc-controlled-banner {
  position: fixed; top: 0; left: 0; right: 0;
  height: 40px;
  background: rgba(244,67,54,0.9);
  display: none; align-items: center; justify-content: center;
  z-index: 999; font-size: 14px; gap: 10px;
  color: #fff;
}
.rc-controlled-banner.active { display: flex; }
.rc-controlled-banner i { font-size: 18px; }

.rc-emergency-btn {
  background: #fff; color: var(--accent-red);
  border: none; padding: 4px 16px;
  border-radius: 4px; cursor: pointer; font-weight: 600;
  margin-left: 12px;
}

.rc-contact-list::-webkit-scrollbar { width: 4px; }
.rc-contact-list::-webkit-scrollbar-track { background: transparent; }
.rc-contact-list::-webkit-scrollbar-thumb { background: var(--border-color); border-radius: 2px; }

.rc-web-warning {
  position: fixed; top: 0; left: 0; right: 0; bottom: 0;
  background: rgba(41,50,70,0.4);
  display: none; align-items: center; justify-content: center;
  z-index: 9999;
}
.rc-web-warning.active { display: flex; }

.rc-web-warning-box {
  background: var(--bg-secondary);
  border: 1px solid var(--border-color);
  border-radius: 16px; padding: 40px;
  width: 440px; max-width: 90%;
  text-align: center;
  box-shadow: 0 20px 60px rgba(41,121,255,0.1);
}
.rc-web-warning-box i.fa-desktop {
  font-size: 48px; color: var(--accent-orange);
  margin-bottom: 16px;
}
.rc-web-warning-box h2 { font-size: 22px; margin-bottom: 12px; }
.rc-web-warning-box p { color: var(--text-secondary); font-size: 14px; line-height: 1.8; }
.rc-web-warning-hint { font-size: 13px !important; color: var(--accent-orange) !important; margin-top: 16px !important; }
.rc-web-warning-box .rc-btn { margin-top: 24px; }

.rc-toast-container {
  position: fixed; top: 64px; right: 20px;
  z-index: 9999;
  display: flex; flex-direction: column;
  gap: 8px;
  pointer-events: none;
}

.rc-toast {
  background: var(--bg-secondary);
  border: 1px solid var(--border-color);
  border-radius: 8px;
  padding: 12px 20px;
  font-size: 14px;
  color: var(--text-primary);
  box-shadow: var(--shadow);
  display: flex; align-items: center;
  gap: 10px;
  min-width: 280px;
  pointer-events: auto;
  transition: opacity 0.3s ease;
  animation: rcToastIn 0.3s ease;
  border-left-width: 4px;
}
.rc-toast-info { border-left: 4px solid var(--accent-blue); }
.rc-toast-success { border-left: 4px solid var(--accent-green); }
.rc-toast-warning { border-left: 4px solid var(--accent-orange); }
.rc-toast-error { border-left: 4px solid var(--accent-red); }
.rc-toast i { font-size: 18px; }
.rc-toast-info i { color: var(--accent-blue); }
.rc-toast-success i { color: var(--accent-green); }
.rc-toast-warning i { color: var(--accent-orange); }
.rc-toast-error i { color: var(--accent-red); }

@keyframes rcToastIn {
  from { transform: translateX(100%); opacity: 0; }
  to { transform: translateX(0); opacity: 1; }
}

@media (max-width: 768px) {
  .rc-sidebar { width: 220px; }
  .rc-tool-btn span { display: none; }
}
</style>