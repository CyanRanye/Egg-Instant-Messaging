/**
 * 运行环境判定
 * ------------------------------------------------------------
 * 同一套 Vue3 页面要同时跑在三个壳里：
 *   - Web 浏览器（正常网页）
 *   - Electron 桌面端（window.electronAPI 注入）
 *   - Android APP 端（WebView 套壳，UA 里带 EimApp 标记）
 *
 * 三者的生命周期模型差异很大，这直接决定了 token 续期与心跳策略：
 *
 *   ┌──────────┬────────────────────┬──────────────────────┐
 *   │ 环境      │ 页面刷新/重启时       │ 切后台时              │
 *   ├──────────┼────────────────────┼──────────────────────┤
 *   │ Web      │ 内存清空，须静默续期│ 标签页保活，定时器正常│
 *   │ Electron │ 同上（多窗口）      │ 窗口保活，定时器正常  │
 *   │ APP      │ 同上（WebView 重建）│ **定时器被系统冻结**  │
 *   └──────────┴────────────────────┴──────────────────────┘
 *
 * 所以 APP 端必须额外接管「恢复前台」事件补发心跳，否则
 * 后台超过 Redis TTL(150s) 就会被判为离线，回来时误报顶号。
 */

/** 与 WebViewFactory.buildUserAgent 中的标记保持一致 */
const UA_APP_MARK = 'EimApp'

/**
 * 是否运行在 Android APP 套壳内
 * @returns {boolean}
 */
export function isAndroidApp() {
  if (typeof navigator === 'undefined') return false
  return (navigator.userAgent || '').includes(UA_APP_MARK)
}

/**
 * 是否运行在 Electron 桌面端
 * @returns {boolean}
 */
export function isElectron() {
  if (typeof window === 'undefined') return false
  return !!(window.electronAPI || window.__EIM_ELECTRON__)
}

/**
 * 是否运行在普通浏览器
 * @returns {boolean}
 */
export function isWeb() {
  return !isAndroidApp() && !isElectron()
}

/**
 * 定时器在切后台时是否会被系统冻结
 *
 * 判断依据是宿主平台，而不是「第几层壳」——
 * 未来若有 iOS 套壳，同样返回 true。
 *
 * @returns {boolean}
 */
export function timersFreezeInBackground() {
  return isAndroidApp()
}

/**
 * 刷新令牌接口地址
 *
 * 开发阶段要特别小心：页面走 Vite 的 5173，
 * 而 Cookie 带 Secure 属性，只有 https 响应才写得进去。
 * 因此这里允许通过 VITE_REFRESH_URL 显式指向网关，
 * 避免落到「同源 http 页面 → Cookie 静默丢失」的坑里。
 *
 * @returns {string} 形如 /api/auth/refreshToken 或 https://host:8443/api/auth/refreshToken
 */
export function refreshTokenUrl() {
  const configured = (import.meta.env.VITE_REFRESH_URL || '').trim()
  if (configured) return configured
  return '/api/auth/refreshToken'
}

/**
 * 当前页面是否具备安全上下文
 *
 * 直接打开局域网 IP 时，Chrome 内核不把 http://192.168.x.x 当作
 * 「可信来源」，Secure Cookie 与部分 Web API 会被拒绝。
 *
 * @returns {boolean}
 */
export function isSecureContextAllowed() {
  if (typeof window === 'undefined') return false
  if (window.isSecureContext) return true
  const host = window.location.hostname
  return host === 'localhost' || host === '127.0.0.1' || host === '::1'
}

export default {
  isAndroidApp,
  isElectron,
  isWeb,
  timersFreezeInBackground,
  refreshTokenUrl,
  isSecureContextAllowed,
}

/**
 * 输出一条可读的环境诊断日志
 *
 * 排查「APP 端登录态失效」时，先把这一条打印出来，
 * 基本就能判断问题出在 Cookie 还是心跳链路上。
 */
export function logEnvironmentDiagnostics(extra = {}) {
  if (typeof console === 'undefined') return

  const info = {
    运行环境: isAndroidApp() ? 'Android APP' : isElectron() ? 'Electron' : 'Web',
    页面地址: typeof location !== 'undefined' ? location.origin : '-',
    安全上下文: isSecureContextAllowed(),
    刷新地址: refreshTokenUrl(),
    定时器后台会冻结: timersFreezeInBackground(),
    ...extra,
  }

  console.log('[Env] 环境诊断', info)
  return info
}
