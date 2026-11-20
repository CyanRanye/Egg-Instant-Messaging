<template>
  <div class="loading-wrapper" :style="{ background: bgGradient }">
    <!-- 投递场景 -->
    <div class="scene">
      <!-- 发件人 -->
      <div class="sender">
        <div class="sender-badge">EIM</div>
        <div class="sender-label">EIM即时通讯</div>
      </div>

      <!-- 纸飞机 -->
      <div class="plane">
        <i class="fas fa-paper-plane"></i>
      </div>

      <!-- 收件人：用户头像 -->
      <div class="receiver">
        <div class="receiver-avatar">
          <img v-if="avatarUrl" :src="avatarUrl" class="receiver-avatar-img" alt="用户头像">
          <span v-else class="receiver-avatar-letter">{{ avatarLetter || '我' }}</span>
        </div>
        <div class="receiver-label">{{ username || '我' }}</div>
      </div>

      <!-- 信封（到达后弹出） -->
      <div class="envelope" :style="{ background: envelopeColor }">
        <i class="fas fa-envelope"></i>
      </div>

      <!-- 信纸（随时间段变化的问候） -->
      <div class="letter">
        <div class="letter-title">{{ greeting }}</div>
        <div class="letter-text">{{ message }}</div>
      </div>

      <!-- 送达状态 -->
      <div class="status">
        <i class="fas fa-check-circle"></i> 消息已送达
      </div>
    </div>

    <div class="slogan">让消息零距离 · 使沟通更高效</div>

    <div class="progress-track">
      <div class="progress-bar"></div>
    </div>

  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { readRemoteLoginAlert, readStartPage } from '@/js/common/settings.js'
import { returnToLogin } from '@/js/common/desktop-nav.js'
import { useUserStore } from '@/stores/user.js'
import { loadRtcConfig } from '@/rtc/config.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'

const userStore = useUserStore()

const router = useRouter()

const LOADING_MS = 4000 // 加载总时长，与进度条/跳转同步

/**
 * 真预加载：利用欢迎动画的 4 秒窗口，提前把主界面壳 + 起始页 chunk 下载好，
 * 让 onMounted 结束跳到 /main 时无需再等网络（此前这里的 setPreloaded 只是标记用户信息，
 * 并没有触发任何 chunk 加载，属于"假预加载"）。
 *
 * loader 与 MainLayout.vue 里的 defineAsyncComponent 使用完全相同的 import() 表达式，
 * Vite 会把它们指向同一个 chunk，因此这里下载的资源跳转后会直接命中浏览器缓存。
 * 只预热用户实际配置的起始页，不做全量预热，避免首屏流量翻倍。
 */
const START_PAGE_LOADERS = {
  'world-chat': () => import('@/views/user/chat/WorldChat.vue'),
  'private-chat': () => import('@/views/user/chat/PrivateChat.vue'),
  'group-chat': () => import('@/views/user/chat/GroupChat.vue'),
  plaza: () => import('@/views/user/chat/Plaza.vue'),
  nim: () => import('@/views/user/chat/SoulMatch.vue'),
  'voice-chat-room': () => import('@/views/user/media/VoiceChatRoom.vue'),
}

function preloadMainUI() {
  // 主界面壳（必经）；起始页按用户设置单独预热
  import('@/views/user/MainLayout.vue').catch(() => {})
  const loadStartPage = START_PAGE_LOADERS[readStartPage()]
  if (loadStartPage) loadStartPage().catch(() => {})
}

/**
 * TRTC SDK 预热（约 1.1 MB / gzip 309 KB，本项目最大的单个 chunk）。
 *
 * 策略：仅当 RTC 模式为 RtcMode.TRTC（公网腾讯云）时才触发；
 * 内网模式 RtcMode.NATIVE 走自建 SFU/P2P，用不到 TRTC SDK，直接跳过以省流量。
 *
 * 模式判定走 loadRtcConfig 这个权威入口——它已按优先级处理本地覆盖、后端下发、
 * 进程内缓存和失败降级，避免在这里重复造一套判断逻辑。
 *
 * 预热由 import('trtc-sdk-v5') 驱动，与 rtc-trtc/*.js 里的静态 import 指向同一个包，
 * Vite 会归到同一个 trtc chunk，因此进入通话/直播页时无需再次下载。
 * 整个流程 best-effort：任何失败都不影响 4 秒后跳转主界面。
 */
async function preloadTrtcSdkIfNeeded() {
  try {
    const cfg = await loadRtcConfig({ scene: RtcScene.CALL })
    if (cfg.mode === RtcMode.TRTC) {
      import('trtc-sdk-v5').catch(() => {})
    }
  } catch (e) {
    // 预热失败静默：真正进入通话页时 useVoiceCall 仍会按需加载 SDK
    console.warn('[Loging] TRTC SDK 预热跳过:', e)
  }
}

const username = ref('')
const avatarUrl = ref('')
const avatarLetter = ref('')

