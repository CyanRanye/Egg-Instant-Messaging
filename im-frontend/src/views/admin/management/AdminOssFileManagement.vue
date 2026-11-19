<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>OSS 文件管理</h2>
        <span class="adm-page-hint">
          仅管理存储桶 <b class="adm-mono">{{ bucket || 'eim-uploads' }}</b> · 同名文件上传会覆盖
        </span>
      </div>

      <div class="adm-toolbar">
        <div class="adm-toolbar-left oss-crumb">
          <button type="button" class="adm-btn adm-btn-sm" :disabled="loading" @click="goRoot">
            <i class="fas fa-inbox"></i> 根目录
          </button>
          <template v-for="(crumb, index) in crumbs" :key="crumb.prefix">
            <i class="fas fa-angle-right oss-crumb-sep"></i>
            <button type="button" class="oss-crumb-link" @click="goCrumb(index)">{{ crumb.name }}</button>
          </template>
        </div>
        <div class="adm-toolbar-right">
          <input ref="fileInput" type="file" multiple hidden @change="onFilesSelected" />
          <button type="button" class="adm-btn adm-btn-sm" :disabled="loading || uploading" @click="refresh">
            <i class="fas fa-rotate-right"></i> 刷新
          </button>
          <button type="button" class="adm-btn adm-btn-sm" :disabled="uploading" @click="openFolderModal">
            <i class="fas fa-folder-plus"></i> 新建文件夹
          </button>
          <button type="button" class="adm-btn adm-btn-primary adm-btn-sm" :disabled="uploading" @click="pickFiles">
            <i class="fas fa-cloud-arrow-up"></i> {{ uploading ? '上传中...' : '上传文件' }}
          </button>
        </div>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-table-wrap" :class="{ loading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>名称</th>
                <th>大小</th>
                <th>修改时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="folder in folders" :key="folder">
                <td>
                  <button type="button" class="oss-folder-link" :disabled="loading" @click="enterFolder(folder)">
                    <i class="fas fa-folder oss-icon-folder"></i>
                    <span>{{ folderName(folder) }}</span>
                  </button>
                </td>
                <td class="adm-mono">—</td>
                <td class="adm-mono">—</td>
                <td>
                  <div class="adm-actions">
                    <button type="button" class="adm-btn adm-btn-sm" :disabled="loading" @click="enterFolder(folder)">
                      打开
                    </button>
                    <button
                      type="button"
                      class="adm-btn adm-btn-sm adm-btn-danger"
                      :disabled="loading"
                      @click="removeFolder(folder)"
                    >
                      删除
                    </button>
                  </div>
                </td>
              </tr>
              <tr v-for="file in files" :key="file.key">
                <td>
                  <span class="oss-file-name">
                    <i class="fas fa-file oss-icon-file"></i>
                    <span>{{ file.name }}</span>
                  </span>
                </td>
                <td class="adm-mono">{{ fmtBytes(file.size) }}</td>
                <td class="adm-mono">{{ fmtTime(file.lastModified) }}</td>
                <td>
                  <div class="adm-actions">
                    <button type="button" class="adm-btn adm-btn-sm" @click="download(file)">下载</button>
                    <button
                      type="button"
                      class="adm-btn adm-btn-sm adm-btn-danger"
                      :disabled="loading"
                      @click="removeFile(file)"
                    >
                      删除
                    </button>
                  </div>
                </td>
              </tr>
              <tr v-if="!loading && folders.length === 0 && files.length === 0">
                <td colspan="4" class="adm-empty">{{ prefix ? '该文件夹为空' : '存储桶为空' }}</td>
              </tr>
            </tbody>
          </table>

          <div v-if="nextToken" class="adm-pager">
            <button type="button" class="adm-btn adm-btn-sm" :disabled="loadingMore" @click="loadMore">
              {{ loadingMore ? '加载中...' : '加载更多' }}
            </button>
          </div>
        </div>
      </div>
    </div>

    <!-- 新建文件夹 -->
    <div class="adm-modal-overlay" :class="{ show: showFolderModal }" @click.self="showFolderModal = false">
      <div class="adm-modal sm">
        <div class="adm-modal-head">
          <h3>新建文件夹</h3>
          <button type="button" class="adm-modal-close" @click="showFolderModal = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="adm-form-group">
            <label>文件夹名称 <span class="adm-required">*</span></label>
            <input
              class="adm-input"
              v-model="folderForm"
              placeholder="请输入文件夹名称"
              maxlength="120"
              @keyup.enter="createFolder"
            />
            <p class="oss-modal-hint">将创建在当前路径：{{ prefix || '根目录' }}</p>
          </div>
        </div>
        <div class="adm-modal-foot">
          <button type="button" class="adm-btn" @click="showFolderModal = false">取消</button>
          <button type="button" class="adm-btn adm-btn-primary" :disabled="savingFolder" @click="createFolder">
            {{ savingFolder ? '创建中...' : '创建' }}
          </button>
        </div>
      </div>
    </div>

    <div class="adm-toast" :class="{ show: !!toast, error: toastError }">
      <i :class="toastError ? 'fas fa-circle-exclamation' : 'fas fa-circle-check'"></i>
      {{ toast }}
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'

const bucket = ref('')
const prefix = ref('')
const folders = ref([])
const files = ref([])
const nextToken = ref('')
const loading = ref(false)
const loadingMore = ref(false)
const uploading = ref(false)
const savingFolder = ref(false)
const showFolderModal = ref(false)
const folderForm = ref('')
const fileInput = ref(null)
const toast = ref('')
const toastError = ref(false)

let toastTimer = null

const crumbs = computed(() => {
  const parts = (prefix.value || '').split('/').filter(Boolean)
  let accumulated = ''
  return parts.map((name) => {
    accumulated += name + '/'
    return { name, prefix: accumulated }
  })
})

function showToast(message, isError = false) {
  if (toastTimer) clearTimeout(toastTimer)
  toast.value = message
  toastError.value = isError
  toastTimer = setTimeout(() => (toast.value = ''), 2500)
}

function fmtBytes(bytes) {
  if (bytes === null || bytes === undefined || bytes < 0 || Number.isNaN(Number(bytes))) return 'N/A'
  const units = ['B', 'KB', 'MB', 'GB', 'TB']
  let index = 0
  let value = Number(bytes)
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024
    index++
  }
  return value.toFixed(value >= 100 ? 0 : 1) + ' ' + units[index]
}

