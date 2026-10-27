/**
 * 匿名语音房 —— TRTC 媒体面
 * ============================================================
 *
 * 只负责"语音"这一件事：进房、开麦/闭麦、接收开关、远端说话状态
 * 文字消息、成员列表、房间列表、改名、心跳全部仍由 VoiceChatRoom 里的 WS 处理
 *
 * 懒加载：本文件由组件用 await import() 动态引入，TRTC SDK 因此不会进入首屏 chunk。
 * 为了让组件在模块加载前就能声明响应式状态，状态 ref 由调用方传入
 * 模块加载后写入同一批 ref，组件侧无需二次同步。
 */

import { ref } from 'vue'
import TRTC from 'trtc-sdk-v5'
import { loadRtcConfig } from '@/rtc/config.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { enterRoomWithRetry } from './enterRoomWithRetry.js'

/** TRTC 连接状态 → 中文提示 */
const CONN_TEXT = {
  CONNECTING: '语音连接中...',
  CONNECTED: '语音已连接',
  RECONNECTING: '语音重连中...',
  DISCONNECTED: '语音已断开',
}

/** userSig 剩余有效期低于该值就重新签发，避免"刚进房就过期" */
const SIG_SAFETY_MARGIN_MS = 60_000

/**
 * userSig 是否已过期（或即将过期）
 * 后端没给 expireAt 时按未过期处理，走正常的失败重试兜底
 */
function isSigExpired(config) {
  if (!config?.expireAt) return false
  return Date.now() > config.expireAt - SIG_SAFETY_MARGIN_MS
}

/**
 * @param {object} opts
 * @param {object} [opts.state] 组件持有的响应式状态，不传则内部自建
 * @param {import('vue').Ref<Array<string>>} [opts.state.remoteUsers]
 * @param {import('vue').Ref<Array<string>>} [opts.state.speakingUsers]
 * @param {import('vue').Ref<string>} [opts.state.voiceStatus]
 */
