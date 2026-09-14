<template>
  <div class="screen-recorder-page">
    <div class="container">
      <div class="header">
        <h1 class="app-title">
          <i class="fas fa-video"></i> 屏幕录制控制台
        </h1>
        <button class="back-btn" @click="goBack">
          <i class="fas fa-arrow-left"></i> 返回主页
        </button>
      </div>

      <div class="recording-controls">
        <div class="controls-header">
          <h2 class="controls-title">
            <i class="fas fa-record-vinyl"></i> 录制控制
            <span v-show="isRecording" class="recording-indicator"></span>
          </h2>
          <div class="controls-buttons">
            <button
              class="recording-btn start-btn"
              :disabled="isRecording || isSaving"
              @click="startRecording"
            >
              <i class="fas fa-play"></i> {{ isRecording ? '录制中...' : '开始录制' }}
            </button>
            <button
              class="recording-btn stop-btn"
              :disabled="!isRecording"
              @click="stopRecording"
            >
              <i class="fas fa-stop"></i> 停止录制
            </button>
            <button
              class="recording-btn save-btn"
              :disabled="!hasRecordedData || isRecording"
              @click="saveRecording"
            >
              <i class="fas fa-save"></i> {{ isSaving ? '保存中...' : '保存视频' }}
            </button>
          </div>
        </div>
        <div class="recording-status" :style="{ color: statusColor }">
          {{ statusText }}
        </div>
      </div>

      <div class="settings-grid">
        <div class="settings-control">
          <h3 class="settings-title">
            <i class="fas fa-tachometer-alt"></i> 帧率设置
          </h3>
          <div class="settings-row">
            <label for="frame-rate">帧率:</label>
            <select id="frame-rate" v-model.number="selectedFrameRate" :disabled="isRecording">
              <option :value="30">30 fps</option>
              <option :value="60">60 fps</option>
              <option :value="75">75 fps</option>
              <option :value="120">120 fps</option>
              <option :value="144">144 fps</option>
            </select>
          </div>
          <div class="settings-info">
            <i class="fas fa-info-circle"></i> 更高的帧率需要更强的性能
          </div>
        </div>

        <div class="settings-control">
          <h3 class="settings-title">
            <i class="fas fa-expand"></i> 分辨率设置
          </h3>
          <div class="settings-row">
            <label for="resolution">分辨率:</label>
            <select id="resolution" v-model="selectedResolution" :disabled="isRecording" @change="updatePerformanceWarning">
              <option value="540p">540p</option>
              <option value="720p">720p</option>
              <option value="1080p">1080p</option>
              <option value="1440p">1440p</option>
              <option value="4k">4K</option>
            </select>
          </div>
          <div class="settings-info">
            <i class="fas fa-info-circle"></i> 当前: {{ resolutionMap[selectedResolution].width }}x{{ resolutionMap[selectedResolution].height }}
          </div>
          <div class="performance-warning" :style="{ display: showPerformanceWarning ? 'block' : 'none' }">
            <i class="fas fa-exclamation-triangle"></i> 高帧率/高分辨率可能会影响录制性能，建议使用60fps和1080p以获得最佳效果
          </div>
        </div>
      </div>

      <div class="audio-control">
        <h3 class="audio-title">
          <i class="fas fa-microphone"></i> 音频设置
        </h3>
        <div class="audio-source-control">
          <label for="audio-source">音频源:</label>
          <select id="audio-source" v-model="selectedAudioSource" :disabled="isRecording" @change="updateAudioSource">
            <option value="system" v-show="isElectron" id="system-audio-option">系统音频</option>
            <option value="microphone">麦克风</option>
            <option value="none">无音频</option>
          </select>
        </div>
        <div class="audio-source-control">
          <label for="audio-volume">音量:</label>
          <input type="range" id="audio-volume" v-model.number="volumeValue" min="0" max="100" @input="onVolumeChange">
          <span id="volume-value">{{ volumeValue }}%</span>
        </div>
        <div class="audio-status" :style="{ color: audioStatusColor }">
          {{ audioStatusText }}
        </div>
        <canvas
          ref="audioWaveRef"
          id="audio-wave"
          width="400"
          height="60"
          style="display: none; width: 100%; margin-top: 10px; border-radius: 6px; background: #f0f0f0;"
        ></canvas>
      </div>
    </div>

    <div v-if="showWebWarning" class="non-electron-warning" :style="{ opacity: webWarningOpacity }">
      <h2><i class="fas fa-exclamation-circle"></i> 非桌面端环境</h2>
      <p>此功能在Web浏览器中运行，录制功能受限。建议使用EIM桌面客户端以获得完整的屏幕录制体验。</p>
      <p style="font-size: 14px;">Web端仅支持麦克风音频，不支持系统音频录制</p>
      <button class="back-btn" @click="closeWebWarning">我知道了</button>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { startHeartbeat, stopHeartbeat } from '@/js/common/online.js'
