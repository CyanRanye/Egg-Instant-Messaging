<template>
  <div class="um-container">
    <div class="um-card">
      <div class="um-card-header">
        <div class="um-header-left">
          <h2>用户列表</h2>
          <span class="um-refresh-time" v-if="refreshTime">{{ refreshTime }}</span>
        </div>
        <button class="um-btn um-btn-primary" @click="openAddModal">
          <i class="fas fa-plus"></i> 添加用户
        </button>
      </div>

      <div class="um-search-container">
        <input
          type="text"
          v-model="searchQuery"
          placeholder="输入ID或用户名搜索..."
          autocomplete="off"
          @input="handleSearch"
        >
        <button class="um-btn um-btn-secondary" @click="clearSearch">
          <i class="fas fa-times"></i> 清除
        </button>
      </div>

      <div class="um-table-wrapper" :class="{ 'um-loading': tableLoading }">
        <table class="um-table">
          <thead>
            <tr>
              <th
                class="um-sortable"
                :class="sortClass('id')"
                @click="toggleSort('id')"
              >ID</th>
              <th
                class="um-sortable"
                :class="sortClass('username')"
                @click="toggleSort('username')"
              >用户名</th>
              <th>状态</th>
              <th
                class="um-sortable"
                :class="sortClass('level')"
                @click="toggleSort('level')"
              >等级</th>
              <th>超级管理员</th>
              <th
                class="um-sortable"
                :class="sortClass('joinDate')"
                @click="toggleSort('joinDate')"
              >加入日期</th>
              <th>IP属地</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-if="displayEmployees.length === 0">
              <td colspan="8" class="um-empty-row">没有找到匹配的用户</td>
            </tr>
            <tr
              v-for="employee in displayEmployees"
              :key="employee.id"
              class="um-fade-in"
            >
              <td>{{ employee.id }}</td>
              <td>{{ employee.username }}</td>
              <td>
                <span class="um-status">
                  <span :class="employee.isOnline ? 'um-status-online' : 'um-status-offline'"></span>
                  {{ employee.isOnline ? '在线' : '离线' }}
                </span>
              </td>
              <td>
                <span class="um-title" :style="{ color: employee.titleColor || '#43A047' }">
                  LV{{ employee.level }} {{ employee.titleName || '' }}
                </span>
              </td>
              <td>
                <span :class="['um-badge', employee.isSuperAdmin ? 'um-badge-admin' : 'um-badge-user']">
                  {{ employee.isSuperAdmin ? '是' : '否' }}
                </span>
              </td>
              <td>{{ formatDate(employee.joinDate) }}</td>
              <td>{{ employee.ipRegion || '—' }}</td>
              <td class="um-actions">
                <button class="um-action-btn um-action-edit" @click="openEditModal(employee)" title="编辑">
                  <i class="fas fa-edit"></i>
                </button>
                <button
                  :class="['um-action-btn', employee.isSuperAdmin ? 'um-action-danger' : 'um-action-primary']"
                  @click="toggleAdmin(employee)"
                  :title="employee.isSuperAdmin ? '取消权限' : '设为管理员'"
                >
                  <i :class="employee.isSuperAdmin ? 'fas fa-user-times' : 'fas fa-user-shield'"></i>
                </button>
                <button class="um-action-btn um-action-delete" @click="confirmDelete(employee)" title="删除">
                  <i class="fas fa-trash"></i>
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="um-modal-overlay" :class="{ 'um-show': showFormModal }" @click.self="closeFormModal">
      <div class="um-modal-content">
        <div class="um-modal-header">
          <h3>{{ isEditing ? '编辑用户信息' : '添加新用户' }}</h3>
          <button class="um-close-btn" @click="closeFormModal">&times;</button>
        </div>
        <form @submit.prevent="saveEmployee">
          <div class="um-form-group">
            <label>用户名</label>
            <input type="text" v-model="form.username" :readonly="isEditing" required>
          </div>
          <div class="um-form-group">
            <label>密码设置</label>
            <input type="password" v-model="form.password" :placeholder="isEditing ? '留空则不修改密码' : ''" :required="!isEditing">
            <small v-if="isEditing" class="um-form-hint">留空将保持原密码不变</small>
          </div>
          <div class="um-form-group">
            <label>年龄</label>
            <input type="number" v-model="form.age">
          </div>
          <div class="um-form-group">
            <label>地区</label>
            <input type="text" v-model="form.region">
          </div>
          <div class="um-form-group">
            <label>性别</label>
            <select v-model="form.gender">
              <option value="MALE">男</option>
              <option value="FEMALE">女</option>
              <option value="SECRET">保密</option>
            </select>
          </div>
          <div class="um-form-group">
            <label>电话</label>
            <input type="text" v-model="form.phone">
          </div>
          <div class="um-form-group">
            <label>邮箱</label>
            <input type="email" v-model="form.email">
          </div>
          <div class="um-form-group">
            <label>简介</label>
            <input type="text" v-model="form.bio">
          </div>
          <div class="um-form-actions">
            <button type="button" class="um-btn um-btn-secondary" @click="closeFormModal">取消</button>
            <button type="submit" class="um-btn um-btn-primary" :disabled="formSubmitting">
              {{ formSubmitting ? '保存中...' : '保存' }}
            </button>
          </div>
        </form>
      </div>
    </div>

    <div class="um-modal-overlay" :class="{ 'um-show': showDeleteModal }" @click.self="closeDeleteModal">
      <div class="um-modal-content um-modal-small">
        <div class="um-modal-header">
          <h3>确认删除</h3>
          <button class="um-close-btn" @click="closeDeleteModal">&times;</button>
        </div>
        <p class="um-delete-message">确定要删除此用户吗？此操作不可撤销。</p>
        <div class="um-form-actions">
          <button type="button" class="um-btn um-btn-secondary" @click="closeDeleteModal">取消</button>
          <button type="button" class="um-btn um-btn-danger" @click="deleteEmployee" :disabled="deleteSubmitting">
            {{ deleteSubmitting ? '删除中...' : '删除' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'

const router = useRouter()

const employees = ref([])
const searchQuery = ref('')
const tableLoading = ref(false)
const refreshTime = ref('')

const showFormModal = ref(false)
const showDeleteModal = ref(false)
const isEditing = ref(false)
const editingId = ref(null)
const deletingId = ref(null)
const formSubmitting = ref(false)
const deleteSubmitting = ref(false)

const sortField = ref('id')
const sortDirection = ref('asc')

const form = ref({
  username: '',
  password: '',
  age: '',
  region: '',
  gender: 'SECRET',
  phone: '',
  email: '',
  bio: ''
})

let refreshInterval = null

const filteredEmployees = computed(() => {
  const term = searchQuery.value.toLowerCase().trim()
  if (!term) return [...employees.value]

  return employees.value.filter(e =>
    String(e.id).includes(term) ||
    (e.username || '').toLowerCase().includes(term)
  )
})

const displayEmployees = computed(() => {
  const list = [...filteredEmployees.value]
  const field = sortField.value
  const dir = sortDirection.value

  list.sort((a, b) => {
    let valA, valB
    switch (field) {
      case 'id':
        valA = a.id
        valB = b.id
        break
      case 'username':
        valA = (a.username || '').toLowerCase()
        valB = (b.username || '').toLowerCase()
        break
      case 'level':
        valA = a.level
        valB = b.level
        break
      case 'joinDate':
        valA = new Date(a.joinDate).getTime()
        valB = new Date(b.joinDate).getTime()
        break
      default:
        return 0
    }
    if (valA < valB) return dir === 'asc' ? -1 : 1
    if (valA > valB) return dir === 'asc' ? 1 : -1
    return 0
  })

  return list
})

function sortClass(field) {
  return {
    'um-sort-active': sortField.value === field,
    'um-sort-asc': sortField.value === field && sortDirection.value === 'asc',
    'um-sort-desc': sortField.value === field && sortDirection.value === 'desc'
  }
}

function toggleSort(field) {
  if (sortField.value === field) {
    sortDirection.value = sortDirection.value === 'asc' ? 'desc' : 'asc'
  } else {
    sortField.value = field
    sortDirection.value = 'asc'
  }
}

function formatDate(dateStr) {
  if (!dateStr) return ''
  return new Date(dateStr).toLocaleDateString()
}

function checkAdminLogin() {
  const token = getAccessToken()
  if (!token) {
    router.push('/admin-login')
    return false
  }
  return true
}

function showToast(message, isError = false) {
  window.parent.postMessage({
    type: 'showToast',
    message: message,
    isError: isError
  }, '*')
}

function updateRefreshTime() {
  const now = new Date()
  refreshTime.value = `最后刷新: ${now.toLocaleTimeString('zh-CN', { hour12: false })}`
}

async function loadEmployees() {
  try {
    tableLoading.value = true
    const response = await api.get('/pw/users')

    if (!response.ok) {
      if (response.status === 401) {
        router.push('/admin-login')
      }
      throw new Error('获取用户数据失败')
    }

    employees.value = await response.json()
    updateRefreshTime()
  } catch (error) {
    showToast(error.message, true)
    console.error('加载用户数据错误:', error)
  } finally {
    tableLoading.value = false
  }
}

function handleSearch() {
  // reactively handled by computed
}

function clearSearch() {
  searchQuery.value = ''
}

function resetForm() {
  form.value = {
    username: '',
    password: '',
    age: '',
    region: '',
    gender: 'SECRET',
    phone: '',
    email: '',
    bio: ''
  }
  isEditing.value = false
  editingId.value = null
}

function openAddModal() {
  resetForm()
  showFormModal.value = true
}

function openEditModal(employee) {
  isEditing.value = true
  editingId.value = employee.id
  form.value = {
    username: employee.username || '',
    password: '',
    age: employee.age ?? '',
    region: employee.region || '',
    gender: employee.gender || 'SECRET',
    phone: employee.phone || '',
    email: employee.email || '',
    bio: employee.bio || ''
  }
  showFormModal.value = true
}

function closeFormModal() {
  showFormModal.value = false
}

async function saveEmployee() {
  if (formSubmitting.value) return

  const payload = {
    username: form.value.username,
    age: form.value.age ? parseInt(form.value.age) : null,
    region: form.value.region || null,
    gender: form.value.gender,
    phone: form.value.phone || null,
    email: form.value.email || null,
    bio: form.value.bio || null
  }

  if (!isEditing.value) {
    if (!form.value.password) {
      showToast('添加新用户必须设置密码', true)
      return
    }
    payload.password = form.value.password
  } else {
    if (form.value.password) {
      payload.password = form.value.password
    }
  }

  try {
    formSubmitting.value = true

    let response
    if (isEditing.value) {
      response = await api.post(`/pw/users/${editingId.value}`, payload)
    } else {
      response = await api.post('/pw/users/addEmployee', payload)
    }

    if (!response.ok) {
      const errorData = await response.json()
      throw new Error(errorData.message || '保存失败')
    }

    showToast(isEditing.value ? '用户信息更新成功' : '用户添加成功')
    closeFormModal()
    loadEmployees()
  } catch (error) {
    showToast(error.message, true)
    console.error('保存用户错误:', error)
  } finally {
    formSubmitting.value = false
  }
}

function confirmDelete(employee) {
  if (employee.isSuperAdmin) {
    const superAdminCount = employees.value.filter(e => e.isSuperAdmin).length
    if (superAdminCount <= 1) {
      showToast('不能删除超级管理员', true)
      return
    }
  }

  deletingId.value = employee.id
  showDeleteModal.value = true
}

function closeDeleteModal() {
  showDeleteModal.value = false
  deletingId.value = null
}

async function deleteEmployee() {
  if (deleteSubmitting.value || !deletingId.value) return

  try {
    deleteSubmitting.value = true
    const response = await api.post(`/pw/users/delete/${deletingId.value}`)

    if (!response.ok) {
      const errorData = await response.json()
      throw new Error(errorData.message || '删除失败')
    }

    showToast('用户删除成功')
    closeDeleteModal()
    loadEmployees()
  } catch (error) {
    showToast(error.message, true)
    console.error('删除用户错误:', error)
  } finally {
    deleteSubmitting.value = false
  }
}

async function toggleAdmin(employee) {
  if (employee.isSuperAdmin) {
    const superAdminCount = employees.value.filter(e => e.isSuperAdmin).length
    if (superAdminCount <= 1) {
      showToast('系统中必须至少保留一个超级管理员', true)
      return
    }
  }

  const action = employee.isSuperAdmin ? '取消' : '设置'
  if (!confirm(`确定要${action}此员工的超级管理员权限吗？`)) return

  try {
    tableLoading.value = true
    const response = await api.post(`/pw/users/${employee.id}/admin`, {
      isSuperAdmin: !employee.isSuperAdmin
    })

    if (!response.ok) {
      const errorData = await response.json()
      throw new Error(errorData.message || `${action}超级管理员权限失败`)
    }

    showToast(`${action}超级管理员权限成功`)
    loadEmployees()
  } catch (error) {
    showToast(error.message, true)
    console.error(`${action}超级管理员权限错误:`, error)
  } finally {
    tableLoading.value = false
  }
}

function handleVisibilityChange() {
  if (!document.hidden) {
    loadEmployees()
  }
}

onMounted(() => {
  if (!checkAdminLogin()) return

  loadEmployees()
  refreshInterval = setInterval(() => {
    if (!document.hidden) {
      loadEmployees()
    }
  }, 15000)

  document.addEventListener('visibilitychange', handleVisibilityChange)
})

onUnmounted(() => {
  if (refreshInterval) clearInterval(refreshInterval)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
})
</script>

<style scoped>
.um-container {
  padding: 20px;
  height: 100%;
  overflow-y: auto;
  box-sizing: border-box;
}

.um-card {
  background: #fff;
  border-radius: 8px;
  box-shadow: 0 4px 6px rgba(0, 0, 0, 0.1);
  padding: 25px;
  transition: transform 0.3s ease, box-shadow 0.3s ease;
}

.um-card:hover {
  transform: translateY(-2px);
  box-shadow: 0 8px 15px rgba(0, 0, 0, 0.1);
}

.um-card-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding-bottom: 15px;
  border-bottom: 1px solid #e9ecef;
}

.um-header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.um-card-header h2 {
  font-size: 20px;
  font-weight: 600;
  color: #343a40;
  margin: 0;
}

.um-refresh-time {
  font-size: 12px;
  color: #9aa0a6;
  font-weight: normal;
}

.um-btn {
  padding: 8px 16px;
  border: none;
  border-radius: 6px;
  cursor: pointer;
  font-size: 14px;
  font-weight: 500;
  transition: all 0.3s ease;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.um-btn i {
  margin-right: 5px;
}

.um-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.um-btn-primary {
  background: #4285f4;
  color: #fff;
}

.um-btn-primary:hover:not(:disabled) {
  background: #3367d6;
  box-shadow: 0 2px 5px rgba(66, 133, 244, 0.3);
}

.um-btn-danger {
  background: #ea4335;
  color: #fff;
}

.um-btn-danger:hover:not(:disabled) {
  background: #d33426;
  box-shadow: 0 2px 5px rgba(234, 67, 53, 0.3);
}

.um-btn-secondary {
  background: #6c757d;
  color: #fff;
}

.um-btn-secondary:hover:not(:disabled) {
  background: #5a6268;
  box-shadow: 0 2px 5px rgba(108, 117, 125, 0.3);
}

.um-search-container {
  display: flex;
  margin-bottom: 20px;
  gap: 10px;
}

.um-search-container input {
  flex: 1;
  padding: 10px 15px;
  border: 1px solid #ced4da;
  border-radius: 6px;
  font-size: 14px;
  transition: border-color 0.3s ease;
}

.um-search-container input:focus {
  border-color: #4285f4;
  outline: none;
  box-shadow: 0 0 0 3px rgba(66, 133, 244, 0.15);
}

.um-table-wrapper {
  position: relative;
  overflow-x: auto;
}

.um-table-wrapper.um-loading {
  opacity: 0.7;
  pointer-events: none;
}

.um-table-wrapper.um-loading::after {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(255, 255, 255, 0.7);
  z-index: 10;
}

.um-table-wrapper.um-loading::before {
  content: '';
  position: absolute;
  top: 50%;
  left: 50%;
  width: 20px;
  height: 20px;
  margin: -10px 0 0 -10px;
  border: 3px solid rgba(0, 0, 0, 0.1);
  border-radius: 50%;
  border-top-color: #4285f4;
  animation: um-spin 1s ease-in-out infinite;
  z-index: 11;
}

@keyframes um-spin {
  to {
    transform: rotate(360deg);
  }
}

.um-table {
  width: 100%;
  border-collapse: collapse;
  margin-top: 15px;
}

.um-table th,
.um-table td {
  padding: 12px 15px;
  text-align: left;
  border-bottom: 1px solid #e9ecef;
  transition: background-color 0.3s ease;
}

.um-table th {
  background: #f8f9fa;
  font-weight: 600;
  color: #495057;
  position: sticky;
  top: 0;
}

.um-table tbody tr:hover {
  background-color: #f8f9fa;
}

.um-empty-row {
  text-align: center !important;
  color: #6c757d;
  padding: 30px 15px !important;
}

.um-sortable {
  cursor: pointer;
  position: relative;
  padding-right: 20px !important;
  user-select: none;
}

.um-sortable::after {
  content: '';
  position: absolute;
  right: 8px;
  top: 50%;
  transform: translateY(-50%);
  width: 0;
  height: 0;
  border-left: 5px solid transparent;
  border-right: 5px solid transparent;
  opacity: 0.5;
}

.um-sortable.um-sort-active::after {
  opacity: 1;
}

.um-sortable.um-sort-asc::after {
  border-bottom: 5px solid #495057;
  border-top: none;
}

.um-sortable.um-sort-desc::after {
  border-top: 5px solid #495057;
  border-bottom: none;
}

.um-status {
  display: inline-flex;
  align-items: center;
}

.um-status-online,
.um-status-offline {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  margin-right: 5px;
}

.um-status-online {
  background: #34a853;
}

.um-status-offline {
  background: #9aa0a6;
}

.um-badge {
  display: inline-block;
  padding: 3px 8px;
  border-radius: 10px;
  font-size: 12px;
  font-weight: 600;
}

.um-badge-admin {
  background: #fbbc05;
  color: #202124;
}

.um-badge-user {
  background: #e8f0fe;
  color: #1967d2;
}

.um-title {
  font-weight: 600;
  white-space: nowrap;
}

.um-actions {
  white-space: nowrap;
}

.um-action-btn {
  padding: 6px 12px;
  margin-right: 5px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 12px;
  font-weight: 500;
  transition: all 0.3s ease;
  display: inline-flex;
  align-items: center;
  color: #fff;
}

.um-action-btn i {
  margin-right: 3px;
}

.um-action-btn:hover {
  transform: translateY(-1px);
  box-shadow: 0 2px 3px rgba(0, 0, 0, 0.1);
}

.um-action-edit {
  background: #4285f4;
}

.um-action-edit:hover {
  background: #3367d6;
}

.um-action-primary {
  background: #4285f4;
}

.um-action-primary:hover {
  background: #3367d6;
}

.um-action-danger {
  background: #ea4335;
}

.um-action-danger:hover {
  background: #d33426;
}

.um-action-delete {
  background: #ea4335;
}

.um-action-delete:hover {
  background: #d33426;
}

.um-fade-in {
  animation: um-fadeIn 0.3s ease;
}

@keyframes um-fadeIn {
  from {
    opacity: 0;
  }
  to {
    opacity: 1;
  }
}

.um-modal-overlay {
  display: flex;
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(0, 0, 0, 0.5);
  z-index: 1050;
  justify-content: center;
  align-items: flex-start;
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.3s, visibility 0.3s;
  overflow-y: auto;
  padding: 20px 0;
}

.um-modal-overlay.um-show {
  opacity: 1;
  visibility: visible;
}

.um-modal-content {
  background: #fff;
  border-radius: 8px;
  width: 500px;
  max-width: 95%;
  padding: 25px;
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.2);
  transform: translateY(-20px);
  transition: transform 0.3s ease;
  margin: auto;
  max-height: 90vh;
  overflow-y: auto;
}

.um-modal-overlay.um-show .um-modal-content {
  transform: translateY(0);
}

.um-modal-small {
  width: 400px;
}

.um-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding-bottom: 15px;
  border-bottom: 1px solid #e9ecef;
}

