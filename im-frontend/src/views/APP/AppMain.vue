<template>
  <div class="app-shell">
    <header class="app-header">
      <button class="header-avatar" @click="openDrawer" :aria-label="`${username} 的菜单`">
        <img v-if="avatarSrc" :src="avatarSrc" class="header-avatar-img" alt="头像" @error="onAvatarError" />
        <span v-else class="header-avatar-letter">{{ avatarLetter || '我' }}</span>
        <span class="header-avatar-dot"></span>
      </button>

      <h1 class="header-title">{{ headerTitle }}</h1>
    </header>
    <main class="app-body">
      <div
        :key="activeTab"
        class="app-page"
      >
        <component
          :is="activeTabComp"
          :ref="activeTab === 'private' ? setPrivateRef : (activeTab === 'group' ? setGroupRef : undefined)"
        />
      </div>

      <!-- 抽屉菜单子页：渲染在内容区内（保留头部与底部导航），不整屏覆盖 -->
      <AppProfile v-if="showProfile" @close="showProfile = false" @change-pwd="openChangePwd" />
      <AppPermissions v-if="showPermissions" @close="showPermissions = false" />
      <AppTokenAuth v-if="showTokenAuth" @close="showTokenAuth = false" />
      <AppPhone v-if="showPhone" @close="showPhone = false" />
      <AppChangePwd v-if="showChangePwd" @close="showChangePwd = false" />
    </main>

    <nav class="app-tabbar">
      <button
        v-for="tab in tabs"
        :key="tab.key"
        class="tabbar-item"
        :class="{ 'is-active': activeTab === tab.key }"
        @click="switchTab(tab.key)"
      >
        <i :class="activeTab === tab.key ? tab.iconActive : tab.icon"></i>
        <span class="tabbar-label">{{ tab.label }}</span>
        <span v-if="badgeOf(tab.key) > 0" class="tabbar-badge">
          {{ badgeOf(tab.key) > 99 ? '99+' : badgeOf(tab.key) }}
        </span>
      </button>
    </nav>

    <transition name="drawer-fade">
      <div v-if="drawerOpen" class="drawer-mask" @click="closeDrawer"></div>
    </transition>

    <transition name="drawer-slide">
      <aside v-if="drawerOpen" class="drawer" role="dialog" aria-label="个人菜单">
        <!-- 抽屉头部：用户信息 -->
        <div class="drawer-head">
          <div class="drawer-head-bg"></div>
          <div class="drawer-user">
            <div class="drawer-avatar">
              <img v-if="avatarSrc" :src="avatarSrc" class="drawer-avatar-img" alt="头像" @error="onAvatarError" />
              <span v-else class="drawer-avatar-letter">{{ avatarLetter || '我' }}</span>
            </div>
            <div class="drawer-user-meta">
              <div class="drawer-user-name">{{ username || '未登录' }}</div>
              <div class="drawer-user-tags">
                <span v-if="userLevel > 0" class="drawer-user-tag">LV{{ userLevel }}</span>
                <span class="drawer-user-ip">
                  <i class="fas fa-map-marker-alt"></i>{{ ipRegion || '未知IP属地' }}
                </span>
              </div>
              <p class="drawer-user-bio">{{ bio || '这个人很懒，什么都没留下...' }}</p>
            </div>
          </div>
        </div>

        <!-- 抽屉菜单 -->
        <div class="drawer-menu">
          <button
            v-for="item in drawerMenu"
            :key="item.key"
            class="drawer-item"
            @click="handleDrawerItem(item)"
          >
            <span class="drawer-item-icon" :style="{ background: item.color }">
              <i :class="item.icon"></i>
            </span>
            <span class="drawer-item-label">{{ item.label }}</span>
            <span v-if="item.tip" class="drawer-item-tip">{{ item.tip }}</span>
            <i class="fas fa-chevron-right drawer-item-arrow"></i>
          </button>
        </div>

        <!-- 抽屉底部：退出登录 -->
        <div class="drawer-foot">
          <button class="drawer-logout" @click="handleLogout">
            <i class="fas fa-power-off"></i>
            <span>退出登录</span>
          </button>
        </div>
      </aside>
    </transition>

    <!-- ============================================================
         退出确认 / 被顶号 弹层
         ============================================================ -->
    <transition name="drawer-fade">
      <div v-if="confirmDialog.visible" class="modal-mask">
        <div class="modal-card">
          <div class="modal-icon" :class="confirmDialog.danger ? 'is-danger' : ''">
            <i :class="confirmDialog.icon"></i>
          </div>
          <h3 class="modal-title">{{ confirmDialog.title }}</h3>
          <p class="modal-desc">{{ confirmDialog.desc }}</p>
          <div class="modal-actions">
            <button v-if="!confirmDialog.single" class="modal-btn" @click="closeConfirm">取消</button>
            <button class="modal-btn is-primary" :class="{ 'is-danger': confirmDialog.danger }" @click="confirmDialog.onConfirm">
              {{ confirmDialog.confirmText }}
            </button>
          </div>
        </div>
      </div>
    </transition>

    <!-- 退出中遮罩 -->
    <transition name="drawer-fade">
      <div v-if="loggingOut" class="logging-out">
        <div class="logging-out-spinner"></div>
        <span>正在退出…</span>
      </div>
    </transition>

    <!-- 轻提示 -->
    <transition name="toast">
      <div v-if="toast.visible" class="app-toast" :class="`is-${toast.type}`">
        <i :class="toast.type === 'error' ? 'fas fa-circle-exclamation' : 'fas fa-circle-check'"></i>
        <span>{{ toast.text }}</span>
      </div>
    </transition>

    </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, provide, watch } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import {
  getAccessToken,
  clearTokens,
  decodeToken,
} from '@/js/common/token-manager.js'
import { clearDeviceId, ensureDeviceId } from '@/js/common/device-id.js'
import { clearAppSession } from '@/js/common/app-prefs.js'
import { onForeground, onBackKey } from '@/js/common/lifecycle.js'
import { isAndroidApp } from '@/js/common/env.js'
import { avatarUrl as buildAvatarUrl } from '@/js/common/app-asset.js'
import { useUserStore } from '@/stores/user.js'
import {
  totalUnread as privateTotalUnread,
  resetPrivateStatus,
} from './chat/privateStatus.js'
import {
  totalUnread as groupTotalUnread,
  resetGroupStatus,
} from './chat/groupStatus.js'

