<template>
  <div class="file-transfer-page">
    <!-- 侧边栏 -->
    <div class="ft-sidebar">
      <div class="sidebar-header">
        <div class="user-info">
          <div
            class="user-avatar"
            :style="getAvatarStyle(myUsername)"
          >
            <template v-if="!avatarCache[myUsername]">
              {{ getAvatarLetter(myUsername) }}
            </template>
          </div>
          <div class="user-name">{{ myUsername }}</div>
        </div>
      </div>
      <div class="search-box">
        <i class="fas fa-search"></i>
        <input
          type="text"
          v-model="contactSearch"
          placeholder="搜索联系人..."
        >
      </div>
      <div class="contacts-list" @scroll="onContactListScroll">
        <div v-if="contactsLoading" class="no-contacts">
          <i class="fas fa-spinner fa-spin"></i> 加载中...
        </div>
        <div v-else-if="filteredContacts.length === 0" class="no-contacts">
          {{ contactSearch ? '没有匹配的联系人' : '暂无联系人' }}
        </div>
        <div
          v-for="contact in filteredContacts"
          :key="contact.username"
          class="contact-item"
          :class="{ active: currentContact === contact.username }"
          @click="selectContact(contact)"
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
              {{ contact.online ? '在线' : '离线' }}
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
    <div class="ft-main">
      <!-- 未选择联系人 -->
      <div v-if="!currentContact" class="no-contact-selected">
        <i class="fas fa-user-friends"></i>
        <p>请从左侧选择联系人</p>
        <div class="hint">选择联系人后可以查看共享文件、发送和接收文件</div>
      </div>

      <!-- 文件传输窗口 -->
      <div v-else class="file-transfer-window" :class="{ active: !!currentContact }">
        <div class="file-transfer-header">
          <div class="contact-info-bar">
            <div
              class="contact-avatar"
              :style="getAvatarStyle(currentContact)"
            >
              <template v-if="!avatarCache[currentContact]">
                {{ getAvatarLetter(currentContact) }}
              </template>
            </div>
            <div class="contact-name">{{ currentContact }}</div>
            <div class="contact-status" :class="currentContactOnline ? 'online' : 'offline'">
              {{ currentContactOnline ? '在线' : '离线' }}
            </div>
          </div>
        </div>

        <div class="file-transfer-tabs">
          <div
            v-for="tab in fileTabs"
            :key="tab.key"
            class="tab"
            :class="{ active: activeFileTab === tab.key }"
            @click="switchFileTab(tab.key)"
          >
            {{ tab.label }}
          </div>
        </div>

        <div class="file-list-container">
          <div v-if="isLoadingFiles" class="empty-state">
            <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
            <p>加载中...</p>
          </div>
          <div v-else-if="currentFiles.length === 0" class="empty-state">
            <i :class="emptyIcon"></i>
            <p>{{ emptyText }}</p>
          </div>
          <div v-else class="files-grid">
            <div v-for="file in currentFiles" :key="file.id" class="file-card">
              <div class="file-icon">
                <i class="fas fa-file-archive"></i>
              </div>
              <div class="file-name" :title="file.fileName">{{ file.fileName }}</div>
              <div class="file-meta">
                <span>{{ fileDirectionLabel(file) }}</span>
                <span>{{ formatFileSize(file.fileSize) }}</span>
              </div>
              <div class="file-actions">
                <button class="file-action-btn download" @click="downloadFile(file.id)">
                  <i class="fas fa-download"></i> 下载
                </button>
                <button class="file-action-btn view" @click="viewZipContents(file.id)">
                  <i class="fas fa-eye"></i> 查看
                </button>
                <button
                  v-if="file.senderUsername === myUsername"
                  class="file-action-btn delete"
                  @click="deleteFile(file.id)"
                >
                  <i class="fas fa-trash"></i> 删除
                </button>
              </div>
              <div class="file-time">{{ formatTime(file.sentTime) }}</div>
            </div>
          </div>
        </div>

        <div class="file-upload-area">
          <input
            type="file"
            ref="fileInputRef"
            accept=".zip"
            style="display: none"
            @change="handleFileSelect"
          >
          <button
            class="upload-button"
            :disabled="isUploading"
            @click="fileInputRef?.click()"
          >
            <i :class="isUploading ? 'fas fa-spinner fa-spin' : 'fas fa-cloud-upload-alt'"></i>
            {{ isUploading ? '上传中...' : '给对方发送ZIP文件' }}
          </button>
          <div class="file-info" v-if="uploadFileInfo">{{ uploadFileInfo }}</div>
        </div>
      </div>
    </div>
  </div>

  <teleport to="body">
    <!-- ZIP文件内容弹窗 -->
    <div v-if="showZipModal" class="modal" @click="onZipModalOverlayClick">
      <div class="modal-content">
        <div class="modal-header">
          <h2><i class="fas fa-file-archive"></i> ZIP文件内容</h2>
          <button class="close-modal" @click="showZipModal = false">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="modal-body">
          <div v-if="isLoadingZip" class="empty-state">
            <div class="loading-spinner"><i class="fas fa-spinner fa-spin"></i></div>
            <p>加载中...</p>
          </div>
          <div v-else-if="zipContents.length === 0" class="empty-state">
            <i class="fas fa-folder-open"></i>
            <p>ZIP文件为空</p>
          </div>
          <div v-else class="zip-tree">
            <template v-for="node in zipTree" :key="node.fullPath">
              <div
                class="tree-item"
                :class="{ directory: node.isDirectory, file: !node.isDirectory }"
              >
                <span v-if="node.isDirectory" class="tree-toggle" @click="toggleZipNode(node)">
                  <i :class="node.collapsed ? 'fas fa-caret-right' : 'fas fa-caret-down'"></i>
                </span>
                <span v-else class="tree-toggle" style="visibility:hidden">
                  <i class="fas fa-caret-right"></i>
                </span>
                <span class="tree-icon">
                  <i :class="node.isDirectory ? 'fas fa-folder' : getFileIcon(node.name)"></i>
                </span>
                <span class="tree-name" :style="{ paddingLeft: node.isDirectory ? '0' : '' }">{{ node.name }}</span>
                <span v-if="node.metadata" class="tree-meta">{{ node.metadata }}</span>
              </div>
              <div
                v-if="node.isDirectory && !node.collapsed && node.children && node.children.length > 0"
                class="tree-children"
              >
                <template v-for="child in flattenTree(node)" :key="child.fullPath">
                  <div
                    class="tree-item"
                    :class="{ directory: child.isDirectory, file: !child.isDirectory }"
                    :style="{ paddingLeft: child.depth * 20 + 'px' }"
                  >
                    <span v-if="child.isDirectory" class="tree-toggle" @click="toggleZipNode(child)">
                      <i :class="child.collapsed ? 'fas fa-caret-right' : 'fas fa-caret-down'"></i>
                    </span>
                    <span v-else class="tree-toggle" style="visibility:hidden">
                      <i class="fas fa-caret-right"></i>
                    </span>
                    <span class="tree-icon">
                      <i :class="child.isDirectory ? 'fas fa-folder' : getFileIcon(child.name)"></i>
                    </span>
                    <span class="tree-name">{{ child.name }}</span>
                    <span v-if="child.metadata" class="tree-meta">{{ child.metadata }}</span>
                  </div>
                </template>
              </div>
            </template>
          </div>
        </div>
      </div>
    </div>

    <!-- 成功提示 -->
    <div v-if="showSuccessPopup" class="success-popup" :class="{ active: showSuccessPopup }">
      <i class="fas fa-check-circle"></i> {{ successMessage }}
    </div>

    <!-- 错误提示 -->
    <div v-if="showErrorPopup" class="error-popup" :class="{ active: showErrorPopup }">
      <i class="fas fa-times-circle"></i> {{ errorMessage }}
    </div>
  </teleport>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'
