<template>
  <div class="ar-container">
    <div class="ar-card">
      <h1 class="ar-title">
        <i class="fas fa-exclamation-triangle"></i> 举报处理
      </h1>

      <div class="ar-filter-bar">
        <div class="ar-search-box">
          <input
            type="text"
            v-model="searchQuery"
            placeholder="搜索举报人或被举报人..."
            @input="handleSearch"
          >
          <i class="fas fa-search"></i>
        </div>

        <div class="ar-status-filter">
          <button
            v-for="opt in statusOptions"
            :key="opt.value"
            :class="['ar-status-btn', { active: currentFilter === opt.value }]"
            @click="currentFilter = opt.value"
          >{{ opt.label }}</button>
        </div>
      </div>

      <div class="ar-table-wrapper" :class="{ 'ar-loading': tableLoading }">
        <table class="ar-table">
          <thead>
            <tr>
              <th>举报ID</th>
              <th>举报人</th>
              <th>被举报人</th>
              <th>举报时间</th>
              <th>状态</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-if="displayReports.length === 0">
              <td colspan="6" class="ar-empty-row">没有找到匹配的举报</td>
            </tr>
            <tr v-for="report in displayReports" :key="report.id">
              <td>{{ report.id }}</td>
              <td>{{ report.reporterUsername }}</td>
              <td>{{ report.reportedUsername }}</td>
              <td>{{ formatDateTime(report.reportTime) }}</td>
              <td>
                <span :class="['ar-status', statusClass(report.approvalStatus)]">
                  {{ statusLabel(report.approvalStatus) }}
                </span>
              </td>
              <td class="ar-actions">
                <button
                  class="ar-action-btn ar-action-view"
                  @click="viewReport(report)"
                >
                  <i class="fas fa-eye"></i> 查看
                </button>
                <button
                  class="ar-action-btn ar-action-process"
                  :disabled="report.approvalStatus !== '处理中'"
                  @click="prepareProcess(report)"
                >
                  <i class="fas fa-check"></i> 处理
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </div>

    <div class="ar-modal-overlay" :class="{ 'ar-show': showModal }" @click.self="closeModal">
      <div class="ar-modal-content" :class="{ 'ar-loading': modalLoading }">
        <div class="ar-modal-header">
          <h3 class="ar-modal-title">{{ isViewOnly ? '举报详情' : '处理举报' }}</h3>
          <button class="ar-close-btn" @click="closeModal">&times;</button>
        </div>

        <div class="ar-modal-body">
          <div class="ar-form-group">
            <label>举报人</label>
            <input type="text" :value="modalData.reporterUsername" readonly>
          </div>
          <div class="ar-form-group">
            <label>被举报人</label>
            <input type="text" :value="modalData.reportedUsername" readonly>
          </div>
          <div class="ar-form-group">
            <label>举报时间</label>
            <input type="text" :value="modalData.reportTime" readonly>
          </div>
          <div class="ar-form-group">
            <label>举报原因</label>
            <textarea :value="modalData.reportReason" readonly></textarea>
          </div>

          <div class="ar-form-group">
            <label>
              审核人
              <span v-if="!isViewOnly" class="ar-required">*</span>
            </label>
            <input
              type="text"
              v-model="modalData.approver"
              :disabled="isViewOnly"
              placeholder="请输入审核人姓名"
            >
            <div v-if="validationErrors.approver" class="ar-form-error">必须填写审核人</div>
          </div>

          <div class="ar-form-group" v-if="!isViewOnly">
            <label>处理操作</label>
            <select v-model="modalData.processAction" @change="onProcessActionChange">
              <option value="process">处理</option>
              <option value="reject">驳回</option>
            </select>
          </div>

          <div class="ar-form-group" v-if="!isViewOnly && modalData.processAction === 'process'">
            <label>
              处罚情况
              <span class="ar-required">*</span>
            </label>
            <textarea
              v-model="modalData.punishment"
              placeholder="请填写处罚情况..."
            ></textarea>
            <div v-if="validationErrors.punishment" class="ar-form-error">处理举报必须填写处罚情况</div>
          </div>

          <div class="ar-form-group" v-if="!isViewOnly && modalData.processAction === 'reject'">
            <label>
              驳回原因
              <span class="ar-required">*</span>
            </label>
            <textarea
              v-model="modalData.rejectionReason"
              placeholder="请填写驳回原因..."
            ></textarea>
            <div v-if="validationErrors.rejectionReason" class="ar-form-error">驳回举报必须填写原因</div>
          </div>

          <div class="ar-form-group" v-if="isViewOnly && viewedReport?.approvalStatus === '已处理'">
            <label>处罚情况</label>
            <textarea :value="viewedReport.punishment || ''" readonly></textarea>
          </div>

          <div class="ar-form-group" v-if="isViewOnly && viewedReport?.approvalStatus === '已驳回'">
            <label>驳回原因</label>
            <textarea :value="viewedReport.rejectionReason || ''" readonly></textarea>
          </div>
        </div>

        <div class="ar-modal-footer">
          <button class="ar-btn ar-btn-secondary" @click="closeModal">取消</button>
          <button
            v-if="!isViewOnly"
            class="ar-btn ar-btn-primary"
            :disabled="modalLoading"
            @click="processReport"
          >确认</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, reactive, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'

