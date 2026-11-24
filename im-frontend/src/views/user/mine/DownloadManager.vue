<template>
  <div class="download-manager">
    <div class="dm-header">
      <h1 class="dm-title">
        <i class="fas fa-download"></i> 下载管理
      </h1>
      <p class="dm-subtitle">管理您的文件下载任务</p>
    </div>

    <div class="dm-stats">
      <div class="dm-stat">
        <div class="dm-stat-icon downloading">
          <i class="fas fa-clock"></i>
        </div>
        <div class="dm-stat-info">
          <div class="dm-stat-value">{{ downloadingCount }}</div>
          <div class="dm-stat-label">下载中</div>
        </div>
      </div>
      <div class="dm-stat">
        <div class="dm-stat-icon completed">
          <i class="fas fa-check-circle"></i>
        </div>
        <div class="dm-stat-info">
          <div class="dm-stat-value">{{ completedCount }}</div>
          <div class="dm-stat-label">已完成</div>
        </div>
      </div>
      <div class="dm-stat">
        <div class="dm-stat-icon failed">
          <i class="fas fa-times-circle"></i>
        </div>
        <div class="dm-stat-info">
          <div class="dm-stat-value">{{ failedCount }}</div>
          <div class="dm-stat-label">失败</div>
        </div>
      </div>
    </div>

    <div class="dm-tabs">
      <button
          v-for="tab in tabs"
          :key="tab.key"
          class="dm-tab"
          :class="{ active: activeTab === tab.key }"
          @click="activeTab = tab.key"
      >
        <i :class="tab.icon"></i> {{ tab.label }}
        <span v-if="getTabCount(tab.key) > 0" class="dm-tab-badge">{{ getTabCount(tab.key) }}</span>
      </button>
    </div>

    <div class="dm-tasks">
      <div v-if="filteredTasks.length === 0" class="dm-empty-state">
        <i :class="emptyIcon"></i>
        <p>{{ emptyText }}</p>
      </div>

      <div v-for="task in filteredTasks" :key="task.taskId" class="dm-task">
        <div class="dm-task-icon" :class="getFileIconClass(task.filename)">
          <i :class="getFileIcon(task.filename)"></i>
        </div>

        <div class="dm-task-info">
          <div class="dm-task-name" :title="task.filename">{{ task.filename }}</div>
          <div class="dm-task-path">{{ task.savePath }}</div>

          <div class="dm-progress-bar">
            <div
                class="dm-progress-fill"
                :style="{ width: task.percent + '%' }"
                :class="getProgressClass(task)"
            ></div>
          </div>

          <div class="dm-progress-info">
            <span class="dm-progress-text">{{ task.progressText }}</span>
            <span class="dm-progress-speed" v-if="task.speed">
              <i class="fas fa-tachometer-alt"></i> {{ formatSpeed(task.speed) }}
            </span>
          </div>
        </div>

        <div class="dm-task-actions">
          <button
              v-if="task.status === 'downloading'"
              class="dm-action-btn dm-btn-cancel"
              @click="cancelDownload(task.taskId)"
              title="取消下载"
          >
            <i class="fas fa-times"></i>
          </button>
          <button
              v-if="task.status === 'completed'"
              class="dm-action-btn dm-btn-open"
              @click="openFile(task.savePath)"
              title="打开文件所在文件夹"
          >
            <i class="fas fa-folder-open"></i>
          </button>
          <button
              v-if="task.status === 'failed' || task.status === 'cancelled'"
              class="dm-action-btn dm-btn-retry"
              @click="retryDownload(task)"
              title="重新下载"
          >
            <i class="fas fa-redo"></i>
          </button>
          <button
              class="dm-action-btn dm-btn-delete"
              @click="removeTask(task.taskId)"
              title="删除记录"
          >
            <i class="fas fa-trash"></i>
          </button>
        </div>

        <div class="dm-task-status" :class="task.status">
          {{ getStatusText(task) }}
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'

