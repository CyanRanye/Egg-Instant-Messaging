<template>
  <div class="auth-page">
    <!-- 背景装饰：网格 + 模糊蓝白光晕（与官网首页同一套） -->
    <div class="fx-grid" aria-hidden="true"></div>
    <div class="fx-aura fx-aura--one" aria-hidden="true"></div>
    <div class="fx-aura fx-aura--two" aria-hidden="true"></div>

    <div class="auth-shell">
      <aside class="brand-side">
        <div class="brand-deco" aria-hidden="true"></div>

        <div class="brand-top">
          <div class="brand-mark"><img class="brand-logo" :src="brandLogo" alt="EIM"></div>
          <div class="brand-name">EIM<span>即时通讯平台</span></div>
        </div>

        <div class="brand-body">
          <Transition name="brand-swap">
            <div class="brand-body-inner" :key="currentMode">
              <h2 class="brand-headline">{{ brandContent.title }}</h2>
              <p class="brand-desc">{{ brandContent.desc }}</p>
              <ul class="brand-list">
                <li v-for="f in brandContent.features" :key="f.title">
                  <span class="brand-fi"><i :class="f.icon"></i></span>
                  <div class="brand-fi-text">
                    <h4>{{ f.title }}</h4>
                    <p>{{ f.desc }}</p>
                  </div>
                </li>
              </ul>
            </div>
          </Transition>
        </div>

        <div class="brand-foot">端到端加密 · 多端实时同步</div>
      </aside>


      <AuthPanel @mode-change="currentMode = $event" />
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import AuthPanel from '@/components/AuthPanel.vue'
import brandLogo from '@/img/头像.png'

const BRAND_CONTENT = {
  login: {
    title: '连接世界，沟通无界',
    desc: '随时随地与他人保持联系',
    features: [
      { icon: 'fas fa-comment', title: '在线聊天', desc: '消息毫秒级收发' },
      { icon: 'fas fa-broadcast-tower', title: '实时直播', desc: '超低延迟互动' },
      { icon: 'fas fa-file-export', title: '文件共享', desc: '快速传输下载' },
      { icon: 'fas fa-phone', title: '高清语音', desc: '稳定流畅通话' }
    ]
  },
  register: {
    title: '加入 EIM',
    desc: '立即注册，体验安全、高效的即时通讯服务',
    features: [
      { icon: 'fas fa-shield-alt', title: '安全保障', desc: '端到端加密保护隐私' },
      { icon: 'fas fa-bolt', title: '极速体验', desc: '消息毫秒级到达' },
      { icon: 'fas fa-sync-alt', title: '多端同步', desc: '跨设备实时同步' },
      { icon: 'fas fa-brain', title: '智能助手', desc: 'AI提升沟通效率' }
    ]
  },
  email: {
    title: '安全便捷',
    desc: '使用邮箱验证码登录，无需记忆密码',
    features: [
      { icon: 'fas fa-shield-alt', title: '安全保障', desc: '验证码一次性有效' },
      { icon: 'fas fa-bolt', title: '快速登录', desc: '验证码秒级登录' },
      { icon: 'fas fa-sync-alt', title: '多端同步', desc: '跨设备实时同步' },
      { icon: 'fas fa-check-circle', title: '便捷操作', desc: '无需记忆密码' }
    ]
  },
  admin: {
    title: 'EIM 管理控制台',
    desc: '超级管理员 · 高级权限访问',
    features: [
      { icon: 'fas fa-cogs', title: '系统配置', desc: '全面控制系统参数' },
      { icon: 'fas fa-users-cog', title: '用户管理', desc: '管理所有账户权限' },
      { icon: 'fas fa-database', title: '数据管理', desc: '访问核心系统数据' },
      { icon: 'fas fa-shield-alt', title: '审计处理', desc: '查看和处理事件' }
    ]
  }
}


