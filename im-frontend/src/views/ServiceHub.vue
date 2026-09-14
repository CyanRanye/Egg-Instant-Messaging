<template>
  <div class="service-hub">
    <h1 class="service-hub-title">其他服务</h1>
    <div class="service-hub-grid">
      <div
        v-for="(service, index) in services"
        :key="service.id"
        class="service-hub-card"
        :class="{ 'animate-in': animated }"
        :style="getCardStyle(index)"
        @click="navigateToService(service.url, service.id)"
      >
        <div class="service-hub-icon">
          <i :class="service.icon"></i>
        </div>
        <h3 class="service-hub-card-title">{{ service.title }}</h3>
        <p class="service-hub-card-desc">{{ service.description }}</p>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, inject } from 'vue'

const animated = ref(false)
const navigateTo = inject('navigateTo', null)

const positions = [
  { tx: '100px', ty: '100px' },
  { tx: '-100px', ty: '100px' },
  { tx: '100px', ty: '-100px' },
  { tx: '-100px', ty: '-100px' },
  { tx: '150px', ty: '0' },
  { tx: '-150px', ty: '0' },
  { tx: '0', ty: '150px' },
  { tx: '0', ty: '-150px' },
  { tx: '120px', ty: '-120px' },
  { tx: '-120px', ty: '-120px' }
]

const services = [
  { id: 'ai', icon: 'fas fa-robot', title: '智能对话助手', description: '提供24小时在线对话服务，解答您的各类问题' },
  { id: 'kshlx', icon: 'fas fa-map-marked-alt', title: '可视化路线规划', description: '直观展示路线地图，支持多种交通方式的可视化路径规划' },
  { id: 'schedule', icon: 'fas fa-calendar-alt', title: '日程安排', description: '高效管理您的每日任务，合理安排时间，提升工作效率与生活质量' },
  { id: 'bwl', icon: 'fas fa-tasks', title: '备忘录', description: '记录您的语音和文字备忘，随时回顾重要信息' },
  { id: 'jb', icon: 'fas fa-exclamation-triangle', title: '不良行为举报', description: '举报不安全、不文明行为，共同维护良好环境' },
  { id: 'yjfk', icon: 'fas fa-comment-alt', title: '意见反馈', description: '欢迎提出宝贵建议，我们会认真聆听并不断改进' },
  { id: 'tokenAuth', icon: 'fas fa-key', title: '令牌授权', description: '生成8位临时授权令牌，用于E生态应用登录或账号绑定' },
]

function getCardStyle(index) {
  if (!animated.value) {
    const pos = positions[index] || positions[positions.length - 1]
    return {
      '--tx': pos.tx,
      '--ty': pos.ty
    }
  }
  return {}
}

function navigateToService(url, serviceId) {
  if (serviceId === 'ai' && navigateTo) {
    navigateTo('ai-chat')
    return
  }
  if (serviceId === 'kshlx' && navigateTo) {
    navigateTo('route-planner')
    return
  }
  if (serviceId === 'schedule' && navigateTo) {
    navigateTo('schedule-manager')
    return
  }
  if (serviceId === 'bwl' && navigateTo) {
    navigateTo('memo-manager')
    return
  }
  if (serviceId === 'jb' && navigateTo) {
    navigateTo('report-center')
    return
  }
  if (serviceId === 'yjfk' && navigateTo) {
    navigateTo('feedback-center')
    return
  }
  if (serviceId === 'tokenAuth' && navigateTo) {
    navigateTo('token-auth')
    return
  }
  const fullUrl = `https://${window.location.hostname}:8443/${url}`
  window.location.href = fullUrl
}

onMounted(() => {
  requestAnimationFrame(() => {
    animated.value = true
  })
})
</script>

<style scoped>
.service-hub {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: flex-start;
  height: 100%;
  padding: 40px 20px;
  background: linear-gradient(135deg, #e6f7ff, #f0f8ff);
  overflow-x: hidden;
  overflow-y: auto;
}

.service-hub-title {
  color: #333;
  font-size: 36px;
  margin-bottom: 30px;
  text-shadow: 2px 2px 4px rgba(0, 0, 0, 0.1);
  animation: serviceHubFadeInDown 1s ease-in-out;
}

.service-hub-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(280px, 1fr));
  gap: 30px;
  padding: 20px;
  max-width: 1200px;
  width: 100%;
  animation: serviceHubFadeInUp 1s ease-in-out;
}

