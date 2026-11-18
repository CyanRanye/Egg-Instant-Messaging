/**
 * 直播观众端 —— TRTC 媒体面
 * ============================================================
 *
 * 只负责拉流：进房、订阅主播画面、切换大小流、离开
 * 房间信息、聊天、在线人数仍走原有 WSS
 */

import TRTC from 'trtc-sdk-v5'
import { loadRtcConfig } from '@/rtc/config.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { enterRoomWithRetry } from './enterRoomWithRetry.js'

/** 弱网自动降档：下行质量分级达到该值即切小流（0 未知 / 1 极好 / 2 好 / 3 一般 / 4 差） */
const BAD_DOWNLINK_QUALITY = 4
/** 判定弱网的下行丢包率阈值 */
const BAD_LOSS_THRESHOLD = 0.1
/** 判定网络恢复的下行丢包率阈值 */
const GOOD_LOSS_THRESHOLD = 0.05
/** 连续多少次「网络良好」才允许升回大流（NETWORK_QUALITY 每 2s 一次，3 次 = 6s） */
const GOOD_STREAK_TO_RECOVER = 3
/**
 * 两次切档之间的最小间隔。降档要快，但升档必须等网络稳定一阵子 ——
 * 否则质量分级在阈值附近抖动时会在大小流之间反复跳，观感比一直卡着还差。
 */
const SWITCH_COOLDOWN_MS = 15000

/** 取一份可用的观众配置；进房永远要新鲜 userSig，所以强制绕过缓存 */
async function fetchViewerConfig(roomKey) {
  const cfg = await loadRtcConfig({ scene: RtcScene.LIVE, roomKey, role: 'audience', force: true })
  if (cfg.mode !== RtcMode.TRTC) {
    throw new Error(`当前 RTC 模式为 ${cfg.mode}，不能使用 TRTC 直播模块`)
  }
  if (!cfg.sdkAppId || !cfg.userSig || !cfg.roomId) {
    throw new Error('TRTC 配置不完整（缺少 sdkAppId / userSig / roomId）')
  }
  return cfg
}