import AppPrivateChat from '@/views/APP/AppPrivateChat.vue'
import AppGroupChat from '@/views/APP/AppGroupChat.vue'
import AppProfile from '@/views/APP/AppProfile.vue'
import AppContacts from '@/views/APP/AppContacts.vue'

import AppPermissions from '@/views/APP/AppPermissions.vue'
import AppTokenAuth from '@/views/APP/AppTokenAuth.vue'
import AppPhone from '@/views/APP/AppPhone.vue'
import AppMoments from '@/views/APP/AppMoments.vue'
import AppChangePwd from '@/views/APP/AppChangePwd.vue'

const router = useRouter()
const userStore = useUserStore()

/** 私聊组件实例 ref，用于返回键把「聊天视图」退回「列表视图」 */
const privateRef = ref(null)

function setPrivateRef(el) {
  privateRef.value = el
}

/** 群聊组件实例 ref，用于返回键把「聊天视图」退回「群列表视图」 */
const groupRef = ref(null)

function setGroupRef(el) {
  groupRef.value = el
}

/** 跨页指定要打开的私聊会话（供 navigateTo 写入，由 AppPrivateChat watch） */
const chatTargetUser = ref(null)

/* ============================================================
 * Tab 定义
 * ============================================================ */

const tabs = [
  {
    key: 'private',
    label: '私聊',
    icon: 'far fa-comment',
    iconActive: 'fas fa-comment',
    component: AppPrivateChat,
  },
  {
    key: 'group',
    label: '群聊',
    icon: 'far fa-comments',
    iconActive: 'fas fa-comments',
    component: AppGroupChat,
  },
  {
    key: 'contacts',
    label: '联系人',
    icon: 'fas fa-address-book',
    iconActive: 'fas fa-address-book',
    component: AppContacts,
  },
  {
    key: 'moments',
    label: '好友动态',
    icon: 'fas fa-camera',
    iconActive: 'fas fa-camera',
    component: AppMoments,
  },
]

const activeTab = ref('private')

const currentTabMeta = computed(() => tabs.find((t) => t.key === activeTab.value) || tabs[0])

