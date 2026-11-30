<template>
  <div class="web-settings">
    <div class="settings-header">
      <h2><i class="fas fa-cog"></i> 系统设置</h2>
    </div>

    <div class="settings-body">
      <!-- 通用 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-compass"></i> 通用</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">起始界面</span>
            <span class="setting-desc">登录后进入主界面时打开的页面</span>
          </div>
          <div class="setting-control">
            <select v-model="startPage" class="setting-select" @change="onStartPageChange">
              <option v-for="opt in START_PAGE_OPTIONS" :key="opt.key" :value="opt.key">{{ opt.label }}</option>
            </select>
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">接收异地登录提醒</span>
            <span class="setting-desc">登录城市发生变化时向账号绑定邮箱发送提醒；关闭后不记录登录属地快照</span>
          </div>
          <div class="setting-control">
            <label class="switch">
              <input type="checkbox" v-model="remoteLoginAlert" @change="onRemoteLoginAlertChange">
              <span class="switch-slider"></span>
            </label>
          </div>
        </div>
      </section>

      <!-- 密聊 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-lock"></i> 密聊</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">接收模式</span>
            <span class="setting-desc">控制谁可以给你发起密聊；「不接收任何密聊」时登录不会接入密聊</span>
          </div>
          <div class="setting-control">
            <select v-model="secretReceiveMode" class="setting-select" @change="onSecretReceiveModeChange">
              <option value="none">不接收任何密聊</option>
              <option value="friends">只接收好友</option>
              <option value="all">接收所有</option>
            </select>
          </div>
        </div>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">消息提示</span>
            <span class="setting-desc">「拒绝弹窗」时不会有任何提示，完全静默；已打开密聊页面时不弹窗</span>
          </div>
          <div class="setting-control">
            <select v-model="secretPopupMode" class="setting-select" @change="onSecretPopupModeChange">
              <option value="popup">接收弹窗</option>
              <option value="silent">拒绝弹窗（完全静默）</option>
            </select>
          </div>
        </div>
      </section>

      <!-- 直播与弹幕 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-comment-dots"></i> 直播与弹幕</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">默认开启弹幕</span>
            <span class="setting-desc">进入直播间时是否显示飘屏弹幕；直播间内仍可单独关闭</span>
          </div>
          <div class="setting-control">
            <label class="switch">
              <input type="checkbox" v-model="danmakuDefault" @change="onDanmakuDefaultChange">
              <span class="switch-slider"></span>
            </label>
          </div>
        </div>
      </section>

      <!-- Web 专属：浏览器权限 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-shield-alt"></i> 浏览器权限</h3>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">通知权限</span>
            <span class="setting-desc">用于浏览器桌面通知；被拒绝后需在站点设置中手动恢复</span>
          </div>
          <div class="setting-control setting-control-inline">
            <span class="status-badge" :class="notifyMeta.cls">{{ notifyMeta.text }}</span>
            <button
              class="btn-ghost"
              v-if="notifyPermission === 'default'"
              @click="requestNotify"
            >申请权限</button>
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">麦克风权限</span>
            <span class="setting-desc">语音通话、语音聊天室与直播需要使用麦克风</span>
          </div>
          <div class="setting-control setting-control-inline">
            <span class="status-badge" :class="micMeta.cls">{{ micMeta.text }}</span>
            <button
              class="btn-ghost"
              v-if="micPermission === 'prompt' || micPermission === 'unknown'"
              @click="requestMedia('mic')"
            >申请权限</button>
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">摄像头权限</span>
            <span class="setting-desc">视频直播与视频通话需要使用摄像头</span>
          </div>
          <div class="setting-control setting-control-inline">
            <span class="status-badge" :class="cameraMeta.cls">{{ cameraMeta.text }}</span>
            <button
              class="btn-ghost"
              v-if="cameraPermission === 'prompt' || cameraPermission === 'unknown'"
              @click="requestMedia('camera')"
            >申请权限</button>
          </div>
        </div>
      </section>

      <!-- Web 专属：数据管理 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-database"></i> 数据管理</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">清除本站数据</span>
            <span class="setting-desc">清除本地偏好设置与缓存，账号与登录状态不受影响</span>
          </div>
          <div class="setting-control">
            <button class="btn-danger" @click="showClearConfirm = true">清除</button>
          </div>
        </div>
      </section>
    </div>

    <!-- 清除确认 -->
    <div v-if="showClearConfirm" class="modal-mask" @click.self="showClearConfirm = false">
      <div class="confirm-card">
        <h3><i class="fas fa-exclamation-triangle"></i> 清除本站数据</h3>
        <p>将清除本地偏好设置，包括起始界面、弹幕默认开关、提示音、免打扰与侧边栏折叠状态。账号、登录状态与已同意的协议不受影响。</p>
        <div class="confirm-actions">
          <button class="btn-ghost" @click="showClearConfirm = false">取消</button>
          <button class="btn-danger" @click="clearSiteData">确认清除</button>
        </div>
      </div>
    </div>

    <div v-if="toastText" class="settings-toast">{{ toastText }}</div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount, watch } from 'vue'
