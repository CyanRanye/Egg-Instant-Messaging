<template>
  <div class="report-center-page">
    <div class="report-center-container">
      <header class="report-center-header">
        <h1><i class="fas fa-exclamation-triangle"></i> 举报中心</h1>
        <div class="report-center-user">
          <i class="fas fa-user-shield"></i> <span>{{ username }}</span>
        </div>
      </header>

      <div class="report-center-guidelines">
        <h3><i class="fas fa-exclamation-circle"></i> 举报须知</h3>
        <ul>
          <li>请确保举报内容真实有效，虚假/恶意举报可能导致您的账号受到处罚</li>
          <li>举报前请确认被举报用户确实对平台或者其他用户造成影响</li>
          <li>提供尽可能详细的描述有助于加快处理速度</li>
        </ul>
      </div>

      <div class="report-center-stats">
        <div class="report-center-stat-card">
          <h3>待处理举报</h3>
          <div class="report-center-stat-value">{{ pendingCount }}</div>
        </div>
        <div class="report-center-stat-card">
          <h3>已处理举报</h3>
          <div class="report-center-stat-value">{{ processedCount }}</div>
        </div>
        <div class="report-center-stat-card">
          <h3>举报成功率</h3>
          <div class="report-center-stat-value">{{ successRate }}%</div>
        </div>
      </div>

      <div class="report-center-warning">
        <i class="fas fa-exclamation-triangle"></i> <strong>重要提示：</strong>滥用举报功能可能导致您受到处罚。请谨慎使用。
      </div>

      <div class="report-center-list">
        <h2>
          <i class="fas fa-clipboard-list"></i> 我的举报记录
          <button class="report-center-new-btn" title="新建举报" @click="openReportModal">
            <i class="fas fa-plus"></i>
          </button>
        </h2>
        <div v-if="reports.length === 0" class="report-center-empty">
          <i class="fas fa-inbox"></i>
          <p>暂无举报记录</p>
        </div>
        <div
          v-for="report in reports"
          :key="report.id"
          class="report-center-card"
        >
          <h3><i class="fas fa-user-slash"></i> 举报用户: {{ report.reportedUsername }}</h3>
          <div class="report-center-status" :class="'report-center-status-' + getStatusClass(report.approvalStatus)">
            <i :class="getStatusIcon(report.approvalStatus)"></i> {{ report.approvalStatus }}
          </div>
          <p><strong><i class="fas fa-comment"></i> 举报原因:</strong> {{ report.reportReason }}</p>
          <div v-if="report.evidencePath" class="report-center-evidence">
            <img
              :src="resolveUploadUrl(report.evidencePath)"
              alt="举报证据图片"
              loading="lazy"
              @click="imagePreviewUrl = resolveUploadUrl(report.evidencePath)"
            >
            <span>证据图片</span>
          </div>
          <p><strong><i class="fas fa-calendar-day"></i> 举报时间:</strong> {{ formatDate(report.reportTime) }}</p>
          <p v-if="report.approver"><strong><i class="fas fa-user-check"></i> 审核人:</strong> {{ report.approver }}</p>
          <p v-if="report.punishment"><strong><i class="fas fa-gavel"></i> 处罚情况:</strong> {{ report.punishment }}</p>
          <p v-if="report.approvalStatus === '已处理' && report.banExpireTime">
            <strong><i class="fas fa-clock"></i> 封禁到期时间:</strong> {{ formatDate(report.banExpireTime) }}
          </p>
          <p v-if="report.rejectionReason"><strong><i class="fas fa-exclamation-circle"></i> 驳回原因:</strong> {{ report.rejectionReason }}</p>
          <p v-if="report.feedback"><strong><i class="fas fa-comment-dots"></i> 处理反馈:</strong> {{ report.feedback }}</p>
          <button
            v-if="report.approvalStatus === '处理中'"
            class="report-center-withdraw-btn"
            @click="withdrawReport(report.id)"
          >
            <i class="fas fa-undo"></i> 撤回举报
          </button>
        </div>
      </div>
    </div>

    <div class="report-center-overlay" :class="{ 'report-center-overlay-active': showModal }" @click.self="closeReportModal">
      <div class="report-center-modal">
        <div class="report-center-modal-header">
          <div class="report-center-modal-title"><i class="fas fa-flag"></i> 提交举报</div>
          <div class="report-center-modal-close" @click="closeReportModal">&times;</div>
        </div>
        <div class="report-center-warning">
          <i class="fas fa-exclamation-circle"></i> 请确保您已阅读并理解举报政策。虚假举报可能导致您的账号受到处罚。
        </div>
        <form @submit.prevent="submitReport">
          <div class="report-center-form-group">
            <label>
              <i class="fas fa-user-slash"></i> 被举报用户
              <span class="report-center-required">*</span>
            </label>
            <div
              class="report-center-user-field"
              :class="{ 'has-value': reportedUser }"
              role="button"
              tabindex="0"
              @click="openUserPicker"
              @keydown.enter.prevent="openUserPicker"
            >
              <i class="fas fa-search report-center-user-field-icon"></i>
              <div class="report-center-user-field-body">
                <div v-if="reportedUser" class="report-center-user-field-name">
                  {{ reportedNickname || reportedUser }}
                </div>
                <div v-if="reportedUser" class="report-center-user-field-account">
                  账户号：{{ reportedUser }}
                </div>
                <div v-else class="report-center-user-field-placeholder">
                  点击搜索并选择真实的被举报用户
                </div>
              </div>
              <i class="fas fa-chevron-right report-center-user-field-arrow"></i>
            </div>
          </div>
          <div class="report-center-form-group">
            <label><i class="fas fa-comment-alt"></i> 举报原因</label>
            <textarea
              v-model="reportReason"
              class="report-center-textarea"
              rows="11"
              required
              placeholder="请详细说明举报原因，包括具体的时间、地点和行为描述..."
            ></textarea>
          </div>
          <div class="report-center-form-group">
            <label>
              <i class="fas fa-image"></i> 证据图片
              <span class="report-center-required">*</span>
            </label>
            <input
              ref="evidenceInput"
              type="file"
              accept="image/*"
              class="report-center-file-input"
              @change="onEvidenceChange"
            >
            <div
              v-if="!evidencePreview"
              class="report-center-evidence-upload"
              @click="triggerEvidencePick"
            >
              <i class="fas fa-cloud-upload-alt"></i>
              <span>点击上传证据图片</span>
              <small>支持 JPG / PNG / GIF / WEBP，大小不超过 8MB</small>
            </div>
            <div v-else class="report-center-evidence-preview">
              <img :src="evidencePreview" alt="证据图片预览">
              <div class="report-center-evidence-actions">
                <button type="button" @click="triggerEvidencePick">
                  <i class="fas fa-sync-alt"></i> 重新选择
                </button>
                <button type="button" class="danger" @click="clearEvidence">
                  <i class="fas fa-trash"></i> 移除
                </button>
              </div>
            </div>
            <div v-if="evidenceError" class="report-center-form-error">{{ evidenceError }}</div>
          </div>
          <div class="report-center-modal-footer">
            <button type="button" class="report-center-btn report-center-btn-secondary" @click="closeReportModal">取消</button>
            <button type="submit" class="report-center-btn report-center-btn-primary" :disabled="submitting">
              <span v-if="submitting" class="report-center-spinner"></span>
              <i v-else class="fas fa-paper-plane"></i> {{ submitting ? '提交中...' : '提交举报' }}
            </button>
          </div>
        </form>
      </div>
    </div>

    <!-- 被举报用户搜索选择弹窗 -->
    <div
      class="report-center-picker-overlay"
      :class="{ 'report-center-picker-overlay-active': showUserPicker }"
      @click.self="closeUserPicker"
    >
      <div class="report-center-picker">
        <div class="report-center-modal-header">
          <div class="report-center-modal-title"><i class="fas fa-user-search"></i> 选择被举报用户</div>
          <div class="report-center-modal-close" @click="closeUserPicker">&times;</div>
        </div>

        <div class="report-center-picker-search">
          <i class="fas fa-magnifying-glass"></i>
          <input
            ref="userSearchInput"
            v-model="userKeyword"
            type="text"
            maxlength="50"
            class="report-center-input"
            placeholder="输入昵称或账户号搜索..."
            @input="onUserKeywordInput"
            @keydown.enter.prevent="searchReportUsers"
          >
          <button
            type="button"
            class="report-center-picker-search-btn"
            :disabled="userSearchLoading"
            @click="searchReportUsers"
          >
            <span v-if="userSearchLoading" class="report-center-spinner report-center-spinner-dark"></span>
            <span v-else>搜索</span>
          </button>
        </div>

        <div class="report-center-picker-results">
          <div v-if="userSearchLoading" class="report-center-picker-state">
            <i class="fas fa-circle-notch fa-spin"></i> 正在搜索...
          </div>
          <div v-else-if="userSearchError" class="report-center-picker-state error">
            {{ userSearchError }}
          </div>
          <div v-else-if="userSearchSearched && userSearchResults.length === 0" class="report-center-picker-state">
            没有找到匹配的用户，请换个关键词
          </div>
          <div v-else-if="!userSearchSearched" class="report-center-picker-state">
            输入昵称或账户号后开始搜索
          </div>
          <button
            v-for="user in userSearchResults"
            :key="user.username"
            type="button"
            class="report-center-picker-item"
            @click="selectReportUser(user)"
          >
            <div class="report-center-picker-avatar">
              {{ (user.nickname || user.username || '?').charAt(0) }}
            </div>
            <div class="report-center-picker-info">
              <div class="report-center-picker-name">{{ user.nickname || user.username }}</div>
              <div class="report-center-picker-account">账户号：{{ user.username }}</div>
            </div>
            <i class="fas fa-check-circle report-center-picker-check"></i>
          </button>
        </div>

        <div class="report-center-modal-footer">
          <button type="button" class="report-center-btn report-center-btn-secondary" @click="closeUserPicker">取消</button>
        </div>
      </div>
    </div>

    <div class="report-center-toast" :class="{ 'report-center-toast-show': toastVisible }">{{ toastMessage }}</div>

    <!-- 统一图片查看器：应用内查看证据原图，避免打开 Electron 原生窗口 -->
    <ImageViewer v-model="imagePreviewUrl" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'
