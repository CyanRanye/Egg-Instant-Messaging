<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>AI 模型管理</h2>
        <span class="adm-page-hint">
          新增模型只需填入方舟接入点，保存后用户侧刷新即可选到
        </span>
      </div>

      <div class="adm-toolbar end">
        <button class="adm-btn adm-btn-primary" @click="openCreate">
          <i class="fas fa-plus"></i> 新增模型
        </button>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-table-wrap" :class="{ loading: loading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>ID</th>
                <th>模型</th>
                <th>接入点</th>
                <th>排序</th>
                <th>状态</th>
                <th>更新时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in list" :key="item.id">
                <td>{{ item.id }}</td>
                <td>
                  <div class="model-name">{{ item.displayName }}</div>
                  <div class="adm-mono model-key">{{ item.modelKey }}</div>
                </td>
                <td class="adm-mono model-endpoint">{{ item.endpointId }}</td>
                <td>{{ item.sortOrder }}</td>
                <td>
                  <span class="adm-tag" :class="item.status === 1 ? 'adm-tag-ok' : 'adm-tag-gray'">
                    {{ item.status === 1 ? '启用' : '停用' }}
                  </span>
                </td>
                <td>{{ formatTime(item.updatedAt) }}</td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm" @click="openEdit(item)">编辑</button>
                    <button class="adm-btn adm-btn-sm" @click="toggle(item)">
                      {{ item.status === 1 ? '停用' : '启用' }}
                    </button>
                    <button class="adm-btn adm-btn-sm adm-btn-danger" @click="remove(item)">删除</button>
                  </div>
                </td>
              </tr>
              <tr v-if="!loading && list.length === 0">
                <td colspan="7" class="adm-empty">暂无模型，点击右上角新增</td>
              </tr>
            </tbody>
          </table>
        </div>

        <div class="adm-pager" v-if="totalPages > 1">
          <button class="adm-btn adm-btn-sm" :disabled="page <= 0" @click="loadPage(page - 1)">上一页</button>
          <span class="adm-pager-info">第 {{ page + 1 }} / {{ totalPages }} 页（共 {{ total }} 条）</span>
          <button class="adm-btn adm-btn-sm" :disabled="page >= totalPages - 1" @click="loadPage(page + 1)">下一页</button>
        </div>
      </div>
    </div>

    <!-- 新增 / 编辑 -->
    <div class="adm-modal-overlay" :class="{ show: showModal }" @click.self="showModal = false">
      <div class="adm-modal wide">
        <div class="adm-modal-head">
          <h3>{{ editingId ? '编辑模型' : '新增模型' }}</h3>
          <button class="adm-modal-close" @click="showModal = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="form-row">
            <div class="adm-form-group">
              <label>模型标识 <span class="adm-required">*</span></label>
              <input
                class="adm-input adm-mono"
                v-model="form.modelKey"
                maxlength="64"
                autocomplete="off"
              />
              <span class="field-hint">
                小写字母开头，可含数字 / 连字符 / 点。这是前端与角色配置引用的名字，改名前请先确认没有角色在用
              </span>
            </div>
            <div class="adm-form-group">
              <label>展示名 <span class="adm-required">*</span></label>
              <input class="adm-input" v-model="form.displayName" maxlength="64" placeholder="DeepSeek V4.1 Flash" />
            </div>
          </div>

          <div class="adm-form-group">
            <label>接入点 ID <span class="adm-required">*</span></label>
            <input
              class="adm-input adm-mono"
              v-model="form.endpointId"
              maxlength="128"
              autocomplete="off"
            />
            <span class="field-hint">
              火山方舟控制台「在线推理 → 接入点」里的 ID。真正随请求发给方舟的是它，换接入点只改这里
            </span>
          </div>

          <div class="form-row">
            <div class="adm-form-group">
              <label>排序</label>
              <input class="adm-input" type="number" min="0" max="99999" step="10" v-model.number="form.sortOrder" />
              <span class="field-hint">数字越小越靠前，用户侧按此顺序排列</span>
            </div>
            <div class="adm-form-group">
              <label>状态</label>
              <select class="adm-select" v-model.number="form.status">
                <option :value="1">启用</option>
                <option :value="0">停用</option>
              </select>
            </div>
          </div>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" @click="showModal = false">取消</button>
          <button class="adm-btn adm-btn-primary" @click="save" :disabled="saving">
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
const page = ref(0)
const total = ref(0)
const totalPages = ref(0)
const loading = ref(true)
const saving = ref(false)
const showModal = ref(false)
const editingId = ref(null)
const toast = ref('')
const size = 10

const emptyForm = () => ({
  modelKey: '',
  displayName: '',
  endpointId: '',
  sortOrder: 100,
  status: 1
})
const form = ref(emptyForm())

function showToast(msg) {
  toast.value = msg
  setTimeout(() => (toast.value = ''), 2600)
}

// 失败时优先展示后端返回的业务提示（如「该模型正被 2 个角色引用」）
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
    const res = await api.get(`/admin/ai-models/page?page=${p}&size=${size}`)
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
    console.error('加载模型列表失败:', e)
    showToast('加载失败')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  form.value = emptyForm()
  showModal.value = true
}

