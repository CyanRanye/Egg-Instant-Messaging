<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>管理员管理</h2>
        <span class="adm-page-hint">管理员从已有用户中选择，登录仍使用该用户的账号密码</span>
      </div>

      <div class="adm-toolbar end">
        <button class="adm-btn adm-btn-primary" @click="openAdd">
          <i class="fas fa-plus"></i> 新增管理员
        </button>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-table-wrap" :class="{ loading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>账户号</th>
                <th>昵称</th>
                <th>类型</th>
                <th>状态</th>
                <th>可见菜单</th>
                <th>备注</th>
                <th>创建时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="admin in list" :key="admin.adminId">
                <td class="adm-mono">{{ admin.username }}</td>
                <td>{{ admin.nickname }}</td>
                <td>
                  <span class="adm-tag" :class="admin.superAdmin ? 'ok' : ''">
                    {{ admin.superAdmin ? '超级管理员' : '普通管理员' }}
                  </span>
                </td>
                <td>{{ admin.status === 1 ? '启用' : '停用' }}</td>
                <td>{{ admin.superAdmin ? '全部' : admin.menuCount }}</td>
                <td>{{ admin.remark || '—' }}</td>
                <td>{{ formatTime(admin.createdAt) }}</td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm" @click="toggleSuper(admin)">
                      {{ admin.superAdmin ? '取消超管' : '设为超管' }}
                    </button>
                    <button class="adm-btn adm-btn-sm" @click="toggleStatus(admin)">
                      {{ admin.status === 1 ? '停用' : '启用' }}
                    </button>
                    <button class="adm-btn adm-btn-sm adm-btn-danger" @click="remove(admin)">移除</button>
                  </div>
                </td>
              </tr>
              <tr v-if="!loading && list.length === 0">
                <td colspan="8" class="adm-empty">暂无管理员</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>

    <div class="adm-modal-overlay" :class="{ show: showAdd }" @click.self="showAdd = false">
      <div class="adm-modal">
        <div class="adm-modal-head">
          <h3>新增管理员</h3>
          <button class="adm-modal-close" @click="showAdd = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="adm-form-group">
            <label>搜索用户</label>
            <input
              class="adm-input"
              v-model="keyword"
              placeholder="输入账户号或昵称"
              @input="onKeywordInput"
            />
          </div>
          <div class="adm-form-group" v-if="candidates.length > 0">
            <label>选择用户</label>
            <div class="adm-candidate-list">
              <button
                v-for="user in candidates"
                :key="user.userId"
                class="adm-candidate"
                :class="{ active: selectedUserId === user.userId }"
                @click="selectedUserId = user.userId"
              >
                <span class="adm-mono">{{ user.username }}</span>
                <span>{{ user.nickname }}</span>
              </button>
            </div>
          </div>
          <div class="adm-form-group" v-else-if="keyword && !searching">
            <span class="adm-page-hint">没有匹配的可选用户</span>
          </div>
          <div class="adm-form-group">
            <label>备注</label>
            <input class="adm-input" v-model="remark" placeholder="可选" />
          </div>
          <div class="adm-form-group">
            <label class="adm-check"><input type="checkbox" v-model="isSuper" /> 设为超级管理员</label>
          </div>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" @click="showAdd = false">取消</button>
          <button class="adm-btn adm-btn-primary" :disabled="saving || !selectedUserId" @click="save">
            {{ saving ? '保存中...' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <div class="adm-toast" :class="{ show: !!toast }">
      <i class="fas fa-circle-check"></i>
      {{ toast }}
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'

const list = ref([])
const loading = ref(true)
const saving = ref(false)
const searching = ref(false)
const showAdd = ref(false)
const keyword = ref('')
const candidates = ref([])
const selectedUserId = ref(null)
const remark = ref('')
const isSuper = ref(false)
const toast = ref('')
let searchTimer = null

function showToast(message) {
  toast.value = message
  setTimeout(() => (toast.value = ''), 2000)
}

function formatTime(value) {
  if (!value) return '—'
  return String(value).replace('T', ' ').slice(0, 16)
}

async function loadAdmins() {
  loading.value = true
  try {
    const response = await api.get('/admin/admins')
    if (!response.ok) throw new Error('加载管理员失败')
    list.value = await response.json()
  } catch (error) {
    showToast(error.message)
  } finally {
    loading.value = false
  }
}

function openAdd() {
  keyword.value = ''
  candidates.value = []
  selectedUserId.value = null
  remark.value = ''
  isSuper.value = false
  showAdd.value = true
}

function onKeywordInput() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(searchCandidates, 300)
}

async function searchCandidates() {
  searching.value = true
  try {
    const response = await api.get(`/admin/admins/candidates?keyword=${encodeURIComponent(keyword.value.trim())}`)
    if (!response.ok) throw new Error('搜索失败')
    candidates.value = await response.json()
    if (candidates.value.length === 1) {
      selectedUserId.value = candidates.value[0].userId
    }
  } catch (error) {
    showToast(error.message)
  } finally {
    searching.value = false
  }
}

async function save() {
  if (!selectedUserId.value) return
  saving.value = true
  try {
    const response = await api.post('/admin/admins', {
      userId: selectedUserId.value,
      isSuper: isSuper.value,
      remark: remark.value
    })
    if (!response.ok) throw new Error(await response.text())
    showAdd.value = false
    showToast('管理员已添加')
    await loadAdmins()
  } catch (error) {
    showToast(error.message || '添加失败')
  } finally {
    saving.value = false
  }
}

async function patchAdmin(admin, payload, successMessage) {
  try {
    const response = await api.post(`/admin/admins/${admin.adminId}`, payload)
    if (!response.ok) throw new Error(await response.text())
    showToast(successMessage)
    await loadAdmins()
  } catch (error) {
    showToast(error.message || '操作失败')
  }
}

function toggleSuper(admin) {
  const next = !admin.superAdmin
  const tip = next ? `确定将「${admin.username}」设为超级管理员？` : `确定取消「${admin.username}」的超级管理员身份？`
  if (!confirm(tip)) return
  patchAdmin(admin, { isSuper: next }, next ? '已设为超管' : '已取消超管')
}

function toggleStatus(admin) {
  const next = admin.status === 1 ? 0 : 1
  if (!confirm(next === 1 ? `确定启用「${admin.username}」？` : `确定停用「${admin.username}」？停用后无法登录控制台。`)) return
  patchAdmin(admin, { status: next }, next === 1 ? '已启用' : '已停用')
}

async function remove(admin) {
  if (!confirm(`确定移除「${admin.username}」的管理员身份？`)) return
  try {
    const response = await api.post(`/admin/admins/delete/${admin.adminId}`)
    if (!response.ok) throw new Error(await response.text())
    showToast('已移除')
    await loadAdmins()
  } catch (error) {
    showToast(error.message || '移除失败')
  }
}

onMounted(loadAdmins)
</script>

<style scoped>
.adm-candidate-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 180px;
  overflow-y: auto;
}

.adm-candidate {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 10px;
  border: 1px solid var(--adm-border, #e2e8f0);
  border-radius: 8px;
  background: #fff;
  cursor: pointer;
  font-size: 13px;
}

.adm-candidate.active {
  border-color: #2563eb;
  background: rgba(37, 99, 235, 0.08);
}
</style>