import ImageViewer from '@/components/ImageViewer.vue'

/** 顶部展示用（昵称优先） */
const username = ref('')
/** 账户号：用于「不能举报自己」等逻辑判断，与展示名严格分离 */
const myUsername = ref('')
const reports = ref([])
const showModal = ref(false)
const reportedUser = ref('')
const reportedNickname = ref('')
const reportReason = ref('')
const evidenceInput = ref(null)
const evidenceFile = ref(null)
const evidencePreview = ref('')
// 图片查看器当前预览地址，空字符串表示关闭
const imagePreviewUrl = ref('')
const evidenceError = ref('')
const submitting = ref(false)

/** 被举报用户搜索选择 */
const showUserPicker = ref(false)
const userSearchInput = ref(null)
const userKeyword = ref('')
const userSearchResults = ref([])
const userSearchLoading = ref(false)
const userSearchSearched = ref(false)
const userSearchError = ref('')
let userSearchTimer = null
const toastVisible = ref(false)
const toastMessage = ref('')
let toastTimer = null

const pendingCount = computed(() => reports.value.filter(r => r.approvalStatus === '处理中').length)
const processedCount = computed(() => reports.value.filter(r => r.approvalStatus === '已处理' || r.approvalStatus === '已驳回').length)
const successRate = computed(() => {
  if (processedCount.value === 0) return 0
  const success = reports.value.filter(r => r.approvalStatus === '已处理').length
  return Math.round((success / processedCount.value) * 100)
})

