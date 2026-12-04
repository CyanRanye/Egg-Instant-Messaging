/**
 * 双端共用的本地设置项。
 *
 * 这里的「共用」指 Web 与 Electron 两端都提供同一组选项、行为一致；
 * 两端 origin 不同（Web 走 :8443，Electron 走 :5173），localStorage 互不可见，
 * 因此值各存各的，不做同步。
 */

/** 登录后进入主界面时打开的页面 key */
export const START_PAGE_KEY = 'eim_start_page'

/** 进入直播间时是否默认开启飘屏弹幕 */
export const DANMAKU_DEFAULT_KEY = 'eim.live.danmaku.default'

/** 是否接收异地登录提醒 */
export const REMOTE_LOGIN_ALERT_KEY = 'eim.security.remote_login_alert'

/** 密聊接收模式：none（默认，不接收任何密聊）/ friends（只接收好友）/ all（接收所有） */
export const SECRET_RECEIVE_MODE_KEY = 'eim.secret-chat.receive-mode'

/** 密聊接收弹窗：popup（默认，弹窗）/ silent（拒绝弹窗，完全静默） */
export const SECRET_POPUP_MODE_KEY = 'eim.secret-chat.popup-mode'

/** 起始界面可选项：key 与 MainLayout 的 serviceList 一一对应 */
export const START_PAGE_OPTIONS = [
  { key: 'world-chat', label: '世界频道' },
  { key: 'private-chat', label: '好友聊天' },
  { key: 'group-chat', label: '多人群聊' },
  { key: 'plaza', label: '广场' },
  { key: 'kuolie', label: '扩列' },
  { key: 'voice-chat-room', label: '语音聊天室' },
]

const START_PAGE_KEYS = START_PAGE_OPTIONS.map((item) => item.key)

/** 默认「世界频道」；存量值非法时同样回落到默认，避免主界面白屏 */
export function readStartPage() {
  try {
    const saved = localStorage.getItem(START_PAGE_KEY)
    return START_PAGE_KEYS.includes(saved) ? saved : 'world-chat'
  } catch (e) {
    return 'world-chat'
  }
}

export function writeStartPage(key) {
  if (!START_PAGE_KEYS.includes(key)) return
  try {
    localStorage.setItem(START_PAGE_KEY, key)
  } catch (e) {
    // 隐私模式下不可写，本次选择只在当前会话生效
  }
}

/** 直播弹幕默认开关，未设置时为开启 */
export function readDanmakuDefault() {
  try {
    return localStorage.getItem(DANMAKU_DEFAULT_KEY) !== '0'
  } catch (e) {
    return true
  }
}

export function writeDanmakuDefault(enabled) {
  try {
    localStorage.setItem(DANMAKU_DEFAULT_KEY, enabled ? '1' : '0')
  } catch (e) {
    // 同上
  }
}

/** 异地登录提醒开关，未设置时为开启 */
export function readRemoteLoginAlert() {
  try {
    return localStorage.getItem(REMOTE_LOGIN_ALERT_KEY) !== '0'
  } catch (e) {
    return true
  }
}

export function writeRemoteLoginAlert(enabled) {
  try {
    localStorage.setItem(REMOTE_LOGIN_ALERT_KEY, enabled ? '1' : '0')
  } catch (e) {
    // 同上
  }
}

/** 密聊接收模式，默认 none（不接收任何密聊） */
export function readSecretReceiveMode() {
  try {
    const saved = localStorage.getItem(SECRET_RECEIVE_MODE_KEY)
    return ['none', 'friends', 'all'].includes(saved) ? saved : 'none'
  } catch (e) {
    return 'none'
  }
}

export function writeSecretReceiveMode(mode) {
  try {
    localStorage.setItem(SECRET_RECEIVE_MODE_KEY, mode)
  } catch (e) {
    // 同上
  }
}

/** 密聊接收弹窗，默认 popup */
export function readSecretPopupMode() {
  try {
    const saved = localStorage.getItem(SECRET_POPUP_MODE_KEY)
    return saved === 'silent' ? 'silent' : 'popup'
  } catch (e) {
    return 'popup'
  }
}

export function writeSecretPopupMode(mode) {
  try {
    localStorage.setItem(SECRET_POPUP_MODE_KEY, mode)
  } catch (e) {
    // 同上
  }
}
