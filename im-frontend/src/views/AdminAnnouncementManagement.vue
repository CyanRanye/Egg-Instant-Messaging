<template>
  <div class="announcement-admin">
    <div class="aa-toolbar">
      <button class="aa-btn aa-btn-primary" @click="openCreate">新增公告</button>
    </div>

    <div class="aa-card">
      <table class="aa-table">
        <thead>
          <tr>
            <th>ID</th>
            <th>标题</th>
            <th>类别</th>
            <th>版本</th>
            <th>创建时间</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="item in list" :key="item.id">
            <td>{{ item.id }}</td>
            <td class="aa-title-cell">{{ item.title }}</td>
            <td><span class="aa-tag" :class="tagClass(item.category)">{{ tagLabel(item.category) }}</span></td>
            <td>{{ item.version || '-' }}</td>
            <td>{{ formatTime(item.createdAt) }}</td>
            <td class="aa-actions">
              <button class="aa-btn aa-btn-sm" @click="openEdit(item)">编辑</button>
              <button class="aa-btn aa-btn-sm aa-btn-danger" @click="remove(item)">删除</button>
            </td>
          </tr>
          <tr v-if="!loading && list.length === 0">
            <td colspan="6" class="aa-empty">暂无公告</td>
          </tr>
        </tbody>
      </table>

      <div class="aa-pagination" v-if="totalPages > 1">
        <button class="aa-btn aa-btn-sm" :disabled="page <= 0" @click="loadPage(page - 1)">上一页</button>
        <span class="aa-page-info">第 {{ page + 1 }} / {{ totalPages }} 页</span>
        <button class="aa-btn aa-btn-sm" :disabled="page >= totalPages - 1" @click="loadPage(page + 1)">下一页</button>
      </div>
    </div>

    <!-- 新增/编辑弹窗 -->
    <div class="aa-modal-overlay" v-if="showModal" @click.self="showModal = false">
      <div class="aa-modal-box">
        <h3 class="aa-modal-title">{{ editing ? '编辑公告' : '新增公告' }}</h3>
        <div class="aa-form-item">
          <label>标题 *</label>
          <input v-model="form.title" placeholder="公告标题" />
        </div>
        <div class="aa-form-row">
          <div class="aa-form-item">
            <label>版本号</label>
            <input v-model="form.version" placeholder="如 5.26.08" />
          </div>
          <div class="aa-form-item">
            <label>类别</label>
            <select v-model="form.category">
              <option value="FEATURE">新功能</option>
              <option value="BUGFIX">修复</option>
              <option value="IMPROVEMENT">优化</option>
            </select>
          </div>
        </div>
        <div class="aa-form-item">
          <label>内容</label>
          <textarea v-model="form.content" rows="5" placeholder="公告内容"></textarea>
        </div>
        <div class="aa-modal-actions">
          <button class="aa-btn" @click="showModal = false">取消</button>
          <button class="aa-btn aa-btn-primary" @click="save" :disabled="saving">{{ saving ? '保存中...' : '保存' }}</button>
        </div>
      </div>
    </div>

    <div class="aa-toast" v-if="toast">{{ toast }}</div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'

const list = ref([])
const page = ref(0)
const totalPages = ref(0)
const loading = ref(true)
const saving = ref(false)
const showModal = ref(false)
const editing = ref(null)
const form = ref({ title: '', content: '', category: 'FEATURE', version: '' })
const toast = ref('')
const size = 10

function showToast(msg) {
  toast.value = msg
  setTimeout(() => (toast.value = ''), 2000)
}

async function loadPage(p) {
  loading.value = true
  try {
    const res = await api.get(`/pw/announcements/page?page=${p}&size=${size}`)
    if (!res.ok) {
      showToast('加载失败')
      return
    }
    const data = await res.json()
    list.value = data.content || []
    totalPages.value = data.totalPages || 0
    page.value = p
  } catch (e) {
    console.error('加载公告列表失败:', e)
    showToast('加载失败')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editing.value = null
  form.value = { title: '', content: '', category: 'FEATURE', version: '' }
  showModal.value = true
}

function openEdit(item) {
  editing.value = item
  form.value = {
    title: item.title,
    content: item.content || '',
    category: item.category || 'FEATURE',
    version: item.version || ''
  }
  showModal.value = true
}

async function save() {
  if (!form.value.title.trim()) {
    showToast('标题不能为空')
    return
  }
  saving.value = true
  try {
    const payload = {
      title: form.value.title.trim(),
      content: form.value.content,
      category: form.value.category,
      version: form.value.version
    }
    if (editing.value) {
      const res = await api.post(`/pw/announcements/${editing.value.id}`, payload)
      showToast(res.ok ? '更新成功' : '更新失败')
      if (res.ok) {
        showModal.value = false
        loadPage(page.value)
      }
    } else {
      const res = await api.post('/pw/announcements', payload)
      showToast(res.ok ? '创建成功' : '创建失败')
      if (res.ok) {
        showModal.value = false
        loadPage(0)
      }
    }
  } catch (e) {
    console.error('保存公告失败:', e)
    showToast('保存失败')
  } finally {
    saving.value = false
  }
}

async function remove(item) {
  if (!window.confirm(`确认删除公告「${item.title}」？`)) return
  try {
    const res = await api.post(`/pw/announcements/delete/${item.id}`)
    showToast(res.ok ? '删除成功' : '删除失败')
    if (res.ok) {
      // 当前页删空后回退一页
      if (list.value.length === 1 && page.value > 0) {
        loadPage(page.value - 1)
      } else {
        loadPage(page.value)
      }
    }
  } catch (e) {
    console.error('删除公告失败:', e)
    showToast('删除失败')
  }
}

function formatTime(t) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : '-'
}