import { resetRemoteLoginSnapshot } from '@/api/user/mine/WebSettings.js'
import {
  START_PAGE_OPTIONS,
  readStartPage,
  writeStartPage,
  readDanmakuDefault,
  writeDanmakuDefault,
  readRemoteLoginAlert,
  writeRemoteLoginAlert,
} from '@/js/common/settings.js'
import { useSecretChatStore } from '@/stores/secretChat.js'

const startPage = ref(readStartPage())
const danmakuDefault = ref(readDanmakuDefault())
const remoteLoginAlert = ref(readRemoteLoginAlert())
const secretStore = useSecretChatStore()
const secretReceiveMode = ref(secretStore.receiveMode)
const secretPopupMode = ref(secretStore.popupMode)

function onStartPageChange() {
  writeStartPage(startPage.value)
  showToast('已保存')
}

function onDanmakuDefaultChange() {
  writeDanmakuDefault(danmakuDefault.value)
  showToast('已保存')
}

async function onRemoteLoginAlertChange() {
  writeRemoteLoginAlert(remoteLoginAlert.value)
  if (!remoteLoginAlert.value) {
    try {
      await resetRemoteLoginSnapshot()
    } catch (e) {
      console.error('清除异地登录快照失败:', e)
    }
  }
  showToast(remoteLoginAlert.value ? '异地登录提醒已开启' : '异地登录提醒已关闭')
}

async function onSecretReceiveModeChange() {
  await secretStore.setReceiveMode(secretReceiveMode.value)
  showToast(secretReceiveMode.value === 'none' ? '已关闭密聊接收' : '密聊接收模式已保存')
}

async function onSecretPopupModeChange() {
  await secretStore.setPopupMode(secretPopupMode.value)
  showToast('接收弹窗设置已保存')
}

// 服务端偏好是异步拉取的（登录后 5 秒），拉到后同步到本页控件，避免显示旧值
watch(() => secretStore.receiveMode, (v) => { secretReceiveMode.value = v })
watch(() => secretStore.popupMode, (v) => { secretPopupMode.value = v })

// ==================== 浏览器权限 ====================

const notifyPermission = ref('unsupported')
const micPermission = ref('unknown')
const cameraPermission = ref('unknown')

function permissionMeta(state) {
  switch (state) {
    case 'granted':
      return { text: '已允许', cls: 'ok' }
    case 'denied':
      return { text: '已拒绝', cls: 'bad' }
    case 'prompt':
      return { text: '未授权', cls: 'idle' }
    case 'unsupported':
      return { text: '当前浏览器不支持', cls: 'idle' }
    default:
      return { text: '未知', cls: 'idle' }
  }
}

const notifyMeta = computed(() => permissionMeta(notifyPermission.value))
const micMeta = computed(() => permissionMeta(micPermission.value))
const cameraMeta = computed(() => permissionMeta(cameraPermission.value))

/** Firefox 不支持查询 microphone / camera，query 会抛错，按不支持处理 */
async function queryPermission(name) {
  if (!navigator.permissions || !navigator.permissions.query) return 'unsupported'
  try {
    const status = await navigator.permissions.query({ name })
    return status.state
  } catch (e) {
    return 'unsupported'
  }
}

