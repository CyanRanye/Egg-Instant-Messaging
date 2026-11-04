/**
 * 远程控屏 —— TRTC 媒体面
 * ============================================================
 * 进房参数由服务端在配对成功时随 WSS 下发给双方（各自 userSig，同一 roomId），
 * 这里不再请求 /api/rtc/config：两端拿到的 mode 与房间号由服务端保证一致，
 * 内网/凭证缺失时服务端会统一下发 native
 */

import TRTC from 'trtc-sdk-v5'

/** 进房最多两次：首次失败销毁实例重建；userSig 有效期内可复用，无需重新签发 */
const ENTER_MAX_ATTEMPTS = 2

/** 校验服务端下发的进房参数，缺一项就明确失败，避免把 undefined 传给 SDK */
function assertConfig(config) {
  if (!config || config.mode !== 'trtc') {
    throw new Error('当前不是 TRTC 模式，不能使用 TRTC 远程控屏模块')
  }
  if (!config.sdkAppId || !config.userId || !config.userSig || !config.roomId) {
    throw new Error('TRTC 进房参数不完整（sdkAppId / userId / userSig / roomId）')
  }
  return config
}

/**
 * 屏幕共享编码档位。
 * 远程控屏是交互场景：按分辨率推导码率上限，配合 SMOOTH 优先保帧率、牺牲一点清晰度。
 * 不设 small（双流）—— 控制端只有一路画面，双流只会多一份编码与上行开销。
 */
function resolveProfile(width, height, frameRate) {
  const w = Math.max(320, Math.min(2560, Math.round(width || 1920)))
  const h = Math.max(240, Math.min(1440, Math.round(height || 1080)))
  const fps = frameRate >= 60 ? 60 : 30
  return {
    width: w,
    height: h,
    frameRate: fps,
    bitrate: Math.max(800, Math.min(4000, Math.round((w * h) / 700))),
  }
}

/** SCENE_RTC 是最基础的 1v1/小房间通话场景，不涉及直播旁路与角色切换 */
function roomParams(config) {
  return {
    sdkAppId: Number(config.sdkAppId),
    userId: config.userId,
    userSig: config.userSig,
    roomId: Number(config.roomId),
    scene: TRTC.TYPE.SCENE_RTC,
    autoReceiveAudio: false,
  }
}

/**
 * 两端共用的会话骨架：进房重试、代际守卫（进房途中被结束不留孤儿房间）、
 * 连接状态与退房释放。
 */
function createRcSession({ onBind, afterEnter }) {
  let trtc = null
  let inRoom = false
  let epoch = 0
  let hooks = {}

  function destroyQuietly(client) {
    if (!client) return
    try { client.destroy() } catch { /* 已销毁时忽略 */ }
    if (client === trtc) trtc = null
  }

  function bindEvents(client) {
    client.on(TRTC.EVENT.CONNECTION_STATE_CHANGED, ({ state }) => {
      hooks.onStateChange?.(state)
      if (state === 'DISCONNECTED') {
        // 彻底断开（SDK 自身重连已失败）：结束本次控制，避免被控端一直处在"被控中"
        inRoom = false
        hooks.onFatal?.(new Error('TRTC 连接已断开'))
      }
    })
    client.on(TRTC.EVENT.KICKED_OUT, () => {
      inRoom = false
      hooks.onFatal?.(new Error('已被移出 TRTC 房间'))
    })
    client.on(TRTC.EVENT.ERROR, (err) => {
      console.error('[trtc][远程控屏] SDK 异常', err)
      hooks.onError?.(new Error(err?.message || 'TRTC 异常'))
    })
    client.on(TRTC.EVENT.NETWORK_QUALITY, (q) => hooks.onNetworkQuality?.(q))
    onBind?.(client, () => hooks)
  }

  async function start(opts = {}) {
    if (inRoom) return
    const myEpoch = ++epoch
    hooks = {
      onStateChange: opts.onStateChange,
      onNetworkQuality: opts.onNetworkQuality,
      onFatal: opts.onFatal,
      onError: opts.onError,
      onRetry: opts.onRetry,
      onVideoTrack: opts.onVideoTrack,
      onVideoGone: opts.onVideoGone,
    }
    const config = assertConfig(opts.config)
    const params = roomParams(config)

    for (let attempt = 1; attempt <= ENTER_MAX_ATTEMPTS; attempt++) {
      const client = TRTC.create()
      bindEvents(client)
      try {
        await client.enterRoom(params)
        if (myEpoch !== epoch) {
          try { await client.exitRoom() } catch { /* ignore */ }
          destroyQuietly(client)
          throw new Error('会话已结束')
        }
        await afterEnter?.(client, opts)
        if (myEpoch !== epoch) {
          try { await client.exitRoom() } catch { /* ignore */ }
          destroyQuietly(client)
          throw new Error('会话已结束')
        }
        trtc = client
        inRoom = true
        return
      } catch (e) {
        destroyQuietly(client)
        if (myEpoch !== epoch || attempt === ENTER_MAX_ATTEMPTS) throw e
        console.warn(`[trtc][远程控屏] 进房失败（第 ${attempt} 次），重建实例重试：${e?.message || e}`)
      }
    }
  }

  /** 结束控制：停推流、退房、销毁实例。可安全重复调用 */
  async function leave() {
    epoch++
    const client = trtc
    trtc = null
    inRoom = false
    hooks = {}
    if (!client) return
    try { await client.stopLocalVideo() } catch { /* 控制端没推过流 */ }
    try { await client.exitRoom() } catch { /* 已断开时忽略 */ }
    destroyQuietly(client)
  }

  /** 页面卸载兜底：不等待退房返回，尽量把退出信令发出去，避免持续在房 */
  function leaveOnUnload() {
    if (!trtc) return
    epoch++
    const client = trtc
    trtc = null
    inRoom = false
    try { Promise.resolve(client.exitRoom()).catch(() => {}) } catch { /* ignore */ }
  }

  return {
    start,
    leave,
    leaveOnUnload,
    get inRoom() { return inRoom },
  }
}

