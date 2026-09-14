<template>
  <div class="feedback-center-page">
    <div class="feedback-center-container">
      <header class="feedback-center-header">
        <h1><i class="fas fa-comment-dots"></i> 意见反馈</h1>
        <div class="feedback-center-user">
          <i class="fas fa-user"></i> <span>{{ username }}</span>
        </div>
      </header>

      <div class="feedback-center-guidelines">
        <h3><i class="fas fa-info-circle"></i> 反馈须知</h3>
        <ul>
          <li>您的反馈将帮助我们改进平台和功能服务</li>
          <li>请尽可能详细地描述您遇到的问题或建议</li>
          <li>反馈被采纳后，您的反馈将会发布至采纳榜</li>
        </ul>
        <button class="feedback-center-adopted-link" @click="goToAdoptedFeedbacks">
          <i class="fas fa-trophy"></i> 查看官方采纳榜
        </button>
      </div>

      <div class="feedback-center-stats">
        <div class="feedback-center-stat-card">
          <h3>待处理反馈</h3>
          <div class="feedback-center-stat-value">{{ pendingCount }}</div>
        </div>
        <div class="feedback-center-stat-card">
          <h3>已采纳反馈</h3>
          <div class="feedback-center-stat-value">{{ acceptedCount }}</div>
        </div>
        <div class="feedback-center-stat-card">
          <h3>采纳率</h3>
          <div class="feedback-center-stat-value">{{ acceptanceRate }}%</div>
        </div>
      </div>

      <div class="feedback-center-info">
        <i class="fas fa-lightbulb"></i> <strong>温馨提示：</strong>您的优质反馈是我们前进的动力，感谢您的支持！
      </div>

      <div class="feedback-center-list">
        <h2>
          <i class="fas fa-clipboard-list"></i> 我的反馈记录
          <button class="feedback-center-new-btn" title="新建反馈" @click="openFeedbackModal">
            <i class="fas fa-plus"></i>
          </button>
        </h2>
        <div v-if="feedbacks.length === 0" class="feedback-center-empty">
          <i class="fas fa-inbox"></i>
          <p>暂无反馈记录</p>
        </div>
        <div
          v-for="feedback in feedbacks"
          :key="feedback.id"
          class="feedback-center-card"
        >
          <h3><i class="fas fa-comment"></i> 反馈内容</h3>
          <div class="feedback-center-status" :class="'feedback-center-status-' + getStatusClass(feedback.isAccepted)">
            <i :class="getStatusIcon(feedback.isAccepted)"></i> {{ getStatusText(feedback.isAccepted) }}
          </div>
          <p>{{ feedback.content }}</p>
          <p><strong><i class="fas fa-calendar-day"></i> 提交时间:</strong> {{ formatDate(feedback.feedbackTime) }}</p>
          <p v-if="feedback.adminComment"><strong><i class="fas fa-comment-dots"></i> 官方回复:</strong> {{ feedback.adminComment }}</p>
          <div v-if="feedback.isAccepted === null" class="feedback-center-actions">
            <button class="feedback-center-action-btn" @click="openEditFeedbackModal(feedback)">
              <i class="fas fa-edit"></i> 编辑
            </button>
            <button class="feedback-center-action-btn" @click="deleteFeedback(feedback.id)">
              <i class="fas fa-trash-alt"></i> 删除
            </button>
          </div>
        </div>
      </div>
    </div>

    <div class="feedback-center-overlay" :class="{ 'feedback-center-overlay-active': showModal }" @click.self="closeFeedbackModal">
      <div class="feedback-center-modal">
        <div class="feedback-center-modal-header">
          <div class="feedback-center-modal-title"><i class="fas fa-comment-medical"></i> 提交反馈</div>
          <div class="feedback-center-modal-close" @click="closeFeedbackModal">&times;</div>
        </div>
        <div class="feedback-center-info" style="margin-bottom:20px;">
          <i class="fas fa-info-circle"></i> 感谢您花时间提供反馈，这将帮助我们改进产品和服务。
        </div>
        <form @submit.prevent="submitFeedback">
          <div class="feedback-center-form-group">
            <label><i class="fas fa-comment-alt"></i> 反馈内容</label>
            <textarea
              v-model="feedbackContent"
              class="feedback-center-textarea"
              rows="11"
              required
              placeholder="请详细描述您的问题或建议..."
            ></textarea>
          </div>
          <div class="feedback-center-modal-footer">
            <button type="button" class="feedback-center-btn feedback-center-btn-secondary" @click="closeFeedbackModal">取消</button>
            <button type="submit" class="feedback-center-btn feedback-center-btn-primary" :disabled="submitting">
              <span v-if="submitting" class="feedback-center-spinner"></span>
              <i v-else class="fas fa-paper-plane"></i> {{ submitting ? '提交中...' : '提交反馈' }}
            </button>
          </div>
        </form>
      </div>
    </div>

    <div class="feedback-center-overlay" :class="{ 'feedback-center-overlay-active': showEditModal }" @click.self="closeEditFeedbackModal">
      <div class="feedback-center-modal">
        <div class="feedback-center-modal-header">
          <div class="feedback-center-modal-title"><i class="fas fa-edit"></i> 编辑反馈</div>
          <div class="feedback-center-modal-close" @click="closeEditFeedbackModal">&times;</div>
        </div>
        <form @submit.prevent="saveEditFeedback">
          <div class="feedback-center-form-group">
            <label><i class="fas fa-comment-alt"></i> 反馈内容</label>
            <textarea
              v-model="editFeedbackContent"
              class="feedback-center-textarea"
              rows="11"
              required
              placeholder="请详细描述您的问题或建议..."
            ></textarea>
          </div>
          <div class="feedback-center-modal-footer">
            <button type="button" class="feedback-center-btn feedback-center-btn-secondary" @click="closeEditFeedbackModal">取消</button>
            <button type="submit" class="feedback-center-btn feedback-center-btn-primary" :disabled="editSubmitting">
              <span v-if="editSubmitting" class="feedback-center-spinner"></span>
              <i v-else class="fas fa-save"></i> {{ editSubmitting ? '保存中...' : '保存修改' }}
            </button>
          </div>
        </form>
      </div>
    </div>

    <div class="feedback-center-toast" :class="{ 'feedback-center-toast-show': toastVisible }">
      <i class="fas fa-info-circle"></i> {{ toastMessage }}
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, inject } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'

