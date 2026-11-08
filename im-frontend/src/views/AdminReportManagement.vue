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
              @click="selectStatus(opt.value)"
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
              <tr v-if="reports.length === 0">
                <td colspan="6" class="adm-empty">没有找到匹配的举报</td>
              </tr>
              <tr v-for="report in reports" :key="report.id">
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

        <div class="adm-pager" v-if="totalPages > 1">
          <button class="adm-btn adm-btn-sm" :disabled="page <= 0" @click="loadReports(page - 1)">上一页</button>
          <span class="adm-pager-info">第 {{ page + 1 }} / {{ totalPages }} 页（共 {{ total }} 条）</span>
          <button class="adm-btn adm-btn-sm" :disabled="page >= totalPages - 1" @click="loadReports(page + 1)">下一页</button>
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
            <label>证据图片</label>
            <div v-if="modalData.evidencePath" class="adm-evidence">
              <img
                :src="resolveUploadUrl(modalData.evidencePath)"
                alt="举报证据图片"
                @click="imagePreviewUrl = resolveUploadUrl(modalData.evidencePath)"
              >
              <span>点击图片查看原图</span>
            </div>
            <div v-else class="adm-form-hint">该举报未上传证据图片</div>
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
              <option value="process">封禁</option>
              <option value="reject">驳回</option>
            </select>
          </div>

          <div class="adm-form-group" v-if="!isViewOnly && modalData.processAction === 'process'">
            <label>
              封禁原因
              <span class="adm-required">*</span>
            </label>
            <textarea
              class="adm-textarea"
              v-model="modalData.punishment"
              placeholder="请填写封禁原因..."
            ></textarea>
            <div v-if="validationErrors.punishment" class="adm-form-error">封禁必须填写封禁原因</div>
          </div>

          <div class="adm-form-group" v-if="!isViewOnly && modalData.processAction === 'process'">
            <label>
              封禁时长
              <span class="adm-required">*</span>
            </label>
            <div class="adm-ban-quick">
              <button
                v-for="option in banPresetOptions"
                :key="option.value"
                type="button"
                class="adm-ban-option"
                :class="{ active: modalData.banPreset === option.value }"
                @click="applyBanPreset(option.value)"
              >{{ option.label }}</button>
            </div>
            <div class="adm-ban-custom">
              <span class="adm-ban-custom-label">自定义到期时间</span>
              <input
                class="adm-input"
                type="datetime-local"
                v-model="modalData.banExpireLocal"
                @input="onBanTimeInput"
              >
            </div>
            <div v-if="modalData.banExpireLocal" class="adm-form-hint">
              封禁至：{{ formatDateTime(modalData.banExpireLocal) }}
            </div>
            <div v-if="validationErrors.banTime" class="adm-form-error">
              请选择封禁到期时间，且必须晚于当前时间
            </div>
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
            <label>封禁原因</label>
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

    <!-- 统一图片查看器：应用内查看证据原图，避免打开 Electron 原生窗口 -->
    <ImageViewer v-model="imagePreviewUrl" />
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import ImageViewer from '@/components/ImageViewer.vue'

const router = useRouter()

const reports = ref([])
// 图片查看器当前预览地址，空字符串表示关闭
const imagePreviewUrl = ref('')
const searchQuery = ref('')
const currentFilter = ref('all')
const tableLoading = ref(false)
const showModal = ref(false)
const isViewOnly = ref(false)
const modalLoading = ref(false)
const currentReportId = ref(null)
const viewedReport = ref(null)
const page = ref(0)
const size = 10
const total = ref(0)
const totalPages = ref(0)
let searchTimer = null

const validationErrors = reactive({
  approver: false,
  punishment: false,
  rejectionReason: false,
  banTime: false
})

const statusOptions = [
  { value: 'all', label: '全部' },
  { value: '处理中', label: '待处理' },
  { value: '已处理', label: '已处理' },
  { value: '已驳回', label: '已驳回' },
  { value: '已撤回', label: '已撤回' }
]

const modalData = reactive({
  reporterUsername: '',
  reporterNickname: '',
  reportedUsername: '',
  reportedNickname: '',
  reportTime: '',
  reportReason: '',
  evidencePath: '',
  approver: '',
  processAction: 'process',
  punishment: '',
  banPreset: '',
  banExpireLocal: '',
  rejectionReason: ''
})

/** 快捷封禁时长 */
const banPresetOptions = [
  { value: '1d', label: '一天' },
  { value: '3d', label: '三天' },
  { value: '15d', label: '十五天' },
  { value: '1m', label: '一个月' },
  { value: '10y', label: '十年' }
]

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

