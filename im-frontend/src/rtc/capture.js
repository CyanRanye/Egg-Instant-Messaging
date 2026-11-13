/**
 * 统一媒体采集层
 * ============================================================
 *
 *   - 不混音：系统声 + 麦克风混成单轨属于直播业务，现有 LiveStreamHost 已用 WebAudio 实现
 *   - 不发布：发布由各场景自己的媒体模块负责（native 用原组件的信令，TRTC 用 SDK）
 *
 * Electron 与浏览器的屏幕采集路径不同：
 *   - Electron：先通过 preload 暴露的 getScreenSources（主进程 desktopCapturer）让用户确认并选择源，
 *     再用标准 getDisplayMedia 采集（主进程 setDisplayMediaRequestHandler 负责选择源与系统声回环）；
 *     失败时回退到旧版 chromeMediaSource 约束通道。
 *   - 浏览器：走标准 getDisplayMedia，能否带系统声取决于平台与用户勾选。
 */

import { RtcErrorCode } from './contract.js'

/** 采集类错误，带统一 code，便于 UI 直接按 code 出文案 */
export class MediaError extends Error {
  constructor(code, message, cause) {
    super(message)
    this.name = 'MediaError'
    this.code = code
    this.cause = cause
  }
}

/** 是否运行在 Electron 里（preload 注入了 electronAPI） */
export function isElectron() {
  return typeof window !== 'undefined' && !!window.electronAPI
}

/** 把 DOMException 归一化成统一错误码，避免各组件判断 err.name */
function normalizeError(err, fallbackMessage) {
  const name = err?.name || ''
  const map = {
    NotAllowedError: RtcErrorCode.PERMISSION_DENIED,
    PermissionDeniedError: RtcErrorCode.PERMISSION_DENIED,
    NotFoundError: RtcErrorCode.DEVICE_NOT_FOUND,
    DevicesNotFoundError: RtcErrorCode.DEVICE_NOT_FOUND,
    NotReadableError: RtcErrorCode.DEVICE_BUSY,
    TrackStartError: RtcErrorCode.DEVICE_BUSY,
    OverconstrainedError: RtcErrorCode.CONSTRAINT_UNSATISFIED,
    ConstraintNotSatisfiedError: RtcErrorCode.CONSTRAINT_UNSATISFIED,
  }
  const code = map[name] || RtcErrorCode.UNKNOWN
  const message = err?.message ? `${fallbackMessage}: ${err.message}` : fallbackMessage
  return new MediaError(code, message, err)
}

/** 首次调用时顺手申请一次权限，避免进房瞬间才发现被拒 */
export async function queryPermission(name) {
  try {
    if (!navigator.permissions?.query) return 'unknown'
    const status = await navigator.permissions.query({ name })
    return status.state // granted | denied | prompt
  } catch {
    // Firefox 等不支持 microphone/camera 查询，属于正常情况
    return 'unknown'
  }
}

/** 枚举设备。必须先拿到一次授权，否则 label 为空串 */
export async function listDevices(kind) {
  const type = kind === 'video' ? 'videoinput' : 'audioinput'
  try {
    const devices = await navigator.mediaDevices.enumerateDevices()
    return devices
      .filter((d) => d.kind === type)
      .map((d) => ({ deviceId: d.deviceId, label: d.label || '未授权设备', groupId: d.groupId }))
  } catch (e) {
    throw normalizeError(e, '枚举设备失败')
  }
}

/**
 * 采集麦克风
 *
 * 默认开回声消除/降噪/自动增益——语音房与通话场景下这三个开关直接影响可用性，
 * 直播场景如需原声（比如放音乐）可显式关掉。
 */
export async function acquireMicrophone({
  deviceId,
  echoCancellation = true,
  noiseSuppression = true,
  autoGainControl = true,
  channelCount = 1,
} = {}) {
  const audio = {
    echoCancellation,
    noiseSuppression,
    autoGainControl,
    channelCount,
    ...(deviceId ? { deviceId: { exact: deviceId } } : {}),
  }
  try {
    return await navigator.mediaDevices.getUserMedia({ audio, video: false })
  } catch (e) {
    throw normalizeError(e, '麦克风采集失败')
  }
}

/** 采集摄像头 */
export async function acquireCamera({
  deviceId,
  width = 1280,
  height = 720,
  frameRate = 24,
  facingMode = 'user',
} = {}) {
  const video = {
    width: { ideal: width },
    height: { ideal: height },
    frameRate: { ideal: frameRate },
    ...(deviceId ? { deviceId: { exact: deviceId } } : { facingMode }),
  }
  try {
    return await navigator.mediaDevices.getUserMedia({ video, audio: false })
  } catch (e) {
    throw normalizeError(e, '摄像头采集失败')
  }
}

/**
 * 采集屏幕
 *
 * @param {object} opts
 * @param {boolean} opts.systemAudio 是否尝试采集系统声音（浏览器受平台限制，Electron 下 Windows 可用）
 * @param {string}  opts.sourceId    Electron 指定采集源 id；不传则取主屏
 * @returns {Promise<MediaStream>} 调用方用 hasAudioTrack(stream) 判断系统声是否真的拿到了
 */
