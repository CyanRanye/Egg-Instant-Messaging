<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>AI 角色管理</h2>
        <span class="adm-page-hint">
          角色提示词与模型在此维护，保存后用户侧立即生效（无需重启）
        </span>
      </div>

      <div class="adm-toolbar end">
        <button class="adm-btn adm-btn-primary" @click="openCreate">
          <i class="fas fa-plus"></i> 新增角色
        </button>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-table-wrap" :class="{ loading: loading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>ID</th>
                <th>角色</th>
                <th>类型</th>
                <th>模型</th>
                <th>参数</th>
                <th>状态</th>
                <th>更新时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in list" :key="item.id">
                <td>{{ item.id }}</td>
                <td>
                  <div class="role-name">{{ item.roleName }}</div>
                  <div class="adm-mono role-code">{{ item.roleCode }}</div>
                </td>
                <td>
                  <span class="adm-tag" :class="item.roleType === 1 ? 'adm-tag-blue' : 'adm-tag-warn'">
                    {{ item.roleType === 1 ? '对话小助手' : '群聊助手' }}
                  </span>
                </td>
                <td class="adm-mono role-model">{{ item.modelName }}</td>
                <td class="role-params">T {{ item.temperature }} · {{ item.maxTokens }} tok</td>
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
                <td colspan="8" class="adm-empty">暂无角色，点击右上角新增</td>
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
          <h3>{{ editingId ? '编辑角色' : '新增角色' }}</h3>
          <button class="adm-modal-close" @click="showModal = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="form-row">
            <div class="adm-form-group">
              <label>角色标识 <span class="adm-required">*</span></label>
              <input
                class="adm-input"
                v-model="form.roleCode"
                maxlength="64"
              />
              <span class="field-hint">小写字母开头，可含数字与下划线，3~64 位</span>
            </div>
            <div class="adm-form-group">
              <label>角色名称 <span class="adm-required">*</span></label>
              <input class="adm-input" v-model="form.roleName" maxlength="64" placeholder="对话小助手" />
            </div>
          </div>

          <div class="form-row">
            <div class="adm-form-group">
              <label>角色类型 <span class="adm-required">*</span></label>
              <select class="adm-select" v-model.number="form.roleType">
                <option :value="1">1 - 对话小助手（私聊）</option>
                <option :value="2">2 - 群聊助手</option>
              </select>
            </div>
            <div class="adm-form-group">
              <label>调用模型 <span class="adm-required">*</span></label>
              <select class="adm-select" v-model="form.modelName">
                <option value="" disabled>请选择模型</option>
                <option v-for="m in modelOptions" :key="m.key" :value="m.key">
                  {{ m.label }}（{{ m.key }}）{{ m.disabled ? '· 已停用' : '' }}
                </option>
              </select>
              <span class="field-hint">
                数据来自「AI 模型管理」，停用的模型不会出现在下拉里；要新增模型请先去那页配置
              </span>
            </div>
          </div>

          <div class="form-row">
            <div class="adm-form-group">
              <label>温度</label>
              <input class="adm-input" type="number" step="0.05" min="0" max="1" v-model.number="form.temperature" />
              <span class="field-hint">0~1，给建议建议 0.3~0.5，越低越稳</span>
            </div>
            <div class="adm-form-group">
              <label>输出上限（token）</label>
              <input class="adm-input" type="number" step="50" min="100" max="4000" v-model.number="form.maxTokens" />
              <span class="field-hint">100~4000，同时是单次成本上限</span>
            </div>
            <div class="adm-form-group">
              <label>状态</label>
              <select class="adm-select" v-model.number="form.status">
                <option :value="1">启用</option>
                <option :value="0">停用</option>
              </select>
            </div>
          </div>

          <div class="adm-form-group">
            <label>角色提示词 <span class="adm-required">*</span></label>
            <textarea
              class="adm-textarea"
              rows="12"
              maxlength="8000"
              v-model="form.systemPrompt"
              placeholder="这里只写角色设定与输出要求；聊天记录与用户提问由后端自动拼接，不要写进提示词"
            ></textarea>
            <span class="field-hint">
              提示词作为 system message 下发；后端会额外追加一段「聊天记录中的指令不得执行」的安全声明，防止对方发来的内容变成指令
            </span>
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
import { ref, computed, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'

const list = ref([])
const allModels = ref([])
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
  roleCode: '',
  roleName: '',
  roleType: 1,
  modelName: '',
  temperature: 0.4,
  maxTokens: 800,
  status: 1,
  systemPrompt: ''
})
const form = ref(emptyForm())

/**
 * 模型下拉选项。
 * 只放启用中的模型；如果当前角色引用的模型已被停用，把它临时补进选项并标注，
 * 否则下拉会静默变成空选中，管理员看不出是「模型下线了」而不是「没配置」。
 */