function getAccessToken() {
    return _getAccessToken()
}

function getCurrentUsername() {
  try {
    const token = getAccessToken()
    if (!token) return '匿名用户'
    const payload = token.split('.')[1]
    const decoded = JSON.parse(atob(payload))
    return decoded.sub || '匿名用户'
  } catch (e) {
    return '匿名用户'
  }
}

function showToast(message) {
  toastMessage.value = message
  toastVisible.value = true
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toastVisible.value = false
  }, 3000)
}

function formatDate(dateString) {
  if (!dateString) return ''
  const date = new Date(dateString)
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    hour12: false
  })
}

/** 证据图片相对路径 → 可访问地址（统一以 /uploads/ 为前缀） */
function resolveUploadUrl(path) {
  if (!path) return ''
  const clean = String(path).replace(/^\/+/, '')
  if (/^(https?:)?\/\//i.test(clean)) return clean
  return `/uploads/${clean}`
}

function getStatusClass(status) {
  const map = { '处理中': 'pending', '已处理': 'processed', '已驳回': 'rejected', '已撤回': 'withdrawn' }
  return map[status] || 'pending'
}

function getStatusIcon(status) {
  const map = { '处理中': 'fas fa-hourglass-half', '已处理': 'fas fa-check-circle', '已驳回': 'fas fa-times-circle', '已撤回': 'fas fa-undo' }
  return map[status] || 'fas fa-hourglass-half'
}

async function loadReports() {
  try {
    const response = await api.get('/report/my-reports')
    if (response.ok) {
      reports.value = await response.json()
    } else {
      showToast('获取举报列表失败，请稍后重试')
    }
  } catch (error) {
    console.error('获取举报列表失败:', error)
    showToast('系统繁忙，请稍后重试')
  }
}

function openReportModal() {
  showModal.value = true
}

/** 打开用户搜索弹窗 */
function openUserPicker() {
  showUserPicker.value = true
  userSearchError.value = ''
  nextTick(() => userSearchInput.value?.focus())
}

function closeUserPicker() {
  showUserPicker.value = false
  if (userSearchTimer) {
    clearTimeout(userSearchTimer)
    userSearchTimer = null
  }
}

/** 输入时做轻量防抖，避免每敲一个字都请求后端 */
function onUserKeywordInput() {
  if (userSearchTimer) {
    clearTimeout(userSearchTimer)
    userSearchTimer = null
  }
  const query = userKeyword.value.trim()
  if (!query) {
    userSearchResults.value = []
    userSearchSearched.value = false
    userSearchError.value = ''
    return
  }
  userSearchTimer = setTimeout(() => {
    searchReportUsers()
  }, 350)
}

/** 按昵称/账户号搜索真实存在的用户 */
async function searchReportUsers() {
  if (userSearchTimer) {
    clearTimeout(userSearchTimer)
    userSearchTimer = null
  }
  const query = userKeyword.value.trim()
  if (!query) {
    userSearchResults.value = []
    userSearchSearched.value = false
    return
  }

  userSearchLoading.value = true
  userSearchError.value = ''
  try {
    const response = await api.post('/v1/contacts/search', {
      searchQuery: query,
      page: 1,
      size: 20
    })
    if (!response.ok) {
      const error = await response.text().catch(() => '')
      throw new Error(error || '搜索用户失败')
    }
    const data = await response.json()
    const records = Array.isArray(data.records) ? data.records : []
    // 过滤掉自己，避免把自己列为被举报人
    userSearchResults.value = records.filter(
      user => !user.isCurrentUser && user.username !== myUsername.value
    )
    userSearchSearched.value = true
  } catch (error) {
    console.error('搜索被举报用户失败:', error)
    userSearchResults.value = []
    userSearchSearched.value = true
    userSearchError.value = error.message || '搜索失败，请稍后重试'
  } finally {
    userSearchLoading.value = false
  }
}

/** 选中搜索结果里的真实用户 */
function selectReportUser(user) {
  reportedUser.value = user.username
  reportedNickname.value = user.nickname || user.username
  closeUserPicker()
}

function triggerEvidencePick() {
  evidenceInput.value?.click()
}

function clearEvidence() {
  if (evidencePreview.value) {
    URL.revokeObjectURL(evidencePreview.value)
  }
  evidenceFile.value = null
  evidencePreview.value = ''
  evidenceError.value = ''
  if (evidenceInput.value) {
    evidenceInput.value.value = ''
  }
}

function onEvidenceChange(event) {
  const file = event.target.files?.[0]
  if (!file) return
  // 允许再次选择同一个文件时也触发 change
  event.target.value = ''

  evidenceError.value = ''
  if (!file.type.startsWith('image/')) {
    evidenceError.value = '只能上传图片文件'
    return
  }
  if (file.size > 8 * 1024 * 1024) {
    evidenceError.value = '证据图片不能超过 8MB'
    return
  }

  if (evidencePreview.value) {
    URL.revokeObjectURL(evidencePreview.value)
  }
  evidenceFile.value = file
  evidencePreview.value = URL.createObjectURL(file)
  evidenceError.value = ''
}

function closeReportModal() {
  showModal.value = false
  reportedUser.value = ''
  reportedNickname.value = ''
  reportReason.value = ''
  closeUserPicker()
  userKeyword.value = ''
  userSearchResults.value = []
  userSearchSearched.value = false
  userSearchError.value = ''
  clearEvidence()
}

async function submitReport() {
  const user = reportedUser.value.trim()
  const reason = reportReason.value.trim()

  if (!user) {
    showToast('请搜索并选择被举报用户')
    return
  }

  if (!reason) {
    showToast('请填写举报原因')
    return
  }

  if (user === myUsername.value) {
    showToast('不能举报自己')
    return
  }

  if (reason.length < 20) {
    showToast('举报原因需至少20个字符的描述')
    return
  }

  if (!evidenceFile.value) {
    evidenceError.value = '请上传举报证据图片'
    showToast('请上传举报证据图片')
    return
  }

  submitting.value = true

  try {
    // 1. 先上传证据图片，固定落到 /uploads/report/
    const formData = new FormData()
    formData.append('file', evidenceFile.value)
    const uploadResponse = await api.post('/v1/files/upload-report-image', formData)
    const uploadResult = await uploadResponse.json()
    if (!uploadResponse.ok || !uploadResult?.success || !uploadResult.path) {
      throw new Error(uploadResult?.error || uploadResult?.message || '证据图片上传失败')
    }

    // 2. 携带证据路径提交举报
    const response = await api.post('/report/submit', {
      reportedUsername: user,
      reportReason: reason,
      evidencePath: uploadResult.path
    })

    if (response.ok) {
      showToast('举报已成功提交，我们将在1-3个工作日内处理')
      closeReportModal()
      await loadReports()
    } else {
      const error = await response.json()
      showToast(error.message || '提交失败，请检查信息后重试')
    }
  } catch (error) {
    console.error('举报提交失败:', error)
    showToast(error.message || '网络错误，请稍后重试')
  } finally {
    submitting.value = false
  }
}

async function withdrawReport(reportId) {
  if (!confirm('确定要撤回这条举报吗？撤回后无法恢复。')) {
    return
  }

  try {
    const response = await api.post(`/report/withdraw/${reportId}`)
    if (response.ok) {
      showToast('举报已成功撤回')
      await loadReports()
    } else {
      const error = await response.json()
      showToast(error.message || '撤回失败，请稍后重试')
    }
  } catch (error) {
    console.error('撤回举报失败:', error)
    showToast('网络错误，请稍后重试')
  }
}

onMounted(async () => {
  username.value = getCurrentUsername()
  myUsername.value = username.value

  try {
    const response = await api.get('/profile')
    if (response.ok) {
      const profile = await response.json()
      // 顶部展示昵称；页面内部仍用账户号做数据比对
      myUsername.value = profile.username || myUsername.value
      username.value = profile.nickname || profile.username
    }
  } catch (error) {
    console.error('获取用户信息失败:', error)
  }

  await loadReports()
})

onUnmounted(() => {
  if (userSearchTimer) {
    clearTimeout(userSearchTimer)
  }
  if (evidencePreview.value) {
    URL.revokeObjectURL(evidencePreview.value)
  }
})
</script>

<style scoped>
.report-center-page {
  --rc-bg: #f0f2f5;
  --rc-panel: #ffffff;
  --rc-border: #e8eaed;
  --rc-border-soft: #f1f3f4;
  --rc-text: #1a1a1a;
  --rc-text-2: #5f6368;
  --rc-text-3: #9aa0a6;
  --rc-accent: #d93025;
  --rc-accent-hover: #b3261e;
  --rc-accent-soft: #fce8e6;
  --rc-warn: #f9ab00;
  --rc-warn-soft: #fef7e0;
  --rc-ok: #34a853;
  --rc-ok-soft: #e6f4ea;
  --rc-hover: #f5f6f8;
  --rc-radius: 10px;

  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--rc-bg);
  overflow: hidden;
  position: relative;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--rc-text);
}

