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
        <div class="report-center-warning" style="margin-bottom:20px;">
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
              placeholder="请输入被举报用户名"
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

const username = ref('')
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

  if (user === username.value) {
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

  try {
    const response = await api.get('/profile')
    if (response.ok) {
      const profile = await response.json()
      username.value = profile.username
    }
  } catch (error) {
    console.error('获取用户信息失败:', error)
  }

  await loadReports()
})
</script>

<style scoped>
.report-center-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: #f5f7fa;
  overflow-y: auto;
  overflow-x: hidden;
}

.report-center-container {
  max-width: 1200px;
  width: 100%;
  margin: 0 auto;
  padding: 20px;
}

.report-center-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 20px 30px;
  margin-bottom: 30px;
  border-radius: 12px;
  background: linear-gradient(135deg, #e53e3e 0%, #c53030 100%);
  box-shadow: 0 4px 20px rgba(229, 62, 62, 0.2);
  color: #fff;
}

.report-center-header h1 {
  font-size: 1.75rem;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 10px;
}

.report-center-user {
  display: flex;
  align-items: center;
  gap: 12px;
  font-weight: 600;
  font-size: 0.95rem;
}

.report-center-guidelines {
  margin-bottom: 30px;
  background: #f8f9fa;
  border-radius: 12px;
  padding: 20px;
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.report-center-guidelines h3 {
  margin-bottom: 15px;
  color: #e53e3e;
}

.report-center-guidelines ul {
  padding-left: 20px;
}

.report-center-guidelines li {
  margin-bottom: 8px;
  color: #4a5568;
  font-size: 0.95rem;
  line-height: 1.6;
}

.report-center-stats {
  display: flex;
  gap: 15px;
  margin-bottom: 30px;
}

.report-center-stat-card {
  flex: 1;
  background: #fff;
  padding: 20px;
  border-radius: 12px;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.05);
  text-align: center;
  transition: all 0.3s ease;
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.report-center-stat-card:hover {
  transform: translateY(-5px);
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.1);
}

.report-center-stat-card h3 {
  font-size: 1rem;
  color: #718096;
  margin-bottom: 10px;
}

.report-center-stat-value {
  font-size: 1.8rem;
  font-weight: 700;
  color: #e53e3e;
}

.report-center-warning {
  background: #fff8e1;
  border-left: 4px solid #ffc107;
  padding: 15px;
  margin-bottom: 20px;
  border-radius: 0 4px 4px 0;
  color: #4a5568;
  font-size: 0.95rem;
  animation: reportCenterFadeIn 0.5s ease-in-out;
}

@keyframes reportCenterFadeIn {
  from { opacity: 0; transform: translateX(-10px); }
  to { opacity: 1; transform: translateX(0); }
}

.report-center-list {
  background: #fff;
  padding: 30px;
  border-radius: 16px;
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.03);
  transition: all 0.4s cubic-bezier(0.25, 0.8, 0.25, 1);
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.report-center-list:hover {
  box-shadow: 0 15px 35px rgba(0, 0, 0, 0.08);
  transform: translateY(-3px);
}

.report-center-list h2 {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 25px;
  color: #2d3748;
  font-weight: 700;
  font-size: 1.4rem;
  padding-bottom: 10px;
  border-bottom: 1px solid rgba(0, 0, 0, 0.05);
}

.report-center-new-btn {
  background: #e53e3e;
  color: #fff;
  border: none;
  border-radius: 50%;
  width: 40px;
  height: 40px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  box-shadow: 0 2px 10px rgba(229, 62, 62, 0.3);
  animation: reportCenterPulse 2s infinite;
}

.report-center-new-btn:hover {
  background: #c53030;
  transform: scale(1.1) rotate(90deg);
}

@keyframes reportCenterPulse {
  0% { transform: scale(1); }
  50% { transform: scale(1.05); }
  100% { transform: scale(1); }
}

.report-center-empty {
  text-align: center;
  padding: 60px 0;
  color: #718096;
  transition: all 0.3s;
}

.report-center-empty i {
  font-size: 60px;
  margin-bottom: 20px;
  opacity: 0.5;
  transition: all 0.3s;
}

.report-center-empty p {
  font-size: 1.1rem;
  margin-top: 15px;
}

.report-center-list:hover .report-center-empty i {
  opacity: 0.7;
  transform: scale(1.1);
}

.report-center-card {
  border: 1px solid rgba(0, 0, 0, 0.05);
  border-radius: 12px;
  padding: 25px;
  margin-bottom: 25px;
  position: relative;
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  background: #fff;
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.02);
  overflow: hidden;
}

.report-center-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 4px;
  height: 100%;
  background: #e53e3e;
  transition: all 0.3s;
}

.report-center-card:hover {
  box-shadow: 0 10px 20px rgba(0, 0, 0, 0.08);
  transform: translateY(-5px);
  border-color: rgba(0, 0, 0, 0.1);
}

.report-center-card:hover::before {
  width: 6px;
}

.report-center-card h3 {
  color: #2d3748;
  margin-bottom: 18px;
  font-weight: 700;
  font-size: 1.15rem;
  display: flex;
  align-items: center;
  gap: 8px;
}

.report-center-card p {
  margin-bottom: 12px;
  color: #4a5568;
  font-size: 0.95rem;
  line-height: 1.7;
}

.report-center-card p strong {
  color: #2d3748;
  font-weight: 600;
}

.report-center-status {
  position: absolute;
  top: 25px;
  right: 25px;
  padding: 6px 15px;
  border-radius: 20px;
  font-size: 0.8rem;
  font-weight: 600;
  text-transform: uppercase;
  letter-spacing: 0.5px;
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.05);
}