import { useScrollPagedList, watchDebounced } from '@/js/common/use-scroll-paged-list.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'

const fileTabs = [
  { key: 'shared', label: '与对方全部的共享文件' },
  { key: 'sent', label: '我发送过的全部文件' },
  { key: 'received', label: '我接收到的全部文件' },
]

const avatarCache = reactive({})
const fileInputRef = ref(null)

const myUsername = ref('')
const contactSearch = ref('')
const currentContact = ref(null)
const currentContactOnline = ref(false)
const activeFileTab = ref('shared')

const sharedFiles = ref([])
const sentFiles = ref([])
const receivedFiles = ref([])
const isLoadingFiles = ref(false)
const isUploading = ref(false)
const uploadFileInfo = ref('')

const showZipModal = ref(false)
const isLoadingZip = ref(false)
const zipContents = ref([])
const zipTree = ref([])

const showSuccessPopup = ref(false)
const successMessage = ref('')
const showErrorPopup = ref(false)
const errorMessage = ref('')

let successTimer = null
let errorTimer = null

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
    items.forEach(c => { if (c.username) fetchAvatar(c.username) })
  },
  onError: () => showError('加载联系人失败')
})

watchDebounced(contactSearch, () => { reloadContacts() }, 300)

const filteredContacts = computed(() => {
  if (!contactSearch.value.trim()) return allContacts.value
  const term = contactSearch.value.trim().toLowerCase()
  return allContacts.value.filter(c =>
    (c.nickname || '').toLowerCase().includes(term) ||
    (c.username || '').toLowerCase().includes(term))
})

const currentFiles = computed(() => {
  switch (activeFileTab.value) {
    case 'shared': return sharedFiles.value
    case 'sent': return sentFiles.value
    case 'received': return receivedFiles.value
  }
  return []
})

const emptyIcon = computed(() => {
  const icons = { shared: 'fas fa-file-archive', sent: 'fas fa-paper-plane', received: 'fas fa-inbox' }
  return icons[activeFileTab.value] || 'fas fa-file'
})