export function createLiveViewerRtc() {
  let trtc = null
  let inRoom = false
  let bound = false
  let epoch = 0
  let hooks = {}
  /** 当前主播的 userId 与流类型，切换清晰度时要用它重新请求画面 */
  let remoteUserId = null
  let remoteStreamType = null
  /** 当前是否使用小流 */
  let useSmall = false
  /** 远端画面是否已经 start 过：startRemoteVideo 不可重复调用，切档要走 updateRemoteVideo */
  let videoStarted = false
  /** 是否允许弱网自动切档。用户手动选过清晰度后关闭，不跟用户意图打架 */
  let autoAdapt = true
  /** 连续「网络良好」次数，用于从小流升回大流 */
  let goodStreak = 0
  /** 上次切档时刻，用于冷却 */
  let lastSwitchAt = 0

  function destroyQuietly() {
    if (!trtc) return
    try { trtc.destroy() } catch { /* ignore */ }
    trtc = null
    bound = false
  }

  /**
   * 请求 / 更新远端画面
   *
   * 不传 view：让 SDK 通过 TRACK 事件把轨道交给我们，由组件自己渲染。
   *
   * 注意 startRemoteVideo 与 updateRemoteVideo 的分工：
   *   - 首次订阅用 startRemoteVideo，重复调用会抛 OPERATION_ABORT: already started
   *   - 切换大流/小流用 updateRemoteVideo（增量更新，可多次调用）
   */
  async function requestVideo() {
    if (!trtc || !remoteUserId) return
    const config = {
      userId: remoteUserId,
      streamType: remoteStreamType,
      view: null,
      option: { small: useSmall },
    }

    try {
      if (videoStarted) {
        await trtc.updateRemoteVideo(config)
      } else {
        await trtc.startRemoteVideo(config)
        videoStarted = true
      }
    } catch (e) {
      // 快速连点可能撞上并发导致的 already started，退化为增量更新再试一次
      if (String(e?.message || e).includes('already started')) {
        videoStarted = true
        await trtc.updateRemoteVideo(config)
        return
      }
      throw e
    }
  }

  /** 切换大小流并重新请求远端画面 */
  async function switchSmall(next) {
    if (!inRoom || !remoteUserId) return
    if (useSmall === next) return
    useSmall = next
    await requestVideo()
  }

  /**
   * 依据下行网络质量自动切档
   *
   * 观众侧看的是下行：downlinkNetworkQuality / downlinkLoss。
   * 降档要快（一次就切），升档要慢（连续多次良好才升），否则会在两档之间来回抖。
   */
  function adaptToNetwork(q) {
    if (!inRoom || !autoAdapt) return
    const now = Date.now()
    // 冷却期内不动作，避免刚切完又被下一次采样推翻
    if (now - lastSwitchAt < SWITCH_COOLDOWN_MS) return

    const downlink = q?.downlinkNetworkQuality ?? 0
    const loss = q?.downlinkLoss ?? 0

    if (downlink >= BAD_DOWNLINK_QUALITY || loss > BAD_LOSS_THRESHOLD) {
      goodStreak = 0
      if (!useSmall) {
        lastSwitchAt = now
        switchSmall(true).catch((e) => console.warn('[trtc] 自动切小流失败', e))
      }
      return
    }
    if (downlink > 0 && downlink <= 2 && loss < GOOD_LOSS_THRESHOLD) {
      goodStreak++
      if (goodStreak >= GOOD_STREAK_TO_RECOVER && useSmall) {
        goodStreak = 0
        lastSwitchAt = now
        switchSmall(false).catch((e) => console.warn('[trtc] 自动切回大流失败', e))
      }
      return
    }
    goodStreak = 0
  }

  function bindEvents() {
    if (!trtc || bound) return
    bound = true

    trtc.on(TRTC.EVENT.REMOTE_VIDEO_AVAILABLE, ({ userId, streamType }) => {
      // 直播场景只有一个上行用户（主播）。只有流身份真的变了才重置 started，
      // 否则 SDK 重复补发同一路可用事件时会误走 startRemoteVideo 并报 already started。
      const changed = remoteUserId !== userId || remoteStreamType !== streamType
      remoteUserId = userId
      remoteStreamType = streamType
      if (changed) videoStarted = false
      requestVideo().catch((e) => console.error('[trtc] 请求远端画面失败', e))
    })

    // 自定义渲染：userId 为空串表示本地轨道，观众端不会出现，直接忽略
    trtc.on(TRTC.EVENT.TRACK, (event) => {
      if (!event?.userId) return
      // 直播房间只有主播一个上行；多流或切大小流的瞬间可能收到上一路的残留事件，
      // 只接受当前订阅的 userId，避免把观众自己/旧轨塞进 <video>。
      if (remoteUserId && event.userId !== remoteUserId) return
      if (event.track?.kind !== 'video') return
      hooks.onVideoTrack?.(event.track)
    })

    trtc.on(TRTC.EVENT.REMOTE_VIDEO_UNAVAILABLE, () => {
      videoStarted = false
      hooks.onVideoGone?.()
    })

    trtc.on(TRTC.EVENT.CONNECTION_STATE_CHANGED, ({ state }) => {
      if (state === 'DISCONNECTED') {
        // 彻底断开：复位在房标记，否则 join() 的幂等守卫会吞掉后续恢复请求
        inRoom = false
        hooks.onDisconnected?.()
      }
      hooks.onStateChange?.(state)
    })

    trtc.on(TRTC.EVENT.KICKED_OUT, () => {
      inRoom = false
      hooks.onError?.(new Error('已被移出直播房间'))
    })

    // 进房后每 2s 触发一次，驱动弱网自动切档
    trtc.on(TRTC.EVENT.NETWORK_QUALITY, (event) => {
      hooks.onNetworkQuality?.(event)
      adaptToNetwork(event)
    })

    trtc.on(TRTC.EVENT.ERROR, (err) => {
      console.error('[trtc] 观众端异常', err)
      hooks.onError?.(new Error(err?.message || '拉流异常'))
    })
  }

  /**
   * 进入直播房间并订阅主播画面
   *
   * @param {object} opts
   * @param {string} opts.roomKey 直播房间号
   * @param {(track: MediaStreamTrack) => void} opts.onVideoTrack 拿到远端视频轨（自行渲染）
   * @param {() => void} [opts.onDisconnected] 连接彻底断开（需要重新进房）
   * @param {(q: object) => void} [opts.onNetworkQuality] 下行网络质量（每 2s）
   */
  async function join({
    roomKey,
    onVideoTrack,
    onVideoGone,
    onStateChange,
    onDisconnected,
    onError,
    onNetworkQuality,
  } = {}) {
    if (inRoom) return
    const myEpoch = ++epoch
    hooks = { onVideoTrack, onVideoGone, onStateChange, onDisconnected, onError, onNetworkQuality }

    await enterRoomWithRetry({
      fetchConfig: () => fetchViewerConfig(roomKey),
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
          scene: TRTC.TYPE.SCENE_LIVE,
          role: TRTC.TYPE.ROLE_AUDIENCE,
          autoReceiveAudio: true,
        })
      },
      dispose: () => {
        destroyQuietly()
        inRoom = false
        videoStarted = false
      },
      isCancelled: () => myEpoch !== epoch,
      onRetry: (attempt, err) => {
        console.warn(`[trtc] 观众进房失败（第 ${attempt} 次），重新签发 userSig 后重试：${err?.message || err}`)
      },
    })

    inRoom = true
    // 晚进房时 REMOTE_VIDEO_AVAILABLE 会在进房后补发，这里不做额外拉流
  }

  /**
   * 手动切换清晰度：true = 小流（流畅档），false = 大流（高清档）
   *
   * 一旦手动选过就把自动切档关掉，否则下一次网络抖动会立刻覆盖用户的选择。
   * 想重新交给自动，显式调 setAutoAdapt(true)。
   */
  async function setSmall(small) {
    autoAdapt = false
    useSmall = !!small
    if (!inRoom || !remoteUserId) return
    await requestVideo()
  }

  /** 是否把清晰度交回给弱网自动切档 */
  function setAutoAdapt(enabled) {
    autoAdapt = !!enabled
    goodStreak = 0
  }

  async function leave() {
    epoch++
    if (!trtc) {
      inRoom = false
      return
    }
    try { await trtc.exitRoom() } catch { /* 已断开时忽略 */ }
    destroyQuietly()
    inRoom = false
    remoteUserId = null
    remoteStreamType = null
    videoStarted = false
    autoAdapt = true
    goodStreak = 0
    lastSwitchAt = 0
    hooks = {}
  }

  /** 页面卸载兜底：退房本身会停止拉流，尽量把信令发出去 */
  function leaveOnUnload() {
    if (!trtc) return
    epoch++
    try {
      Promise.resolve(trtc.exitRoom()).catch(() => {})
    } catch { /* ignore */ }
    inRoom = false
  }

  return {
    join,
    setSmall,
    setAutoAdapt,
    leave,
    leaveOnUnload,
    get inRoom() { return inRoom },
    get hasRemoteVideo() { return !!remoteUserId },
    /** 当前是否因弱网停在小流 */
    get usingSmall() { return useSmall },
    /** 清晰度当前是否由弱网自动决定 */
    get autoAdapting() { return autoAdapt },
  }
}

export default { createLiveViewerRtc }