/**
 * 顶栏标题：抽屉子页打开时显示子页名，否则显示当前 Tab 名。
 * 子页现在渲染在内容区（保留头部与底部导航），顶栏标题跟随业务上下文。
 */
const headerTitle = computed(() => {
  if (showChangePwd.value) return '修改密码'
  if (showProfile.value) return '个人中心'
  if (showPermissions.value) return '权限管理'
  if (showTokenAuth.value) return '令牌授权'
  if (showPhone.value) return '语音通话'
  return currentTabMeta.value.label
})

/** 当前激活 Tab 的页面组件（内容区只挂载它） */
const activeTabComp = computed(() => currentTabMeta.value?.component)

/** Tab 角标：私聊显示未读消息总数 */
function badgeOf(key) {
  if (key === 'private') return privateTotalUnread.value
  if (key === 'group') return groupTotalUnread.value
  return 0
}

/* ============================================================
 * 用户信息
 * ============================================================ */

const username = ref('')
const avatarSrc = ref('')
const avatarLetter = ref('')
const userLevel = ref(0)
const ipRegion = ref('')
const bio = ref('')

function initUserInfo() {
  // 优先用启动页预热好的数据
  if (userStore.username) {
    username.value = userStore.username
    avatarLetter.value = (userStore.avatarLetter || userStore.username.charAt(0)).toUpperCase()
    if (userStore.avatarUrl) avatarSrc.value = userStore.avatarUrl
  }

  // 兜底：从 JWT 解析用户名
  const token = getAccessToken()
  if (!username.value && token) {
    const decoded = decodeToken(token)
    if (decoded?.sub) {
      username.value = decoded.sub
      avatarLetter.value = decoded.sub.charAt(0).toUpperCase()
    }
  }

  // 拉取资料：头像 + 等级 + IP属地 + 个人简介
  fetchAvatar()
}

async function fetchAvatar() {
  try {
    const response = await api.get('/profile')
    if (!response.ok) return
    const profile = await response.json()
    if (profile?.avatar) {
      const url = buildAvatarUrl(profile.avatar)
      avatarSrc.value = url
      userStore.setAvatar(url)
    }
    if (profile?.level != null) userLevel.value = Number(profile.level) || 0
    if (profile?.ipRegion) ipRegion.value = profile.ipRegion
    if (profile?.bio) bio.value = profile.bio
  } catch (error) {
    console.warn('[AppMain] 获取头像失败:', error)
  }
}

function onAvatarError() {
  avatarSrc.value = ''
  userStore.setAvatar('')
}

/* ============================================================
 * 单栏切换（双栏布局的移动端适配）
 * ============================================================ */

/* ============================================================
 * Tab 切换
 * ============================================================ */

function switchTab(key) {
  if (activeTab.value === key) {
    // 重复点当前 Tab：滚回顶部（IM 的通用交互约定）
    return
  }
  activeTab.value = key
  closeDrawer()
}

/* ============================================================
 * 侧边抽屉
 * ============================================================ */

const drawerOpen = ref(false)

const drawerMenu = [
  {
    key: 'profile',
    label: '个人中心',
    icon: 'fas fa-address-card',
    color: 'linear-gradient(135deg,#4299e1,#3182ce)',
  },
  {
    key: 'permissions',
    label: '权限管理',
    icon: 'fas fa-shield-alt',
    color: 'linear-gradient(135deg,#10b981,#059669)',
  },
  {
    key: 'tokenAuth',
    label: '令牌授权',
    icon: 'fas fa-exchange-alt',
    color: 'linear-gradient(135deg,#8b5cf6,#7c3aed)',
  },
  {
    key: 'voice',
    label: '语音通话',
    icon: 'fas fa-phone',
    color: 'linear-gradient(135deg,#4299e1,#3182ce)',
  },
]

function openDrawer() {
  drawerOpen.value = true
}

function closeDrawer() {
  drawerOpen.value = false
}

/** 个人中心是否打开（抽屉「个人中心」项进入，全屏覆盖） */
const showProfile = ref(false)

function openProfile() {
  showProfile.value = true
  closeDrawer()
}

/** 权限管理是否打开（抽屉「权限管理」项进入，全屏覆盖） */
const showPermissions = ref(false)

