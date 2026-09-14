<template>
  <div class="app-container">
    <!-- 顶号提示弹窗 -->
    <div class="modal-overlay" :class="{ active: showForceLogout }">
      <div class="modal-content">
        <div class="modal-title">异地登录警告</div>
        <div class="modal-message">
          ⚠️您的账号已在其他设备登录，您将被强制下线
          <br>
          如非本人操作，请立即修改密码
        </div>
        <div class="modal-buttons">
          <button class="modal-button confirm" @click="handleForceLogoutConfirm">确定</button>
        </div>
      </div>
    </div>

    <!-- 退出登录确认弹窗 -->
    <div class="modal-overlay" :class="{ active: showLogoutConfirm }">
      <div class="modal-content">
        <div class="modal-title">确认退出登录</div>
        <div class="modal-message">
          您确定要退出当前账号吗？
        </div>
        <div class="modal-buttons">
          <button class="modal-button cancel" @click="showLogoutConfirm = false">取消</button>
          <button class="modal-button confirm" @click="handleLogoutConfirm">确定退出</button>
        </div>
      </div>
    </div>

    <div
      class="sidebar"
      :class="[
        'theme-' + currentTheme,
        { 'sidebar-collapse': sidebarCollapsed }
      ]"
      :style="{ backgroundImage: themeGradient }"
    >
      <div class="theme-toggle" @click.stop="toggleThemeMenu" title="切换主题">
        <i class="fas fa-palette"></i>
      </div>
      <button
        class="dnd-toggle"
        :class="{ active: popupStore.dndEnabled }"
        @click="popupStore.toggleDnd()"
        :title="popupStore.dndEnabled ? '关闭勿扰模式' : '开启勿扰模式'"
      >
        <i :class="popupStore.dndEnabled ? 'fas fa-moon' : 'far fa-moon'"></i>
      </button>
      <div class="theme-menu" :class="{ active: showThemeMenu }">
        <div
          v-for="theme in themeOptions"
          :key="theme.key"
          class="theme-option"
          :class="{ active: currentTheme === theme.key }"
          :data-theme="theme.key"
          @click="selectTheme(theme.key)"
        >
          <div class="theme-preview" :style="{ background: theme.gradient }"></div>
          <span>{{ theme.label }}</span>
        </div>
      </div>
      <button class="toggle-sidebar" @click="toggleSidebar" title="折叠/展开侧边栏">
        <i class="fas fa-bars"></i>
      </button>
      <div class="user-info">
        <img
          class="user-avatar"
          :src="avatarSrc"
          alt="用户头像"
          @click="navigateToProfile"
        >
        <div class="user-meta">
          <p><span class="username">{{ username }}</span></p>
          <div class="time-display">{{ currentTime }}</div>
          <p class="online-count">现在有<span>{{ onlineCount }}</span>&nbsp;人正在活跃</p>
        </div>
        <button class="logout-button" @click="showLogoutConfirm = true">
          <i class="fas fa-sign-out-alt"></i> <span class="menu-text">退出账号</span>
        </button>
      </div>
      <div class="service-list-container">
        <ul class="service-list">
          <li v-for="item in serviceList" :key="item.key" v-show="!item.hidden">
            <a
              href="#"
              :class="{ active: currentPageKey === item.key }"
              :data-tooltip="item.label"
              @click.prevent="navigateTo(item.key)"
            >
              <i :class="item.icon"></i> <span class="menu-text">{{ item.label }}</span>
            </a>
          </li>
        </ul>
      </div>
      <div class="sidebar-footer">
        <p>EIM Pivot | 即时通讯平台 | v{{ versionStore.version }}</p>
      </div>
    </div>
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
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, provide, watch } from 'vue'
import { getDeviceId, clearDeviceId } from '@/js/common/device-id.js'
import { onForeground, onBackground } from '@/js/common/lifecycle.js'
import { isAndroidApp } from '@/js/common/env.js'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { getAccessToken, refreshAccessToken, ensureAccessToken, clearTokens } from '@/js/common/token-manager.js'
import { useVersionStore } from '@/stores/version.js'
import { useMessagePopupStore } from '@/stores/messagePopup.js'
import { useUserStore } from '@/stores/user.js'
import WorldChat from '@/views/WorldChat.vue'
import PrivateChat from '@/views/PrivateChat.vue'
import GroupChat from '@/views/GroupChat.vue'
import ContactsAndGroups from '@/views/ContactsAndGroups.vue'
import FileTransfer from '@/views/FileTransfer.vue'
import Phone from '@/views/Phone.vue'
import LiveStream from '@/views/LiveStream.vue'
import RemoteControl from '@/views/RemoteControl.vue'
import VoiceChatRoom from '@/views/VoiceChatRoom.vue'
import LocationShare from '@/views/LocationShare.vue'
import Moments from '@/views/Moments.vue'
import SoulMatch from '@/views/SoulMatch.vue'
import Profile from '@/views/Profile.vue'
import ServiceHub from '@/views/ServiceHub.vue'
import AIChat from '@/views/AIChat.vue'
import RoutePlanner from '@/views/RoutePlanner.vue'
import ScheduleManager from '@/views/ScheduleManager.vue'
import MemoManager from '@/views/MemoManager.vue'
import ReportCenter from '@/views/ReportCenter.vue'
import FeedbackCenter from '@/views/FeedbackCenter.vue'
import AdoptedFeedbacks from '@/views/AdoptedFeedbacks.vue'
import TokenAuth from '@/views/TokenAuth.vue'
import ElectronSettings from '@/views/ElectronSettings.vue'
import DownloadManager from '@/views/DownloadManager.vue'

