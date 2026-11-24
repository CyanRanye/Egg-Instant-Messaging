import { acquireScreen } from '../../rtc/capture.js'

const resolutionMap = {
  '540p': { width: 960, height: 540 },
  '720p': { width: 1280, height: 720 },
  '1080p': { width: 1920, height: 1080 },
  '1440p': { width: 2560, height: 1440 },
  '4k': { width: 3840, height: 2160 }
}

class ScreenRecorder {
  constructor() {
    this.mediaRecorder = null
    this.recordedChunks = []
    this.isRecording = false
    this.screenStream = null
    this.audioStream = null
    this.audioSource = 'system'
    this.audioContext = null
    this.gainNode = null
    this.audioSourceNode = null
    this.audioAnalyser = null
    this.currentVolume = 1.0
    this.frameRate = 60
    this.resolution = '1080p'
    // Electron 录制会话：分片实时写入主进程临时文件，不在渲染进程堆积整段视频
    this.recordingSessionId = null
    this._chunkQueue = Promise.resolve()
  }

  setAudioSource(source) {
    this.audioSource = source
  }

  setFrameRate(frameRate) {
    this.frameRate = Math.min(frameRate, 75)
  }

  setResolution(resolution) {
    this.resolution = resolution
  }

  setVolume(volume) {
    this.currentVolume = volume
    if (this.gainNode) {
      this.gainNode.gain.value = volume
    }
  }

  getVolume() {
    return this.currentVolume
  }

  hasAudio() {
    return this.audioStream !== null && this.audioSource !== 'none'
  }

  getAudioAnalyser() {
    return this.audioAnalyser
  }

  async getScreenStream() {
    const { width, height } = resolutionMap[this.resolution]
    try {
      // 统一走 rtc 采集层：新版 Electron 用 getDisplayMedia，旧版自动回退 chromeMediaSource
      this.screenStream = await acquireScreen({
        // 系统声在 Windows 由主进程 loopback 提供；麦克风由 getAudioStream 单独采集
        systemAudio: this.audioSource === 'system',
        width,
        height,
        frameRate: this.frameRate
      })

      if (this.audioSource !== 'none') {
        this.audioStream = this.screenStream
      }

      return this.screenStream
    } catch (error) {
      console.error('获取屏幕流失败:', error)

      if (this.frameRate > 30 || this.resolution !== '1080p') {
        console.log('尝试回退到默认设置...')
        this.frameRate = 30
        this.resolution = '1080p'
        return this.getScreenStream()
      }

      throw error
    }
  }

  async getAudioStream() {
    if (this.audioSource === 'none') {
      return null
    }

    try {
      if (this.audioSource === 'system') {
        return this.screenStream
      } else if (this.audioSource === 'microphone') {
        try {
          return await navigator.mediaDevices.getUserMedia({
            audio: {
              echoCancellation: true,
              noiseSuppression: true,
              sampleRate: 44100
            },
            video: false
          })
        } catch (error) {
          console.warn('无法获取麦克风音频:', error)
          return null
        }
      }
    } catch (error) {
      console.error('获取音频流失败:', error)
      return null
    }
  }

  combineStreams(videoStream, audioStream) {
    if (!audioStream) return videoStream

    const combinedStream = new MediaStream()

    videoStream.getVideoTracks().forEach(track => {
      combinedStream.addTrack(track)
    })

    audioStream.getAudioTracks().forEach(track => {
      combinedStream.addTrack(track)
    })

    return combinedStream
  }