function openPermissions() {
  showPermissions.value = true
  closeDrawer()
}

/** 令牌授权是否打开（抽屉「令牌授权」项进入，内容区渲染） */
const showTokenAuth = ref(false)

function openTokenAuth() {
  showTokenAuth.value = true
  closeDrawer()
}

/** 语音通话是否打开（抽屉「语音通话」项进入，内容区渲染） */
const showPhone = ref(false)

function openPhone() {
  showPhone.value = true
  closeDrawer()
}

/** 修改密码是否打开（个人中心「修改密码」进入，整页替换内容区） */
const showChangePwd = ref(false)

function openChangePwd() {
  // 替换个人中心，而不是叠在其上层
  showProfile.value = false
  showChangePwd.value = true
}

function handleDrawerItem(item) {
  if (item.disabled) {
    showToast(`${item.label} 功能开发中`)
    return
  }

  if (item.key === 'profile') {
    openProfile()
    return
  }

  if (item.key === 'permissions') {
    openPermissions()
    return
  }

  if (item.key === 'tokenAuth') {
    openTokenAuth()
    return
  }

  if (item.key === 'voice') {
    openPhone()
    return
  }

  // 这些页面在 Web 端都有，但桌面上是宽屏布局，
  // APP 端尚未逐页适配，先给出明确反馈而不是跳到不可用页面。
  const adapted = []
  if (!adapted.includes(item.key)) {
    showToast(`${item.label} 正在适配移动端`)
    return
  }
}

/* ============================================================
 * 退出登录 / 被顶号
 * ============================================================ */

const loggingOut = ref(false)

const confirmDialog = ref({
  visible: false,
  title: '',
  desc: '',
  icon: 'fas fa-question',
  confirmText: '确定',
  danger: false,
  single: false,
  onConfirm: () => {},
})

function closeConfirm() {
  confirmDialog.value.visible = false
}

function showConfirm(options) {
  confirmDialog.value = { ...confirmDialog.value, visible: true, ...options }
}

/**
 * 退出登录
 *
 * 修复点（原实现只做了 clearTokens + clearAppSession，漏掉的都会导致
 * 「退出了但还留着登录态」）：
 *
 *   1. 先调后端 /users/logout
 *      - 后端需要 X-Username 头，由 api-client 从内存 token 里取；
 *        所以必须在 clearTokens **之前** 调用，否则拿不到用户名，
 *        服务端的 EIM token 与 Redis 在线键都不会被清。
 *      - 该接口同时下发清除 refreshToken Cookie 的响应头。
 *   2. resetPrivateStatus() 清空私聊未读总角标
 *      - 未读数属于上一个账号，必须先清干净
 *   3. clearTokens()   清内存 accessToken（并二次兜底清 Cookie）
 *   4. clearDeviceId() 清设备标识 —— 原实现完全漏了这一步，
 *      下次登录若复用旧 deviceId，validateDevice 会立刻误判顶号。
 *   5. clearAppSession() 清本地登录标记，防止冷启动被当作已登录
 *   6. 清空 Pinia 用户状态，避免下次进主界面闪现上一个账号的信息
 *
 * 注：APP 端不初始化 MessagePopup（那是 web / electron 端的通知弹窗），
 * 所以这里不需要再关闭弹窗 WebSocket。
 */
async function doLogout() {
  loggingOut.value = true
  closeConfirm()
  closeDrawer()

  try {
    // 必须在清 token 之前调用（接口依赖 X-Username）
    await api.post('/users/logout')
  } catch (error) {
    // 后端不可达也要继续本地清理，否则用户会卡在已登录界面
    console.warn('[AppMain] 服务端登出失败，继续本地清理:', error)
  }

  // 重置私聊/群聊未读总角标（缓存里的未读数属于上一个账号，先清干净）。
  // 私聊、群聊组件自身具备 WS 与云端拉取，重新登录进入主界面时会重建连接并重拉会话。
  resetPrivateStatus()
  resetGroupStatus()

  await clearTokens()
  clearDeviceId()
  clearAppSession()

  userStore.setUserInfo('', '', '')
  userStore.setAvatar('')
  userStore.setPreloaded(false)

  // 回到第一个 Tab，避免下次登录进来还停在上次的页签
  activeTab.value = 'private'
  loggingOut.value = false
  router.replace('/app/login')
}

