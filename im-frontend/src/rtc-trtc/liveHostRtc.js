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
 *
 * 只在 1080p 两档上小幅上调（原 3000/4500 → 3200/5000），给高动态留一点余量；
 * 720p/900p 维持原值。之前一次性抬到 3600/6000 属于过激：码率目标抬上去之后，
 * 上行一旦跟不上，编码器会持续处在拥塞调整里，静态场景也会被拖累。
 *
 * 这张表是内部推导用，不暴露给用户；用户只选分辨率与帧率。
 */
const BITRATE_TABLE = {
  '1280x720': { 30: 1800, 60: 2800 },
  '1600x900': { 30: 2200, 60: 3400 },
  '1920x1080': { 30: 3200, 60: 5000 },
}

/**
 * 上行弱网降档档位（0 = 满档）
 *
 * 降档只动码率，帧率尽量不动：屏幕共享的卡顿感主要来自掉帧，
 * 配合 QOS_PREFERENCE_SMOOTH，SDK 会优先保帧率、牺牲清晰度。
 * 只有在最差档才允许砍帧率，避免彻底拖垮。
 */
const MAX_DEGRADE_LEVEL = 2
/** 需要连续多少次「网络良好」才允许回升一档（NETWORK_QUALITY 每 2s 一次，3 次 = 6s） */
const GOOD_STREAK_TO_RECOVER = 3
/** 判定弱网的上行丢包率阈值 */
const BAD_LOSS_THRESHOLD = 0.1
/** 判定网络恢复的上行丢包率阈值 */
const GOOD_LOSS_THRESHOLD = 0.05

/** 小流（观众"流畅"档）按主流的一半宽高、不高于 15fps 派生 */
function deriveSmallProfile(main) {
  return {
    width: Math.max(320, Math.round(main.width / 2)),
    height: Math.max(180, Math.round(main.height / 2)),
    frameRate: Math.min(main.frameRate, 15),
    bitrate: Math.max(600, Math.round(main.bitrate * 0.25)),
  }
}

/**
 * 按档位派生降档后的主流 profile
 *
 * @param {{width:number,height:number,frameRate:number,bitrate:number}} main 开播时的满档 profile
 * @param {number} level 0 = 满档，1 = 中等，2 = 最低
 */
