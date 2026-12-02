<template>
  <div class="admin-shell">
    <!-- 全局提示 -->
    <div class="adm-toast" :class="{ show: toastVisible, error: toastError }">
      <i class="fas fa-circle-info"></i>
      {{ toastMessage }}
    </div>

    <!-- 退出确认弹窗 -->
    <div class="adm-modal-overlay" :class="{ show: showLogoutConfirm }">
      <div class="adm-modal sm">
        <div class="adm-modal-head">
          <h3>确认退出</h3>
          <button class="adm-modal-close" @click="showLogoutConfirm = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <p class="adm-modal-message">您确定要退出控制台面板吗？</p>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" @click="showLogoutConfirm = false">取消</button>
          <button class="adm-btn adm-btn-danger" @click="handleLogout">确定退出</button>
        </div>
      </div>
    </div>

    <aside class="admin-sidebar">
      <div class="admin-brand">
        <span class="admin-brand-mark"><i class="fas fa-gauge-high"></i></span>
        <div class="admin-brand-text">
          <h2>EIM控制台面板</h2>
          <p>高效、简便、审计</p>
        </div>
      </div>

      <nav class="admin-nav">
        <div
          v-for="(item, index) in visibleNavItems"
          :key="item.key"
          class="admin-nav-item"
          :class="{ active: currentPage === item.key }"
          :style="{ '--i': index }"
          @click="switchPage(item)"
        >
          <i :class="item.icon"></i>
          <span>{{ item.label }}</span>
        </div>
        <div v-if="adminMenus !== null && visibleNavItems.length === 0" class="admin-nav-item">
          <i class="fas fa-lock"></i>
          <span>暂无可访问菜单</span>
        </div>
        <div class="admin-nav-item admin-nav-logout" @click="showLogoutConfirm = true">
          <i class="fas fa-sign-out-alt"></i>
          <span>退出控制台</span>
        </div>
      </nav>
    </aside>

    <div class="admin-main">
      <header class="admin-header">
        <h1 class="admin-page-title">{{ currentPageTitle }}</h1>
        <div class="admin-time">
          <span class="admin-chip">{{ dateStr }}</span>
          <span class="admin-chip">{{ weekdayStr }}</span>
          <span class="admin-chip clock">
            <span class="admin-live-dot"></span>
            {{ timeStr }}
          </span>
        </div>
      </header>

      <div class="admin-content-area">
        <transition name="adm-view" appear>
          <component
            v-if="currentPageItem?.type === 'vue'"
            :is="currentPageItem.component"
            :key="currentPageItem.key"
          />
          <div class="admin-iframe-container" v-else>
            <div class="adm-loading" v-if="iframeLoading">
              <span class="adm-spinner"></span>
              <span>页面加载中...</span>
            </div>
            <iframe
              ref="contentFrameRef"
              :src="currentIframeSrc"
              frameborder="0"
              @load="onIframeLoad"
              @error="onIframeError"
            ></iframe>
          </div>
        </transition>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, defineAsyncComponent } from 'vue'
import { useRouter } from 'vue-router'
import { getAdminProfile } from '@/api/admin/AdminLayout.js'
import { getAccessToken, ensureAccessToken, clearTokens } from '@/js/common/token-manager.js'

const router = useRouter()

/**
 * 管理页按需加载：与 MainLayout 保持一致。
 * 此前 12 个页面全部静态 import，会被打进同一个 AdminLayout chunk；
 * 其中 AdminDashboard 还静态引入 chart.js（约 374 kB），导致进入后台
 * 无论看哪个页面都要全量下载。改为异步组件后，每个页面独立成 chunk，
 * 点开时才拉取，chart.js 也随之只在打开「数据统计」时加载。
 * 模板里的 <component :is> 与 switchPage / visibleNavItems 逻辑均无需改动。
 */
