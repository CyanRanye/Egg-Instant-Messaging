<script setup>
import { onMounted, onUnmounted, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { api, startProactiveTokenRefresh, AUTH_EXPIRED_EVENT } from '@/js/common/api-client.js'
import { bootstrapAuth, getAccessToken, BootstrapResult } from '@/js/common/token-manager.js'
import { installLifecycleBridge, onForeground } from '@/js/common/lifecycle.js'
import { isAndroidApp, logEnvironmentDiagnostics } from '@/js/common/env.js'
import { hasRefreshCookieHint } from '@/js/common/token-manager.js'
import { clearAppSession } from '@/js/common/app-prefs.js'
import { useMessagePopupStore } from '@/stores/messagePopup.js'
import MessagePopup from '@/views/MessagePopup.vue'

const route = useRoute()
const router = useRouter()
const popupStore = useMessagePopupStore()

const excludedRoutes = [
  'home',
  'login',
  'register',
  'logging',
  'email-login',
  'admin-login',
  'admin',
  'app-login',
  'app-loading'
]

/** 允许发起 WebSocket 的路由白名单 */
const WS_ALLOWED_ROUTES = ['main', 'app-main']

/**
 * 当前是否运行在 APP 套壳内
 * 用来关掉纯桌面场景的能力（消息弹窗浮层 / 弹窗 WebSocket）。
 * 只在初始化时算一次：运行环境在单次会话内不会变。
 */
const isAppShell = isAndroidApp()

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
let authReady = false

async function bootstrapSession() {
  const { result, token, cause } = await bootstrapAuth()

  if (result === BootstrapResult.OK) {
    authReady = true
    console.log('[App] 登录态引导成功（来源:%s）', cause)
  } else if (result === BootstrapResult.NO_CREDENTIAL) {
    authReady = false
    console.warn('[App] 未检测到有效登录凭据，需重新登录')
  } else {
    // 环境/网络异常：不清理任何状态，避免把可恢复的故障变成强制登出
    authReady = false
    console.error('[App] 登录态引导失败，原因:%s（不视为登出）', cause)
  }

  // 诊断日志：把判定依据一并打出来，便于对照排查
  if (isAndroidApp()) {
    logEnvironmentDiagnostics({
      引导结果: result,
      失败原因: cause,
      拿到令牌: !!token,
      'Cookie痕迹(仅诊断)': hasRefreshCookieHint(),
    })
  }

  return result
}

watch(
  () => route.name,
  (name) => {
    // 进入 admin 路由时，关闭 WebSocket 连接并隐藏弹窗
    // 控制台模式不需要任何 WebSocket 功能
    if (name === 'admin') {
      popupStore.hidePopup()
      popupStore.closePopupWebSocket()
    }
    // 其他排除路由只隐藏弹窗
    else if (name && excludedRoutes.includes(name)) {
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

  popupStore.closePopupWebSocket()
  popupStore.hidePopup()

  // APP 端回 APP 专属登录页，Web/Electron 回 Web 登录页
  const target = isAndroidApp() ? '/app/login' : '/login'
  if (route.path !== target) {
    clearAppSession()
    router.replace(target)
  }
}

/* ============================================================
 * 前后台切换
 * ------------------------------------------------------------
 * WebView 切后台后定时器被冻结，心跳停发。
 * 恢复前台时必须立刻补一次心跳，否则服务端在线键会因 TTL 过期而消失，
 * 随后的设备校验会误报「账号在其他设备登录」。
 * ============================================================ */
async function handleForeground() {
  if (!getAccessToken()) {
    // 后台期间可能被登出/换号，回到前台重新引导一次
    await bootstrapSession()
    return
  }

  // 只有进入主界面的路由才需要发心跳
  if (!WS_ALLOWED_ROUTES.includes(route.name)) return

  try {
    await api.post('/users/heartbeat')
      console.log('[App] 回前台补发心跳完成')
      // 心跳成功说明在线键已续上，顺带把被冻结期间可能累积的弹窗连接恢复。
      // 注意这里只恢复 Web/Electron 的 'main' 弹窗连接：
      // APP 端('app-main')不建弹窗 WS，而是用 AppMain 里那条私聊连接 +
      // 原生通知，再恢复弹窗连接会白白多占一条长连接，还会覆盖私聊的会话路由。
      if (route.name === 'main' && !popupStore.inPrivateChat) {
        popupStore.resumePopupWebSocket()
      }
  } catch (e) {
    console.warn('[App] 回前台补发心跳失败:', e)
  }
}

onMounted(async () => {
  // 先装生命周期桥，保证之后的任何前后台切换都能被感知
  installLifecycleBridge()
  onForeground(handleForeground)

  window.addEventListener(AUTH_EXPIRED_EVENT, handleAuthExpired)

  await bootstrapSession()

  // 主动预刷新定时器：依赖 bootstrapSession 拿到的初始 token，
  // 因此必须放在引导之后调用（原实现在 token 为空时是空转的）
  startProactiveTokenRefresh()

  popupStore.loadSoundSettings()

  // 消息弹窗 WebSocket 只在 Web / Electron 端建立。
  // APP 端用的是 AppMain 里那条私聊连接 + 原生通知，
  // 再开一条弹窗连接纯属浪费：既多占一条长连接，
  // 收到的消息也没有承接的 UI（MessagePopup 组件在 APP 端不渲染）。
  const canInitWs = route.name !== 'admin' && !isAppShell

  if (canInitWs) {
    popupStore.initPopupWebSocket()
  }
})

onUnmounted(() => {
  window.removeEventListener(AUTH_EXPIRED_EVENT, handleAuthExpired)
  popupStore.closePopupWebSocket()
})
</script>

<template>
  <router-view />
  <!--
    消息弹窗是 Web 端 / Electron 端的桌面提醒（右下角浮层）。
    APP 端已有原生通知与私聊页内的未读红点，
    弹窗会遮挡窄屏内容，因此 APP 端整体不渲染。
    store 侧的 WebSocket 也同步不建立（见 onMounted 的 canInitWs）。
  -->
  <MessagePopup v-if="!isAppShell" />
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