const greeting = ref('')
const message = ref('')
const theme = ref('day') // dawn | day | dusk | night

// 背景与信封配色随时间段变化（参考登录页的问候语逻辑）
const THEMES = {
  dawn: { bg: 'linear-gradient(180deg, #fff7ed 0%, #fef3e8 100%)', envelope: '#f6ad55' },
  day: { bg: 'linear-gradient(180deg, #e0f2fe 0%, #f8fafc 100%)', envelope: '#4299e1' },
  dusk: { bg: 'linear-gradient(180deg, #fef3c7 0%, #fed7aa 100%)', envelope: '#ed8936' },
  night: { bg: 'linear-gradient(180deg, #0f172a 0%, #1e1b4b 100%)', envelope: '#818cf8' },
}

const bgGradient = computed(() => THEMES[theme.value].bg)
const envelopeColor = computed(() => THEMES[theme.value].envelope)

let jumpTimer = null

// 信件投递主题问候语，随时间段变化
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

function decodeJWT(token) {
  try {
    const payload = token.split('.')[1]
    const decoded = atob(payload.replace(/-/g, '+').replace(/_/g, '/'))
    return JSON.parse(decodeURIComponent(
      decoded.split('').map(c => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2)).join('')
    ))
  } catch (e) {
    return null
  }
}

function displayUserInfo() {
  const accessToken = getAccessToken()
  if (!accessToken) {
    returnToLogin(router)
    return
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
    fetchUserAvatar()
  } catch (error) {
    console.error('解码Token失败:', error)
  }
}

async function fetchUserAvatar() {
  try {
    const response = await api.get('/profile')
    if (response.ok) {
      const profile = await response.json()
      // 欢迎语展示昵称（账户号只用于登录态），并写入 store 供其他页面复用
      if (profile.nickname) {
        username.value = profile.nickname
        userStore.setNickname(profile.nickname)
      }
      if (profile.avatar) {
        const url = `https://${window.location.hostname}:8443/uploads/${profile.avatar}`
        avatarUrl.value = url
        userStore.setAvatar(url)
      }
    }
  } catch (error) {
    console.error('获取用户头像失败:', error)
  }
}

// 登录成功后触发异地登录检测（即使用户快速关闭页面也不影响后续登录流程）
function checkLoginLocation() {
  if (!getAccessToken()) return
  // 优先读取 Web / Electron 的设置；关闭时不调用检测接口，并清除可能残留的快照
  if (!readRemoteLoginAlert()) {
    api.post('/users/remote-login/snapshot', {}).catch(() => {})
    return
  }
  api.post('/users/remote-login/check', {}).catch(() => {})
}

onMounted(async () => {
  document.body.style.overflow = 'hidden'
  document.body.style.background = THEMES[theme.value].bg

  displayUserInfo()
  // 登录成功后触发异地登录检测：失败静默，不影响预加载与跳转
  checkLoginLocation()
  getGreeting()

  userStore.setPreloaded(true)

  // 真预加载：把原本空耗的 4 秒动画窗口用来提前下载主界面与首屏资源。
  // 放在 idle 回调里，避免和入场动画抢主线程；不支持时退化为 setTimeout 兜底。
  const runWarmUp = () => {
    preloadMainUI()
    preloadTrtcSdkIfNeeded()
  }
  if (typeof requestIdleCallback === 'function') {
    requestIdleCallback(runWarmUp, { timeout: 500 })
  } else {
    setTimeout(runWarmUp, 0)
  }

  jumpTimer = setTimeout(() => {
    router.push('/main')
  }, LOADING_MS)
})

onBeforeUnmount(() => {
  if (jumpTimer) clearTimeout(jumpTimer)
})
</script>

<style scoped>
.loading-wrapper {
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  height: 100%;
  position: relative;
  overflow: hidden;
  transition: background 1s ease;
}

/* ========== 投递场景 ========== */
.scene {
  position: relative;
  width: 640px;
  height: 380px;
}

/* 发件人 */
.sender {
  position: absolute;
  left: 18px;
  top: 32px;
  display: flex;
  align-items: center;
  gap: 10px;
  animation: senderPulse 2.4s ease-in-out infinite;
}

@keyframes senderPulse {
  0%, 100% {
    transform: translateY(0);
  }
  50% {
    transform: translateY(-4px);
  }
}

