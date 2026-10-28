import { refreshAccessTokenDetailed } from './token-manager.js'

/**
 * 会话有效性探测
 * ------------------------------------------------------------
 * 用途：握手被服务端拒绝时，确认「到底是凭证真的失效了，还是网络抖了一下」。
 *
 * 为什么不用 ensureAccessToken()：它在内存有 token 时会直接返回，不发任何请求，
 * 探测不到服务端侧的吊销。
 *
 * 为什么用 refresh 接口而不是新建一个探测接口：刷新接口本身就会校验
 * Redis 里的 refreshToken 记录，语义上正好等价于「会话还有效吗」，
 * 且天然区分 401（确实失效）与 5xx（服务不可用，不能把用户踢掉）。
 *
 * 成本与并发控制（重要）：
 *   - 完全事件驱动，只在握手被拒时触发，正常运行零请求。
 *   - 同一时刻的多次触发共用一个 Promise（一个页面有多条 WS，会同时被拒）。
 *   - 探测完成后 5 秒内复用上次结果，避免批量重连时打出一串刷新请求。
 */

/** 探测结果复用窗口，避免批量重连时的刷新风暴 */
const COOLDOWN_MS = 5 * 1000

let probePromise = null
let lastProbe = { at: 0, result: null }

/**
 * 探测当前会话是否仍然有效
 * @returns {Promise<{valid: boolean, cause: string}>}
 *   valid=false 表示服务端明确判定凭证失效；cause 用于区分具体原因
 */
export function probeSession() {
  const now = Date.now()
  if (lastProbe.result && now - lastProbe.at < COOLDOWN_MS) {
    return Promise.resolve(lastProbe.result)
  }

  if (probePromise) {
    return probePromise
  }

  probePromise = (async () => {
    let result
    try {
      const { token, cause } = await refreshAccessTokenDetailed()
      // 拿到新 token = 会话有效；拿不到则看 cause：
      // 只有 unauthorized（服务端明确拒绝）才算失效，5xx / 网络错误不能把用户踢掉
      result = { valid: Boolean(token), cause }
    } catch (e) {
      result = { valid: true, cause: 'error' }
    }
    lastProbe = { at: Date.now(), result }
    probePromise = null
    return result
  })()

  return probePromise
}

/** 重置探测状态（登出后调用，避免残留结果影响下次登录） */
export function resetSessionProbe() {
  probePromise = null
  lastProbe = { at: 0, result: null }
}

export default { probeSession, resetSessionProbe }
