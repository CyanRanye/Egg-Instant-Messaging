<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>安装包管理</h2>
        <span class="adm-page-hint">
          管理 PC 与 APP 安装包版本；文件保存在对象存储 exe/ 与 apk/ 目录，删除版本会同步删除文件
        </span>
      </div>

      <div class="adm-toolbar">
        <div class="adm-toolbar-left">
          <select v-model="channel" class="adm-input" style="width: 120px" @change="loadList">
            <option value="">全部渠道</option>
            <option value="PC">PC 端</option>
            <option value="APP">APP 端</option>
          </select>
        </div>
        <div class="adm-toolbar-right">
          <button type="button" class="adm-btn adm-btn-sm" :disabled="loading" @click="loadList">
            <i class="fas fa-rotate-right"></i> 刷新
          </button>
          <button type="button" class="adm-btn adm-btn-primary adm-btn-sm" @click="openUpload">
            <i class="fas fa-cloud-arrow-up"></i> 上传安装包
          </button>
        </div>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-table-wrap" :class="{ loading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>渠道</th>
                <th>版本</th>
                <th>文件名</th>
                <th>大小</th>
                <th>上传时间</th>
                <th>说明</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in items" :key="item.id">
                <td>
                  <span class="adm-tag" :class="item.channel === 'PC' ? 'tag-blue' : 'tag-green'">
                    {{ item.channel === 'PC' ? 'PC 端' : 'APP 端' }}
                  </span>
                </td>
                <td class="adm-mono">{{ item.version }}</td>
                <td>{{ item.fileName }}</td>
                <td class="adm-mono">{{ fmtBytes(item.fileSize) }}</td>
                <td class="adm-mono">{{ fmtTime(item.createdAt) }}</td>
                <td class="adm-ellipsis" :title="item.notes">{{ item.notes || '—' }}</td>
                <td>
                  <div class="adm-actions">
                    <a class="adm-btn adm-btn-sm" :href="item.downloadUrl" target="_blank" rel="noopener">下载</a>
                    <button type="button" class="adm-btn adm-btn-sm adm-btn-danger" @click="confirmDelete(item)">
                      删除
                    </button>
                  </div>
                </td>
              </tr>
              <tr v-if="!loading && items.length === 0">
                <td colspan="7" class="adm-empty">暂无安装包，点击右上角上传</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>

    <!-- 上传弹窗 -->
    <div class="adm-modal-overlay" :class="{ show: showUpload }" @click.self="closeUpload">
      <div class="adm-modal">
        <div class="adm-modal-head">
          <h3>上传安装包</h3>
          <button type="button" class="adm-modal-close" @click="closeUpload">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="adm-form-group">
            <label>渠道 <span class="adm-required">*</span></label>
            <select v-model="form.channel" class="adm-input">
              <option value="PC">PC 端（.exe）</option>
              <option value="APP">APP 端（.apk）</option>
            </select>
          </div>
          <div class="adm-form-group">
            <label>版本号 <span class="adm-required">*</span></label>
            <input v-model="form.version" class="adm-input" maxlength="32"/>
          </div>
          <div class="adm-form-group">
            <label>版本说明</label>
            <input v-model="form.notes" class="adm-input" maxlength="200" placeholder="更新内容（可选）" />
          </div>
          <div class="adm-form-group">
            <label>安装包文件 <span class="adm-required">*</span></label>
            <input ref="fileInput" type="file" class="adm-input" :accept="accept" @change="onFileChange" />
            <p class="adm-page-hint" style="margin-top: 6px">
              {{ form.channel === 'PC' ? '仅支持 .exe 文件' : '仅支持 .apk 文件' }}
            </p>
          </div>
        </div>
        <div class="adm-modal-foot">
          <button type="button" class="adm-btn" @click="closeUpload">取消</button>
          <button type="button" class="adm-btn adm-btn-primary" :disabled="uploading" @click="submitUpload">
            {{ uploading ? '上传中…' : '上传' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 删除确认 -->
    <div class="adm-modal-overlay" :class="{ show: !!deleting }" @click.self="deleting = null">
      <div class="adm-modal sm">
        <div class="adm-modal-head">
          <h3>删除安装包</h3>
          <button type="button" class="adm-modal-close" @click="deleting = null">&times;</button>
        </div>
        <div class="adm-modal-body">
          <p>确定删除 {{ deleting?.channel === 'PC' ? 'PC 端' : 'APP 端' }} {{ deleting?.version }} 吗？</p>
          <p class="adm-page-hint">对应的安装包文件也会从对象存储中删除，且不可恢复。</p>
        </div>
        <div class="adm-modal-foot">
          <button type="button" class="adm-btn" @click="deleting = null">取消</button>
          <button type="button" class="adm-btn adm-btn-danger" :disabled="deletingBusy" @click="submitDelete">
            {{ deletingBusy ? '删除中…' : '确认删除' }}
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
import { computed, onMounted, reactive, ref } from 'vue'
import {
  getClientPackages,
  removeClientPackage,
  uploadClientPackage
} from '@/api/admin/management/AdminClientPackageManagement.js'

const channel = ref('')
const items = ref([])
const loading = ref(false)
const showUpload = ref(false)
const uploading = ref(false)
const fileInput = ref(null)
const form = reactive({ channel: 'PC', version: '', notes: '' })
const file = ref(null)
const deleting = ref(null)
const deletingBusy = ref(false)
const toast = ref('')
const toastError = ref(false)
let toastTimer = null

const accept = computed(() => (form.channel === 'PC' ? '.exe' : '.apk'))

function showToast(message, isError = false) {
  if (toastTimer) clearTimeout(toastTimer)
  toast.value = message
  toastError.value = isError
  toastTimer = setTimeout(() => { toast.value = '' }, 3000)
}

async function loadList() {
  loading.value = true
  try {
    const data = await getClientPackages(channel.value)
    items.value = Array.isArray(data) ? data : []
  } catch (e) {
    showToast(e.message || '加载失败', true)
  } finally {
    loading.value = false
  }
}

function openUpload() {
  form.channel = channel.value || 'PC'
  form.version = ''
  form.notes = ''
  file.value = null
  if (fileInput.value) fileInput.value.value = ''
  showUpload.value = true
}

function closeUpload() {
  if (uploading.value) return
  showUpload.value = false
}

function onFileChange(event) {
  const selected = event.target.files?.[0] || null
  file.value = selected
}

async function submitUpload() {
  if (!form.version.trim()) return showToast('请输入版本号', true)
  if (!file.value) return showToast('请选择安装包文件', true)
  const lower = file.value.name.toLowerCase()
  if (form.channel === 'PC' && !lower.endsWith('.exe')) return showToast('PC 端只能上传 .exe 文件', true)
  if (form.channel === 'APP' && !lower.endsWith('.apk')) return showToast('APP 端只能上传 .apk 文件', true)

  const body = new FormData()
  body.append('channel', form.channel)
  body.append('version', form.version.trim())
  body.append('notes', form.notes.trim())
  body.append('file', file.value)

  uploading.value = true
  try {
    await uploadClientPackage(body)
    showToast('安装包上传成功')
    showUpload.value = false
    await loadList()
  } catch (e) {
    showToast(e.message || '上传失败', true)
  } finally {
    uploading.value = false
  }
}

function confirmDelete(item) {
  deleting.value = item
}

async function submitDelete() {
  if (!deleting.value) return
  deletingBusy.value = true
  try {
    await removeClientPackage(deleting.value.id)
    showToast('安装包已删除')
    deleting.value = null
    await loadList()
  } catch (e) {
    showToast(e.message || '删除失败', true)
  } finally {
    deletingBusy.value = false
  }
}

function fmtBytes(bytes) {
  const value = Number(bytes) || 0
  if (value <= 0) return '—'
  const units = ['B', 'KB', 'MB', 'GB']
  let size = value
  let index = 0
  while (size >= 1024 && index < units.length - 1) {
    size /= 1024
    index++
  }
  return `${size.toFixed(index === 0 ? 0 : 1)} ${units[index]}`
}

function fmtTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 19)
}

onMounted(loadList)
</script>

<style scoped>
.adm-tag {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 600;
}
.tag-blue {
  background: #e8f1ff;
  color: #1a73e8;
}
.tag-green {
  background: #e6f4ea;
  color: #137333;
}
.adm-ellipsis {
  max-width: 220px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
</style>