const versionStore = useVersionStore()
const popupStore = useMessagePopupStore()
const userStore = useUserStore()

const router = useRouter()

const username = ref('')
const avatarSrc = ref(userStore.defaultAvatar)
const onlineCount = ref(userStore.preloaded ? userStore.onlineCount : 0)
const currentTime = ref('')
const sidebarCollapsed = ref(false)
const showThemeMenu = ref(false)
const showForceLogout = ref(false)
const showLogoutConfirm = ref(false)
const currentTheme = ref('ocean')
const iframeContainerRef = ref(null)
const iframeLoading = ref(false)
const iframeLoadingText = ref('页面加载中...')
const currentPageKey = ref(null)
const chatTargetUser = ref(null)
const chatTargetGroupName = ref(null)
const profileTargetUser = ref(null)

const iframeCache = new Map()
let timeInterval = null
let onlineCountInterval = null
let deviceCheckInterval = null
let heartbeatInterval = null
/** 前后台监听的解绑函数（APP 端专用） */
let unregisterLifecycle = null

const themeOptions = [
  { key: 'deepsea', label: '深海幻境', gradient: 'linear-gradient(135deg,#0f4c81 0%,#4b6cb7 50%,#9b59b6 100%)' },
  { key: 'twilight', label: '暮色幻影', gradient: 'linear-gradient(135deg,#667eea 0%,#764ba2 20%,#f77062 60%,#fe5196 100%)' },
  { key: 'aurora', label: '极光森林', gradient: 'linear-gradient(135deg,#11998e 0%,#38ef7d 100%)' },
  { key: 'neon', label: '霓虹梦境', gradient: 'linear-gradient(135deg,#a18cd1 0%,#fbc2eb 100%)' },
  { key: 'midnight', label: '午夜星空', gradient: 'linear-gradient(135deg,#0c0e1a 0%,#1a1c3a 50%,#2d2b55 100%)' },
  { key: 'sunset', label: '落日余晖', gradient: 'linear-gradient(135deg,#ff7e5f 0%,#feb47b 100%)' },
  { key: 'forest', label: '绿野仙踪', gradient: 'linear-gradient(135deg,#1a3a1a 0%,#2d5a2d 50%,#3d7b3d 100%)' },
  { key: 'ocean', label: '碧海蓝天', gradient: 'linear-gradient(135deg,#1e88e5 0%,#64b5f6 50%,#bbdefb 100%)' },
  { key: 'rose', label: '玫瑰花园', gradient: 'linear-gradient(135deg,#ff3366 0%,#ff758c 100%)' },
  { key: 'sakura', label: '樱花飘落', gradient: 'linear-gradient(135deg,#f093fb 0%,#f5576c 50%,#fda085 100%)' },
  { key: 'galaxy', label: '璀璨银河', gradient: 'linear-gradient(135deg,#0c002e 0%,#1a0a4e 30%,#3d1c8a 60%,#6b3fa0 100%)' },
  { key: 'emerald', label: '翡翠花园', gradient: 'linear-gradient(135deg,#0d4e3a 0%,#1a8a5a 50%,#2ecc71 100%)' },
  { key: 'lava', label: '炽热熔岩', gradient: 'linear-gradient(135deg,#1a0000 0%,#5c1010 30%,#d44000 70%,#ff6b35 100%)' },
  { key: 'lavender', label: '薰衣草田', gradient: 'linear-gradient(135deg,#c3aed6 0%,#9b7bb8 40%,#6c5b7b 100%)' },
  { key: 'coffee', label: '摩卡时光', gradient: 'linear-gradient(135deg,#3e2723 0%,#5d4037 40%,#8d6e63 100%)' },
  { key: 'glacier', label: '冰川世界', gradient: 'linear-gradient(135deg,#a8e6cf 0%,#dcedc1 50%,#ffd3b6 100%)' },
  { key: 'candy', label: '糖果乐园', gradient: 'linear-gradient(135deg,#ff9a9e 0%,#fecfef 30%,#a1c4fd 70%,#c2e9fb 100%)' },
  { key: 'coral', label: '珊瑚海滩', gradient: 'linear-gradient(135deg,#ff9966 0%,#ff5e62 100%)' },
  { key: 'mint', label: '薄荷苏打', gradient: 'linear-gradient(135deg,#96deda 0%,#50c9c3 100%)' },
  { key: 'wine', label: '红酒庄园', gradient: 'linear-gradient(135deg,#2b0f1a 0%,#6b1530 50%,#9c2a4a 100%)' },
  { key: 'honey', label: '蜂蜜琥珀', gradient: 'linear-gradient(135deg,#d1913c 0%,#ffd194 100%)' }
]

