/**
 * 1v1 语音通话 —— TRTC 媒体面
 * ============================================================
 */

import { ref } from 'vue'
import TRTC from 'trtc-sdk-v5'
import { loadRtcConfig } from '@/rtc/config.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { enterRoomWithRetry } from './enterRoomWithRetry.js'

/** 与 useVoiceCall 里的 BAR_COUNT 保持一致 */
const BAR_COUNT = 28
/** 音量回调间隔，150ms 足够让 28 根柱子看起来是连续跳动的 */
const VOLUME_INTERVAL_MS = 150

/** 中间高、两侧低的固定波形，避免每帧随机导致画面抖动 */
const BAR_SHAPE = Array.from({ length: BAR_COUNT }, (_, i) => {
  const x = (i - (BAR_COUNT - 1) / 2) / ((BAR_COUNT - 1) / 2) // -1 ~ 1
  return 0.35 + 0.65 * Math.cos((x * Math.PI) / 2)
})

const CONN_TEXT = {
  CONNECTING: '正在连接语音...',
  CONNECTED: '通话中',
  RECONNECTING: '网络不稳定，正在恢复...',
  DISCONNECTED: '语音已断开',
}

/** 取一份可用的通话配置；通话是短会话，但重进时同样需要新鲜 userSig，所以强制绕过缓存 */
async function fetchCallConfig(roomKey) {
  const cfg = await loadRtcConfig({ scene: RtcScene.CALL, roomKey, force: true })
  if (cfg.mode !== RtcMode.TRTC) {
    throw new Error(`当前 RTC 模式为 ${cfg.mode}，不能使用 TRTC 通话模块`)
  }
  if (!cfg.sdkAppId || !cfg.userSig || !cfg.roomId) {
    throw new Error('TRTC 配置不完整（缺少 sdkAppId / userSig / roomId）')
  }
  return cfg
}

/**
 * @param {object} opts
 * @param {object} [opts.state]
 * @param {import('vue').Ref<number[]>} [opts.state.audioLevels] 由 useVoiceCall 持有的音量柱
 */
export function createCallRtc({ state = {} } = {}) {
  const audioLevels = state.audioLevels ?? ref(new Array(BAR_COUNT).fill(0))

  let trtc = null
  let inRoom = false
  let bound = false
  let hooks = {}
  /**
   * 连接代际：leave() 会自增，进行中的 join() 在每个 await 后校验。
   * 没有这道守卫会出现"孤儿会话"——用户在 join 途中挂断时，
   * leave() 因 trtc 还是 null 直接返回，随后 join 继续建连成功，
   * 通话已结束但 TRTC 房间仍占着，按在房时长持续计费。
   */
  let epoch = 0

  function resetLevels() {
    audioLevels.value = new Array(BAR_COUNT).fill(0)
  }

  function applyVolume(volume) {
    const level = Math.max(0, Math.min(100, volume || 0))
    audioLevels.value = BAR_SHAPE.map((shape) => Math.round(level * shape))
  }

  function destroyQuietly() {
    if (!trtc) return
    try { trtc.destroy() } catch { /* ignore */ }
    trtc = null
    bound = false
  }

  function bindEvents() {
    if (!trtc || bound) return
    bound = true

    // 本地音量：result 里 userId 为空串的那一项就是自己
    trtc.on(TRTC.EVENT.AUDIO_VOLUME, (event) => {
      const mine = event?.result?.find((r) => r.userId === '')
      applyVolume(mine ? mine.volume : 0)
    })

    trtc.on(TRTC.EVENT.CONNECTION_STATE_CHANGED, ({ state: connState }) => {
      if (connState === 'CONNECTED') {
        hooks.onConnected?.()
      } else if (connState === 'RECONNECTING' || connState === 'DISCONNECTED') {
        hooks.onStateChange?.(CONN_TEXT[connState] || '', connState)
      }
    })

    trtc.on(TRTC.EVENT.KICKED_OUT, () => {
      inRoom = false
      hooks.onError?.(new Error('已被移出通话房间'))
    })

    trtc.on(TRTC.EVENT.ERROR, (err) => {
      console.error('[trtc] 通话异常', err)
      hooks.onError?.(new Error(err?.message || '语音异常'))
    })
  }

  /**
   * 进入通话房间并开始推麦克风
   *
   * @param {object} opts
   * @param {string} opts.roomKey  本次通话的 callId
   * @param {Function} [opts.onConnected]   TRTC 连接就绪（用于把通话置为 active）
   * @param {Function} [opts.onStateChange] 重连/断开等状态变化 (text, state)
   * @param {Function} [opts.onError]       致命错误
   */
  async function join({ roomKey, onConnected, onStateChange, onError } = {}) {
    if (inRoom) return
    const myEpoch = ++epoch
    hooks = { onConnected, onStateChange, onError }

    await enterRoomWithRetry({
      fetchConfig: () => fetchCallConfig(roomKey),
      createClient: () => {
        trtc = TRTC.create()
        bindEvents()
        return trtc
      },
      enter: async (client, cfg) => {
        await client.enterRoom({
          sdkAppId: Number(cfg.sdkAppId),
          userId: cfg.userId,
          userSig: cfg.userSig,
          roomId: Number(cfg.roomId),
          // 1v1 用实时通话场景（不区分主播/观众），300 人上限对双人通话绰绰有余
          scene: TRTC.TYPE.SCENE_RTC,
          autoReceiveAudio: true,
        })
        await client.startLocalAudio()
        // 本地音量回调，替代原实现里基于 AnalyserNode 的电平表
        client.enableAudioVolumeEvaluation(VOLUME_INTERVAL_MS)
      },
      dispose: () => {
        destroyQuietly()
        inRoom = false
        resetLevels()
      },
      isCancelled: () => myEpoch !== epoch,
      onRetry: (attempt, err) => {
        console.warn(`[trtc] 通话进房失败（第 ${attempt} 次），重新签发 userSig 后重试：${err?.message || err}`)
      },
    })

    inRoom = true
  }

  /** 静音 / 取消静音。TRTC 的静音是"停止上行"，对端也听不到 */
  async function setMuted(muted) {
    if (!trtc || !inRoom) return
    await trtc.updateLocalAudio({ mute: muted })
    if (muted) resetLevels()
  }

  /** 结束通话，释放麦克风与连接 */
  async function leave() {
    // 必须最先自增：join 途中挂断时 trtc 还是 null，若不先失效代际，
    // 后面的 join 会继续建连并留下孤儿会话
    epoch++
    if (!trtc) {
      inRoom = false
      resetLevels()
      return
    }
    try {
      await trtc.exitRoom()
    } catch { /* 已断开时忽略 */ }
    destroyQuietly()
    inRoom = false
    hooks = {}
    resetLevels()
  }

  /**
   * 页面卸载兜底：跳过等待，直接退房。
   * 与语音房同理——异常掉线会被多计 90 秒。
   */
  function leaveOnUnload() {
    if (!trtc) return
    epoch++
    try {
      Promise.resolve(trtc.exitRoom()).catch(() => {})
    } catch { /* ignore */ }
    inRoom = false
  }

  return { join, setMuted, leave, leaveOnUnload, get inRoom() { return inRoom } }
}

export default { createCallRtc }
