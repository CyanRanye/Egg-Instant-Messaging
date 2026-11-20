<template>
  <div class="app-container">
    <!-- 顶号提示弹窗 -->
    <div class="dialog-mask" :class="{ show: showForceLogout }">
      <div class="dialog">
        <div class="dialog-icon warn"><i class="fas fa-exclamation"></i></div>
        <h3 class="dialog-title">异地登录提醒</h3>
        <p class="dialog-text">
          您的账号已在其他设备登录，您将被强制下线。
          <br>
          如非本人操作，请立即修改密码。
        </p>
        <div class="dialog-actions">
          <button class="btn primary" @click="handleForceLogoutConfirm">我知道了</button>
        </div>
      </div>
    </div>

    <!-- 退出登录确认弹窗 -->
    <div class="dialog-mask" :class="{ show: showLogoutConfirm }">
      <div class="dialog">
        <div class="dialog-icon"><i class="fas fa-sign-out-alt"></i></div>
        <h3 class="dialog-title">确认退出登录</h3>
        <p class="dialog-text">退出后需要重新输入账号密码，确定继续吗？</p>
        <div class="dialog-actions">
          <button class="btn ghost" @click="showLogoutConfirm = false">取消</button>
          <button class="btn primary" @click="handleLogoutConfirm">确定退出</button>
        </div>
      </div>
    </div>

    <aside class="sidebar" :class="{ 'is-collapsed': sidebarCollapsed }">
      <!-- 顶部品牌区 -->
      <header class="sidebar-head">
        <div class="brand">
          <span class="brand-text">{{ sidebarCollapsed ? 'EIM' : 'EIM即时通讯平台' }}</span>
        </div>
      </header>

      <!-- 用户卡片 -->
      <div class="user-card" @click="navigateToProfile" title="进入个人中心">
        <div class="avatar-wrap">
          <img class="user-avatar" :src="avatarSrc" alt="用户头像">
          <span class="status-dot"></span>
        </div>
        <div class="user-meta">
          <div class="username" :title="`账户号：${username}`">{{ nickname || username }}</div>
          <div class="time-display">
            <span>{{ dateText }} {{ timeText }}</span>
          </div>
        </div>
      </div>

      <!-- 菜单导航 -->
      <nav class="sidebar-nav" @scroll="hideNavTip">
        <div class="nav-inner" ref="navInnerRef">
          <span class="nav-indicator" :class="{ ready: indicatorReady }" :style="indicatorStyle"></span>
          <div class="nav-group" v-for="group in menuGroups" :key="group.key">
            <div class="nav-group-title">{{ group.label }}</div>
            <ul class="nav-list">
              <li v-for="item in group.items" :key="item.key">
                <a
                  href="#"
                  class="nav-item"
                  :class="{ active: currentPageKey === item.key }"
                  :data-tooltip="item.label"
                  :style="{ '--i': item.animIndex }"
                  @click.prevent="navigateTo(item.key)"
                  @mouseenter="showNavTip(item.label, $event)"
                  @mouseleave="hideNavTip()"
                >
                  <i class="nav-icon" :class="item.icon"></i>
                  <span class="nav-label">{{ item.label }}</span>
                </a>
              </li>
            </ul>
          </div>
        </div>
      </nav>

      <!-- 底部操作区 -->
      <footer class="sidebar-foot">
        <button
          class="foot-btn"
          :class="{ active: popupStore.dndEnabled }"
          @click="popupStore.toggleDnd()"
          :title="popupStore.dndEnabled ? '关闭勿扰模式' : '开启勿扰模式'"
        >
          <i :class="popupStore.dndEnabled ? 'fas fa-moon' : 'far fa-moon'"></i>
          <span class="nav-label">{{ popupStore.dndEnabled ? '勿扰中' : '勿扰模式' }}</span>
          <span class="foot-switch" :class="{ on: popupStore.dndEnabled }"><i></i></span>
        </button>
        <button class="foot-btn danger" @click="showLogoutConfirm = true" title="退出账号">
          <i class="fas fa-sign-out-alt"></i>
          <span class="nav-label">退出账号</span>
        </button>

        <div class="foot-sep"></div>
        <button
          class="foot-btn"
          @click="toggleSidebar"
          :title="sidebarCollapsed ? '展开侧边栏' : '收起侧边栏'"
        >
          <i class="fas fa-chevron-left collapse-arrow"></i>
          <span class="nav-label">{{ sidebarCollapsed ? '展开菜单' : '收起菜单' }}</span>
        </button>

      </footer>
    </aside>

    <div class="content">
      <component
        v-if="currentPageItem?.type === 'vue'"
        :is="currentPageItem.component"
        :key="currentPageItem.key"
      />
      <div class="iframe-container" v-else ref="iframeContainerRef">
        <div class="iframe-loading" v-if="iframeLoading">
          <div class="loading-spinner"></div>
          <span>{{ iframeLoadingText }}</span>
        </div>
      </div>
    </div>
    <!-- 全局语音通话层：来电可在任意页面弹出，通话期间锁屏 -->
    <VoiceCallOverlay />

    <!-- 折叠态菜单文字提示（挂载到 body，避免被滚动容器裁剪） -->
    <Teleport to="body">
      <div
        class="nav-tip"
        :class="{ show: navTip.show }"
        :style="{ top: navTip.top + 'px', left: navTip.left + 'px' }"
      >{{ navTip.text }}</div>
    </Teleport>
  </div>
</template>

