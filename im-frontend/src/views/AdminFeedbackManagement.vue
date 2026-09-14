<template>
  <div class="af-container">
    <div class="af-card">
      <h1 class="af-title">
        <i class="fas fa-comments"></i> 意见反馈管理
      </h1>

      <div class="af-filter-bar">
        <div class="af-search-box">
          <input
            type="text"
            v-model="searchQuery"
            placeholder="搜索反馈用户..."
            @input="handleSearch"
          >
          <i class="fas fa-search"></i>
        </div>

        <div class="af-status-filter">
          <button
            v-for="opt in statusOptions"
            :key="opt.value"
            :class="['af-status-btn', { active: currentFilter === opt.value }]"
            @click="currentFilter = opt.value"
          >{{ opt.label }}</button>
        </div>
      </div>

      <div class="af-table-wrapper" :class="{ 'af-loading': tableLoading }">
        <table class="af-table">
          <thead>
            <tr>
              <th>反馈ID</th>
              <th>反馈用户</th>
              <th>提交时间</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-if="displayFeedbacks.length === 0">
              <td colspan="5" class="af-empty-row">没有找到匹配的反馈</td>
            </tr>
            <tr v-for="feedback in displayFeedbacks" :key="feedback.id">
              <td>{{ feedback.id }}</td>
              <td>{{ feedback.username }}</td>
              <td>{{ formatDateTime(feedback.feedbackTime) }}</td>
              <td>
                <span :class="['af-status', statusClass(feedback.isAccepted)]">
                  {{ statusLabel(feedback.isAccepted) }}
                </span>
              </td>
              <td class="af-actions">
                <button
                  class="af-action-btn af-action-view"
                  @click="viewFeedback(feedback)"
                >
                  <i class="fas fa-eye"></i> 查看
                </button>
                <button
                  class="af-action-btn af-action-accept"
                  :disabled="feedback.isAccepted !== null"
                  @click="prepareProcess(feedback)"
                >
                  <i class="fas fa-check"></i> 处理
                </button>
                <button
                  class="af-action-btn af-action-delete"
                  @click="confirmDelete(feedback)"
                >
                  <i class="fas fa-trash"></i> 删除
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="af-modal-overlay" :class="{ 'af-show': showModal }" @click.self="closeModal">
      <div class="af-modal-content" :class="{ 'af-loading': modalLoading }">
        <div class="af-modal-header">
          <h3 class="af-modal-title">{{ isViewOnly ? '反馈详情' : '处理反馈' }}</h3>
          <button class="af-close-btn" @click="closeModal">&times;</button>
        </div>

        <div class="af-modal-body">
          <div class="af-form-group">
            <label>反馈用户</label>
            <input type="text" :value="modalData.username" readonly>
          </div>

          <div class="af-form-group">
            <label>提交时间</label>
            <input type="text" :value="modalData.feedbackTime" readonly>
          </div>

          <div class="af-form-group">
            <label>反馈内容</label>
            <textarea :value="modalData.content" readonly></textarea>
          </div>

          <div class="af-form-group" v-if="!isViewOnly">
            <label>处理操作</label>
            <select v-model="modalData.processAction" @change="onProcessActionChange">
              <option value="accept">采纳</option>
              <option value="reject">不采纳</option>
            </select>
          </div>

          <div class="af-form-group">
            <label>
              官方留言
              <span v-if="!isViewOnly && modalData.processAction === 'accept'" class="af-required">*</span>
            </label>
            <textarea
              v-model="modalData.adminComment"
              :disabled="isViewOnly"
              placeholder="请填写官方回复..."
            ></textarea>
            <div v-if="validationErrors.comment" class="af-form-error">采纳反馈必须填写留言</div>
          </div>
        </div>

        <div class="af-modal-footer">
          <button class="af-btn af-btn-secondary" @click="closeModal">取消</button>
          <button
            v-if="!isViewOnly"
            class="af-btn af-btn-primary"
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
  if (isAccepted === null) return 'af-status-pending'
  if (isAccepted === true) return 'af-status-accepted'
  return 'af-status-rejected'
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
    const response = await api.get('/feedback/admin/all')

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

    const response = await api.post(`/feedback/admin/process/${currentFeedbackId.value}`, {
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
    const response = await api.post(`/feedback/admin/delete/${feedback.id}`)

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

<style scoped>
.af-container {
  padding: 20px;
  height: 100%;
  overflow-y: auto;
  box-sizing: border-box;
}

.af-card {
  background: #fff;
  border-radius: 8px;
  box-shadow: 0 0 20px rgba(0, 0, 0, 0.1);
  padding: 20px;
}

.af-title {
  color: #2c3e50;
  margin: 0 0 20px;
  display: flex;
  align-items: center;
  font-size: 1.4rem;
}

.af-title i {
  margin-right: 10px;
  color: #3498db;
}

.af-filter-bar {
  display: flex;
  justify-content: space-between;
  margin-bottom: 20px;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.af-search-box {
  position: relative;
  width: 300px;
}

.af-search-box input {
  width: 100%;
  padding: 10px 35px 10px 15px;
  border: 1px solid #ddd;
  border-radius: 4px;
  font-size: 14px;
  box-sizing: border-box;
  transition: border-color 0.3s;
}

.af-search-box input:focus {
  border-color: #3498db;
  outline: none;
  box-shadow: 0 0 0 3px rgba(52, 152, 219, 0.15);
}

.af-search-box i {
  position: absolute;
  right: 12px;
  top: 50%;
  transform: translateY(-50%);
  color: #7f8c8d;
}

.af-status-filter {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.af-status-btn {
  padding: 8px 15px;
  border: none;
  border-radius: 4px;
  background-color: #ecf0f1;
  cursor: pointer;
  font-size: 14px;
  transition: all 0.3s;
}

.af-status-btn:hover {
  background-color: #dfe6e9;
}

.af-status-btn.active {
  background-color: #3498db;
  color: white;
}

.af-table-wrapper {
  position: relative;
  overflow-x: auto;
}

.af-table-wrapper.af-loading {
  opacity: 0.7;
  pointer-events: none;
}

.af-table-wrapper.af-loading::after {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(255, 255, 255, 0.5);
  z-index: 10;
}

.af-table-wrapper.af-loading::before {
  content: '';
  position: absolute;
  top: 50%;
  left: 50%;
  width: 30px;
  height: 30px;
  margin: -15px 0 0 -15px;
  border: 3px solid #3498db;
  border-radius: 50%;
  border-top-color: transparent;
  animation: af-spin 1s linear infinite;
  z-index: 11;
}

@keyframes af-spin {
  to {
    transform: rotate(360deg);
  }
}

.af-table {
  width: 100%;
  border-collapse: collapse;
  margin-bottom: 20px;
}

.af-table th,
.af-table td {
  padding: 12px 15px;
  text-align: left;
  border-bottom: 1px solid #ddd;
}

.af-table th {
  background-color: #f8f9fa;
  font-weight: 600;
  color: #2c3e50;
}

.af-table tbody tr:hover {
  background-color: #f5f7fa;
}

.af-empty-row {
  text-align: center !important;
  color: #6c757d;
  padding: 30px 15px !important;
}

.af-status {
  display: inline-block;
  padding: 5px 10px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 600;
}

.af-status-pending {
  background-color: #f39c12;
  color: white;
}

.af-status-accepted {
  background-color: #2ecc71;
  color: white;
}

.af-status-rejected {
  background-color: #95a5a6;
  color: white;
}

.af-actions {
  white-space: nowrap;
}

.af-action-btn {
  padding: 6px 10px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  margin-right: 5px;
  font-size: 14px;
  transition: all 0.3s;
  color: white;
}

.af-action-btn:hover {
  opacity: 0.8;
}

.af-action-btn:disabled {
  background-color: #bdc3c7;
  cursor: not-allowed;
  opacity: 0.6;
}

.af-action-view {
  background-color: #3498db;
}

.af-action-accept {
  background-color: #2ecc71;
}

.af-action-accept:disabled {
  background-color: #bdc3c7;
}

.af-action-delete {
  background-color: #e74c3c;
}

.af-modal-overlay {
  display: flex;
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background-color: rgba(0, 0, 0, 0.5);
  z-index: 1050;
  justify-content: center;
  align-items: flex-start;
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.3s, visibility 0.3s;
  overflow-y: auto;
  padding: 20px 0;
}

.af-modal-overlay.af-show {
  opacity: 1;
  visibility: visible;
}

.af-modal-content {
  background-color: white;
  border-radius: 8px;
  width: 500px;
  max-width: 90%;
  max-height: 90vh;
  padding: 20px;
  box-shadow: 0 0 20px rgba(0, 0, 0, 0.2);
  margin: auto;
  overflow-y: auto;
  transform: translateY(-20px);
  transition: transform 0.3s;
}

.af-modal-overlay.af-show .af-modal-content {
  transform: translateY(0);
}

.af-modal-content.af-loading {
  opacity: 0.7;
  pointer-events: none;
}

.af-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding-bottom: 10px;
  border-bottom: 1px solid #ddd;
}

.af-modal-title {
  font-size: 18px;
  font-weight: 600;
  color: #2c3e50;
  margin: 0;
}

.af-close-btn {
  background: none;
  border: none;
  font-size: 24px;
  cursor: pointer;
  color: #7f8c8d;
  transition: color 0.3s;
  padding: 0;
  line-height: 1;
}

.af-close-btn:hover {
  color: #495057;
}

.af-modal-body {
  flex: 1;
  overflow-y: auto;
  padding-right: 5px;
}

.af-form-group {
  margin-bottom: 12px;
}

.af-form-group label {
  display: block;
  margin-bottom: 5px;
  font-weight: 600;
  color: #2c3e50;
}

.af-form-group input,
.af-form-group textarea,
.af-form-group select {
  width: 100%;
  padding: 10px;
  border: 1px solid #ddd;
  border-radius: 4px;
  font-size: 14px;
  box-sizing: border-box;
  transition: border-color 0.3s;
}

.af-form-group input:focus,
.af-form-group textarea:focus,
.af-form-group select:focus {
  border-color: #3498db;
  outline: none;
  box-shadow: 0 0 0 3px rgba(52, 152, 219, 0.15);
}

.af-form-group textarea {
  min-height: 80px;
  max-height: 150px;
  resize: vertical;
}

.af-form-group input[readonly],
.af-form-group textarea[readonly] {
  background-color: #f8f9fa;
  color: #6c757d;
}

.af-required {
  color: #e74c3c;
}

.af-form-error {
  color: #e74c3c;
  font-size: 12px;
  margin-top: 5px;
}

.af-modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 20px;
  padding-top: 15px;
  border-top: 1px solid #ddd;
}

.af-btn {
  padding: 10px 20px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 14px;
  font-weight: 600;
  transition: all 0.3s;
}

.af-btn-primary {
  background-color: #3498db;
  color: white;
}

.af-btn-primary:hover {
  background-color: #2980b9;
}

.af-btn-primary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.af-btn-secondary {
  background-color: #95a5a6;
  color: white;
}

.af-btn-secondary:hover {
  background-color: #7f8c8d;
}

@media (max-width: 600px) {
  .af-modal-content {
    width: 95%;
    padding: 15px;
  }

  .af-modal-title {
    font-size: 16px;
  }

  .af-form-group input,
  .af-form-group textarea,
  .af-form-group select {
    padding: 8px;
    font-size: 13px;
  }

  .af-btn {
    padding: 8px 15px;
    font-size: 13px;
  }

  .af-filter-bar {
    flex-direction: column;
    align-items: flex-start;
  }

  .af-search-box {
    width: 100%;
  }
}

@media (max-height: 700px) {
  .af-modal-content {
    max-height: 95vh;
  }

  .af-form-group textarea {
    min-height: 60px;
    max-height: 100px;
  }
}
</style>