async function requestNotify() {
  if (!('Notification' in window)) return
  try {
    notifyPermission.value = await Notification.requestPermission()
    showToast(notifyPermission.value === 'granted' ? '通知权限已开启' : '通知权限未开启')
  } catch (e) {
    showToast('申请通知权限失败')
  }
}

async function requestMedia(kind) {
  if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
    showToast('当前浏览器不支持设备访问')
    return
  }
  const constraints = kind === 'mic' ? { audio: true } : { video: true }
  const permissionName = kind === 'mic' ? 'microphone' : 'camera'
  try {
    const stream = await navigator.mediaDevices.getUserMedia(constraints)
    // 只是为了触发授权，拿到后立刻释放设备，避免指示灯长亮
    stream.getTracks().forEach((track) => track.stop())
    const state = await queryPermission(permissionName)
    setPermission(permissionName, state === 'unsupported' ? 'granted' : state)
    showToast('权限已开启')
  } catch (e) {
    const state = await queryPermission(permissionName)
    setPermission(permissionName, state)
    showToast('未能获取权限，请在浏览器站点设置中允许')
  }
}

function setPermission(name, state) {
  if (name === 'microphone') {
    micPermission.value = state
  } else {
    cameraPermission.value = state
  }
}

// ==================== 清除本站数据 ====================

const showClearConfirm = ref(false)

/** 凭证与协议同意必须保留，否则清除后会直接掉登录态 */
const PRESERVED_KEYS = new Set([
  'accessToken',
  'refreshToken',
  'username',
  'deviceId',
  'rememberedUsername',
  'agreedToTerms',
])

const CLEARABLE_KEYS = new Set(['sidebar-collapsed'])

function clearSiteData() {
  try {
    const keys = []
    for (let i = 0; i < localStorage.length; i++) {
      keys.push(localStorage.key(i))
    }
    for (const key of keys) {
      if (!key || PRESERVED_KEYS.has(key)) continue
      const isPreference = key.startsWith('eim_') || key.startsWith('eim.') || CLEARABLE_KEYS.has(key)
      if (isPreference) {
        localStorage.removeItem(key)
      }
    }
  } catch (e) {
    // 隐私模式下 localStorage 可能不可读，忽略即可
  }
  try {
    sessionStorage.clear()
  } catch (e) {
    // 同上
  }
  showClearConfirm.value = false
  startPage.value = readStartPage()
  danmakuDefault.value = readDanmakuDefault()
  remoteLoginAlert.value = readRemoteLoginAlert()
  secretReceiveMode.value = 'none'
  secretPopupMode.value = 'popup'
  showToast('已清除本地数据')
}

// ==================== 提示 ====================

const toastText = ref('')
let toastTimer = null

function showToast(text) {
  toastText.value = text
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toastText.value = ''
    toastTimer = null
  }, 2000)
}

onMounted(async () => {
  notifyPermission.value = 'Notification' in window ? Notification.permission : 'unsupported'
  micPermission.value = await queryPermission('microphone')
  cameraPermission.value = await queryPermission('camera')
})

onBeforeUnmount(() => {
  if (toastTimer) {
    clearTimeout(toastTimer)
    toastTimer = null
  }
})
</script>

<style scoped>
.web-settings {
  height: 100%;
  overflow-y: auto;
  padding: 24px 32px;
  background: #f8fafc;
  box-sizing: border-box;
}

.settings-header {
  margin-bottom: 28px;
  padding-bottom: 16px;
  border-bottom: 1px solid #e2e8f0;
}

.settings-header h2 {
  font-size: 22px;
  color: #1e293b;
  margin: 0;
  display: flex;
  align-items: center;
  gap: 10px;
}

.settings-header h2 i {
  color: #64748b;
}

.settings-body {
  display: flex;
  flex-direction: column;
  gap: 24px;
}

.settings-section {
  background: #ffffff;
  border-radius: 10px;
  padding: 20px 24px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.05);
  border: 1px solid #e8ecf1;
}