const themeGradient = computed(() => {
  const theme = themeOptions.find(t => t.key === currentTheme.value)
  return theme ? theme.gradient : themeOptions[7].gradient
})

const currentPageItem = computed(() => {
  return serviceList.find(item => item.key === currentPageKey.value) || null
})

// 页面列表
const serviceList = [
  { key: 'world-chat', type: 'vue', component: WorldChat, icon: 'fas fa-globe', label: '世界大厅' },
  { key: 'private-chat', type: 'vue', component: PrivateChat, icon: 'fas fa-comment', label: '好友聊天' },
  { key: 'group-chat', type: 'vue', component: GroupChat, icon: 'fas fa-comments', label: '多人群聊' },
  { key: 'contacts', type: 'vue', component: ContactsAndGroups, icon: 'fas fa-address-book', label: '通讯录与群组' },
  { key: 'file-transfer', type: 'vue', component: FileTransfer, icon: 'fas fa-file-export', label: '文件传输' },
  { key: 'phone', type: 'vue', component: Phone, icon: 'fas fa-phone', label: '语音通话' },
  { key: 'live-stream', type: 'vue', component: LiveStream, icon: 'fas fa-broadcast-tower', label: '实时直播', redirect: true },
  { key: 'remote-control', type: 'vue', component: RemoteControl, icon: 'fas fa-desktop', label: '远程控制', redirect: true },
  { key: 'screen', type: 'vue', icon: 'fas fa-video', label: '视频录制', redirect: true },
  { key: 'voice-chat-room', type: 'vue', component: VoiceChatRoom, icon: 'fas fa-microphone', label: '语音聊天室' },
  { key: 'location', type: 'vue', component: LocationShare, icon: 'fas fa-map-marker-alt', label: '位置共享' },
  { key: 'moments', type: 'vue', component: Moments, icon: 'fas fa-camera', label: '好友动态' },
  { key: 'nim', type: 'vue', component: SoulMatch, icon: 'fas fa-random', label: '灵魂匹配' },
  { key: 'service', type: 'vue', component: ServiceHub, icon: 'fas fa-microchip', label: '其他功能' },
  { key: 'ai-chat', type: 'vue', component: AIChat, icon: 'fas fa-robot', label: '智能对话助手', hidden: true },
  { key: 'route-planner', type: 'vue', component: RoutePlanner, icon: 'fas fa-map-marked-alt', label: '可视化路线规划', hidden: true },
  { key: 'schedule-manager', type: 'vue', component: ScheduleManager, icon: 'fas fa-calendar-alt', label: '日程安排', hidden: true },
  { key: 'memo-manager', type: 'vue', component: MemoManager, icon: 'fas fa-tasks', label: '备忘录', hidden: true },
  { key: 'report-center', type: 'vue', component: ReportCenter, icon: 'fas fa-exclamation-triangle', label: '不良行为举报', hidden: true },
  { key: 'feedback-center', type: 'vue', component: FeedbackCenter, icon: 'fas fa-comment-alt', label: '意见反馈', hidden: true },
  { key: 'token-auth', type: 'vue', component: TokenAuth, icon: 'fas fa-key', label: '令牌授权', hidden: true },
  { key: 'adopted-feedbacks', type: 'vue', component: AdoptedFeedbacks, icon: 'fas fa-trophy', label: '官方采纳榜', hidden: true },
  { key: 'profile', type: 'vue', component: Profile, icon: 'fas fa-address-card', label: '个人中心' },
  { key: 'download-manager', type: 'vue', component: DownloadManager, icon: 'fas fa-download', label: '下载管理', hidden: !window.electronAPI },
  { key: 'electron-settings', type: 'vue', component: ElectronSettings, icon: 'fas fa-cog', label: '系统设置', hidden: !window.electronAPI }
]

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

