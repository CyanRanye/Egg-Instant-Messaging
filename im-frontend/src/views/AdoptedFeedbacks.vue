<template>
  <div class="adopted-feedbacks-page">
    <div class="adopted-feedbacks-container">
      <button class="adopted-feedbacks-back-btn" @click="goBack">
        <i class="fas fa-arrow-left"></i> 返回反馈中心
      </button>

      <header class="adopted-feedbacks-header">
        <h1><i class="fas fa-trophy"></i> 官方采纳榜</h1>
        <div class="adopted-feedbacks-user">
          <i class="fas fa-star"></i> <span>优质反馈展示</span>
        </div>
      </header>

      <div class="adopted-feedbacks-stats">
        <div class="adopted-feedbacks-stat-card">
          <h3>总采纳反馈</h3>
          <div class="adopted-feedbacks-stat-value">{{ totalCount }}</div>
        </div>
        <div class="adopted-feedbacks-stat-card">
          <h3>最佳用户</h3>
          <div class="adopted-feedbacks-stat-value">{{ topUser }}</div>
        </div>
      </div>

      <div class="adopted-feedbacks-list">
        <h2><i class="fas fa-award"></i> 已采纳的优质反馈</h2>
        <div v-if="feedbacks.length === 0" class="adopted-feedbacks-empty">
          <i class="fas fa-trophy"></i>
          <p>暂无采纳反馈</p>
        </div>
        <div
          v-for="feedback in feedbacks"
          :key="feedback.id"
          class="adopted-feedbacks-card"
        >
          <div class="adopted-feedbacks-status"><i class="fas fa-check-circle"></i> 已采纳</div>
          <h3>
            <i class="fas fa-comment"></i> 优质反馈
            <span class="adopted-feedbacks-badge adopted-feedbacks-badge-user">
              <i class="fas fa-user"></i> {{ feedback.nickname || feedback.username }}
            </span>
          </h3>
          <p>{{ feedback.content }}</p>
          <p><strong><i class="fas fa-comment-dots"></i> 官方回复:</strong> {{ feedback.adminComment }}</p>
          <p>
            <strong><i class="fas fa-calendar-day"></i> 反馈时间:</strong>
            {{ formatDate(feedback.feedbackTime) }}
            <span class="adopted-feedbacks-badge adopted-feedbacks-badge-date">{{ timeAgo(feedback.feedbackTime) }}</span>
          </p>
        </div>
      </div>
    </div>

    <div class="adopted-feedbacks-toast" :class="{ 'adopted-feedbacks-toast-show': toastVisible }">
      <i class="fas fa-info-circle"></i> {{ toastMessage }}
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, inject } from 'vue'
import { api } from '@/js/common/api-client.js'

const navigateTo = inject('navigateTo', null)

const feedbacks = ref([])
const toastVisible = ref(false)
const toastMessage = ref('')
let toastTimer = null

const sortedFeedbacks = computed(() => {
  return [...feedbacks.value].sort((a, b) => new Date(b.feedbackTime) - new Date(a.feedbackTime))
})

const totalCount = computed(() => feedbacks.value.length)

const topUser = computed(() => {
  if (feedbacks.value.length === 0) return '-'
  const userCounts = {}
  feedbacks.value.forEach(f => {
    userCounts[f.username] = (userCounts[f.username] || 0) + 1
  })
  return Object.entries(userCounts).sort((a, b) => b[1] - a[1])[0][0]
})

