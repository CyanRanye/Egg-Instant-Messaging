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
            <button class="feedback-center-action-btn danger" @click="deleteFeedback(feedback.id)">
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
        <div class="feedback-center-info">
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
      // 顶部展示昵称；页面内部仍用账户号做数据比对
      username.value = profile.nickname || profile.username
    }
  } catch (error) {
    console.error('获取用户信息失败:', error)
  }

  await loadFeedbacks()
})
</script>

<style scoped>
.feedback-center-page {
  --fb-bg: #f0f2f5;
  --fb-panel: #ffffff;
  --fb-border: #e8eaed;
  --fb-border-soft: #f1f3f4;
  --fb-text: #1a1a1a;
  --fb-text-2: #5f6368;
  --fb-text-3: #9aa0a6;
  --fb-accent: #1a73e8;
  --fb-accent-hover: #1765cc;
  --fb-accent-soft: #e8f0fe;
  --fb-danger: #d93025;
  --fb-danger-soft: #fce8e6;
  --fb-warn: #f9ab00;
  --fb-warn-soft: #fef7e0;
  --fb-ok: #34a853;
  --fb-ok-soft: #e6f4ea;
  --fb-hover: #f5f6f8;
  --fb-radius: 10px;

  display: flex;
  flex-direction: column;
  height: 100%;
  background: var(--fb-bg);
  overflow: hidden;
  position: relative;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
  color: var(--fb-text);
}

/* 内容滚动容器（页面根节点作为弹窗/提示的定位基准） */
.feedback-center-container {
  flex: 1;
  overflow-y: auto;
  max-width: 1100px;
  width: 100%;
  margin: 0 auto;
  padding: 24px;
}

/* ==================== 顶部标题 ==================== */
.feedback-center-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 16px;
  padding: 16px 20px;
  margin-bottom: 16px;
  border-radius: var(--fb-radius);
  background: var(--fb-panel);
  border: 1px solid var(--fb-border-soft);
}

.feedback-center-header h1 {
  font-size: 17px;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 10px;
  color: var(--fb-text);
  margin: 0;
}

.feedback-center-header h1 i {
  color: var(--fb-accent);
}

.feedback-center-user {
  display: flex;
  align-items: center;
  gap: 8px;
  font-weight: 500;
  font-size: 13px;
  color: var(--fb-text-2);
}

/* ==================== 反馈须知 ==================== */
.feedback-center-guidelines {
  margin-bottom: 16px;
  background: var(--fb-panel);
  border-radius: var(--fb-radius);
  padding: 18px 20px;
  border: 1px solid var(--fb-border-soft);
}

.feedback-center-guidelines h3 {
  margin-bottom: 12px;
  color: var(--fb-accent);
  font-size: 14px;
  font-weight: 600;
  display: flex;
  align-items: center;
  gap: 8px;
}

.feedback-center-guidelines ul {
  padding-left: 20px;
}

.feedback-center-guidelines li {
  margin-bottom: 6px;
  color: var(--fb-text-2);
  font-size: 13px;
  line-height: 1.7;
}

.feedback-center-adopted-link {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-top: 14px;
  padding: 8px 16px;
  background: var(--fb-accent-soft);
  color: var(--fb-accent);
  border: 1px solid #d2e3fc;
  border-radius: 8px;
  font-weight: 600;
  font-size: 13px;
  cursor: pointer;
  font-family: inherit;
  transition: background 0.18s ease;
}

.feedback-center-adopted-link:hover {
  background: #d2e3fc;
}

/* ==================== 统计卡片 ==================== */
.feedback-center-stats {
  display: flex;
  gap: 12px;
  margin-bottom: 16px;
}

.feedback-center-stat-card {
  flex: 1;
  background: var(--fb-panel);
  padding: 18px;
  border-radius: var(--fb-radius);
  text-align: center;
  border: 1px solid var(--fb-border-soft);
  transition: border-color 0.18s ease;
}

.feedback-center-stat-card:hover {
  border-color: #dadce0;
}

.feedback-center-stat-card h3 {
  font-size: 13px;
  color: var(--fb-text-2);
  margin-bottom: 8px;
  font-weight: 500;
}

.feedback-center-stat-value {
  font-size: 26px;
  font-weight: 700;
  color: var(--fb-accent);
  line-height: 1.2;
}