// 注意：不再在这里自定义 getDeviceId，改从 device-id.js 统一导入
// （同名导入会遮蔽本地定义，因此本地实现已移除）

async function checkAuth() {
  let token = getAccessToken()
  if (!token) {
    // 内存无 token（页面刷新/新开标签）：用 HttpOnly Cookie 静默续期，失败则回登录页
    token = await ensureAccessToken()
    if (!token) {
      await clearTokens()
      router.push('/login')
      return false
    }
  }
  const decoded = decodeJWT(token)
  if (!decoded || !decoded.exp) {
    await clearTokens()
    router.push('/login')
    return false
  }
  const exp = decoded.exp * 1000
  if (Date.now() >= exp) {
    const newToken = await refreshAccessToken()
    if (newToken) {
      return true
    }
    await clearTokens()
    router.push('/login')
    return false
  }
  return true
}

function updateTime() {
  const now = new Date()
  currentTime.value = now.toLocaleDateString('zh-CN', {
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit',
    year: 'numeric',
    month: 'short',
    day: 'numeric',
    weekday: 'short'
  })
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

async function fetchOnlineCount() {
  if (userStore.preloaded && userStore.onlineCount > 0) {
    onlineCount.value = userStore.onlineCount
    return
  }
  try {
    const response = await api.get('/users/onlineCount')
    if (response.ok) {
      const data = await response.json()
      onlineCount.value = data.count
    }
  } catch (error) {
    console.error('获取在线人数错误:', error)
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
    return
  }

  switchToIframe(item)
}

provide('navigateTo', navigateTo)
provide('chatTargetUser', chatTargetUser)
provide('chatTargetGroupName', chatTargetGroupName)
provide('profileTargetUser', profileTargetUser)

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
}

function toggleThemeMenu() {
  showThemeMenu.value = !showThemeMenu.value
}

function selectTheme(theme) {
  currentTheme.value = theme
  localStorage.setItem('theme', theme)
  if (window.electronAPI && window.electronAPI.storeTheme) {
    window.electronAPI.storeTheme(theme)
  }
  showThemeMenu.value = false
}

