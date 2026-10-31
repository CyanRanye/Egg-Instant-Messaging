<template>
  <div class="voice-call-page">
    <!-- 顶部导航 -->
    <div class="vc-header">
      <div class="header-left">
        <div class="logo-icon">
          <i class="fas fa-phone-alt"></i>
        </div>
        <div class="header-title">
          <h1>语音通话</h1>
          <span class="header-subtitle">高品质实时语音通话服务</span>
        </div>
      </div>
      <div class="header-right">
        <span class="conn-badge" :class="isWsConnected ? 'ok' : 'down'">
          <i class="fas fa-circle"></i>
          {{ wsBadgeText }}
        </span>
      </div>
    </div>

    <div class="vc-container">
      <!-- 侧边栏 -->
      <div class="vc-sidebar">
        <div class="search-box">
          <i class="fas fa-search"></i>
          <input
            type="text"
            v-model="contactSearch"
            placeholder="搜索联系人..."
          >
        </div>
        <div class="contact-list" @scroll="onContactListScroll">
          <div v-if="contactsLoading" class="no-contacts">
            <i class="fas fa-spinner fa-spin"></i> 加载中...
          </div>
          <div v-else-if="filteredContacts.length === 0" class="no-contacts">
            {{ contactSearch ? '未找到匹配的联系人' : '暂无联系人' }}
          </div>
          <div
            v-for="contact in filteredContacts"
            :key="contact.username"
            class="contact-item"
            :class="{
              active: selectedContact?.username === contact.username,
              'contact-offline': !contact.online
            }"
            @click="showCallConfirmDialog(contact)"
          >
            <div
              class="contact-avatar"
              :style="getAvatarStyle(contact.username)"
            >
              <template v-if="!avatarCache[contact.username]">
                {{ getAvatarLetter(contact) }}
              </template>
            </div>
            <div class="contact-info">
              <div class="contact-name">{{ contact.nickname || contact.username }}</div>
              <div class="contact-status" :class="contact.online ? 'online' : 'offline'">
                <span class="status-dot"></span>{{ contact.online ? '在线' : '离线' }}
              </div>
            </div>
          </div>
          <div v-if="contactsLoadingMore" class="no-contacts">
            <i class="fas fa-spinner fa-spin"></i> 加载更多...
          </div>
          <div
            v-else-if="contactsHasMore && !contactsLoading"
            class="no-contacts list-more"
            @click="loadMoreContacts"
          >
            加载更多
          </div>
        </div>
      </div>

      <!-- 主内容区 -->
      <div class="vc-main">
        <!-- 欢迎界面 -->
        <div v-if="!isCallLocked && !showNoMicWarning" class="welcome-screen">
          <h2>欢迎使用语音通话</h2>
          <p>高品质的实时语音通话服务，让沟通更简单、更高效。</p>
          <p>从左侧选择联系人开始通话，或查看以下功能特点：</p>

          <div class="features">
            <div class="feature-card">
              <i class="fas fa-microphone"></i>
              <h3>专业级音质</h3>
              <p>16kHz采样率 + Opus编解码<br>
                <span class="tech-tag">动态压缩</span>
                <span class="tech-tag">双滤波器降噪</span>
              </p>
            </div>
            <div class="feature-card">
              <i class="fas fa-wave-square"></i>
              <h3>智能音频优化</h3>
              <p>实时检测<span class="highlight">静音/削波</span><br>
                自动<span class="highlight">回声消除</span>和<span class="highlight">噪声抑制</span>
              </p>
            </div>
            <div class="feature-card">
              <i class="fas fa-bolt"></i>
              <h3>动态调整</h3>
              <p>实时根据网络调整码率<br>
                <span class="tech-tag">比特率自适应</span>
                <span class="tech-tag">ICE优化</span>
              </p>
            </div>
          </div>
        </div>

        <!-- 麦克风警告 -->
        <div v-if="showNoMicWarning" class="no-mic-warning">
          <i class="fas fa-microphone-slash"></i>
          <h3>麦克风初始化失败</h3>
          <p>{{ noMicWarningMessage }}</p>
          <p>您需要解决此问题后才能使用语音通话功能</p>
          <button class="retry-btn" @click="retryMicAccess">
            <i :class="isRetryingMic ? 'fas fa-spinner fa-spin' : 'fas fa-redo'"></i>
            {{ isRetryingMic ? '检查中...' : '重试' }}
          </button>
        </div>

        <!-- 通话界面由全局 VoiceCallOverlay 承载（见 MainLayout），此处只保留联系人侧栏 -->
      </div>
    </div>

    <!-- 来电弹窗由全局 VoiceCallOverlay 承载，任意页面均可弹出 -->

    <!-- 呼叫确认弹窗 -->
    <div v-if="showCallConfirm" class="incoming-call-overlay" :class="{ show: showCallConfirm }">
      <div class="incoming-call-box">
        <div
          class="incoming-call-avatar"
          :style="getAvatarStyle(selectedContact?.username)"
        >
          <template v-if="selectedContact && !avatarCache[selectedContact.username]">
            {{ getAvatarLetter(selectedContact) }}
          </template>
        </div>
        <div class="incoming-call-name">{{ selectedContact?.nickname || selectedContact?.username }}</div>
        <div class="incoming-call-tip">确定要呼叫该用户吗？</div>
        <div class="incoming-call-btns">
          <button class="incoming-call-btn accept ripple" @click="confirmCall">
            <i class="fas fa-phone"></i>
          </button>
          <button class="incoming-call-btn reject ripple" @click="cancelCall">
            <i class="fas fa-times"></i>
          </button>
        </div>
      </div>
    </div>

    <!-- Toast 通知容器 -->
    <div class="toast-container">
      <div
        v-for="toast in toasts"
        :key="toast.id"
        class="toast"
        :class="'toast-' + toast.type"
        :ref="el => setToastRef(toast.id, el)"
      >
        <i :class="toastIcon(toast.type)"></i>
        <span>{{ toast.message }}</span>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { api } from '@/js/common/api-client.js'