function deriveDegradedProfile(main, level) {
  if (level <= 0) return { ...main }
  if (level === 1) {
    return { ...main, bitrate: Math.max(600, Math.round(main.bitrate * 0.6)) }
  }
  return {
    ...main,
    frameRate: Math.max(15, Math.round(main.frameRate / 2)),
    bitrate: Math.max(400, Math.round(main.bitrate * 0.35)),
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
  /** 开播时按用户选择推导出的满档 profile，降档以它为基准 */
  let baseProfile = null
  /** 当前实际生效的 profile */
  let activeProfile = null
  /** 小流 profile，随主流一起推，降档时不变 */
  let smallProfile = null
  /** 当前降档档位：0 = 满档 */
  let degradeLevel = 0
  /** 连续「网络良好」次数，用于回升档位 */
  let goodStreak = 0
  /** 档位切换进行中，避免 2s 一次的事件并发调用 updateLocalVideo */
  let adapting = false
  /** 最近一次网络质量快照，供外部统计面板读取 */
  let lastQuality = null
  /**
   * 是否开启弱网自动降档。默认关闭。
   *
   * updateLocalVideo 每次调用都可能触发编码器重配置；而网络质量分级常在 3~4 之间
   * 抖动，很容易形成「降档 → 回升 → 再降档」的循环，编码器反复重配置反而制造卡顿。
   * 在真机上确认降档确实生效且不会来回抖之后再打开（start 时传 autoAdapt: true）。
   */
  let autoAdapt = false

  /**
   * 切换编码档位
   *
   * updateLocalVideo 是增量更新，可重复调用。失败时保持当前档位，
   * 绝不能让降档失败把整路推流搞挂。
   */
  async function applyProfile(level) {
    if (!trtc || !inRoom || !baseProfile) return
    const next = deriveDegradedProfile(baseProfile, level)
    if (activeProfile &&
        next.bitrate === activeProfile.bitrate &&
        next.frameRate === activeProfile.frameRate) {
      return
    }
    adapting = true
    try {
      await trtc.updateLocalVideo({
        option: {
          profile: next,
          small: smallProfile,
          qosPreference: TRTC.TYPE.QOS_PREFERENCE_SMOOTH,
        },
      })
      degradeLevel = level
      activeProfile = next
      console.warn(`[trtc] 上行自适应：档位 ${level} → ${next.width}x${next.height}@${next.frameRate} ${next.bitrate}kbps`)
      hooks.onProfileChange?.(level, next)
    } catch (e) {
      console.warn('[trtc] 调整编码档位失败，保持当前档位', e)
    } finally {
      adapting = false
    }
  }

  /**
   * 依据上行网络质量做档位自适应
   *
   * @param {{uplinkNetworkQuality:number,uplinkLoss:number}} q NETWORK_QUALITY 事件载荷
   */
  function adaptToNetwork(q) {
    if (!autoAdapt) return
    if (!inRoom || !baseProfile || adapting) return
    const quality = q?.uplinkNetworkQuality ?? 0
    const loss = q?.uplinkLoss ?? 0

    if (quality >= 4 || loss > BAD_LOSS_THRESHOLD) {
      goodStreak = 0
      if (degradeLevel < MAX_DEGRADE_LEVEL) applyProfile(degradeLevel + 1)
      return
    }
    if (quality > 0 && quality <= 2 && loss < GOOD_LOSS_THRESHOLD) {
      goodStreak++
      // 回升比下降更保守，避免档位来回抖动
      if (goodStreak >= GOOD_STREAK_TO_RECOVER && degradeLevel > 0) {
        goodStreak = 0
        applyProfile(degradeLevel - 1)
      }
      return
    }
    goodStreak = 0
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

    // 进房后每 2s 触发一次，同时承担「统计展示」与「降档触发」两件事。
    // SDK 未暴露 getStats()，这是唯一的上行观测入口。
    trtc.on(TRTC.EVENT.NETWORK_QUALITY, (event) => {
      lastQuality = event
      hooks.onNetworkQuality?.(event)
      adaptToNetwork(event)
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
   * @param {(q: object) => void} [opts.onNetworkQuality] 上行/下行网络质量（每 2s）
   * @param {(level: number, profile: object) => void} [opts.onProfileChange] 编码档位发生自适应切换
   */
  async function start({
    roomKey,
    videoTrack,
    audioTrack,
    resolution,
    onStateChange,
    onDisconnected,
    onError,
    onNetworkQuality,
    onProfileChange,
    autoAdapt: autoAdaptOpt = false,
  } = {}) {
    if (inRoom) return
    const myEpoch = ++epoch
    autoAdapt = !!autoAdaptOpt
    hooks = { onStateChange, onDisconnected, onError, onNetworkQuality, onProfileChange }

    if (!videoTrack) throw new Error('缺少视频轨，无法开播')

    const { main, small } = resolveLiveProfile(
      resolution?.width || 1920,
      resolution?.height || 1080,
      resolution?.frameRate || 30
    )

    // 这里刻意不设 contentHint。直播共享的内容是混合的：文字/代码/文档占大头，
    // 强行设 'motion' 会让编码器在静态场景下也按运动内容分配码率，反而更卡。
    // 浏览器默认（空值）是平衡策略，对混合内容最稳。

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
        baseProfile = main
        activeProfile = main
        smallProfile = small
        degradeLevel = 0
        goodStreak = 0
        // 自定义采集：传入现成轨道，SDK 负责编码与分发。
        // 不传 view，本地预览由组件自己的 <video> 渲染，避免 SDK 再插一个 video 元素
        //
        // qosPreference 必须显式给 SMOOTH：SDK 对屏幕共享默认走 CLEAR（保清晰度、
        // 牺牲帧率），这正是高动态场景卡顿感的来源。
        await client.startLocalVideo({
          option: {
            videoTrack,
            profile: main,
            small,
            qosPreference: TRTC.TYPE.QOS_PREFERENCE_SMOOTH,
          },
        })
        if (audioTrack) {
          await client.startLocalAudio({ option: { audioTrack } })
        }
      },
      dispose: () => {
        destroyQuietly()
        inRoom = false
        baseProfile = null
        activeProfile = null
        smallProfile = null
        degradeLevel = 0
        goodStreak = 0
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
    baseProfile = null
    activeProfile = null
    smallProfile = null
    degradeLevel = 0
    goodStreak = 0
    lastQuality = null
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

  return {
    start,
    stop,
    leaveOnUnload,
    get inRoom() { return inRoom },
    /** 最近一次网络质量快照。SDK 未暴露 getStats()，统计面板只能读它 */
    getNetworkSnapshot: () => lastQuality,
    /** 当前降档档位：0 = 满档 */
    get degradeLevel() { return degradeLevel },
    /** 当前生效的编码 profile（降档后与开播设定不同） */
    get activeProfile() { return activeProfile },
  }
}

export default { createLiveHostRtc, resolveLiveProfile }
