/**
 * RTC 常量字典
 * ============================================================
 *
 * 组件里按模式分支选择：
 *   const media = mode === RtcMode.TRTC ? useTrtcLiveHost() : useNativeLiveHost()
 *
 */

/** 媒体面实现类型，与后端 im.rtc.mode 的取值一致 */
export const RtcMode = Object.freeze({
  NATIVE: 'native', // 内网自建：mediasoup SFU（直播）+ P2P（通话/语音房）
  TRTC: 'trtc',     // 公网腾讯云 TRTC
})

/** 业务场景，与后端 /api/rtc/config?scene= 的取值一一对应 */
export const RtcScene = Object.freeze({
  LIVE: 'live',
  CALL: 'call',
  VOICE_ROOM: 'voiceroom',
  /** 远程控屏：独占 TRTC 房间号段，媒体只走基础 1v1 音视频通道 */
  REMOTE: 'remote',
})

/**
 * 房间角色
 * native：组件内部约定（主播/观众）
 * trtc  ：直接映射 TRTCRoleType（anchor / audience），语音房与直播靠 switchRole 上下麦
 */
export const RtcRole = Object.freeze({
  ANCHOR: 'anchor',
  AUDIENCE: 'audience',
})

/**
 * 轨道类型
 * native：mediasoup 的 produce 一次一类，屏幕与摄像头同为 video
 * trtc  ：屏幕走辅流（SUB）、摄像头走主流（MAIN），必须分开标识
 */
export const RtcTrackKind = Object.freeze({
  AUDIO: 'audio',
  VIDEO: 'video',
  SCREEN: 'screen',
})

/**
 * 清晰度档位
 * 两套实现的能力不同，UI 必须按实际能力渲染，不能写死：
 *   - native：auto + 三档（1080/720/480），mediasoup simulcast 空间层
 *   - trtc  ：auto + 两档（大流/小流），第三档需 CDN 旁路通道补齐
 */
export const RtcQuality = Object.freeze({
  AUTO: 'auto',
  HIGH: 'high',
  MEDIUM: 'medium',
  LOW: 'low',
})

/** 连接状态，两套实现各自映射到这几个状态，便于 UI 共用一套提示文案 */
export const RtcConnState = Object.freeze({
  CONNECTING: 'connecting',
  CONNECTED: 'connected',
  RECONNECTING: 'reconnecting',
  DISCONNECTED: 'disconnected',
})

/** 事件名，两套实现按此命名对外抛事件，便于日志与埋点共用 */
export const RtcEvent = Object.freeze({
  USER_JOIN: 'user-join',
  USER_LEAVE: 'user-leave',
  TRACK_AVAILABLE: 'track-available',
  TRACK_UNAVAILABLE: 'track-unavailable',
  LOCAL_TRACK_ENDED: 'local-track-ended', // 用户在系统层停止共享/拔出设备
  CONNECTION_STATE: 'connection-state',
  ERROR: 'error',
  KICKED_OUT: 'kicked-out',
})

/** 错误码，UI 按 code 出文案，避免判断各家 SDK 的魔法字符串 */
export const RtcErrorCode = Object.freeze({
  PERMISSION_DENIED: 'permission-denied',
  DEVICE_NOT_FOUND: 'device-not-found',
  DEVICE_BUSY: 'device-busy',
  CONSTRAINT_UNSATISFIED: 'constraint-unsatisfied',
  SCREEN_UNSUPPORTED: 'screen-unsupported',
  NOT_JOINED: 'not-joined',
  UNKNOWN: 'unknown',
})