async function handleForceLogoutConfirm() {
  showForceLogout.value = false
  // 被顶号/强制下线：清内存 token + 后端清 HttpOnly Cookie + 设备标识
  await clearTokens()
  clearDeviceId()
  router.push('/login')
}

async function handleLogoutConfirm() {
  showLogoutConfirm.value = false
  try {
    const response = await api.post('/users/logout')
    if (response.ok) {
      await clearTokens()
      clearDeviceId()
      router.push('/login')
    } else {
      alert('退出登录失败')
    }
  } catch (error) {
    console.error('退出登录错误:', error)
  }
}

async function checkDeviceValidation() {
  const token = getAccessToken()
  const dId = getDeviceId()
  if (!token) return

  // deviceId 缺失时不能静默返回。
  // 原先的 `if (!token || !dId) return` 会让顶号检测彻底失效：
  // WebView 清缓存后 localStorage 丢了，校验被无声跳过，
  // 用户既收不到顶号提示，也说不清为什么状态不对。
  // 正确做法是用权威值补齐（登录响应里的那个），补不上则只记日志。
  if (!dId) {
    console.warn('[设备校验] 本地缺少 deviceId，顶号检测暂不可用')
    return
  }

  try {
    const response = await api.post('/users/validateDevice', { deviceId: dId })
    if (!response || !response.ok) return
    const data = await response.json()
    // 严格检查：只有当 valid 明确为 false 时才触发顶号弹窗
    // 使用 === false 避免 data.valid 为 undefined/null 时误触发
    if (data.valid === false) {
      showForceLogout.value = true
    }
  } catch (error) {
    console.error('设备验证失败:', error)
  }
}

async function sendHeartbeat() {
  try {
    const response = await api.post('/users/heartbeat')
    if (!response || !response.ok) {
      console.warn('[心跳] 心跳请求失败, 状态码:', response?.status)
    }
  } catch (error) {
    console.error('[心跳] 发送心跳异常:', error)
  }
}

async function initTheme() {
  let savedTheme = localStorage.getItem('theme')
  if (!savedTheme && window.electronAPI && window.electronAPI.getTheme) {
    try {
      const electronTheme = await window.electronAPI.getTheme()
      if (electronTheme) {
        savedTheme = electronTheme
      }
    } catch (e) {
      console.error('从Electron存储加载主题失败:', e)
    }
  }
  if (!savedTheme) {
    savedTheme = 'ocean'
  }
  if (themeOptions.some(t => t.key === savedTheme)) {
    currentTheme.value = savedTheme
  }
}

function handleClickOutside(e) {
  if (showThemeMenu.value) {
    showThemeMenu.value = false
  }
}

onMounted(async () => {
  if (!(await checkAuth())) return

  initTheme()
  displayUserInfo()
  updateTime()
  fetchOnlineCount()

  document.body.style.overflow = 'hidden'
  document.body.style.background = 'linear-gradient(135deg, #f5f7fa 0%, #e2e8f0 100%)'

  startIntervals()

  document.addEventListener('click', handleClickOutside)

  // APP 端：监听前后台切换，恢复时立即补心跳并重启轮询
  // 离开本页时自动解绑
  unregisterLifecycle = registerLifecycleHandlers()

  const pendingUser = popupStore.pendingChatUser
  if (pendingUser) {
    popupStore.clearPendingChatUser()
    popupStore.hidePopup()
    destroyAllIframes()
    navigateTo('private-chat', { user: pendingUser })
  } else {
    navigateTo('world-chat')
  }
})

/** 启动/重启全部轮询定时器（前后台切换时会被反复调用，须先清理旧的） */
function startIntervals() {
  clearIntervals()
  timeInterval = setInterval(updateTime, 1000)
  onlineCountInterval = setInterval(fetchOnlineCount, 10000)
  deviceCheckInterval = setInterval(checkDeviceValidation, 10000)
  heartbeatInterval = setInterval(sendHeartbeat, 30000)
}