export function createVoiceRoomRtc({ state = {} } = {}) {
  const remoteUsers = state.remoteUsers ?? ref([])      // 远端在房用户
  const speakingUsers = state.speakingUsers ?? ref([])  // 远端正在推音频的用户
  const voiceStatus = state.voiceStatus ?? ref('未连接')

  const inRoom = ref(false)

  let trtc = null
  let config = null
  let roomKey = null
  let bound = false

  function setStatus(text) {
    voiceStatus.value = text
  }

  function pushUnique(list, userId) {
    return list.includes(userId) ? list : [...list, userId]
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

    trtc.on(TRTC.EVENT.REMOTE_USER_ENTER, ({ userId }) => {
      remoteUsers.value = pushUnique(remoteUsers.value, userId)
    })

    trtc.on(TRTC.EVENT.REMOTE_USER_EXIT, ({ userId }) => {
      remoteUsers.value = remoteUsers.value.filter((u) => u !== userId)
      speakingUsers.value = speakingUsers.value.filter((u) => u !== userId)
    })

    trtc.on(TRTC.EVENT.REMOTE_AUDIO_AVAILABLE, ({ userId }) => {
      speakingUsers.value = pushUnique(speakingUsers.value, userId)
    })

    trtc.on(TRTC.EVENT.REMOTE_AUDIO_UNAVAILABLE, ({ userId }) => {
      speakingUsers.value = speakingUsers.value.filter((u) => u !== userId)
    })

    trtc.on(TRTC.EVENT.CONNECTION_STATE_CHANGED, ({ state: connState }) => {
      setStatus(CONN_TEXT[connState] || '语音状态：' + connState)
    })

    trtc.on(TRTC.EVENT.KICKED_OUT, () => {
      inRoom.value = false
      setStatus('已被移出语音房间')
    })

    trtc.on(TRTC.EVENT.ERROR, (err) => {
      console.error('[trtc] 语音异常', err)
      const detail = err?.message || err?.code || ''
      setStatus('语音异常：' + detail)
    })
  }

  /** 取一份可用的配置：过期/缺失就强制重新签发 */
  async function resolveConfig(preset) {
    let cfg = (preset && preset.mode === RtcMode.TRTC)
      ? preset
      : await loadRtcConfig({ scene: RtcScene.VOICE_ROOM, roomKey, force: !preset })

    if (isSigExpired(cfg)) {
      console.info('[trtc] userSig 已过期或即将过期，重新签发')
      cfg = await loadRtcConfig({ scene: RtcScene.VOICE_ROOM, roomKey, force: true })
    }

    if (cfg.mode !== RtcMode.TRTC) {
      throw new Error(`当前 RTC 模式为 ${cfg.mode}，不能使用 TRTC 语音模块`)
    }
    if (!cfg.sdkAppId || !cfg.userSig || !cfg.roomId) {
      throw new Error('TRTC 配置不完整（缺少 sdkAppId / userSig / roomId）')
    }
    return cfg
  }

  /**
   * 加入语音房间
   * @param {object} opts
   * @param {string} opts.roomKey 业务房间标识（这里传房间名），后端据此分配数字房间号
   * @param {object} [opts.preset] 调用方已经取到的配置，传入可省掉一次请求
   */
  async function join({ roomKey: key, preset } = {}) {
    if (inRoom.value) return config
    roomKey = key ?? roomKey

    let allowPreset = !!preset
    setStatus('正在加入语音...')

    try {
      const result = await enterRoomWithRetry({
        fetchConfig: async () => {
          // 首次可用调用方刚取到的配置（省一次请求）；重试时强制重新签发
          if (allowPreset && preset && preset.mode === RtcMode.TRTC && !isSigExpired(preset)) {
            allowPreset = false
            config = preset
            return config
          }
          allowPreset = false
          config = await resolveConfig(null)
          return config
        },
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
            autoReceiveAudio: true,
          })
        },
        dispose: () => {
          destroyQuietly()
          inRoom.value = false
        },
        onRetry: (attempt, err) => {
          setStatus('重新签发凭证后重试...')
          console.warn(`[trtc] 语音房进房失败（第 ${attempt} 次），重新签发 userSig 后重试：${err?.message || err}`)
        },
      })

      inRoom.value = true
      setStatus('已加入语音')
      return result.config
    } catch (e) {
      setStatus('加入语音失败：' + (e?.message || e?.code || '未知错误'))
      throw e
    }
  }

  /** 开麦 / 闭麦（长会话中反复开关不涉及 userSig） */
  async function setMic(enabled) {
    if (!trtc || !inRoom.value) {
      throw new Error('尚未加入语音房间')
    }
    if (enabled) {
      await trtc.startLocalAudio()
      setStatus('麦克风已开启')
    } else {
      await trtc.stopLocalAudio()
      setStatus('麦克风已关闭')
    }
  }

  /** 接收语音开关：拦的是播放，不是拉流，重新打开无需重新进房 */
  async function setReceive(enabled) {
    if (!trtc || !inRoom.value) return
    await trtc.muteRemoteAudio('*', !enabled)
    setStatus(enabled ? '已开启接收语音' : '已关闭接收语音')
  }

  /** 退出语音房间并释放资源 */
  async function leave() {
    if (!trtc) {
      inRoom.value = false
      return
    }
    try {
      await trtc.stopLocalAudio()
    } catch { /* 未开麦时会抛错，忽略 */ }
    try {
      await trtc.exitRoom()
    } catch { /* 已断开时忽略 */ }

    destroyQuietly()
    inRoom.value = false
    remoteUsers.value = []
    speakingUsers.value = []
    setStatus('未连接')
  }

  /**
   * 页面卸载时的兜底退出
   *
   * 关标签页 / 关 Electron 窗口时，组件的 onUnmounted 往往来不及执行，
   * 退化成"异常掉线"——服务端 90 秒后才清理该用户，而这 90 秒照样计入在房时长。
   * 这里跳过 stopLocalAudio（退房本身就会停止推流），直接发 exitRoom 信令，
   * 少一次异步等待，尽量在页面销毁前把"主动退房"发出去。
   *
   * 注意：不 destroy、不等待结果。页面即将卸载，等待没有意义；
   * 保留 trtc 引用是为了 bfcache 恢复后仍能正常销毁。
   */
  function leaveOnUnload() {
    if (!trtc) return
    try {
      Promise.resolve(trtc.exitRoom()).catch(() => { /* 卸载中失败无所谓 */ })
    } catch { /* ignore */ }
    inRoom.value = false
  }

  return {
    inRoom,
    remoteUsers,
    speakingUsers,
    voiceStatus,
    join,
    leave,
    leaveOnUnload,
    setMic,
    setReceive,
  }
}

export default { createVoiceRoomRtc }
