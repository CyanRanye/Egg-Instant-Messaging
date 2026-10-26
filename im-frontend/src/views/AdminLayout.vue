<template>
  <div class="admin-container">
    <div class="admin-toast" :class="{ show: toastVisible, error: toastError }">
      {{ toastMessage }}
    </div>

    <div class="admin-modal-overlay" :class="{ active: showLogoutConfirm }">
      <div class="admin-modal-content">
        <div class="admin-modal-title">确认退出</div>
        <div class="admin-modal-message">您确定要退出控制台面板吗？</div>
        <div class="admin-modal-buttons">
          <button class="admin-modal-btn cancel" @click="showLogoutConfirm = false">取消</button>
          <button class="admin-modal-btn confirm" @click="handleLogout">确定退出</button>
        </div>
      </div>
    </div>

    <div class="admin-sidebar">
      <div class="admin-sidebar-header">
        <h2>EIM控制台面板</h2>
        <p>高效、简便、审计</p>
      </div>
      <div class="admin-nav-menu">
        <div
          v-for="item in navItems"
          :key="item.key"
          class="admin-nav-item"
          :class="{ active: currentPage === item.key }"
          @click="switchPage(item)"
        >
          <i :class="item.icon"></i>
          <span>{{ item.label }}</span>
        </div>
        <div class="admin-nav-item admin-nav-logout" @click="showLogoutConfirm = true">
          <i class="fas fa-sign-out-alt"></i>
          <span>退出控制台</span>
        </div>
      </div>
    </div>

    <div class="admin-main-content">
      <div class="admin-header">
        <h1 class="admin-page-title">{{ currentPageTitle }}</h1>
        <div class="admin-time-display">
          <span class="admin-time-date">{{ dateStr }}</span>
          <span class="admin-time-clock">{{ timeStr }}</span>
          <span class="admin-time-weekday">{{ weekdayStr }}</span>
        </div>
      </div>

      <div class="admin-content-area">
        <component
          v-if="currentPageItem?.type === 'vue'"
          :is="currentPageItem.component"
          :key="currentPageItem.key"
        />
        <div class="admin-iframe-container" v-else>
          <div class="admin-iframe-loading" v-if="iframeLoading">
            <div class="admin-loading-spinner"></div>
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
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import AdminDashboard from '@/views/AdminDashboard.vue'
import AdminUserManagement from '@/views/AdminUserManagement.vue'
import AdminReportManagement from '@/views/AdminReportManagement.vue'
import AdminFeedbackManagement from '@/views/AdminFeedbackManagement.vue'
import AdminAnnouncementManagement from '@/views/AdminAnnouncementManagement.vue'
import AdminIpBlacklist from '@/views/AdminIpBlacklist.vue'
import AdminSensitiveWordManagement from '@/views/AdminSensitiveWordManagement.vue'
import AdminServerMonitor from '@/views/AdminServerMonitor.vue'
import { getAccessToken, ensureAccessToken, clearTokens } from '@/js/common/token-manager.js'

const router = useRouter()

const navItems = [
  { key: 'server-monitor', type: 'vue', component: AdminServerMonitor, icon: 'fas fa-heartbeat', label: '服务监控' },
  { key: 'dashboard', type: 'vue', component: AdminDashboard, icon: 'fas fa-chart-line', label: '数据统计' },
  { key: 'employee-management', type: 'vue', component: AdminUserManagement, icon: 'fas fa-users', label: '用户管理' },
  { key: 'admin-jb', type: 'vue', component: AdminReportManagement, icon: 'fas fa-exclamation-triangle', label: '举报处理' },
  { key: 'admin-yj', type: 'vue', component: AdminFeedbackManagement, icon: 'fas fa-comment-alt', label: '用户意见反馈' },
  { key: 'announcements', type: 'vue', component: AdminAnnouncementManagement, icon: 'fas fa-bullhorn', label: '公告管理' },
  { key: 'ip-blacklist', type: 'vue', component: AdminIpBlacklist, icon: 'fas fa-ban', label: 'IP黑名单' },
  { key: 'sensitive-words', type: 'vue', component: AdminSensitiveWordManagement, icon: 'fas fa-filter', label: '敏感词管理' },
]