function handleLogout() {
  showConfirm({
    title: '退出登录',
    desc: '退出后将无法接收消息通知，确定要退出当前账号吗？',
    icon: 'fas fa-power-off',
    confirmText: '退出登录',
    danger: true,
    onConfirm: doLogout,
  })
}

function handleForceLogout() {
  showConfirm({
    title: '账号已在其他设备登录',
    desc: '当前设备已被强制下线，请重新登录。',
    icon: 'fas fa-triangle-exclamation',
    confirmText: '重新登录',
    danger: true,
    single: true,
    onConfirm: doLogout,
  })
}

/* ============================================================
 * 轻提示
 * ============================================================ */

const toast = ref({ visible: false, text: '', type: 'info' })
let toastTimer = null

function showToast(text, type = 'info') {
  toast.value = { visible: true, text, type }
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toast.value.visible = false
  }, 2000)
}

/* ============================================================
 * 提供给复用页面的上下文
 *
 * 群聊 / 语音通话 / 联系人三个 Tab 目前仍复用 Web 端页面，
 * 它们通过 inject 拿这些键。
 * ContactsAndGroups 的 inject('navigateTo') 没有默认值，
 * 缺失时会直接抛 "injection not found"，所以必须提供。
 *
 * 私聊已改为 APP 端独立组件，不再依赖这些上下文。
 * ============================================================ */

/** 群聊目标：由「联系人」页点群组后写入 */
const chatTargetGroupName = ref(null)

/**
 * 跨页跳转入口（供复用的 Web 端页面调用）
 *
 * 参数格式与 Web 端 MainLayout 保持一致，这样复用的页面代码不用改。
 */
function navigateTo(key, params) {
  if (key === 'private-chat') {
    // 从联系人页点好友：写入目标用户名，切到私聊 Tab。
    // AppPrivateChat 组件会 watch chatTargetUser + contacts 自动打开对应会话。
    const username = params?.user
    if (!username) {
      showToast('未找到该好友')
      return
    }
    chatTargetUser.value = username
    switchTab('private')
    return
  }

  if (key === 'group-chat') {
    if (params?.groupName) chatTargetGroupName.value = params.groupName
    switchTab('group')
    return
  }

  if (key === 'profile') {
    showToast('个人中心正在适配移动端')
    return
  }

  // 其余（服务中心、AI 对话等）APP 端暂未适配
  showToast('该功能正在适配移动端')
}

provide('navigateTo', navigateTo)
provide('chatTargetGroupName', chatTargetGroupName)
provide('profileTargetUser', ref(null))
provide('chatTargetUser', chatTargetUser)

/* ============================================================
 * 生命周期
 * ============================================================ */

/** APP 壳标记：app-mobile.css 里所有覆盖都挂在 html.app-shell 下 */
function applyShellClass() {
  if (isAndroidApp()) {
    document.documentElement.classList.add('app-shell')
  }
}

function removeShellClass() {
  document.documentElement.classList.remove('app-shell')
}

/** 应用被顶号时由 App.vue 派发的全局事件 */
const AUTH_EXPIRED_EVENT = 'eim:auth-expired'

function onAuthExpired(e) {
  console.warn('[AppMain] 会话失效:', e?.detail?.reason)
  // 统一提示后走登出清理
  handleForceLogout()
}

/** 回到前台：补一次设备校验，发现被顶号立即提示 */
async function checkDeviceOnForeground() {
  const dId = ensureDeviceId()
  if (!dId) return
  try {
    const response = await api.post('/users/validateDevice', { deviceId: dId })
    if (!response?.ok) return
    const data = await response.json()
    if (data.valid === false) {
      handleForceLogout()
    }
  } catch (error) {
    console.warn('[AppMain] 设备校验失败:', error)
  }
}

let offForeground = null
let offBackKey = null

/**
 * 返回键处理：按「层级从内到外」逐层退出
 *   1. 权限管理打开 → 关闭权限管理
 *   2. 个人中心打开 → 关闭个人中心
 *   3. 抽屉打开 → 关掉抽屉
 *   4. 私聊 Tab 停留在聊天视图 → 退回列表（AppPrivateChat.goBack）
 *   5. 群聊 Tab 停留在聊天视图 → 退回列表（AppGroupChat.goBack）
 *   6. 都不是 → 返回 false，交还原生走历史回退 / 退出 App
 *
 * 不处理这条链路的话，用户在聊天里按返回会直接退出应用。
 */
