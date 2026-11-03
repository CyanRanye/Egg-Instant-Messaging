<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>意见反馈管理</h2>
        <span class="adm-page-hint">处理并回复用户提交的意见反馈</span>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-card-head">
          <h3 class="adm-card-title"><i class="fas fa-comments"></i> 反馈列表</h3>
        </div>

        <div class="adm-toolbar">
          <div class="adm-search">
            <i class="fas fa-magnifying-glass"></i>
            <input
              class="adm-input"
              type="text"
              v-model="searchQuery"
              placeholder="搜索反馈用户..."
              @input="handleSearch"
            >
          </div>
          <div class="adm-seg">
            <button
              v-for="opt in statusOptions"
              :key="opt.value"
              :class="{ active: currentFilter === opt.value }"
              @click="currentFilter = opt.value"
            >{{ opt.label }}</button>
          </div>
        </div>

        <div class="adm-table-wrap" :class="{ loading: tableLoading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>反馈 ID</th>
                <th>反馈用户</th>
                <th>提交时间</th>
                <th>状态</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-if="displayFeedbacks.length === 0">
                <td colspan="5" class="adm-empty">没有找到匹配的反馈</td>
              </tr>
              <tr v-for="feedback in displayFeedbacks" :key="feedback.id">
                <td>{{ feedback.id }}</td>
                <td>
                  <div class="adm-user-name">{{ feedback.nickname || feedback.username }}</div>
                  <div class="adm-user-account">账户号：{{ feedback.username }}</div>
                </td>
                <td>{{ formatDateTime(feedback.feedbackTime) }}</td>
                <td>
                  <span class="adm-tag" :class="statusClass(feedback.isAccepted)">
                    {{ statusLabel(feedback.isAccepted) }}
                  </span>
                </td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm" @click="viewFeedback(feedback)">
                      <i class="fas fa-eye"></i> 查看
                    </button>
                    <button
                      class="adm-btn adm-btn-sm adm-btn-primary"
                      :disabled="feedback.isAccepted !== null"
                      @click="prepareProcess(feedback)"
                    >
                      <i class="fas fa-check"></i> 处理
                    </button>
                    <button
                      class="adm-btn adm-btn-sm adm-btn-danger"
                      @click="confirmDelete(feedback)"
                    >
                      <i class="fas fa-trash-can"></i> 删除
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>

    <!-- 详情 / 处理 -->
    <div class="adm-modal-overlay" :class="{ show: showModal }" @click.self="closeModal">
      <div class="adm-modal">
        <div class="adm-modal-head">
          <h3>{{ isViewOnly ? '反馈详情' : '处理反馈' }}</h3>
          <button class="adm-modal-close" @click="closeModal">&times;</button>
        </div>

        <div class="adm-modal-body">
          <div class="adm-grid-2">
            <div class="adm-form-group">
              <label>反馈用户</label>
              <input class="adm-input" type="text" :value="modalData.nickname || modalData.username" readonly>
            </div>
            <div class="adm-form-group">
              <label>提交时间</label>
              <input class="adm-input" type="text" :value="modalData.feedbackTime" readonly>
            </div>
          </div>

          <div class="adm-form-group">
            <label>反馈内容</label>
            <textarea class="adm-textarea" :value="modalData.content" readonly></textarea>
          </div>

          <div class="adm-form-group" v-if="!isViewOnly">
            <label>处理操作</label>
            <select class="adm-select" v-model="modalData.processAction" @change="onProcessActionChange">
              <option value="accept">采纳</option>
              <option value="reject">不采纳</option>
            </select>
          </div>

          <div class="adm-form-group">
            <label>
              官方留言
              <span v-if="!isViewOnly && modalData.processAction === 'accept'" class="adm-required">*</span>
            </label>
            <textarea
              class="adm-textarea"
              v-model="modalData.adminComment"
              :disabled="isViewOnly"
              placeholder="请填写官方回复..."
            ></textarea>
            <div v-if="validationErrors.comment" class="adm-form-error">采纳反馈必须填写留言</div>
          </div>
        </div>

        <div class="adm-modal-foot">
          <button class="adm-btn" @click="closeModal">取消</button>
          <button
            v-if="!isViewOnly"
            class="adm-btn adm-btn-primary"
            :disabled="modalLoading"
            @click="processFeedback"
          >确认</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, reactive, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'

const router = useRouter()

const feedbacks = ref([])
const searchQuery = ref('')
const currentFilter = ref('all')
const tableLoading = ref(false)
const showModal = ref(false)
const isViewOnly = ref(false)
const modalLoading = ref(false)
const currentFeedbackId = ref(null)

const validationErrors = reactive({
  comment: false
})

const statusOptions = [
  { value: 'all', label: '全部' },
  { value: 'pending', label: '待处理' },
  { value: 'accepted', label: '已采纳' },
  { value: 'rejected', label: '未采纳' }
]