const emptyText = computed(() => {
  const texts = { shared: '没有共享文件', sent: '没有已发送文件', received: '没有已接收文件' }
  return texts[activeFileTab.value] || '没有文件'
})

function getAvatarLetter(target) {
  const name = (target && typeof target === 'object')
    ? (target.nickname || target.username || '')
    : (target || '')
  return Array.from(name || '?')[0].toUpperCase()
}

function getAvatarStyle(username) {
  if (avatarCache[username]) {
    return {
      backgroundImage: `url(${avatarCache[username]})`,
      backgroundSize: 'cover',
      backgroundPosition: 'center',
    }
  }
  return {}
}

async function fetchAvatar(username) {
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const response = await api.get('/profile/by-username?username=' + encodeURIComponent(username))
    if (response.ok) {
      const profile = await response.json()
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

function getAccessToken() {
    return _getAccessToken() || ''
}

function getCurrentUsername() {
  try {
    const token = getAccessToken()
    const payload = token.split('.')[1]
    const decoded = JSON.parse(atob(payload))
    return decoded.sub || '匿名用户'
  } catch (e) {
    return '匿名用户'
  }
}

function formatFileSize(bytes) {
  if (bytes === 0) return '0 Bytes'
  const k = 1024
  const sizes = ['Bytes', 'KB', 'MB', 'GB']
  const i = Math.floor(Math.log(bytes) / Math.log(k))
  return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + ' ' + sizes[i]
}

function formatTime(dateString) {
  if (!dateString) return ''
  return new Date(dateString).toLocaleString()
}

function fileDirectionLabel(file) {
  return file.senderUsername === myUsername.value
    ? '发送给 ' + file.receiverUsername
    : '来自 ' + file.senderUsername
}

function showSuccess(msg) {
  successMessage.value = msg
  showSuccessPopup.value = true
  if (successTimer) clearTimeout(successTimer)
  successTimer = setTimeout(() => {
    showSuccessPopup.value = false
  }, 3000)
}

function showError(msg) {
  errorMessage.value = msg
  showErrorPopup.value = true
  if (errorTimer) clearTimeout(errorTimer)
  errorTimer = setTimeout(() => {
    showErrorPopup.value = false
  }, 3000)
}

async function loadUserInfo() {
  myUsername.value = getCurrentUsername()
  await fetchAvatar(myUsername.value)
}

function loadContacts() {
  return reloadContacts()
}

function selectContact(contact) {
  currentContact.value = contact.username
  currentContactOnline.value = contact.online
  document.querySelectorAll('.contact-item').forEach(item => {
    item.classList.toggle('active', item.dataset?.username === currentContact.value)
  })
  loadFilesForCurrentTab()
}

function switchFileTab(tab) {
  activeFileTab.value = tab
  if (currentContact.value) loadFilesForCurrentTab()
}

function loadFilesForCurrentTab() {
  switch (activeFileTab.value) {
    case 'shared': loadSharedFiles(); break
    case 'sent': loadSentFiles(); break
    case 'received': loadReceivedFiles(); break
  }
}

async function loadSharedFiles() {
  isLoadingFiles.value = true
  try {
    const response = await api.get('/v1/files/shared-files?contact=' + encodeURIComponent(currentContact.value))
    if (!response.ok) throw new Error('网络响应不正常')
    const data = await response.json()
    sharedFiles.value = data || []
  } catch (error) {
    console.error('加载共享文件失败:', error)
    showError('加载共享文件失败')
  } finally {
    isLoadingFiles.value = false
  }
}

async function loadSentFiles() {
  isLoadingFiles.value = true
  try {
    const response = await api.get('/v1/files/my-files')
    if (!response.ok) throw new Error('网络响应不正常')
    const data = await response.json()
    sentFiles.value = (data || []).filter(f => f.senderUsername === myUsername.value)
  } catch (error) {
    console.error('加载已发送文件失败:', error)
    showError('加载已发送文件失败')
  } finally {
    isLoadingFiles.value = false
  }
}

async function loadReceivedFiles() {
  isLoadingFiles.value = true
  try {
    const response = await api.get('/v1/files/my-files')
    if (!response.ok) throw new Error('网络响应不正常')
    const data = await response.json()
    receivedFiles.value = (data || []).filter(f => f.receiverUsername === myUsername.value)
  } catch (error) {
    console.error('加载已接收文件失败:', error)
    showError('加载已接收文件失败')
  } finally {
    isLoadingFiles.value = false
  }
}

async function handleFileSelect(e) {
  const file = e.target.files[0]
  if (!file) return

  const isZipFile = file.name.endsWith('.zip') ||
    file.type === 'application/zip' ||
    file.type === 'application/x-zip-compressed' ||
    file.type === 'application/octet-stream'

  if (!isZipFile) {
    showError('只允许上传ZIP文件')
    return
  }

  if (file.size > 500 * 1024 * 1024) {
    showError('文件大小不能超过500MB')
    return
  }

  isUploading.value = true
  uploadFileInfo.value = '准备上传: ' + file.name + ' (' + formatFileSize(file.size) + ')'

  try {
    const formData = new FormData()
    formData.append('file', file)
    formData.append('receiver', currentContact.value)

    const response = await api.post('/v1/files/upload', formData)

    if (!response.ok) {
      const error = await response.text()
      throw new Error(error)
    }

    showSuccess('文件上传成功')
    loadFilesForCurrentTab()
  } catch (error) {
    console.error('文件上传失败:', error)
    showError('文件上传失败: ' + error.message)
  } finally {
    if (fileInputRef.value) fileInputRef.value.value = ''
    isUploading.value = false
    uploadFileInfo.value = ''
  }
}

async function downloadFile(fileId) {
  try {
    const accessToken = getAccessToken()

    const file = currentFiles.value.find(f => f.id === fileId)
    const fileName = file ? file.fileName : 'file.zip'

    if (window.electronAPI && window.electronAPI.downloadFileById) {
      const downloadUrl = window.location.origin + '/api/v1/files/download/' + fileId

      let liveTaskId = null
      let startedHandler = null
      let progressHandler = null
      let doneHandler = null

      startedHandler = window.electronAPI.addDownloadListener('download-started', (data) => {
        liveTaskId = data.taskId
        saveDownloadEntry({
          taskId: data.taskId,
          filename: data.filename,
          savePath: data.savePath,
          totalBytes: data.totalBytes,
          receivedBytes: 0,
          speed: 0,
          percent: 0,
          progressText: '0%',
          status: 'downloading'
        })
      })

      progressHandler = window.electronAPI.addDownloadListener('download-progress', (data) => {
        if (liveTaskId && data.taskId !== liveTaskId) return
        if (!liveTaskId) liveTaskId = data.taskId
        const percent = data.totalBytes > 0 ? Math.round((data.receivedBytes / data.totalBytes) * 100) : 0
        saveDownloadEntry({
          taskId: data.taskId,
          filename: fileName,
          savePath: '',
          totalBytes: data.totalBytes,
          receivedBytes: data.receivedBytes,
          speed: data.speed,
          percent,
          progressText: percent + '% (' + formatFileSize(data.receivedBytes) + ' / ' + formatFileSize(data.totalBytes) + ')',
          status: 'downloading'
        })
      })

      doneHandler = window.electronAPI.addDownloadListener('download-done', (data) => {
        if (liveTaskId && data.taskId !== liveTaskId) return
        const state = data.state === 'completed' ? 'completed' : (data.state === 'cancelled' ? 'cancelled' : 'failed')
        const percent = state === 'completed' ? 100 : 0
        saveDownloadEntry({
          taskId: data.taskId,
          filename: data.filename || fileName,
          savePath: data.savePath,
          totalBytes: data.totalBytes,
          receivedBytes: state === 'completed' ? data.totalBytes : 0,
          speed: 0,
          percent,
          progressText: state === 'completed' ? '100% (' + formatFileSize(data.totalBytes) + ' / ' + formatFileSize(data.totalBytes) + ')' : (state === 'cancelled' ? '已取消' : '下载失败'),
          status: state
        })
        cleanupDownloadListeners()
      })

      function cleanupDownloadListeners() {
        if (startedHandler) { window.electronAPI.removeDownloadListener('download-started', startedHandler); startedHandler = null }
        if (progressHandler) { window.electronAPI.removeDownloadListener('download-progress', progressHandler); progressHandler = null }
        if (doneHandler) { window.electronAPI.removeDownloadListener('download-done', doneHandler); doneHandler = null }
      }

      const result = await window.electronAPI.downloadFileById(downloadUrl, fileName, accessToken)

      cleanupDownloadListeners()

      if (result.requireConfig) {
        showError('请先在「系统设置 > 文件与存储 > 默认下载路径」中配置下载路径')
      } else if (!result.success) {
        showError('下载失败: ' + (result.message || '未知错误'))
      }
      return
    }

    const response = await fetch('/api/v1/files/download/' + fileId, {
      headers: { 'Authorization': 'Bearer ' + accessToken }
    })

    if (!response.ok) {
      const error = await response.text()
      throw new Error(error)
    }

    const blob = await response.blob()
    const contentDisposition = response.headers.get('Content-Disposition')
    let finalFileName = fileName

    if (contentDisposition) {
      const fileNameMatch = contentDisposition.match(/filename="(.+)"/)
      if (fileNameMatch && fileNameMatch[1]) {
        finalFileName = fileNameMatch[1]
      }
    }

    const url = window.URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = finalFileName
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    window.URL.revokeObjectURL(url)
    showSuccess('下载成功: ' + finalFileName)
  } catch (error) {
    console.error('文件下载失败:', error)
    showError('文件下载失败: ' + error.message)
  }
}

async function viewZipContents(fileId) {
  showZipModal.value = true
  isLoadingZip.value = true
  zipContents.value = []
  zipTree.value = []

  try {
    const response = await api.get('/v1/files/zip-contents/' + fileId)
    if (!response.ok) {
      const error = await response.text()
      throw new Error(error)
    }
    const contents = await response.json()
    zipContents.value = contents || []
    buildZipTree(contents || [])
  } catch (error) {
    console.error('查看ZIP内容失败:', error)
    showError('查看ZIP内容失败: ' + error.message)
  } finally {
    isLoadingZip.value = false
  }
}

function buildZipTree(contents) {
  if (contents.length === 0) {
    zipTree.value = []
    return
  }

  const root = { name: '', children: [], fullPath: '' }
  const pathMap = { '': root }

  contents.forEach(item => {
    const isDirectory = item.includes(' (目录)')
    const metaStart = item.indexOf(isDirectory ? ' (目录)' : ' (')
    const fullPath = metaStart !== -1 ? item.substring(0, metaStart) : item
    const metadata = metaStart !== -1 ? item.substring(metaStart) : ''

    const pathParts = fullPath.split('/')
    let currentPath = ''

    for (let i = 0; i < pathParts.length; i++) {
      const part = pathParts[i]
      const parentPath = currentPath
      currentPath += (currentPath ? '/' : '') + part

      if (!pathMap[currentPath]) {
        const newNode = {
          name: part,
          fullPath: currentPath,
          isDirectory: i < pathParts.length - 1 || isDirectory,
          metadata: i === pathParts.length - 1 ? metadata : '',
          children: [],
          collapsed: true,
          depth: 0,
        }
        pathMap[currentPath] = newNode
        pathMap[parentPath].children.push(newNode)
      }
    }
  })

  zipTree.value = root.children
}

function flattenTree(node) {
  const result = []
  node.children.forEach(child => {
    child.depth = node.depth + 1
    result.push(child)
    if (child.isDirectory && !child.collapsed && child.children.length > 0) {
      result.push(...flattenTree(child))
    }
  })
  return result
}

function toggleZipNode(node) {
  node.collapsed = !node.collapsed
}

function saveDownloadEntry(entry) {
  try {
    const history = JSON.parse(localStorage.getItem('downloadHistory') || '[]')
    const idx = history.findIndex(t => t.taskId === entry.taskId)
    if (idx >= 0) {
      history[idx] = { ...history[idx], ...entry }
    } else {
      history.unshift(entry)
    }
    localStorage.setItem('downloadHistory', JSON.stringify(history))
  } catch (e) {
    console.error('保存下载记录失败:', e)
  }
}

function getFileIcon(filename) {
  const ext = filename.split('.').pop()?.toLowerCase() || ''
  const iconMap = {
    pdf: 'fa-file-pdf', doc: 'fa-file-word', docx: 'fa-file-word',
    xls: 'fa-file-excel', xlsx: 'fa-file-excel',
    ppt: 'fa-file-powerpoint', pptx: 'fa-file-powerpoint',
    txt: 'fa-file-alt', rtf: 'fa-file-alt', csv: 'fa-file-csv',
    jpg: 'fa-file-image', jpeg: 'fa-file-image', png: 'fa-file-image',
    gif: 'fa-file-image', bmp: 'fa-file-image', svg: 'fa-file-image', ico: 'fa-file-image',
    zip: 'fa-file-archive', rar: 'fa-file-archive', '7z': 'fa-file-archive',
    tar: 'fa-file-archive', gz: 'fa-file-archive',
    mp3: 'fa-file-audio', wav: 'fa-file-audio', ogg: 'fa-file-audio', flac: 'fa-file-audio',
    mp4: 'fa-file-video', avi: 'fa-file-video', mov: 'fa-file-video',
    wmv: 'fa-file-video', mkv: 'fa-file-video',
    html: 'fa-file-code', htm: 'fa-file-code', css: 'fa-file-code',
    js: 'fa-file-code', json: 'fa-file-code', xml: 'fa-file-code',
    php: 'fa-file-code', py: 'fa-file-code', java: 'fa-file-code',
    c: 'fa-file-code', cpp: 'fa-file-code', h: 'fa-file-code',
    ini: 'fa-file-cog', conf: 'fa-file-cog', config: 'fa-file-cog',
    exe: 'fa-file-code', dll: 'fa-file-code', bat: 'fa-file-code', sh: 'fa-file-code',
  }
  return 'fas ' + (iconMap[ext] || 'fa-file')
}

async function deleteFile(fileId) {
  if (!confirm('确定要删除此文件吗？此操作不可撤销。')) return

  try {
    const response = await api.post('/v1/files/delete/' + fileId)
    if (!response.ok) {
      const error = await response.text()
      throw new Error(error)
    }
    showSuccess('文件删除成功')
    loadFilesForCurrentTab()
  } catch (error) {
    console.error('文件删除失败:', error)
    showError('文件删除失败: ' + error.message)
  }
}

function onZipModalOverlayClick(e) {
  if (e.target === e.currentTarget) showZipModal.value = false
}

onMounted(() => {
  loadUserInfo()
  loadContacts()
})
</script>

<style scoped>
/* 蓝绿主题 */
.file-transfer-page {
  --primary-color: #2563eb;
  --primary-dark: #1d4ed8;
  --primary-light: rgba(37, 99, 235, 0.08);
  --primary-glow: rgba(37, 99, 235, 0.15);
  --accent-color: #10b981;
  --accent-light: rgba(16, 185, 129, 0.1);
  --accent-dark: #059669;
  --bg-color: #f0f4ff;
  --card-bg: #ffffff;
  --text-primary: #1e293b;
  --text-secondary: #64748b;
  --text-muted: #94a3b8;
  --border-color: #e2e8f0;
  --online-color: #10b981;
  --offline-color: #94a3b8;
  --danger-color: #ef4444;
  --danger-light: rgba(239, 68, 68, 0.1);
  --danger-dark: #dc2626;
  --success-color: #10b981;
  --warning-color: #f59e0b;
  --shadow-sm: 0 1px 2px rgba(0, 0, 0, 0.05);
  --shadow-md: 0 4px 6px -1px rgba(0, 0, 0, 0.07), 0 2px 4px -2px rgba(0, 0, 0, 0.05);
  --shadow-lg: 0 10px 15px -3px rgba(0, 0, 0, 0.08), 0 4px 6px -4px rgba(0, 0, 0, 0.04);
  --transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  display: flex;
  height: 100vh;
  overflow: hidden;
  background: var(--bg-color);
}

/* 侧边栏 */
.ft-sidebar {
  width: 280px;
  background: var(--card-bg);
  display: flex;
  flex-direction: column;
  box-shadow: var(--shadow-md);
  border-right: 1px solid var(--border-color);
  z-index: 10;
  flex-shrink: 0;
}

.sidebar-header {
  padding: 16px 20px;
  border-bottom: 1px solid var(--border-color);
}

.user-info {
  display: flex;
  align-items: center;
  gap: 12px;
}

.user-avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--primary-color), var(--accent-color));
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-weight: 600;
  font-size: 16px;
  background-size: cover;
  background-position: center;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.2);
  flex-shrink: 0;
}