import { ScreenRecorder, resolutionMap as electronResMap } from '@/js/screen-recorder/electron-screen-recorder.js'
import { WebScreenRecorder, resolutionMap as webResMap } from '@/js/screen-recorder/web-screen-recorder.js'

const router = useRouter()

const resolutionMap = {
  '540p': { width: 960, height: 540 },
  '720p': { width: 1280, height: 720 },
  '1080p': { width: 1920, height: 1080 },
  '1440p': { width: 2560, height: 1440 },
  '4k': { width: 3840, height: 2160 }
}

const isElectron = !!(window.electronAPI)

const isRecording = ref(false)
const isSaving = ref(false)
const hasRecordedData = ref(false)
const selectedFrameRate = ref(60)
const selectedResolution = ref('1080p')
const selectedAudioSource = ref(isElectron ? 'system' : 'none')
const volumeValue = ref(100)
const statusText = ref('准备就绪')
const statusColor = ref('#718096')
const audioStatusText = ref('检测中...')
const audioStatusColor = ref('#718096')
const showPerformanceWarning = ref(false)
const showWebWarning = ref(!isElectron)
const webWarningOpacity = ref(1)

const audioWaveRef = ref(null)

let screenRecorder = null
let recordingTimer = null
let recordingTime = 0
let audioWaveInterval = null

function goBack() {
  router.push({ name: 'main' })
}

function closeWebWarning() {
  webWarningOpacity.value = 0
  setTimeout(() => {
    showWebWarning.value = false
  }, 300)
}

function getAudioSourceName(source) {
  switch (source) {
    case 'system': return '系统音频'
    case 'microphone': return '麦克风'
    case 'none': return '无音频'
    default: return '未知'
  }
}

function updatePerformanceWarning() {
  const res = resolutionMap[selectedResolution.value]
  const isHighPerformance = selectedFrameRate.value > 60 || res.width > 1920
  showPerformanceWarning.value = isHighPerformance
}

function formatTime(seconds) {
  const mins = Math.floor(seconds / 60)
  const secs = seconds % 60
  return `${mins.toString().padStart(2, '0')}:${secs.toString().padStart(2, '0')}`
}

function updateRecordingStatus() {
  recordingTime++
  let hasAudio = false
  if (screenRecorder) {
    hasAudio = screenRecorder.hasAudio()
  }
  statusText.value = `录制中... ${formatTime(recordingTime)} (${hasAudio ? '含音频' : '无声'})`
}

function onVolumeChange() {
  const volume = volumeValue.value / 100
  if (screenRecorder) {
    screenRecorder.setVolume(volume)
  }
}

function updateAudioSource() {
  statusText.value = `音频源已设置为: ${getAudioSourceName(selectedAudioSource.value)}`
}