const modalData = reactive({
  username: '',
  feedbackTime: '',
  content: '',
  adminComment: '',
  processAction: 'accept'
})

const displayFeedbacks = computed(() => {
  let list = [...feedbacks.value]

  const term = searchQuery.value.toLowerCase().trim()
  if (term) {
    list = list.filter(f =>
      (f.username || '').toLowerCase().includes(term) ||
      (f.nickname || '').toLowerCase().includes(term) ||
      (f.content || '').toLowerCase().includes(term)
    )
  }

  if (currentFilter.value !== 'all') {
    list = list.filter(f => filterStatus(f.isAccepted) === currentFilter.value)
  }

  return list
})

function filterStatus(isAccepted) {
  if (isAccepted === null) return 'pending'
  if (isAccepted === true) return 'accepted'
  return 'rejected'
}

function statusClass(isAccepted) {
  if (isAccepted === null) return 'adm-tag-warn'
  if (isAccepted === true) return 'adm-tag-ok'
  return 'adm-tag-danger'
}

function statusLabel(isAccepted) {
  if (isAccepted === null) return '待处理'
  if (isAccepted === true) return '已采纳'
  return '未采纳'
}

function formatDateTime(dateStr) {
  if (!dateStr) return ''
  return new Date(dateStr).toLocaleString('zh-CN')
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

function handleSearch() {
  // reactively handled by computed
}

async function loadFeedbacks() {
  try {
    tableLoading.value = true
    const response = await api.get('/admin/feedback/all')

    if (!response.ok) {
      if (response.status === 401) {
        router.push('/admin-login')
      }
      throw new Error('获取反馈数据失败')
    }

    feedbacks.value = (await response.json()).map(feedback => ({
      ...feedback,
      adminComment: feedback.adminComment || ''
    }))
  } catch (error) {
    showToast(error.message, true)
    console.error('加载反馈数据错误:', error)
  } finally {
    tableLoading.value = false
  }
}

function resetModalData() {
  modalData.username = ''
  modalData.feedbackTime = ''
  modalData.content = ''
  modalData.adminComment = ''
  modalData.processAction = 'accept'
  validationErrors.comment = false
  currentFeedbackId.value = null
}

function viewFeedback(feedback) {
  isViewOnly.value = true
  resetModalData()

  modalData.username = feedback.username
  modalData.feedbackTime = formatDateTime(feedback.feedbackTime)
  modalData.content = feedback.content
  modalData.adminComment = feedback.adminComment || ''

  if (feedback.isAccepted === true) {
    modalData.processAction = 'accept'
  } else if (feedback.isAccepted === false) {
    modalData.processAction = 'reject'
  }

  showModal.value = true
}

function prepareProcess(feedback) {
  if (feedback.isAccepted !== null) return

  isViewOnly.value = false
  resetModalData()
  currentFeedbackId.value = feedback.id

  modalData.username = feedback.username
  modalData.feedbackTime = formatDateTime(feedback.feedbackTime)
  modalData.content = feedback.content
  modalData.adminComment = feedback.adminComment || ''
  modalData.processAction = 'accept'

  showModal.value = true
}

function closeModal() {
  showModal.value = false
}

function onProcessActionChange() {
  validationErrors.comment = false
}

async function processFeedback() {
  if (!currentFeedbackId.value) {
    showToast('无效的反馈ID', true)
    return
  }

  validationErrors.comment = false

  if (modalData.processAction === 'accept' && !modalData.adminComment.trim()) {
    validationErrors.comment = true
    return
  }

  try {
    modalLoading.value = true

    const isAccepted = modalData.processAction === 'accept'

    const response = await api.post(`/admin/feedback/process/${currentFeedbackId.value}`, {
      isAccepted: isAccepted,
      adminComment: modalData.adminComment.trim()
    })

    if (!response.ok) {
      const errorData = await response.json()
      throw new Error(errorData.message || '处理失败')
    }

    showToast(`反馈已${modalData.processAction === 'accept' ? '采纳' : '不采纳'}`)
    closeModal()
    await loadFeedbacks()
  } catch (error) {
    showToast(error.message, true)
    console.error('处理反馈错误:', error)
  } finally {
    modalLoading.value = false
  }
}

async function confirmDelete(feedback) {
  if (!confirm('确定要删除这条反馈吗？删除后无法恢复。')) return

  try {
    const response = await api.post(`/admin/feedback/delete/${feedback.id}`)

    if (!response.ok) {
      const errorData = await response.json()
      throw new Error(errorData.message || '删除失败')
    }

    showToast('反馈已删除')
    await loadFeedbacks()
  } catch (error) {
    showToast(error.message, true)
    console.error('删除反馈错误:', error)
  }
}

onMounted(() => {
  if (!checkAdminLogin()) return
  loadFeedbacks()
})
</script>
