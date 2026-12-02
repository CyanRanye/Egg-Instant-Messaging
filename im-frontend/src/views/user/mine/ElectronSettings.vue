<template>
  <div class="electron-settings">
    <div class="settings-header">
      <h2><i class="fas fa-cog"></i> 系统设置</h2>
    </div>

    <div class="settings-body">
      <!-- 通用设置 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-window-maximize"></i> 通用</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">关闭行为</span>
            <span class="setting-desc">点击窗口关闭按钮时的默认操作</span>
          </div>
          <div class="setting-control">
            <select v-model="settings.closeBehavior" @change="saveSetting('closeBehavior')" class="setting-select">
              <option value="ask">每次询问</option>
              <option value="minimize">最小化到托盘</option>
              <option value="quit">直接退出</option>
            </select>
          </div>
        </div>



        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">窗口置顶</span>
            <span class="setting-desc">让 EIM 主窗口始终显示在其他窗口之上</span>
          </div>
          <div class="setting-control">
            <label class="switch">
              <input type="checkbox" v-model="settings.alwaysOnTop" @change="saveSetting('alwaysOnTop')">
              <span class="switch-slider"></span>
            </label>
          </div>
        </div>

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
            <span class="setting-desc">「拒绝弹窗」时既没有右下角弹窗也没有托盘通知，完全静默；已打开密聊页面时不弹窗</span>
          </div>
          <div class="setting-control">
            <select v-model="secretPopupMode" class="setting-select" @change="onSecretPopupModeChange">
              <option value="popup">接收弹窗</option>
              <option value="silent">拒绝弹窗（完全静默）</option>
            </select>
          </div>
        </div>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">密聊防截屏</span>
            <span class="setting-desc">开启后在密聊页面阻止系统截屏与录屏，离开密聊自动恢复</span>
          </div>
          <div class="setting-control">
            <label class="switch">
              <input type="checkbox" v-model="settings.secretChatAntiCapture" @change="onAntiCaptureChange">
              <span class="switch-slider"></span>
            </label>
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

      <!-- 通知设置 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-bell"></i> 通知</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">系统托盘消息通知</span>
            <span class="setting-desc">当收到新消息时通过系统托盘气泡提示</span>
          </div>
          <div class="setting-control">
            <label class="switch">
              <input type="checkbox" v-model="settings.trayNotification" @change="saveSetting('trayNotification')">
              <span class="switch-slider"></span>
            </label>
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">消息预览内容</span>
            <span class="setting-desc">在托盘通知中显示消息详情</span>
          </div>
          <div class="setting-control">
            <label class="switch">
              <input type="checkbox" v-model="settings.messagePreview" @change="saveSetting('messagePreview')">
              <span class="switch-slider"></span>
            </label>
          </div>
        </div>
      </section>

      <!-- 性能设置 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-tachometer-alt"></i> 性能</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">硬件加速</span>
            <span class="setting-desc">使用 GPU 加速渲染（关闭可降低 GPU 内存占用，需重启应用生效）</span>
          </div>
          <div class="setting-control">
            <label class="switch">
              <input type="checkbox" v-model="settings.hardwareAcceleration" @change="saveSetting('hardwareAcceleration')">
              <span class="switch-slider"></span>
            </label>
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">最大内存限制</span>
            <span class="setting-desc">限制 Chromium 渲染进程的 JS 堆上限（经 V8 参数生效，主进程不受影响）；设置过小可能导致页面内存不足，需重启应用生效</span>
          </div>
          <div class="setting-control">
            <select v-model="settings.maxMemory" @change="saveSetting('maxMemory')" class="setting-select">
              <option value="0">不限制（默认）</option>
              <option value="512">512 MB</option>
              <option value="1024">1 GB</option>
              <option value="2048">2 GB</option>
              <option value="4096">4 GB</option>
            </select>
          </div>
        </div>

      </section>

      <!-- 资源监控 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-microchip"></i> 资源监控</h3>
        <div class="monitor-grid">
          <div class="monitor-item">
            <div class="monitor-header">
              <i class="fas fa-microchip"></i>
              <span class="monitor-label">CPU 使用率</span>
            </div>
            <div class="monitor-value">{{ systemInfo.cpu }}<span class="monitor-unit">%</span></div>
            <div class="monitor-bar">
              <div class="monitor-bar-fill" :style="{ width: systemInfo.cpu + '%' }"></div>
            </div>
          </div>
          <div class="monitor-item">
            <div class="monitor-header">
              <i class="fas fa-memory"></i>
              <span class="monitor-label">系统内存</span>
            </div>
            <div class="monitor-value">{{ systemInfo.memory.usagePercent }}<span class="monitor-unit">%</span></div>
            <div class="monitor-bar">
              <div class="monitor-bar-fill memory-fill" :style="{ width: systemInfo.memory.usagePercent + '%' }"></div>
            </div>
            <div class="monitor-sub">
              {{ formatBytes(systemInfo.memory.used) }} / {{ formatBytes(systemInfo.memory.total) }}
            </div>
          </div>
          <div class="monitor-item">
            <div class="monitor-header">
              <i class="fas fa-cube"></i>
              <span class="monitor-label">桌面端已使用</span>
            </div>
            <div class="monitor-value">{{ formatBytes(systemInfo.process.rss) }}<span class="monitor-unit"></span></div>
            <div class="monitor-sub">
              主进程 {{ formatBytes(systemInfo.byType.main) }} · 渲染 {{ formatBytes(systemInfo.byType.renderer) }} · GPU {{ formatBytes(systemInfo.byType.gpu) }}
            </div>
          </div>
        </div>
        <div class="monitor-actions">
          <button class="btn-clean" :disabled="cleaning" @click="handleCleanCache">
            <i :class="cleaning && cleaningTarget === '缓存' ? 'fas fa-spinner fa-spin' : 'fas fa-broom'"></i>
            {{ cleaning && cleaningTarget === '缓存' ? '清理中...' : `清理磁盘缓存（${formatBytes(cacheBytes)}）` }}
          </button>
          <span class="monitor-hint">
            <i class="fas fa-hand-pointer"></i> 仅手动触发 · 数据每 5 秒刷新
          </span>
        </div>

        <div class="clean-actions">
          <button class="btn-primary" :disabled="cleaning" @click="handleCleanRendererCache">
            清理渲染进程缓存
          </button>
          <button class="btn-primary" :disabled="cleaning" @click="handleCleanRendererGC">
            回收渲染进程内存
          </button>
          <button class="btn-primary" :disabled="cleaning" @click="handleCleanMainGC">
            回收主进程内存
          </button>
          <button class="btn-danger" :disabled="cleaning" @click="confirmReloadBackground">
            重载后台窗口
          </button>
          <button class="btn-danger" :disabled="cleaning" @click="confirmCrashRestart">
            强制重启 EIM
          </button>
        </div>
        <div class="clean-note">
          <i class="fas fa-info-circle"></i>
          「重载后台窗口」会丢失后台窗口的未发送输入与滚动位置；「强制重启 EIM」会关闭平台并自动重启。
        </div>
      </section>

      <!-- 关于与更新 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-circle-up"></i> 关于与更新</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">检查更新</span>
            <span class="setting-desc">当前版本 {{ appVersion || '读取中…' }}</span>
          </div>
          <div class="setting-control">
            <button class="btn-path-select" :disabled="updateChecking" @click="checkUpdate">
              <i class="fas fa-rotate" :class="{ 'fa-spin': updateChecking }"></i>
              {{ updateChecking ? '检查中…' : '检查更新' }}
            </button>
          </div>
        </div>
        <div v-if="updateDownloading" class="setting-item">
          <div class="setting-info" style="width: 100%">
            <span class="setting-label">正在下载 {{ updateInfo?.version }}</span>
            <span class="setting-desc">保存到：{{ settings.downloadPath }}</span>
            <div class="update-progress">
              <div class="update-progress-bar" :style="{ width: updateProgress + '%' }"></div>
            </div>
            <span class="setting-desc">{{ Math.round(updateProgress) }}%</span>
          </div>
        </div>
      </section>

      <!-- 文件与存储 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-folder"></i> 文件与存储</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">默认下载路径</span>
            <span class="setting-desc">文件传输和录屏文件的默认保存位置</span>
          </div>
          <div class="setting-control">
            <div class="path-picker">
              <span class="path-display" :title="settings.downloadPath">{{ settings.downloadPath || '未设置' }}</span>
              <button class="btn-path-select" @click="selectDownloadPath">
                <i class="fas fa-folder-open"></i> 浏览
              </button>
            </div>
          </div>
        </div>
      </section>

      <!-- 权限管理 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-shield-alt"></i> 权限管理</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">总权限状态</span>
            <span class="setting-desc">应用首次启动时请求的基础权限授权状态</span>
          </div>
          <div class="setting-control">
            <div class="permission-action">
              <span :class="['permission-status', permissions.permissionsGranted ? 'granted' : 'denied']">
                <i :class="permissions.permissionsGranted ? 'fas fa-check-circle' : 'fas fa-times-circle'"></i>
                {{ permissions.permissionsGranted ? '已授权' : '未授权' }}
              </span>
              <button v-if="!permissions.permissionsGranted" class="btn-grant" @click="handleRequestAllPermissions">
                <i class="fas fa-plus-circle"></i> 授权
              </button>
            </div>
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">屏幕捕捉权限</span>
            <span class="setting-desc">用于实时直播、远程控屏和录屏功能</span>
          </div>
          <div class="setting-control">
            <div class="permission-action">
              <span :class="['permission-status', permissions.screenCaptureGranted ? 'granted' : 'denied']">
                <i :class="permissions.screenCaptureGranted ? 'fas fa-check-circle' : 'fas fa-times-circle'"></i>
                {{ permissions.screenCaptureGranted ? '已授权' : '未授权' }}
              </span>
              <button v-if="!permissions.screenCaptureGranted" class="btn-grant" @click="handleRequestScreenPermission">
                <i class="fas fa-plus-circle"></i> 授权
              </button>
            </div>
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">音频捕捉权限</span>
            <span class="setting-desc">用于录制系统音频和语音通话功能</span>
          </div>
          <div class="setting-control">
            <div class="permission-action">
              <span :class="['permission-status', permissions.audioCaptureGranted ? 'granted' : 'denied']">
                <i :class="permissions.audioCaptureGranted ? 'fas fa-check-circle' : 'fas fa-times-circle'"></i>
                {{ permissions.audioCaptureGranted ? '已授权' : '未授权' }}
              </span>
              <button v-if="!permissions.audioCaptureGranted" class="btn-grant" @click="handleRequestAudioPermission">
                <i class="fas fa-plus-circle"></i> 授权
              </button>
            </div>
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">重置所有权限</span>
            <span class="setting-desc">清除所有已授权的权限，下次使用相关功能时将重新请求</span>
          </div>
          <div class="setting-control">
            <button class="btn-danger" @click="confirmResetPermissions">
              <i class="fas fa-undo"></i> 重置权限
            </button>
          </div>
        </div>

        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">刷新权限状态</span>
            <span class="setting-desc">重新获取当前权限授权状态</span>
          </div>
          <div class="setting-control">
            <button class="btn-primary" @click="loadPermissions">
              <i class="fas fa-sync-alt"></i> 刷新
            </button>
          </div>
        </div>
      </section>

      <!-- 数据管理 -->
      <section class="settings-section">
        <h3 class="section-title"><i class="fas fa-database"></i> 数据管理</h3>
        <div class="setting-item">
          <div class="setting-info">
            <span class="setting-label">清除本地数据</span>
            <span class="setting-desc">清除所有本地缓存数据，包括登录记录、主题设置、权限状态等</span>
          </div>
          <div class="setting-control">
            <button class="btn-danger" @click="confirmClearData">
              <i class="fas fa-trash-alt"></i> 清除数据
            </button>
          </div>
        </div>
      </section>
    </div>

    <!-- 确认弹窗 -->
    <Teleport to="body">
      <div class="settings-modal-overlay" :class="{ active: showConfirmModal }">
        <div class="settings-modal">
          <div class="settings-modal-header">
            <i class="fas fa-exclamation-triangle"></i>
            <h3>确认操作</h3>
          </div>
          <div class="settings-modal-body">
            <p>{{ confirmMessage }}</p>
          </div>
          <div class="settings-modal-footer">
            <button class="modal-btn-cancel" @click="showConfirmModal = false">取消</button>
            <button class="modal-btn-confirm" @click="handleConfirm">{{ confirmActionText }}</button>
          </div>
        </div>
      </div>
    </Teleport>

    <!-- Toast 提示 -->
    <Teleport to="body">
      <div class="settings-toast" :class="{ active: toastVisible, error: toastError }">
        <i :class="toastError ? 'fas fa-times-circle' : 'fas fa-check-circle'"></i>
        <span>{{ toastMessage }}</span>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onBeforeUnmount, watch } from 'vue'