const router = useRouter()

const reports = ref([])
const searchQuery = ref('')
const currentFilter = ref('all')
const tableLoading = ref(false)
const showModal = ref(false)
const isViewOnly = ref(false)
const modalLoading = ref(false)
const currentReportId = ref(null)
const viewedReport = ref(null)

const validationErrors = reactive({
  approver: false,
  punishment: false,
  rejectionReason: false
})

const statusOptions = [
  { value: 'all', label: '全部' },
  { value: 'pending', label: '待处理' },
  { value: 'processed', label: '已处理' },
  { value: 'rejected', label: '已驳回' },
  { value: 'withdrawn', label: '已撤回' }
]

const modalData = reactive({
  reporterUsername: '',
  reportedUsername: '',
  reportTime: '',
  reportReason: '',
  approver: '',
  processAction: 'process',
  punishment: '',
  rejectionReason: ''
})

const displayReports = computed(() => {
  let list = [...reports.value]

  const term = searchQuery.value.toLowerCase().trim()
  if (term) {
    list = list.filter(r =>
      (r.reporterUsername || '').toLowerCase().includes(term) ||
      (r.reportedUsername || '').toLowerCase().includes(term) ||
      (r.reportReason || '').toLowerCase().includes(term)
    )
  }

  if (currentFilter.value !== 'all') {
    list = list.filter(r => filterStatus(r.approvalStatus) === currentFilter.value)
  }

  return list
})

function filterStatus(status) {
  switch (status) {
    case '处理中': return 'pending'
    case '已处理': return 'processed'
    case '已驳回': return 'rejected'
    case '已撤回': return 'withdrawn'
    default: return 'all'
  }
}

function statusClass(status) {
  switch (status) {
    case '处理中': return 'ar-status-pending'
    case '已处理': return 'ar-status-processed'
    case '已驳回': return 'ar-status-rejected'
    case '已撤回': return 'ar-status-withdrawn'
    default: return ''
  }
}