.user-name {
  font-weight: 600;
  font-size: 16px;
  color: var(--text-primary);
}

.search-box {
  position: relative;
  padding: 12px 16px;
}

.search-box i {
  position: absolute;
  left: 28px;
  top: 50%;
  transform: translateY(-50%);
  color: var(--text-muted);
  font-size: 14px;
}

.search-box input {
  width: 100%;
  padding: 10px 12px 10px 36px;
  border-radius: 8px;
  border: 1px solid var(--border-color);
  background: var(--bg-color);
  color: var(--text-primary);
  transition: var(--transition);
  font-size: 14px;
  box-sizing: border-box;
  outline: none;
}

.search-box input:focus {
  background: var(--card-bg);
  border-color: var(--primary-color);
  box-shadow: 0 0 0 3px var(--primary-glow);
}

.search-box input::placeholder {
  color: var(--text-muted);
}

.contacts-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
}

.no-contacts {
  padding: 40px 20px;
  text-align: center;
  color: var(--text-muted);
  font-size: 14px;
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
  padding: 12px 16px;
  display: flex;
  align-items: center;
  cursor: pointer;
  transition: var(--transition);
  border-radius: 8px;
  margin-bottom: 2px;
  gap: 12px;
}

.contact-item:hover {
  background: var(--primary-light);
}