const tabs = [
  { key: 'all', label: '全部', icon: 'fas fa-list' },
  { key: 'downloading', label: '下载中', icon: 'fas fa-clock' },
  { key: 'completed', label: '已完成', icon: 'fas fa-check-circle' },
  { key: 'failed', label: '失败/已取消', icon: 'fas fa-exclamation-circle' }
]

const activeTab = ref('all')
const downloadTasks = ref([])

// 从 localStorage 加载历史下载记录
function loadHistoryTasks() {
  try {
    const history = localStorage.getItem('downloadHistory')
    if (history) {
      downloadTasks.value = JSON.parse(history)
    }
  } catch (e) {
    console.error('加载下载历史失败:', e)
  }
}

// 保存下载历史到 localStorage
function saveHistoryTasks() {
  try {
    localStorage.setItem('downloadHistory', JSON.stringify(downloadTasks.value))
  } catch (e) {
    console.error('保存下载历史失败:', e)
  }
}

// 计算属性
const downloadingCount = computed(() => downloadTasks.value.filter(t => t.status === 'downloading').length)
const completedCount = computed(() => downloadTasks.value.filter(t => t.status === 'completed').length)
const failedCount = computed(() => downloadTasks.value.filter(t => t.status === 'failed' || t.status === 'cancelled').length)

const filteredTasks = computed(() => {
  switch (activeTab.value) {
    case 'downloading':
      return downloadTasks.value.filter(t => t.status === 'downloading')
    case 'completed':
      return downloadTasks.value.filter(t => t.status === 'completed')
    case 'failed':
      return downloadTasks.value.filter(t => t.status === 'failed' || t.status === 'cancelled')
    default:
      return downloadTasks.value
  }
})

const emptyIcon = computed(() => {
  const icons = {
    all: 'fas fa-download',
    downloading: 'fas fa-clock',
    completed: 'fas fa-check-circle',
    failed: 'fas fa-exclamation-circle'
  }
  return icons[activeTab.value] || 'fas fa-download'
})

const emptyText = computed(() => {
  const texts = {
    all: '暂无下载任务',
    downloading: '没有正在进行的下载',
    completed: '没有已完成的下载',
    failed: '没有失败或已取消的下载'
  }
  return texts[activeTab.value] || '暂无下载任务'
})

// 工具函数
function formatFileSize(bytes) {
  if (bytes === 0 || !bytes) return '0 B'
  const k = 1024
  const sizes = ['B', 'KB', 'MB', 'GB']
  const i = Math.floor(Math.log(bytes) / Math.log(k))
  return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + ' ' + sizes[i]
}

function formatSpeed(bytesPerSecond) {
  if (!bytesPerSecond || bytesPerSecond === 0) return '0 B/s'
  const k = 1024
  const sizes = ['B/s', 'KB/s', 'MB/s', 'GB/s']
  const i = Math.floor(Math.log(bytesPerSecond) / Math.log(k))
  return parseFloat((bytesPerSecond / Math.pow(k, i)).toFixed(2)) + ' ' + sizes[i]
}

function getFileIcon(filename) {
  if (!filename) return 'fas fa-file'
  const ext = filename.split('.').pop().toLowerCase()
  const iconMap = {
    pdf: 'fa-file-pdf', doc: 'fa-file-word', docx: 'fa-file-word',
    xls: 'fa-file-excel', xlsx: 'fa-file-excel', csv: 'fa-file-csv',
    ppt: 'fa-file-powerpoint', pptx: 'fa-file-powerpoint',
    txt: 'fa-file-alt', rtf: 'fa-file-alt',
    jpg: 'fa-file-image', jpeg: 'fa-file-image', png: 'fa-file-image',
    gif: 'fa-file-image', bmp: 'fa-file-image', svg: 'fa-file-image',
    zip: 'fa-file-archive', rar: 'fa-file-archive', '7z': 'fa-file-archive',
    tar: 'fa-file-archive', gz: 'fa-file-archive',
    mp3: 'fa-file-audio', wav: 'fa-file-audio', ogg: 'fa-file-audio',
    mp4: 'fa-file-video', avi: 'fa-file-video', mov: 'fa-file-video',
    wmv: 'fa-file-video', mkv: 'fa-file-video', webm: 'fa-file-video'
  }
  return 'fas ' + (iconMap[ext] || 'fa-file')
}

