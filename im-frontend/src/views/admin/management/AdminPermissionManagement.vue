<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>权限配置</h2>
        <span class="adm-page-hint">为普通管理员分配可见菜单；超级管理员始终拥有全部菜单</span>
      </div>

      <div class="adm-perm-layout">
        <div class="adm-card" style="--i: 0">
          <div class="adm-perm-title">管理员</div>
          <div class="adm-table-wrap" :class="{ loading }">
            <table class="adm-table">
              <thead>
                <tr>
                  <th>账户号</th>
                  <th>类型</th>
                </tr>
              </thead>
              <tbody>
                <tr
                  v-for="admin in admins"
                  :key="admin.adminId"
                  class="adm-perm-row"
                  :class="{ active: currentAdminId === admin.adminId }"
                  @click="selectAdmin(admin)"
                >
                  <td class="adm-mono">{{ admin.username }}</td>
                  <td>{{ admin.superAdmin ? '超管' : '普通' }}</td>
                </tr>
                <tr v-if="!loading && admins.length === 0">
                  <td colspan="2" class="adm-empty">暂无管理员</td>
                </tr>
              </tbody>
            </table>
          </div>
        </div>

        <div class="adm-card" style="--i: 1">
          <div class="adm-perm-title">
            菜单权限
            <span v-if="currentAdmin" class="adm-page-hint">{{ currentAdmin.username }}</span>
          </div>

          <div v-if="!currentAdmin" class="adm-empty">请选择左侧管理员</div>
          <div v-else-if="currentAdmin.superAdmin" class="adm-empty">
            超级管理员拥有全部菜单，无需配置
          </div>
          <template v-else>
            <div class="adm-perm-grid">
              <label v-for="menu in menus" :key="menu.id" class="adm-check">
                <input type="checkbox" :value="menu.id" v-model="checkedMenuIds" />
                {{ menu.menuName }}
                <span class="adm-mono adm-perm-code">{{ menu.permCode }}</span>
              </label>
            </div>
            <div class="adm-toolbar end" style="margin-top: 12px">
              <button class="adm-btn" @click="selectAll">全选</button>
              <button class="adm-btn" @click="clearAll">清空</button>
              <button class="adm-btn adm-btn-primary" :disabled="saving" @click="saveGrant">
                {{ saving ? '保存中...' : '保存权限' }}
              </button>
            </div>
          </template>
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
import { ref, computed, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'

const admins = ref([])
const menus = ref([])
const currentAdminId = ref(null)
const checkedMenuIds = ref([])
const loading = ref(true)
const saving = ref(false)
const toast = ref('')

const currentAdmin = computed(() => admins.value.find(item => item.adminId === currentAdminId.value) || null)

function showToast(message) {
  toast.value = message
  setTimeout(() => (toast.value = ''), 2000)
}

async function loadAll() {
  loading.value = true
  try {
    const [adminResponse, menuResponse] = await Promise.all([
      api.get('/admin/admins'),
      api.get('/admin/menus/grantable')
    ])
    if (!adminResponse.ok) throw new Error('加载管理员失败')
    if (!menuResponse.ok) throw new Error('加载菜单失败')
    admins.value = await adminResponse.json()
    menus.value = await menuResponse.json()

    const firstNormal = admins.value.find(item => !item.superAdmin)
    if (firstNormal) {
      await selectAdmin(firstNormal)
    }
  } catch (error) {
    showToast(error.message)
  } finally {
    loading.value = false
  }
}

async function selectAdmin(admin) {
  currentAdminId.value = admin.adminId
  checkedMenuIds.value = []
  if (admin.superAdmin) return
  try {
    const response = await api.get(`/admin/admins/${admin.adminId}/menus`)
    if (!response.ok) throw new Error('加载授权失败')
    checkedMenuIds.value = await response.json()
  } catch (error) {
    showToast(error.message)
  }
}

function selectAll() {
  checkedMenuIds.value = menus.value.map(menu => menu.id)
}

function clearAll() {
  checkedMenuIds.value = []
}

async function saveGrant() {
  if (!currentAdmin.value) return
  saving.value = true
  try {
    const response = await api.post(`/admin/admins/${currentAdmin.value.adminId}/menus`, {
      menuIds: checkedMenuIds.value
    })
    if (!response.ok) throw new Error(await response.text())
    showToast('权限已保存')
  } catch (error) {
    showToast(error.message || '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(loadAll)
</script>

<style scoped>
.adm-perm-layout {
  display: grid;
  grid-template-columns: 320px 1fr;
  gap: 16px;
  align-items: start;
}

.adm-perm-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 12px 16px;
  font-weight: 600;
  border-bottom: 1px solid var(--adm-border, #e2e8f0);
}

.adm-perm-row {
  cursor: pointer;
}

.adm-perm-row.active {
  background: rgba(37, 99, 235, 0.08);
}

.adm-perm-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(240px, 1fr));
  gap: 10px;
  padding: 16px;
}

.adm-perm-code {
  margin-left: 8px;
  font-size: 12px;
  opacity: 0.6;
}

@media (max-width: 900px) {
  .adm-perm-layout {
    grid-template-columns: 1fr;
  }
}
</style>
