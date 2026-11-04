<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>菜单管理</h2>
        <span class="adm-page-hint">菜单标识对应前端组件，权限标识用于接口鉴权</span>
      </div>

      <div class="adm-toolbar end">
        <button class="adm-btn adm-btn-primary" @click="openCreate">
          <i class="fas fa-plus"></i> 新增菜单
        </button>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-table-wrap" :class="{ loading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>排序</th>
                <th>菜单标识</th>
                <th>菜单名</th>
                <th>权限标识</th>
                <th>图标</th>
                <th>状态</th>
                <th>仅超管</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="menu in list" :key="menu.id">
                <td>{{ menu.sort }}</td>
                <td class="adm-mono">{{ menu.menuCode }}</td>
                <td>{{ menu.menuName }}</td>
                <td class="adm-mono">{{ menu.permCode }}</td>
                <td class="adm-mono"><i :class="menu.icon"></i></td>
                <td>{{ menu.status === 1 ? '启用' : '停用' }}</td>
                <td>{{ menu.superOnly ? '是' : '否' }}</td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm" @click="openEdit(menu)">编辑</button>
                    <button class="adm-btn adm-btn-sm" @click="toggleMenuStatus(menu)">
                      {{ menu.status === 1 ? '停用' : '启用' }}
                    </button>
                    <button class="adm-btn adm-btn-sm adm-btn-danger" @click="remove(menu)">删除</button>
                  </div>
                </td>
              </tr>
              <tr v-if="!loading && list.length === 0">
                <td colspan="8" class="adm-empty">暂无菜单</td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>

    <div class="adm-modal-overlay" :class="{ show: showModal }" @click.self="showModal = false">
      <div class="adm-modal">
        <div class="adm-modal-head">
          <h3>{{ editingId ? '编辑菜单' : '新增菜单' }}</h3>
          <button class="adm-modal-close" @click="showModal = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="adm-form-group">
            <label>菜单标识 <span class="adm-required">*</span></label>
            <input class="adm-input" v-model="form.menuCode" placeholder="对应前端 navItems.key，如 ai-models" />
          </div>
          <div class="adm-form-group">
            <label>菜单名 <span class="adm-required">*</span></label>
            <input class="adm-input" v-model="form.menuName" placeholder="侧边栏显示名称" />
          </div>
          <div class="adm-form-group">
            <label>权限标识 <span class="adm-required">*</span></label>
            <input class="adm-input" v-model="form.permCode" placeholder="如 admin:ai-model" />
          </div>
          <div class="adm-form-group">
            <label>图标</label>
            <input class="adm-input" v-model="form.icon" placeholder="FontAwesome 类名，如 fas fa-users" />
          </div>
          <div class="adm-form-group">
            <label>排序</label>
            <input class="adm-input" type="number" v-model.number="form.sort" />
          </div>
          <div class="adm-form-group">
            <label>状态</label>
            <label class="adm-check">
              <input type="checkbox" :checked="form.status === 1" @change="toggleStatus" />
              启用（停用后不在侧边栏显示）
            </label>
            <label class="adm-check"><input type="checkbox" v-model="form.superOnly" /> 仅超管可见（不参与授权）</label>
          </div>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" @click="showModal = false">取消</button>
          <button class="adm-btn adm-btn-primary" :disabled="saving" @click="save">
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
const showModal = ref(false)
const editingId = ref(null)
const toast = ref('')
const form = ref(emptyForm())

function emptyForm() {
  return {
    menuCode: '',
    menuName: '',
    permCode: '',
    icon: '',
    sort: 0,
    status: 1,
    superOnly: false
  }
}

function showToast(message) {
  toast.value = message
  setTimeout(() => (toast.value = ''), 2000)
}

function toggleStatus(event) {
  form.value.status = event.target.checked ? 1 : 0
}

async function loadMenus() {
  loading.value = true
  try {
    const response = await api.get('/admin/menus')
    if (!response.ok) throw new Error('加载菜单失败')
    list.value = await response.json()
  } catch (error) {
    showToast(error.message)
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  form.value = emptyForm()
  showModal.value = true
}

function openEdit(menu) {
  editingId.value = menu.id
  form.value = {
    menuCode: menu.menuCode,
    menuName: menu.menuName,
    permCode: menu.permCode,
    icon: menu.icon || '',
    sort: menu.sort || 0,
    status: menu.status === 1 ? 1 : 0,
    superOnly: !!menu.superOnly
  }
  showModal.value = true
}

/**
 * 启用状态决定菜单是否出现在侧边栏
 */
async function toggleMenuStatus(menu) {
  const next = menu.status === 1 ? 0 : 1
  if (!confirm(next === 1 ? `确定启用「${menu.menuName}」？` : `确定停用「${menu.menuName}」？停用后侧边栏不再显示。`)) {
    return
  }
  try {
    const response = await api.post(`/admin/menus/${menu.id}`, { ...menu, status: next })
    if (!response.ok) throw new Error(await response.text())
    showToast(next === 1 ? '已启用' : '已停用')
    await loadMenus()
  } catch (error) {
    showToast(error.message || '操作失败')
  }
}

async function save() {
  if (!form.value.menuCode.trim() || !form.value.menuName.trim() || !form.value.permCode.trim()) {
    showToast('菜单标识、菜单名、权限标识不能为空')
    return
  }
  saving.value = true
  try {
    const url = editingId.value ? `/admin/menus/${editingId.value}` : '/admin/menus'
    const response = await api.post(url, form.value)
    if (!response.ok) throw new Error(await response.text())
    showModal.value = false
    showToast('保存成功')
    await loadMenus()
  } catch (error) {
    showToast(error.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function remove(menu) {
  if (!confirm(`确定删除菜单「${menu.menuName}」？`)) return
  try {
    const response = await api.post(`/admin/menus/delete/${menu.id}`)
    if (!response.ok) throw new Error(await response.text())
    showToast('已删除')
    await loadMenus()
  } catch (error) {
    showToast(error.message || '删除失败')
  }
}

onMounted(loadMenus)
</script>
