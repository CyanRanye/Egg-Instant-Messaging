import { ref } from 'vue'
import { encodeAudioBufferToMp3 } from '../js/common/mp3-encoder.js'

/** 语音消息时长上限：和微信一致，60 秒强制切断并自动发送 */
export const MAX_VOICE_SECONDS = 60
/** 低于这个时长视为误触，不发送 */
export const MIN_VOICE_SECONDS = 1

export function isVoiceRecordSupported() {
  return !!(
    navigator.mediaDevices &&
    typeof navigator.mediaDevices.getUserMedia === 'function' &&
    window.MediaRecorder &&
    (window.AudioContext || window.webkitAudioContext)
  )
}

/** 优先选 opus，Safari 只支持 mp4；最终都会在本地解码后重编码成 mp3 */
function pickMimeType() {
  if (typeof MediaRecorder.isTypeSupported !== 'function') return ''
  const candidates = [
    'audio/webm;codecs=opus',
    'audio/webm',
    'audio/ogg;codecs=opus',
    'audio/mp4'
  ]
  return candidates.find(type => MediaRecorder.isTypeSupported(type)) || ''
}

/**
 * 麦克风录音 + 本地 MP3 编码。
 *
 * 生命周期：start() 拿麦克风并开始录 → stop() 停止、解码、编码成 mp3 并释放麦克风。
 * 到 maxSeconds 会自动停止并回调 onAutoStop（由调用方走"切断并发送"）。
 */