<script setup>
import { defineAsyncComponent, ref, computed, nextTick, onMounted, onUnmounted, provide, watch } from 'vue'
import { getDeviceId } from '@/js/common/device-id.js'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { getAccessToken, refreshAccessToken, ensureAccessToken, clearTokens } from '@/js/common/token-manager.js'
import { probeSession } from '@/js/common/session-probe.js'
import { resetWsSession, markSessionEnded } from '@/utils/wsHeartbeat.js'
import { useMessagePopupStore } from '@/stores/messagePopup.js'
import { useSecretChatStore } from '@/stores/secretChat.js'
import { useUserStore } from '@/stores/user.js'
/** 全局来电层必须静态导入：来电可能发生在任意页面，需要在主界面挂载时立即可用 */
import VoiceCallOverlay from '@/components/VoiceCallOverlay.vue'
import { useVoiceCall } from '@/composables/useVoiceCall.js'
import { readStartPage } from '@/js/common/settings.js'
import { returnToLogin } from '@/js/common/desktop-nav.js'
/**
 * 页面按需加载：19 个重页面（私聊 99KB、通讯录 119KB、群聊 84KB…）全部静态 import
 * 会让它们无条件进入首个 chunk。改成异步组件后，只有切到对应菜单时才拉取各自 chunk。
 * 首个页面由 readStartPage() 决定，在 onMounted 里 navigateTo 触发加载。
 */
const WorldChat = defineAsyncComponent(() => import('@/views/user/chat/WorldChat.vue'))
const PrivateChat = defineAsyncComponent(() => import('@/views/user/chat/PrivateChat.vue'))
const GroupChat = defineAsyncComponent(() => import('@/views/user/chat/GroupChat.vue'))
const SecretChat = defineAsyncComponent(() => import('@/views/user/chat/SecretChat.vue'))
const ContactsAndGroups = defineAsyncComponent(() => import('@/views/user/chat/ContactsAndGroups.vue'))
const FileTransfer = defineAsyncComponent(() => import('@/views/user/tools/FileTransfer.vue'))
const Phone = defineAsyncComponent(() => import('@/views/user/media/Phone.vue'))
const LiveStream = defineAsyncComponent(() => import('@/views/user/media/LiveStream.vue'))
const RemoteControl = defineAsyncComponent(() => import('@/views/user/media/RemoteControl.vue'))
const VoiceChatRoom = defineAsyncComponent(() => import('@/views/user/media/VoiceChatRoom.vue'))
const LocationShare = defineAsyncComponent(() => import('@/views/user/tools/LocationShare.vue'))
const Plaza = defineAsyncComponent(() => import('@/views/user/chat/Plaza.vue'))
const SoulMatch = defineAsyncComponent(() => import('@/views/user/chat/SoulMatch.vue'))
const Profile = defineAsyncComponent(() => import('@/views/user/mine/Profile.vue'))
const AIChat = defineAsyncComponent(() => import('@/views/user/tools/AIChat.vue'))
const ReportCenter = defineAsyncComponent(() => import('@/views/user/mine/ReportCenter.vue'))
const ElectronSettings = defineAsyncComponent(() => import('@/views/user/mine/ElectronSettings.vue'))
const WebSettings = defineAsyncComponent(() => import('@/views/user/mine/WebSettings.vue'))
const DownloadManager = defineAsyncComponent(() => import('@/views/user/mine/DownloadManager.vue'))

const popupStore = useMessagePopupStore()
const secretStore = useSecretChatStore()
const userStore = useUserStore()
const { connectVoiceSocket, disconnectVoiceSocket, hangUp: hangUpVoiceCall } = useVoiceCall()

const router = useRouter()

const username = ref('')
/** 展示用昵称：为空时回退账户号（username 本身不直接展示） */
const nickname = ref(userStore.nickname || '')
const avatarSrc = ref(userStore.defaultAvatar)
const dateText = ref('')
const timeText = ref('')
const showForceLogout = ref(false)
const showLogoutConfirm = ref(false)
const iframeContainerRef = ref(null)
const iframeLoading = ref(false)
const iframeLoadingText = ref('页面加载中...')
const currentPageKey = ref(null)
const chatTargetUser = ref(null)
const chatTargetGroupName = ref(null)
const profileTargetUser = ref(null)
const secretTargetUser = ref(null)

/** 侧边栏折叠状态（持久化，刷新后保持） */
const SIDEBAR_STATE_KEY = 'sidebar-collapsed'
const sidebarCollapsed = ref(localStorage.getItem(SIDEBAR_STATE_KEY) === '1')

/** 滑动指示条 */
const navInnerRef = ref(null)
const indicatorReady = ref(false)
const indicatorStyle = ref({ top: '0px', height: '0px' })
let navResizeObserver = null

/** 折叠态悬浮提示 */
const navTip = ref({ show: false, text: '', top: 0, left: 0 })
function showNavTip(text, event) {
  if (!sidebarCollapsed.value) return
  const rect = event.currentTarget.getBoundingClientRect()
  navTip.value = {
    show: true,
    text,
    top: rect.top + rect.height / 2,
    left: rect.right + 12
  }
}
function hideNavTip() {
  navTip.value = { ...navTip.value, show: false }
}

const iframeCache = new Map()
let timeInterval = null
/**
 * 登录后延迟建立「消息弹窗」常驻 WS 的定时器。
 * App.vue 在应用启动时调过一次 initPopupWebSocket，但那个时刻通常还在登录页、
 * 内存里没有 token，函数会静默跳过且不重试——这正是「必须先点一下私聊页
 * 才能收到弹窗」的根因：只有私聊页卸载时的 resume 才会重新触发连接。
 */
