<template>
  <div class="sensitive-word-admin">
    <div class="swa-toolbar">
      <span class="swa-tip">词表变更后所有业务节点实时重建生效</span>
      <button class="swa-btn swa-btn-primary" @click="openCreate">新增敏感词</button>
    </div>

    <div class="swa-card">
      <table class="swa-table">
        <thead>
          <tr>
            <th>ID</th>
            <th>敏感词</th>
            <th>状态</th>
            <th>备注</th>
            <th>更新时间</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="item in list" :key="item.id">
            <td>{{ item.id }}</td>
            <td class="swa-word-cell">{{ item.word }}</td>
            <td>
              <span class="swa-tag" :class="item.enabled ? 'swa-tag-on' : 'swa-tag-off'">
                {{ item.enabled ? '启用' : '停用' }}
              </span>
            </td>
            <td>{{ item.remark || '-' }}</td>
            <td>{{ formatTime(item.updatedAt) }}</td>
            <td class="swa-actions">
              <button class="swa-btn swa-btn-sm" @click="toggle(item)">
                {{ item.enabled ? '停用' : '启用' }}
              </button>
              <button class="swa-btn swa-btn-sm swa-btn-danger" @click="remove(item)">删除</button>
            </td>
          </tr>
          <tr v-if="!loading && list.length === 0">
            <td colspan="6" class="swa-empty">暂无敏感词</td>
          </tr>
        </tbody>
      </table>

      <div class="swa-pagination" v-if="totalPages > 1">
        <button class="swa-btn swa-btn-sm" :disabled="page <= 0" @click="loadPage(page - 1)">上一页</button>
        <span class="swa-page-info">第 {{ page + 1 }} / {{ totalPages }} 页（共 {{ total }} 条）</span>
        <button class="swa-btn swa-btn-sm" :disabled="page >= totalPages - 1" @click="loadPage(page + 1)">下一页</button>
      </div>
    </div>

    <!-- 新增弹窗 -->
    <div class="swa-modal-overlay" v-if="showModal" @click.self="showModal = false">
      <div class="swa-modal-box">
        <h3 class="swa-modal-title">新增敏感词</h3>
        <div class="swa-form-item">
          <label>敏感词 *</label>
          <input v-model="form.word" maxlength="64" placeholder="如 赌博" @keyup.enter="save" />
        </div>
        <div class="swa-form-item">
          <label>备注</label>
          <input v-model="form.remark" maxlength="255" placeholder="分类 / 来源（可选）" @keyup.enter="save" />
        </div>
        <div class="swa-modal-actions">
          <button class="swa-btn" @click="showModal = false">取消</button>
          <button class="swa-btn swa-btn-primary" @click="save" :disabled="saving">{{ saving ? '保存中...' : '保存' }}</button>
        </div>
      </div>
    </div>

    <div class="swa-toast" v-if="toast">{{ toast }}</div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'

const list = ref([])
const page = ref(0)
const total = ref(0)
const totalPages = ref(0)
const loading = ref(true)
const saving = ref(false)
const showModal = ref(false)
const form = ref({ word: '', remark: '' })
const toast = ref('')
const size = 10

function showToast(msg) {
  toast.value = msg
  setTimeout(() => (toast.value = ''), 2000)
}

// 失败时优先展示后端返回的业务提示（如“该敏感词已存在”）
async function readMessage(res, fallback) {
  try {
    return (await res.text()) || fallback
  } catch (e) {
    return fallback
  }
}