export function useVoiceRecorder({ maxSeconds = MAX_VOICE_SECONDS, onAutoStop } = {}) {
  const recording = ref(false)
  const encoding = ref(false)
  /** 已录秒数（保留一位小数，用于 0:07 与进度条） */
  const elapsed = ref(0)
  /** 0~1 的实时音量，驱动波形 */
  const level = ref(0)

  let stream = null
  let mediaRecorder = null
  let audioCtx = null
  let analyser = null
  let chunks = []
  let tickTimer = 0
  let rafId = 0
  let startedAt = 0
  let autoStopTimer = 0
  let stopping = false
  /** 是否是被 60 秒上限强制切断的（用于上报时长取上限） */
  let durationLimitReached = false

  function cleanup() {
    if (tickTimer) { clearInterval(tickTimer); tickTimer = 0 }
    if (autoStopTimer) { clearTimeout(autoStopTimer); autoStopTimer = 0 }
    if (rafId) { cancelAnimationFrame(rafId); rafId = 0 }
    if (stream) {
      stream.getTracks().forEach(track => track.stop())
      stream = null
    }
    analyser = null
    mediaRecorder = null
    recording.value = false
    level.value = 0
  }

  function closeAudioContext() {
    if (audioCtx) {
      audioCtx.close().catch(() => {})
      audioCtx = null
    }
  }

  function startLevelMeter() {
    if (!analyser) return
    const buffer = new Uint8Array(analyser.fftSize)
    const tick = () => {
      if (!analyser) return
      analyser.getByteTimeDomainData(buffer)
      let sum = 0
      for (let i = 0; i < buffer.length; i++) {
        const v = (buffer[i] - 128) / 128
        sum += v * v
      }
      const rms = Math.sqrt(sum / buffer.length)
      // 放大 + 上限截断，让说话时的波形有明显起伏
      level.value = Math.min(1, rms * 4)
      rafId = requestAnimationFrame(tick)
    }
    rafId = requestAnimationFrame(tick)
  }

  /** 开始录音。麦克风权限被拒时抛出带中文提示的错误 */
  async function start() {
    if (recording.value) return
    if (!isVoiceRecordSupported()) {
      throw new Error('当前浏览器不支持语音录制')
    }

    try {
      stream = await navigator.mediaDevices.getUserMedia({
        audio: {
          channelCount: 1,
          echoCancellation: true,
          noiseSuppression: true,
          autoGainControl: true
        }
      })
    } catch (error) {
      const name = error && error.name
      if (name === 'NotAllowedError' || name === 'SecurityError') {
        throw new Error('请允许使用麦克风权限')
      }
      if (name === 'NotFoundError' || name === 'OverconstrainedError') {
        throw new Error('未检测到可用的麦克风')
      }
      throw new Error('无法打开麦克风')
    }

    chunks = []
    const mimeType = pickMimeType()
    mediaRecorder = mimeType ? new MediaRecorder(stream, { mimeType }) : new MediaRecorder(stream)
    mediaRecorder.ondataavailable = (event) => {
      if (event.data && event.data.size > 0) chunks.push(event.data)
    }
    mediaRecorder.start()

    // 音量表
    try {
      const Ctx = window.AudioContext || window.webkitAudioContext
      audioCtx = audioCtx || new Ctx()
      if (audioCtx.state === 'suspended') await audioCtx.resume()
      const source = audioCtx.createMediaStreamSource(stream)
      analyser = audioCtx.createAnalyser()
      analyser.fftSize = 512
      source.connect(analyser)
      startLevelMeter()
    } catch (e) {
      // 音量表失败不影响录音本身
      console.warn('初始化音量表失败:', e)
    }

    startedAt = Date.now()
    elapsed.value = 0
    recording.value = true

    tickTimer = setInterval(() => {
      elapsed.value = (Date.now() - startedAt) / 1000
    }, 100)

    // 到点强制切断：先把"到点了"这件事告诉调用方，由它决定发不发
    autoStopTimer = setTimeout(() => {
      if (!recording.value) return
      durationLimitReached = true
      if (typeof onAutoStop === 'function') {
        onAutoStop()
      }
    }, maxSeconds * 1000)
  }

  /**
   * 停止录音并编码成 MP3。
   * @returns {Promise<{blob: Blob, duration: number, tooShort: boolean}|null>}
   *          null 表示没有录到任何内容
   */
  async function stop() {
    if (!mediaRecorder || stopping) return null
    stopping = true
    const measured = (Date.now() - startedAt) / 1000
    const reachedLimit = durationLimitReached
    durationLimitReached = false

    const recorder = mediaRecorder
    const rawBlob = await new Promise((resolve) => {
      const finish = () => resolve(new Blob(chunks, { type: recorder.mimeType || 'audio/webm' }))
      if (recorder.state === 'inactive') {
        finish()
        return
      }
      recorder.onstop = finish
      try {
        recorder.stop()
      } catch (e) {
        finish()
      }
    })

    // 麦克风要马上释放，编码可以慢一点
    if (stream) {
      stream.getTracks().forEach(track => track.stop())
      stream = null
    }
    if (tickTimer) { clearInterval(tickTimer); tickTimer = 0 }
    if (autoStopTimer) { clearTimeout(autoStopTimer); autoStopTimer = 0 }
    if (rafId) { cancelAnimationFrame(rafId); rafId = 0 }
    analyser = null
    mediaRecorder = null
    recording.value = false
    level.value = 0
    stopping = false

    if (!rawBlob || rawBlob.size === 0) {
      elapsed.value = 0
      return null
    }

    encoding.value = true
    try {
      const arrayBuffer = await rawBlob.arrayBuffer()
      const Ctx = window.AudioContext || window.webkitAudioContext
      const ctx = audioCtx || new Ctx()
      const audioBuffer = await ctx.decodeAudioData(arrayBuffer)
      let duration = audioBuffer.duration
      if (!Number.isFinite(duration) || duration <= 0) {
        duration = measured
      }
      duration = Math.min(maxSeconds, duration)

      if (duration < MIN_VOICE_SECONDS) {
        elapsed.value = 0
        return { blob: null, duration, tooShort: true }
      }

      const blob = await encodeAudioBufferToMp3(audioBuffer, 48)
      elapsed.value = 0
      return {
        blob,
        // 上报秒数取整，最短 1 秒；到点切断的一律按上限记
        duration: Math.max(1, Math.round(reachedLimit ? maxSeconds : duration)),
        tooShort: false
      }
    } catch (error) {
      console.error('语音编码失败:', error)
      elapsed.value = 0
      throw new Error('语音编码失败，请重试')
    } finally {
      encoding.value = false
    }
  }

  /** 取消：直接丢掉录音，不发消息 */
  function cancel() {
    durationLimitReached = false
    try {
      if (mediaRecorder && mediaRecorder.state !== 'inactive') {
        mediaRecorder.onstop = null
        mediaRecorder.stop()
      }
    } catch (e) {
      // 已经停了就不用管
    }
    cleanup()
    elapsed.value = 0
  }

  function dispose() {
    cancel()
    closeAudioContext()
  }

  return { recording, encoding, elapsed, level, start, stop, cancel, dispose }
}
