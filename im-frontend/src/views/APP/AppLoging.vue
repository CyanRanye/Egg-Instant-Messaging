<template>
  <div class="app-loading" :class="`theme-${theme}`">
    <!-- 背景装饰层 -->
    <div class="bg-decor">
      <span class="blob blob-1"></span>
      <span class="blob blob-2"></span>
    </div>

    <!-- 主体：Logo + 欢迎语 + 进度 -->
    <div class="stage">
      <!-- 用户问候 -->
      <div class="welcome">
        <h2 class="welcome-title">{{ greeting }}</h2>
        <p class="welcome-sub">{{ message }}</p>
      </div>

      <!-- 当前用户条：头像 + 昵称（拿到头像后替换字母占位） -->
      <div class="user-chip">
        <div class="user-avatar">
          <img v-if="avatarUrl" :src="avatarUrl" class="user-avatar-img" alt="头像" @error="onAvatarError" />
          <span v-else class="user-avatar-letter">{{ avatarLetter || '我' }}</span>
        </div>
        <div class="user-meta">
          <span class="user-name">{{ username || '正在识别身份' }}</span>
        </div>
      </div>

      <!-- 阶段文案：随进度切换 -->
      <div class="stage-tip">{{ stageTip }}</div>

      <!-- 进度条 -->
      <div class="progress-track">
        <div class="progress-bar" :style="{ width: progress + '%' }"></div>
      </div>
      <div class="progress-num">{{ progress }}%</div>
    </div>

    <!-- 底部版本信息 -->
    <div class="footer">
      <span class="footer-app">EIM即时通讯平台</span>
      <span class="footer-ver">v{{ versionStore.version }} (Build {{ versionStore.buildNumber }})</span>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { avatarUrl as buildAvatarUrl } from '@/js/common/app-asset.js'
import { hasAppSession } from '@/js/common/app-prefs.js'
import { useUserStore } from '@/stores/user.js'
import { useVersionStore } from '@/stores/version.js'

/* ============================================================
 * APP 端启动过渡页（简化版）
 * ------------------------------------------------------------
 * 相比 Web 端 Loging.vue 的简化点：
 *   1. 去掉桌面专用的投递场景动画
 *      （420px 纸飞机轨迹、信封弹出、480px 信纸卡片在窄屏不可用）
 *   2. 去掉信件主题文案体系，改为移动端友好的问候 + 进度布局
 *   3. 头像地址改用 app-asset.js，不再硬编码 hostname:8443
 *
 * 保留的关键能力（这些是 Web 端启动页真正的职责）：
 *   - 登录态校验：无 token 直接回登录页
 *   - 从 JWT 解析用户名，拉取头像与在线人数并写入 Pinia
 *   - setPreloaded(true)：通知主界面全局状态已就绪
 *   - 进度条与底部版本号
 * ============================================================ */

const router = useRouter()
const userStore = useUserStore()
const versionStore = useVersionStore()

/** 总时长：手机端比 Web 端短一些，1500ms 足够完成接口预热又不显拖沓 */
const LOADING_MS = 1500
/** 进度条刷新间隔 */
const TICK_MS = 50

const username = ref('')
const avatarUrl = ref('')
const avatarLetter = ref('')

const greeting = ref('欢迎回来')
const message = ref('正在准备工作区')

const progress = ref(0)
const theme = ref('day') // dawn | day | dusk | night

let tickTimer = null
let jumpTimer = null

const stageTip = computed(() => {
  if (progress.value < 30) return '正在验证登录状态…'
  if (progress.value < 70) return '正在加载你的资料…'
  if (progress.value < 100) return '正在同步会话列表…'
  return '准备就绪，即将进入'
})

/* ========== 时段主题：与 Web 端 Loging.vue 完全一致 ========== */
function getGreeting() {
  const hour = new Date().getHours()
  let g, s, t

  if (hour >= 6 && hour < 8) {
    g = '一封晨信'
    s = '晨光里，第一缕消息正在路上'
    t = 'dawn'
  } else if (hour >= 8 && hour < 11.5) {
    g = '整装待发'
    s = '您的消息已打包完毕，马上送达'
    t = 'day'
  } else if (hour >= 11.5 && hour < 13.67) {
    g = '午间速递'
    s = '趁着午休，把好消息送到您手上'
    t = 'day'
  } else if (hour >= 13.67 && hour < 17) {
    g = '午后信使'
    s = '快递员正在赶路，请稍候片刻'
    t = 'day'
  } else if (hour >= 17 && hour < 19) {
    g = '晚风来信'
    s = '晚霞已就位，信件即将抵达'
    t = 'dusk'
  } else if (hour >= 19 && hour < 22) {
    g = '星夜邮差'
    s = '月光下的投递，马上就到'
    t = 'night'
  } else {
    g = '夜航信使'
    s = '夜深了，这封信会轻轻落在您枕边'
    t = 'night'
  }

  greeting.value = g
  message.value = s
  theme.value = t
}