let popupWsTimer = null

// 页面列表
const serviceList = [
  { key: 'world-chat', group: 'chat', type: 'vue', component: WorldChat, icon: 'fas fa-globe', label: '世界大厅' },
  { key: 'private-chat', group: 'chat', type: 'vue', component: PrivateChat, icon: 'fas fa-comment', label: '好友聊天' },
  { key: 'group-chat', group: 'chat', type: 'vue', component: GroupChat, icon: 'fas fa-comments', label: '多人群聊' },
  { key: 'secret-chat', group: 'chat', type: 'vue', component: SecretChat, icon: 'fas fa-lock', label: '密聊' },
  { key: 'contacts', group: 'chat', type: 'vue', component: ContactsAndGroups, icon: 'fas fa-address-book', label: '通讯录与群组' },
  { key: 'plaza', group: 'chat', type: 'vue', component: Plaza, icon: 'fas fa-compass', label: '广场' },
  { key: 'nim', group: 'chat', type: 'vue', component: SoulMatch, icon: 'fas fa-random', label: '灵魂匹配' },
  { key: 'phone', group: 'media', type: 'vue', component: Phone, icon: 'fas fa-phone', label: '语音通话' },
  { key: 'voice-chat-room', group: 'media', type: 'vue', component: VoiceChatRoom, icon: 'fas fa-microphone', label: '语音聊天室' },
  { key: 'live-stream', group: 'media', type: 'vue', component: LiveStream, icon: 'fas fa-broadcast-tower', label: '实时直播', redirect: true },
  { key: 'screen', group: 'media', type: 'vue', icon: 'fas fa-video', label: '视频录制', redirect: true },
  { key: 'remote-control', group: 'media', type: 'vue', component: RemoteControl, icon: 'fas fa-desktop', label: '远程控制', redirect: true },
  { key: 'file-transfer', group: 'tools', type: 'vue', component: FileTransfer, icon: 'fas fa-file-export', label: '文件传输' },
  { key: 'ai-chat', group: 'tools', type: 'vue', component: AIChat, icon: 'fas fa-robot', label: '智能对话助手' },
  { key: 'location', group: 'tools', type: 'vue', component: LocationShare, icon: 'fas fa-map-marker-alt', label: '位置共享' },
  { key: 'profile', group: 'mine', type: 'vue', component: Profile, icon: 'fas fa-address-card', label: '个人中心' },
  { key: 'report-center', group: 'mine', type: 'vue', component: ReportCenter, icon: 'fas fa-exclamation-triangle', label: '不良行为举报' },
  { key: 'download-manager', group: 'mine', type: 'vue', component: DownloadManager, icon: 'fas fa-download', label: '下载管理', hidden: !window.electronAPI },
  { key: 'electron-settings', group: 'mine', type: 'vue', component: ElectronSettings, icon: 'fas fa-cog', label: '系统设置', hidden: !window.electronAPI },
  // Web 端设置页：浏览器权限与站点数据清理是 Web 专有能力，桌面端不显示
  { key: 'web-settings', group: 'mine', type: 'vue', component: WebSettings, icon: 'fas fa-cog', label: '系统设置', hidden: !!window.electronAPI }
]

const groupOrder = [
  { key: 'chat', label: '沟通' },
  { key: 'media', label: '通话与媒体' },
  { key: 'tools', label: '效率工具' },
  { key: 'mine', label: '我的' }
]

/** 按分组输出菜单，并附带动效序号（用于入场错峰动画） */
const menuGroups = computed(() => {
  let index = 0
  return groupOrder
    .map(group => {
      const items = serviceList
        .filter(item => item.group === group.key && !item.hidden)
        .map(item => ({ ...item, animIndex: index++ }))
      return { ...group, items }
    })
    .filter(group => group.items.length)
})

const currentPageItem = computed(() => {
  return serviceList.find(item => item.key === currentPageKey.value) || null
})

function decodeJWT(token) {
  try {
    const payload = token.split('.')[1]
    const decoded = atob(payload.replace(/-/g, '+').replace(/_/g, '/'))
    return JSON.parse(decodeURIComponent(
      decoded.split('').map(c => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2)).join('')
    ))
  } catch (e) {
    return null
  }
}

async function checkAuth() {
  let token = getAccessToken()
  if (!token) {
    // 内存无 token（页面刷新/新开标签）：用 HttpOnly Cookie 静默续期，失败则回登录页
    token = await ensureAccessToken()
    if (!token) {
      // 被动失效路径：仅本地清理，不通知后端登出
      await clearTokens({ server: false })
      await returnToLogin(router)
      return false
    }
  }
  const decoded = decodeJWT(token)
  if (!decoded || !decoded.exp) {
    await clearTokens({ server: false })
    await returnToLogin(router)
    return false
  }
  const exp = decoded.exp * 1000
  if (Date.now() >= exp) {
    const newToken = await refreshAccessToken()
    if (newToken) {
      return true
    }
    await clearTokens({ server: false })
    await returnToLogin(router)
    return false
  }
  return true
}

function updateTime() {
  const now = new Date()
  dateText.value = now.toLocaleDateString('zh-CN', {
    month: 'long',
    day: 'numeric',
    weekday: 'short'
  })
  timeText.value = now.toLocaleTimeString('zh-CN', { hour12: false })
}