.um-modal-header h3 {
  font-size: 18px;
  font-weight: 600;
  color: #343a40;
  margin: 0;
}

.um-close-btn {
  background: none;
  border: none;
  font-size: 24px;
  cursor: pointer;
  color: #6c757d;
  transition: color 0.3s ease;
  padding: 0;
  line-height: 1;
}

.um-close-btn:hover {
  color: #495057;
}

.um-form-group {
  margin-bottom: 20px;
}

.um-form-group label {
  display: block;
  margin-bottom: 8px;
  font-weight: 500;
  color: #495057;
}

.um-form-group input,
.um-form-group select {
  width: 100%;
  padding: 10px 12px;
  border: 1px solid #ced4da;
  border-radius: 6px;
  font-size: 14px;
  transition: border-color 0.3s ease;
  box-sizing: border-box;
}

.um-form-group input:focus,
.um-form-group select:focus {
  border-color: #4285f4;
  outline: none;
  box-shadow: 0 0 0 3px rgba(66, 133, 244, 0.15);
}

.um-form-group input[readonly] {
  background-color: #f8f9fa;
  color: #6c757d;
}

.um-form-hint {
  color: #6c757d;
  font-size: 12px;
}

.um-form-actions {
  display: flex;
  justify-content: flex-end;
  margin-top: 25px;
  gap: 10px;
}

.um-delete-message {
  margin-bottom: 20px;
  color: #555;
  line-height: 1.6;
}

@media (max-width: 768px) {
  .um-modal-content {
    width: 90%;
    padding: 15px;
  }

  .um-form-group input,
  .um-form-group select {
    padding: 8px 10px;
  }
}

@media (max-height: 700px) {
  .um-modal-content {
    max-height: 85vh;
  }
}
</style>