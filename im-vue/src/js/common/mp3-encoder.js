/**
 * 浏览器内 MP3 编码（lamejs）。
 *
 * 为什么需要它：MediaRecorder 在所有主流浏览器上都不支持输出 audio/mpeg
 * （Chrome/Edge/Firefox 出 webm+opus，Safari 出 mp4+aac），而语音消息要求统一是 mp3，
 * 镜像里也没有 ffmpeg 做服务端转码。所以在浏览器里把录到的音频解成 PCM，
 * 再用 lamejs 编码成真正的 MP3 帧，服务端只负责存 chat-mp3/xxx.mp3。
 *
 * lamejs 是一个 156KB 的 UMD 脚本，放在 public/ 下按需加载：
 * 只有第一次录音时才拉取，不影响首屏。
 */

const LAME_SCRIPT_URL = '/lame.min.js'

/** MPEG-1/2/2.5 Layer III 支持的采样率 */
const MP3_SAMPLE_RATES = [8000, 11025, 12000, 16000, 22050, 24000, 32000, 44100, 48000]

let loadingPromise = null

/** 懒加载 lamejs，返回 window.lamejs */
export function loadLameEncoder() {
  if (window.lamejs && typeof window.lamejs.Mp3Encoder === 'function') {
    return Promise.resolve(window.lamejs)
  }
  if (loadingPromise) return loadingPromise

  loadingPromise = new Promise((resolve, reject) => {
    const script = document.createElement('script')
    script.src = LAME_SCRIPT_URL
    script.async = true
    script.onload = () => {
      if (window.lamejs && typeof window.lamejs.Mp3Encoder === 'function') {
        resolve(window.lamejs)
      } else {
        reject(new Error('MP3 编码器初始化失败'))
      }
    }
    script.onerror = () => reject(new Error('MP3 编码器加载失败，请检查网络'))
    document.head.appendChild(script)
  }).catch((error) => {
    // 失败不缓存，下次录音还能重试
    loadingPromise = null
    throw error
  })

  return loadingPromise
}

/**
 * 把解码后的 AudioBuffer 编码成单声道 MP3。
 *
 * @param {AudioBuffer} audioBuffer 解码得到的音频
 * @param {number} bitrateKbps 码率，语音 48kbps 足够（60s ≈ 360KB）
 * @returns {Promise<Blob>} audio/mpeg 的 Blob
 */
export async function encodeAudioBufferToMp3(audioBuffer, bitrateKbps = 48) {
  const lamejs = await loadLameEncoder()
  const sampleRate = MP3_SAMPLE_RATES.includes(audioBuffer.sampleRate)
    ? audioBuffer.sampleRate
    : 44100
  const pcm = await toMonoPcm(audioBuffer, sampleRate)

  const encoder = new lamejs.Mp3Encoder(1, sampleRate, bitrateKbps)
  const blockSize = 1152 // MP3 一帧的采样数
  const chunks = []

  for (let offset = 0; offset < pcm.length; offset += blockSize) {
    const block = pcm.subarray(offset, Math.min(offset + blockSize, pcm.length))
    const encoded = encoder.encodeBuffer(block)
    if (encoded.length > 0) {
      chunks.push(new Int8Array(encoded))
    }
  }
  const tail = encoder.flush()
  if (tail.length > 0) {
    chunks.push(new Int8Array(tail))
  }

  return new Blob(chunks, { type: 'audio/mpeg' })
}

/** 多声道混成单声道（录音本来就是单声道，这里只做兜底），采样率不合规时重采样 */
async function toMonoPcm(audioBuffer, targetRate) {
  if (audioBuffer.numberOfChannels === 1 && audioBuffer.sampleRate === targetRate) {
    return floatToInt16(audioBuffer.getChannelData(0))
  }
  const length = Math.max(1, Math.ceil(audioBuffer.duration * targetRate))
  const offline = new OfflineAudioContext(1, length, targetRate)
  const source = offline.createBufferSource()
  source.buffer = audioBuffer
  source.connect(offline.destination)
  source.start()
  const rendered = await offline.startRendering()
  return floatToInt16(rendered.getChannelData(0))
}

function floatToInt16(float32) {
  const int16 = new Int16Array(float32.length)
  for (let i = 0; i < float32.length; i++) {
    const sample = Math.max(-1, Math.min(1, float32[i]))
    int16[i] = sample < 0 ? sample * 0x8000 : sample * 0x7fff
  }
  return int16
}