function getFileIconClass(filename) {
  if (!filename) return 'other'
  const ext = filename.split('.').pop().toLowerCase()
  const classMap = {
    pdf: 'pdf', doc: 'word', docx: 'word',
    xls: 'excel', xlsx: 'excel', csv: 'excel',
    ppt: 'ppt', pptx: 'ppt',
    jpg: 'image', jpeg: 'image', png: 'image',
    gif: 'image', bmp: 'image', svg: 'image',
    zip: 'archive', rar: 'archive', '7z': 'archive',
    mp3: 'audio', wav: 'audio',
    mp4: 'video', avi: 'video', mov: 'video',
    wmv: 'video', mkv: 'video', webm: 'video'
  }
  return classMap[ext] || 'other'
}

function getProgressClass(task) {
  if (task.status === 'completed') return 'completed'
  if (task.status === 'failed' || task.status === 'cancelled') return 'failed'
  return 'downloading'
}

function getStatusText(task) {
  const texts = {
    downloading: '下载中',
    completed: '下载完成',
    failed: '下载失败',
    cancelled: '已取消'
  }
  return texts[task.status] || '未知'
}

function getTabCount(tabKey) {
  switch (tabKey) {
    case 'downloading': return downloadingCount.value
    case 'completed': return completedCount.value
    case 'failed': return failedCount.value
    default: return downloadTasks.value.length
  }
}

// 下载操作
async function cancelDownload(taskId) {
  try {
    const result = await window.electronAPI.cancelDownload(taskId)
    if (result.success) {
      const task = downloadTasks.value.find(t => t.taskId === taskId)
      if (task) {
        task.status = 'cancelled'
        saveHistoryTasks()
      }
    }
  } catch (error) {
    console.error('取消下载失败:', error)
  }
}

async function openFile(filePath) {
  try {
    await window.electronAPI.openFolder(filePath)
  } catch (error) {
    console.error('打开文件夹失败:', error)
    alert('无法打开文件所在文件夹')
  }
}

function retryDownload(task) {
  // 重新触发下载，需要从原有的下载源重新获取
  // 这里需要根据实际情况实现，暂时只重置状态
  downloadTasks.value = downloadTasks.value.filter(t => t.taskId !== task.taskId)
  saveHistoryTasks()
  // 实际应用中应该调用相应的下载方法
  alert('请重新从文件源触发下载')
}

function removeTask(taskId) {
  downloadTasks.value = downloadTasks.value.filter(t => t.taskId !== taskId)
  saveHistoryTasks()
}

// IPC 事件处理
function handleDownloadStarted(data) {
  const task = {
    taskId: data.taskId,
    filename: data.filename,
    savePath: data.savePath,
    totalBytes: data.totalBytes,
    receivedBytes: 0,
    speed: 0,
    percent: 0,
    progressText: '0%',
    status: 'downloading',
    url: '' // 后续可以保存用于重试
  }
  downloadTasks.value.unshift(task)
}

function handleDownloadProgress(data) {
  const task = downloadTasks.value.find(t => t.taskId === data.taskId)
  if (task) {
    task.receivedBytes = data.receivedBytes
    task.totalBytes = data.totalBytes
    task.speed = data.speed
    task.status = data.state === 'progressing' ? 'downloading' : 'failed'

    if (data.totalBytes > 0) {
      task.percent = Math.round((data.receivedBytes / data.totalBytes) * 100)
      task.progressText = `${task.percent}% (${formatFileSize(data.receivedBytes)} / ${formatFileSize(data.totalBytes)})`
    } else {
      task.percent = 0
      task.progressText = `${formatFileSize(data.receivedBytes)}`
    }
  }
}

function handleDownloadDone(data) {
  const task = downloadTasks.value.find(t => t.taskId === data.taskId)
  if (task) {
    task.savePath = data.savePath || task.savePath
    task.totalBytes = data.totalBytes || task.totalBytes

    if (data.state === 'completed') {
      task.status = 'completed'
      task.percent = 100
      task.progressText = `100% (${formatFileSize(task.totalBytes)})`
    } else if (data.state === 'cancelled') {
      task.status = 'cancelled'
      task.percent = 0
      task.progressText = '已取消'
    } else {
      task.status = 'failed'
      task.progressText = '下载失败'
    }

    saveHistoryTasks()
  }
}