import { useRouter } from 'vue-router'
import { request } from '@/api/request.js'
import { clearTokens } from '@/js/common/token-manager.js'
import { resetRemoteLoginSnapshot, logout } from '@/api/user/mine/ElectronSettings.js'
import { clearCaptchaPass } from '@/js/common/captcha-store.js'
import { returnToLogin } from '@/js/common/desktop-nav.js'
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

const router = useRouter()
const secretStore = useSecretChatStore()
const secretReceiveMode = ref(secretStore.receiveMode)
const secretPopupMode = ref(secretStore.popupMode)

/** 起始界面与弹幕默认开关：与 Web 端同一组键，两端各存各的 */
const startPage = ref(readStartPage())
const danmakuDefault = ref(readDanmakuDefault())
const remoteLoginAlert = ref(readRemoteLoginAlert())

function onStartPageChange() {
  writeStartPage(startPage.value)
  showToast('起始界面已保存')
}

function onDanmakuDefaultChange() {
  writeDanmakuDefault(danmakuDefault.value)
  showToast('弹幕默认开关已保存')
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

async function onAntiCaptureChange() {
  await saveSetting('secretChatAntiCapture')
}

// 服务端偏好是异步拉取的（登录后 5 秒），拉到后同步到本页控件，避免显示旧值
watch(() => secretStore.receiveMode, (v) => { secretReceiveMode.value = v })
watch(() => secretStore.popupMode, (v) => { secretPopupMode.value = v })

const settings = reactive({
  closeBehavior: 'ask',

  alwaysOnTop: false,
  trayNotification: true,
  messagePreview: true,
  hardwareAcceleration: true,
  maxMemory: '0',
  downloadPath: '',
  secretChatAntiCapture: false
})

const permissions = reactive({
  permissionsGranted: false,
  screenCaptureGranted: false,
  audioCaptureGranted: false
})

const systemInfo = reactive({
  cpu: 0,
  memory: {
    usagePercent: 0,
    used: 0,
    total: 0
  },
  process: {
    rss: 0,
    heapUsed: 0,
    heapTotal: 0
  },
  // 按进程类型拆分的工作集，用于展示内存构成
  byType: {
    main: 0,
    renderer: 0,
    gpu: 0
  }
})

const cacheBytes = ref(0)
const cleaning = ref(false)
const cleaningTarget = ref('')
let monitorTimer = null

const showConfirmModal = ref(false)
const confirmMessage = ref('')
const confirmActionText = ref('确定')
let confirmCallback = null

const toastVisible = ref(false)
const toastError = ref(false)
const toastMessage = ref('')
let toastTimer = null

// ── 检查更新 ──
const appVersion = ref('')
const updateChecking = ref(false)
const updateInfo = ref(null)
const updateDownloading = ref(false)
const updateProgress = ref(0)
let offUpdateProgress = null
let offUpdateStarted = null

function formatUpdateBytes(bytes) {
  const value = Number(bytes) || 0
  if (value <= 0) return '未知大小'
  const units = ['B', 'KB', 'MB', 'GB']
  let size = value
  let index = 0
  while (size >= 1024 && index < units.length - 1) {
    size /= 1024
    index++
  }
  return `${size.toFixed(index === 0 ? 0 : 1)} ${units[index]}`
}

async function loadAppVersion() {
  try {
    if (window.electronAPI && window.electronAPI.getAppVersion) {
      appVersion.value = await window.electronAPI.getAppVersion()
    }
  } catch (e) {
    console.error('读取版本失败:', e)
  }
}

async function checkUpdate() {
  if (updateChecking.value || updateDownloading.value) return
  updateChecking.value = true
  try {
    const version = appVersion.value || '0.0.0'
    const result = await request.get(
      `/client-package/update/check?channel=PC&version=${encodeURIComponent(version)}`
    )
    if (!result || result.latest) {
      showToast('当前已是最新版本')
      return
    }
    updateInfo.value = result
    confirmMessage.value = `发现新版本 ${result.latestVersion}\n\n${result.notes || '建议更新到最新版本。'}\n\n安装包大小：${formatUpdateBytes(result.fileSize)}`
    confirmActionText.value = '下载更新'
    confirmCallback = startUpdateDownload
    showConfirmModal.value = true
  } catch (e) {
    showToast(e.message || '检查更新失败', true)
  } finally {
    updateChecking.value = false
  }
}

async function startUpdateDownload() {
  showConfirmModal.value = false
  if (!updateInfo.value) return
  // 以主进程设置为准，避免页面刚打开时 settings 尚未加载完成造成误判。
  try {
    if (window.electronAPI && window.electronAPI.getSettings) {
      const current = await window.electronAPI.getSettings()
      if (current) settings.downloadPath = current.downloadPath || ''
    }
  } catch (e) {
    // 读取失败时继续用页面内的值
  }
  // 需求：下载前必须确认用户已配置下载路径，否则拒绝下载。
  if (!settings.downloadPath) {
    showToast('请先在「文件与存储」配置默认下载路径', true)
    return
  }
  if (!window.electronAPI || !window.electronAPI.downloadFromUrl) {
    showToast('当前环境不支持下载安装包', true)
    return
  }

  updateProgress.value = 0
  updateDownloading.value = true
  let updateTaskId = ''
  offUpdateStarted = window.electronAPI.onDownloadStarted((data) => {
    if (data && data.filename === updateInfo.value.fileName) {
      updateTaskId = data.taskId
    }
  })
  offUpdateProgress = window.electronAPI.onDownloadProgress((data) => {
    if (!data || !data.totalBytes) return
    if (updateTaskId && data.taskId !== updateTaskId) return
    updateProgress.value = Math.min(100, (data.receivedBytes / data.totalBytes) * 100)
  })

  try {
    const url = new URL(updateInfo.value.downloadUrl, window.location.origin).href
    const result = await window.electronAPI.downloadFromUrl(url, updateInfo.value.fileName)
    if (!result || !result.success) {
      showToast(
        result && result.requireConfig
          ? '请先配置默认下载路径'
          : (result && result.message) || '下载失败',
        true
      )
      return
    }
    updateProgress.value = 100
    showToast(`安装包已下载：${result.savePath}`)
  } catch (e) {
    console.error('下载安装包失败:', e)
    showToast('下载安装包失败', true)
  } finally {
    updateDownloading.value = false
    if (offUpdateProgress) {
      offUpdateProgress()
      offUpdateProgress = null
    }
    if (offUpdateStarted) {
      offUpdateStarted()
      offUpdateStarted = null
    }
  }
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

async function loadSettings() {
  try {
    if (window.electronAPI && window.electronAPI.getSettings) {
      const saved = await window.electronAPI.getSettings()
      if (saved) {
        Object.assign(settings, saved)
      }
    }
  } catch (e) {
    console.error('加载设置失败:', e)
  }
}

async function saveSetting(key) {
  try {
    if (window.electronAPI && window.electronAPI.setSettings) {
      const result = await window.electronAPI.setSettings({ [key]: settings[key] })
      if (result.success) {
        if (result.restartNeeded) {
          showToast('此设置需要重启应用后生效', false)
        }
        showToast('设置已保存', false)
      } else {
        showToast('保存设置失败', true)
      }
    }
  } catch (e) {
    console.error('保存设置失败:', e)
    showToast('保存设置失败', true)
  }
}

async function selectDownloadPath() {
  try {
    if (window.electronAPI && window.electronAPI.selectDownloadPath) {
      const result = await window.electronAPI.selectDownloadPath()
      if (result.success && result.path) {
        settings.downloadPath = result.path
        await saveSetting('downloadPath')
        showToast('下载路径已更新', false)
      }
    }
  } catch (e) {
    console.error('选择路径失败:', e)
    showToast('选择路径失败', true)
  }
}

function confirmClearData() {
  confirmMessage.value = '确定要清除所有本地数据吗？\n\n这将清除：\n• 登录记录和记住的用户名\n• 主题设置\n• 权限状态\n• 自定义设置\n\n⚠️ 清除后将自动退出登录\n此操作不可恢复！'
  confirmActionText.value = '确认清除'
  confirmCallback = handleClearData
  showConfirmModal.value = true
}

async function handleClearData() {
  showConfirmModal.value = false
  try {
    if (window.electronAPI && window.electronAPI.clearLocalData) {
      const result = await window.electronAPI.clearLocalData()
      if (result.success) {
        showToast('本地数据已清除，正在退出登录...', false)
        await performLogout()
      } else {
        showToast('清除失败', true)
      }
    }
  } catch (e) {
    console.error('清除数据失败:', e)
    showToast('清除数据失败', true)
  }
}

async function performLogout() {
  try {
    await logout()
  } catch (e) {
    console.error('退出登录请求失败:', e)
  }
  await clearTokens()
  // 退出仅断开会话；账号仍保留在账号列表中，下次可一键登录
  // 用户显式清除全部本地数据：设备身份与免验证凭证一起作废，下次需重新滑动
  localStorage.removeItem('deviceId')
  clearCaptchaPass()
  // 桌面端退回桌面登录页；Web 端回登录页
  await returnToLogin(router)
}

function handleConfirm() {
  if (confirmCallback) {
    confirmCallback()
    confirmCallback = null
  }
}

async function loadPermissions() {
  try {
    if (window.electronAPI && window.electronAPI.getPermissionStatus) {
      const status = await window.electronAPI.getPermissionStatus()
      if (status) {
        Object.assign(permissions, status)
      }
    }
  } catch (e) {
    console.error('加载权限状态失败:', e)
  }
}

function confirmResetPermissions() {
  confirmMessage.value = '确定要重置所有权限吗？\n\n下次使用屏幕共享、录屏或音频相关功能时将重新请求授权。'
  confirmActionText.value = '确认重置'
  confirmCallback = handleResetPermissions
  showConfirmModal.value = true
}

async function handleResetPermissions() {
  showConfirmModal.value = false
  try {
    if (window.electronAPI && window.electronAPI.resetPermissions) {
      const result = await window.electronAPI.resetPermissions()
      if (result.success) {
        showToast('权限已重置', false)
        await loadPermissions()
      } else {
        showToast('重置权限失败', true)
      }
    }
  } catch (e) {
    console.error('重置权限失败:', e)
    showToast('重置权限失败', true)
  }
}

async function handleRequestScreenPermission() {
  try {
    if (window.electronAPI && window.electronAPI.requestScreenPermission) {
      const result = await window.electronAPI.requestScreenPermission()
      if (result.success) {
        showToast(result.message, false)
        await loadPermissions()
      } else {
        showToast(result.message || '授权失败', true)
      }
    }
  } catch (e) {
    console.error('请求屏幕权限失败:', e)
    showToast('请求屏幕权限失败', true)
  }
}

async function handleRequestAudioPermission() {
  try {
    if (window.electronAPI && window.electronAPI.requestAudioPermission) {
      const result = await window.electronAPI.requestAudioPermission()
      if (result.success) {
        showToast(result.message, false)
        await loadPermissions()
      } else {
        showToast(result.message || '授权失败', true)
      }
    }
  } catch (e) {
    console.error('请求音频权限失败:', e)
    showToast('请求音频权限失败', true)
  }
}

async function handleRequestAllPermissions() {
  try {
    if (window.electronAPI && window.electronAPI.requestAllPermissions) {
      const result = await window.electronAPI.requestAllPermissions()
      if (result.success) {
        showToast(result.message, false)
        await loadPermissions()
      } else {
        showToast(result.message || '授权失败', true)
      }
    }
  } catch (e) {
    console.error('请求所有权限失败:', e)
    showToast('请求所有权限失败', true)
  }
}

function formatBytes(bytes) {
  if (!bytes || bytes === 0) return '0 B'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  const i = Math.floor(Math.log(bytes) / Math.log(1024))
  const val = bytes / Math.pow(1024, i)
  return val < 10 ? val.toFixed(2) + ' ' + units[i] : val.toFixed(1) + ' ' + units[i]
}

async function loadSystemInfo() {
  try {
    if (window.electronAPI && window.electronAPI.getSystemInfo) {
      const info = await window.electronAPI.getSystemInfo()
      if (!info) return
      systemInfo.cpu = info.cpu
      systemInfo.memory = info.memory
      systemInfo.process = info.process

      const byType = { main: 0, renderer: 0, gpu: 0 }
      for (const proc of info.processes || []) {
        const bytes = proc.memory || 0
        if (proc.type === 'Browser') byType.main += bytes
        else if (proc.type === 'Tab') byType.renderer += bytes
        else if (proc.type === 'GPU') byType.gpu += bytes
      }
      systemInfo.byType = byType
    }
  } catch (e) {
    console.error('获取系统信息失败:', e)
  }
}

async function loadCacheSize() {
  try {
    if (window.electronAPI && window.electronAPI.getCacheSize) {
      const res = await window.electronAPI.getCacheSize()
      if (res && res.success) cacheBytes.value = res.bytes || 0
    }
  } catch (e) {
    console.error('获取缓存大小失败:', e)
  }
}

/** 各项内存清理共用：加锁、提示结果、刷新监控数据 */
async function runClean(target, label) {
  if (cleaning.value) return
  if (!window.electronAPI || !window.electronAPI.cleanMemory) {
    showToast('当前环境不支持该操作', true)
    return
  }
  cleaning.value = true
  cleaningTarget.value = label
  try {
    const result = await window.electronAPI.cleanMemory(target)
    const ok = !!(result && result.success)
    showToast(result && result.message ? result.message : (ok ? '清理完成' : '清理失败'), !ok)
    await Promise.all([loadSystemInfo(), loadCacheSize()])
  } catch (e) {
    console.error('清理内存失败:', e)
    showToast('清理失败: ' + e.message, true)
  } finally {
    cleaning.value = false
    cleaningTarget.value = ''
  }
}

async function handleCleanCache() {
  if (cleaning.value) return
  if (!window.electronAPI || !window.electronAPI.cleanCache) {
    showToast('当前环境不支持该操作', true)
    return
  }
  cleaning.value = true
  cleaningTarget.value = '缓存'
  try {
    const result = await window.electronAPI.cleanCache()
    const ok = !!(result && result.success)
    showToast(ok ? '磁盘缓存已清理' : ('清理失败' + (result && result.message ? ': ' + result.message : '')), !ok)
    await Promise.all([loadCacheSize(), loadSystemInfo()])
  } catch (e) {
    console.error('清理缓存失败:', e)
    showToast('清理缓存失败: ' + e.message, true)
  } finally {
    cleaning.value = false
    cleaningTarget.value = ''
  }
}

function handleCleanRendererCache() {
  runClean('renderer-cache', '渲染进程缓存')
}

function handleCleanRendererGC() {
  runClean('renderer-gc', '渲染进程内存')
}

function handleCleanMainGC() {
  runClean('main-gc', '主进程内存')
}

function confirmReloadBackground() {
  confirmMessage.value = '将重载所有隐藏的后台窗口以释放内存。\n\n后台窗口里未发送的输入、滚动位置等界面状态会丢失，登录状态不受影响。是否继续？'
  confirmActionText.value = '确认重载'
  confirmCallback = () => {
    showConfirmModal.value = false
    runClean('reload-background', '后台窗口')
  }
  showConfirmModal.value = true
}

function confirmCrashRestart() {
  confirmMessage.value = '清理后会关闭 EIM 平台，然后自动重启 EIM。\n\n请确认当前没有正在进行的通话、录屏或文件下载。是否继续？'
  confirmActionText.value = '确认重启'
  confirmCallback = () => {
    showConfirmModal.value = false
    runClean('crash-restart', '强制重启')
  }
  showConfirmModal.value = true
}

function startMonitor() {
  if (monitorTimer) clearInterval(monitorTimer)
  // 页面不可见时跳过采样，回来立即刷新一次
  monitorTimer = setInterval(() => {
    if (document.visibilityState === 'visible') loadSystemInfo()
  }, 5000)
}

function onVisibilityChange() {
  if (document.visibilityState === 'visible') loadSystemInfo()
}

onMounted(() => {
  loadSettings()
  loadPermissions()
  loadSystemInfo()
  loadCacheSize()
  loadAppVersion()
  startMonitor()
  document.addEventListener('visibilitychange', onVisibilityChange)
})

onBeforeUnmount(() => {
  if (monitorTimer) {
    clearInterval(monitorTimer)
    monitorTimer = null
  }
  if (offUpdateProgress) {
    offUpdateProgress()
    offUpdateProgress = null
  }
  if (offUpdateStarted) {
    offUpdateStarted()
    offUpdateStarted = null
  }
  document.removeEventListener('visibilitychange', onVisibilityChange)
})
</script>

<style scoped>
.electron-settings {
  height: 100%;
  overflow-y: auto;
  padding: 24px 32px;
  background: #f8fafc;
}

.settings-header {
  margin-bottom: 28px;
  padding-bottom: 16px;
  border-bottom: 1px solid #e2e8f0;
}

.settings-header h2 {
  font-size: 22px;
  color: #1e293b;
  margin: 0 0 6px 0;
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
  box-shadow: 0 1px 3px rgba(0,0,0,0.05);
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
  line-height: 1.4;
}

.setting-control {
  flex-shrink: 0;
}

.setting-select {
  padding: 6px 12px;
  border: 1px solid #d1d5db;
  border-radius: 6px;
  font-size: 13px;
  color: #1e293b;
  background: #fff;
  cursor: pointer;
  min-width: 140px;
  outline: none;
  transition: border-color 0.2s;
}

.setting-select:focus {
  border-color: #1e88e5;
  box-shadow: 0 0 0 2px rgba(30, 136, 229, 0.15);
}

/* Switch 开关 */
.switch {
  position: relative;
  display: inline-block;
  width: 44px;
  height: 24px;
  cursor: pointer;
}

.switch input {
  opacity: 0;
  width: 0;
  height: 0;
}

.switch-slider {
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background-color: #cbd5e1;
  border-radius: 24px;
  transition: 0.3s;
}

.switch-slider::before {
  content: '';
  position: absolute;
  height: 18px;
  width: 18px;
  left: 3px;
  bottom: 3px;
  background-color: #fff;
  border-radius: 50%;
  transition: 0.3s;
}

.switch input:checked + .switch-slider {
  background-color: #1e88e5;
}

.switch input:checked + .switch-slider::before {
  transform: translateX(20px);
}

/* 路径选择器 */
.path-picker {
  display: flex;
  align-items: center;
  gap: 8px;
  max-width: 360px;
}

.path-display {
  flex: 1;
  font-size: 12px;
  color: #64748b;
  background: #f8fafc;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  padding: 6px 10px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 240px;
}

.btn-path-select {
  padding: 6px 12px;
  background: #f1f5f9;
  border: 1px solid #d1d5db;
  border-radius: 6px;
  font-size: 12px;
  color: #475569;
  cursor: pointer;
  white-space: nowrap;
  display: flex;
  align-items: center;
  gap: 4px;
  transition: all 0.2s;
}

.btn-path-select:hover {
  background: #e2e8f0;
}

.btn-danger {
  padding: 7px 16px;
  background: #fef2f2;
  border: 1px solid #fecaca;
  border-radius: 6px;
  font-size: 13px;
  color: #dc2626;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  transition: all 0.2s;
}

.btn-danger:hover {
  background: #fee2e2;
  border-color: #fca5a5;
}

.btn-primary {
  padding: 7px 16px;
  background: #eff6ff;
  border: 1px solid #bfdbfe;
  border-radius: 6px;
  font-size: 13px;
  color: #2563eb;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  transition: all 0.2s;
}

.btn-primary:hover {
  background: #dbeafe;
  border-color: #93c5fd;
}

/* 权限状态标签 */
.permission-status {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 12px;
  border-radius: 20px;
  font-size: 13px;
  font-weight: 500;
}

.permission-status.granted {
  background: #ecfdf5;
  color: #059669;
}

.permission-status.denied {
  background: #fef2f2;
  color: #dc2626;
}

.permission-status i {
  font-size: 14px;
}

/* 权限操作容器 */
.permission-action {
  display: flex;
  align-items: center;
  gap: 10px;
}

/* 授权按钮 */
.btn-grant {
  padding: 5px 12px;
  background: #ecfdf5;
  border: 1px solid #a7f3d0;
  border-radius: 6px;
  font-size: 12px;
  color: #059669;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 4px;
  transition: all 0.2s;
}

.btn-grant:hover {
  background: #d1fae5;
  border-color: #6ee7b7;
}

/* 确认弹窗 */
.settings-modal-overlay {
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(0,0,0,0.5);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 9999;
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.25s;
}

.settings-modal-overlay.active {
  opacity: 1;
  pointer-events: auto;
}

.settings-modal {
  background: #fff;
  border-radius: 12px;
  padding: 0;
  width: 420px;
  max-width: 90vw;
  box-shadow: 0 20px 60px rgba(0,0,0,0.2);
  overflow: hidden;
}

.settings-modal-header {
  padding: 20px 24px 12px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.settings-modal-header i {
  font-size: 20px;
  color: #f59e0b;
}

.settings-modal-header h3 {
  font-size: 16px;
  color: #1e293b;
  margin: 0;
}

.settings-modal-body {
  padding: 0 24px 20px;
  font-size: 14px;
  color: #475569;
  line-height: 1.6;
  white-space: pre-line;
}

.settings-modal-footer {
  padding: 12px 24px;
  background: #f8fafc;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.modal-btn-cancel {
  padding: 8px 20px;
  background: #fff;
  border: 1px solid #d1d5db;
  border-radius: 6px;
  font-size: 13px;
  color: #475569;
  cursor: pointer;
}

.modal-btn-cancel:hover {
  background: #f1f5f9;
}

.modal-btn-confirm {
  padding: 8px 20px;
  background: #dc2626;
  border: none;
  border-radius: 6px;
  font-size: 13px;
  color: #fff;
  cursor: pointer;
}

.modal-btn-confirm:hover {
  background: #b91c1c;
}

/* Toast 提示 */
.settings-toast {
  position: fixed;
  bottom: 24px;
  left: 50%;
  transform: translateX(-50%) translateY(100px);
  background: #1e293b;
  color: #fff;
  padding: 10px 20px;
  border-radius: 8px;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 8px;
  z-index: 10000;
  opacity: 0;
  transition: all 0.35s ease;
  box-shadow: 0 4px 12px rgba(0,0,0,0.2);
}

.settings-toast.active {
  opacity: 1;
  transform: translateX(-50%) translateY(0);
}

.settings-toast.error {
  background: #dc2626;
}

.settings-toast i {
  font-size: 16px;
}

/* 资源监控 */
.monitor-grid {
  display: grid;
  grid-template-columns: 1fr 1fr 1fr;
  gap: 16px;
  margin-bottom: 16px;
}

.monitor-item {
  background: #f8fafc;
  border: 1px solid #e8ecf1;
  border-radius: 8px;
  padding: 16px;
}

.monitor-header {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-bottom: 8px;
}

.monitor-header i {
  font-size: 14px;
  color: #64748b;
  width: 16px;
  text-align: center;
}

.monitor-label {
  font-size: 12px;
  color: #64748b;
}

.monitor-value {
  font-size: 28px;
  font-weight: 700;
  color: #1e293b;
  line-height: 1.2;
  margin-bottom: 8px;
}

.monitor-unit {
  font-size: 14px;
  font-weight: 500;
  color: #94a3b8;
  margin-left: 2px;
}

.monitor-bar {
  height: 4px;
  background: #e2e8f0;
  border-radius: 4px;
  overflow: hidden;
  margin-bottom: 6px;
}

.monitor-bar-fill {
  height: 100%;
  background: #1e88e5;
  border-radius: 4px;
  transition: width 0.6s ease;
}

.monitor-bar-fill.memory-fill {
  background: #10b981;
}

.monitor-sub {
  font-size: 11px;
  color: #94a3b8;
  margin-top: 2px;
}

.monitor-actions {
  display: flex;
  align-items: center;
  gap: 16px;
  padding-top: 12px;
  border-top: 1px solid #f1f5f9;
}

.btn-clean {
  padding: 8px 20px;
  background: #f0fdf4;
  border: 1px solid #bbf7d0;
  border-radius: 6px;
  font-size: 13px;
  color: #16a34a;
  cursor: pointer;
  display: flex;
  align-items: center;
  gap: 6px;
  transition: all 0.2s;
}

.btn-clean:hover:not(:disabled) {
  background: #dcfce7;
  border-color: #86efac;
}

.btn-clean:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.monitor-hint {
  font-size: 11px;
  color: #94a3b8;
  display: flex;
  align-items: center;
  gap: 4px;
}

/* 内存清理：每项单独执行 */
.clean-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid #f1f5f9;
}

.clean-actions .btn-primary,
.clean-actions .btn-danger {
  padding: 7px 14px;
  font-size: 13px;
}

.clean-note {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 10px;
  font-size: 11px;
  line-height: 1.6;
  color: #94a3b8;
}

.clean-note i {
  margin-top: 3px;
}

.update-progress {
  width: 100%;
  height: 8px;
  margin: 8px 0 4px;
  background: #eef2f7;
  border-radius: 4px;
  overflow: hidden;
}

.update-progress-bar {
  height: 100%;
  background: #2f6bff;
  border-radius: 4px;
  transition: width 0.2s ease;
}
</style>