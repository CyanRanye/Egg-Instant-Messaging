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
          <li>举报处理通常需要1-4个工作日，请耐心等待</li>
          <li>举报前请确认被举报用户确实影响和违法了社区准则</li>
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
          <p><strong><i class="fas fa-calendar-day"></i> 举报时间:</strong> {{ formatDate(report.reportTime) }}</p>
          <p v-if="report.approver"><strong><i class="fas fa-user-check"></i> 审核人:</strong> {{ report.approver }}</p>
          <p v-if="report.punishment"><strong><i class="fas fa-gavel"></i> 处罚情况:</strong> {{ report.punishment }}</p>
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
            <label><i class="fas fa-user-slash"></i> 被举报用户</label>
            <input
              v-model="reportedUser"
              type="text"
              class="report-center-input"
              required
              placeholder="请输入被举报账户号"
            />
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

    <div class="report-center-toast" :class="{ 'report-center-toast-show': toastVisible }">{{ toastMessage }}</div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'

/** 顶部展示用（昵称优先） */
const username = ref('')
/** 账户号：用于「不能举报自己」等逻辑判断，与展示名严格分离 */
const myUsername = ref('')
const reports = ref([])
const showModal = ref(false)
const reportedUser = ref('')
const reportReason = ref('')
const submitting = ref(false)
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

function closeReportModal() {
  showModal.value = false
  reportedUser.value = ''
  reportReason.value = ''
}

async function submitReport() {
  const user = reportedUser.value.trim()
  const reason = reportReason.value.trim()

  if (!user || !reason) {
    showToast('请填写完整的举报信息')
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

  submitting.value = true

  try {
    const response = await api.post('/report/submit', {
      reportedUsername: user,
      reportReason: reason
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
    showToast('网络错误，请稍后重试')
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