/* ==================== 信息条 ==================== */
.feedback-center-info {
  background: var(--fb-accent-soft);
  border: 1px solid #d2e3fc;
  border-left: 3px solid var(--fb-accent);
  padding: 12px 16px;
  margin-bottom: 16px;
  border-radius: var(--fb-radius);
  color: #10458a;
  font-size: 13px;
  line-height: 1.7;
  animation: feedbackCenterFadeIn 0.3s ease-out;
}

@keyframes feedbackCenterFadeIn {
  from { opacity: 0; transform: translateX(-6px); }
  to { opacity: 1; transform: translateX(0); }
}

/* ==================== 反馈记录 ==================== */
.feedback-center-list {
  background: var(--fb-panel);
  padding: 20px;
  border-radius: var(--fb-radius);
  border: 1px solid var(--fb-border-soft);
}

.feedback-center-list h2 {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin: 0 0 18px;
  color: var(--fb-text);
  font-weight: 700;
  font-size: 15px;
  padding-bottom: 12px;
  border-bottom: 1px solid var(--fb-border-soft);
}

.feedback-center-list h2 > i {
  color: var(--fb-accent);
}

.feedback-center-new-btn {
  background: var(--fb-accent);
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

.feedback-center-new-btn:hover {
  background: var(--fb-accent-hover);
}

.feedback-center-empty {
  text-align: center;
  padding: 56px 0;
  color: var(--fb-text-3);
}

.feedback-center-empty i {
  font-size: 44px;
  margin-bottom: 14px;
  display: block;
  color: #dadce0;
}

.feedback-center-empty p {
  font-size: 14px;
  margin: 0;
}

.feedback-center-card {
  border: 1px solid var(--fb-border-soft);
  border-radius: var(--fb-radius);
  padding: 18px 20px;
  margin-bottom: 12px;
  position: relative;
  background: var(--fb-panel);
  overflow: hidden;
  transition: border-color 0.18s ease;
}

.feedback-center-card:hover {
  border-color: #dadce0;
}

.feedback-center-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 3px;
  height: 100%;
  background: var(--fb-accent);
}