.contact-item.active {
  background: var(--primary-light);
  border-left: 3px solid var(--primary-color);
}

.contact-item .contact-avatar {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--primary-color), var(--accent-color));
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-weight: 600;
  font-size: 14px;
  background-size: cover;
  background-position: center;
  flex-shrink: 0;
}

.contact-item .contact-info {
  flex: 1;
  overflow: hidden;
}

.contact-item .contact-name {
  font-weight: 600;
  font-size: 14px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  color: var(--text-primary);
}

.contact-item .contact-status {
  font-size: 12px;
}

.contact-item .contact-status.online {
  color: var(--online-color);
}

.contact-item .contact-status.offline {
  color: var(--text-muted);
}

/* 主内容区 */
.ft-main {
  flex: 1;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.no-contact-selected {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: var(--text-secondary);
  text-align: center;
  padding: 20px;
}

.no-contact-selected i {
  font-size: 72px;
  margin-bottom: 20px;
  opacity: 0.2;
  background: linear-gradient(135deg, var(--primary-color), var(--accent-color));
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}

.no-contact-selected p {
  font-size: 18px;
  font-weight: 500;
  margin: 0 0 10px;
  color: var(--text-primary);
}

.no-contact-selected .hint {
  font-size: 14px;
  color: var(--text-muted);
  max-width: 300px;
}

/* 文件传输窗口 */
.file-transfer-window {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: var(--card-bg);
  border-radius: 12px 0 0 0;
  overflow: hidden;
  opacity: 0;
  transform: translateY(10px);
  transition: var(--transition);
  margin: 16px;
  border: 1px solid var(--border-color);
  box-shadow: var(--shadow-sm);
}

.file-transfer-window.active {
  opacity: 1;
  transform: translateY(0);
}

.file-transfer-header {
  padding: 16px 20px;
  border-bottom: 1px solid var(--border-color);
  display: flex;
  align-items: center;
  background: var(--card-bg);
}

.contact-info-bar {
  display: flex;
  align-items: center;
  gap: 12px;
}

.contact-info-bar .contact-avatar {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--primary-color), var(--accent-color));
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-weight: 600;
  font-size: 16px;
  background-size: cover;
  background-position: center;
  box-shadow: 0 2px 8px rgba(37, 99, 235, 0.2);
  flex-shrink: 0;
}