import { useScrollPagedList, watchDebounced } from '@/js/common/use-scroll-paged-list.js'
import {
  useVoiceCall,
  getAvatarLetter,
  getAvatarStyle,
  fetchAvatar,
  avatarCache,
} from '@/composables/useVoiceCall.js'

const {
  isWsConnected,
  isSuperseded,
  isCallLocked,
  hasMicAccess,
  showNoMicWarning,
  noMicWarningMessage,
  isRetryingMic,
  retryMicAccess,
  checkMicPermission,
  connectVoiceSocket,
  makeCall,
} = useVoiceCall()

const contactSearch = ref('')
const selectedContact = ref(null)
const showCallConfirm = ref(false)

const toasts = ref([])
let toastIdCounter = 0
let toastRefs = {}

const wsBadgeText = computed(() => {
  if (isWsConnected.value) return '服务已连接'
  if (isSuperseded.value) return '已在其他窗口连接'
  return '连接中...'
})

/** 分页拉取联系人（后端 /v1/contacts/list 支持 page/size/keyword） */
async function fetchContactPage({ page, size }) {
  const body = { page, size }
  const kw = contactSearch.value.trim()
  if (kw) body.keyword = kw

  const response = await api.post('/v1/contacts/list', body)
  if (!response.ok) throw new Error('网络响应不正常')
  const data = await response.json()
  // 接口可能返回数组，也可能返回分页对象
  const pageData = Array.isArray(data)
    ? { records: data, page, total: data.length, size, totalPages: 1 }
    : (data || {})

  return { ...pageData, records: pageData.records || [] }
}

const {
  items: contacts,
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
    items.forEach(c => { if (c.username) fetchAvatar(c.username) })
  },
  onError: () => showToast('加载联系人失败', 'error')
})

watchDebounced(contactSearch, () => { reloadContacts() }, 300)

const filteredContacts = computed(() => {
  if (!contactSearch.value.trim()) return contacts.value
  const term = contactSearch.value.trim().toLowerCase()
  return contacts.value.filter((c) =>
    (c.nickname || '').toLowerCase().includes(term) ||
    (c.username || '').toLowerCase().includes(term))
})

function setToastRef(id, el) {
  if (el) toastRefs[id] = el
}