function fmtTime(value) {
  if (!value) return '—'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? String(value) : date.toLocaleString('zh-CN', { hour12: false })
}

function folderName(folderKey) {
  const trimmed = folderKey.endsWith('/') ? folderKey.slice(0, -1) : folderKey
  return trimmed.split('/').pop()
}

async function load(targetPrefix = prefix.value, append = false, token = '') {
  if (append) {
    loadingMore.value = true
  } else {
    loading.value = true
  }
  try {
    const params = new URLSearchParams({ prefix: targetPrefix })
    if (token) params.set('token', token)
    const res = await api.get(`/admin/oss/objects?${params.toString()}`)
    if (!res.ok) {
      showToast((await res.text()) || '加载失败', true)
      return
    }
    const data = await res.json()
    bucket.value = data.bucket || bucket.value
    prefix.value = targetPrefix
    folders.value = append ? folders.value.concat(data.folders || []) : (data.folders || [])
    files.value = append ? files.value.concat(data.files || []) : (data.files || [])
    nextToken.value = data.nextToken || ''
  } catch (error) {
    console.error('加载 OSS 目录失败:', error)
    showToast('加载失败', true)
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

function refresh() {
  load(prefix.value)
}

function loadMore() {
  if (!nextToken.value) return
  load(prefix.value, true, nextToken.value)
}

function goRoot() {
  load('')
}

function goCrumb(index) {
  load(crumbs.value[index].prefix)
}

function enterFolder(folderKey) {
  load(folderKey)
}

function pickFiles() {
  fileInput.value?.click()
}

async function onFilesSelected(event) {
  const selected = Array.from(event.target.files || [])
  event.target.value = ''
  if (selected.length === 0) return

  uploading.value = true
  try {
    for (const file of selected) {
      const form = new FormData()
      form.append('prefix', prefix.value)
      form.append('file', file)
      const res = await api.post('/admin/oss/upload', form)
      if (!res.ok) {
        showToast(`${file.name} 上传失败：${(await res.text()) || res.status}`, true)
        return
      }
    }
    showToast(selected.length > 1 ? `已上传 ${selected.length} 个文件` : `已上传 ${selected[0].name}`)
    await load(prefix.value)
  } catch (error) {
    console.error('上传 OSS 文件失败:', error)
    showToast('上传失败', true)
  } finally {
    uploading.value = false
  }
}

function openFolderModal() {
  folderForm.value = ''
  showFolderModal.value = true
}

async function createFolder() {
  const name = folderForm.value.trim()
  if (!name) {
    showToast('请输入文件夹名称', true)
    return
  }
  savingFolder.value = true
  try {
    const res = await api.post('/admin/oss/folder', { prefix: prefix.value, name })
    if (!res.ok) {
      showToast((await res.text()) || '创建失败', true)
      return
    }
    showFolderModal.value = false
    showToast('文件夹已创建')
    await load(prefix.value)
  } catch (error) {
    console.error('新建 OSS 文件夹失败:', error)
    showToast('创建失败', true)
  } finally {
    savingFolder.value = false
  }
}

async function removeFile(file) {
  if (!window.confirm(`确认删除文件「${file.name}」？该操作不可恢复。`)) return
  try {
    const res = await api.post('/admin/oss/delete', { key: file.key })
    if (!res.ok) {
      showToast((await res.text()) || '删除失败', true)
      return
    }
    showToast('删除成功')
    await load(prefix.value)
  } catch (error) {
    console.error('删除 OSS 文件失败:', error)
    showToast('删除失败', true)
  }
}

async function removeFolder(folderKey) {
  const name = folderName(folderKey)
  if (!window.confirm(`确认删除文件夹「${name}」及其中全部文件？该操作不可恢复。`)) return
  try {
    const res = await api.post('/admin/oss/delete', { key: folderKey })
    if (!res.ok) {
      showToast((await res.text()) || '删除失败', true)
      return
    }
    showToast('文件夹已删除')
    await load(prefix.value)
  } catch (error) {
    console.error('删除 OSS 文件夹失败:', error)
    showToast('删除失败', true)
  }
}

function isElectron() {
  return !!(window.electronAPI && window.electronAPI.getSettings)
}

async function download(file) {
  const url = `${window.location.origin}/api/admin/oss/download?key=${encodeURIComponent(file.key)}`

  if (isElectron()) {
    try {
      // Electron 端必须先在「系统设置 > 文件与存储」配置默认下载路径
      const settings = await window.electronAPI.getSettings()
      if (!settings || !settings.downloadPath) {
        showToast('请先在「系统设置 > 文件与存储」配置默认下载路径后再下载', true)
        return
      }
      const result = await window.electronAPI.downloadFileById(url, file.name, getAccessToken())
      if (result?.success) {
        showToast(`已开始下载：${file.name}`)
      } else if (result?.requireConfig) {
        showToast('请先配置默认下载路径', true)
      } else {
        showToast(result?.message || '下载失败', true)
      }
    } catch (error) {
      console.error('Electron 下载失败:', error)
      showToast('下载失败', true)
    }
    return
  }

  try {
    const res = await api.get(`/admin/oss/download?key=${encodeURIComponent(file.key)}`)
    if (!res.ok) {
      showToast('下载失败', true)
      return
    }
    const blob = await res.blob()
    const link = document.createElement('a')
    link.href = URL.createObjectURL(blob)
    link.download = file.name
    document.body.appendChild(link)
    link.click()
    link.remove()
    URL.revokeObjectURL(link.href)
  } catch (error) {
    console.error('浏览器下载失败:', error)
    showToast('下载失败', true)
  }
}

onMounted(() => load(''))
</script>

<style scoped>
.oss-crumb {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 1;
  min-width: 0;
  flex-wrap: wrap;
}

.adm-toolbar-right {
  flex-wrap: wrap;
  justify-content: flex-end;
}

.oss-crumb-sep {
  font-size: 10px;
  color: var(--adm-text-3);
}

.oss-crumb-link {
  padding: 0;
  border: 0;
  background: none;
  color: var(--adm-accent);
  font-size: 13px;
  cursor: pointer;
}

.oss-crumb-link:hover {
  text-decoration: underline;
}

.oss-folder-link {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 0;
  border: 0;
  background: none;
  color: var(--adm-text);
  font-size: 13.5px;
  cursor: pointer;
}

.oss-folder-link:hover:not(:disabled) span {
  color: var(--adm-accent);
}

.oss-file-name {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  color: var(--adm-text);
}

.oss-icon-folder {
  color: #f0b429;
}

.oss-icon-file {
  color: var(--adm-text-3);
}

.oss-modal-hint {
  margin: 8px 0 0;
  font-size: 12px;
  color: var(--adm-text-3);
  word-break: break-all;
}
</style>