/** 证据图片相对路径 → 可访问地址 */
function resolveUploadUrl(path) {
  if (!path) return ''
  const clean = String(path).replace(/^\/+/, '')
  if (/^(https?:)?\/\//i.test(clean)) return clean
  return `/uploads/${clean}`
}

/** Date → datetime-local 输入框值 */
function toLocalInputValue(date) {
  const pad = value => String(value).padStart(2, '0')
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`
}

/** 加月份并处理月末溢出 */
function addMonthsSafely(date, months) {
  const result = new Date(date.getTime())
  const day = result.getDate()
  result.setDate(1)
  result.setMonth(result.getMonth() + months)
  const lastDay = new Date(result.getFullYear(), result.getMonth() + 1, 0).getDate()
  result.setDate(Math.min(day, lastDay))
  return result
}

/** 快捷封禁时长：一天/三天/十五天/一个月/十年 */
function applyBanPreset(value) {
  const now = new Date()
  let target
  switch (value) {
    case '1d':
      target = new Date(now.getTime())
      target.setDate(target.getDate() + 1)
      break
    case '3d':
      target = new Date(now.getTime())
      target.setDate(target.getDate() + 3)
      break
    case '15d':
      target = new Date(now.getTime())
      target.setDate(target.getDate() + 15)
      break
    case '1m':
      target = addMonthsSafely(now, 1)
      break
    case '10y':
      target = new Date(now.getTime())
      target.setFullYear(target.getFullYear() + 10)
      break
    default:
      return
  }
  modalData.banPreset = value
  modalData.banExpireLocal = toLocalInputValue(target)
  validationErrors.banTime = false
}

/** 手动修改自定义到期时间后，取消快捷选项高亮 */
function onBanTimeInput() {
  modalData.banPreset = 'custom'
  validationErrors.banTime = false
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
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => loadReports(0), 350)
}

function selectStatus(value) {
  currentFilter.value = value
  loadReports(0)
}

async function loadReports(targetPage = page.value) {
  const currentPage = Math.max(0, Number(targetPage) || 0)
  try {
    tableLoading.value = true
    const params = new URLSearchParams({
      page: String(currentPage),
      size: String(size)
    })
    if (currentFilter.value !== 'all') {
      params.set('status', currentFilter.value)
    }
    const keyword = searchQuery.value.trim()
    if (keyword) {
      params.set('keyword', keyword)
    }

    const response = await api.get(`/admin/reports?${params.toString()}`)

    if (!response.ok) {
      if (response.status === 401) {
        router.push('/admin-login')
      }
      throw new Error('获取举报数据失败')
    }

    const data = await response.json()
    reports.value = (data.records || []).map(report => ({
      ...report,
      approver: report.approver || '',
      punishment: report.punishment || '',
      rejectionReason: report.rejectionReason || ''
    }))
    page.value = data.page ?? currentPage
    totalPages.value = data.totalPages ?? 0
    total.value = data.total ?? 0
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
  modalData.evidencePath = ''
  modalData.approver = ''
  modalData.processAction = 'process'
  modalData.punishment = ''
  modalData.banPreset = ''
  modalData.banExpireLocal = ''
  modalData.rejectionReason = ''
  validationErrors.approver = false
  validationErrors.punishment = false
  validationErrors.rejectionReason = false
  validationErrors.banTime = false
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
  modalData.evidencePath = report.evidencePath || ''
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
  modalData.evidencePath = report.evidencePath || ''
  modalData.approver = report.approver || ''
  modalData.processAction = 'process'
  modalData.punishment = report.punishment || ''
  modalData.banPreset = ''
  modalData.banExpireLocal = ''
  modalData.rejectionReason = report.rejectionReason || ''

  showModal.value = true
}

function closeModal() {
  showModal.value = false
}

function onProcessActionChange() {
  validationErrors.punishment = false
  validationErrors.rejectionReason = false
  validationErrors.banTime = false
}

async function processReport() {
  if (!currentReportId.value) {
    showToast('无效的举报ID', true)
    return
  }

  validationErrors.approver = !modalData.approver.trim()
  validationErrors.rejectionReason = false
  validationErrors.punishment = false
  validationErrors.banTime = false

  if (modalData.processAction === 'reject') {
    validationErrors.rejectionReason = !modalData.rejectionReason.trim()
  }
  if (modalData.processAction === 'process') {
    validationErrors.punishment = !modalData.punishment.trim()
    const expireAt = modalData.banExpireLocal
      ? new Date(modalData.banExpireLocal).getTime()
      : NaN
    validationErrors.banTime = Number.isNaN(expireAt) || expireAt <= Date.now()
  }

  if (validationErrors.approver || validationErrors.rejectionReason
      || validationErrors.punishment || validationErrors.banTime) {
    return
  }

  try {
    modalLoading.value = true

    const status = modalData.processAction === 'process' ? '已处理' : '已驳回'
    const reason = modalData.processAction === 'process'
      ? modalData.punishment.trim()
      : modalData.rejectionReason.trim()

    const response = await api.post(`/admin/reports/process/${currentReportId.value}`, {
      status: status,
      reason: reason,
      banExpireTime: modalData.processAction === 'process' ? modalData.banExpireLocal : null,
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
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<style scoped>
.adm-evidence {
  display: flex;
  flex-direction: column;
  gap: 6px;
  align-items: flex-start;
}

.adm-evidence img {
  width: 120px;
  height: 120px;
  object-fit: cover;
  border-radius: 8px;
  border: 1px solid var(--adm-border, #e5e7eb);
  background: var(--adm-bg-soft, #f5f7fa);
  cursor: zoom-in;
  transition: border-color 0.18s ease;
}

.adm-evidence img:hover {
  border-color: var(--adm-primary, #2f6bff);
}

.adm-evidence span {
  font-size: 12px;
  color: var(--adm-text-3, #9aa0a6);
}

.adm-ban-quick {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.adm-ban-option {
  padding: 7px 14px;
  border: 1px solid var(--adm-border, #e5e7eb);
  border-radius: 7px;
  background: var(--adm-bg-soft, #f5f7fa);
  color: var(--adm-text-2, #5f6368);
  font-size: 13px;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.18s ease;
}

.adm-ban-option:hover {
  border-color: var(--adm-primary, #2f6bff);
  color: var(--adm-primary, #2f6bff);
}

.adm-ban-option.active {
  border-color: var(--adm-primary, #2f6bff);
  background: var(--adm-primary-soft, #eaf1ff);
  color: var(--adm-primary, #2f6bff);
  font-weight: 600;
}

.adm-ban-custom {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 10px;
}

.adm-ban-custom-label {
  flex-shrink: 0;
  font-size: 13px;
  color: var(--adm-text-2, #5f6368);
}

.adm-ban-custom .adm-input {
  flex: 1;
}
</style>