.service-hub-card {
  --tx: 0;
  --ty: 0;
  background-color: #fff;
  border-radius: 15px;
  box-shadow: 0 8px 16px rgba(0, 0, 0, 0.1);
  padding: 30px;
  text-align: center;
  transition: all 0.3s ease-in-out;
  cursor: pointer;
  position: relative;
  overflow: hidden;
  border: 1px solid rgba(0, 123, 255, 0.1);
  opacity: 0;
  transform: translate(var(--tx, 0), var(--ty, 0)) scale(0.5);
}

.service-hub-card.animate-in {
  animation: serviceHubScatterToCenter 1s ease-in-out forwards;
}

.service-hub-card:nth-child(1).animate-in { animation-delay: 0s; }
.service-hub-card:nth-child(2).animate-in { animation-delay: 0.15s; }
.service-hub-card:nth-child(3).animate-in { animation-delay: 0.3s; }
.service-hub-card:nth-child(4).animate-in { animation-delay: 0.45s; }
.service-hub-card:nth-child(5).animate-in { animation-delay: 0.6s; }
.service-hub-card:nth-child(6).animate-in { animation-delay: 0.75s; }
.service-hub-card:nth-child(7).animate-in { animation-delay: 0.9s; }
.service-hub-card:nth-child(8).animate-in { animation-delay: 1.05s; }
.service-hub-card:nth-child(9).animate-in { animation-delay: 1.2s; }
.service-hub-card:nth-child(10).animate-in { animation-delay: 1.35s; }

.service-hub-card:hover {
  transform: scale(1.05) translateY(-10px);
  background-color: #f8f8f8;
  box-shadow: 0 12px 24px rgba(0, 0, 0, 0.2);
  border-color: rgba(0, 123, 255, 0.3);
}

.service-hub-card::before {
  content: "";
  position: absolute;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: linear-gradient(135deg, rgba(0, 123, 255, 0.1), transparent);
  opacity: 0;
  transition: opacity 0.3s ease-in-out;
}

.service-hub-card:hover::before {
  opacity: 1;
}

.service-hub-card::after {
  content: "";
  position: absolute;
  bottom: 0;
  left: 0;
  width: 0;
  height: 3px;
  background: #007bff;
  transition: width 0.3s ease-in-out;
}

.service-hub-card:hover::after {
  width: 100%;
}

.service-hub-icon {
  font-size: 48px;
  color: #007bff;
  margin-bottom: 15px;
  transition: all 0.3s ease-in-out;
  text-shadow: 0 2px 4px rgba(0, 123, 255, 0.2);
}

.service-hub-card:hover .service-hub-icon {
  transform: rotate(360deg) scale(1.2);
  color: #0056b3;
}

.service-hub-card-title {
  margin-top: 15px;
  font-size: 24px;
  color: #333;
  transition: color 0.3s ease-in-out;
}

.service-hub-card:hover .service-hub-card-title {
  color: #007bff;
}

.service-hub-card-desc {
  color: #666;
  font-size: 16px;
  margin-top: 10px;
  transition: color 0.3s ease-in-out;
}

.service-hub-card:hover .service-hub-card-desc {
  color: #333;
}

@keyframes serviceHubFadeInDown {
  0% {
    opacity: 0;
    transform: translateY(-20px);
  }
  100% {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes serviceHubFadeInUp {
  0% {
    opacity: 0;
    transform: translateY(20px);
  }
  100% {
    opacity: 1;
    transform: translateY(0);
  }
}

@keyframes serviceHubScatterToCenter {
  0% {
    transform: translate(var(--tx, 0), var(--ty, 0)) scale(0.5);
    opacity: 0;
  }
  100% {
    transform: translate(0, 0) scale(1);
    opacity: 1;
  }
}

@media (max-width: 767px) {
  .service-hub-title {
    font-size: 28px;
  }
  .service-hub-card {
    padding: 20px;
  }
}
</style>