async function initAudioDevices() {
  try {
    if (selectedAudioSource.value === 'microphone') {
      try {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
        stream.getTracks().forEach(track => track.stop())
        audioStatusText.value = '麦克风可用 ✅'
        audioStatusColor.value = '#2ecc71'
        return true
      } catch (error) {
        audioStatusText.value = '麦克风权限被拒绝 ❌'
        audioStatusColor.value = '#e74c3c'
        return false
      }
    } else if (selectedAudioSource.value === 'system') {
      audioStatusText.value = '系统音频可用 ✅'
      audioStatusColor.value = '#2ecc71'
      return true
    } else {
      audioStatusText.value = '无音频来源'
      audioStatusColor.value = '#718096'
      return true
    }
  } catch (error) {
    console.error('音频检测失败:', error)
    audioStatusText.value = '检测失败 ❌'
    audioStatusColor.value = '#e74c3c'
    return false
  }
}

function initAudioWave() {
  const canvas = audioWaveRef.value
  if (!canvas) return

  canvas.style.display = 'block'
  const canvasCtx = canvas.getContext('2d')

  audioWaveInterval = setInterval(() => {
    if (!screenRecorder || !screenRecorder.isRecording) return

    const analyser = screenRecorder.getAudioAnalyser()
    if (!analyser) return

    const bufferLength = analyser.frequencyBinCount
    const dataArray = new Uint8Array(bufferLength)
    analyser.getByteTimeDomainData(dataArray)

    canvasCtx.fillStyle = '#f0f0f0'
    canvasCtx.fillRect(0, 0, canvas.width, canvas.height)
    canvasCtx.lineWidth = 2
    canvasCtx.strokeStyle = '#3498db'
    canvasCtx.beginPath()

    const sliceWidth = canvas.width / bufferLength
    let x = 0

    for (let i = 0; i < bufferLength; i++) {
      const v = dataArray[i] / 128.0
      const y = v * canvas.height / 2

      if (i === 0) {
        canvasCtx.moveTo(x, y)
      } else {
        canvasCtx.lineTo(x, y)
      }
      x += sliceWidth
    }

    canvasCtx.lineTo(canvas.width, canvas.height / 2)
    canvasCtx.stroke()
  }, 100)
}

function stopAudioWave() {
  if (audioWaveInterval) {
    clearInterval(audioWaveInterval)
    audioWaveInterval = null
  }
  const canvas = audioWaveRef.value
  if (canvas) {
    canvas.style.display = 'none'
    const canvasCtx = canvas.getContext('2d')
    canvasCtx.clearRect(0, 0, canvas.width, canvas.height)
  }
}

async function startRecording() {
  try {
    isRecording.value = true
    hasRecordedData.value = false
    statusColor.value = '#3498db'

    if (isElectron) {
      const result = await window.electronAPI.startRecording({
        audioSource: selectedAudioSource.value
      })

      if (!result.success) {
        throw new Error('权限请求失败')
      }

      screenRecorder = new ScreenRecorder()
      screenRecorder.setAudioSource(selectedAudioSource.value)
      screenRecorder.setFrameRate(selectedFrameRate.value)
      screenRecorder.setResolution(selectedResolution.value)

      await screenRecorder.startRecording()

      recordingTime = 0
      updateRecordingStatus()
      recordingTimer = setInterval(updateRecordingStatus, 1000)

      initAudioWave()

      const res = resolutionMap[selectedResolution.value]
      statusText.value = `录制已开始 (${selectedFrameRate.value}fps, ${res.width}x${res.height}, ${getAudioSourceName(selectedAudioSource.value)})`
    } else {
      if (selectedAudioSource.value === 'system') {
        selectedAudioSource.value = 'none'
        statusText.value = 'Web端不支持系统音频，已自动切换为无音频'
        statusColor.value = '#f39c12'
      }

      screenRecorder = new WebScreenRecorder()
      await screenRecorder.startRecording({
        audioSource: selectedAudioSource.value,
        frameRate: selectedFrameRate.value,
        resolution: selectedResolution.value
      })

      recordingTime = 0
      updateRecordingStatus()
      recordingTimer = setInterval(updateRecordingStatus, 1000)

      if (selectedAudioSource.value === 'microphone') {
        initAudioWave()
      }

      const res = resolutionMap[selectedResolution.value]
      statusText.value = `录制已开始 (${selectedFrameRate.value}fps, ${res.width}x${res.height}, ${getAudioSourceName(selectedAudioSource.value)})`
    }
  } catch (error) {
    console.error('开始录制失败:', error)
    isRecording.value = false
    statusText.value = `开始录制失败: ${error.message}`
    statusColor.value = '#e74c3c'
  }
}

