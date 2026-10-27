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

  function bindEvents() {
    if (!trtc || bound) return
    bound = true

    trtc.on(TRTC.EVENT.REMOTE_VIDEO_AVAILABLE, ({ userId, streamType }) => {
      // 直播场景只有一个上行用户（主播），直接记录
      remoteUserId = userId
      remoteStreamType = streamType
      // 主播重新开播会重新触发该事件，此时必须走 start 而不是 update
      videoStarted = false
      requestVideo().catch((e) => console.error('[trtc] 请求远端画面失败', e))
    })

    // 自定义渲染：userId 为空串表示本地轨道，观众端不会出现，直接忽略
    trtc.on(TRTC.EVENT.TRACK, (event) => {
      if (!event?.userId) return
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
   */
  async function join({
    roomKey,
    onVideoTrack,
    onVideoGone,
    onStateChange,
    onDisconnected,
    onError,
  } = {}) {
    if (inRoom) return
    const myEpoch = ++epoch
    hooks = { onVideoTrack, onVideoGone, onStateChange, onDisconnected, onError }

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

  /** 切换清晰度：true = 小流（流畅档），false = 大流（高清档） */
  async function setSmall(small) {
    useSmall = !!small
    if (!inRoom || !remoteUserId) return
    await requestVideo()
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
    leave,
    leaveOnUnload,
    get inRoom() { return inRoom },
    get hasRemoteVideo() { return !!remoteUserId },
  }
}

export default { createLiveViewerRtc }
