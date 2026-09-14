<template>
  <div class="ip-blacklist-admin">
    <div class="iba-toolbar">
      <button class="iba-btn iba-btn-primary" @click="openCreate">新增黑名单</button>
    </div>

    <div class="iba-card">
      <table class="iba-table">
        <thead>
          <tr>
            <th>ID</th>
            <th>IP 地址</th>
            <th>备注</th>
            <th>创建时间</th>
            <th>操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="item in list" :key="item.id">
            <td>{{ item.id }}</td>
            <td class="iba-ip-cell">{{ item.ip }}</td>
            <td>{{ item.remark || '-' }}</td>
            <td>{{ formatTime(item.createdAt) }}</td>
            <td class="iba-actions">
              <button class="iba-btn iba-btn-sm iba-btn-danger" @click="remove(item)">删除</button>
            </td>
          </tr>
          <tr v-if="!loading && list.length === 0">
            <td colspan="5" class="iba-empty">暂无黑名单 IP</td>
          </tr>
        </tbody>
      </table>

      <div class="iba-pagination" v-if="totalPages > 1">
        <button class="iba-btn iba-btn-sm" :disabled="page <= 0" @click="loadPage(page - 1)">上一页</button>
        <span class="iba-page-info">第 {{ page + 1 }} / {{ totalPages }} 页</span>
        <button class="iba-btn iba-btn-sm" :disabled="page >= totalPages - 1" @click="loadPage(page + 1)">下一页</button>
      </div>
    </div>

    <!-- 新增弹窗 -->
    <div class="iba-modal-overlay" v-if="showModal" @click.self="showModal = false">
      <div class="iba-modal-box">
        <h3 class="iba-modal-title">新增黑名单 IP</h3>
        <div class="iba-form-item">
          <label>IP 地址 *</label>
          <input v-model="form.ip" placeholder="如 1.2.3.4" @keyup.enter="save" />
        </div>
        <div class="iba-form-item">
          <label>备注</label>
          <input v-model="form.remark" placeholder="拉黑原因（可选）" @keyup.enter="save" />
        </div>
        <div class="iba-modal-actions">
          <button class="iba-btn" @click="showModal = false">取消</button>
          <button class="iba-btn iba-btn-primary" @click="save" :disabled="saving">{{ saving ? '保存中...' : '保存' }}</button>
        </div>
      </div>
    </div>

    <div class="iba-toast" v-if="toast">{{ toast }}</div>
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
const form = ref({ ip: '', remark: '' })
const toast = ref('')
const size = 10

function showToast(msg) {
  toast.value = msg
  setTimeout(() => (toast.value = ''), 2000)
}

async function loadPage(p) {
  loading.value = true
  try {
    const res = await api.get(`/ipBlacklist?page=${p}&size=${size}`)
    if (!res.ok) {
      showToast('加载失败')
      return
    }
    const data = await res.json()
    list.value = (data && data.records) || []
    totalPages.value = (data && data.totalPages) || 0
    page.value = p
  } catch (e) {
    console.error('加载黑名单列表失败:', e)
    showToast('加载失败')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  form.value = { ip: '', remark: '' }
  showModal.value = true
}

function isValidIp(ip) {
  // 支持 IPv4 与 IPv6
  const v4 = /^(\d{1,3}\.){3}\d{1,3}$/
  const v6 = /^[0-9a-fA-F:]+$/
  if (v4.test(ip)) {
    return ip.split('.').every(seg => Number(seg) >= 0 && Number(seg) <= 255)
  }
  return v6.test(ip)
}

async function save() {
  const ip = (form.value.ip || '').trim()
  if (!ip) {
    showToast('IP 地址不能为空')
    return
  }
  if (!isValidIp(ip)) {
    showToast('IP 地址格式不正确')
    return
  }
  saving.value = true
  try {
    const res = await api.post('/ipBlacklist', { ip, remark: (form.value.remark || '').trim() || null })
    showToast(res.ok ? '添加成功' : '添加失败')
    if (res.ok) {
      showModal.value = false
      loadPage(page.value)
    }
  } catch (e) {
    console.error('添加黑名单失败:', e)
    showToast('添加失败')
  } finally {
    saving.value = false
  }
}

async function remove(item) {
  if (!window.confirm(`确认将 IP「${item.ip}」移出黑名单？`)) return
  try {
    const res = await api.post(`/ipBlacklist/delete/${encodeURIComponent(item.ip)}`)
    showToast(res.ok ? '删除成功' : '删除失败')
    if (res.ok) {
      loadPage(page.value)
    }
  } catch (e) {
    console.error('删除黑名单失败:', e)
    showToast('删除失败')
  }
}

function formatTime(t) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : '-'
}

onMounted(() => loadPage(0))
</script>

<style scoped>
.ip-blacklist-admin {
  padding: 20px;
  color: #333;
}

.iba-toolbar {
  margin-bottom: 16px;
  display: flex;
  justify-content: flex-end;
}

.iba-card {
  background: #fff;
  border-radius: 10px;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
  padding: 16px;
}

.iba-table {
  width: 100%;
  border-collapse: collapse;
  font-size: 0.92rem;
}

.iba-table th,
.iba-table td {
  padding: 12px 10px;
  text-align: left;
  border-bottom: 1px solid #f0f0f0;
}

.iba-table th {
  background: #fafafa;
  font-weight: 600;
  color: #666;
}

.iba-ip-cell {
  font-family: 'Courier New', monospace;
  font-weight: 600;
}

.iba-empty {
  text-align: center;
  color: #999;
  padding: 40px 0 !important;
}

.iba-btn {
  padding: 8px 16px;
  border: 1px solid #ddd;
  border-radius: 6px;
  background: #fff;
  cursor: pointer;
  font-size: 0.9rem;
}

.iba-btn:hover:not(:disabled) {
  border-color: #4caf50;
  color: #4caf50;
}

.iba-btn-primary {
  background: #4caf50;
  border-color: #4caf50;
  color: #fff;
}

.iba-btn-primary:hover:not(:disabled) {
  background: #43a047;
  color: #fff;
}

.iba-btn-danger {
  color: #c62828;
}

.iba-btn-danger:hover:not(:disabled) {
  border-color: #c62828;
  color: #c62828;
}

.iba-btn-sm {
  padding: 4px 10px;
  font-size: 0.82rem;
}

.iba-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.iba-actions {
  white-space: nowrap;
}

.iba-pagination {
  display: flex;
  justify-content: center;
  align-items: center;
  gap: 16px;
  margin-top: 16px;
}

.iba-page-info {
  font-size: 0.88rem;
  color: #666;
}

.iba-modal-overlay {
  position: fixed;
  inset: 0;
  background: rgba(0, 0, 0, 0.45);
  display: flex;
  align-items: center;
  justify-content: center;
  z-index: 1000;
}

.iba-modal-box {
  background: #fff;
  border-radius: 12px;
  padding: 24px;
  width: 440px;
  max-width: 92vw;
}

.iba-modal-title {
  margin: 0 0 18px 0;
  font-size: 1.15rem;
  color: #2c3e50;
}

.iba-form-item {
  margin-bottom: 14px;
}

.iba-form-item label {
  display: block;
  margin-bottom: 6px;
  font-size: 0.88rem;
  color: #555;
  font-weight: 600;
}

.iba-form-item input {
  width: 100%;
  box-sizing: border-box;
  padding: 9px 12px;
  border: 1px solid #ddd;
  border-radius: 6px;
  font-size: 0.92rem;
}

.iba-modal-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 18px;
}

.iba-toast {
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