const username = ref('')
const feedbacks = ref([])
const showModal = ref(false)
const showEditModal = ref(false)
const navigateTo = inject('navigateTo', null)
const feedbackContent = ref('')
const editFeedbackContent = ref('')
const editFeedbackId = ref(null)
const submitting = ref(false)
const editSubmitting = ref(false)
const toastVisible = ref(false)
const toastMessage = ref('')
let toastTimer = null

function goToAdoptedFeedbacks() {
  if (navigateTo) {
    navigateTo('adopted-feedbacks')
  }
}

const pendingCount = computed(() => feedbacks.value.filter(f => f.isAccepted === null).length)
const acceptedCount = computed(() => feedbacks.value.filter(f => f.isAccepted === true).length)
const acceptanceRate = computed(() => {
  const processed = feedbacks.value.filter(f => f.isAccepted !== null).length
  if (processed === 0) return 0
  const accepted = feedbacks.value.filter(f => f.isAccepted === true).length
  return Math.round((accepted / processed) * 100)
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

function getStatusClass(isAccepted) {
  if (isAccepted === true) return 'accepted'
  if (isAccepted === false) return 'rejected'
  return 'pending'
}

function getStatusText(isAccepted) {
  if (isAccepted === true) return '已采纳'
  if (isAccepted === false) return '未采纳'
  return '待处理'
}

function getStatusIcon(isAccepted) {
  if (isAccepted === true) return 'fas fa-check-circle'
  if (isAccepted === false) return 'fas fa-times-circle'
  return 'fas fa-hourglass-half'
}

async function loadFeedbacks() {
  try {
    const response = await api.get('/feedback/my-feedbacks')
    if (response.ok) {
      feedbacks.value = await response.json()
    } else {
      showToast('获取反馈列表失败，请稍后重试')
    }
  } catch (error) {
    console.error('获取反馈列表失败:', error)
    showToast('系统繁忙，请稍后重试')
  }
}

function openFeedbackModal() {
  showModal.value = true
}

function closeFeedbackModal() {
  showModal.value = false
  feedbackContent.value = ''
}

function openEditFeedbackModal(feedback) {
  editFeedbackId.value = feedback.id
  editFeedbackContent.value = feedback.content
  showEditModal.value = true
}

function closeEditFeedbackModal() {
  showEditModal.value = false
  editFeedbackId.value = null
  editFeedbackContent.value = ''
}

async function submitFeedback() {
  const content = feedbackContent.value.trim()

  if (!content) {
    showToast('请填写反馈内容')
    return
  }

  if (content.length < 20) {
    showToast('反馈内容需至少20个字符的描述')
    return
  }

  submitting.value = true

  try {
    const response = await api.post('/feedback/submit', { content })

    if (response.ok) {
      showToast('反馈已成功提交，感谢您的宝贵意见')
      closeFeedbackModal()
      await loadFeedbacks()
    } else {
      const error = await response.json()
      showToast(error.message || '提交失败，请检查信息后重试')
    }
  } catch (error) {
    console.error('反馈提交失败:', error)
    showToast('网络错误，请稍后重试')
  } finally {
    submitting.value = false
  }
}

async function saveEditFeedback() {
  const content = editFeedbackContent.value.trim()

  if (!content) {
    showToast('请填写反馈内容')
    return
  }

  if (content.length < 20) {
    showToast('反馈内容需至少20个字符的描述')
    return
  }

  editSubmitting.value = true

  try {
    const response = await api.post(`/feedback/update/${editFeedbackId.value}`, { content })

    if (response.ok) {
      showToast('反馈已成功更新')
      closeEditFeedbackModal()
      await loadFeedbacks()
    } else {
      const error = await response.json()
      showToast(error.message || '更新失败，请稍后重试')
    }
  } catch (error) {
    console.error('反馈更新失败:', error)
    showToast('网络错误，请稍后重试')
  } finally {
    editSubmitting.value = false
  }
}

async function deleteFeedback(feedbackId) {
  if (!confirm('确定要删除这条反馈吗？删除后无法恢复。')) {
    return
  }

  try {
    const response = await api.post(`/feedback/delete/${feedbackId}`)

    if (response.ok) {
      showToast('反馈已成功删除')
      await loadFeedbacks()
    } else {
      const error = await response.json()
      showToast(error.message || '删除失败，请稍后重试')
    }
  } catch (error) {
    console.error('删除反馈失败:', error)
    showToast('系统繁忙，请稍后重试')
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

  await loadFeedbacks()
})
</script>

<style scoped>
.feedback-center-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: #f5f7fa;
  overflow-y: auto;
  overflow-x: hidden;
}

.feedback-center-container {
  max-width: 1200px;
  width: 100%;
  margin: 0 auto;
  padding: 20px;
}

.feedback-center-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 20px 30px;
  margin-bottom: 30px;
  border-radius: 12px;
  background: linear-gradient(135deg, #4299e1 0%, #3182ce 100%);
  box-shadow: 0 4px 20px rgba(66, 153, 225, 0.2);
  color: #fff;
}

.feedback-center-header h1 {
  font-size: 1.75rem;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 10px;
}

.feedback-center-user {
  display: flex;
  align-items: center;
  gap: 12px;
  font-weight: 600;
  font-size: 0.95rem;
}

.feedback-center-guidelines {
  margin-bottom: 30px;
  background: #f8f9fa;
  border-radius: 12px;
  padding: 20px;
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.feedback-center-guidelines h3 {
  margin-bottom: 15px;
  color: #4299e1;
}

.feedback-center-guidelines ul {
  padding-left: 20px;
}

.feedback-center-guidelines li {
  margin-bottom: 8px;
  color: #4a5568;
  font-size: 0.95rem;
  line-height: 1.6;
}

.feedback-center-adopted-link {
  display: inline-block;
  margin-top: 20px;
  padding: 10px 20px;
  background: #48bb78;
  color: #fff;
  border: none;
  border-radius: 8px;
  font-weight: 600;
  font-size: 0.95rem;
  cursor: pointer;
  font-family: inherit;
  transition: all 0.3s;
  box-shadow: 0 2px 10px rgba(72, 187, 120, 0.3);
}

.feedback-center-adopted-link:hover {
  background: #38a169;
  transform: translateY(-2px);
  box-shadow: 0 5px 15px rgba(72, 187, 120, 0.4);
}

.feedback-center-adopted-link i {
  margin-right: 8px;
}

.feedback-center-stats {
  display: flex;
  gap: 15px;
  margin-bottom: 30px;
}

.feedback-center-stat-card {
  flex: 1;
  background: #fff;
  padding: 20px;
  border-radius: 12px;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.05);
  text-align: center;
  transition: all 0.3s ease;
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.feedback-center-stat-card:hover {
  transform: translateY(-5px);
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.1);
}

.feedback-center-stat-card h3 {
  font-size: 1rem;
  color: #718096;
  margin-bottom: 10px;
}

.feedback-center-stat-value {
  font-size: 1.8rem;
  font-weight: 700;
  color: #4299e1;
}

.feedback-center-info {
  background: #ebf8ff;
  border-left: 4px solid #4299e1;
  padding: 15px;
  margin-bottom: 20px;
  border-radius: 0 4px 4px 0;
  color: #4a5568;
  font-size: 0.95rem;
  animation: feedbackCenterFadeIn 0.5s ease-in-out;
}

@keyframes feedbackCenterFadeIn {
  from { opacity: 0; transform: translateX(-10px); }
  to { opacity: 1; transform: translateX(0); }
}

.feedback-center-list {
  background: #fff;
  padding: 30px;
  border-radius: 16px;
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.03);
  transition: all 0.4s cubic-bezier(0.25, 0.8, 0.25, 1);
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.feedback-center-list:hover {
  box-shadow: 0 15px 35px rgba(0, 0, 0, 0.08);
  transform: translateY(-3px);
}

.feedback-center-list h2 {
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

.feedback-center-new-btn {
  background: #4299e1;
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
  box-shadow: 0 2px 10px rgba(66, 153, 225, 0.3);
  animation: feedbackCenterPulse 2s infinite;
}

.feedback-center-new-btn:hover {
  background: #3182ce;
  transform: scale(1.1) rotate(90deg);
}

@keyframes feedbackCenterPulse {
  0% { transform: scale(1); }
  50% { transform: scale(1.05); }
  100% { transform: scale(1); }
}

.feedback-center-empty {
  text-align: center;
  padding: 60px 0;
  color: #718096;
  transition: all 0.3s;
}

.feedback-center-empty i {
  font-size: 60px;
  margin-bottom: 20px;
  opacity: 0.5;
  transition: all 0.3s;
}

.feedback-center-empty p {
  font-size: 1.1rem;
  margin-top: 15px;
}

.feedback-center-list:hover .feedback-center-empty i {
  opacity: 0.7;
  transform: scale(1.1);
}

.feedback-center-card {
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

.feedback-center-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 4px;
  height: 100%;
  background: #4299e1;
  transition: all 0.3s;
}

.feedback-center-card:hover {
  box-shadow: 0 10px 20px rgba(0, 0, 0, 0.08);
  transform: translateY(-5px);
  border-color: rgba(0, 0, 0, 0.1);
}

.feedback-center-card:hover::before {
  width: 6px;
}

.feedback-center-card h3 {
  color: #2d3748;
  margin-bottom: 18px;
  font-weight: 700;
  font-size: 1.15rem;
  display: flex;
  align-items: center;
  gap: 8px;
}

.feedback-center-card p {
  margin-bottom: 12px;
  color: #4a5568;
  font-size: 0.95rem;
  line-height: 1.7;
}

.feedback-center-card p strong {
  color: #2d3748;
  font-weight: 600;
}

.feedback-center-status {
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

.feedback-center-status-pending {
  background: #f6ad55;
  color: #7b341e;
}

.feedback-center-status-accepted {
  background: #48bb78;
  color: #f0fff4;
}

.feedback-center-status-rejected {
  background: #f56565;
  color: #fff;
}

.feedback-center-actions {
  margin-top: 15px;
}

.feedback-center-action-btn {
  background: #718096;
  color: #fff;
  padding: 8px 18px;
  border: none;
  border-radius: 20px;
  cursor: pointer;
  font-size: 0.85rem;
  margin-top: 15px;
  margin-right: 10px;
  font-weight: 500;
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.05);
  font-family: inherit;
}

.feedback-center-action-btn:hover {
  background: #4a5568;
  transform: translateY(-2px) scale(1.03);
  box-shadow: 0 4px 8px rgba(0, 0, 0, 0.1);
}

.feedback-center-action-btn i {
  margin-right: 6px;
}

.feedback-center-overlay {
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

.feedback-center-overlay-active {
  opacity: 1;
  display: flex;
}

.feedback-center-modal {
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

.feedback-center-overlay-active .feedback-center-modal {
  transform: translateY(0);
}

.feedback-center-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 25px;
  padding-bottom: 15px;
  border-bottom: 1px solid rgba(0, 0, 0, 0.05);
}

.feedback-center-modal-title {
  font-size: 1.4rem;
  font-weight: 700;
  color: #2d3748;
  display: flex;
  align-items: center;
  gap: 10px;
}

.feedback-center-modal-close {
  font-size: 28px;
  cursor: pointer;
  color: #718096;
  transition: transform 0.3s ease;
}

.feedback-center-modal-close:hover {
  transform: rotate(90deg);
}

.feedback-center-form-group {
  margin-bottom: 25px;
}

.feedback-center-form-group label {
  display: block;
  margin-bottom: 10px;
  font-weight: 600;
  color: #4a5568;
  font-size: 0.95rem;
}

.feedback-center-textarea {
  width: 100%;
  padding: 14px;
  border: 1px solid rgba(0, 0, 0, 0.1);
  border-radius: 10px;
  font-size: 1rem;
  transition: all 0.3s cubic-bezier(0.4, 0, 0.2, 1);
  background: #f8fafc;
  resize: vertical;
  min-height: 120px;
  font-family: inherit;
  box-sizing: border-box;
}

.feedback-center-textarea:focus {
  outline: none;
  border-color: #4299e1;
  box-shadow: 0 0 0 3px rgba(66, 153, 225, 0.1);
  background: #fff;
}

.feedback-center-modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: 12px;
  margin-top: 25px;
  padding-top: 20px;
  border-top: 1px solid rgba(0, 0, 0, 0.05);
}

.feedback-center-btn {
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

.feedback-center-btn-primary {
  background: #4299e1;
  color: #fff;
  box-shadow: 0 2px 10px rgba(66, 153, 225, 0.3);
}

.feedback-center-btn-primary:hover:not(:disabled) {
  background: #3182ce;
  transform: translateY(-2px);
  box-shadow: 0 5px 15px rgba(66, 153, 225, 0.4);
}

.feedback-center-btn-primary:disabled {
  opacity: 0.7;
  cursor: not-allowed;
}

.feedback-center-btn-secondary {
  background: #718096;
  color: #fff;
}

.feedback-center-btn-secondary:hover {
  background: #4a5568;
  transform: translateY(-2px);
}

.feedback-center-spinner {
  display: inline-block;
  width: 20px;
  height: 20px;
  border: 3px solid rgba(255, 255, 255, 0.3);
  border-radius: 50%;
  border-top-color: #fff;
  animation: feedbackCenterSpin 1s ease-in-out infinite;
  margin-right: 10px;
}

@keyframes feedbackCenterSpin {
  to { transform: rotate(360deg); }
}

.feedback-center-toast {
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

.feedback-center-toast-show {
  visibility: visible;
  opacity: 1;
  transform: translate(-50%, -15px);
}

@media (max-width: 768px) {
  .feedback-center-container {
    padding: 15px;
  }

  .feedback-center-header {
    padding: 15px 20px;
    margin-bottom: 20px;
  }

  .feedback-center-header h1 {
    font-size: 1.4rem;
  }

  .feedback-center-list {
    padding: 20px;
  }

  .feedback-center-card {
    padding: 20px;
  }

  .feedback-center-modal {
    padding: 25px 20px;
  }

  .feedback-center-btn {
    padding: 10px 18px;
  }

  .feedback-center-stats {
    flex-direction: column;
  }

  .feedback-center-stat-card {
    padding: 15px;
  }
}
</style>