.contact-info-bar .contact-name {
  font-weight: 600;
  font-size: 16px;
  color: var(--text-primary);
}

.contact-info-bar .contact-status {
  font-size: 12px;
  margin-left: 4px;
}

.contact-info-bar .contact-status.online {
  color: var(--online-color);
}

.contact-info-bar .contact-status.offline {
  color: var(--text-muted);
}

/* Tab 切换 */
.file-transfer-tabs {
  display: flex;
  border-bottom: 1px solid var(--border-color);
  background: var(--card-bg);
}

.tab {
  padding: 14px 20px;
  cursor: pointer;
  font-weight: 500;
  color: var(--text-secondary);
  border-bottom: 2px solid transparent;
  transition: var(--transition);
  font-size: 14px;
}

.tab:hover {
  color: var(--primary-color);
}

.tab.active {
  color: var(--primary-color);
  border-bottom-color: var(--primary-color);
  font-weight: 600;
}

.tab.active::after {
  content: '';
  position: absolute;
  bottom: -1px;
  left: 50%;
  transform: translateX(-50%);
  width: 24px;
  height: 3px;
  background: var(--primary-color);
  border-radius: 3px 3px 0 0;
}

/* 文件列表 */
.file-list-container {
  flex: 1;
  overflow-y: auto;
  background: var(--card-bg);
}

