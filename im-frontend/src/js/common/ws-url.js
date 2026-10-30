import { getDeviceId } from './device-id.js'

/**
 * WebSocket 握手地址统一构造入口
 * ------------------------------------------------------------
 * 解决的问题：
 *   后端 AuthHandshakeInterceptor 从握手 URL 上取 `did`（设备标识），
 *   写进 session 属性后由 OnlineUserService 做设备校验。
 *   但各处手动拼接容易遗漏，因此统一在这里拼接 `did=` ——
 *   漏拼时 deviceId 为 null，markOnline 里的设备校验会被直接跳过，
 *   整条「顶号兜底」链路失效。
 *
 * 约定：
 *   - 值不做 encodeURIComponent。后端 AuthHandshakeInterceptor 用
 *     split('&') / indexOf('=') 手工解析且不做 URL 解码，
 *     JWT 只含 A-Za-z0-9 与 `-` `_` `.`，原样拼接是安全的，也和既有写法一致。
 *   - did 缺失时（极少数降级场景）直接省略该参数，后端会按「无设备标识」处理：
 *     不参与连接计数，也不会把账号拖成离线。
 *
 * @param {string} base 形如 `wss://host:8443/wss/chat` 的基础地址（不含 query）
 * @param {Object} [params] 附加查询参数，值为空字符串 / null / undefined 时自动忽略
 * @returns {string}
 */
export function buildWsUrl(base, params = {}) {
  const parts = []

  const push = (key, value) => {
    if (value === undefined || value === null || value === '') return
    parts.push(`${key}=${value}`)
  }

  for (const [key, value] of Object.entries(params)) {
    push(key, value)
  }
  push('did', getDeviceId())

  return parts.length ? `${base}?${parts.join('&')}` : base
}

export default { buildWsUrl }