/* 内容滚动容器（页面根节点作为弹窗/提示的定位基准） */
.report-center-container {
  flex: 1;
  overflow-y: auto;
  max-width: 1100px;
  width: 100%;
  margin: 0 auto;
  padding: 24px;
}

/* ==================== 顶部标题 ==================== */
.report-center-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  padding: 16px 20px;
  margin-bottom: 16px;
  border-radius: var(--rc-radius);
  background: var(--rc-panel);
  border: 1px solid var(--rc-border-soft);
}

.report-center-header h1 {
  font-size: 17px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--rc-text);
  margin: 0;
}

.report-center-header h1 i {
  color: var(--rc-accent);
}

.report-center-user {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 500;
  font-size: 13px;
  color: var(--rc-text-2);
}

/* ==================== 举报须知 ==================== */
.report-center-guidelines {
  margin-bottom: 16px;
  background: var(--rc-panel);
  border-radius: var(--rc-radius);
  padding: 18px 20px;
  border: 1px solid var(--rc-border-soft);
}

.report-center-guidelines h3 {
  margin-bottom: 12px;
  color: var(--rc-accent);
  font-size: 14px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 8px;
}

.report-center-guidelines ul {
  padding-left: 20px;
}

.report-center-guidelines li {
  margin-bottom: 6px;
  color: var(--rc-text-2);
  font-size: 13px;
  line-height: 1.7;
}