function toastIcon(type) {
  const icons = {
    success: 'fas fa-check-circle',
    error: 'fas fa-exclamation-circle',
    warning: 'fas fa-exclamation-triangle',
    info: 'fas fa-info-circle',
  }
  return icons[type] || 'fas fa-info-circle'
}

function showToast(message, type = 'info') {
  const id = ++toastIdCounter
  toasts.value.push({ id, message, type })
  setTimeout(() => {
    const el = toastRefs[id]
    if (el) {
      el.classList.add('toast-slide-out')
      el.addEventListener(
        'animationend',
        () => {
          toasts.value = toasts.value.filter((t) => t.id !== id)
          delete toastRefs[id]
        },
        { once: true }
      )
    } else {
      toasts.value = toasts.value.filter((t) => t.id !== id)
    }
  }, 3000)
}

function loadContacts() {
  return reloadContacts()
}

function showCallConfirmDialog(contact) {
  if (!hasMicAccess.value) {
    showToast('请先解决麦克风问题', 'error')
    return
  }
  if (!isWsConnected.value) {
    showToast('正在连接服务器，请稍后再试', 'warning')
    return
  }
  if (isCallLocked.value) {
    showToast('请先结束当前通话', 'error')
    return
  }
  if (!contact.online) {
    showToast('对方已离线，无法发起通话', 'warning')
    return
  }
  selectedContact.value = contact
  showCallConfirm.value = true
}

function confirmCall() {
  const username = selectedContact.value?.username
  showCallConfirm.value = false
  selectedContact.value = null
  if (username) makeCall(username)
}

function cancelCall() {
  showCallConfirm.value = false
  selectedContact.value = null
}

onMounted(() => {
  // 连接由全局持有；这里只保证「进过语音页就至少有连接」
  connectVoiceSocket()
  loadContacts()
  checkMicPermission()
})

onBeforeUnmount(() => {
  // 关键：不关闭语音连接。它是账号级资源，由 MainLayout 持有，
  // 页面卸载只应释放本页面的临时 UI 状态。
  toasts.value = []
  toastRefs = {}
})
</script>

<style scoped>
/* ==================== 极简白主题变量 ==================== */
.voice-call-page {
  --vc-bg: #f0f2f5;
  --vc-panel: #ffffff;
  --vc-border: #e8eaed;
  --vc-border-soft: #f1f3f4;
  --vc-text: #1a1a1a;
  --vc-text-2: #5f6368;
  --vc-text-3: #9aa0a6;
  --vc-accent: #1a73e8;
  --vc-accent-hover: #1765cc;
  --vc-accent-soft: #e8f0fe;
  --vc-danger: #d93025;
  --vc-danger-soft: #fce8e6;
  --vc-online: #34a853;
  --vc-offline: #c4c4c4;
  --vc-hover: #f5f6f8;
  --vc-radius: 10px;
  --vc-transition: all 0.18s ease;

  height: 100%;
  display: flex;
  flex-direction: column;
  background: var(--vc-bg);
  overflow: hidden;
  position: relative;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--vc-text);
}

/* ==================== 顶部导航 ==================== */
.vc-header {
  background: var(--vc-panel);
  border-bottom: 1px solid var(--vc-border);
  padding: 12px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  flex-shrink: 0;
}

.header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.logo-icon {
  width: 34px;
  height: 34px;
  border-radius: 8px;
  background: var(--vc-accent-soft);
  color: var(--vc-accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 15px;
}

.header-title {
  display: flex;
  flex-direction: column;
}

.header-title h1 {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
  color: var(--vc-text);
  letter-spacing: 0.3px;
}

.header-subtitle {
  font-size: 12px;
  color: var(--vc-text-2);
  margin-top: 1px;
}

.header-right {
  display: flex;
  align-items: center;
}

.conn-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 12px;
  border-radius: 14px;
  font-size: 12px;
  font-weight: 500;
  background: var(--vc-hover);
  color: var(--vc-text-2);
}

.conn-badge i {
  font-size: 8px;
}

.conn-badge.ok {
  background: #e6f4ea;
  color: #137333;
}

