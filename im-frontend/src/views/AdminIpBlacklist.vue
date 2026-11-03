<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>IP 黑名单</h2>
        <span class="adm-page-hint">列入黑名单的 IP 将被拒绝访问</span>
      </div>

      <div class="adm-toolbar end">
        <button class="adm-btn adm-btn-primary" @click="openCreate">
          <i class="fas fa-plus"></i> 新增黑名单
        </button>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-table-wrap" :class="{ loading: loading }">
          <table class="adm-table">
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
                <td class="adm-mono">{{ item.ip }}</td>
                <td>{{ item.remark || '—' }}</td>
                <td>{{ formatTime(item.createdAt) }}</td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm adm-btn-danger" @click="remove(item)">删除</button>
                  </div>
                </td>
              </tr>
              <tr v-if="!loading && list.length === 0">
                <td colspan="5" class="adm-empty">暂无黑名单 IP</td>
              </tr>
            </tbody>
          </table>
        </div>

        <div class="adm-pager" v-if="totalPages > 1">
          <button class="adm-btn adm-btn-sm" :disabled="page <= 0" @click="loadPage(page - 1)">上一页</button>
          <span class="adm-pager-info">第 {{ page + 1 }} / {{ totalPages }} 页</span>
          <button class="adm-btn adm-btn-sm" :disabled="page >= totalPages - 1" @click="loadPage(page + 1)">下一页</button>
        </div>
      </div>
    </div>

    <!-- 新增弹窗 -->
    <div class="adm-modal-overlay" :class="{ show: showModal }" @click.self="showModal = false">
      <div class="adm-modal sm">
        <div class="adm-modal-head">
          <h3>新增黑名单 IP</h3>
          <button class="adm-modal-close" @click="showModal = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="adm-form-group">
            <label>IP 地址 <span class="adm-required">*</span></label>
            <input class="adm-input" v-model="form.ip" placeholder="如 1.2.3.4" @keyup.enter="save" />
          </div>
          <div class="adm-form-group">
            <label>备注</label>
            <input class="adm-input" v-model="form.remark" placeholder="拉黑原因（可选）" @keyup.enter="save" />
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
    const res = await api.get(`/admin/ip-blacklist?page=${p}&size=${size}`)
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
    const res = await api.post('/admin/ip-blacklist', { ip, remark: (form.value.remark || '').trim() || null })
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
    const res = await api.post(`/admin/ip-blacklist/delete/${encodeURIComponent(item.ip)}`)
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
