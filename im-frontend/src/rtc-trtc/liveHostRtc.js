/**
 * 直播主播端 —— TRTC 媒体面
 * ============================================================
 *
 * 只负责推流：进房、推屏幕画面、推混音后的音频、下播释放
 * 房间与聊天（create_room / chat_message / heartbeat）仍走原有 WSS，由 LiveStreamHandler 处理
 */

import TRTC from 'trtc-sdk-v5'
import { loadRtcConfig } from '@/rtc/config.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { enterRoomWithRetry } from './enterRoomWithRetry.js'

/**
 * 分辨率 × 帧率 → 码率（kbps）
 * 屏幕内容以静态画面为主，60fps 只在滚动/播放视频时有意义，因此码率抬约 50%。
 * 这张表是内部推导用，不暴露给用户；用户只选分辨率与帧率。
 */
const BITRATE_TABLE = {
  '1280x720': { 30: 1800, 60: 2800 },
  '1600x900': { 30: 2200, 60: 3400 },
  '1920x1080': { 30: 3000, 60: 4500 },
}

/** 小流（观众"流畅"档）按主流的一半宽高、不高于 15fps 派生 */
function deriveSmallProfile(main) {
  return {
    width: Math.max(320, Math.round(main.width / 2)),
    height: Math.max(180, Math.round(main.height / 2)),
    frameRate: Math.min(main.frameRate, 15),
    bitrate: Math.max(600, Math.round(main.bitrate * 0.25)),
  }
}

/** 按用户选择解析出主流 profile */
export function resolveLiveProfile(width, height, frameRate) {
  const key = `${width}x${height}`
  const fps = frameRate >= 60 ? 60 : 30
  const bitrate = BITRATE_TABLE[key]?.[fps] ?? Math.round((width * height * fps) / 1200)
  const main = { width, height, frameRate: fps, bitrate }
  return { main, small: deriveSmallProfile(main) }
}

/** 取一份可用的主播配置；进房永远要新鲜 userSig，所以强制绕过缓存 */
async function fetchHostConfig(roomKey) {
  const cfg = await loadRtcConfig({ scene: RtcScene.LIVE, roomKey, role: 'anchor', force: true })
  if (cfg.mode !== RtcMode.TRTC) {
    throw new Error(`当前 RTC 模式为 ${cfg.mode}，不能使用 TRTC 直播模块`)
  }
  if (!cfg.sdkAppId || !cfg.userSig || !cfg.roomId) {
    throw new Error('TRTC 配置不完整（缺少 sdkAppId / userSig / roomId）')
  }
  return cfg
}

export function createLiveHostRtc() {
  let trtc = null
  let inRoom = false
  let bound = false
  let epoch = 0
  let hooks = {}

  function destroyQuietly() {
    if (!trtc) return
    try { trtc.destroy() } catch { /* ignore */ }
    trtc = null
    bound = false
  }

  function bindEvents() {
    if (!trtc || bound) return
    bound = true

    trtc.on(TRTC.EVENT.CONNECTION_STATE_CHANGED, ({ state }) => {
      if (state === 'DISCONNECTED') {
        // 彻底断开：复位在房标记。否则 start() 的幂等守卫会把后续恢复请求全部吞掉，
        // 表现为"界面显示还在播、观众看不到画面"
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
      console.error('[trtc] 直播推流异常', err)
      hooks.onError?.(new Error(err?.message || '推流异常'))
    })
  }

  /**
   * 开始推流
   *
   * @param {object} opts
   * @param {string} opts.roomKey               直播房间号（与 WSS 的 roomId 同一个值）
   * @param {MediaStreamTrack} opts.videoTrack  屏幕画面轨
   * @param {MediaStreamTrack} opts.audioTrack  混音后的音频轨（麦克风 + 系统声）
   * @param {{width:number,height:number,frameRate:number}} opts.resolution 开播前用户选择
   * @param {(state: string) => void} [opts.onStateChange]  连接状态变化
   * @param {() => void} [opts.onDisconnected] 连接彻底断开（需要重新进房）
   */
  async function start({
    roomKey,
    videoTrack,
    audioTrack,
    resolution,
    onStateChange,
    onDisconnected,
    onError,
  } = {}) {
    if (inRoom) return
    const myEpoch = ++epoch
    hooks = { onStateChange, onDisconnected, onError }

    if (!videoTrack) throw new Error('缺少视频轨，无法开播')

    const { main, small } = resolveLiveProfile(
      resolution?.width || 1920,
      resolution?.height || 1080,
      resolution?.frameRate || 30
    )

    const { config } = await enterRoomWithRetry({
      fetchConfig: () => fetchHostConfig(roomKey),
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
          role: TRTC.TYPE.ROLE_ANCHOR,
        })
        // 自定义采集：传入现成轨道，SDK 负责编码与分发。
        // 不传 view，本地预览由组件自己的 <video> 渲染，避免 SDK 再插一个 video 元素
        await client.startLocalVideo({
          option: { videoTrack, profile: main, small },
        })
        if (audioTrack) {
          await client.startLocalAudio({ option: { audioTrack } })
        }
      },
      dispose: () => {
        destroyQuietly()
        inRoom = false
      },
      isCancelled: () => myEpoch !== epoch,
      onRetry: (attempt, err) => {
        console.warn(`[trtc] 直播进房失败（第 ${attempt} 次），重新签发 userSig 后重试：${err?.message || err}`)
      },
    })

    inRoom = true
    console.log(`[trtc] 直播推流已就绪 ${main.width}x${main.height}@${main.frameRate} ` +
      `${main.bitrate}kbps（roomId=${config.roomId}），小流 ${small.width}x${small.height}@${small.frameRate} ${small.bitrate}kbps`)
  }

  /** 下播：退房并释放 SDK 实例 */
  async function stop() {
    epoch++
    if (!trtc) {
      inRoom = false
      return
    }
    if (inRoom) {
      try { await trtc.stopLocalAudio() } catch { /* 未推音频时忽略 */ }
      try { await trtc.stopLocalVideo() } catch { /* ignore */ }
      try { await trtc.exitRoom() } catch { /* 已断开时忽略 */ }
    }
    destroyQuietly()
    inRoom = false
    hooks = {}
  }

  /** 页面卸载兜底：退房本身会停止推流，跳过前面几步入房清理，尽量把信令发出去 */
  function leaveOnUnload() {
    if (!trtc) return
    epoch++
    try {
      Promise.resolve(trtc.exitRoom()).catch(() => {})
    } catch { /* ignore */ }
    inRoom = false
  }

  return { start, stop, leaveOnUnload, get inRoom() { return inRoom } }
}

export default { createLiveHostRtc, resolveLiveProfile }