.report-center-status-pending {
  background: #f6ad55;
  color: #7b341e;
}

.report-center-status-processed {
  background: #48bb78;
  color: #f0fff4;
}

.report-center-status-rejected {
  background: #f56565;
  color: #fff;
}

.report-center-status-withdrawn {
  background: #a0aec0;
  color: #fff;
}

.report-center-withdraw-btn {
  background: #718096;
  color: #fff;
  padding: 8px 18px;
  border: none;
  border-radius: 20px;
  cursor: pointer;
  font-size: 0.85rem;
  margin-top: 15px;
  font-weight: 500;
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.05);
}

.report-center-withdraw-btn:hover {
  background: #4a5568;
  transform: translateY(-2px) scale(1.03);
  box-shadow: 0 4px 8px rgba(0, 0, 0, 0.1);
}

.report-center-overlay {
  display: none;
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(0, 0, 0, 0.5);
  z-index: 1000;
  overflow-y: auto;
  padding: 20px 0;
  opacity: 0;
  transition: opacity 0.3s ease;
}

.report-center-overlay-active {
  opacity: 1;
  display: flex;
}

.report-center-modal {
  background: #fff;
  border-radius: 16px;
  width: 500px;
  max-width: 90%;
  max-height: 80vh;
  padding: 30px;
  box-shadow: 0 15px 50px rgba(0, 0, 0, 0.2);
  margin: auto;
  overflow-y: auto;
  transform: translateY(20px);
  transition: transform 0.3s ease;
}

.report-center-overlay-active .report-center-modal {
  transform: translateY(0);
}

.report-center-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 25px;
  padding-bottom: 15px;
  border-bottom: 1px solid rgba(0, 0, 0, 0.05);
}

.report-center-modal-title {
  font-size: 1.4rem;
  font-weight: 700;
  color: #2d3748;
  display: flex;
  align-items: center;
  gap: 10px;
}

.report-center-modal-close {
  font-size: 28px;
  cursor: pointer;
  color: #718096;
  transition: transform 0.3s ease;
}

.report-center-modal-close:hover {
  transform: rotate(90deg);
}

.report-center-form-group {
  margin-bottom: 25px;
}

.report-center-form-group label {
  display: block;
  margin-bottom: 10px;
  font-weight: 600;
  color: #4a5568;
  font-size: 0.95rem;
}

.report-center-input,
.report-center-textarea {
  width: 100%;
  padding: 14px;
  border: 1px solid rgba(0, 0, 0, 0.1);
  border-radius: 10px;
  font-size: 1rem;
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  background: #f8fafc;
  font-family: inherit;
  box-sizing: border-box;
}

.report-center-input:focus,
.report-center-textarea:focus {
  outline: none;
  border-color: #e53e3e;
  box-shadow: 0 0 0 3px rgba(229, 62, 62, 0.1);
  background: #fff;
}

.report-center-textarea {
  resize: vertical;
  min-height: 120px;
}

.report-center-modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  margin-top: 25px;
  padding-top: 20px;
  border-top: 1px solid rgba(0, 0, 0, 0.05);
}

.report-center-btn {
  padding: 12px 24px;
  border: none;
  border-radius: 10px;
  cursor: pointer;
  font-size: 1rem;
  font-weight: 600;
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  display: inline-flex;
  align-items: center;
  gap: 8px;
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.05);
  font-family: inherit;
}

.report-center-btn-primary {
  background: #e53e3e;
  color: #fff;
  box-shadow: 0 2px 10px rgba(229, 62, 62, 0.3);
}

.report-center-btn-primary:hover:not(:disabled) {
  background: #c53030;
  transform: translateY(-2px);
  box-shadow: 0 5px 15px rgba(229, 62, 62, 0.4);
}

.report-center-btn-primary:disabled {
  opacity: 0.7;
  cursor: not-allowed;
}

.report-center-btn-secondary {
  background: #718096;
  color: #fff;
}

.report-center-btn-secondary:hover {
  background: #4a5568;
  transform: translateY(-2px);
}

.report-center-spinner {
  display: inline-block;
  width: 20px;
  height: 20px;
  border: 3px solid rgba(255, 255, 255, 0.3);
  border-radius: 50%;
  border-top-color: #fff;
  animation: reportCenterSpin 1s ease-in-out infinite;
  margin-right: 10px;
}

@keyframes reportCenterSpin {
  to { transform: rotate(360deg); }
}

.report-center-toast {
  visibility: hidden;
  min-width: 280px;
  background: #2d3748;
  color: #fff;
  text-align: center;
  border-radius: 10px;
  padding: 16px;
  position: fixed;
  z-index: 2000;
  left: 50%;
  bottom: 30px;
  transform: translateX(-50%);
  opacity: 0;
  transition: all 0.4s cubic-bezier(0.68, -0.55, 0.265, 1.55);
  box-shadow: 0 10px 25px rgba(0, 0, 0, 0.15);
}

.report-center-toast-show {
  visibility: visible;
  opacity: 1;
  transform: translate(-50%, -15px);
}

@media (max-width: 768px) {
  .report-center-container {
    padding: 15px;
  }

  .report-center-header {
    padding: 15px 20px;
    margin-bottom: 20px;
  }

  .report-center-header h1 {
    font-size: 1.4rem;
  }

  .report-center-list {
    padding: 20px;
  }

  .report-center-card {
    padding: 20px;
  }

  .report-center-modal {
    padding: 25px 20px;
  }

  .report-center-btn {
    padding: 10px 18px;
  }

  .report-center-stats {
    flex-direction: column;
  }

  .report-center-stat-card {
    padding: 15px;
  }
}
</style>