/* ========== JWT 解析 ========== */
function decodeJWT(token) {
  try {
    const payload = token.split('.')[1]
    const decoded = atob(payload.replace(/-/g, '+').replace(/_/g, '/'))
    return JSON.parse(
      decodeURIComponent(
        decoded
          .split('')
          .map((c) => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2))
          .join('')
      )
    )
  } catch (e) {
    return null
  }
}

/* ========== 用户信息 ========== */
function displayUserInfo() {
  const accessToken = getAccessToken()

  // 无 token 或没有登录标记：说明是未登录冷启动，回登录页
  if (!accessToken || !hasAppSession()) {
    router.replace('/app/login')
    return false
  }

  try {
    const decoded = decodeJWT(accessToken)
    if (decoded && decoded.sub) {
      const name = decoded.sub
      const letter = name.charAt(0).toUpperCase()
      username.value = name
      avatarLetter.value = letter
      userStore.setUserInfo(name, '', letter)
    }
  } catch (error) {
    console.error('解码 Token 失败:', error)
  }

  return true
}

async function fetchUserAvatar() {
  try {
    const response = await api.get('/profile')
    if (!response.ok) return

    const profile = await response.json()
    if (profile && profile.avatar) {
      // 关键：不再用 window.location.hostname 拼 :8443
      const url = buildAvatarUrl(profile.avatar)
      avatarUrl.value = url
      userStore.setAvatar(url)
    }
  } catch (error) {
    // 头像失败不阻断启动流程，走首字母占位
    console.error('获取用户头像失败:', error)
  }
}

/** 头像加载失败时退回字母占位 */
function onAvatarError() {
  avatarUrl.value = ''
  userStore.setAvatar('')
}

/* ========== 进度条与跳转 ========== */
function startProgress() {
  const step = 100 / (LOADING_MS / TICK_MS)
  tickTimer = setInterval(() => {
    // 后期减速，营造「快到了」的观感
    const remain = 100 - progress.value
    const increment = remain < 20 ? step * 0.5 : step
    progress.value = Math.min(100, Math.round(progress.value + increment))
    if (progress.value >= 100) {
      clearInterval(tickTimer)
      tickTimer = null
    }
  }, TICK_MS)
}

onMounted(async () => {
  document.body.style.overflow = 'hidden'

  getGreeting()

  const logged = displayUserInfo()
  if (!logged) return

  // 接口与进度条并行，谁慢等谁
  startProgress()

  await Promise.all([fetchUserAvatar()])

  // 通知主界面：全局状态已就绪
  userStore.setPreloaded(true)

  jumpTimer = setTimeout(() => {
    router.replace('/app/main')
  }, LOADING_MS)
})

onUnmounted(() => {
  if (tickTimer) clearInterval(tickTimer)
  if (jumpTimer) clearTimeout(jumpTimer)
  document.body.style.overflow = ''
})
</script>

<style scoped>
/* ========== 主题变量：只控制配色 ========== */
.app-loading {
  position: fixed;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: space-between;
  overflow: hidden;
  padding: calc(env(safe-area-inset-top, 0px) + 32px) 24px
    calc(env(safe-area-inset-bottom, 0px) + 24px);
  transition: background 0.8s ease;
  --text-main: #1f2d3d;
  --text-sub: #64748b;
  --text-faint: #94a3b8;
  --chip-bg: rgba(255, 255, 255, 0.72);
  --chip-border: rgba(148, 163, 184, 0.22);
  --track-bg: rgba(148, 163, 184, 0.22);
}