function handleBack() {
  if (showChangePwd.value) {
    showChangePwd.value = false
    return true
  }
  if (showProfile.value) {
    showProfile.value = false
    return true
  }
  if (showPermissions.value) {
    showPermissions.value = false
    return true
  }
  if (showTokenAuth.value) {
    showTokenAuth.value = false
    return true
  }
  if (showPhone.value) {
    showPhone.value = false
    return true
  }
  if (drawerOpen.value) {
    closeDrawer()
    return true
  }
  if (activeTab.value === 'private' && privateRef.value?.goBack?.()) {
    return true
  }
  if (activeTab.value === 'group' && groupRef.value?.goBack?.()) {
    return true
  }
  return false
}

onMounted(() => {
  document.body.style.overflow = 'hidden'
  applyShellClass()
  initUserInfo()

  window.addEventListener(AUTH_EXPIRED_EVENT, onAuthExpired)

  // 注册到生命周期桥，原生 onBackPressed 会通过 evaluateJavascript 调用
  offBackKey = onBackKey(handleBack)

  // 回前台：补设备校验
  //（私聊 WS 由 AppPrivateChat 组件自身通过 onForeground 重建，这里不用管）
  offForeground = onForeground(() => {
    checkDeviceOnForeground()
  })

  // 浏览器 back / 手势返回也走同一套逻辑
  window.addEventListener('popstate', handleBack)
})

onUnmounted(() => {
  document.body.style.overflow = ''
  removeShellClass()
  window.removeEventListener(AUTH_EXPIRED_EVENT, onAuthExpired)
  window.removeEventListener('popstate', handleBack)
  if (offForeground) offForeground()
  if (offBackKey) offBackKey()
  if (toastTimer) clearTimeout(toastTimer)
  closeDrawer()
  // 私聊 WS 由 AppPrivateChat 组件自身的 onUnmounted 关闭，不需在此处理。
  // 退出登录路径由 doLogout() 显式 resetPrivateStatus()。
})

// 离开主界面时确保不残留状态类
watch(activeTab, () => {
  closeDrawer()
})
</script>

<style scoped>
/* ============================================================
 * 外壳布局
 * ============================================================ */
.app-shell {
  position: fixed;
  inset: 0;
  display: flex;
  flex-direction: column;
  background: #f0f2f5;
  /* 顶部状态栏避让 */
  padding-top: env(safe-area-inset-top, 0px);
  overflow: hidden;
}

/* 底部 Tab 栏高度（含安全区），供内容区计算 */
:root {
  --app-tabbar-h: 56px;
}

/* ============================================================
 * 顶栏
 * ============================================================ */
.app-header {
  flex: 0 0 auto;
  height: 52px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 12px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.04);
  z-index: 20;
}