.conn-badge.ok i {
  color: var(--vc-online);
}

.conn-badge.down i {
  color: var(--vc-offline);
}

/* ==================== 主体布局 ==================== */
.vc-container {
  flex: 1;
  display: flex;
  overflow: hidden;
}

/* ==================== 侧边联系人 ==================== */
.vc-sidebar {
  width: 280px;
  min-width: 220px;
  background: var(--vc-panel);
  border-right: 1px solid var(--vc-border);
  display: flex;
  flex-direction: column;
  flex-shrink: 0;
  overflow: hidden;
}

.search-box {
  position: relative;
  padding: 14px 16px 12px;
  border-bottom: 1px solid var(--vc-border-soft);
  flex-shrink: 0;
}

.search-box i {
  position: absolute;
  left: 28px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--vc-text-3);
  font-size: 13px;
  pointer-events: none;
}

.search-box input {
  width: 100%;
  padding: 9px 12px 9px 34px;
  border-radius: 8px;
  border: 1px solid transparent;
  background: var(--vc-bg);
  color: var(--vc-text);
  font-size: 13px;
  font-family: inherit;
  outline: none;
  transition: var(--vc-transition);
  box-sizing: border-box;
}

.search-box input:focus {
  background: var(--vc-panel);
  border-color: var(--vc-accent);
  box-shadow: 0 0 0 3px var(--vc-accent-soft);
}

.search-box input::placeholder {
  color: var(--vc-text-3);
}

.contact-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
}

.no-contacts {
  padding: 40px 20px;
  text-align: center;
  color: var(--vc-text-3);
  font-size: 13px;
}

.list-more {
  padding: 12px;
  cursor: pointer;
  color: #1a73e8;
  font-size: 13px;
}

.list-more:hover {
  text-decoration: underline;
}

.contact-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 9px 12px;
  border-radius: 8px;
  margin-bottom: 2px;
  cursor: pointer;
  transition: var(--vc-transition);
}

.contact-item:hover {
  background: var(--vc-hover);
}

.contact-item.active {
  background: var(--vc-accent-soft);
}

.contact-item.contact-offline {
  opacity: 0.5;
  cursor: not-allowed;
}

.contact-item.contact-offline:hover {
  background: transparent;
}

.contact-avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: #fff;
  display: flex;
  justify-content: center;
  align-items: center;
  font-weight: 700;
  font-size: 15px;
  background-size: cover;
  background-position: center;
  flex-shrink: 0;
}

.contact-info {
  flex: 1;
  overflow: hidden;
  min-width: 0;
}

.contact-name {
  font-weight: 600;
  color: var(--vc-text);
  margin-bottom: 2px;
  font-size: 14px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.contact-status {
  font-size: 12px;
  color: var(--vc-text-3);
  display: flex;
  align-items: center;
}

.contact-status.online {
  color: var(--vc-online);
}

.status-dot {
  display: inline-block;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  margin-right: 5px;
  background-color: var(--vc-offline);
}

.contact-status.online .status-dot {
  background-color: var(--vc-online);
}

/* ==================== 主内容区 ==================== */
.vc-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: var(--vc-panel);
  overflow: hidden;
  min-width: 0;
}

.welcome-screen {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 48px 24px;
  text-align: center;
  overflow-y: auto;
}

.welcome-screen h2 {
  font-size: 22px;
  color: var(--vc-text);
  margin: 0 0 12px;
  font-weight: 700;
}

.welcome-screen p {
  font-size: 14px;
  color: var(--vc-text-2);
  line-height: 1.7;
  margin: 0 0 10px;
}

.features {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 12px;
  margin-top: 28px;
  max-width: 760px;
  width: 100%;
}

.feature-card {
  background: var(--vc-panel);
  border: 1px solid var(--vc-border);
  border-radius: var(--vc-radius);
  padding: 20px;
  transition: var(--vc-transition);
  text-align: center;
}

.feature-card:hover {
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.08);
  border-color: #dadce0;
}

.feature-card i {
  font-size: 24px;
  color: var(--vc-accent);
  margin-bottom: 12px;
  display: block;
}

.feature-card h3 {
  font-size: 14px;
  color: var(--vc-text);
  margin: 0 0 8px;
  font-weight: 600;
}