/**
 * 前后台切换处理
 *
 * WebView 切后台后定时器被系统冻结，心跳停发。
 * 服务端在线键 TTL 只有 150 秒，回来时若不补心跳，
 * 紧接着的设备校验就会误报「账号在其他设备登录」。
 *
 * @returns {Function} 解绑函数
 */
function registerLifecycleHandlers() {
  // 只有 APP 端需要特殊处理；Web/Electron 的定时器不会冻结
  if (!isAndroidApp()) return () => {}

  const offForeground = onForeground(async () => {
    console.log('[MainLayout] 回到前台，补发心跳并重启轮询')
    // 先补心跳，把 Redis 在线键续上，再启动轮询
    await sendHeartbeat()
    startIntervals()
    // 恢复被冻结的消息弹窗长连接
    popupStore.resumePopupWebSocket()
  })

  const offBackground = onBackground(() => {
    console.log('[MainLayout] 进入后台，暂停轮询')
    clearIntervals()
  })

  return () => {
    offForeground()
    offBackground()
  }
}

/** 清理全部定时器（防止重复堆叠） */
function clearIntervals() {
  if (timeInterval) clearInterval(timeInterval)
  if (onlineCountInterval) clearInterval(onlineCountInterval)
  if (deviceCheckInterval) clearInterval(deviceCheckInterval)
  if (heartbeatInterval) clearInterval(heartbeatInterval)
  timeInterval = null
  onlineCountInterval = null
  deviceCheckInterval = null
  heartbeatInterval = null
}

onUnmounted(() => {
  document.body.style.overflow = ''
  document.body.style.background = ''

  clearIntervals()

  // 解绑前后台监听，避免离开主界面后仍然响应
  if (unregisterLifecycle) {
    unregisterLifecycle()
    unregisterLifecycle = null
  }

  document.removeEventListener('click', handleClickOutside)

  destroyAllIframes()
})
</script>

<style scoped>
@import '@/css/main.css';
</style>

<style scoped>
.app-container {
  display: flex;
  width: 100%;
  height: 100%;
  position: relative;
}
.content {
  flex: 1;
  position: relative;
  background: #f8fafc;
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
.modal-content {
  display: block;
  flex-direction: initial;
}
.modal-buttons {
  display: flex;
  justify-content: center;
  gap: 10px;
}
.modal-button {
  border: none;
}
.iframe-loading {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: #f8fafc;
  z-index: 10;
  gap: 16px;
  color: #64748b;
  font-size: 14px;
}
.loading-spinner {
  width: 40px;
  height: 40px;
  border: 3px solid #e2e8f0;
  border-top-color: #1e88e5;
  border-radius: 50%;
  animation: spin 0.8s linear infinite;
}
@keyframes spin {
  to { transform: rotate(360deg); }
}
.theme-menu {
  max-height: 70vh;
  overflow-y: auto;
  scrollbar-width: thin;
  scrollbar-color: rgba(255, 255, 255, 0.3) transparent;
}
.theme-menu::-webkit-scrollbar {
  width: 4px;
}
.theme-menu::-webkit-scrollbar-track {
  background: transparent;
}
.theme-menu::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.3);
  border-radius: 2px;
}
.theme-menu::-webkit-scrollbar-thumb:hover {
  background: rgba(255, 255, 255, 0.5);
}
.dnd-toggle {
  position: absolute;
  top: 15px;
  left: 58px;
  background: rgba(255, 255, 255, 0.2);
  border: none;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  color: #fff;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.3s;
  z-index: 1;
  font-size: 16px;
}
.sidebar-collapse .dnd-toggle {
  top: auto;
  bottom: 115px;
  left: 50%;
  transform: translateX(-50%);
  background: rgba(255, 255, 255, 0.3);
}
.dnd-toggle:hover {
  background: rgba(255, 255, 255, 0.3);
}
.dnd-toggle.active {
  background: rgba(255, 255, 255, 0.35);
  box-shadow: 0 0 12px rgba(255, 255, 255, 0.3);
}
.dnd-toggle.active i {
  color: #ffd700;
}
</style>