.sender-badge {
  width: 46px;
  height: 46px;
  border-radius: 14px;
  background: linear-gradient(135deg, #4299e1, #3182ce);
  color: #fff;
  font-size: 14px;
  font-weight: 800;
  display: flex;
  justify-content: center;
  align-items: center;
  box-shadow: 0 8px 20px rgba(66, 153, 225, 0.35);
  letter-spacing: 0.5px;
}

.sender-label {
  font-size: 14px;
  font-weight: 600;
  color: #2d3748;
}

/* 纸飞机 */
.plane {
  position: absolute;
  left: 86px;
  top: 68px;
  width: 44px;
  height: 44px;
  border-radius: 50%;
  background: #fff;
  color: #3182ce;
  font-size: 19px;
  display: flex;
  justify-content: center;
  align-items: center;
  box-shadow: 0 6px 16px rgba(49, 130, 206, 0.35);
  opacity: 0;
  animation: planeFly 1.55s cubic-bezier(0.45, 0.05, 0.35, 1) 0.25s forwards;
}

@keyframes planeFly {
  0% {
    transform: translate(0, 0) rotate(15deg);
    opacity: 0;
  }
  8% {
    opacity: 1;
  }
  45% {
    transform: translate(215px, -80px) rotate(28deg);
    opacity: 1;
  }
  100% {
    transform: translate(420px, 150px) rotate(42deg);
    opacity: 1;
  }
}

/* 收件人：用户头像 */
.receiver {
  position: absolute;
  right: 24px;
  bottom: 14px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.receiver-avatar {
  width: 74px;
  height: 74px;
  border-radius: 50%;
  background: #fff;
  border: 3px solid #fff;
  box-shadow: 0 10px 26px rgba(45, 55, 72, 0.18);
  display: flex;
  justify-content: center;
  align-items: center;
  overflow: hidden;
  animation: receiverFloat 2.4s ease-in-out infinite;
}

@keyframes receiverFloat {
  0%, 100% {
    transform: translateY(0);
  }
  50% {
    transform: translateY(-5px);
  }
}

.receiver-avatar-img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.receiver-avatar-letter {
  font-size: 30px;
  font-weight: 700;
  color: #3182ce;
  line-height: 1;
}

.receiver-label {
  font-size: 13px;
  font-weight: 600;
  color: #2d3748;
  background: rgba(255, 255, 255, 0.75);
  padding: 2px 12px;
  border-radius: 12px;
}

/* 信封（到达后弹出） */
.envelope {
  position: absolute;
  left: 396px;
  top: 106px;
  width: 76px;
  height: 76px;
  border-radius: 18px;
  color: #fff;
  font-size: 30px;
  display: flex;
  justify-content: center;
  align-items: center;
  box-shadow: 0 12px 26px rgba(45, 55, 72, 0.25);
  opacity: 0;
  transform: scale(0.3) rotate(-12deg);
  animation: envelopePop 0.45s cubic-bezier(0.34, 1.56, 0.64, 1) 1.8s forwards;
}

@keyframes envelopePop {
  to {
    opacity: 1;
    transform: scale(1) rotate(0deg);
  }
}

/* 信纸（随时间段变化的问候） */
.letter {
  position: absolute;
  left: 50%;
  top: 118px;
  transform: translateX(-50%) translateY(26px);
  width: 480px;
  padding: 22px 26px 20px;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 18px 44px rgba(45, 55, 72, 0.16);
  text-align: center;
  opacity: 0;
  animation: letterIn 0.45s cubic-bezier(0.34, 1.2, 0.64, 1) 2.25s forwards;
  z-index: 2;
}

@keyframes letterIn {
  to {
    opacity: 1;
    transform: translateX(-50%) translateY(0);
  }
}

.letter-title {
  font-size: 14px;
  font-weight: 600;
  color: #a0aec0;
  letter-spacing: 2px;
}

.letter-text {
  margin-top: 10px;
  font-size: 26px;
  font-weight: 800;
  color: #2d3748;
  line-height: 1.5;
}

/* 送达状态 */
.status {
  position: absolute;
  left: 50%;
  bottom: 6px;
  transform: translateX(-50%);
  font-size: 15px;
  font-weight: 600;
  color: #38a169;
  display: flex;
  align-items: center;
  gap: 6px;
  opacity: 0;
  animation: statusIn 0.4s ease 2.85s forwards;
}

@keyframes statusIn {
  to {
    opacity: 1;
  }
}

/* 标语 + 进度条 */
.slogan {
  margin-top: 26px;
  font-size: 14px;
  font-weight: 500;
  color: #718096;
  letter-spacing: 2px;
  animation: fadeUp 0.8s ease 0.4s both;
}

@keyframes fadeUp {
  from {
    opacity: 0;
    transform: translateY(8px);
  }
  to {
    opacity: 1;
    transform: translateY(0);
  }
}

.progress-track {
  width: 320px;
  height: 4px;
  background: rgba(226, 232, 240, 0.9);
  border-radius: 2px;
  overflow: hidden;
  margin-top: 16px;
  animation: fadeUp 0.8s ease 0.5s both;
}

.progress-bar {
  height: 100%;
  width: 0;
  background: linear-gradient(90deg, #4299e1, #48bb78);
  border-radius: 2px;
  animation: progress 4s linear forwards;
}

@keyframes progress {
  0% {
    width: 0;
  }
  100% {
    width: 100%;
  }
}

/* 小屏适配 */
@media (max-width: 720px) {
  .scene {
    transform: scale(0.72);
    transform-origin: center;
    margin-bottom: -70px;
  }
  .letter {
    width: 300px;
  }
}
</style>