function tagLabel(category) {
  return { FEATURE: '新功能', BUGFIX: '修复', IMPROVEMENT: '优化' }[category] || category || '-'
}

function tagClass(category) {
  if (category === 'BUGFIX') return 'aa-tag-danger'
  if (category === 'FEATURE') return 'aa-tag-feature'
  return 'aa-tag-improve'
}

onMounted(() => loadPage(0))
</script>

<style scoped>
.announcement-admin {
  padding: 20px;
  color: #333;
}

.aa-toolbar {
  margin-bottom: 16px;
  display: flex;
  justify-content: flex-end;
}

.aa-card {
  background: #fff;
  border-radius: 10px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
  padding: 16px;
}

.aa-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.92rem;
}

.aa-table th,
.aa-table td {
  padding: 12px 10px;
  text-align: left;
  border-bottom: 1px solid #f0f0f0;
}

.aa-table th {
  background: #fafafa;
  font-weight: 600;
  color: #666;
}

.aa-title-cell {
  max-width: 260px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.aa-empty {
  text-align: center;
  color: #999;
  padding: 40px 0 !important;
}

.aa-tag {
  display: inline-block;
  padding: 3px 10px;
  border-radius: 5px;
  font-size: 0.78rem;
  font-weight: 600;
}

.aa-tag-feature {
  background: #e0f2f1;
  color: #00695c;
}

.aa-tag-danger {
  background: #fce4ec;
  color: #c62828;
}

.aa-tag-improve {
  background: #e8f5e9;
  color: #2e7d32;
}

.aa-btn {
  padding: 8px 16px;
  border: 1px solid #ddd;
  border-radius: 6px;
  background: #fff;
  cursor: pointer;
  font-size: 0.9rem;
}

.aa-btn:hover:not(:disabled) {
  border-color: #4caf50;
  color: #4caf50;
}

.aa-btn-primary {
  background: #4caf50;
  border-color: #4caf50;
  color: #fff;
}

.aa-btn-primary:hover:not(:disabled) {
  background: #43a047;
  color: #fff;
}

.aa-btn-danger {
  color: #c62828;
}

.aa-btn-danger:hover:not(:disabled) {
  border-color: #c62828;
  color: #c62828;
}

.aa-btn-sm {
  padding: 4px 10px;
  font-size: 0.82rem;
  margin-right: 6px;
}

.aa-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.aa-actions {
  white-space: nowrap;
}

.aa-pagination {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 16px;
  margin-top: 16px;
}

.aa-page-info {
  font-size: 0.88rem;
  color: #666;
}

.aa-modal-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.45);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1000;
}

.aa-modal-box {
  background: #fff;
  border-radius: 12px;
  padding: 24px;
  width: 520px;
  max-width: 92vw;
  max-height: 88vh;
  overflow-y: auto;
}

.aa-modal-title {
  margin: 0 0 18px 0;
  font-size: 1.15rem;
  color: #2c3e50;
}

.aa-form-item {
  margin-bottom: 14px;
}

.aa-form-item label {
  display: block;
  margin-bottom: 6px;
  font-size: 0.88rem;
  color: #555;
  font-weight: 600;
}

.aa-form-item input,
.aa-form-item select,
.aa-form-item textarea {
  width: 100%;
  box-sizing: border-box;
  padding: 9px 12px;
  border: 1px solid #ddd;
  border-radius: 6px;
  font-size: 0.92rem;
}

.aa-form-item textarea {
  resize: vertical;
}

.aa-form-row {
  display: flex;
  gap: 14px;
}

.aa-form-row .aa-form-item {
  flex: 1;
}

.aa-modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 18px;
}

.aa-toast {
  position: fixed;
  top: 24px;
  left: 50%;
  transform: translateX(-50%);
  background: rgba(0, 0, 0, 0.75);
  color: #fff;
  padding: 10px 22px;
  border-radius: 8px;
  font-size: 0.9rem;
  z-index: 1100;
}
</style>