async function stopRecording() {
  try {
    clearInterval(recordingTimer)
    recordingTimer = null

    if (screenRecorder) {
      await screenRecorder.stopRecording()
    }

    stopAudioWave()

    isRecording.value = false
    hasRecordedData.value = true
    statusText.value = '录制已停止'
    statusColor.value = '#2ecc71'
  } catch (error) {
    console.error('停止录制失败:', error)
    isRecording.value = false
    statusText.value = `停止录制失败: ${error.message}`
    statusColor.value = '#e74c3c'
  }
}

function formatFileSize(bytes) {
  if (bytes === 0 || !bytes) return '0 B'
  const k = 1024
  const sizes = ['B', 'KB', 'MB', 'GB']
  const i = Math.floor(Math.log(bytes) / Math.log(k))
  return parseFloat((bytes / Math.pow(k, i)).toFixed(2)) + ' ' + sizes[i]
}

function saveDownloadHistory(result) {
  try {
    const history = JSON.parse(localStorage.getItem('downloadHistory') || '[]')
    const entry = {
      taskId: result.taskId,
      filename: result.filename,
      savePath: result.filePath,
      totalBytes: result.totalBytes,
      receivedBytes: result.totalBytes,
      speed: 0,
      percent: 100,
      progressText: '100% (' + formatFileSize(result.totalBytes) + ' / ' + formatFileSize(result.totalBytes) + ')',
      status: 'completed'
    }
    const idx = history.findIndex(t => t.taskId === result.taskId)
    if (idx >= 0) {
      history[idx] = { ...history[idx], ...entry }
    } else {
      history.unshift(entry)
    }
    localStorage.setItem('downloadHistory', JSON.stringify(history))
  } catch (e) {
    console.error('保存下载记录失败:', e)
  }
}

async function saveRecording() {
  try {
    isSaving.value = true
    statusText.value = '正在保存视频...'
    statusColor.value = '#3498db'

    let result
    if (isElectron) {
      result = await screenRecorder.saveRecording()
    } else {
      result = await screenRecorder.saveRecording()
    }

    if (result.success) {
      const hasAudio = screenRecorder ? screenRecorder.hasAudio() : false
      statusText.value = `视频已保存 (${hasAudio ? '含音频' : '无声'})`
      statusColor.value = '#2ecc71'

      if (isElectron && result.taskId) {
        saveDownloadHistory(result)
      }

      setTimeout(() => {
        statusText.value = `视频已保存到: ${result.filePath || '默认下载文件夹'}`
      }, 2000)

      hasRecordedData.value = false
    } else if (result.requireConfig) {
      statusText.value = '请先在「系统设置 > 文件与存储 > 默认下载路径」中配置下载路径'
      statusColor.value = '#e74c3c'
    } else if (result.cancelled) {
      statusText.value = '保存已取消'
      statusColor.value = '#f39c12'
    }
  } catch (error) {
    console.error('保存录制失败:', error)
    statusText.value = `保存失败: ${error.message}`
    statusColor.value = '#e74c3c'
  } finally {
    isSaving.value = false
  }
}

onMounted(async () => {
  startHeartbeat()

  if (!isElectron) {
    if (selectedAudioSource.value === 'system') {
      selectedAudioSource.value = 'none'
    }
  }

  await initAudioDevices()
  updateAudioSource()
  updatePerformanceWarning()
})