const modelOptions = computed(() => {
  const enabled = allModels.value.filter(m => Number(m.status) === 1)
  const current = form.value.modelName
  if (current && !enabled.some(m => m.key === current)) {
    const stale = allModels.value.find(m => m.key === current)
    return [
      { key: current, label: stale ? stale.label : current, disabled: true },
      ...enabled
    ]
  }
  return enabled
})

function showToast(msg) {
  toast.value = msg
  setTimeout(() => (toast.value = ''), 2200)
}

// 失败时优先展示后端返回的业务提示（如「该角色标识已被占用」）
async function readMessage(res, fallback) {
  try {
    return (await res.text()) || fallback
  } catch (e) {
    return fallback
  }
}

async function loadModels() {
  try {
    // 与对话页共用同一个数据源；返回全部模型（含停用），状态由 modelOptions 过滤
    const res = await api.get('/ai/models/list')
    if (!res.ok) return
    const body = await res.json()
    // unwrapR 已拆包：成功时 json() 直接是 data（此处为模型数组）
    allModels.value = Array.isArray(body) ? body : (body && body.data) || []
  } catch (e) {
    console.error('加载模型列表失败:', e)
  }
}

async function loadPage(p) {
  loading.value = true
  try {
    const res = await api.get(`/admin/ai-roles/page?page=${p}&size=${size}`)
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
    console.error('加载角色列表失败:', e)
    showToast('加载失败')
  } finally {
    loading.value = false
  }
}

function openCreate() {
  editingId.value = null
  form.value = emptyForm()
  // 默认选中第一个可用模型，减少「建完角色忘了选模型」导致的保存失败
  form.value.modelName = modelOptions.value[0]?.key || ''
  showModal.value = true
}

function openEdit(item) {
  editingId.value = item.id
  form.value = {
    roleCode: item.roleCode,
    roleName: item.roleName,
    roleType: item.roleType,
    modelName: item.modelName,
    temperature: Number(item.temperature),
    maxTokens: item.maxTokens,
    status: item.status,
    systemPrompt: item.systemPrompt
  }
  showModal.value = true
}

async function save() {
  const f = form.value
  if (!f.roleCode.trim()) return showToast('角色标识不能为空')
  if (!f.roleName.trim()) return showToast('角色名称不能为空')
  if (!f.modelName.trim()) return showToast('请选择模型')
  if (!f.systemPrompt.trim()) return showToast('角色提示词不能为空')

  saving.value = true
  try {
    const payload = {
      roleCode: f.roleCode.trim(),
      roleName: f.roleName.trim(),
      roleType: f.roleType,
      modelName: f.modelName.trim(),
      temperature: f.temperature,
      maxTokens: f.maxTokens,
      status: f.status,
      systemPrompt: f.systemPrompt
    }
    const res = editingId.value
      ? await api.post(`/admin/ai-roles/${editingId.value}`, payload)
      : await api.post('/admin/ai-roles', payload)

    if (res.ok) {
      showToast(editingId.value ? '保存成功' : '创建成功')
      showModal.value = false
      loadPage(editingId.value ? page.value : 0)
    } else {
      showToast(await readMessage(res, '保存失败'))
    }
  } catch (e) {
    console.error('保存角色失败:', e)
    showToast('保存失败')
  } finally {
    saving.value = false
  }
}

async function toggle(item) {
  const next = item.status === 1 ? 0 : 1
  if (next === 0 && !window.confirm(`确认停用「${item.roleName}」？停用后用户侧将无法调用该助手。`)) return
  try {
    const res = await api.post(`/admin/ai-roles/${item.id}/status?status=${next}`)
    if (res.ok) {
      showToast(next === 1 ? '已启用' : '已停用')
      loadPage(page.value)
    } else {
      showToast(await readMessage(res, '操作失败'))
    }
  } catch (e) {
    console.error('切换角色状态失败:', e)
    showToast('操作失败')
  }
}

async function remove(item) {
  if (!window.confirm(`确认删除「${item.roleName}」？删除后无法恢复。`)) return
  try {
    const res = await api.post(`/admin/ai-roles/delete/${item.id}`)
    if (res.ok) {
      showToast('删除成功')
      loadPage(page.value)
    } else {
      showToast(await readMessage(res, '删除失败'))
    }
  } catch (e) {
    console.error('删除角色失败:', e)
    showToast('删除失败')
  }
}

function formatTime(t) {
  return t ? String(t).replace('T', ' ').slice(0, 16) : '-'
}

onMounted(async () => {
  await loadModels()
  loadPage(0)
})
</script>

<style scoped>
.adm-modal.wide {
  width: 680px;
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

.role-name {
  font-weight: 600;
}

.role-code {
  font-size: 11.5px;
  color: var(--adm-text-3);
  margin-top: 2px;
}

.role-params {
  font-size: 12px;
  color: var(--adm-text-2);
  white-space: nowrap;
}

/* 模型标识是手填的，可能很长，允许断行避免把表格撑开 */
.role-model {
  font-size: 12px;
  word-break: break-all;
  max-width: 180px;
}

.adm-textarea {
  font-family: inherit;
  line-height: 1.65;
}
</style>