let offDownloadStarted = null
let offDownloadProgress = null
let offDownloadDone = null

onMounted(() => {
  loadHistoryTasks()

  if (window.electronAPI) {
    offDownloadStarted = window.electronAPI.onDownloadStarted(handleDownloadStarted)
    offDownloadProgress = window.electronAPI.onDownloadProgress(handleDownloadProgress)
    offDownloadDone = window.electronAPI.onDownloadDone(handleDownloadDone)
  }
})

onUnmounted(() => {
  if (offDownloadStarted) offDownloadStarted()
  if (offDownloadProgress) offDownloadProgress()
  if (offDownloadDone) offDownloadDone()
  offDownloadStarted = null
  offDownloadProgress = null
  offDownloadDone = null
})
</script>

<style scoped>
.download-manager {
  height: 100%;
  overflow-y: auto;
  background: #f8fafc;
  padding: 24px 32px;
}

.dm-header {
  margin-bottom: 28px;
  padding-bottom: 16px;
  border-bottom: 1px solid #e2e8f0;
}

.dm-title {
  font-size: 22px;
  color: #1e293b;
  margin: 0 0 6px 0;
  display: flex;
  align-items: center;
  gap: 10px;
}

.dm-title i {
  color: #64748b;
  font-size: 22px;
}

.dm-subtitle {
  font-size: 13px;
  color: #94a3b8;
  margin: 0;
}

.dm-stats {
  display: flex;
  justify-content: center;
  gap: 24px;
  margin-bottom: 24px;
}

.dm-stat {
  display: flex;
  align-items: center;
  gap: 14px;
  background: #ffffff;
  padding: 16px 24px;
  border-radius: 10px;
  border: 1px solid #e8ecf1;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.05);
}

.dm-stat-icon {
  width: 42px;
  height: 42px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  color: #fff;
}

.dm-stat-icon.downloading {
  background: #1e88e5;
}

.dm-stat-icon.completed {
  background: #059669;
}

.dm-stat-icon.failed {
  background: #dc2626;
}

.dm-stat-info {
  display: flex;
  flex-direction: column;
}

.dm-stat-value {
  font-size: 22px;
  font-weight: 600;
  color: #1e293b;
}

.dm-stat-label {
  font-size: 12px;
  color: #94a3b8;
}

.dm-tabs {
  display: flex;
  justify-content: center;
  gap: 4px;
  margin-bottom: 24px;
  flex-wrap: wrap;
}

.dm-tab {
  padding: 8px 20px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  color: #64748b;
  cursor: pointer;
  font-size: 13px;
  font-weight: 500;
  transition: all 0.2s ease;
  display: flex;
  align-items: center;
  gap: 6px;
}

.dm-tab:hover {
  background: #f1f5f9;
  color: #334155;
}

.dm-tab.active {
  background: #eff6ff;
  color: #1e88e5;
  border-color: #bfdbfe;
}

.dm-tab-badge {
  background: #e2e8f0;
  color: #64748b;
  font-size: 11px;
  padding: 1px 7px;
  border-radius: 10px;
  font-weight: 600;
}

.dm-tab.active .dm-tab-badge {
  background: #dbeafe;
  color: #1e88e5;
}

.dm-tasks {
  max-width: 800px;
  margin: 0 auto;
}

.dm-empty-state {
  text-align: center;
  padding: 60px 20px;
  background: #ffffff;
  border-radius: 10px;
  border: 1px solid #e8ecf1;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.05);
}

.dm-empty-state i {
  font-size: 48px;
  color: #cbd5e1;
  margin-bottom: 16px;
}

.dm-empty-state p {
  font-size: 15px;
  color: #94a3b8;
  margin: 0;
}

