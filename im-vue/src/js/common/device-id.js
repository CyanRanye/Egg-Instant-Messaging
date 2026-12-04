/**
 * 设备标识管理
 * ------------------------------------------------------------
 *
 * 策略：
 *   - 统一存取入口，缺失时给出可识别的降级行为（而非静默跳过）
 *   - 优先采用服务端下发的 deviceId（权威值）
 *   - 本地生成时使用更可靠的随机源，降低碰撞概率
 */

/** 存储键名 */
export const DEVICE_ID_KEY = 'deviceId'

/**
 * 读取本地设备标识
 * @returns {string} 不存在时返回空字符串
 */
export function getDeviceId() {
  try {
    return localStorage.getItem(DEVICE_ID_KEY) || ''
  } catch (e) {
    return ''
  }
}

/**
 * 写入设备标识
 * @param {string} id
 * @returns {boolean} 是否写入成功
 */
export function setDeviceId(id) {
  if (!id) return false
  try {
    localStorage.setItem(DEVICE_ID_KEY, id)
    return true
  } catch (e) {
    console.error('[DeviceId] 写入失败:', e)
    return false
  }
}

/**
 * 生成新的设备标识
 *
 * 优先使用 crypto.randomUUID（现代浏览器支持），
 * 不可用时退回随机串 + 时间戳组合。
 *
 * @returns {string}
 */
export function generateDeviceId() {
  const cryptoObj = typeof crypto !== 'undefined' ? crypto : null

  if (cryptoObj && typeof cryptoObj.randomUUID === 'function') {
    try {
      return cryptoObj.randomUUID()
    } catch (e) {
      // 部分环境在非安全上下文下会抛异常，继续走降级分支
    }
  }

  const random = Math.random().toString(36).slice(2, 11)
  const random2 = Math.random().toString(36).slice(2, 11)
  return `device-${random}-${random2}-${Date.now().toString(36)}`
}

/**
 * 获取设备标识，不存在则生成并持久化
 *
 * @param {object} [options]
 * @param {boolean} [options.serverIssued] 是否优先采用服务端下发的值
 * @param {string}  [options.authoritative] 服务端下发的权威 deviceId
 * @returns {string}
 */
export function ensureDeviceId(options = {}) {
  const { serverIssued = false, authoritative = '' } = options

  // 服务端下发的值最可信：它是 Redis 里实际记录的那一份
  if (serverIssued && authoritative) {
    setDeviceId(authoritative)
    return authoritative
  }

  const existing = getDeviceId()
  if (existing) return existing

  const fresh = generateDeviceId()
  setDeviceId(fresh)
  return fresh
}

/**
 * 清除设备标识
 *
 * ⚠️ 只允许在「用户显式清除全部本地数据」时调用，**不要用于登出**。
 *
 * deviceId 是这台设备的身份（不是会话凭证），滑动验证的免验证凭证、
 * 在线设备判定都按它绑定。登出时清掉会让下次进登录页生成新的随机 ID，
 * 免验证凭证因「设备不一致」被本地作废 —— 表现就是每次登录都要重新滑动。
 */
export function clearDeviceId() {
  try {
    localStorage.removeItem(DEVICE_ID_KEY)
  } catch (e) {
    // ignore
  }
}

export default {
  DEVICE_ID_KEY,
  getDeviceId,
  setDeviceId,
  generateDeviceId,
  ensureDeviceId,
  clearDeviceId,
}
