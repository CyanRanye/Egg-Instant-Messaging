import { api } from '@/js/common/api-client.js'

/**
 * 把当前登录窗口提升为「已保存账号」
 * ------------------------------------------------------------
 * 昵称与头像只在真正需要落盘时才拉一次，失败不影响已经完成的登录；
 * 头像交给主进程下载并转 base64，避开渲染进程直连 https://<IP> 的跨域限制。
 *
 * 分区的归属由主进程决定：窗口创建时就分配了 pending accountId，
 * 这里保存账号后，该 id 直接成为账号 id，Cookie 无需搬移。
 */
export async function saveAccountToDevice(username) {
  const eapi = window.electronAPI
  if (!eapi || !eapi.saveAccount || !username) return null

  let nickname = ''
  let avatarPath = ''
  try {
    const resp = await api.get('/profile')
    if (resp && resp.ok) {
      const profile = await resp.json()
      nickname = profile.nickname || ''
      avatarPath = profile.avatar || ''
    }
  } catch (e) {
    console.warn('[保存账号] 拉取资料失败，将只保存账号:', e)
  }

  let avatar = ''
  if (avatarPath && eapi.fetchAvatarBase64) {
    try {
      avatar = await eapi.fetchAvatarBase64(avatarPath)
    } catch (e) {
      console.warn('[保存账号] 头像转存失败:', e)
    }
  }

  try {
    const result = await eapi.saveAccount({ username, nickname, avatar })
    if (!result || !result.success) {
      console.warn('[保存账号] 保存失败:', result && result.error)
    }
    return result
  } catch (e) {
    console.error('[保存账号] 异常:', e)
    return null
  }
}