.dm-task {
  background: #ffffff;
  border-radius: 10px;
  padding: 16px 20px;
  margin-bottom: 12px;
  display: flex;
  align-items: center;
  gap: 14px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.05);
  border: 1px solid #e8ecf1;
  transition: box-shadow 0.2s ease;
}

.dm-task:hover {
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
}

.dm-task-icon {
  width: 44px;
  height: 44px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
  color: #fff;
  flex-shrink: 0;
}

.dm-task-icon.pdf {
  background: #dc2626;
}

.dm-task-icon.word {
  background: #2563eb;
}

.dm-task-icon.excel {
  background: #059669;
}

.dm-task-icon.ppt {
  background: #d97706;
}

.dm-task-icon.image {
  background: #7c3aed;
}

.dm-task-icon.archive {
  background: #64748b;
}

.dm-task-icon.audio {
  background: #0891b2;
}

.dm-task-icon.video {
  background: #ea580c;
}

.dm-task-icon.other {
  background: #94a3b8;
}

.dm-task-info {
  flex: 1;
  min-width: 0;
}

.dm-task-name {
  font-size: 14px;
  font-weight: 500;
  color: #1e293b;
  margin-bottom: 4px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.dm-task-path {
  font-size: 12px;
  color: #94a3b8;
  margin-bottom: 8px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.dm-progress-bar {
  height: 6px;
  background: #f1f5f9;
  border-radius: 3px;
  overflow: hidden;
  margin-bottom: 6px;
}

.dm-progress-fill {
  height: 100%;
  border-radius: 3px;
  transition: width 0.3s ease;
}

.dm-progress-fill.downloading {
  background: #1e88e5;
}

.dm-progress-fill.completed {
  background: #059669;
}

.dm-progress-fill.failed {
  background: #dc2626;
}

.dm-progress-info {
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.dm-progress-text {
  font-size: 12px;
  color: #94a3b8;
}

.dm-progress-speed {
  font-size: 12px;
  color: #1e88e5;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 4px;
}

.dm-task-actions {
  display: flex;
  gap: 6px;
  flex-shrink: 0;
}

.dm-action-btn {
  width: 32px;
  height: 32px;
  border-radius: 6px;
  border: none;
  cursor: pointer;
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s ease;
}

.dm-btn-cancel {
  background: #fef2f2;
  color: #dc2626;
}

.dm-btn-cancel:hover {
  background: #fee2e2;
}

.dm-btn-open {
  background: #ecfdf5;
  color: #059669;
}

.dm-btn-open:hover {
  background: #d1fae5;
}

.dm-btn-retry {
  background: #eff6ff;
  color: #2563eb;
}

.dm-btn-retry:hover {
  background: #dbeafe;
}

.dm-btn-delete {
  background: #f8fafc;
  color: #94a3b8;
}

.dm-btn-delete:hover {
  background: #f1f5f9;
  color: #64748b;
}

.dm-task-status {
  font-size: 12px;
  font-weight: 500;
  padding: 3px 10px;
  border-radius: 20px;
  flex-shrink: 0;
}

.dm-task-status.downloading {
  background: #eff6ff;
  color: #2563eb;
}

.dm-task-status.completed {
  background: #ecfdf5;
  color: #059669;
}

.dm-task-status.failed {
  background: #fef2f2;
  color: #dc2626;
}

.dm-task-status.cancelled {
  background: #f8fafc;
  color: #94a3b8;
}

@media (max-width: 768px) {
  .download-manager {
    padding: 16px;
  }

  .dm-title {
    font-size: 18px;
  }

  .dm-stats {
    gap: 12px;
    flex-wrap: wrap;
  }

  .dm-stat {
    padding: 12px 16px;
  }

  .dm-stat-icon {
    width: 36px;
    height: 36px;
    font-size: 16px;
  }

  .dm-stat-value {
    font-size: 18px;
  }

  .dm-task {
    flex-direction: column;
    align-items: flex-start;
    gap: 10px;
    padding: 14px 16px;
  }

  .dm-task-info {
    width: 100%;
  }

  .dm-task-actions {
    width: 100%;
    justify-content: flex-end;
  }

  .dm-task-status {
    align-self: flex-start;
  }
}
</style>