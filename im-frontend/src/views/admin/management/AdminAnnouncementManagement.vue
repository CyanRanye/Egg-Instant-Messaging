<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>公告管理</h2>
        <span class="adm-page-hint">发布平台公告，用户端「广场 - 公告」中按发布时间倒序展示</span>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-card-head">
          <h3 class="adm-card-title"><i class="fas fa-bullhorn"></i> 公告列表</h3>
        </div>

        <div class="adm-toolbar">
          <div class="adm-search">
            <i class="fas fa-magnifying-glass"></i>
            <input
              class="adm-input"
              type="text"
              v-model="keyword"
              placeholder="搜索公告名称 / 标签 / 内容..."
              @input="handleSearch"
            >
          </div>
          <input
            class="adm-input ann-tag-filter"
            type="text"
            v-model="tagFilter"
            maxlength="64"
            placeholder="按标签筛选"
            @input="handleSearch"
          >
          <button class="adm-btn adm-btn-primary" @click="openCreate">
            <i class="fas fa-plus"></i> 发布公告
          </button>
        </div>

        <div class="adm-table-wrap" :class="{ loading: loading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>ID</th>
                <th>公告标签</th>
                <th>公告名称</th>
                <th>内容摘要</th>
                <th>发布时间</th>
                <th>发布人</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-for="item in list" :key="item.id">
                <td>{{ item.id }}</td>
                <td><span class="adm-tag adm-tag-blue">{{ item.tag }}</span></td>
                <td class="ann-title">{{ item.title }}</td>
                <td>
                  <div class="ann-excerpt">{{ excerpt(item.content) }}</div>
                  <div v-if="item.updatedAt" class="ann-updated">已于 {{ formatTime(item.updatedAt) }} 修改</div>
                </td>
                <td>{{ formatTime(item.publishTime) }}</td>
                <td>{{ item.publisher }}</td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm" @click="openEdit(item)">
                      <i class="fas fa-pen"></i> 编辑
                    </button>
                    <button class="adm-btn adm-btn-sm adm-btn-danger" @click="prepareDelete(item)">
                      <i class="fas fa-trash"></i> 删除
                    </button>
                  </div>
                </td>
              </tr>
              <tr v-if="!loading && list.length === 0">
                <td colspan="7" class="adm-empty">暂无公告</td>
              </tr>
            </tbody>
          </table>
        </div>

        <div class="adm-pager">
          <button class="adm-btn adm-btn-sm" :disabled="page <= 0 || loading" @click="loadPage(page - 1)">上一页</button>
          <span class="adm-pager-info">第 {{ total === 0 ? 0 : page + 1 }} / {{ totalPages }} 页（共 {{ total }} 条）</span>
          <button class="adm-btn adm-btn-sm" :disabled="page + 1 >= totalPages || loading" @click="loadPage(page + 1)">下一页</button>
        </div>
      </div>
    </div>

    <!-- 新增 / 编辑 -->
    <div class="adm-modal-overlay" :class="{ show: showEditor }" @click.self="closeEditor">
      <div class="adm-modal ann-editor" style="max-width: 600px">
        <div class="adm-modal-head">
          <h3>{{ editing ? '编辑公告' : '发布公告' }}</h3>
          <button class="adm-modal-close" @click="closeEditor">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="adm-grid-2">
            <div class="adm-form-group">
              <label>公告标签 <span class="adm-required">*</span></label>
              <input class="adm-input" v-model="form.tag" maxlength="64" placeholder="如：系统 / 活动 / 更新">
            </div>
            <div class="adm-form-group">
              <label>公告名称 <span class="adm-required">*</span></label>
              <input class="adm-input" v-model="form.title" maxlength="200" placeholder="请输入公告名称">
            </div>
          </div>
          <div class="adm-form-group">
            <label>公告内容 <span class="adm-required">*</span></label>
            <textarea
              class="adm-input ann-content"
              v-model="form.content"
              maxlength="20000"
              rows="10"
              placeholder="请输入公告正文"
            ></textarea>
            <div class="ann-count">{{ (form.content || '').length }} / 20000</div>
          </div>
          <div v-if="formError" class="ann-error">{{ formError }}</div>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" @click="closeEditor">取消</button>
          <button class="adm-btn adm-btn-primary" :disabled="saving" @click="save">
            {{ saving ? '保存中...' : '保存' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 删除确认 -->
    <div class="adm-modal-overlay" :class="{ show: showDelete }" @click.self="showDelete = false">
      <div class="adm-modal sm">
        <div class="adm-modal-head">
          <h3>删除公告</h3>
          <button class="adm-modal-close" @click="showDelete = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <p class="adm-modal-message">确定删除公告「{{ pendingDelete.title }}」吗？删除后用户端将不再展示，操作不可撤销。</p>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" :disabled="deleting" @click="showDelete = false">取消</button>
          <button class="adm-btn adm-btn-danger" :disabled="deleting" @click="confirmDelete">
            {{ deleting ? '删除中...' : '确认删除' }}
          </button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { onUnmounted, ref } from 'vue'
import { api } from '@/js/common/api-client.js'

const PAGE_SIZE = 10
const list = ref([])
const keyword = ref('')
const tagFilter = ref('')
const page = ref(0)
const total = ref(0)
const totalPages = ref(0)
const loading = ref(false)
let searchTimer = null

const showEditor = ref(false)
const editing = ref(false)
const saving = ref(false)
const formError = ref('')
const form = ref({ tag: '', title: '', content: '' })

const showDelete = ref(false)
const pendingDelete = ref({})
const deleting = ref(false)

function showToast(message, isError = false) {
  window.parent.postMessage({ type: 'showToast', message, isError }, '*')
}

async function readMessage(res, fallback) {
  try {
    return (await res.text()) || fallback
  } catch (e) {
    return fallback
  }
}

function formatTime(value) {
  if (!value) return '—'
  const d = new Date(value)
  if (Number.isNaN(d.getTime())) return value
  return d.toLocaleString('zh-CN', { hour12: false })
}

function excerpt(content) {
  if (!content) return ''
  return content.length > 60 ? content.slice(0, 60) + '…' : content
}

async function loadPage(p) {
  loading.value = true
  try {
    const params = new URLSearchParams({
      page: String(p),
      size: String(PAGE_SIZE)
    })
    if (keyword.value.trim()) params.set('keyword', keyword.value.trim())
    if (tagFilter.value.trim()) params.set('tag', tagFilter.value.trim())

    const res = await api.get(`/admin/announcements/page?${params}`)
    if (!res.ok) {
      showToast(await readMessage(res, '公告加载失败'), true)
      return
    }
    const data = await res.json()
    list.value = (data && data.records) || []
    total.value = (data && data.total) || 0
    totalPages.value = (data && data.totalPages) || 0
    page.value = p
  } catch (e) {
    console.error('加载公告列表失败:', e)
    showToast('公告加载失败', true)
  } finally {
    loading.value = false
  }
}

function handleSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => loadPage(0), 320)
}