async function loadPage(p) {
  loading.value = true
  try {
    const res = await api.get(`/pw/sensitiveWords/page?page=${p}&size=${size}`)
    if (!res.ok) {
      showToast(await readMessage(res, '加载失败'))
      return
    }
    const data = await res.json()
    list.value = (data && data.records) || []
    total.value = (data && data.total) || 0
    totalPages.value = (data && data.totalPages) || 0
    page.value = p
  } catch (e) {
    console.error('加载敏感词列表失败:', e)
    showToast('加载失败')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  form.value = { word: '', remark: '' }
  showModal.value = true
}

async function save() {
  const word = (form.value.word || '').trim()
  if (!word) {
    showToast('敏感词不能为空')
    return
  }
  if (word.length > 64) {
    showToast('敏感词长度不能超过 64 个字符')
    return
  }
  saving.value = true
  try {
    const res = await api.post('/pw/sensitiveWords', {
      word,
      remark: (form.value.remark || '').trim() || null
    })
    if (res.ok) {
      showToast('添加成功')
      showModal.value = false
      loadPage(0)
    } else {
      showToast(await readMessage(res, '添加失败'))
    }
  } catch (e) {
    console.error('添加敏感词失败:', e)
    showToast('添加失败')
  } finally {
    saving.value = false
  }
}

async function toggle(item) {
  const next = !item.enabled
  if (!next && !window.confirm(`确认停用敏感词「${item.word}」？停用后将不再参与过滤。`)) return
  try {
    const res = await api.post(`/pw/sensitiveWords/${item.id}/enabled?enabled=${next}`)
    if (res.ok) {
      showToast(next ? '已启用' : '已停用')
      loadPage(page.value)
    } else {
      showToast(await readMessage(res, '操作失败'))
    }
  } catch (e) {
    console.error('切换敏感词状态失败:', e)
    showToast('操作失败')
  }
}

async function remove(item) {
  if (!window.confirm(`确认删除敏感词「${item.word}」？删除后立即停止过滤。`)) return
  try {
    const res = await api.post(`/pw/sensitiveWords/delete/${item.id}`)
    if (res.ok) {
      showToast('删除成功')
      loadPage(page.value)
    } else {
      showToast(await readMessage(res, '删除失败'))
    }
  } catch (e) {
    console.error('删除敏感词失败:', e)
    showToast('删除失败')
  }
}

function formatTime(t) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : '-'
}

onMounted(() => loadPage(0))
</script>

<style scoped>
.sensitive-word-admin {
  padding: 20px;
  height: 100%;
  box-sizing: border-box;
  overflow-y: auto;
  color: #333;
}

.swa-toolbar {
  margin-bottom: 16px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
}

.swa-tip {
  font-size: 0.82rem;
  color: #8a8a8a;
}

.swa-card {
  background: #fff;
  border-radius: 10px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
  padding: 16px;
}

.swa-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.92rem;
}

.swa-table th,
.swa-table td {
  padding: 12px 10px;
  text-align: left;
  border-bottom: 1px solid #f0f0f0;
}

.swa-table th {
  background: #fafafa;
  font-weight: 600;
  color: #666;
}

.swa-word-cell {
  font-family: 'Courier New', monospace;
  font-weight: 600;
}

.swa-tag {
  display: inline-block;
  padding: 2px 10px;
  border-radius: 10px;
  font-size: 0.78rem;
}

.swa-tag-on {
  background: #e8f5e9;
  color: #2e7d32;
}

.swa-tag-off {
  background: #f5f5f5;
  color: #8a8a8a;
}

.swa-empty {
  text-align: center;
  color: #999;
  padding: 40px 0 !important;
}

.swa-btn {
  padding: 8px 16px;
  border: 1px solid #ddd;
  border-radius: 6px;
  background: #fff;
  cursor: pointer;
  font-size: 0.9rem;
}

.swa-btn:hover:not(:disabled) {
  border-color: #4caf50;
  color: #4caf50;
}

.swa-btn-primary {
  background: #4caf50;
  border-color: #4caf50;
  color: #fff;
}

.swa-btn-primary:hover:not(:disabled) {
  background: #43a047;
  color: #fff;
}

.swa-btn-danger {
  color: #c62828;
}

.swa-btn-danger:hover:not(:disabled) {
  border-color: #c62828;
  color: #c62828;
}

.swa-btn-sm {
  padding: 4px 10px;
  font-size: 0.82rem;
}

.swa-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.swa-actions {
  white-space: nowrap;
}

.swa-pagination {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 16px;
  margin-top: 16px;
}

.swa-page-info {
  font-size: 0.88rem;
  color: #666;
}

.swa-modal-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.45);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1000;
}

.swa-modal-box {
  background: #fff;
  border-radius: 12px;
  padding: 24px;
  width: 440px;
  max-width: 92vw;
}

.swa-modal-title {
  margin: 0 0 18px 0;
  font-size: 1.15rem;
  color: #2c3e50;
}

.swa-form-item {
  margin-bottom: 14px;
}

.swa-form-item label {
  display: block;
  margin-bottom: 6px;
  font-size: 0.88rem;
  color: #555;
  font-weight: 600;
}

.swa-form-item input {
  width: 100%;
  box-sizing: border-box;
  padding: 9px 12px;
  border: 1px solid #ddd;
  border-radius: 6px;
  font-size: 0.92rem;
}

.swa-modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 18px;
}

.swa-toast {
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
