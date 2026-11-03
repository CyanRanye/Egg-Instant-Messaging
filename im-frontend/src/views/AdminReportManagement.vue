<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>举报处理</h2>
        <span class="adm-page-hint">审核用户提交的不良行为举报</span>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-card-head">
          <h3 class="adm-card-title"><i class="fas fa-triangle-exclamation"></i> 举报列表</h3>
        </div>

        <div class="adm-toolbar">
          <div class="adm-search">
            <i class="fas fa-magnifying-glass"></i>
            <input
              class="adm-input"
              type="text"
              v-model="searchQuery"
              placeholder="搜索举报人或被举报人..."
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
                <th>举报 ID</th>
                <th>举报人</th>
                <th>被举报人</th>
                <th>举报时间</th>
                <th>状态</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-if="displayReports.length === 0">
                <td colspan="6" class="adm-empty">没有找到匹配的举报</td>
              </tr>
              <tr v-for="report in displayReports" :key="report.id">
                <td>{{ report.id }}</td>
                <td>
                  <div class="adm-user-name">{{ report.reporterNickname || report.reporterUsername }}</div>
                  <div class="adm-user-account">账户号：{{ report.reporterUsername }}</div>
                </td>
                <td>
                  <div class="adm-user-name">{{ report.reportedNickname || report.reportedUsername }}</div>
                  <div class="adm-user-account">账户号：{{ report.reportedUsername }}</div>
                </td>
                <td>{{ formatDateTime(report.reportTime) }}</td>
                <td>
                  <span class="adm-tag" :class="statusClass(report.approvalStatus)">
                    {{ statusLabel(report.approvalStatus) }}
                  </span>
                </td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm" @click="viewReport(report)">
                      <i class="fas fa-eye"></i> 查看
                    </button>
                    <button
                      class="adm-btn adm-btn-sm adm-btn-primary"
                      :disabled="report.approvalStatus !== '处理中'"
                      @click="prepareProcess(report)"
                    >
                      <i class="fas fa-check"></i> 处理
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
      <div class="adm-modal" :class="{ loading: modalLoading }">
        <div class="adm-modal-head">
          <h3>{{ isViewOnly ? '举报详情' : '处理举报' }}</h3>
          <button class="adm-modal-close" @click="closeModal">&times;</button>
        </div>

        <div class="adm-modal-body">
          <div class="adm-grid-2">
            <div class="adm-form-group">
              <label>举报人</label>
              <input class="adm-input" type="text" :value="modalData.reporterNickname || modalData.reporterUsername" readonly>
            </div>
            <div class="adm-form-group">
              <label>被举报人</label>
              <input class="adm-input" type="text" :value="modalData.reportedNickname || modalData.reportedUsername" readonly>
            </div>
          </div>

          <div class="adm-form-group">
            <label>举报时间</label>
            <input class="adm-input" type="text" :value="modalData.reportTime" readonly>
          </div>

          <div class="adm-form-group">
            <label>举报原因</label>
            <textarea class="adm-textarea" :value="modalData.reportReason" readonly></textarea>
          </div>

          <div class="adm-form-group">
            <label>
              审核人
              <span v-if="!isViewOnly" class="adm-required">*</span>
            </label>
            <input
              class="adm-input"
              type="text"
              v-model="modalData.approver"
              :disabled="isViewOnly"
              placeholder="请输入审核人姓名"
            >
            <div v-if="validationErrors.approver" class="adm-form-error">必须填写审核人</div>
          </div>

          <div class="adm-form-group" v-if="!isViewOnly">
            <label>处理操作</label>
            <select class="adm-select" v-model="modalData.processAction" @change="onProcessActionChange">
              <option value="process">处理</option>
              <option value="reject">驳回</option>
            </select>
          </div>

          <div class="adm-form-group" v-if="!isViewOnly && modalData.processAction === 'process'">
            <label>
              处罚情况
              <span class="adm-required">*</span>
            </label>
            <textarea
              class="adm-textarea"
              v-model="modalData.punishment"
              placeholder="请填写处罚情况..."
            ></textarea>
            <div v-if="validationErrors.punishment" class="adm-form-error">处理举报必须填写处罚情况</div>
          </div>

          <div class="adm-form-group" v-if="!isViewOnly && modalData.processAction === 'reject'">
            <label>
              驳回原因
              <span class="adm-required">*</span>
            </label>
            <textarea
              class="adm-textarea"
              v-model="modalData.rejectionReason"
              placeholder="请填写驳回原因..."
            ></textarea>
            <div v-if="validationErrors.rejectionReason" class="adm-form-error">驳回举报必须填写原因</div>
          </div>

          <div class="adm-form-group" v-if="isViewOnly && viewedReport?.approvalStatus === '已处理'">
            <label>处罚情况</label>
            <textarea class="adm-textarea" :value="viewedReport.punishment || ''" readonly></textarea>
          </div>

          <div class="adm-form-group" v-if="isViewOnly && viewedReport?.approvalStatus === '已驳回'">
            <label>驳回原因</label>
            <textarea class="adm-textarea" :value="viewedReport.rejectionReason || ''" readonly></textarea>
          </div>
        </div>

        <div class="adm-modal-foot">
          <button class="adm-btn" @click="closeModal">取消</button>
          <button
            v-if="!isViewOnly"
            class="adm-btn adm-btn-primary"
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
  reporterNickname: '',
  reportedUsername: '',
  reportedNickname: '',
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
      (r.reporterNickname || '').toLowerCase().includes(term) ||
      (r.reportedNickname || '').toLowerCase().includes(term) ||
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
    case '处理中': return 'adm-tag-warn'
    case '已处理': return 'adm-tag-ok'
    case '已驳回': return 'adm-tag-danger'
    case '已撤回': return 'adm-tag-gray'
    default: return 'adm-tag-gray'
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
    const response = await api.get('/admin/reports/all')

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
  modalData.reporterNickname = ''
  modalData.reportedUsername = ''
  modalData.reportedNickname = ''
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
  modalData.reporterNickname = report.reporterNickname || ''
  modalData.reportedUsername = report.reportedUsername
  modalData.reportedNickname = report.reportedNickname || ''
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
  modalData.reporterNickname = report.reporterNickname || ''
  modalData.reportedUsername = report.reportedUsername
  modalData.reportedNickname = report.reportedNickname || ''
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

    const response = await api.post(`/admin/reports/process/${currentReportId.value}`, {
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
