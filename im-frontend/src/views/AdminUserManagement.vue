<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>用户管理</h2>
        <span class="adm-page-hint" v-if="refreshTime">
          <i class="fas fa-clock"></i> {{ refreshTime }}
        </span>
      </div>

      <div class="adm-toolbar">
        <div class="adm-search">
          <i class="fas fa-magnifying-glass"></i>
          <input
            class="adm-input"
            type="text"
            v-model="searchQuery"
            placeholder="输入 ID、账户号或昵称搜索..."
            autocomplete="off"
            @input="handleSearch"
          >
        </div>
        <div class="adm-toolbar-right">
          <button class="adm-btn" @click="clearSearch">
            <i class="fas fa-xmark"></i> 清除
          </button>
          <button class="adm-btn adm-btn-primary" @click="openAddModal">
            <i class="fas fa-plus"></i> 添加用户
          </button>
        </div>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-table-wrap" :class="{ loading: tableLoading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th
                  class="adm-sortable"
                  :class="sortClass('id')"
                  @click="toggleSort('id')"
                >ID</th>
                <th
                  class="adm-sortable"
                  :class="sortClass('username')"
                  @click="toggleSort('username')"
                >昵称 / 账户号</th>
                <th>状态</th>
                <th
                  class="adm-sortable"
                  :class="sortClass('level')"
                  @click="toggleSort('level')"
                >等级</th>
                <th>超级管理员</th>
                <th
                  class="adm-sortable"
                  :class="sortClass('joinDate')"
                  @click="toggleSort('joinDate')"
                >加入日期</th>
                <th>IP 属地</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-if="displayEmployees.length === 0">
                <td colspan="8" class="adm-empty">没有找到匹配的用户</td>
              </tr>
              <tr v-for="employee in displayEmployees" :key="employee.id">
                <td>{{ employee.id }}</td>
                <td>
                  <div class="adm-user-name">{{ employee.nickname || employee.username }}</div>
                  <div class="adm-user-account">账户号：{{ employee.username }}</div>
                </td>
                <td>
                  <span class="adm-dot" :class="employee.isOnline ? 'online' : 'offline'"></span>
                  {{ employee.isOnline ? '在线' : '离线' }}
                </td>
                <td>
                  <span class="adm-level" :style="{ color: employee.titleColor || '#2f6bff' }">
                    LV{{ employee.level }} {{ employee.titleName || '' }}
                  </span>
                </td>
                <td>
                  <span class="adm-tag" :class="employee.isSuperAdmin ? 'adm-tag-blue' : 'adm-tag-gray'">
                    {{ employee.isSuperAdmin ? '是' : '否' }}
                  </span>
                </td>
                <td>{{ formatDate(employee.joinDate) }}</td>
                <td>{{ employee.ipRegion || '—' }}</td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-icon-btn edit" @click="openEditModal(employee)" title="编辑">
                      <i class="fas fa-pen"></i>
                    </button>
                    <button
                      :class="['adm-icon-btn', employee.isSuperAdmin ? 'danger' : 'primary']"
                      @click="toggleAdmin(employee)"
                      :title="employee.isSuperAdmin ? '取消权限' : '设为管理员'"
                    >
                      <i :class="employee.isSuperAdmin ? 'fas fa-user-xmark' : 'fas fa-user-shield'"></i>
                    </button>
                    <button class="adm-icon-btn danger" @click="confirmDelete(employee)" title="删除">
                      <i class="fas fa-trash-can"></i>
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>

    <!-- 新增 / 编辑用户 -->
    <div class="adm-modal-overlay" :class="{ show: showFormModal }" @click.self="closeFormModal">
      <div class="adm-modal">
        <div class="adm-modal-head">
          <h3>{{ isEditing ? '编辑用户信息' : '添加新用户' }}</h3>
          <button class="adm-modal-close" @click="closeFormModal">&times;</button>
        </div>
        <form @submit.prevent="saveEmployee">
          <div class="adm-modal-body">
            <div class="adm-form-group">
              <label>账户号（登录用，创建后不可修改）</label>
              <input class="adm-input" type="text" v-model="form.username" :readonly="isEditing" required>
            </div>
            <div class="adm-form-group">
              <label>昵称（展示用，可随时修改）</label>
              <input class="adm-input" type="text" v-model="form.nickname" maxlength="36" placeholder="留空则默认与账户号一致">
              <small class="adm-form-hint">最多 36 个字符，不限语言</small>
            </div>
            <div class="adm-form-group">
              <label>密码设置</label>
              <input
                class="adm-input"
                type="password"
                v-model="form.password"
                :placeholder="isEditing ? '留空则不修改密码' : ''"
                :required="!isEditing"
              >
              <small v-if="isEditing" class="adm-form-hint">留空将保持原密码不变</small>
            </div>
            <div class="adm-grid-2">
              <div class="adm-form-group">
                <label>年龄</label>
                <input class="adm-input" type="number" v-model="form.age">
              </div>
              <div class="adm-form-group">
                <label>地区</label>
                <input class="adm-input" type="text" v-model="form.region">
              </div>
              <div class="adm-form-group">
                <label>性别</label>
                <select class="adm-select" v-model="form.gender">
                  <option value="MALE">男</option>
                  <option value="FEMALE">女</option>
                  <option value="SECRET">保密</option>
                </select>
              </div>
              <div class="adm-form-group">
                <label>电话</label>
                <input class="adm-input" type="text" v-model="form.phone">
              </div>
            </div>
            <div class="adm-form-group">
              <label>邮箱</label>
              <input class="adm-input" type="email" v-model="form.email">
            </div>
            <div class="adm-form-group">
              <label>简介</label>
              <input class="adm-input" type="text" v-model="form.bio">
            </div>
          </div>
          <div class="adm-modal-foot">
            <button type="button" class="adm-btn" @click="closeFormModal">取消</button>
            <button type="submit" class="adm-btn adm-btn-primary" :disabled="formSubmitting">
              {{ formSubmitting ? '保存中...' : '保存' }}
            </button>
          </div>
        </form>
      </div>
    </div>

    <!-- 删除确认 -->
    <div class="adm-modal-overlay" :class="{ show: showDeleteModal }" @click.self="closeDeleteModal">
      <div class="adm-modal sm">
        <div class="adm-modal-head">
          <h3>确认删除</h3>
          <button class="adm-modal-close" @click="closeDeleteModal">&times;</button>
        </div>
        <div class="adm-modal-body">
          <p class="adm-modal-message">确定要删除此用户吗？此操作不可撤销。</p>
        </div>
        <div class="adm-modal-foot">
          <button type="button" class="adm-btn" @click="closeDeleteModal">取消</button>
          <button type="button" class="adm-btn adm-btn-danger" @click="deleteEmployee" :disabled="deleteSubmitting">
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
  nickname: '',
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
    (e.username || '').toLowerCase().includes(term) ||
    (e.nickname || '').toLowerCase().includes(term)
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
        valA = (a.nickname || a.username || '').toLowerCase()
        valB = (b.nickname || b.username || '').toLowerCase()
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
    'adm-sort-active': sortField.value === field,
    'adm-sort-asc': sortField.value === field && sortDirection.value === 'asc',
    'adm-sort-desc': sortField.value === field && sortDirection.value === 'desc'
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
    const response = await api.get('/admin/users')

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
    nickname: '',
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
    nickname: employee.nickname || employee.username || '',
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

  const nickname = String(form.value.nickname || '').trim()
  const payload = {
    username: form.value.username,
    age: form.value.age ? parseInt(form.value.age) : null,
    region: form.value.region || null,
    gender: form.value.gender,
    phone: form.value.phone || null,
    email: form.value.email || null,
    bio: form.value.bio || null
  }
  // 编辑时昵称留空表示不改；新增时后端会自动跟随账户号
  if (nickname) {
    payload.nickname = nickname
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
      response = await api.post(`/admin/users/${editingId.value}`, payload)
    } else {
      response = await api.post('/admin/users/addEmployee', payload)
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
    const response = await api.post(`/admin/users/delete/${deletingId.value}`)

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
    const response = await api.post(`/admin/users/${employee.id}/admin`, {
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
