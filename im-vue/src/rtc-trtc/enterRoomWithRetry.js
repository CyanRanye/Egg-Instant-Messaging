/**
 * 带「重签重试」的进房执行器
 * ============================================================
 *
 * 四个 TRTC 场景（直播主播/直播观众/1v1通话/语音房）的进房流程结构相同：
 *   取配置 → 建 SDK 实例 → 进房 → 做后续动作（开麦/推流）
 * 失败最常见的原因是 userSig 失效（长会话、换设备、服务端时钟偏差），
 * 此时唯一的解法是重新签发再进一次。
 *
 * 这里把"取配置 / 建实例 / 进房 / 销毁 / 取消判定"抽成回调，四个模块共用同一套重试语义，
 *
 * 约定：
 *   - fetchConfig() 必须自己带 force: true（进房永远要新鲜 userSig）；
 *   - dispose(client) 必须能安全地重复调用；
 *   - isCancelled() 用于进房途中被用户取消（挂断/下播/退出页面）时及时收尾，
 *     避免留下"人已走、房间还占着"的孤儿会话（会持续计费）。
 */

/** 默认最多进两次：首次失败 → 重签 → 再试一次 */
export const ENTER_MAX_ATTEMPTS = 2

/**
 * @param {object} opts
 * @param {() => Promise<object>} opts.fetchConfig 取配置（需自带 force: true）
 * @param {() => object} opts.createClient 创建 SDK 实例并绑定事件
 * @param {(client: object, config: object) => Promise<void>} opts.enter 进房 + 后续动作
 * @param {(client: object) => void} opts.dispose 失败/取消时销毁实例
 * @param {() => boolean} [opts.isCancelled] 是否已被取消
 * @param {(attempt: number, error: Error) => void} [opts.onRetry] 重试前的回调（打日志用）
 * @param {number} [opts.maxAttempts]
 * @returns {Promise<{client: object, config: object}>}
 */
export async function enterRoomWithRetry({
  fetchConfig,
  createClient,
  enter,
  dispose,
  isCancelled = () => false,
  onRetry,
  maxAttempts = ENTER_MAX_ATTEMPTS,
}) {
  let config = await fetchConfig()
  if (isCancelled()) throw new Error('已取消')

  let lastError = null

  for (let attempt = 1; attempt <= maxAttempts; attempt++) {
    const client = createClient()
    try {
      await enter(client, config)

      // 进房成功但期间用户已取消：必须立刻退房，否则这个房间会一直占着并持续计费
      if (isCancelled()) {
        try { await client.exitRoom() } catch { /* ignore */ }
        dispose(client)
        throw new Error('已取消')
      }

      return { client, config }
    } catch (e) {
      lastError = e
      dispose(client)

      if (isCancelled()) throw e
      if (attempt === maxAttempts) break

      onRetry?.(attempt, e)
      // 重新签发 userSig 后再试；fetchConfig 内部已是 force: true，拿到的一定是新签名
      try {
        config = await fetchConfig()
      } catch (cfgErr) {
        throw cfgErr
      }
    }
  }

  throw lastError
}

export default { enterRoomWithRetry, ENTER_MAX_ATTEMPTS }