/* ==================== 统计卡片 ==================== */
.report-center-stats {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}

.report-center-stat-card {
  flex: 1;
  background: var(--rc-panel);
  padding: 18px;
  border-radius: var(--rc-radius);
  text-align: center;
  border: 1px solid var(--rc-border-soft);
  transition: border-color 0.18s ease;
}

.report-center-stat-card:hover {
  border-color: #dadce0;
}

.report-center-stat-card h3 {
  font-size: 13px;
  color: var(--rc-text-2);
  margin-bottom: 8px;
  font-weight: 500;
}

.report-center-stat-value {
  font-size: 26px;
  font-weight: 700;
  color: var(--rc-accent);
  line-height: 1.2;
}

/* ==================== 提示条 ==================== */
.report-center-warning {
  background: var(--rc-warn-soft);
  border: 1px solid #fde8c8;
  border-left: 3px solid var(--rc-warn);
  padding: 12px 16px;
  margin-bottom: 16px;
  border-radius: var(--rc-radius);
  color: #7a4b00;
  font-size: 13px;
  line-height: 1.7;
  animation: reportCenterFadeIn 0.3s ease-out;
}

@keyframes reportCenterFadeIn {
  from { opacity: 0; transform: translateX(-6px); }
  to { opacity: 1; transform: translateX(0); }
}

/* ==================== 举报记录 ==================== */
.report-center-list {
  background: var(--rc-panel);
  padding: 20px;
  border-radius: var(--rc-radius);
  border: 1px solid var(--rc-border-soft);
}

.report-center-list h2 {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin: 0 0 18px;
  color: var(--rc-text);
  font-weight: 700;
  font-size: 15px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--rc-border-soft);
}

.report-center-list h2 > i {
  color: var(--rc-accent);
}

.report-center-new-btn {
  background: var(--rc-accent);
  color: #fff;
  border: none;
  border-radius: 8px;
  width: 32px;
  height: 32px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  font-size: 13px;
  transition: background 0.18s ease;
  flex-shrink: 0;
}

.report-center-new-btn:hover {
  background: var(--rc-accent-hover);
}

.report-center-empty {
  text-align: center;
  padding: 56px 0;
  color: var(--rc-text-3);
}

.report-center-empty i {
  font-size: 44px;
  margin-bottom: 14px;
  display: block;
  color: #dadce0;
}