async function displayUserInfo() {
  if (userStore.preloaded) {
    username.value = userStore.username
    if (userStore.avatarUrl) {
      const img = new Image()
      img.onload = () => { avatarSrc.value = userStore.avatarUrl }
      img.onerror = () => {}
      img.src = userStore.avatarUrl
    }
    return
  }

  const token = getAccessToken()
  if (!token) return

  const decoded = decodeJWT(token)
  if (decoded && decoded.sub) {
    username.value = decoded.sub
  }

  try {
    const response = await api.get('/profile')
    if (response.ok) {
      const profile = await response.json()
      // 昵称用于侧边栏展示，同时写入 store 供其他页面复用
      nickname.value = profile.nickname || profile.username || ''
      userStore.setNickname(nickname.value)
      if (profile.avatar) {
        const avatarUrl = `https://${window.location.hostname}:8443/uploads/${profile.avatar}`
        const img = new Image()
        img.onload = () => { avatarSrc.value = avatarUrl }
        img.onerror = () => {}
        img.src = avatarUrl
      }
    }
  } catch (error) {
    console.error('获取用户头像失败:', error)
  }
}

function destroyAllIframes() {
  iframeCache.forEach((iframe) => {
    try {
      iframe.contentWindow?.postMessage({ type: 'CLEANUP_RESOURCES' }, '*')
    } catch (e) {}
    iframe.remove()
  })
  iframeCache.clear()
  currentPageKey.value = null
}

function switchToIframe(item) {
  const cached = iframeCache.get(item.key)
  if (cached) {
    iframeCache.forEach((iframe, key) => {
      iframe.style.display = key === item.key ? 'block' : 'none'
    })
    iframeLoading.value = false
    currentPageKey.value = item.key
    return
  }

  iframeLoading.value = true
  iframeLoadingText.value = `正在加载 ${item.label}...`

  const iframe = document.createElement('iframe')
  iframe.style.cssText = `
    width: 100%;
    margin: 0;
    padding: 0;
    height: 100%;
    border: none;
    position: absolute;
    top: 0;
    left: 0;
    opacity: 0;
    transition: opacity 0.3s ease;
  `

  const fullUrl = `https://${window.location.hostname}:8443/${item.url}`
  iframe.src = fullUrl

  iframe.onload = function () {
    this.style.opacity = '1'
    iframeLoading.value = false
  }

  iframe.onerror = function () {
    console.error(`加载页面 ${item.url} 失败`)
    iframeLoading.value = false
    iframeLoadingText.value = '页面加载失败，请重试'
    this.remove()
    iframeCache.delete(item.key)
    return
  }

  iframeContainerRef.value.appendChild(iframe)
  iframeCache.set(item.key, iframe)

  iframeCache.forEach((cachedIframe, key) => {
    cachedIframe.style.display = key === item.key ? 'block' : 'none'
  })

  currentPageKey.value = item.key

  if (item.redirect) {
    window.location.href = fullUrl
  }
}

function navigateTo(key, params) {
  const item = serviceList.find(s => s.key === key)
  if (!item) return

  if (item.redirect) {
    router.push({ name: key })
    return
  }

  if (item.type === 'vue') {
    iframeCache.forEach((iframe) => {
      iframe.style.display = 'none'
    })
    iframeLoading.value = false
    currentPageKey.value = key
    if (key === 'private-chat' && params && params.user) {
      chatTargetUser.value = params.user
    }
    if (key === 'group-chat' && params && params.groupName) {
      chatTargetGroupName.value = params.groupName
    }
    if (key === 'profile' && params && params.user) {
      profileTargetUser.value = params.user
    }
    if (key === 'secret-chat' && params && params.user) {
      secretTargetUser.value = params.user
    }
    return
  }

  switchToIframe(item)
}

provide('navigateTo', navigateTo)
provide('chatTargetUser', chatTargetUser)
provide('chatTargetGroupName', chatTargetGroupName)
provide('profileTargetUser', profileTargetUser)
provide('secretTargetUser', secretTargetUser)

watch(
  () => popupStore.pendingChatUser,
  (username) => {
    if (username) {
      popupStore.clearPendingChatUser()
      popupStore.hidePopup()
      destroyAllIframes()
      navigateTo('private-chat', { user: username })
    }
  }
)

function navigateToProfile() {
  navigateTo('profile')
}

function toggleSidebar() {
  sidebarCollapsed.value = !sidebarCollapsed.value
  localStorage.setItem(SIDEBAR_STATE_KEY, sidebarCollapsed.value ? '1' : '0')
  hideNavTip()
}

/** 把左侧指示条移动到当前选中项上 */
function updateIndicator() {
  const inner = navInnerRef.value
  if (!inner) return
  const activeEl = inner.querySelector('.nav-item.active')
  if (!activeEl) {
    indicatorReady.value = false
    return
  }
  const height = Math.max(18, Math.min(24, activeEl.offsetHeight - 14))
  const top = activeEl.offsetTop + (activeEl.offsetHeight - height) / 2
  indicatorStyle.value = { top: `${top}px`, height: `${height}px` }
  indicatorReady.value = true
}

