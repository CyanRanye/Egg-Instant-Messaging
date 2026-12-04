/**
 * 头像显示工具
 * 用法（工厂函数，接收各页面自己的缓存对象）：
 *   const { getAvatarLetter, getAvatarStyle } = useAvatar({ avatarCache, nicknames: contactNicknames })
 * @param {object} opts
 * @param {object} opts.avatarCache  响应式对象，key=账户号，value=头像 URL 或 null
 * @param {object} [opts.nicknames]  响应式对象，key=账户号，value=昵称（可选）
 */
export function useAvatar({ avatarCache, nicknames } = {}) {
  const cache = avatarCache || {}

  /**
   * 头像占位字：昵称首字优先，支持三种入参：
   *   - 对象：取 nickname || username
   *   - 字符串：先查昵称映射表，查不到就用原值
   *   - 空值：返回 '?'
   * 按 Unicode 码点取首字（Array.from），emoji 昵称不会被截成半个字符。
   */
  function getAvatarLetter(target) {
    let name = ''
    if (target && typeof target === 'object') {
      name = target.nickname || target.username || ''
    } else if (typeof target === 'string') {
      name = (nicknames && nicknames[target]) || target
    }
    return Array.from(name || '?')[0].toUpperCase()
  }

  /**
   * 头像背景样式：缓存里有 URL 就返回铺满背景，否则空对象（走默认占位字）。
   */
  function getAvatarStyle(username) {
    if (cache[username]) {
      return {
        backgroundImage: `url(${cache[username]})`,
        backgroundSize: 'cover',
        backgroundPosition: 'center',
      }
    }
    return {}
  }

  return { getAvatarLetter, getAvatarStyle }
}

export default useAvatar