.feedback-center-card h3 {
  color: var(--fb-text);
  margin-bottom: 14px;
  font-weight: 600;
  font-size: 14px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.feedback-center-card p {
  margin-bottom: 8px;
  color: var(--fb-text-2);
  font-size: 13px;
  line-height: 1.7;
}

.feedback-center-card p strong {
  color: var(--fb-text);
  font-weight: 600;
}

/* ==================== 状态徽标 ==================== */
.feedback-center-status {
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

.feedback-center-status-pending {
  background: var(--fb-warn-soft);
  color: #b06000;
}

.feedback-center-status-accepted {
  background: var(--fb-ok-soft);
  color: #137333;
}

.feedback-center-status-rejected {
  background: var(--fb-hover);
  color: var(--fb-text-2);
}

/* ==================== 行内操作 ==================== */
.feedback-center-actions {
  margin-top: 14px;
  display: flex;
  gap: 8px;
}

.feedback-center-action-btn {
  background: var(--fb-panel);
  color: var(--fb-text-2);
  border: 1px solid var(--fb-border);
  padding: 6px 14px;
  border-radius: 8px;
  cursor: pointer;
  font-size: 12px;
  font-weight: 500;
  font-family: inherit;
  transition: all 0.18s ease;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.feedback-center-action-btn:hover {
  background: var(--fb-hover);
  color: var(--fb-text);
}

.feedback-center-action-btn.danger {
  color: var(--fb-danger);
}

.feedback-center-action-btn.danger:hover {
  background: var(--fb-danger-soft);
  border-color: #f6c7c3;
}

/* ==================== 弹窗（蒙层限制在本页内） ==================== */
.feedback-center-overlay {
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

.feedback-center-overlay-active {
  opacity: 1;
  display: flex;
}

.feedback-center-modal {
  background: var(--fb-panel);
  border: 1px solid var(--fb-border);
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

.feedback-center-overlay-active .feedback-center-modal {
  transform: translateY(0);
}

.feedback-center-modal .feedback-center-info {
  margin-bottom: 20px;
}

.feedback-center-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--fb-border-soft);
}

.feedback-center-modal-title {
  font-size: 15px;
  font-weight: 600;
  color: var(--fb-text);
  display: flex;
  align-items: center;
  gap: 8px;
}

.feedback-center-modal-title i {
  color: var(--fb-accent);
}

.feedback-center-modal-close {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  line-height: 1;
  cursor: pointer;
  color: var(--fb-text-2);
  transition: all 0.18s ease;
  flex-shrink: 0;
}

.feedback-center-modal-close:hover {
  background: var(--fb-hover);
  color: var(--fb-text);
}

.feedback-center-form-group {
  margin-bottom: 18px;
}

.feedback-center-form-group label {
  display: block;
  margin-bottom: 6px;
  font-weight: 500;
  color: var(--fb-text-2);
  font-size: 13px;
}

.feedback-center-textarea {
  width: 100%;
  padding: 10px 14px;
  border: 1px solid var(--fb-border);
  border-radius: 8px;
  font-size: 14px;
  font-family: inherit;
  transition: all 0.18s ease;
  background: var(--fb-bg);
  color: var(--fb-text);
  resize: vertical;
  min-height: 120px;
  line-height: 1.6;
  box-sizing: border-box;
}

.feedback-center-textarea:focus {
  outline: none;
  border-color: var(--fb-accent);
  box-shadow: 0 0 0 3px var(--fb-accent-soft);
  background: var(--fb-panel);
}

.feedback-center-textarea::placeholder {
  color: var(--fb-text-3);
}

.feedback-center-modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 20px;
  padding-top: 16px;
  border-top: 1px solid var(--fb-border-soft);
}

.feedback-center-btn {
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

.feedback-center-btn-primary {
  background: var(--fb-accent);
  color: #fff;
}

.feedback-center-btn-primary:hover:not(:disabled) {
  background: var(--fb-accent-hover);
}

.feedback-center-btn-primary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.feedback-center-btn-secondary {
  background: var(--fb-panel);
  color: var(--fb-text-2);
  border-color: var(--fb-border);
}

.feedback-center-btn-secondary:hover {
  background: var(--fb-hover);
  color: var(--fb-text);
}

.feedback-center-spinner {
  display: inline-block;
  width: 14px;
  height: 14px;
  border: 2px solid rgba(255, 255, 255, 0.35);
  border-radius: 50%;
  border-top-color: #fff;
  animation: feedbackCenterSpin 0.8s linear infinite;
}

@keyframes feedbackCenterSpin {
  to { transform: rotate(360deg); }
}

/* ==================== Toast ==================== */
.feedback-center-toast {
  position: absolute;
  left: 50%;
  bottom: 24px;
  transform: translate(-50%, 8px);
  z-index: 200;
  background: var(--fb-panel);
  border: 1px solid var(--fb-border);
  color: var(--fb-text);
  font-size: 13px;
  padding: 10px 18px;
  border-radius: 8px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.24s ease, transform 0.24s ease, visibility 0.24s ease;
  white-space: nowrap;
  max-width: 90%;
  display: flex;
  align-items: center;
  gap: 8px;
}

.feedback-center-toast i {
  color: var(--fb-accent);
  flex-shrink: 0;
}

.feedback-center-toast-show {
  visibility: visible;
  opacity: 1;
  transform: translate(-50%, 0);
}

/* ==================== 滚动条 ==================== */
.feedback-center-container::-webkit-scrollbar,
.feedback-center-modal::-webkit-scrollbar,
.feedback-center-overlay::-webkit-scrollbar {
  width: 8px;
}

.feedback-center-container::-webkit-scrollbar-thumb,
.feedback-center-modal::-webkit-scrollbar-thumb,
.feedback-center-overlay::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.feedback-center-container::-webkit-scrollbar-thumb:hover,
.feedback-center-modal::-webkit-scrollbar-thumb:hover,
.feedback-center-overlay::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.feedback-center-container::-webkit-scrollbar-track,
.feedback-center-modal::-webkit-scrollbar-track,
.feedback-center-overlay::-webkit-scrollbar-track {
  background: transparent;
}

@media (max-width: 768px) {
  .feedback-center-container {
    padding: 16px;
  }

  .feedback-center-header {
    padding: 14px 16px;
    flex-direction: column;
    align-items: flex-start;
    gap: 8px;
  }

  .feedback-center-list {
    padding: 16px;
  }

  .feedback-center-card {
    padding: 16px;
  }

  .feedback-center-stats {
    flex-direction: column;
  }

  .feedback-center-stat-card {
    padding: 14px;
  }

  .feedback-center-status {
    position: static;
    margin-bottom: 10px;
    display: inline-flex;
  }
}
</style>