/** 会话终结：冻结重连 → 掐断全部常驻 WS → 清凭证 → 回登录页 */
async function terminateSession() {
  markSessionEnded()
  popupStore.closePopupWebSocket()
  hangUpVoiceCall()
  disconnectVoiceSocket()
  // 被顶号/会话失效是「被动终结」：本设备的凭证已作废，
  // 绝不能通知后端登出 —— 否则会按账号维度影响新设备的会话（仅本地清理）
  await clearTokens({ server: false })
  /**
   * deviceId 刻意保留：它是「这台设备」的身份，不是会话凭证。
   * 清掉会让下次进入登录页重新生成随机 ID，滑动验证的免验证凭证
   * （按 deviceId 绑定）随之作废，表现为「每次登录都要重新滑动」。
   */
  await returnToLogin(router)
}

async function handleForceLogoutConfirm() {
  showForceLogout.value = false
  await terminateSession()
}

/**
 * 握手被拒：服务端在握手阶段就拒绝建连，说明会话已被吊销
 * （登出 / 被顶号 / 服务重启清理过 token）。
 *
 * 先探测一次再决定，避免把「网络抖了一下」误判成「登录失效」把用户踢掉；
 * 只有服务端明确返回 401/403 才终结会话。
 * 触发源是 wsHeartbeat 派发的 eim:handshake-rejected，事件驱动、非轮询。
 */
async function handleHandshakeRejected() {
  const { valid, cause } = await probeSession()
  if (!valid && cause === 'unauthorized') {
    await terminateSession()
  }
}

async function handleLogoutConfirm() {
  showLogoutConfirm.value = false
  /**
   * 先冻结重连并本地掐断常驻 WS，再通知后端。
   * 顺序很关键：后端登出会关闭本账号的所有连接，若此时 sessionEnded 仍为 false，
   * 弹窗 WS 的 onclose 会立刻重连，登录页反而多出一条连接。
   */
  markSessionEnded()
  popupStore.closePopupWebSocket()
  secretStore.closeWebSocket()
  hangUpVoiceCall()
  disconnectVoiceSocket()
  try {
    // deviceId 走 query：/users/logout 未启用请求体加密，JSON body 会被前端加密导致后端解析失败
    const response = await api.post('/users/logout?deviceId=' + encodeURIComponent(getDeviceId() || ''))
    if (response.ok) {
      await clearTokens()
      // 退出仅断开会话；账号仍保留在账号列表中，下次可一键登录
      /**
       * 只清会话，不清设备标识：deviceId 参与滑动验证凭证的绑定，
       * 登出即销毁会让「本设备已验证」失效，下次登录又被要求滑动。
       */
      // 桌面端退回桌面登录页（账号仍在列表）；Web 端回登录页
      await returnToLogin(router)
    } else {
      // 登出失败：恢复连接能力，避免用户停在“已断连但未登出”的中间态
      resetWsSession()
      popupStore.resumePopupWebSocket()
      alert('退出登录失败')
    }
  } catch (error) {
    console.error('退出登录错误:', error)
  }
}

onMounted(async () => {
  if (!(await checkAuth())) return

  // 新会话开始：解除 WS 重连冻结（上一轮会话可能因被顶号 / 凭证失效而置位）
  resetWsSession()

  // 语音信令连接跟随主界面生命周期建立：任何页面都能收到来电。
  // 勿扰模式下不建立常驻连接（来电会被服务端直接拒绝），进入电话页面时由 Phone 自行建立。
  if (!popupStore.dndEnabled) {
    connectVoiceSocket()
  }

  // 消息弹窗连接：登录成功进入主界面后延迟 5 秒建立。
  // 不立即连的原因：登录瞬间主界面还在挂载、首屏请求集中，
  // 再叠一条 WSS 握手容易和视频/语音页面的握手抢带宽；5 秒足够让首屏稳定。
  popupWsTimer = setTimeout(() => {
    popupWsTimer = null
    // 密聊：先拉取服务端偏好（跨设备一致），非 none 才建立常驻密聊 WSS。
    // 接收模式为 none 的用户永远不会接入密聊端点。
    // 注意必须在下面的私聊页提前返回之前执行，否则 5 秒内进私聊会导致密聊 WSS 永不连接。
    secretStore.loadPreferences().then(() => secretStore.initWebSocket())
    // 用户可能在 5 秒内就点进了私聊页——那时私聊页自己持有一条 WS，
    // 服务端按 username 投递，再建一条弹窗连接会把页面那条顶掉，必须跳过。
    // 私聊页卸载时会自行 resume，不会漏连。
    if (popupStore.inPrivateChat) {
      return
    }
    popupStore.resumePopupWebSocket()
  }, 5000)

  // 密聊弹窗点击 → 切到密聊页
  watch(
    () => secretStore.openRequest,
    () => navigateTo('secret-chat')
  )

  // 勿扰开关切换语音连接：与消息弹窗连接（由 store 内部管理）保持同一语义——
  // 勿扰 = 断开两条常驻 WSS；关闭 = 恢复。进入私聊/电话页面仍会按需自建。
  watch(
    () => popupStore.dndEnabled,
    (on) => {
      if (on) {
        disconnectVoiceSocket()
        // 勿扰模式：断开常驻密聊 WSS（发起方查不到路由会被拒绝）；关闭勿扰后按偏好重连
        secretStore.closeWebSocket()
      } else {
        connectVoiceSocket()
        if (secretStore.isEnabled()) secretStore.initWebSocket()
      }
    }
  )

  displayUserInfo()
  updateTime()

  document.body.style.overflow = 'hidden'
  document.body.style.background = '#f4f5f7'

  startIntervals()

  window.addEventListener('eim:kicked', handleKicked)
  window.addEventListener('eim:handshake-rejected', handleHandshakeRejected)

  const pendingUser = popupStore.pendingChatUser
  if (pendingUser) {
    popupStore.clearPendingChatUser()
    popupStore.hidePopup()
    destroyAllIframes()
    navigateTo('private-chat', { user: pendingUser })
  } else {
    // 起始界面由系统设置决定，默认世界频道；非法值在 readStartPage 内已回落
    navigateTo(readStartPage())
  }

  await nextTick()
  updateIndicator()
  if (typeof ResizeObserver !== 'undefined' && navInnerRef.value) {
    navResizeObserver = new ResizeObserver(() => updateIndicator())
    navResizeObserver.observe(navInnerRef.value)
  }
})