function openEdit(item) {
  editingId.value = item.id
  form.value = {
    modelKey: item.modelKey,
    displayName: item.displayName,
    endpointId: item.endpointId,
    sortOrder: item.sortOrder,
    status: item.status
  }
  showModal.value = true
}

async function save() {
  const f = form.value
  if (!f.modelKey.trim()) return showToast('模型标识不能为空')
  if (!f.displayName.trim()) return showToast('展示名不能为空')
  if (!f.endpointId.trim()) return showToast('接入点 ID 不能为空')

  saving.value = true
  try {
    const payload = {
      modelKey: f.modelKey.trim(),
      displayName: f.displayName.trim(),
      endpointId: f.endpointId.trim(),
      sortOrder: f.sortOrder,
      status: f.status
    }
    const res = editingId.value
      ? await api.post(`/admin/ai-models/${editingId.value}`, payload)
      : await api.post('/admin/ai-models', payload)

    if (res.ok) {
      // 后端在「改名但仍有角色引用」时会把提醒放在 message 里，这里统一展示返回文案
      const tip = await res.text()
      showToast(tip || (editingId.value ? '保存成功' : '创建成功'))
      showModal.value = false
      loadPage(editingId.value ? page.value : 0)
    } else {
      showToast(await readMessage(res, '保存失败'))
    }
  } catch (e) {
    console.error('保存模型失败:', e)
    showToast('保存失败')
  } finally {
    saving.value = false
  }
}

async function toggle(item) {
  const next = item.status === 1 ? 0 : 1
  if (next === 0 && !window.confirm(`确认停用「${item.displayName}」？停用后用户侧将选不到该模型。`)) return
  try {
    const res = await api.post(`/admin/ai-models/${item.id}/status?status=${next}`)
    if (res.ok) {
      showToast((await res.text()) || (next === 1 ? '已启用' : '已停用'))
      loadPage(page.value)
    } else {
      showToast(await readMessage(res, '操作失败'))
    }
  } catch (e) {
    console.error('切换模型状态失败:', e)
    showToast('操作失败')
  }
}

async function remove(item) {
  if (!window.confirm(`确认删除「${item.displayName}」？被角色引用的模型无法删除。`)) return
  try {
    const res = await api.post(`/admin/ai-models/delete/${item.id}`)
    if (res.ok) {
      showToast('删除成功')
      loadPage(page.value)
    } else {
      showToast(await readMessage(res, '删除失败'))
    }
  } catch (e) {
    console.error('删除模型失败:', e)
    showToast('删除失败')
  }
}

function formatTime(t) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : '-'
}

onMounted(() => loadPage(0))
</script>

<style scoped>
.adm-modal.wide {
  width: 640px;
}

.form-row {
  display: flex;
  gap: 14px;
}

.form-row > .adm-form-group {
  flex: 1;
  min-width: 0;
}

.field-hint {
  display: block;
  margin-top: 4px;
  font-size: 11.5px;
  color: var(--adm-text-3);
  line-height: 1.5;
}

.model-name {
  font-weight: 600;
}

.model-key {
  font-size: 11.5px;
  color: var(--adm-text-3);
  margin-top: 2px;
}

/* 接入点形如 ep-xxxxxxxxxxxx-xxxxx，允许断行避免撑开表格 */
.model-endpoint {
  font-size: 12px;
  max-width: 220px;
  word-break: break-all;
  color: var(--adm-text-2);
}
</style>
