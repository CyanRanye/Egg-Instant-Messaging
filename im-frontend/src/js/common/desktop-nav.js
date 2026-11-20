/**
 * 会话结束后的统一落点
 * ------------------------------------------------------------
 * Web 端回登录页；Electron 端回到桌面登录窗——账号仍留在列表里，
 * 用户点一下就能免密再进，而不是落到一个与桌面端无关的网页登录页。
 * 桌面端调用后者会由主进程关闭当前窗口，因此调用后无需再跳路由。
 */
export async function returnToLogin(router) {
  if (typeof window !== 'undefined' && window.electronAPI && window.electronAPI.backToSelector) {
    try {
      await window.electronAPI.backToSelector()
      return
    } catch (e) {
      console.error('[导航] 返回桌面登录页失败:', e)
    }
  }
  if (router) router.push('/login')
}

/**
 * 组件里发现「没有 token」时的统一落点
 * 不要求调用方自己引 router：内部按需取全局路由实例，
 * 这样 Electron 端不会因为一个 location.href 就落到网页登录页
 */
export async function kickToLogin() {
  const { default: router } = await import('@/router')
  return returnToLogin(router)
}