// 左侧品牌区跟随表单模式切换（表单内部状态由 AuthPanel 通过事件告知）
const currentMode = ref('login')
const brandContent = computed(() => BRAND_CONTENT[currentMode.value] || BRAND_CONTENT.login)

onMounted(() => {
  // 登录页独占视口，禁止页面级滚动，避免表单内滚动时外层跟着抖
  document.body.style.overflow = 'hidden'
  document.body.style.background = '#eff8ff'
})

onUnmounted(() => {
  document.body.style.overflow = ''
  document.body.style.background = ''
})
</script>

<style scoped>
.auth-page {
  --accent: #2f6bff;
  --accent-strong: #2559e0;
  --accent-soft: #f0f5ff;
  --text: #1f2430;
  --text-2: #8a91a0;
  --text-3: #adb3c0;
  --line: #edeff3;
  --hover: #f4f5f8;

  position: relative;
  width: 100%;
  height: 100%;
  box-sizing: border-box;
  padding: 24px;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  background:
    radial-gradient(940px 620px at 84% -8%, rgba(56, 189, 248, 0.2), transparent 62%),
    radial-gradient(860px 580px at 0% 16%, rgba(14, 165, 233, 0.13), transparent 64%),
    radial-gradient(760px 520px at 100% 62%, rgba(147, 197, 253, 0.16), transparent 66%),
    linear-gradient(180deg, #ffffff 0%, #eff8ff 34%, #eaf6ff 62%, #ffffff 100%);
  animation: auth-page-in 0.5s ease both;
}

@keyframes auth-page-in {
  from { opacity: 0; }
  to   { opacity: 1; }
}

.fx-grid {
  position: absolute;
  inset: 0;
  z-index: 0;
  pointer-events: none;
  background-image:
    linear-gradient(rgba(2, 119, 189, 0.055) 1px, transparent 1px),
    linear-gradient(90deg, rgba(2, 119, 189, 0.055) 1px, transparent 1px);
  background-size: 72px 72px;
  mask-image: radial-gradient(circle at 50% 30%, #000 8%, transparent 76%);
  -webkit-mask-image: radial-gradient(circle at 50% 30%, #000 8%, transparent 76%);
}

/* ---- 背景：模糊光晕 ---- */
.fx-aura {
  position: absolute;
  z-index: 0;
  width: 620px;
  height: 620px;
  border-radius: 50%;
  pointer-events: none;
  filter: blur(120px);
  opacity: 0.45;
}

.fx-aura--one {
  top: -200px;
  right: -140px;
  background: rgba(56, 189, 248, 0.28);
  animation: aura-drift 18s ease-in-out infinite;
}

.fx-aura--two {
  bottom: -240px;
  left: -180px;
  background: rgba(147, 197, 253, 0.32);
  animation: aura-drift 22s ease-in-out infinite reverse;
}

@keyframes aura-drift {
  0%, 100% { transform: translate3d(0, 0, 0) scale(1); }
  50%      { transform: translate3d(-40px, 30px, 0) scale(1.12); }
}

/* ============ 卡片骨架 ============ */
.auth-shell {
  position: relative;
  z-index: 1;
  width: 100%;
  max-width: 980px;
  max-height: 100%;
  min-height: 580px;
  display: flex;
  background: #fff;
  border: 1px solid var(--line);
  border-radius: 20px;
  box-shadow: 0 24px 60px rgba(15, 23, 42, 0.08);
  overflow: hidden;
}

/* ============ 左侧品牌区 ============ */
.brand-side {
  position: relative;
  flex: 0 0 372px;
  box-sizing: border-box;
  padding: 34px 32px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  overflow: hidden;
  border-right: 1px solid var(--line);
  background: linear-gradient(180deg, #eaf4ff 0%, #f5faff 58%, #ffffff 100%);
}

.brand-deco {
  position: absolute;
  inset: 0;
  pointer-events: none;
}

.brand-deco::before,
.brand-deco::after {
  content: '';
  position: absolute;
  border-radius: 50%;
}

.brand-deco::before {
  top: -110px;
  right: -110px;
  width: 280px;
  height: 280px;
  background: radial-gradient(circle at 35% 35%, rgba(47, 107, 255, 0.16), rgba(47, 107, 255, 0) 70%);
}

.brand-deco::after {
  bottom: -140px;
  left: -90px;
  width: 320px;
  height: 320px;
  background: radial-gradient(circle at 50% 50%, rgba(47, 107, 255, 0.10), rgba(47, 107, 255, 0) 70%);
}

.brand-top,
.brand-body,
.brand-foot {
  position: relative;
  z-index: 1;
}

.brand-top {
  display: flex;
  align-items: center;
  gap: 11px;
}

.brand-mark {
  flex: 0 0 38px;
  width: 38px;
  height: 38px;
  border-radius: 11px;
  background: #fff;
  border: 1px solid rgba(47, 107, 255, 0.16);
  box-shadow: 0 6px 16px rgba(47, 107, 255, 0.16);
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
}

.brand-logo {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  border-radius: inherit;
}

.brand-mark.sm {
  flex-basis: 32px;
  width: 32px;
  height: 32px;
  border-radius: 9px;
}

.brand-name {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--text);
  letter-spacing: 0.2px;
  line-height: 1.3;
}

.brand-name span {
  display: block;
  font-size: 11px;
  font-weight: 500;
  color: var(--text-2);
  letter-spacing: 0.4px;
}

.brand-body {
  position: relative;
  padding: 26px 0;
}

/* 品牌文案随模式切换：与右侧表单同步交叉过渡（4 条功能点高度一致，无需高度形变） */
@keyframes brand-in {
  from { opacity: 0; transform: translateY(9px); }
  to   { opacity: 1; transform: translateY(0); }
}

@keyframes brand-out {
  from { opacity: 1; transform: translateY(0); }
  to   { opacity: 0; transform: translateY(-9px); }
}

.brand-swap-enter-active {
  animation: brand-in 0.36s cubic-bezier(0.22, 1, 0.36, 1) both;
}

.brand-swap-leave-active {
  position: absolute;
  top: 26px;
  left: 0;
  width: 100%;
  z-index: 1;
  pointer-events: none;
  animation: brand-out 0.22s ease-in both;
}

.brand-headline {
  margin: 0 0 8px;
  font-size: 23px;
  font-weight: 700;
  color: var(--text);
  letter-spacing: 0.3px;
}

.brand-desc {
  margin: 0 0 22px;
  font-size: 13px;
  line-height: 1.7;
  color: var(--text-2);
}

.brand-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.brand-list li {
  display: flex;
  align-items: flex-start;
  gap: 12px;
}

.brand-fi {
  flex: 0 0 34px;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: var(--accent-soft);
  color: var(--accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 14px;
}

.brand-fi-text h4 {
  margin: 0 0 2px;
  font-size: 13px;
  font-weight: 600;
  color: var(--text);
}

.brand-fi-text p {
  margin: 0;
  font-size: 11.5px;
  color: var(--text-2);
}

.brand-foot {
  font-size: 11px;
  color: var(--text-3);
  letter-spacing: 0.3px;
}

/* ============ 右侧表单区 ============ */


/* ============ 响应式 ============ */
@media (max-width: 900px) {
  .auth-page {
    padding: 0;
  }

  .auth-shell {
    max-width: 100%;
    min-height: 100%;
    border: none;
    border-radius: 0;
    box-shadow: none;
  }

  .brand-side {
    display: none;
  }
}

@media (max-height: 620px) {
  .auth-page {
    padding: 12px;
  }

  .auth-shell {
    min-height: 0;
  }

  .brand-body {
    padding: 14px 0;
  }

  .brand-list {
    gap: 10px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .auth-page,
  .brand-swap-enter-active,
  .brand-swap-leave-active,
  .fx-aura {
    animation-duration: 0.01ms !important;
    transition-duration: 0.01ms !important;
  }
}
</style>