function statusLabel(status) {
  switch (status) {
    case '处理中': return '待处理'
    case '已处理': return '已处理'
    case '已驳回': return '已驳回'
    case '已撤回': return '已撤回'
    default: return status
  }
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

async function loadReports() {
  try {
    tableLoading.value = true
    const response = await api.get('/report/admin/all')

    if (!response.ok) {
      if (response.status === 401) {
        router.push('/admin-login')
      }
      throw new Error('获取举报数据失败')
    }

    reports.value = (await response.json()).map(report => ({
      ...report,
      approver: report.approver || '',
      punishment: report.punishment || '',
      rejectionReason: report.rejectionReason || ''
    }))
  } catch (error) {
    showToast(error.message, true)
    console.error('加载举报数据错误:', error)
  } finally {
    tableLoading.value = false
  }
}

function resetModalData() {
  modalData.reporterUsername = ''
  modalData.reportedUsername = ''
  modalData.reportTime = ''
  modalData.reportReason = ''
  modalData.approver = ''
  modalData.processAction = 'process'
  modalData.punishment = ''
  modalData.rejectionReason = ''
  validationErrors.approver = false
  validationErrors.punishment = false
  validationErrors.rejectionReason = false
  currentReportId.value = null
  viewedReport.value = null
}

function viewReport(report) {
  isViewOnly.value = true
  resetModalData()
  viewedReport.value = report

  modalData.reporterUsername = report.reporterUsername
  modalData.reportedUsername = report.reportedUsername
  modalData.reportTime = formatDateTime(report.reportTime)
  modalData.reportReason = report.reportReason
  modalData.approver = report.approver || ''

  if (report.approvalStatus === '已处理') {
    modalData.punishment = report.punishment || ''
  }
  if (report.approvalStatus === '已驳回') {
    modalData.rejectionReason = report.rejectionReason || ''
  }

  showModal.value = true
}

function prepareProcess(report) {
  if (report.approvalStatus !== '处理中') return

  isViewOnly.value = false
  resetModalData()
  currentReportId.value = report.id

  modalData.reporterUsername = report.reporterUsername
  modalData.reportedUsername = report.reportedUsername
  modalData.reportTime = formatDateTime(report.reportTime)
  modalData.reportReason = report.reportReason
  modalData.approver = report.approver || ''
  modalData.processAction = 'process'
  modalData.punishment = report.punishment || ''
  modalData.rejectionReason = report.rejectionReason || ''

  showModal.value = true
}

function closeModal() {
  showModal.value = false
}

function onProcessActionChange() {
  validationErrors.punishment = false
  validationErrors.rejectionReason = false
}

async function processReport() {
  if (!currentReportId.value) {
    showToast('无效的举报ID', true)
    return
  }

  validationErrors.approver = !modalData.approver.trim()
  validationErrors.rejectionReason = false
  validationErrors.punishment = false

  if (modalData.processAction === 'reject') {
    validationErrors.rejectionReason = !modalData.rejectionReason.trim()
  }
  if (modalData.processAction === 'process') {
    validationErrors.punishment = !modalData.punishment.trim()
  }

  if (validationErrors.approver || validationErrors.rejectionReason || validationErrors.punishment) {
    return
  }

  try {
    modalLoading.value = true

    const status = modalData.processAction === 'process' ? '已处理' : '已驳回'

    const response = await api.post(`/report/admin/process/${currentReportId.value}`, {
      status: status,
      reason: modalData.rejectionReason,
      punishment: modalData.punishment,
      approver: modalData.approver.trim()
    })

    if (!response.ok) {
      const errorData = await response.json()
      throw new Error(errorData.message || '处理失败')
    }

    showToast(`举报已${modalData.processAction === 'process' ? '处理' : '驳回'}`)
    closeModal()
    await loadReports()
  } catch (error) {
    showToast(error.message, true)
    console.error('处理举报错误:', error)
  } finally {
    modalLoading.value = false
  }
}

onMounted(() => {
  if (!checkAdminLogin()) return
  loadReports()
})

onUnmounted(() => {
  // 无需要清理的定时器
})
</script>

<style scoped>
.ar-container {
  padding: 20px;
  height: 100%;
  overflow-y: auto;
  box-sizing: border-box;
}

.ar-card {
  background: #fff;
  border-radius: 8px;
  box-shadow: 0 0 20px rgba(0, 0, 0, 0.1);
  padding: 20px;
}

.ar-title {
  color: #2c3e50;
  margin: 0 0 20px;
  display: flex;
  align-items: center;
  font-size: 1.4rem;
}

.ar-title i {
  margin-right: 10px;
  color: #e74c3c;
}

.ar-filter-bar {
  display: flex;
  justify-content: space-between;
  margin-bottom: 20px;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.ar-search-box {
  position: relative;
  width: 300px;
}

.ar-search-box input {
  width: 100%;
  padding: 10px 35px 10px 15px;
  border: 1px solid #ddd;
  border-radius: 4px;
  font-size: 14px;
  box-sizing: border-box;
  transition: border-color 0.3s;
}

.ar-search-box input:focus {
  border-color: #3498db;
  outline: none;
  box-shadow: 0 0 0 3px rgba(52, 152, 219, 0.15);
}

.ar-search-box i {
  position: absolute;
  right: 12px;
  top: 50%;
  transform: translateY(-50%);
  color: #7f8c8d;
}

.ar-status-filter {
  display: flex;
  gap: 10px;
  flex-wrap: wrap;
}

.ar-status-btn {
  padding: 8px 15px;
  border: none;
  border-radius: 4px;
  background-color: #ecf0f1;
  cursor: pointer;
  font-size: 14px;
  transition: all 0.3s;
}

.ar-status-btn:hover {
  background-color: #dfe6e9;
}

.ar-status-btn.active {
  background-color: #e74c3c;
  color: white;
}

.ar-table-wrapper {
  position: relative;
  overflow-x: auto;
}

.ar-table-wrapper.ar-loading {
  opacity: 0.7;
  pointer-events: none;
}

.ar-table-wrapper.ar-loading::after {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(255, 255, 255, 0.5);
  z-index: 10;
}

.ar-table-wrapper.ar-loading::before {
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
  animation: ar-spin 1s linear infinite;
  z-index: 11;
}

@keyframes ar-spin {
  to {
    transform: rotate(360deg);
  }
}

.ar-table {
  width: 100%;
  border-collapse: collapse;
  margin-bottom: 20px;
}

.ar-table th,
.ar-table td {
  padding: 12px 15px;
  text-align: left;
  border-bottom: 1px solid #ddd;
}

.ar-table th {
  background-color: #f8f9fa;
  font-weight: 600;
  color: #2c3e50;
}

.ar-table tbody tr:hover {
  background-color: #f5f7fa;
}

.ar-empty-row {
  text-align: center !important;
  color: #6c757d;
  padding: 30px 15px !important;
}

.ar-status {
  display: inline-block;
  padding: 5px 10px;
  border-radius: 4px;
  font-size: 12px;
  font-weight: 600;
}

.ar-status-pending {
  background-color: #f39c12;
  color: white;
}

.ar-status-processed {
  background-color: #2ecc71;
  color: white;
}

.ar-status-rejected {
  background-color: #e74c3c;
  color: white;
}

.ar-status-withdrawn {
  background-color: #95a5a6;
  color: white;
}

.ar-actions {
  white-space: nowrap;
}

.ar-action-btn {
  padding: 6px 10px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  margin-right: 5px;
  font-size: 14px;
  transition: all 0.3s;
  color: white;
}

.ar-action-btn:hover {
  opacity: 0.8;
}

.ar-action-btn:disabled {
  background-color: #bdc3c7;
  cursor: not-allowed;
  opacity: 0.6;
}

.ar-action-view {
  background-color: #3498db;
}

.ar-action-process {
  background-color: #2ecc71;
}

.ar-action-process:disabled {
  background-color: #bdc3c7;
}

.ar-modal-overlay {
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

.ar-modal-overlay.ar-show {
  opacity: 1;
  visibility: visible;
}

.ar-modal-content {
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

.ar-modal-overlay.ar-show .ar-modal-content {
  transform: translateY(0);
}

.ar-modal-content.ar-loading {
  opacity: 0.7;
  pointer-events: none;
}

.ar-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding-bottom: 10px;
  border-bottom: 1px solid #ddd;
}

.ar-modal-title {
  font-size: 18px;
  font-weight: 600;
  color: #2c3e50;
  margin: 0;
}

.ar-close-btn {
  background: none;
  border: none;
  font-size: 24px;
  cursor: pointer;
  color: #7f8c8d;
  transition: color 0.3s;
  padding: 0;
  line-height: 1;
}

.ar-close-btn:hover {
  color: #495057;
}

.ar-modal-body {
  flex: 1;
  overflow-y: auto;
  padding-right: 5px;
}

.ar-form-group {
  margin-bottom: 12px;
}

.ar-form-group label {
  display: block;
  margin-bottom: 5px;
  font-weight: 600;
  color: #2c3e50;
}

.ar-form-group input,
.ar-form-group textarea,
.ar-form-group select {
  width: 100%;
  padding: 10px;
  border: 1px solid #ddd;
  border-radius: 4px;
  font-size: 14px;
  box-sizing: border-box;
  transition: border-color 0.3s;
}

.ar-form-group input:focus,
.ar-form-group textarea:focus,
.ar-form-group select:focus {
  border-color: #3498db;
  outline: none;
  box-shadow: 0 0 0 3px rgba(52, 152, 219, 0.15);
}

.ar-form-group textarea {
  min-height: 80px;
  max-height: 150px;
  resize: vertical;
}

.ar-form-group input[readonly],
.ar-form-group textarea[readonly] {
  background-color: #f8f9fa;
  color: #6c757d;
}

.ar-required {
  color: #e74c3c;
}

.ar-form-error {
  color: #e74c3c;
  font-size: 12px;
  margin-top: 5px;
}

.ar-modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 20px;
  padding-top: 15px;
  border-top: 1px solid #ddd;
}

.ar-btn {
  padding: 10px 20px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 14px;
  font-weight: 600;
  transition: all 0.3s;
}

.ar-btn-primary {
  background-color: #3498db;
  color: white;
}

.ar-btn-primary:hover {
  background-color: #2980b9;
}

.ar-btn-primary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.ar-btn-danger {
  background-color: #e74c3c;
  color: white;
}

.ar-btn-secondary {
  background-color: #95a5a6;
  color: white;
}

.ar-btn-secondary:hover {
  background-color: #7f8c8d;
}

@media (max-width: 600px) {
  .ar-modal-content {
    width: 95%;
    padding: 15px;
  }

  .ar-modal-title {
    font-size: 16px;
  }

  .ar-form-group input,
  .ar-form-group textarea,
  .ar-form-group select {
    padding: 8px;
    font-size: 13px;
  }

  .ar-btn {
    padding: 8px 15px;
    font-size: 13px;
  }

  .ar-filter-bar {
    flex-direction: column;
    align-items: flex-start;
  }

  .ar-search-box {
    width: 100%;
  }
}

@media (max-height: 700px) {
  .ar-modal-content {
    max-height: 95vh;
  }

  .ar-form-group textarea {
    min-height: 60px;
    max-height: 100px;
  }
}
</style>