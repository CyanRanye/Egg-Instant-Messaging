/**
 * APP 端本地状态工具
 * ------------------------------------------------------------
 * 解决的问题：
 *   APP 端只做「URL 套壳」，WebView 冷启动时 JS 内存全清，
 *   但 localStorage / Cookie 会保留，容易出现「陈旧状态」问题：
 *     - 上次登录成功，本次打开 APP 却停在登录页，仍带旧 token
 *     - 上次走到启动页就被杀掉，本次进登录页残留 appLoaded 标记
 *
 *   Web 端没有这个问题，因为它靠 URL 驱动（刷新即回登录页）。
 *   APP 端的进程级生命周期必须由 native 层触发，JS 层只能通过
 *   「入口处主动清理」来对齐行为。
 *
 * 设计原则：
 *   本模块只负责「本地标记」的读写与清理，
 *   不碰 accessToken（token-manager 负责）、不碰 refreshToken Cookie。
 */

/** 登录成功标记：由 AppLogin 写入，AppLoging 读取 */
export const SESSION_KEY = 'appSession'

/** 启动页已展示标记：由 AppLoging 写入，用于防止重复进入 */
export const LOADED_KEY = 'appLoaded'

/* 需要在登录页入口清理的全部键 */
const STALE_KEYS = [SESSION_KEY, LOADED_KEY]

/**
 * 清理 APP 端残留状态
 *
 * @param {object}  [options]
 * @param {boolean} [options.force=false] 是否强制清理（登录页入口传 true）
 * @param {boolean} [options.keepLoaded=false] 保留 appLoaded 标记（启动页跳走后可用）
 * @returns {string[]} 实际被清理的键名列表，便于调试
 */
export function purgeStaleAppPrefs(options = {}) {
  const { force = false, keepLoaded = false } = options

  if (!force) return []

  const removed = []

  for (const key of STALE_KEYS) {
    if (keepLoaded && key === LOADED_KEY) continue
    if (localStorage.getItem(key) !== null) {
      localStorage.removeItem(key)
      removed.push(key)
    }
  }

  return removed
}

/**
 * 标记登录成功（供 AppLogin 调用）
 *
 * 存储的是「本地时间戳字符串」而非 true，
 * 便于后续排查「上次登录是什么时候」。
 */
export function markAppSession() {
  try {
    localStorage.setItem(SESSION_KEY, String(Date.now()))
  } catch (e) {
    // 隐私模式 / 存储配额满：静默失败，不影响登录主流程
    console.warn('[app-prefs] 写入 appSession 失败:', e)
  }
}

/**
 * 判断本地是否存在登录成功标记
 * @returns {boolean}
 */
export function hasAppSession() {
  return localStorage.getItem(SESSION_KEY) !== null
}

/**
 * 标记启动页已展示
 */
export function markAppLoaded() {
  try {
    localStorage.setItem(LOADED_KEY, '1')
  } catch (e) {
    console.warn('[app-prefs] 写入 appLoaded 失败:', e)
  }
}

/**
 * 退出登录时调用：清空 APP 端全部本地标记
 * 注意：refreshToken 是 HttpOnly Cookie，需由后端接口清除
 */
export function clearAppSession() {
  return purgeStaleAppPrefs({ force: true })
}

export default {
  SESSION_KEY,
  LOADED_KEY,
  purgeStaleAppPrefs,
  markAppSession,
  hasAppSession,
  markAppLoaded,
  clearAppSession,
}