.feature-card p {
  font-size: 12px;
  color: var(--vc-text-2);
  line-height: 1.7;
  margin: 0;
}

.tech-tag {
  display: inline-block;
  background: var(--vc-hover);
  color: var(--vc-text-2);
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 12px;
  margin: 2px;
}

.highlight {
  color: var(--vc-accent);
  font-weight: 600;
}

/* ==================== 麦克风警告 ==================== */
.no-mic-warning {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 48px 24px;
  text-align: center;
  background: var(--vc-danger-soft);
  border: 1px solid #f6c7c3;
  margin: 20px;
  border-radius: var(--vc-radius);
}

.no-mic-warning > i {
  font-size: 34px;
  color: var(--vc-danger);
  margin-bottom: 14px;
}

.no-mic-warning h3 {
  color: var(--vc-text);
  margin: 0 0 8px;
  font-size: 16px;
  font-weight: 600;
}

.no-mic-warning p {
  color: var(--vc-text-2);
  margin: 0 0 12px;
  font-size: 13px;
}

.retry-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  background: var(--vc-accent);
  color: #fff;
  border: none;
  padding: 9px 20px;
  border-radius: 8px;
  cursor: pointer;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  transition: var(--vc-transition);
}

.retry-btn:hover {
  background: var(--vc-accent-hover);
}

/* ==================== 通话中 ==================== */
.call-in-progress {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 24px;
}

.call-info {
  text-align: center;
  margin-bottom: 24px;
}

.call-status {
  font-size: 15px;
  color: var(--vc-text-2);
  font-weight: 500;
  margin-bottom: 6px;
}

.call-status-hint {
  font-size: 12px;
  color: var(--vc-text-3);
  margin-bottom: 12px;
}

.call-timer {
  font-size: 26px;
  font-weight: 700;
  color: var(--vc-text);
  margin-bottom: 20px;
  font-variant-numeric: tabular-nums;
}

.audio-visualizer {
  width: 100%;
  max-width: 480px;
  height: 160px;
  background: var(--vc-bg);
  border-radius: var(--vc-radius);
  overflow: hidden;
  position: relative;
  margin-bottom: 24px;
  border: 1px solid var(--vc-border);
}

.audio-bars {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: flex-end;
  justify-content: space-around;
  padding: 0 12px;
}

.audio-bar {
  width: 8px;
  min-height: 4px;
  background: linear-gradient(to top, #1a73e8, #669df6);
  border-radius: 4px 4px 0 0;
  transition: height 0.1s ease;
  margin: 0 2px;
}

.mic-status {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  margin: 0 0 24px;
  font-size: 13px;
  color: var(--vc-text-2);
}

.call-controls {
  display: flex;
  justify-content: center;
  gap: 16px;
}

.call-btn {
  width: 56px;
  height: 56px;
  border-radius: 50%;
  border: none;
  color: #fff;
  font-size: 20px;
  cursor: pointer;
  display: flex;
  justify-content: center;
  align-items: center;
  transition: var(--vc-transition);
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.12);
}

.call-btn:hover {
  transform: scale(1.04);
}

.call-btn.mic-toggle {
  background: var(--vc-accent);
}

.call-btn.mic-toggle.off {
  background: #5f6368;
}

.call-btn.end-call {
  background: var(--vc-danger);
}

/* ==================== 来电 / 呼叫确认弹窗（蒙层限制在本页内） ==================== */
.incoming-call-overlay {
  position: absolute;
  inset: 0;
  z-index: 100;
  background: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(3px);
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.18s ease, visibility 0.18s ease;
}

.incoming-call-overlay.show {
  opacity: 1;
  visibility: visible;
}

.incoming-call-box {
  background: var(--vc-panel);
  border: 1px solid var(--vc-border);
  padding: 28px;
  border-radius: 12px;
  text-align: center;
  max-width: 340px;
  width: 90%;
  transform: translateY(8px);
  transition: transform 0.18s ease;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.14);
}

.incoming-call-overlay.show .incoming-call-box {
  transform: translateY(0);
}

