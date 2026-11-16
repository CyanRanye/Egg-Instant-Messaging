/**
 * 滑动验证凭证的本地存储
 * ------------------------------------------------------------
 *
 * 服务端签发凭证后由这里落地，让同一台设备在有效期内免于重复滑动
 */

import { ensureDeviceId } from './device-id.js'

const STORAGE_KEY = 'eim_captcha_pass'
const EXPIRE_MARGIN_MS = 5 * 60 * 1000

function readRaw() {
  try {
    const raw = localStorage.getItem(STORAGE_KEY)
    if (!raw) return null
    const parsed = JSON.parse(raw)
    if (!parsed || typeof parsed.token !== 'string' || !parsed.token) return null
    if (!Number.isFinite(parsed.expiresAt)) return null
    return parsed
  } catch (e) {
    return null
  }
}

/**
 * 读取有效的免验证凭证
 * @returns {{ token: string, expiresAt: number, remainSeconds: number } | null}
 */
export function getCaptchaPass() {
  const stored = readRaw()
  if (!stored) return null

  if (stored.expiresAt - Date.now() <= EXPIRE_MARGIN_MS) {
    clearCaptchaPass()
    return null
  }

  // 设备标识变了（清过缓存 / 换了浏览器 profile），旧凭证不再适用
  const deviceId = ensureDeviceId()
  if (stored.deviceId && deviceId && stored.deviceId !== deviceId) {
    clearCaptchaPass()
    return null
  }

  return {
    token: stored.token,
    expiresAt: stored.expiresAt,
    remainSeconds: Math.max(0, Math.floor((stored.expiresAt - Date.now()) / 1000)),
  }
}

/**
 * 保存服务端签发的凭证
 * @param {{ token: string, expiresAt: number, deviceId?: string }} payload
 * @returns {boolean}
 */
export function setCaptchaPass({ token, expiresAt, deviceId } = {}) {
  if (!token || !Number.isFinite(expiresAt)) return false
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({
      token,
      expiresAt,
      deviceId: deviceId || ensureDeviceId(),
      savedAt: Date.now(),
    }))
    return true
  } catch (e) {
    console.warn('[Captcha] 凭证写入失败:', e)
    return false
  }
}

/**
 * 清除本地凭证（服务端判定失效、用户主动重验时调用）
 */
export function clearCaptchaPass() {
  try {
    localStorage.removeItem(STORAGE_KEY)
  } catch (e) {
    // ignore
  }
}

/**
 * 直接取可用凭证串，没有则返回空字符串
 * @returns {string}
 */
export function getCaptchaToken() {
  const pass = getCaptchaPass()
  return pass ? pass.token : ''
}

/**
 * 剩余有效期的可读描述
 * @param {number} remainSeconds
 * @returns {string}
 */
export function describeCaptchaRemain(remainSeconds) {
  if (!Number.isFinite(remainSeconds) || remainSeconds <= 0) return ''
  const days = Math.floor(remainSeconds / 86400)
  if (days >= 1) return `${days} 天内免验证`
  const hours = Math.floor(remainSeconds / 3600)
  if (hours >= 1) return `${hours} 小时内免验证`
  const minutes = Math.max(1, Math.floor(remainSeconds / 60))
  return `${minutes} 分钟内免验证`
}

export default {
  getCaptchaPass,
  setCaptchaPass,
  clearCaptchaPass,
  getCaptchaToken,
  describeCaptchaRemain,
}