.theme-dawn {
  background: linear-gradient(180deg, #fff7ed 0%, #fef3e8 55%, #ffffff 100%);
  --accent-1: #f6ad55;
  --accent-2: #ed8936;
}
.theme-day {
  background: linear-gradient(180deg, #e0f2fe 0%, #f8fafc 55%, #ffffff 100%);
  --accent-1: #4299e1;
  --accent-2: #3182ce;
}
.theme-dusk {
  background: linear-gradient(180deg, #fef3c7 0%, #fed7aa 55%, #fff 100%);
  --accent-1: #ed8936;
  --accent-2: #dd6b20;
}
.theme-night {
  background: linear-gradient(180deg, #0f172a 0%, #1e1b4b 60%, #111827 100%);
  --text-main: #f1f5f9;
  --text-sub: #cbd5e1;
  --text-faint: #94a3b8;
  --chip-bg: rgba(30, 41, 59, 0.6);
  --chip-border: rgba(148, 163, 184, 0.18);
  --track-bg: rgba(148, 163, 184, 0.25);
  --accent-1: #818cf8;
  --accent-2: #6366f1;
}

/* ========== 背景光斑 ========== */
.bg-decor {
  position: absolute;
  inset: 0;
  pointer-events: none;
}
.blob {
  position: absolute;
  border-radius: 50%;
  filter: blur(60px);
  opacity: 0.35;
}
.blob-1 {
  width: 240px;
  height: 240px;
  top: -60px;
  left: -70px;
  background: var(--accent-1);
  animation: blobFloat 8s ease-in-out infinite;
}
.blob-2 {
  width: 200px;
  height: 200px;
  bottom: 40px;
  right: -60px;
  background: var(--accent-2);
  opacity: 0.22;
  animation: blobFloat 10s ease-in-out infinite reverse;
}
@keyframes blobFloat {
  0%, 100% { transform: translate(0, 0) scale(1); }
  50% { transform: translate(16px, -20px) scale(1.08); }
}

/* ========== 主体 ========== */
.stage {
  position: relative;
  z-index: 1;
  flex: 1;
  width: 100%;
  max-width: 420px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 22px;
}

/* Logo 环 */
.logo-ring {
  position: relative;
  width: 120px;
  height: 120px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.logo-halo {
  position: absolute;
  inset: -10px;
  border-radius: 50%;
  border: 2px solid var(--accent-1);
  opacity: 0.35;
  animation: haloPulse 2.2s ease-in-out infinite;
}
@keyframes haloPulse {
  0%, 100% { transform: scale(1); opacity: 0.35; }
  50% { transform: scale(1.12); opacity: 0.12; }
}
.logo-box {
  width: 104px;
  height: 104px;
  border-radius: 26px;
  background: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
  box-shadow: 0 14px 36px rgba(45, 55, 72, 0.16);
  animation: logoBreath 2.6s ease-in-out infinite;
}
@keyframes logoBreath {
  0%, 100% { transform: translateY(0) scale(1); }
  50% { transform: translateY(-6px) scale(1.03); }
}
.logo-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

/* 问候语 */
.welcome {
  text-align: center;
}
.welcome-title {
  margin: 0 0 8px;
  font-size: 24px;
  font-weight: 700;
  color: var(--text-main);
  letter-spacing: 0.5px;
}
.welcome-sub {
  margin: 0;
  font-size: 14px;
  color: var(--text-sub);
  line-height: 1.5;
}

/* 用户条 */
.user-chip {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 18px 10px 10px;
  border-radius: 999px;
  background: var(--chip-bg);
  border: 1px solid var(--chip-border);
  backdrop-filter: blur(10px);
  max-width: 100%;
}
.user-avatar {
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--accent-1), var(--accent-2));
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.user-avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}
.user-avatar-letter {
  font-size: 17px;
  font-weight: 700;
  color: #fff;
}
.user-meta {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 14px;
}
.user-name {
  font-weight: 600;
  color: var(--text-main);
  max-width: 160px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 阶段提示 */
.stage-tip {
  font-size: 13px;
  color: var(--text-faint);
  letter-spacing: 0.3px;
  min-height: 18px;
}

/* 进度条 */
.progress-track {
  width: 100%;
  max-width: 260px;
  height: 4px;
  border-radius: 999px;
  background: var(--track-bg);
  overflow: hidden;
}
.progress-bar {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, var(--accent-1), var(--accent-2));
  transition: width 0.1s linear;
}
.progress-num {
  font-size: 12px;
  color: var(--text-faint);
  font-variant-numeric: tabular-nums;
  margin-top: -12px;
}

/* ========== 底部版本 ========== */
.footer {
  position: relative;
  z-index: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--text-faint);
}
.footer-app {
  font-weight: 600;
  color: var(--text-sub);
}

/* 小屏收窄 */
@media (max-width: 360px) {
  .stage {
    gap: 18px;
  }
  .welcome-title {
    font-size: 21px;
  }
  .logo-box {
    width: 88px;
    height: 88px;
    border-radius: 22px;
  }
  .logo-ring {
    width: 104px;
    height: 104px;
  }
}

/* 尊重系统减弱动效偏好 */
@media (prefers-reduced-motion: reduce) {
  .blob-1,
  .blob-2,
  .logo-halo,
  .logo-box {
    animation: none;
  }
}
</style>
