/**
 * 运行环境与请求地址配置
 * ------------------------------------------------------------
 * 刷新令牌接口地址
 *
 * 开发阶段页面走 Vite 的 5173，而 Cookie 带 Secure 属性时
 * 只有 https 响应才写得进去，因此允许通过 VITE_REFRESH_URL
 * 显式指向网关。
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
  refreshTokenUrl,
  isSecureContextAllowed,
}
