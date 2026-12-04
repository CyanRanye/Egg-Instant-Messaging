/**
 * 静态资源 / WebSocket 地址工具
 * ------------------------------------------------------------
 * Web / Electron 端约定：页面与后端网关同主机，网关固定 8443 端口。
 * 头像等静态资源拼 `https://{hostname}:8443/uploads/...`，
 * WebSocket 拼 `wss://{hostname}:8443`。
 */

/** 后端网关的默认端口 */
const GATEWAY_PORT = 8443

/**
 * Web / Electron 网关基址
 * @returns {string}
 */
function gatewayBase() {
  if (typeof window === 'undefined') return ''
  return `https://${window.location.hostname}:${GATEWAY_PORT}`
}

/**
 * 拼接静态资源完整地址
 *
 * @param {string} path 资源相对路径，如 'uploads/avatar.png' 或 '/uploads/avatar.png'
 * @returns {string} 完整 URL；无法推断主机时返回同源相对路径
 */
export function assetUrl(path) {
  if (!path) return ''

  // 已是完整地址（http/https/data:）则原样返回
  if (/^(https?:)?\/\//i.test(path) || path.startsWith('data:')) {
    return path
  }

  const normalized = path.replace(/^\/+/, '')
  const base = gatewayBase()
  return base ? `${base}/${normalized}` : `/${normalized}`
}

/**
 * 获取用户头像完整地址
 *
 * @param {string|null|undefined} avatar 后端返回的头像文件名
 * @returns {string} 完整头像地址；无头像时返回空字符串
 */
export function avatarUrl(avatar) {
  if (!avatar) return ''
  // 后端可能返回完整 URL，也可能只是文件名，统一交给 assetUrl 处理
  if (/^(https?:)?\/\//i.test(avatar) || avatar.startsWith('data:')) {
    return avatar
  }
  return assetUrl(`uploads/${avatar.replace(/^\/+/, '')}`)
}

/**
 * 获取 WebSocket 基址
 * @returns {string} 形如 wss://192.168.1.100:8443
 */
export function wsBaseUrl() {
  if (typeof window === 'undefined') return ''
  return `wss://${window.location.hostname}:${GATEWAY_PORT}`
}

export default { assetUrl, avatarUrl, wsBaseUrl }