.incoming-call-avatar {
  width: 72px;
  height: 72px;
  border-radius: 50%;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: #fff;
  display: flex;
  justify-content: center;
  align-items: center;
  margin: 0 auto 16px;
  font-size: 26px;
  font-weight: 700;
  background-size: cover;
  background-position: center;
}

.incoming-call-name {
  font-size: 17px;
  margin-bottom: 6px;
  color: var(--vc-text);
  font-weight: 600;
  word-break: break-all;
}

.incoming-call-tip {
  font-size: 13px;
  color: var(--vc-text-2);
  margin-bottom: 20px;
}

.incoming-call-btns {
  display: flex;
  justify-content: center;
  gap: 16px;
}

.incoming-call-btn {
  width: 52px;
  height: 52px;
  border-radius: 50%;
  border: none;
  color: #fff;
  font-size: 18px;
  cursor: pointer;
  display: flex;
  justify-content: center;
  align-items: center;
  transition: var(--vc-transition);
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.12);
}

.incoming-call-btn:hover {
  transform: scale(1.05);
}

.incoming-call-btn.accept {
  background: var(--vc-online);
}

.incoming-call-btn.reject {
  background: var(--vc-danger);
}

/* ==================== Toast ==================== */
.toast-container {
  position: absolute;
  bottom: 24px;
  left: 0;
  right: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  z-index: 200;
  pointer-events: none;
  gap: 8px;
}

.toast {
  padding: 10px 18px;
  border-radius: 8px;
  background: var(--vc-panel);
  border: 1px solid var(--vc-border);
  color: var(--vc-text);
  font-size: 13px;
  font-weight: 500;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.12);
  display: flex;
  align-items: center;
  max-width: 90%;
  width: fit-content;
  transform: translateY(12px);
  opacity: 0;
  animation: toastSlideIn 0.24s ease-out forwards;
}

.toast i {
  margin-right: 8px;
  font-size: 14px;
}

.toast-success {
  border-color: #ceead6;
}

.toast-success i {
  color: var(--vc-online);
}

.toast-error {
  border-color: #f6c7c3;
}

.toast-error i {
  color: var(--vc-danger);
}

.toast-warning {
  border-color: #fde8c8;
}

.toast-warning i {
  color: #b06000;
}

.toast-info i {
  color: var(--vc-accent);
}

.toast-slide-out {
  animation: toastSlideOut 0.3s ease-in forwards;
}

/* ==================== 动画 ==================== */
@keyframes toastSlideIn {
  to { transform: translateY(0); opacity: 1; }
}

@keyframes toastSlideOut {
  from { transform: translateY(0); opacity: 1; }
  to { transform: translateY(-12px); opacity: 0; }
}

@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes pulse {
  0%, 100% { transform: scale(1); }
  50% { transform: scale(1.05); }
}

@keyframes wave {
  0% { transform: translateY(0); }
  50% { transform: translateY(-5px); }
  100% { transform: translateY(0); }
}

@keyframes blink {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.5; }
}

.wave {
  animation: wave 1.5s ease-in-out infinite;
}

.wave-delay-1 { animation-delay: 0.1s; }
.wave-delay-2 { animation-delay: 0.2s; }
.wave-delay-3 { animation-delay: 0.3s; }
.wave-delay-4 { animation-delay: 0.4s; }
.wave-delay-5 { animation-delay: 0.5s; }

.ripple {
  position: relative;
  overflow: hidden;
}

/* ==================== 滚动条 ==================== */
.contact-list::-webkit-scrollbar,
.welcome-screen::-webkit-scrollbar {
  width: 8px;
}

.contact-list::-webkit-scrollbar-thumb,
.welcome-screen::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.contact-list::-webkit-scrollbar-thumb:hover,
.welcome-screen::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.contact-list::-webkit-scrollbar-track,
.welcome-screen::-webkit-scrollbar-track {
  background: transparent;
}

/* ==================== 窄屏适配 ==================== */
@media (max-width: 900px) {
  .vc-sidebar {
    width: 220px;
    min-width: 180px;
  }

  .welcome-screen {
    padding: 32px 18px;
  }

  .audio-visualizer {
    height: 130px;
  }
}
</style>