export async function acquireScreen({
  systemAudio = true,
  width = 1920,
  height = 1080,
  frameRate = 15,
  sourceId,
} = {}) {
  if (isElectron()) {
    return acquireScreenInElectron({ systemAudio, width, height, frameRate, sourceId })
  }
  return acquireScreenInBrowser({ systemAudio, width, height, frameRate })
}

/** Electron：优先 getDisplayMedia（主进程选择采集源 + 系统声回环），失败回退 chromeMediaSource */
async function acquireScreenInElectron({ systemAudio, width, height, frameRate, sourceId }) {
  if (typeof window.electronAPI?.getScreenSources !== 'function') {
    throw new MediaError(RtcErrorCode.SCREEN_UNSUPPORTED, '当前 Electron 版本未暴露 getScreenSources')
  }

  let sources
  try {
    sources = await window.electronAPI.getScreenSources({
      types: ['screen', 'window'],
      thumbnailSize: { width: 320, height: 180 },
    })
  } catch (e) {
    // 这里往往是用户拒绝了主进程的屏幕权限弹窗
    throw new MediaError(RtcErrorCode.PERMISSION_DENIED, '屏幕采集授权失败', e)
  }

  if (!sources || sources.length === 0) {
    throw new MediaError(RtcErrorCode.DEVICE_NOT_FOUND, '没有可用的屏幕源')
  }

  const picked =
    (sourceId && sources.find((s) => s.id === sourceId)) ||
    sources.find((s) => /整个屏幕|Entire Screen|Screen 1/.test(s.name)) ||
    sources[0]

  // 新版 Electron：标准 getDisplayMedia 通道
  if (
    typeof navigator.mediaDevices?.getDisplayMedia === 'function' &&
    typeof window.electronAPI?.prepareDisplayCapture === 'function'
  ) {
    try {
      await window.electronAPI.prepareDisplayCapture({ sourceId: picked.id, audio: systemAudio })
      return await navigator.mediaDevices.getDisplayMedia({
        video: {
          width: { max: width },
          height: { max: height },
          frameRate: { max: frameRate },
        },
        audio: systemAudio,
      })
    } catch (e) {
      // 没有用户手势、系统策略限制等情况会失败，回退到旧通道，避免整条链路不可用
      console.warn('[rtc] getDisplayMedia 屏幕采集失败，回退 chromeMediaSource:', e)
    }
  }

  const baseVideo = {
    mandatory: {
      chromeMediaSource: 'desktop',
      chromeMediaSourceId: picked.id,
      maxWidth: width,
      maxHeight: height,
      maxFrameRate: frameRate,
    },
  }

  const buildConstraints = (withAudio) => ({
    audio: withAudio
      ? { mandatory: { chromeMediaSource: 'desktop', chromeMediaSourceId: picked.id } }
      : false,
    video: baseVideo,
  })

  try {
    return await navigator.mediaDevices.getUserMedia(buildConstraints(systemAudio))
  } catch (e) {
    // 部分 Windows 声卡驱动的 WASAPI loopback 与 APO 冲突会抛 NotReadableError，
    // 这时降级为纯视频，别让整个屏幕共享失败
    if (systemAudio && e?.name === 'NotReadableError') {
      console.warn('[rtc] 系统声采集失败，降级为纯视频共享', e)
      try {
        return await navigator.mediaDevices.getUserMedia(buildConstraints(false))
      } catch (e2) {
        throw normalizeError(e2, '屏幕采集失败')
      }
    }
    throw normalizeError(e, '屏幕采集失败')
  }
}

/** 浏览器：标准 getDisplayMedia */
async function acquireScreenInBrowser({ systemAudio, width, height, frameRate }) {
  if (!navigator.mediaDevices?.getDisplayMedia) {
    throw new MediaError(RtcErrorCode.SCREEN_UNSUPPORTED, '当前浏览器不支持屏幕采集')
  }
  try {
    return await navigator.mediaDevices.getDisplayMedia({
      video: {
        width: { max: width },
        height: { max: height },
        frameRate: { max: frameRate },
      },
      audio: systemAudio,
    })
  } catch (e) {
    throw normalizeError(e, '屏幕采集失败')
  }
}

/** 是否真的拿到了音频轨（系统声能否采集，各平台差异大，必须运行时判断） */
export function hasAudioTrack(stream) {
  return !!stream && stream.getAudioTracks().length > 0
}

/** 停止整条流的所有轨道 */
export function stopStream(stream) {
  if (!stream) return
  for (const track of stream.getTracks()) {
    try {
      track.stop()
    } catch {
      /* 已停止时重复调用会抛错，忽略 */
    }
  }
}

/** 只停某一类轨道（比如从「屏幕+系统声」里单独停掉音频） */
export function stopTracksOf(stream, kind) {
  if (!stream) return
  const tracks = kind === 'audio' ? stream.getAudioTracks() : stream.getVideoTracks()
  for (const track of tracks) {
    try {
      track.stop()
    } catch {
      /* ignore */
    }
  }
}

export default {
  MediaError,
  isElectron,
  queryPermission,
  listDevices,
  acquireMicrophone,
  acquireCamera,
  acquireScreen,
  hasAudioTrack,
  stopStream,
  stopTracksOf,
}