function openCreate() {
  editing.value = false
  formError.value = ''
  form.value = { tag: '', title: '', content: '' }
  showEditor.value = true
}

function openEdit(item) {
  editing.value = true
  formError.value = ''
  form.value = { id: item.id, tag: item.tag || '', title: item.title || '', content: item.content || '' }
  showEditor.value = true
}

function closeEditor() {
  showEditor.value = false
  formError.value = ''
}

async function save() {
  const payload = {
    tag: (form.value.tag || '').trim(),
    title: (form.value.title || '').trim(),
    content: (form.value.content || '').trim()
  }
  if (!payload.tag || !payload.title || !payload.content) {
    formError.value = '公告标签、公告名称、公告内容均为必填项'
    return
  }

  saving.value = true
  formError.value = ''
  try {
    let res
    if (editing.value) {
      const item = list.value.find(entry => entry.id === form.value.id)
      res = await api.post('/admin/announcements/update', { id: item && item.id, ...payload })
    } else {
      res = await api.post('/admin/announcements/create', payload)
    }
    if (res.ok) {
      showToast(editing.value ? '公告已更新' : '公告已发布')
      closeEditor()
      await loadPage(page.value)
    } else {
      formError.value = await readMessage(res, '保存失败')
    }
  } catch (e) {
    console.error('保存公告失败:', e)
    formError.value = '保存失败'
  } finally {
    saving.value = false
  }
}

function prepareDelete(item) {
  pendingDelete.value = item
  showDelete.value = true
}

async function confirmDelete() {
  if (!pendingDelete.value || !pendingDelete.value.id) return
  deleting.value = true
  try {
    const res = await api.post(`/admin/announcements/delete/${pendingDelete.value.id}`)
    if (res.ok) {
      showToast('公告已删除')
      showDelete.value = false
      await loadPage(page.value)
    } else {
      showToast(await readMessage(res, '删除失败'), true)
    }
  } catch (e) {
    console.error('删除公告失败:', e)
    showToast('删除失败', true)
  } finally {
    deleting.value = false
  }
}

loadPage(0)

onUnmounted(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<style scoped>
.ann-tag-filter {
  width: 160px;
}

.ann-title {
  font-weight: 600;
  white-space: nowrap;
}

.ann-excerpt {
  max-width: 260px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ann-updated {
  margin-top: 3px;
  font-size: 11px;
  color: var(--adm-text-3);
}

.ann-content {
  min-height: 180px;
  resize: vertical;
  line-height: 1.6;
}

.ann-count {
  margin-top: 4px;
  text-align: right;
  font-size: 11px;
  color: var(--adm-text-3);
}

.ann-error {
  margin-top: 10px;
  padding: 8px 10px;
  border-radius: 8px;
  background: #fff1f1;
  color: var(--adm-danger);
  font-size: 12.5px;
}
</style>