.empty-state {
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  color: var(--text-secondary);
  padding: 60px 20px;
  text-align: center;
}

.empty-state i {
  font-size: 72px;
  margin-bottom: 20px;
  opacity: 0.2;
  background: linear-gradient(135deg, var(--primary-color), var(--accent-color));
  -webkit-background-clip: text;
  -webkit-text-fill-color: transparent;
  background-clip: text;
}

.empty-state p {
  font-size: 16px;
  font-weight: 500;
  margin: 0;
  color: var(--text-muted);
}

.loading-spinner {
  font-size: 32px;
  margin-bottom: 16px;
  color: var(--primary-color);
}

.files-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 16px;
  padding: 16px;
}

.file-card {
  border: 1px solid var(--border-color);
  border-radius: 12px;
  padding: 16px;
  transition: var(--transition);
  background: var(--card-bg);
  position: relative;
  overflow: hidden;
  box-shadow: var(--shadow-sm);
}

.file-card:hover {
  transform: translateY(-4px);
  box-shadow: var(--shadow-md);
  border-color: rgba(37, 99, 235, 0.15);
}

.file-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 4px;
  background: linear-gradient(135deg, var(--primary-color), var(--accent-color));
}

.file-icon {
  font-size: 48px;
  color: var(--primary-color);
  text-align: center;
  margin-bottom: 12px;
}

.file-name {
  font-weight: 600;
  margin-bottom: 6px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  color: var(--text-primary);
  font-size: 14px;
}

.file-meta {
  display: flex;
  justify-content: space-between;
  color: var(--text-secondary);
  font-size: 12px;
  margin-bottom: 6px;
}

.file-time {
  font-size: 11px;
  color: var(--text-muted);
  text-align: right;
  margin-top: 6px;
}

.file-actions {
  margin-top: 12px;
  display: flex;
  gap: 8px;
}

.file-action-btn {
  padding: 8px 12px;
  border-radius: 8px;
  border: none;
  cursor: pointer;
  font-size: 12px;
  transition: var(--transition);
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  flex: 1;
}

.file-action-btn i {
  margin-right: 4px;
  font-size: 12px;
}

.file-action-btn:hover {
  transform: translateY(-2px);
  box-shadow: 0 4px 8px rgba(0, 0, 0, 0.1);
}

.file-action-btn.download {
  color: var(--success-color);
  background: var(--accent-light);
}

.file-action-btn.download:hover {
  background: rgba(16, 185, 129, 0.2);
}

.file-action-btn.view {
  color: var(--primary-color);
  background: var(--primary-light);
}

.file-action-btn.view:hover {
  background: rgba(37, 99, 235, 0.15);
}