.section-title {
  font-size: 15px;
  color: #334155;
  margin: 0 0 16px 0;
  padding-bottom: 10px;
  border-bottom: 1px solid #f1f5f9;
  display: flex;
  align-items: center;
  gap: 8px;
}

.section-title i {
  color: #64748b;
  width: 18px;
  text-align: center;
}

.setting-item {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 12px 0;
  border-bottom: 1px solid #f8fafc;
}

.setting-item:last-child {
  border-bottom: none;
}

.setting-info {
  flex: 1;
  min-width: 0;
  padding-right: 16px;
}

.setting-label {
  display: block;
  font-size: 14px;
  font-weight: 500;
  color: #1e293b;
  margin-bottom: 2px;
}

.setting-desc {
  display: block;
  font-size: 12px;
  color: #94a3b8;
  line-height: 1.5;
}

.setting-control {
  flex-shrink: 0;
}

.setting-control-inline {
  display: flex;
  align-items: center;
  gap: 10px;
}

.setting-select {
  min-width: 160px;
  padding: 7px 10px;
  font-size: 13px;
  color: #1e293b;
  background: #ffffff;
  border: 1px solid #d7dee8;
  border-radius: 6px;
  outline: none;
  cursor: pointer;
}

.setting-select:focus {
  border-color: #3b82f6;
}

/* 开关 */
.switch {
  position: relative;
  display: inline-block;
  width: 44px;
  height: 24px;
  cursor: pointer;
}

.switch input {
  display: none;
}

.switch-slider {
  position: absolute;
  inset: 0;
  background: #cbd5e1;
  border-radius: 12px;
  transition: background 0.2s;
}

.switch-slider::before {
  content: '';
  position: absolute;
  width: 18px;
  height: 18px;
  left: 3px;
  top: 3px;
  background: #ffffff;
  border-radius: 50%;
  transition: transform 0.2s;
}

.switch input:checked + .switch-slider {
  background: #3b82f6;
}

.switch input:checked + .switch-slider::before {
  transform: translateX(20px);
}

/* 状态徽标 */
.status-badge {
  font-size: 12px;
  padding: 3px 9px;
  border-radius: 10px;
  white-space: nowrap;
}

.status-badge.ok {
  color: #15803d;
  background: #dcfce7;
}

.status-badge.bad {
  color: #b91c1c;
  background: #fee2e2;
}

.status-badge.idle {
  color: #64748b;
  background: #f1f5f9;
}

/* 按钮 */
.btn-ghost,
.btn-danger {
  padding: 6px 14px;
  font-size: 13px;
  border-radius: 6px;
  cursor: pointer;
  border: 1px solid transparent;
  transition: background 0.15s, border-color 0.15s;
}

.btn-ghost {
  color: #334155;
  background: #ffffff;
  border-color: #d7dee8;
}

.btn-ghost:hover {
  background: #f1f5f9;
}

.btn-danger {
  color: #ffffff;
  background: #dc2626;
}

.btn-danger:hover {
  background: #b91c1c;
}

/* 确认弹窗 */
.modal-mask {
  position: fixed;
  inset: 0;
  background: rgba(15, 23, 42, 0.45);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1000;
}

.confirm-card {
  width: 400px;
  max-width: calc(100vw - 40px);
  background: #ffffff;
  border-radius: 12px;
  padding: 22px 24px;
  box-shadow: 0 20px 50px rgba(15, 23, 42, 0.25);
}

.confirm-card h3 {
  margin: 0 0 10px 0;
  font-size: 16px;
  color: #1e293b;
  display: flex;
  align-items: center;
  gap: 8px;
}

.confirm-card h3 i {
  color: #f59e0b;
}

.confirm-card p {
  margin: 0 0 20px 0;
  font-size: 13px;
  line-height: 1.7;
  color: #64748b;
}

.confirm-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

/* 提示 */
.settings-toast {
  position: fixed;
  left: 50%;
  bottom: 40px;
  transform: translateX(-50%);
  padding: 9px 18px;
  font-size: 13px;
  color: #ffffff;
  background: rgba(15, 23, 42, 0.88);
  border-radius: 18px;
  z-index: 1001;
}
</style>