/**
 * 被控端（推流）：把 RemoteControl#startScreenCapture 采集到的屏幕视频轨交给 SDK。
 * 不调 startScreenShare —— 屏幕直接作为主流推送，避免辅流带来的订阅复杂度。
 */
export function createRcHostRtc() {
  return createRcSession({
    afterEnter: async (client, opts) => {
      const track = opts.videoTrack
      if (!track) throw new Error('缺少屏幕视频轨，无法推送画面')
      const profile = resolveProfile(opts.screenWidth, opts.screenHeight, opts.frameRate || 30)
      await client.startLocalVideo({
        option: {
          videoTrack: track,
          profile,
          qosPreference: TRTC.TYPE.QOS_PREFERENCE_SMOOTH,
        },
      })
    },
  })
}

/**
 * 控制端（拉流）：订阅被控端的主视频流，通过 TRACK 事件把轨道交给页面自行渲染，
 * 复用原有的 <video> 与坐标映射逻辑。
 */
export function createRcControllerRtc() {
  let remoteUserId = null
  let remoteStreamType = null
  let videoStarted = false

  async function requestVideo(client, getHooks) {
    if (!remoteUserId) return
    const params = {
      userId: remoteUserId,
      streamType: remoteStreamType,
      view: null,
    }
    try {
      if (videoStarted) {
        await client.updateRemoteVideo(params)
      } else {
        await client.startRemoteVideo(params)
        videoStarted = true
      }
    } catch (e) {
      if (String(e?.message || e).includes('already started')) {
        videoStarted = true
        await client.updateRemoteVideo(params)
        return
      }
      throw e
    }
  }

  return createRcSession({
    onBind: (client, getHooks) => {
      client.on(TRTC.EVENT.REMOTE_VIDEO_AVAILABLE, ({ userId, streamType }) => {
        remoteUserId = userId
        remoteStreamType = streamType
        // 对方重新推流会再次触发该事件，必须重新 start 而不是 update
        videoStarted = false
        requestVideo(client, getHooks).catch((e) => console.error('[trtc][远程控屏] 订阅远端画面失败', e))
      })
      client.on(TRTC.EVENT.TRACK, (event) => {
        if (!event?.userId) return // 本地轨道 userId 为空串
        if (event.track?.kind !== 'video') return
        getHooks().onVideoTrack?.(event.track)
      })
      client.on(TRTC.EVENT.REMOTE_VIDEO_UNAVAILABLE, () => {
        videoStarted = false
        getHooks().onVideoGone?.()
      })
    },
  })
}

export default { createRcHostRtc, createRcControllerRtc }