const currentPageItem = computed(() => {
  return navItems.find(item => item.key === currentPage.value) || null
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

async function checkAdminLogin() {
  let token = getAccessToken()
  if (!token) {
    // 内存无 token（页面刷新）：用 HttpOnly Cookie 静默续期，失败则回登录页
    token = await ensureAccessToken()
    if (!token) {
      await clearTokens()
      router.push('/admin-login')
      return false
    }
  }
  try {
    const payload = JSON.parse(atob(token.split('.')[1]))
    const exp = payload.exp * 1000
    if (Date.now() >= exp) {
      await clearTokens()
      router.push('/admin-login')
      return false
    }
  } catch (e) {
    await clearTokens()
    router.push('/admin-login')
    return false
  }
  return true
}

async function handleLogout() {
  showLogoutConfirm.value = false
  await clearTokens()
  router.push('/admin-login')
}

function handleIframeMessage(event) {
  if (event.data && event.data.type === 'showToast') {
    showToast(event.data.message, event.data.isError)
  }
}

function initDefaultPage() {
  const defaultItem = navItems.find(item => item.key === 'server-monitor') || navItems[0]
  switchPage(defaultItem)
}

onMounted(async () => {
  if (!(await checkAdminLogin())) return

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

<style scoped>
.admin-container {
  display: flex;
  height: 100vh;
  overflow: hidden;
}

.admin-sidebar {
  width: 250px;
  min-width: 250px;
  background: #2c3e50;
  color: #fff;
  padding: 20px 0;
  display: flex;
  flex-direction: column;
  box-shadow: 2px 0 8px rgba(0, 0, 0, 0.15);
  z-index: 10;
}

.admin-sidebar-header {
  padding: 0 20px 20px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.1);
}

.admin-sidebar-header h2 {
  font-size: 20px;
  margin-bottom: 5px;
  color: #fff;
}

.admin-sidebar-header p {
  font-size: 12px;
  opacity: 0.7;
  color: rgba(255, 255, 255, 0.7);
}

.admin-nav-menu {
  margin-top: 20px;
  flex: 1;
}

.admin-nav-item {
  padding: 12px 20px;
  cursor: pointer;
  transition: background 0.3s;
  display: flex;
  align-items: center;
  color: rgba(255, 255, 255, 0.85);
  font-size: 15px;
}

.admin-nav-item:hover {
  background: #34495e;
}

.admin-nav-item.active {
  background: #3498db;
  color: #fff;
}

.admin-nav-item i {
  margin-right: 10px;
  font-size: 18px;
  width: 20px;
  text-align: center;
}

.admin-nav-logout {
  margin-top: auto;
  border-top: 1px solid rgba(255, 255, 255, 0.1);
  color: rgba(255, 255, 255, 0.7);
}

.admin-nav-logout:hover {
  background: rgba(231, 76, 60, 0.3);
}

.admin-main-content {
  flex: 1;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.admin-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 15px 20px;
  background: #fff;
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.1);
  z-index: 5;
}

.admin-page-title {
  font-size: 20px;
  margin: 0;
  color: #2c3e50;
  font-weight: 600;
}

.admin-time-display {
  display: flex;
  align-items: center;
  gap: 15px;
  font-size: 14px;
  color: #555;
}

.admin-time-date,
.admin-time-clock,
.admin-time-weekday {
  white-space: nowrap;
}

.admin-time-clock {
  font-family: 'Courier New', monospace;
  font-weight: 600;
  color: #2c3e50;
}

.admin-content-area {
  flex: 1;
  position: relative;
  overflow: hidden;
}

.admin-iframe-container {
  flex: 1;
  position: relative;
  overflow: hidden;
  background: #f5f5f5;
}

.admin-iframe-container iframe {
  width: 100%;
  height: 100%;
  border: none;
  display: block;
}

.admin-iframe-loading {
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: #f5f5f5;
  z-index: 5;
  gap: 12px;
  color: #64748b;
  font-size: 14px;
}

.admin-loading-spinner {
  width: 36px;
  height: 36px;
  border: 3px solid #e2e8f0;
  border-top-color: #3498db;
  border-radius: 50%;
  animation: admin-spin 0.8s linear infinite;
}

@keyframes admin-spin {
  to {
    transform: rotate(360deg);
  }
}

.admin-toast {
  position: fixed;
  top: 20px;
  right: 20px;
  padding: 15px 20px;
  background: #2ecc71;
  color: #fff;
  border-radius: 4px;
  box-shadow: 0 3px 10px rgba(0, 0, 0, 0.2);
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.3s, visibility 0.3s;
  z-index: 1100;
  font-size: 14px;
  max-width: 400px;
}

.admin-toast.show {
  opacity: 1;
  visibility: visible;
}

.admin-toast.error {
  background: #e74c3c;
}

.admin-modal-overlay {
  display: flex;
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background-color: rgba(0, 0, 0, 0.5);
  z-index: 1000;
  justify-content: center;
  align-items: center;
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.3s, visibility 0.3s;
}

.admin-modal-overlay.active {
  opacity: 1;
  visibility: visible;
}

.admin-modal-content {
  background-color: #fff;
  padding: 25px;
  border-radius: 8px;
  width: 400px;
  max-width: 90%;
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.2);
  transform: translateY(-20px);
  transition: transform 0.3s;
}

.admin-modal-overlay.active .admin-modal-content {
  transform: translateY(0);
}

.admin-modal-title {
  font-size: 18px;
  font-weight: 700;
  margin-bottom: 15px;
  color: #2c3e50;
}

.admin-modal-message {
  margin-bottom: 20px;
  color: #555;
  line-height: 1.6;
}

.admin-modal-buttons {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.admin-modal-btn {
  padding: 8px 15px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-weight: 500;
  font-size: 14px;
  transition: all 0.3s;
}

.admin-modal-btn.cancel {
  background-color: #ecf0f1;
  color: #333;
}

.admin-modal-btn.cancel:hover {
  background-color: #dfe6e9;
}

.admin-modal-btn.confirm {
  background-color: #e74c3c;
  color: #fff;
}

.admin-modal-btn.confirm:hover {
  background-color: #c0392b;
}
</style>