// 选中项变化 / 折叠状态变化时，指示条跟随滑动
watch([currentPageKey, sidebarCollapsed], async () => {
  await nextTick()
  updateIndicator()
})

/** 启动/重启全部轮询定时器（前后台切换时会被反复调用，须先清理旧的） */
function startIntervals() {
  clearIntervals()
  timeInterval = setInterval(updateTime, 1000)
}

/** 清理全部定时器（防止重复堆叠） */
function clearIntervals() {
  if (timeInterval) clearInterval(timeInterval)
  timeInterval = null
}

/**
 * 顶号：服务端把旧设备的连接踢掉后会广播 eim:kicked 事件
 * （由 wsHeartbeat 统一收敛，帧和关闭原因两条路径都会触发）。
 * 这里负责收尾通话并展示强制下线弹窗。
 */
function handleKicked() {
  /**
   * 被顶号：立即冻结重连并本地关闭常驻 WS。
   * 服务端也会踢掉连接，但本地先关可以保证弹窗/语音不会在关闭回调里再重连一轮。
   */
  markSessionEnded()
  popupStore.closePopupWebSocket()
  secretStore.closeWebSocket()
  hangUpVoiceCall()
  showForceLogout.value = true
}

onUnmounted(() => {
  document.body.style.overflow = ''
  document.body.style.background = ''

  clearIntervals()

  // 主界面已卸载（退出登录 / 被踢）：撤销尚未触发的弹窗连接定时器，
  // 否则 5 秒后可能在登录页上凭空建一条 WSS
  if (popupWsTimer) {
    clearTimeout(popupWsTimer)
    popupWsTimer = null
  }

  window.removeEventListener('eim:kicked', handleKicked)
  window.removeEventListener('eim:handshake-rejected', handleHandshakeRejected)

  if (navResizeObserver) {
    navResizeObserver.disconnect()
    navResizeObserver = null
  }

  destroyAllIframes()
  // 退出主界面才释放语音信令连接（账号级资源）
  disconnectVoiceSocket()
  // 兜底：任何离开主界面的路径（登出/被踢/路由异常）都不能把弹窗 WS 留在登录页
  popupStore.closePopupWebSocket()
  secretStore.closeWebSocket()
})
</script>

<style scoped>
@import '@/css/main.css';

/* ============ 布局骨架 ============ */
.app-container {
  display: flex;
  width: 100%;
  height: 100%;
  position: relative;
}

