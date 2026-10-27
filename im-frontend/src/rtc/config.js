/**
 * RTC 模式解析
 * ============================================================
 *
 * 模式由后端从 Nacos 读取后下发（服务启动时确定，运行期不切换）。
 *
 * 三条取值优先级（从高到低）：
 *   1. 本地覆盖（localStorage）——方便在公网环境模拟内网实现
 *   2. 后端下发 —— 正常路径，带 60s 进程内缓存
 *   3. 兜底 —— 有历史成功值用历史值，否则 native
 *
 */

import { api } from '@/js/common/api-client.js'
import { RtcMode, RtcScene } from './contract.js'

const CACHE_TTL_MS = 60_000
const OVERRIDE_KEY = 'eim:rtc-mode-override'
const VALID_MODES = new Set([RtcMode.NATIVE, RtcMode.TRTC])
const VALID_SCENES = new Set(Object.values(RtcScene))

/** scene -> { at, value } */
const cache = new Map()
/** scene -> 最近一次成功下发的模式，用于网络异常时兜底 */
const lastKnown = new Map()

/** 归一化场景，非法值一律按 call 处理（与后端白名单保持一致） */
export function normalizeScene(scene) {
  return VALID_SCENES.has(scene) ? scene : RtcScene.CALL
}

/** 设置本地模式覆盖；传 null 清除。仅调试用，不要在生产代码里调用 */
export function setModeOverride(mode) {
  try {
    if (mode == null) {
      localStorage.removeItem(OVERRIDE_KEY)
      cache.clear()
      return
    }
    if (!VALID_MODES.has(mode)) {
      throw new Error(`非法模式: ${mode}`)
    }
    localStorage.setItem(OVERRIDE_KEY, mode)
    cache.clear()
  } catch (e) {
    console.warn('[rtc] 设置模式覆盖失败', e)
  }
}

/** 读取本地覆盖，没有则返回 null */
export function getModeOverride() {
  try {
    const v = localStorage.getItem(OVERRIDE_KEY)
    return VALID_MODES.has(v) ? v : null
  } catch {
    return null
  }
}

/** 清空模式缓存（切换 Nacos 后想让页面立刻生效时调用） */
export function clearRtcConfigCache() {
  cache.clear()
}

/**
 * 解析当前生效的 RTC 配置
 *
 * @param {object} opts
 * @param {string} opts.scene  live | call | voiceroom
 * @param {string} [opts.roomKey] 业务房间标识；trtc 模式下后端据此分配数字房间号
 * @param {boolean} opts.force 忽略缓存，强制拉取
 * @returns {Promise<{mode: string, scene: string, roomId?: number, userId?: string, userSig?: string, source: string}>}
 */
export async function loadRtcConfig({ scene = RtcScene.CALL, roomKey = null, role = null, force = false } = {}) {
  const normalized = normalizeScene(scene)
  // trtc 模式下不同房间会拿到不同的 roomId，缓存必须按房间隔离，否则会串房；
  // role 也要进 key：直播场景主播/观众拿到的 role 不同
  const cacheKey = `${normalized}:${roomKey ?? ''}:${role ?? ''}`

  // 1. 本地覆盖
  const override = getModeOverride()
  if (override) {
    return { mode: override, scene: normalized, source: 'override' }
  }

  // 2. 进程内缓存
  const hit = cache.get(cacheKey)
  if (!force && hit && Date.now() - hit.at < CACHE_TTL_MS) {
    return { ...hit.value, source: 'cache' }
  }

  // 3. 后端下发
  try {
    const qs = new URLSearchParams({ scene: normalized })
    if (roomKey) qs.set('roomKey', roomKey)
    if (role) qs.set('role', role)
    const res = await api.get(`/rtc/config?${qs.toString()}`)
    const data = await res.json()
    const mode = VALID_MODES.has(data?.mode) ? data.mode : RtcMode.NATIVE

    if (data?.mode && !VALID_MODES.has(data.mode)) {
      console.warn(`[rtc] 后端返回未知模式 ${data.mode}，回落到 native`)
    }

    // 展开顺序即优先级：后端字段先透传（接 TRTC 后会带 sdkAppId / userId / userSig / roomId），
    // 再用校验后的值覆盖，避免后端给了非法 mode 却把前端带偏
    const value = {
      ...data,
      mode,
      scene: normalizeScene(data?.scene ?? normalized),
    }

    cache.set(cacheKey, { at: Date.now(), value })
    lastKnown.set(cacheKey, mode)
    return { ...value, source: 'remote' }
  } catch (e) {
    // 4. 兜底
    const fallback = lastKnown.get(cacheKey) ?? RtcMode.NATIVE
    console.error(`[rtc] 拉取模式失败，回落到 ${fallback}`, e)
    return { mode: fallback, scene: normalized, source: 'fallback' }
  }
}

export default { loadRtcConfig, clearRtcConfigCache, setModeOverride, getModeOverride, normalizeScene }
