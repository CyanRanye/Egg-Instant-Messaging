<script setup>
import { onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { startProactiveTokenRefresh, AUTH_EXPIRED_EVENT } from '@/js/common/api-client.js'
import { bootstrapAuth, BootstrapResult } from '@/js/common/token-manager.js'
import { returnToLogin } from '@/js/common/desktop-nav.js'
import { useMessagePopupStore } from '@/stores/messagePopup.js'
import { useSecretChatStore } from '@/stores/secretChat.js'
import { markSessionEnded } from '@/utils/wsHeartbeat.js'
import MessagePopup from '@/views/MessagePopup.vue'
import SecretMessagePopup from '@/views/SecretMessagePopup.vue'

const route = useRoute()
const router = useRouter()
const popupStore = useMessagePopupStore()
const secretStore = useSecretChatStore()

const excludedRoutes = [
  'home',
  'login',
  'register',
  'logging',
  'email-login',
  'admin-login',
  'admin',
  'desktop-login',
  'auto-login'
]

/* ============================================================
 * 冷启动鉴权引导
 * ------------------------------------------------------------
 *   这里在入口处主动用 HttpOnly Cookie 静默换一次 accessToken，
 *   成功后再放行后续的 WebSocket 与心跳。
 *
 * 注意区分结果：
 *   OK           → 续期成功，正常进入
 *   NO_CREDENTIAL→ 确实没登录，交给路由/页面决定跳登录页
 *   FAILED       → 网络或服务异常，不能当作登录失效，保持现状
 * ============================================================ */
async function bootstrapSession() {
  // 首屏导航尚未落地时 route.meta 是空对象，游客页判断会失效，
  // 必须先等当前路由解析完成，否则登录页仍会白发一次刷新请求
  if (!route.name) {
    await router.isReady()
  }

  // 游客页不发刷新请求，直接按「未登录」处理
  if (route.meta && route.meta.guestOnly) {
    console.log('[App] 游客页（%s），跳过登录态引导', route.name)
    return BootstrapResult.NO_CREDENTIAL
  }

  const { result, cause } = await bootstrapAuth()

  if (result === BootstrapResult.OK) {
    console.log('[App] 登录态引导成功（来源:%s）', cause)
  } else if (result === BootstrapResult.NO_CREDENTIAL) {
    console.warn('[App] 未检测到有效登录凭据，需重新登录')
  } else {
    // 环境/网络异常：不清理任何状态，避免把可恢复的故障变成强制登出
    console.error('[App] 登录态引导失败，原因:%s（不视为登出）', cause)
  }

  return result
}

watch(
  () => route.name,
  (name) => {

    if (name && excludedRoutes.includes(name)) {
      popupStore.closePopupWebSocket()
      popupStore.hidePopup()
    }
  },
  { immediate: true }
)

/* ============================================================
 * 会话失效统一处理
 * ------------------------------------------------------------
 * 由 api-client 在「刷新令牌被服务端明确拒绝」时派发。
 * 集中在这里跳转，避免各页面自行判断导致行为分叉。
 * ============================================================ */
function handleAuthExpired(e) {
  console.warn('[App] 会话已失效，跳转登录页。原因:', e?.detail?.reason)

  // 凭证已作废，冻结所有 WS 的重连（否则弹窗 / 语音端点会无限重试并被服务端拒绝）
  markSessionEnded()
  popupStore.closePopupWebSocket()
  popupStore.hidePopup()
  secretStore.closeWebSocket()

  // 桌面端回桌面登录页（账号仍在列表），Web 端回登录页
  if (route.path !== '/login' && route.path !== '/desktop-login') {
    returnToLogin(router)
  }
}

onMounted(async () => {
  window.addEventListener(AUTH_EXPIRED_EVENT, handleAuthExpired)

  await bootstrapSession()

  // 主动预刷新定时器：依赖 bootstrapSession 拿到的初始 token，
  // 因此必须放在引导之后调用
  startProactiveTokenRefresh()

  popupStore.loadSoundSettings()

  if (route.name && !excludedRoutes.includes(route.name)) {
    popupStore.initPopupWebSocket()
  }
})

onUnmounted(() => {
  window.removeEventListener(AUTH_EXPIRED_EVENT, handleAuthExpired)
  popupStore.closePopupWebSocket()
  secretStore.closeWebSocket()
})
</script>

<template>
  <router-view />
  <!-- Web / Electron 桌面提醒（右下角浮层） -->
  <MessagePopup />
  <!-- 密聊提醒：固定文案，不显示发送者与内容 -->
  <SecretMessagePopup />
</template>

<style>
* {
  margin: 0;
  padding: 0;
  box-sizing: border-box;
}

html, body, #app {
  height: 100%;
  width: 100%;
  margin: 0;
  padding: 0;
}

body, html {
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
}
</style>