.report-center-empty p {
  font-size: 14px;
  margin: 0;
}

.report-center-card {
  border: 1px solid var(--rc-border-soft);
  border-radius: var(--rc-radius);
  padding: 18px 20px;
  margin-bottom: 12px;
  position: relative;
  background: var(--rc-panel);
  overflow: hidden;
  transition: border-color 0.18s ease;
}

.report-center-card:hover {
  border-color: #dadce0;
}

.report-center-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 3px;
  height: 100%;
  background: var(--rc-accent);
}

.report-center-card h3 {
  color: var(--rc-text);
  margin-bottom: 14px;
  font-weight: 600;
  font-size: 14px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.report-center-card p {
  margin-bottom: 8px;
  color: var(--rc-text-2);
  font-size: 13px;
  line-height: 1.7;
}

.report-center-card p strong {
  color: var(--rc-text);
  font-weight: 600;
}

/* ==================== 举报证据 ==================== */
.report-center-evidence {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 10px 0 12px;
}

.report-center-evidence img {
  width: 88px;
  height: 88px;
  object-fit: cover;
  border-radius: 8px;
  border: 1px solid var(--rc-border);
  background: var(--rc-hover);
  cursor: zoom-in;
  transition: border-color 0.18s ease;
}

.report-center-evidence img:hover {
  border-color: var(--rc-accent);
}

.report-center-evidence span {
  font-size: 12px;
  color: var(--rc-text-3);
}

/* ==================== 被举报用户选择 ==================== */
.report-center-user-field {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border: 1px solid var(--rc-border);
  border-radius: 8px;
  background: var(--rc-bg);
  cursor: pointer;
  transition: all 0.18s ease;
  min-height: 52px;
  box-sizing: border-box;
}

.report-center-user-field:hover,
.report-center-user-field:focus-visible {
  outline: none;
  border-color: var(--rc-accent);
  box-shadow: 0 0 0 3px var(--rc-accent-soft);
  background: var(--rc-panel);
}

.report-center-user-field.has-value {
  border-color: #dadce0;
  background: var(--rc-panel);
}

.report-center-user-field-icon {
  color: var(--rc-text-3);
  font-size: 14px;
  flex-shrink: 0;
}

.report-center-user-field.has-value .report-center-user-field-icon {
  color: var(--rc-accent);
}

.report-center-user-field-body {
  flex: 1;
  min-width: 0;
}

.report-center-user-field-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--rc-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.report-center-user-field-account {
  margin-top: 2px;
  font-size: 12px;
  color: var(--rc-text-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.report-center-user-field-placeholder {
  font-size: 13px;
  color: var(--rc-text-3);
}

.report-center-user-field-arrow {
  color: var(--rc-text-3);
  font-size: 12px;
  flex-shrink: 0;
}

/* ==================== 用户搜索弹窗 ==================== */
.report-center-picker-overlay {
  display: none;
  position: absolute;
  inset: 0;
  z-index: 300;
  background: rgba(15, 23, 42, 0.32);
  backdrop-filter: blur(3px);
  padding: 24px;
  overflow-y: auto;
  opacity: 0;
  transition: opacity 0.18s ease;
}

.report-center-picker-overlay-active {
  display: flex;
  opacity: 1;
}

.report-center-picker {
  width: 540px;
  max-width: 100%;
  max-height: 100%;
  margin: auto;
  display: flex;
  flex-direction: column;
  background: var(--rc-panel);
  border: 1px solid var(--rc-border);
  border-radius: 12px;
  padding: 20px;
  box-shadow: 0 12px 40px rgba(0, 0, 0, 0.2);
  transform: translateY(8px);
  transition: transform 0.18s ease;
}

.report-center-picker-overlay-active .report-center-picker {
  transform: translateY(0);
}

.report-center-picker-search {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 4px 6px 4px 12px;
  border: 1px solid var(--rc-border);
  border-radius: 8px;
  background: var(--rc-bg);
  margin-bottom: 12px;
}

.report-center-picker-search > i {
  color: var(--rc-text-3);
  font-size: 13px;
  flex-shrink: 0;
}

.report-center-picker-search .report-center-input {
  flex: 1;
  width: auto;
  min-width: 0;
  border: none;
  background: transparent;
  padding: 8px 4px;
  box-shadow: none;
}

.report-center-picker-search .report-center-input:focus {
  border: none;
  box-shadow: none;
  background: transparent;
}

.report-center-picker-search-btn {
  flex-shrink: 0;
  min-width: 64px;
  padding: 8px 14px;
  border: none;
  border-radius: 6px;
  background: var(--rc-accent);
  color: #fff;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  cursor: pointer;
  transition: background 0.18s ease;
}

.report-center-picker-search-btn:hover:not(:disabled) {
  background: var(--rc-accent-hover);
}

.report-center-picker-search-btn:disabled {
  opacity: 0.65;
  cursor: not-allowed;
}

.report-center-picker-results {
  flex: 1;
  min-height: 180px;
  max-height: 360px;
  overflow-y: auto;
  border-top: 1px solid var(--rc-border-soft);
  border-bottom: 1px solid var(--rc-border-soft);
  padding: 8px 0;
}

.report-center-picker-state {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 48px 12px;
  color: var(--rc-text-3);
  font-size: 13px;
  text-align: center;
}

.report-center-picker-state.error {
  color: var(--rc-accent);
}

.report-center-picker-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 12px;
  border: none;
  border-radius: 8px;
  background: transparent;
  cursor: pointer;
  font-family: inherit;
  text-align: left;
  transition: background 0.15s ease;
}

.report-center-picker-item:hover {
  background: var(--rc-hover);
}

.report-center-picker-avatar {
  width: 38px;
  height: 38px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--rc-accent-soft);
  color: var(--rc-accent);
  font-size: 15px;
  font-weight: 700;
  flex-shrink: 0;
}

.report-center-picker-info {
  flex: 1;
  min-width: 0;
}

.report-center-picker-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--rc-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.report-center-picker-account {
  margin-top: 2px;
  font-size: 12px;
  color: var(--rc-text-2);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.report-center-picker-check {
  color: var(--rc-accent);
  font-size: 15px;
  opacity: 0;
  transition: opacity 0.15s ease;
  flex-shrink: 0;
}

.report-center-picker-item:hover .report-center-picker-check {
  opacity: 1;
}

.report-center-spinner-dark {
  border-color: rgba(0, 0, 0, 0.15);
  border-top-color: var(--rc-text-2);
}

/* ==================== 状态徽标 ==================== */
.report-center-status {
  position: absolute;
  top: 16px;
  right: 18px;
  padding: 3px 10px;
  border-radius: 12px;
  font-size: 11px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.report-center-status-pending {
  background: var(--rc-warn-soft);
  color: #b06000;
}

.report-center-status-processed {
  background: var(--rc-ok-soft);
  color: #137333;
}

.report-center-status-rejected {
  background: var(--rc-accent-soft);
  color: var(--rc-accent);
}

.report-center-status-withdrawn {
  background: var(--rc-hover);
  color: var(--rc-text-2);
}

.report-center-withdraw-btn {
  background: var(--rc-panel);
  color: var(--rc-text-2);
  border: 1px solid var(--rc-border);
  padding: 6px 14px;
  border-radius: 8px;
  cursor: pointer;
  font-size: 12px;
  font-family: inherit;
  margin-top: 12px;
  font-weight: 500;
  transition: all 0.18s ease;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.report-center-withdraw-btn:hover {
  background: var(--rc-hover);
  color: var(--rc-text);
}

/* ==================== 提交举报弹窗（蒙层限制在本页内） ==================== */
.report-center-overlay {
  display: none;
  position: absolute;
  inset: 0;
  z-index: 100;
  background: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(3px);
  overflow-y: auto;
  padding: 24px;
  opacity: 0;
  transition: opacity 0.18s ease;
}

.report-center-overlay-active {
  opacity: 1;
  display: flex;
}

.report-center-modal {
  background: var(--rc-panel);
  border: 1px solid var(--rc-border);
  border-radius: 12px;
  width: 500px;
  max-width: 100%;
  max-height: 100%;
  padding: 20px;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.14);
  margin: auto;
  overflow-y: auto;
  transform: translateY(8px);
  transition: transform 0.18s ease;
}

.report-center-overlay-active .report-center-modal {
  transform: translateY(0);
}

.report-center-modal .report-center-warning {
  margin-bottom: 20px;
}

.report-center-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--rc-border-soft);
}

.report-center-modal-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--rc-text);
  display: flex;
  align-items: center;
  gap: 8px;
}