.file-action-btn.delete {
  color: var(--danger-color);
  background: var(--danger-light);
}

.file-action-btn.delete:hover {
  background: rgba(239, 68, 68, 0.2);
}

/* 上传区域 */
.file-upload-area {
  padding: 16px 20px;
  border-top: 1px solid var(--border-color);
  display: flex;
  align-items: center;
  background: var(--card-bg);
}

.upload-button {
  padding: 12px 20px;
  background: linear-gradient(135deg, var(--primary-color), var(--primary-dark));
  color: #fff;
  border: none;
  border-radius: 10px;
  cursor: pointer;
  font-weight: 600;
  transition: var(--transition);
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 4px 12px rgba(37, 99, 235, 0.3);
  font-size: 14px;
  white-space: nowrap;
}

.upload-button:hover:not(:disabled) {
  transform: translateY(-2px);
  box-shadow: 0 6px 20px rgba(37, 99, 235, 0.4);
}

.upload-button:disabled {
  opacity: 0.7;
  cursor: not-allowed;
}

.upload-button i {
  margin-right: 8px;
}

.file-info {
  margin-left: 12px;
  font-size: 13px;
  color: var(--text-secondary);
  flex: 1;
}

/* 弹窗 */
.modal {
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(15, 23, 42, 0.6);
  backdrop-filter: blur(4px);
  display: flex;
  justify-content: center;
  align-items: center;
  z-index: 1000;
  animation: fadeIn 0.2s ease;
}

.modal-content {
  background: #ffffff;
  width: 90%;
  max-width: 500px;
  max-height: 80vh;
  border-radius: 16px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  animation: slideUp 0.3s ease;
  box-shadow: 0 25px 50px rgba(0, 0, 0, 0.15);
}

.modal-header {
  padding: 16px 20px;
  background: linear-gradient(135deg, #2563eb, #1d4ed8);
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.modal-header h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: #ffffff;
  display: flex;
  align-items: center;
  gap: 8px;
}

.close-modal {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  border: none;
  background: rgba(255, 255, 255, 0.2);
  color: white;
  cursor: pointer;
  font-size: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
}

.close-modal:hover {
  background: rgba(255, 255, 255, 0.35);
  transform: rotate(90deg);
}

.modal-body {
  padding: 16px 20px;
  overflow-y: auto;
  flex: 1;
}

/* ZIP树形结构 */
.zip-tree {
  font-family: 'SF Mono', 'Fira Code', 'Consolas', monospace;
  line-height: 1.5;
  padding: 10px;
}

.tree-item {
  padding: 2px 0;
  display: flex;
  align-items: center;
  cursor: default;
  border-radius: 4px;
  transition: background 0.15s ease;
}

.tree-item:hover {
  background: rgba(37, 99, 235, 0.08);
}

.tree-toggle {
  width: 20px;
  text-align: center;
  cursor: pointer;
  color: #64748b;
  flex-shrink: 0;
}

.tree-icon {
  width: 20px;
  text-align: center;
  margin-right: 5px;
  color: #f59e0b;
  flex-shrink: 0;
}

.tree-name {
  flex: 1;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.tree-meta {
  color: #94a3b8;
  font-size: 0.9em;
  margin-left: 10px;
  white-space: nowrap;
  flex-shrink: 0;
}

.tree-children {
  margin-left: 0;
}

.directory .tree-name {
  font-weight: bold;
  color: #f59e0b;
}

.file .tree-name {
  color: #2563eb;
}

/* 通知弹窗 */
.success-popup {
  position: fixed;
  bottom: 20px;
  right: 20px;
  background: linear-gradient(135deg, #10b981, #059669);
  color: #fff;
  padding: 14px 24px;
  border-radius: 10px;
  z-index: 1000;
  box-shadow: 0 6px 20px rgba(16, 185, 129, 0.3);
  transform: translateX(120%);
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 500;
}

.success-popup.active {
  transform: translateX(0);
}

.error-popup {
  position: fixed;
  bottom: 20px;
  right: 20px;
  background: linear-gradient(135deg, #ef4444, #dc2626);
  color: #fff;
  padding: 14px 24px;
  border-radius: 10px;
  z-index: 1000;
  box-shadow: 0 6px 20px rgba(239, 68, 68, 0.3);
  transform: translateX(120%);
  transition: all 0.25s cubic-bezier(0.4, 0, 0.2, 1);
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 500;
}

.error-popup.active {
  transform: translateX(0);
}

/* 动画 */
@keyframes fadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes slideUp {
  from { transform: translateY(20px) scale(0.97); opacity: 0; }
  to { transform: translateY(0) scale(1); opacity: 1; }
}

@keyframes pulse {
  0% { box-shadow: 0 0 0 0 rgba(255, 82, 82, 0.4); }
  70% { box-shadow: 0 0 0 10px rgba(255, 82, 82, 0); }
  100% { box-shadow: 0 0 0 0 rgba(255, 82, 82, 0); }
}
</style>