onUnmounted(() => {
  stopHeartbeat()
  if (recordingTimer) clearInterval(recordingTimer)
  stopAudioWave()
  if (screenRecorder) {
    screenRecorder.cleanup()
    screenRecorder = null
  }
})
</script>

<style scoped>
.screen-recorder-page {
  margin: 0;
  padding: 0;
  background: linear-gradient(135deg, #3498db, #2980b9);
  font-family: 'Segoe UI', Tahoma, Geneva, Verdana, sans-serif;
  min-height: 100vh;
  overflow-x: hidden;
  color: #2d3748;
}

.container {
  max-width: 1200px;
  margin: 0 auto;
  padding: 20px;
}

.header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 30px;
  padding: 15px 20px;
  background: rgba(255, 255, 255, 0.9);
  border-radius: 12px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
  animation: slideDown 0.5s ease;
}

.app-title {
  font-size: 28px;
  font-weight: bold;
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 0;
}

.app-title i {
  font-size: 32px;
  color: #2980b9;
}

.back-btn {
  background: #3498db;
  color: #ffffff;
  border: none;
  padding: 10px 20px;
  border-radius: 8px;
  cursor: pointer;
  font-weight: bold;
  transition: all 0.3s ease;
  display: flex;
  align-items: center;
  gap: 8px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
}

.back-btn:hover {
  background: #2980b9;
  transform: translateY(-2px);
  box-shadow: 0 6px 15px rgba(0, 0, 0, 0.15);
}

.recording-controls {
  background: #ffffff;
  padding: 25px;
  border-radius: 15px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
  margin-bottom: 30px;
  position: relative;
  overflow: hidden;
  animation: fadeIn 0.6s ease;
}

.recording-controls::before {
  content: '';
  position: absolute;
  top: 0;
  left: 0;
  right: 0;
  height: 5px;
  background: linear-gradient(90deg, #3498db, #2ecc71);
  border-radius: 5px 5px 0 0;
}

.controls-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding-bottom: 15px;
}

.controls-title {
  font-size: 22px;
  font-weight: bold;
  color: #3498db;
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 0;
}

.controls-buttons {
  display: flex;
  gap: 15px;
}

.recording-btn {
  padding: 12px 25px;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  font-weight: bold;
  transition: all 0.3s ease;
  display: flex;
  align-items: center;
  gap: 8px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
}

.recording-btn:hover {
  transform: translateY(-3px);
  box-shadow: 0 6px 15px rgba(0, 0, 0, 0.15);
}

.recording-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
  transform: none;
  box-shadow: none;
}