  async startRecording() {
    try {
      // 上一次没保存的录制直接丢弃，避免临时文件残留
      this.abortRecording()

      this.audioContext = new (window.AudioContext || window.webkitAudioContext)()
      this.gainNode = this.audioContext.createGain()
      this.gainNode.gain.value = this.currentVolume
      this.gainNode.connect(this.audioContext.destination)

      await window.electronAPI.startRecording()

      // 分片直接落临时文件：录制期间渲染进程不保留视频数据
      const session = await window.electronAPI.startRecordingSession()
      if (!session || !session.success || !session.sessionId) {
        throw new Error(session && session.message ? session.message : '创建录制会话失败')
      }
      this.recordingSessionId = session.sessionId

      await this.getScreenStream()

      if (this.audioSource === 'microphone') {
        this.audioStream = await this.getAudioStream()
      }

      if (this.audioStream && this.audioSource !== 'none') {
        this.audioSourceNode = this.audioContext.createMediaStreamSource(this.audioStream)
        this.audioSourceNode.connect(this.gainNode)

        this.audioAnalyser = this.audioContext.createAnalyser()
        this.audioAnalyser.fftSize = 2048
        this.gainNode.connect(this.audioAnalyser)
      }

      let combinedStream = this.screenStream
      if (this.audioSource === 'microphone' && this.audioStream) {
        combinedStream = this.combineStreams(this.screenStream, this.audioStream)
      }

      const options = {
        mimeType: 'video/webm;codecs=vp9,opus',
        videoBitsPerSecond: 5000000,
        audioBitsPerSecond: this.hasAudio() ? 128000 : 0
      }

      this.mediaRecorder = new MediaRecorder(combinedStream, options)
      this.recordedChunks = []

      const sessionId = this.recordingSessionId
      this.mediaRecorder.ondataavailable = (event) => {
        if (!event.data || event.data.size === 0) return
        // arrayBuffer 是异步的，串行化以保证分片按顺序写入
        this._chunkQueue = this._chunkQueue
          .then(() => event.data.arrayBuffer())
          .then((buffer) => window.electronAPI.appendRecordingChunk(sessionId, buffer))
          .catch((err) => console.error('录制分片写入失败:', err))
      }

      this.mediaRecorder.onerror = (error) => {
        console.error('录制错误:', error)
        this.stopRecording().catch(console.error)
      }

      this.mediaRecorder.start(1000)
      this.isRecording = true

      console.log('屏幕录制已开始', this.hasAudio() ? '(包含音频)' : '(无声)')
      return true

    } catch (error) {
      this.cleanup()
      console.error('开始录制失败:', error)
      throw error
    }
  }

  async stopRecording() {
    return new Promise((resolve, reject) => {
      if (!this.mediaRecorder || !this.isRecording) {
        reject(new Error('没有正在进行的录制'))
        return
      }

      this.mediaRecorder.onstop = () => {
        this.isRecording = false

        if (this.screenStream) {
          this.screenStream.getTracks().forEach(track => track.stop())
        }
        if (this.audioStream && this.audioSource === 'microphone') {
          this.audioStream.getTracks().forEach(track => track.stop())
        }
        if (this.audioContext) {
          this.audioContext.close()
          this.audioContext = null
          this.gainNode = null
          this.audioSourceNode = null
          this.audioAnalyser = null
        }

        console.log('屏幕录制已停止')
        resolve(this.recordedChunks)
      }

      try {
        this.mediaRecorder.stop()
      } catch (error) {
        reject(error)
      }
    })
  }

  async saveRecording() {
    try {
      if (!this.recordingSessionId) {
        throw new Error('没有录制内容可保存')
      }

      // 等已产出的分片全部写进临时文件，再让主进程收尾
      await this._chunkQueue
      const result = await window.electronAPI.saveRecordingSession(this.recordingSessionId)

      if (result.success) {
        console.log('视频已保存:', result.filePath)
        this.recordingSessionId = null
      }

      return result
    } catch (error) {
      console.error('保存录制失败:', error)
      throw error
    }
  }

  /** 放弃当前录制：删除主进程里的临时文件 */
  abortRecording() {
    if (!this.recordingSessionId) return
    window.electronAPI.abortRecordingSession(this.recordingSessionId)
    this.recordingSessionId = null
    this._chunkQueue = Promise.resolve()
  }

  cleanup() {
    this.abortRecording()
    if (this.screenStream) {
      this.screenStream.getTracks().forEach(track => track.stop())
    }
    if (this.audioStream && this.audioSource === 'microphone') {
      this.audioStream.getTracks().forEach(track => track.stop())
    }
    if (this.audioContext) {
      this.audioContext.close()
    }
    this.audioAnalyser = null
    this.recordedChunks = []
    this.isRecording = false
  }
}

export { ScreenRecorder, resolutionMap }
