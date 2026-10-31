/**
 * 展示名工具
 *
 * 账户号（username）不再直接展示给用户：
 * - username：登录/接口定位/消息归属的唯一依据，注册后不可修改；
 * - nickname：用户可随时修改的展示名，最多 36 个字符，不限语言。
 *
 * 服务端所有对外接口都会带上 nickname（缺失时后端已回退为账户号），
 * 前端统一走这里取展示名，兜底顺序为 nickname → displayName → username。
 */

/** 从用户对象/字符串中取展示名 */
export function displayName(user, fallback = '') {
  if (user === null || user === undefined) return fallback
  if (typeof user === 'string') return user || fallback
  return user.nickname || user.displayName || user.username || fallback
}

/** 取展示名首字（头像占位），按 Unicode 码点切分，避免 emoji 被截成半个字符 */
export function displayInitial(user, fallback = '?') {
  const name = displayName(user, '')
  if (!name) return fallback
  const chars = Array.from(name)
  return (chars[0] || fallback).toUpperCase()
}

/**
 * 按账户号取展示名：配合本地缓存表使用。
 * cache 形如 { [username]: nickname }，取不到时回退账户号本身。
 */
export function nameFromCache(cache, username) {
  if (!username) return ''
  const hit = cache && cache[username]
  return hit || username
}

/** 昵称长度（按 Unicode 码点计，与服务端 NicknameRules 保持一致） */
export function nicknameLength(value) {
  return Array.from(String(value || '')).length
}

/** 与服务端一致的昵称校验，返回错误文案；合法时返回空串 */
export const NICKNAME_MAX_LENGTH = 36
export function validateNickname(value) {
  const trimmed = String(value || '').trim()
  if (!trimmed) return '昵称不能为空'
  if (nicknameLength(trimmed) > NICKNAME_MAX_LENGTH) {
    return `昵称最多 ${NICKNAME_MAX_LENGTH} 个字符`
  }
  return ''
}