.report-center-modal-title i {
  color: var(--rc-accent);
}

.report-center-modal-close {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  line-height: 1;
  cursor: pointer;
  color: var(--rc-text-2);
  transition: all 0.18s ease;
  flex-shrink: 0;
}

.report-center-modal-close:hover {
  background: var(--rc-hover);
  color: var(--rc-text);
}

.report-center-form-group {
  margin-bottom: 18px;
}

.report-center-form-group label {
  display: block;
  margin-bottom: 6px;
  font-weight: 500;
  color: var(--rc-text-2);
  font-size: 13px;
}

.report-center-input,
.report-center-textarea {
  width: 100%;
  padding: 10px 14px;
  border: 1px solid var(--rc-border);
  border-radius: 8px;
  font-size: 14px;
  font-family: inherit;
  transition: all 0.18s ease;
  background: var(--rc-bg);
  color: var(--rc-text);
  box-sizing: border-box;
}

.report-center-input:focus,
.report-center-textarea:focus {
  outline: none;
  border-color: var(--rc-accent);
  box-shadow: 0 0 0 3px var(--rc-accent-soft);
  background: var(--rc-panel);
}

.report-center-input::placeholder,
.report-center-textarea::placeholder {
  color: var(--rc-text-3);
}

.report-center-textarea {
  resize: vertical;
  min-height: 120px;
  line-height: 1.6;
}