.header-avatar {
  position: relative;
  width: 34px;
  height: 34px;
  flex: 0 0 34px;
  border-radius: 50%;
  border: none;
  padding: 0;
  overflow: visible;
  background: linear-gradient(135deg, #4299e1, #3182ce);
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
}
.header-avatar:active {
  opacity: 0.8;
}
.header-avatar-img {
  width: 100%;
  height: 100%;
  border-radius: 50%;
  object-fit: cover;
}
.header-avatar-letter {
  font-size: 14px;
  font-weight: 700;
  color: #fff;
}
/* 在线小绿点 */
.header-avatar-dot {
  position: absolute;
  right: 0;
  bottom: 0;
  width: 9px;
  height: 9px;
  border-radius: 50%;
  background: #22c55e;
  border: 1.5px solid #fff;
}

.header-title {
  flex: 1;
  margin: 0;
  font-size: 16px;
  font-weight: 700;
  color: #1f2d3d;
  text-align: left;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* ============================================================
 * 内容区
 * ============================================================ */
.app-body {
  flex: 1;
  min-height: 0;
  position: relative;
  overflow: hidden;
  display: flex;
  /* 底部 Tab 栏占位 */
  padding-bottom: calc(56px + env(safe-area-inset-bottom, 0px));
}

.app-page {
  flex: 1;
  min-width: 0;
  min-height: 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}

/* 让内部页面撑满可用高度 */
.app-page > :deep(*) {
  flex: 1;
  min-height: 0;
}

/* ============================================================
 * 底部 Tab 栏
 * ============================================================ */
.app-tabbar {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 30;
  display: flex;
  align-items: stretch;
  height: calc(56px + env(safe-area-inset-bottom, 0px));
  padding-bottom: env(safe-area-inset-bottom, 0px);
  background: rgba(255, 255, 255, 0.96);
  backdrop-filter: blur(12px);
  border-top: 1px solid #eef2f7;
}

.tabbar-item {
  position: relative;
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 3px;
  border: none;
  background: transparent;
  color: #94a3b8;
  cursor: pointer;
  padding: 0;
  transition: color 0.15s ease;
}
.tabbar-item i {
  font-size: 17px;
  transition: transform 0.15s ease;
}
.tabbar-item.is-active {
  color: #2563eb;
}
.tabbar-item.is-active i {
  transform: translateY(-1px);
}
.tabbar-label {
  font-size: 10px;
  font-weight: 500;
  letter-spacing: 0.2px;
}
.tabbar-badge {
  position: absolute;
  top: 6px;
  left: 50%;
  margin-left: 6px;
  min-width: 15px;
  height: 15px;
  padding: 0 4px;
  border-radius: 8px;
  background: #ef4444;
  color: #fff;
  font-size: 9px;
  font-weight: 700;
  line-height: 15px;
  text-align: center;
  box-sizing: border-box;
}

/* ============================================================
 * 侧边抽屉
 * ============================================================ */
.drawer-mask {
  position: fixed;
  inset: 0;
  z-index: 100;
  background: rgba(15, 23, 42, 0.42);
}

.drawer {
  position: fixed;
  top: 0;
  left: 0;
  bottom: 0;
  z-index: 101;
  width: 76%;
  max-width: 300px;
  display: flex;
  flex-direction: column;
  background: #f8fafc;
  box-shadow: 4px 0 24px rgba(15, 23, 42, 0.18);
  padding-top: env(safe-area-inset-top, 0px);
  padding-bottom: env(safe-area-inset-bottom, 0px);
}

/* 抽屉头部 */
.drawer-head {
  position: relative;
  flex: 0 0 auto;
  padding: 26px 18px 20px;
  overflow: hidden;
}
.drawer-head-bg {
  position: absolute;
  inset: 0;
  background: linear-gradient(135deg, #2563eb 0%, #4299e1 50%, #38bdf8 100%);
}
.drawer-head-bg::after {
  content: '';
  position: absolute;
  right: -40px;
  bottom: -60px;
  width: 160px;
  height: 160px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.12);
}
.drawer-user {
  position: relative;
  display: flex;
  align-items: center;
  gap: 12px;
}
.drawer-avatar {
  width: 54px;
  height: 54px;
  flex: 0 0 54px;
  border-radius: 50%;
  overflow: hidden;
  background: rgba(255, 255, 255, 0.25);
  border: 2px solid rgba(255, 255, 255, 0.6);
  display: flex;
  align-items: center;
  justify-content: center;
}
.drawer-avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.drawer-avatar-letter {
  font-size: 21px;
  font-weight: 700;
  color: #fff;
}
.drawer-user-meta {
  min-width: 0;
}
.drawer-user-name {
  font-size: 16px;
  font-weight: 700;
  color: #fff;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.drawer-user-tags {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 4px;
  flex-wrap: wrap;
}
.drawer-user-tag {
  padding: 1px 8px;
  font-size: 10px;
  font-weight: 700;
  color: #fff;
  background: linear-gradient(135deg, #ffd700, #ff9f43);
  border-radius: 999px;
  letter-spacing: 0.5px;
}
.drawer-user-ip {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: 11px;
  color: rgba(255, 255, 255, 0.85);
}
.drawer-user-ip i {
  font-size: 9px;
}
.drawer-user-bio {
  margin: 6px 0 0;
  font-size: 11px;
  line-height: 1.5;
  color: rgba(255, 255, 255, 0.78);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  word-break: break-word;
}

/* 抽屉菜单 */
.drawer-menu {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
  padding: 8px 0;
  background: #fff;
}
.drawer-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 18px;
  border: none;
  background: transparent;
  cursor: pointer;
  text-align: left;
}
.drawer-item:active {
  background: #f1f5f9;
}
.drawer-item-icon {
  width: 30px;
  height: 30px;
  flex: 0 0 30px;
  border-radius: 9px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-size: 13px;
}
.drawer-item-label {
  flex: 1;
  font-size: 14.5px;
  color: #1f2d3d;
}
.drawer-item-tip {
  font-size: 11px;
  color: #94a3b8;
}
.drawer-item-arrow {
  font-size: 11px;
  color: #cbd5e1;
}

/* 抽屉底部 */
.drawer-foot {
  flex: 0 0 auto;
  padding: 12px 16px;
  background: #fff;
  border-top: 1px solid #eef2f7;
}
.drawer-logout {
  width: 100%;
  height: 42px;
  border-radius: 12px;
  border: 1px solid #fecaca;
  background: #fef2f2;
  color: #dc2626;
  font-size: 14px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  cursor: pointer;
}
.drawer-logout:active {
  background: #fee2e2;
}

/* ============================================================
 * 确认弹窗
 * ============================================================ */
.modal-mask {
  position: fixed;
  inset: 0;
  z-index: 200;
  background: rgba(15, 23, 42, 0.5);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 32px;
}
.modal-card {
  width: 100%;
  max-width: 300px;
  background: #fff;
  border-radius: 18px;
  padding: 24px 20px 18px;
  text-align: center;
  box-shadow: 0 20px 50px rgba(15, 23, 42, 0.22);
}
.modal-icon {
  width: 50px;
  height: 50px;
  margin: 0 auto 12px;
  border-radius: 50%;
  background: #eff6ff;
  color: #2563eb;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
}
.modal-icon.is-danger {
  background: #fef2f2;
  color: #dc2626;
}
.modal-title {
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 700;
  color: #1f2d3d;
}
.modal-desc {
  margin: 0 0 20px;
  font-size: 13px;
  line-height: 1.6;
  color: #64748b;
}
.modal-actions {
  display: flex;
  gap: 10px;
}
.modal-btn {
  flex: 1;
  height: 42px;
  border-radius: 12px;
  border: 1px solid #e2e8f0;
  background: #fff;
  color: #475569;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
}
.modal-btn:active {
  background: #f8fafc;
}
.modal-btn.is-primary {
  border-color: #2563eb;
  background: #2563eb;
  color: #fff;
}
.modal-btn.is-primary.is-danger {
  border-color: #dc2626;
  background: #dc2626;
}

/* ============================================================
 * 退出遮罩 / 轻提示
 * ============================================================ */
.logging-out {
  position: fixed;
  inset: 0;
  z-index: 300;
  background: rgba(248, 250, 252, 0.92);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 14px;
  font-size: 13px;
  color: #64748b;
}
.logging-out-spinner {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  border: 3px solid #dbeafe;
  border-top-color: #2563eb;
  animation: spin 0.8s linear infinite;
}
@keyframes spin {
  to {
    transform: rotate(360deg);
  }
}

.app-toast {
  position: fixed;
  left: 50%;
  bottom: calc(84px + env(safe-area-inset-bottom, 0px));
  transform: translateX(-50%);
  z-index: 400;
  max-width: 78%;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 16px;
  border-radius: 999px;
  background: rgba(30, 41, 59, 0.92);
  color: #fff;
  font-size: 13px;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.24);
}
.app-toast.is-error {
  background: rgba(185, 28, 28, 0.94);
}

/* ============================================================
 * 过渡动画
 * ============================================================ */
.drawer-fade-enter-active,
.drawer-fade-leave-active {
  transition: opacity 0.22s ease;
}
.drawer-fade-enter-from,
.drawer-fade-leave-to {
  opacity: 0;
}

.drawer-slide-enter-active,
.drawer-slide-leave-active {
  transition: transform 0.26s cubic-bezier(0.4, 0, 0.2, 1);
}
.drawer-slide-enter-from,
.drawer-slide-leave-to {
  transform: translateX(-100%);
}

.toast-enter-active,
.toast-leave-active {
  transition: opacity 0.2s ease, transform 0.2s ease;
}
.toast-enter-from,
.toast-leave-to {
  opacity: 0;
  transform: translateX(-50%) translateY(8px);
}
</style>