.start-btn {
  background: linear-gradient(to right, #3498db, #2980b9);
  color: #ffffff;
}

.stop-btn {
  background: linear-gradient(to right, #2ecc71, #27ae60);
  color: #ffffff;
}

.save-btn {
  background: linear-gradient(to right, #718096, #4a5568);
  color: #ffffff;
}

.recording-indicator {
  display: inline-block;
  width: 12px;
  height: 12px;
  background: #2ecc71;
  border-radius: 50%;
  animation: pulse 1.2s infinite;
}

.recording-status {
  font-size: 15px;
  font-weight: 500;
  padding: 10px;
  background: #f5f7fa;
  border-radius: 8px;
  min-height: 40px;
  display: flex;
  align-items: center;
}

.settings-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 20px;
  margin-bottom: 20px;
}

.settings-control {
  background: #ffffff;
  padding: 20px;
  border-radius: 10px;
  transition: all 0.3s ease;
  border: 1px solid #e2e8f0;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
}

.settings-control:hover {
  transform: translateY(-3px);
  box-shadow: 0 6px 15px rgba(0, 0, 0, 0.15);
}

.settings-title {
  font-size: 16px;
  font-weight: bold;
  margin-bottom: 15px;
  color: #3498db;
  display: flex;
  align-items: center;
  gap: 8px;
}

.settings-row {
  display: flex;
  align-items: center;
  margin-bottom: 15px;
}

.settings-row label {
  width: 100px;
  font-size: 14px;
  margin-right: 10px;
  color: #718096;
  font-weight: 500;
}

.settings-row select,
.settings-row input {
  flex: 1;
  padding: 10px;
  border-radius: 6px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  color: #2d3748;
  transition: all 0.3s ease;
}

.settings-row select:focus,
.settings-row input:focus {
  outline: none;
  border-color: #3498db;
  box-shadow: 0 0 0 3px rgba(52, 152, 219, 0.2);
}

.settings-info {
  font-size: 12px;
  color: #718096;
  margin-top: 10px;
  display: flex;
  align-items: center;
  gap: 5px;
}

.performance-warning {
  margin-top: 10px;
  padding: 12px;
  background: rgba(255, 193, 7, 0.15);
  border-radius: 6px;
  font-size: 12px;
  color: #e67e22;
  border-left: 3px solid #e67e22;
  animation: shake 0.5s ease;
}

.audio-control {
  background: #ffffff;
  padding: 20px;
  border-radius: 10px;
  margin-bottom: 20px;
  transition: all 0.3s ease;
  border: 1px solid #e2e8f0;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.1);
}

.audio-control:hover {
  transform: translateY(-3px);
  box-shadow: 0 6px 15px rgba(0, 0, 0, 0.15);
}

.audio-title {
  font-size: 16px;
  font-weight: bold;
  margin-bottom: 15px;
  color: #3498db;
  display: flex;
  align-items: center;
  gap: 8px;
}

.audio-source-control {
  display: flex;
  align-items: center;
  margin-bottom: 15px;
}

.audio-source-control label {
  width: 80px;
  font-size: 14px;
  margin-right: 10px;
  color: #718096;
  font-weight: 500;
}

.audio-source-control select {
  flex: 1;
  padding: 10px;
  border-radius: 6px;
  background: #ffffff;
  border: 1px solid #e2e8f0;
  color: #2d3748;
  transition: all 0.3s ease;
}

.audio-source-control select:focus {
  outline: none;
  border-color: #3498db;
  box-shadow: 0 0 0 3px rgba(52, 152, 219, 0.2);
}

.audio-source-control input[type='range'] {
  flex: 1;
  margin: 0 10px;
}

.audio-source-control span {
  width: 45px;
  text-align: right;
  font-size: 14px;
  color: #718096;
}

.audio-status {
  font-size: 13px;
  margin-top: 8px;
}

.non-electron-warning {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background: rgba(255, 255, 255, 0.95);
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  z-index: 9999;
  color: #2d3748;
  padding: 30px;
  text-align: center;
  transition: opacity 0.3s ease;
}

.non-electron-warning h2 {
  font-size: 28px;
  color: #3498db;
  margin-bottom: 20px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.non-electron-warning p {
  font-size: 18px;
  margin-bottom: 30px;
  max-width: 600px;
  line-height: 1.6;
  color: #718096;
}

@keyframes slideDown {
  from { transform: translateY(-20px); opacity: 0; }
  to { transform: translateY(0); opacity: 1; }
}

@keyframes fadeIn {
  from { opacity: 0; transform: translateY(10px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes pulse {
  0% {
    transform: scale(0.95);
    box-shadow: 0 0 0 0 rgba(46, 204, 113, 0.7);
  }
  70% {
    transform: scale(1.1);
    box-shadow: 0 0 0 10px rgba(46, 204, 113, 0);
  }
  100% {
    transform: scale(0.95);
    box-shadow: 0 0 0 0 rgba(46, 204, 113, 0);
  }
}

@keyframes shake {
  0%, 100% { transform: translateX(0); }
  10%, 30%, 50%, 70%, 90% { transform: translateX(-5px); }
  20%, 40%, 60%, 80% { transform: translateX(5px); }
}

@media (max-width: 768px) {
  .settings-grid {
    grid-template-columns: 1fr;
  }
  .controls-header {
    flex-direction: column;
    gap: 15px;
  }
  .controls-buttons {
    flex-wrap: wrap;
  }
}
</style>