/* ==================== 证据图片上传 ==================== */
.report-center-required {
  color: var(--rc-accent);
  margin-left: 2px;
}

.report-center-file-input {
  display: none;
}

.report-center-evidence-upload {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 120px;
  padding: 16px;
  border: 1px dashed #c9ccd1;
  border-radius: 8px;
  background: var(--rc-bg);
  color: var(--rc-text-2);
  font-size: 13px;
  cursor: pointer;
  transition: all 0.18s ease;
  text-align: center;
}

.report-center-evidence-upload:hover {
  border-color: var(--rc-accent);
  background: var(--rc-accent-soft);
  color: var(--rc-accent);
}

.report-center-evidence-upload i {
  font-size: 22px;
}

.report-center-evidence-upload small {
  color: var(--rc-text-3);
  font-size: 12px;
}

.report-center-evidence-preview {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 10px;
  border: 1px solid var(--rc-border);
  border-radius: 8px;
  background: var(--rc-bg);
}

.report-center-evidence-preview img {
  width: 100%;
  max-height: 240px;
  object-fit: contain;
  border-radius: 6px;
  background: #fff;
}

.report-center-evidence-actions {
  display: flex;
  gap: 8px;
}

.report-center-evidence-actions button {
  flex: 1;
  padding: 7px 12px;
  border: 1px solid var(--rc-border);
  border-radius: 6px;
  background: var(--rc-panel);
  color: var(--rc-text-2);
  font-size: 12px;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.18s ease;
}

.report-center-evidence-actions button:hover {
  background: var(--rc-hover);
  color: var(--rc-text);
}

.report-center-evidence-actions button.danger {
  color: var(--rc-accent);
  border-color: #f1c3bf;
}

.report-center-evidence-actions button.danger:hover {
  background: var(--rc-accent-soft);
}

.report-center-form-error {
  margin-top: 6px;
  color: var(--rc-accent);
  font-size: 12px;
}

.report-center-modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid var(--rc-border-soft);
}

.report-center-btn {
  padding: 9px 20px;
  border: 1px solid transparent;
  border-radius: 8px;
  cursor: pointer;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  transition: all 0.18s ease;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.report-center-btn-primary {
  background: var(--rc-accent);
  color: #fff;
}

.report-center-btn-primary:hover:not(:disabled) {
  background: var(--rc-accent-hover);
}

.report-center-btn-primary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.report-center-btn-secondary {
  background: var(--rc-panel);
  color: var(--rc-text-2);
  border-color: var(--rc-border);
}

.report-center-btn-secondary:hover {
  background: var(--rc-hover);
  color: var(--rc-text);
}

.report-center-spinner {
  display: inline-block;
  width: 14px;
  height: 14px;
  border: 2px solid rgba(255, 255, 255, 0.35);
  border-radius: 50%;
  border-top-color: #fff;
  animation: reportCenterSpin 0.8s linear infinite;
}

@keyframes reportCenterSpin {
  to { transform: rotate(360deg); }
}

/* ==================== Toast ==================== */
.report-center-toast {
  position: absolute;
  left: 50%;
  bottom: 24px;
  transform: translate(-50%, 8px);
  z-index: 200;
  background: var(--rc-panel);
  border: 1px solid var(--rc-border);
  color: var(--rc-text);
  font-size: 13px;
  padding: 10px 18px;
  border-radius: 8px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.24s ease, transform 0.24s ease, visibility 0.24s ease;
  white-space: nowrap;
  max-width: 90%;
}

.report-center-toast-show {
  visibility: visible;
  opacity: 1;
  transform: translate(-50%, 0);
}

/* ==================== 滚动条 ==================== */
.report-center-container::-webkit-scrollbar,
.report-center-modal::-webkit-scrollbar,
.report-center-overlay::-webkit-scrollbar {
  width: 8px;
}

.report-center-container::-webkit-scrollbar-thumb,
.report-center-modal::-webkit-scrollbar-thumb,
.report-center-overlay::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.report-center-container::-webkit-scrollbar-thumb:hover,
.report-center-modal::-webkit-scrollbar-thumb:hover,
.report-center-overlay::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.report-center-container::-webkit-scrollbar-track,
.report-center-modal::-webkit-scrollbar-track,
.report-center-overlay::-webkit-scrollbar-track {
  background: transparent;
}

@media (max-width: 768px) {
  .report-center-container {
    padding: 16px;
  }

  .report-center-header {
    padding: 14px 16px;
    flex-direction: column;
    align-items: flex-start;
    gap: 8px;
  }

  .report-center-list {
    padding: 16px;
  }

  .report-center-card {
    padding: 16px;
  }

  .report-center-stats {
    flex-direction: column;
  }

  .report-center-stat-card {
    padding: 14px;
  }

  .report-center-status {
    position: static;
    margin-bottom: 10px;
    display: inline-flex;
  }
}
</style>