function goBack() {
  if (navigateTo) {
    navigateTo('feedback-center')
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

function timeAgo(dateString) {
  const date = new Date(dateString)
  const now = new Date()
  const diffInSeconds = Math.floor((now - date) / 1000)

  if (diffInSeconds < 60) return '刚刚'
  if (diffInSeconds < 3600) return `${Math.floor(diffInSeconds / 60)}分钟前`
  if (diffInSeconds < 86400) return `${Math.floor(diffInSeconds / 3600)}小时前`
  if (diffInSeconds < 2592000) return `${Math.floor(diffInSeconds / 86400)}天前`
  if (diffInSeconds < 31536000) return `${Math.floor(diffInSeconds / 2592000)}个月前`
  return `${Math.floor(diffInSeconds / 31536000)}年前`
}

async function loadAdoptedFeedbacks() {
  try {
    const response = await api.get('/feedback/user/accepted')
    if (response.ok) {
      feedbacks.value = await response.json()
    } else {
      const error = await response.json()
      showToast(error.message || '获取采纳榜失败，请稍后重试')
    }
  } catch (error) {
    console.error('获取采纳榜失败:', error)
    showToast('系统繁忙，请稍后重试')
  }
}

onMounted(() => {
  loadAdoptedFeedbacks()
})
</script>

<style scoped>
.adopted-feedbacks-page {
  display: flex;
  flex-direction: column;
  height: 100%;
  background: #f5f7fa;
  overflow-y: auto;
  overflow-x: hidden;
}

.adopted-feedbacks-container {
  max-width: 1200px;
  width: 100%;
  margin: 0 auto;
  padding: 20px;
}

.adopted-feedbacks-back-btn {
  display: inline-flex;
  align-items: center;
  padding: 10px 20px;
  background: #4299e1;
  color: #fff;
  border: none;
  border-radius: 8px;
  font-weight: 600;
  font-size: 0.95rem;
  cursor: pointer;
  transition: all 0.3s;
  box-shadow: 0 2px 10px rgba(66, 153, 225, 0.3);
  margin-bottom: 20px;
  font-family: inherit;
}

.adopted-feedbacks-back-btn:hover {
  background: #3182ce;
  transform: translateY(-2px);
  box-shadow: 0 5px 15px rgba(66, 153, 225, 0.4);
}

.adopted-feedbacks-back-btn i {
  margin-right: 8px;
}

.adopted-feedbacks-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 20px 30px;
  margin-bottom: 30px;
  border-radius: 12px;
  background: linear-gradient(135deg, #48bb78 0%, #38a169 100%);
  box-shadow: 0 4px 20px rgba(72, 187, 120, 0.2);
  color: #fff;
}

.adopted-feedbacks-header h1 {
  font-size: 1.75rem;
  font-weight: 700;
  display: flex;
  align-items: center;
  gap: 10px;
}

.adopted-feedbacks-user {
  display: flex;
  align-items: center;
  gap: 12px;
  font-weight: 600;
  font-size: 0.95rem;
}

.adopted-feedbacks-stats {
  display: flex;
  gap: 15px;
  margin-bottom: 30px;
}

.adopted-feedbacks-stat-card {
  flex: 1;
  background: #fff;
  padding: 20px;
  border-radius: 12px;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.05);
  text-align: center;
  transition: all 0.3s ease;
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.adopted-feedbacks-stat-card:hover {
  transform: translateY(-5px);
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.1);
}

.adopted-feedbacks-stat-card h3 {
  font-size: 1rem;
  color: #718096;
  margin-bottom: 10px;
}

.adopted-feedbacks-stat-value {
  font-size: 1.8rem;
  font-weight: 700;
  color: #48bb78;
}

.adopted-feedbacks-list {
  background: #fff;
  padding: 30px;
  border-radius: 16px;
  box-shadow: 0 10px 30px rgba(0, 0, 0, 0.03);
  transition: all 0.4s cubic-bezier(0.25, 0.8, 0.25, 1);
  border: 1px solid rgba(0, 0, 0, 0.05);
}

.adopted-feedbacks-list:hover {
  box-shadow: 0 15px 35px rgba(0, 0, 0, 0.08);
  transform: translateY(-3px);
}

.adopted-feedbacks-list h2 {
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

.adopted-feedbacks-empty {
  text-align: center;
  padding: 60px 0;
  color: #718096;
  transition: all 0.3s;
}

.adopted-feedbacks-empty i {
  font-size: 60px;
  margin-bottom: 20px;
  opacity: 0.5;
  transition: all 0.3s;
}

.adopted-feedbacks-empty p {
  font-size: 1.1rem;
  margin-top: 15px;
}

.adopted-feedbacks-list:hover .adopted-feedbacks-empty i {
  opacity: 0.7;
  transform: scale(1.1);
}

.adopted-feedbacks-card {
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

.adopted-feedbacks-card::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  width: 4px;
  height: 100%;
  background: #48bb78;
  transition: all 0.3s;
}

.adopted-feedbacks-card:hover {
  box-shadow: 0 10px 20px rgba(0, 0, 0, 0.08);
  transform: translateY(-5px);
  border-color: rgba(0, 0, 0, 0.1);
}

.adopted-feedbacks-card:hover::before {
  width: 6px;
}

.adopted-feedbacks-card h3 {
  color: #2d3748;
  margin-bottom: 18px;
  font-weight: 700;
  font-size: 1.15rem;
  display: flex;
  align-items: center;
  gap: 8px;
}

.adopted-feedbacks-card p {
  margin-bottom: 12px;
  color: #4a5568;
  font-size: 0.95rem;
  line-height: 1.7;
}

.adopted-feedbacks-card p strong {
  color: #2d3748;
  font-weight: 600;
}

.adopted-feedbacks-status {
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
  background: #48bb78;
  color: #f0fff4;
}

.adopted-feedbacks-badge {
  display: inline-block;
  padding: 3px 10px;
  border-radius: 20px;
  font-size: 0.8rem;
  font-weight: 600;
  margin-left: 10px;
  vertical-align: middle;
}

.adopted-feedbacks-badge-user {
  background: #4299e1;
  color: #fff;
}

.adopted-feedbacks-badge-date {
  background: #718096;
  color: #fff;
}

.adopted-feedbacks-toast {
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

.adopted-feedbacks-toast-show {
  visibility: visible;
  opacity: 1;
  transform: translate(-50%, -15px);
}

@media (max-width: 768px) {
  .adopted-feedbacks-container {
    padding: 15px;
  }

  .adopted-feedbacks-header {
    padding: 15px 20px;
    margin-bottom: 20px;
  }

  .adopted-feedbacks-header h1 {
    font-size: 1.4rem;
  }

  .adopted-feedbacks-list {
    padding: 20px;
  }

  .adopted-feedbacks-card {
    padding: 20px;
  }

  .adopted-feedbacks-stat-card {
    padding: 15px;
  }

  .adopted-feedbacks-stats {
    flex-direction: column;
  }
}
</style>