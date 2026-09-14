/**
 * APP 端静态资源地址工具
 * ------------------------------------------------------------
 * 解决的问题：
 *   项目中大量使用 `https://${window.location.hostname}:8443/uploads/xxx`
 *   拼接头像等静态资源地址。该写法隐含「页面与后端同主机」的前提，
 *   一旦页面部署到独立域名（如 im.example.com），hostname 会变成页面域名，
 *   拼出的 :8443 地址将无法连接。
 *
 * APP 端采用 URL 套壳模式，页面服务器与后端网关往往是不同主机，
 * 因此必须显式配置资源基址，不能依赖 hostname 推断。
 *
 * 配置方式（.env）：
 *   VITE_ASSET_BASE_URL=https://192.168.1.100:8443
 *
 * 回退策略（未配置环境变量时）按运行环境分流，这一点很关键：
 *
 *   ┌──────────────┬────────────────────────────────────────────┐
 *   │ APP 端       │ 同源相对路径，依赖 Nginx 反代 /uploads      │
 *   │ Web/Electron │ https://{hostname}:8443/uploads/...        │
 *   │              │ 与改动前完全一致，避免回归                  │
 *   └──────────────┴────────────────────────────────────────────┘
 *
 * 为什么不能统一走同源：
 *   项目里 20+ 处 Web 页面都硬编码了 `https://${hostname}:8443/uploads/...`，
 *   网关 8443 端口单独暴露、且走 wss。如果让 Web 端也回退到同源，
 *   协议会跟随页面（http 页面 → 明文 ws），与站内其它页面不一致。
 *   因此这里按环境分流：APP 端要「设备无关」，Web 端要「行为不变」。
 */

import { isAndroidApp } from './env.js'

/** 后端网关的默认端口（Web 端历史约定） */
const GATEWAY_PORT = 8443

/** 后端网关的资源基址（不含结尾斜杠） */
const CONFIGURED_BASE = (import.meta.env.VITE_ASSET_BASE_URL || '').replace(/\/+$/, '')

/**
 * Web 端历史默认基址：https://{hostname}:8443
 * 与改动前各页面硬编码的写法保持逐字节一致
 * @returns {string}
 */
function legacyGatewayBase() {
  if (typeof window === 'undefined') return ''
  return `https://${window.location.hostname}:${GATEWAY_PORT}`
}

/**
 * 拼接静态资源完整地址
 *
 * @param {string} path 资源相对路径，如 'uploads/avatar.png' 或 '/uploads/avatar.png'
 * @returns {string} 完整 URL；未配置基址时返回同源相对路径
 */
export function assetUrl(path) {
  if (!path) return ''

  // 已是完整地址（http/https/data:）则原样返回
  if (/^(https?:)?\/\//i.test(path) || path.startsWith('data:')) {
    return path
  }

  const normalized = path.replace(/^\/+/, '')

  if (CONFIGURED_BASE) {
    return `${CONFIGURED_BASE}/${normalized}`
  }

  // APP 端：同源相对路径（依赖 Nginx 反代 /uploads，与页面同协议同主机）
  if (isAndroidApp()) {
    return `/${normalized}`
  }

  // Web / Electron：保持改动前的行为，不引入回归
  const legacy = legacyGatewayBase()
  if (legacy) return `${legacy}/${normalized}`

  return `/${normalized}`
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
 *
 * APP 端页面与网关分离部署时，不能用 hostname + 固定端口推断
 * （设备在哪个网段不确定，网关也不一定暴露 8443）。
 * 因此 APP 端回退到同源，依赖 Nginx 反代 /wss。
 *
 * Web / Electron 端则保持改动前的行为：wss://{hostname}:8443，
 * 避免出现「弹窗 WS 走 ws:// 明文、站内其它 WS 走 wss://」的协议分裂。
 *
 * @returns {string} 形如 wss://192.168.1.100:8443 或 wss://im.example.com
 */
export function wsBaseUrl() {
  const configured = import.meta.env.VITE_WSS_BASE_URL
  if (configured) return configured.replace(/\/+$/, '')

  if (typeof window === 'undefined') return ''

  // APP 端：同源，协议跟随页面（Nginx 反代 /wss）
  if (isAndroidApp()) {
    const proto = window.location.protocol === 'https:' ? 'wss:' : 'ws:'
    return `${proto}//${window.location.host}`
  }

  // Web / Electron：保持改动前各页面的硬编码约定
  return `wss://${window.location.hostname}:${GATEWAY_PORT}`
}

export default { assetUrl, avatarUrl, wsBaseUrl }
