<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>敏感词管理</h2>
        <span class="adm-page-hint">词表变更后所有业务节点实时重建生效</span>
      </div>

      <div class="adm-toolbar end">
        <button class="adm-btn adm-btn-primary" @click="openCreate">
          <i class="fas fa-plus"></i> 新增敏感词
        </button>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-table-wrap" :class="{ loading: loading }">
          <table class="adm-table">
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
                <td class="adm-mono">{{ item.word }}</td>
                <td>
                  <span class="adm-tag" :class="item.enabled ? 'adm-tag-blue' : 'adm-tag-gray'">
                    {{ item.enabled ? '启用' : '停用' }}
                  </span>
                </td>
                <td>{{ item.remark || '—' }}</td>
                <td>{{ formatTime(item.updatedAt) }}</td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm" @click="toggle(item)">
                      {{ item.enabled ? '停用' : '启用' }}
                    </button>
                    <button class="adm-btn adm-btn-sm adm-btn-danger" @click="remove(item)">删除</button>
                  </div>
                </td>
              </tr>
              <tr v-if="!loading && list.length === 0">
                <td colspan="6" class="adm-empty">暂无敏感词</td>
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

    <!-- 新增弹窗 -->
    <div class="adm-modal-overlay" :class="{ show: showModal }" @click.self="showModal = false">
      <div class="adm-modal sm">
        <div class="adm-modal-head">
          <h3>新增敏感词</h3>
          <button class="adm-modal-close" @click="showModal = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="adm-form-group">
            <label>敏感词 <span class="adm-required">*</span></label>
            <input class="adm-input" v-model="form.word" maxlength="64" placeholder="如 赌博" @keyup.enter="save" />
          </div>
          <div class="adm-form-group">
            <label>备注</label>
            <input class="adm-input" v-model="form.remark" maxlength="255" placeholder="分类 / 来源（可选）" @keyup.enter="save" />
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
    const res = await api.get(`/admin/sensitive-words/page?page=${p}&size=${size}`)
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
    const res = await api.post('/admin/sensitive-words', {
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
    const res = await api.post(`/admin/sensitive-words/${item.id}/enabled?enabled=${next}`)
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
    const res = await api.post(`/admin/sensitive-words/delete/${item.id}`)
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