const navItems = [
  { key: 'server-monitor', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminServerMonitor.vue')), icon: 'fas fa-heartbeat', label: '服务监控' },
  { key: 'dashboard', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminDashboard.vue')), icon: 'fas fa-chart-line', label: '数据统计' },
  { key: 'employee-management', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminUserManagement.vue')), icon: 'fas fa-users', label: '用户管理' },
  { key: 'admin-jb', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminReportManagement.vue')), icon: 'fas fa-exclamation-triangle', label: '举报处理' },
  { key: 'group-management', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminGroupManagement.vue')), icon: 'fas fa-comments', label: '群聊管理' },
  { key: 'plaza-management', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminPlazaManagement.vue')), icon: 'fas fa-globe', label: '广场管理' },
  { key: 'announcement-management', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminAnnouncementManagement.vue')), icon: 'fas fa-bullhorn', label: '公告管理' },
  { key: 'ip-blacklist', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminIpBlacklist.vue')), icon: 'fas fa-ban', label: 'IP黑名单' },
  { key: 'sensitive-words', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminSensitiveWordManagement.vue')), icon: 'fas fa-filter', label: '敏感词管理' },
  { key: 'oss-files', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminOssFileManagement.vue')), icon: 'fas fa-folder-open', label: 'OSS 文件管理' },
  { key: 'client-package', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminClientPackageManagement.vue')), icon: 'fas fa-box-open', label: '安装包管理' },
  { key: 'ai-roles', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminAiRoleManagement.vue')), icon: 'fas fa-wand-magic-sparkles', label: 'AI 角色管理' },
  { key: 'ai-models', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminAiModelManagement.vue')), icon: 'fas fa-microchip', label: 'AI 模型管理' },
  { key: 'menu-management', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminMenuManagement.vue')), icon: 'fas fa-sitemap', label: '菜单管理' },
  { key: 'admin-account', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminAccountManagement.vue')), icon: 'fas fa-user-shield', label: '管理员管理' },
  { key: 'admin-permission', type: 'vue', component: defineAsyncComponent(() => import('@/views/admin/management/AdminPermissionManagement.vue')), icon: 'fas fa-key', label: '权限配置' },
]

/**
 * 当前管理员的菜单，来自 /api/admin/me；null 表示尚未加载。
 * label / icon / 顺序都以接口为准，菜单管理页的修改刷新后生效。
 */
const adminMenus = ref(null)

const visibleNavItems = computed(() => {
  if (adminMenus.value === null) return []
  return adminMenus.value
    .map(menu => {
      const item = navItems.find(entry => entry.key === menu.menuCode)
      if (!item) return null
      return {
        ...item,
        label: menu.menuName || item.label,
        icon: menu.icon || item.icon
      }
    })
    .filter(Boolean)
})

const currentPageItem = computed(() => {
  return visibleNavItems.value.find(item => item.key === currentPage.value) || null
})

const currentPage = ref('server-monitor')
const currentPageTitle = ref('服务监控')
const currentIframeSrc = ref('')
const iframeLoading = ref(false)
const contentFrameRef = ref(null)
const showLogoutConfirm = ref(false)

const toastVisible = ref(false)
const toastError = ref(false)
const toastMessage = ref('')
let toastTimer = null

const dateStr = ref('')
const timeStr = ref('')
const weekdayStr = ref('')
let timeInterval = null

const weekdays = ['星期日', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六']

function updateTime() {
  const now = new Date()

  dateStr.value = now.toLocaleDateString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit'
  })

  timeStr.value = now.toLocaleTimeString('zh-CN', {
    hour12: false,
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit'
  })

  weekdayStr.value = weekdays[now.getDay()]
}

function getBaseUrl() {
  return `https://${window.location.hostname}:8443`
}

function switchPage(item) {
  currentPage.value = item.key
  currentPageTitle.value = item.label

  if (item.type === 'vue') {
    iframeLoading.value = false
    currentIframeSrc.value = ''
    return
  }

  iframeLoading.value = true
  const baseUrl = getBaseUrl()
  currentIframeSrc.value = `${baseUrl}/${item.page}`
}

function onIframeLoad() {
  iframeLoading.value = false
}

function onIframeError() {
  iframeLoading.value = false
  showToast('页面加载失败，请重试', true)
}

function showToast(message, isError = false) {
  if (toastTimer) clearTimeout(toastTimer)

  toastMessage.value = message
  toastError.value = isError
  toastVisible.value = true

  toastTimer = setTimeout(() => {
    toastVisible.value = false
  }, 3000)
}

/**
 * 退出控制台：桌面端必须走主进程回到账号列表
 * ------------------------------------------------------------
 * 不能只 router.push('/admin-login')：控制台窗口是「账号窗口 + kind=console」，
 * 一旦把它的页面切到登录页，主进程仍认为它是该账号的控制台窗口，
 * 之后在账号列表点这个账号会被误判为「窗口已存在」而只 show()，
 * 结果既不开新窗口也不进主界面——表现就是点了没反应。
 */
async function exitAdmin() {
  await clearTokens()
  const eapi = window.electronAPI
  if (eapi && eapi.backToSelector) {
    try {
      await eapi.backToSelector()
      return
    } catch (e) {
      console.error('[控制台] 返回账号列表失败:', e)
    }
  }
  router.push('/admin-login')
}

async function checkAdminLogin() {
  let token = getAccessToken()
  if (!token) {
    // 内存无 token（页面刷新）：用 HttpOnly Cookie 静默续期，失败则回登录页
    token = await ensureAccessToken()
    if (!token) {
      await exitAdmin()
      return false
    }
  }
  try {
    const payload = JSON.parse(atob(token.split('.')[1]))
    const exp = payload.exp * 1000
    if (Date.now() >= exp) {
      await exitAdmin()
      return false
    }
  } catch (e) {
    await exitAdmin()
    return false
  }
  return true
}

async function handleLogout() {
  showLogoutConfirm.value = false
  await exitAdmin()
}

function handleIframeMessage(event) {
  if (event.data && event.data.type === 'showToast') {
    showToast(event.data.message, event.data.isError)
  }
}

/**
 * 决定默认展示页：优先「服务监控」；若当前管理员没有该菜单权限，
 * 则退而取其拥有权限的第一个页面（列表顺序即后端返回的 sort 顺序）。
 */
function initDefaultPage() {
  const items = visibleNavItems.value
  if (!items.length) return
  const monitor = items.find(item => item.key === 'server-monitor')
  switchPage(monitor || items[0])
}

/**
 * 加载当前管理员的菜单权限，侧边栏按 menuCode 过滤
 */
async function loadAdminProfile() {
  try {
    const profile = await getAdminProfile()
    adminMenus.value = profile.menus || []
  } catch (error) {
    adminMenus.value = []
    if (error.status === 401) {
      await exitAdmin()
      return
    }
    showToast(error.message || '加载管理员权限失败', true)
  }
}

onMounted(async () => {
  if (!(await checkAdminLogin())) return

  await loadAdminProfile()
  updateTime()
  initDefaultPage()

  timeInterval = setInterval(updateTime, 1000)

  window.addEventListener('message', handleIframeMessage)
})

onUnmounted(() => {
  if (timeInterval) clearInterval(timeInterval)
  if (toastTimer) clearTimeout(toastTimer)

  window.removeEventListener('message', handleIframeMessage)
})
</script>

<style>
@import '@/css/admin-ui.css';
</style>

<style scoped>
.admin-shell {
  display: flex;
  height: 100vh;
  overflow: hidden;
  background: var(--adm-bg);
  font-family: var(--adm-font);
}

/* ---------- 侧边栏 ---------- */
.admin-sidebar {
  width: 232px;
  flex: 0 0 232px;
  background: #fff;
  border-right: 1px solid var(--adm-line);
  display: flex;
  flex-direction: column;
  z-index: 10;
  animation: adm-fade 0.32s ease;
}

.admin-brand {
  height: 64px;
  flex: 0 0 64px;
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 0 18px;
  border-bottom: 1px solid var(--adm-line-2);
}

.admin-brand-mark {
  flex: 0 0 36px;
  width: 36px;
  height: 36px;
  border-radius: 11px;
  background: var(--adm-accent-soft);
  color: var(--adm-accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
  transition: transform 0.3s cubic-bezier(0.34, 1.4, 0.64, 1);
}

.admin-brand:hover .admin-brand-mark {
  transform: scale(1.06) rotate(-6deg);
}

.admin-brand-text h2 {
  margin: 0;
  font-size: 14.5px;
  font-weight: 600;
  color: var(--adm-text);
  letter-spacing: 0.2px;
}

.admin-brand-text p {
  margin: 2px 0 0;
  font-size: 11.5px;
  color: var(--adm-text-3);
}

.admin-nav {
  flex: 1;
  padding: 14px 12px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  overflow-y: auto;
  scrollbar-width: none;
}

.admin-nav::-webkit-scrollbar {
  width: 0;
  display: none;
}

.admin-nav-item {
  position: relative;
  display: flex;
  align-items: center;
  gap: 11px;
  height: 40px;
  padding: 0 12px;
  border-radius: 10px;
  color: var(--adm-text-2);
  font-size: 13.5px;
  cursor: pointer;
  white-space: nowrap;
  animation: adm-rise 0.4s cubic-bezier(0.22, 1, 0.36, 1) backwards;
  animation-delay: calc(var(--i, 0) * 45ms);
  transition: background 0.22s ease, color 0.22s ease, transform 0.22s ease;
}

.admin-nav-item i {
  flex: 0 0 18px;
  width: 18px;
  text-align: center;
  font-size: 14px;
  color: var(--adm-text-3);
  transition: color 0.22s ease, transform 0.28s cubic-bezier(0.34, 1.4, 0.64, 1);
}

.admin-nav-item:hover {
  background: var(--adm-line-2);
  color: var(--adm-text);
}

.admin-nav-item:hover i {
  color: var(--adm-text-2);
  transform: scale(1.1);
}

.admin-nav-item.active {
  background: var(--adm-accent-soft);
  color: var(--adm-accent);
  font-weight: 600;
}

.admin-nav-item.active i {
  color: var(--adm-accent);
}

/* 选中项左侧滑动指示条 */
.admin-nav-item.active::before {
  content: '';
  position: absolute;
  left: -12px;
  top: 50%;
  transform: translateY(-50%);
  width: 3px;
  height: 18px;
  border-radius: 0 3px 3px 0;
  background: var(--adm-accent);
  animation: adm-pop 0.3s cubic-bezier(0.22, 1, 0.36, 1);
}

.admin-nav-logout {
  margin-top: auto;
  color: var(--adm-text-3);
}

.admin-nav-logout:hover {
  background: #fff1f1;
  color: var(--adm-danger);
}

.admin-nav-logout:hover i {
  color: var(--adm-danger);
}

/* ---------- 主区域 ---------- */
.admin-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.admin-header {
  flex: 0 0 60px;
  height: 60px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 0 24px;
  background: #fff;
  border-bottom: 1px solid var(--adm-line);
  z-index: 5;
}

.admin-page-title {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
  color: var(--adm-text);
  letter-spacing: 0.2px;
}

.admin-time {
  display: flex;
  align-items: center;
  gap: 8px;
}

.admin-chip {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 5px 12px;
  border-radius: 999px;
  background: var(--adm-line-2);
  color: var(--adm-text-2);
  font-size: 12.5px;
  white-space: nowrap;
}

.admin-chip.clock {
  background: var(--adm-accent-soft);
  color: var(--adm-accent);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.admin-live-dot {
  position: relative;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--adm-accent);
}

.admin-live-dot::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: 50%;
  background: var(--adm-accent);
  animation: adm-breathe 1.9s ease-out infinite;
}

.admin-content-area {
  flex: 1;
  position: relative;
  overflow: hidden;
  background: var(--adm-bg);
}

.admin-iframe-container {
  width: 100%;
  height: 100%;
  position: relative;
  overflow: hidden;
  background: var(--adm-bg);
}

.admin-iframe-container iframe {
  width: 100%;
  height: 100%;
  border: none;
  display: block;
}

/* 页面切换过渡统一在 admin-ui.css 中定义（交叉淡入淡出，无空白帧） */

@media (max-width: 900px) {
  .admin-sidebar {
    width: 68px;
    flex-basis: 68px;
  }

  .admin-brand-text,
  .admin-nav-item span {
    display: none;
  }

  .admin-brand {
    justify-content: center;
    padding: 0;
  }

  .admin-nav-item {
    justify-content: center;
    padding: 0;
  }

  .admin-header {
    padding: 0 14px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .admin-sidebar,
  .admin-nav-item,
  .admin-nav-item.active::before,
  .admin-live-dot::after {
    animation-duration: 0.01ms !important;
    transition-duration: 0.01ms !important;
  }
}
</style>