.content {
  flex: 1;
  position: relative;
  background: #f7f8fa;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

.iframe-container {
  position: relative;
  flex: 1;
  width: 100%;
  height: 100%;
  overflow: hidden;
  margin: 0;
  padding: 0;
}

.iframe-loading {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: #f7f8fa;
  z-index: 10;
  gap: 14px;
  color: #94a3b8;
  font-size: 13px;
}

.loading-spinner {
  width: 28px;
  height: 28px;
  border: 2px solid #e6e8ee;
  border-top-color: var(--accent, #2f6bff);
  border-radius: 50%;
  animation: ml-spin 0.7s linear infinite;
}

@keyframes ml-spin {
  to { transform: rotate(360deg); }
}

/* ============ 侧边栏 ============ */
.sidebar {
  --accent: #2f6bff;
  --accent-soft: #f0f5ff;
  --text: #1f2430;
  --text-2: #8a91a0;
  --hover: #f4f5f8;
  --line: #edeff3;

  width: 240px;
  flex: 0 0 240px;
  background: #fff;
  color: var(--text);
  display: flex;
  flex-direction: column;
  position: relative;
  z-index: 10;
  border-right: 1px solid var(--line);
  box-shadow: 1px 0 0 rgba(15, 23, 42, 0.02);
  transition: width 0.3s cubic-bezier(0.4, 0, 0.2, 1),
              flex-basis 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  animation: ml-sidebar-in 0.45s cubic-bezier(0.22, 1, 0.36, 1) both;
}

@keyframes ml-sidebar-in {
  from { transform: translateX(-14px); opacity: 0; }
  to   { transform: translateX(0); opacity: 1; }
}

.sidebar.is-collapsed {
  width: 72px;
  flex-basis: 72px;
}

/* ---- 顶部品牌区 ---- */
.sidebar-head {
  height: 60px;
  flex: 0 0 60px;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 0 16px;
  box-sizing: border-box;
}

.brand {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  overflow: hidden;
  white-space: nowrap;
}

/* 品牌名居中；收起态切换为纯文字 EIM */
.brand-text {
  width: 100%;
  text-align: center;
  font-size: 15px;
  font-weight: 600;
  letter-spacing: 0.3px;
  color: var(--text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  transition: font-size 0.24s ease, letter-spacing 0.24s ease, color 0.24s ease;
}

/* ---- 用户卡片 ---- */
.user-card {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 8px 16px 18px;
  cursor: pointer;
  overflow: hidden;
}

.avatar-wrap {
  position: relative;
  flex: 0 0 42px;
  width: 42px;
  height: 42px;
  transition: transform 0.25s ease;
}

.user-card:hover .avatar-wrap {
  transform: scale(1.04);
}

.user-avatar {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  object-fit: cover;
  display: block;
  background: #eef1f6;
  box-shadow: 0 2px 8px rgba(15, 23, 42, 0.08);
}

.status-dot {
  position: absolute;
  right: -1px;
  bottom: -1px;
  width: 11px;
  height: 11px;
  border-radius: 50%;
  background: #22c55e;
  border: 2px solid #fff;
}

.user-meta {
  min-width: 0;
  overflow: hidden;
  white-space: nowrap;
  transition: opacity 0.2s ease, transform 0.25s ease;
}

.username {
  font-size: 14px;
  font-weight: 600;
  line-height: 1.3;
  overflow: hidden;
  text-overflow: ellipsis;
}

.time-display {
  margin-top: 3px;
  font-size: 11px;
  color: var(--text-2);
  display: flex;
  align-items: center;
  gap: 4px;
  overflow: hidden;
  text-overflow: ellipsis;
  font-variant-numeric: tabular-nums;
}

.time-display i {
  font-size: 10px;
}

/* ---- 菜单导航 ---- */
.sidebar-nav {
  flex: 1;
  /* 仍可滚动，但不显示纵向滚动条（保留滚动能力与触控/滚轮行为） */
  overflow-y: auto;
  overflow-x: hidden;
  padding: 0 10px;
  scrollbar-width: none;
  -ms-overflow-style: none;
}

.sidebar-nav::-webkit-scrollbar {
  width: 0;
  height: 0;
  display: none;
}

/* 折叠态下内容更短，也不应出现滚动条 */
.sidebar-nav::-webkit-scrollbar-thumb {
  background: transparent;
}

.nav-inner {
  position: relative;
  padding: 4px 0 8px;
}

.nav-indicator {
  position: absolute;
  left: -10px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: var(--accent);
  opacity: 0;
  transition: top 0.34s cubic-bezier(0.34, 1.4, 0.64, 1),
              height 0.28s ease,
              opacity 0.2s ease;
  pointer-events: none;
}

.nav-indicator.ready {
  opacity: 1;
}

.nav-group {
  margin-bottom: 6px;
}

.nav-group-title {
  height: 26px;
  line-height: 26px;
  padding: 0 8px;
  font-size: 11px;
  font-weight: 500;
  letter-spacing: 1px;
  color: #adb3c0;
  overflow: hidden;
  transition: height 0.25s ease, opacity 0.2s ease;
}

.nav-list {
  list-style: none;
  padding: 0;
  margin: 0;
}

.nav-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 11px;
  height: 40px;
  padding: 0 10px;
  border-radius: 10px;
  color: #5b6270;
  font-size: 13.5px;
  text-decoration: none;
  white-space: nowrap;
  overflow: hidden;
  transition: background 0.22s ease, color 0.22s ease, transform 0.22s cubic-bezier(0.34, 1.3, 0.64, 1);
  /* 用 backwards 而非 both：动画结束后释放 transform，避免覆盖 :active 的缩放 */
  animation: ml-nav-in 0.42s cubic-bezier(0.22, 1, 0.36, 1) backwards;
  animation-delay: calc(var(--i, 0) * 26ms);
}

@keyframes ml-nav-in {
  from { opacity: 0; transform: translateX(-8px); }
  to   { opacity: 1; transform: translateX(0); }
}

.nav-icon {
  flex: 0 0 18px;
  width: 18px;
  font-size: 15px;
  text-align: center;
  color: #9aa1af;
  transition: color 0.22s ease, transform 0.28s cubic-bezier(0.34, 1.4, 0.64, 1);
}

.nav-label {
  overflow: hidden;
  text-overflow: ellipsis;
  transition: opacity 0.2s ease;
}

.nav-item:hover {
  background: var(--hover);
  color: var(--text);
}

.nav-item:hover .nav-icon {
  color: #6b7280;
  transform: scale(1.12);
}

.nav-item:active {
  transform: scale(0.985);
}

.nav-item.active {
  background: var(--accent-soft);
  color: var(--accent);
  font-weight: 600;
}

.nav-item.active .nav-icon {
  color: var(--accent);
}

/* ---- 折叠态：文字真正让出空间（不是仅透明），保证图标居中 ----
   统一用 .sidebar.is-collapsed 提升优先级，避免被后面的
   .foot-btn .nav-label{flex:1} 之类规则反向覆盖导致图标偏左 */
.sidebar.is-collapsed .user-meta,
.sidebar.is-collapsed .nav-label {
  opacity: 0;
  flex: 0 0 0;
  width: 0;
  padding: 0;
  overflow: hidden;
  pointer-events: none;
}

.sidebar.is-collapsed .nav-group-title {
  height: 0;
  opacity: 0;
  padding: 0;
  overflow: hidden;
}

.sidebar.is-collapsed .sidebar-head {
  padding: 0;
  justify-content: center;
}

/* 收起态：品牌区居中显示纯文字 EIM（无图标底块） */
.sidebar.is-collapsed .brand-text {
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 1.5px;
  color: var(--accent);
}

.sidebar.is-collapsed .user-card {
  padding: 8px 0 16px;
  justify-content: center;
  gap: 0;
}

.sidebar.is-collapsed .nav-item,
.sidebar.is-collapsed .foot-btn {
  justify-content: center;
  padding: 0;
  gap: 0;
}

.sidebar.is-collapsed .foot-switch {
  display: none;
}

.sidebar.is-collapsed .collapse-arrow {
  transform: rotate(180deg);
}

/* ---- 底部操作区 ---- */
.sidebar-foot {
  flex: 0 0 auto;
  padding: 8px 10px 12px;
  border-top: 1px solid var(--line);
}

.foot-btn {
  position: relative;
  width: 100%;
  height: 40px;
  padding: 0 10px;
  border: none;
  border-radius: 10px;
  background: transparent;
  color: #5b6270;
  font-size: 13.5px;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 11px;
  white-space: nowrap;
  overflow: hidden;
  transition: background 0.22s ease, color 0.22s ease;
}

.foot-btn > i:first-child {
  flex: 0 0 18px;
  width: 18px;
  font-size: 15px;
  text-align: center;
}

.foot-btn .nav-label {
  flex: 1;
  text-align: left;
}

.collapse-arrow {
  transition: transform 0.35s cubic-bezier(0.4, 0, 0.2, 1);
}

.foot-sep {
  height: 1px;
  margin: 6px 8px;
  background: var(--line);
}

.foot-btn:hover {
  background: var(--hover);
  color: var(--text);
}

.foot-btn.danger:hover {
  background: #fff1f1;
  color: #e5484d;
}

.foot-btn.active {
  color: var(--accent);
  background: var(--accent-soft);
}

.foot-switch {
  flex: 0 0 30px;
  width: 30px;
  height: 18px;
  border-radius: 9px;
  background: #e3e6ec;
  position: relative;
  transition: background 0.25s ease;
}

.foot-switch i {
  position: absolute;
  top: 2px;
  left: 2px;
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: #fff;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.2);
  transition: transform 0.28s cubic-bezier(0.34, 1.4, 0.64, 1);
}

.foot-switch.on {
  background: var(--accent);
}

.foot-switch.on i {
  transform: translateX(12px);
}

/* ============ 弹窗 ============ */
.dialog-mask {
  position: fixed;
  inset: 0;
  background: rgba(15, 23, 42, 0.32);
  backdrop-filter: blur(2px);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1000;
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.25s ease, visibility 0.25s;
}

.dialog-mask.show {
  opacity: 1;
  visibility: visible;
}

.dialog {
  width: 90%;
  max-width: 340px;
  background: #fff;
  border-radius: 16px;
  padding: 26px 24px 20px;
  text-align: center;
  box-shadow: 0 20px 50px rgba(15, 23, 42, 0.18);
  transform: translateY(12px) scale(0.96);
  opacity: 0;
  transition: transform 0.3s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.25s ease;
}

.dialog-mask.show .dialog {
  transform: translateY(0) scale(1);
  opacity: 1;
}

.dialog-icon {
  width: 44px;
  height: 44px;
  margin: 0 auto 14px;
  border-radius: 50%;
  background: var(--accent-soft, #f0f5ff);
  color: #2f6bff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 17px;
}

.dialog-icon.warn {
  background: #fff3f2;
  color: #e5484d;
}

.dialog-title {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 600;
  color: #1f2430;
}

.dialog-text {
  margin: 0 0 20px;
  font-size: 13px;
  line-height: 1.65;
  color: #7b8291;
}

.dialog-actions {
  display: flex;
  justify-content: center;
  gap: 10px;
}

.btn {
  min-width: 96px;
  height: 36px;
  padding: 0 16px;
  border: none;
  border-radius: 10px;
  font-size: 13px;
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.22s ease, background 0.22s ease;
}

.btn.primary {
  background: #2f6bff;
  color: #fff;
  box-shadow: 0 4px 14px rgba(47, 107, 255, 0.28);
}

.btn.primary:hover {
  background: #2559e0;
  box-shadow: 0 6px 18px rgba(47, 107, 255, 0.34);
}

.btn.ghost {
  background: #f1f3f7;
  color: #5b6270;
}

.btn.ghost:hover {
  background: #e7eaf0;
}

.btn:active {
  transform: scale(0.97);
}

/* ---- 折叠态悬浮提示（Teleport 到 body） ---- */
.nav-tip {
  position: fixed;
  z-index: 2000;
  transform: translateY(-50%) translateX(-4px);
  background: #1f2430;
  color: #fff;
  padding: 6px 10px;
  border-radius: 7px;
  font-size: 12.5px;
  line-height: 1;
  white-space: nowrap;
  pointer-events: none;
  opacity: 0;
  box-shadow: 0 8px 22px rgba(15, 23, 42, 0.22);
  transition: opacity 0.18s ease, transform 0.22s cubic-bezier(0.22, 1, 0.36, 1);
}

.nav-tip.show {
  opacity: 1;
  transform: translateY(-50%) translateX(0);
}

/* 窄屏自适应 */
@media (max-width: 900px) {
  .sidebar {
    width: 208px;
    flex-basis: 208px;
  }
  .sidebar.is-collapsed {
    width: 68px;
    flex-basis: 68px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .sidebar,
  .nav-item,
  .nav-indicator,
  .dialog,
  .dialog-mask {
    animation-duration: 0.01ms !important;
    transition-duration: 0.01ms !important;
  }
}
</style>
