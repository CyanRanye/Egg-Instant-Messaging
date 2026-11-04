<template>
  <div class="sr-page">
    <header class="sr-header">
      <button class="sr-back-btn" @click="goBack">
        <i class="fas fa-arrow-left"></i> 返回
      </button>
      <div class="sr-title-wrap">
        <i class="fas fa-video sr-title-icon"></i>
        <h1 class="sr-title">屏幕录制</h1>
      </div>
      <span class="sr-env-badge" :class="{ web: !isElectron }">
        <i :class="isElectron ? 'fas fa-desktop' : 'fas fa-globe'"></i>
        {{ isElectron ? '桌面端' : 'Web 端' }}
      </span>
    </header>

    <main class="sr-body">
      <div class="sr-layout">
        <!-- 录制控制面板 -->
        <section class="sr-panel">
          <div class="sr-panel-head">
            <span class="sr-panel-title">录制控制</span>
            <span
              class="sr-state"
              :class="{ recording: isRecording, ready: !isRecording && hasRecordedData }"
            >
              <span class="sr-state-dot"></span>
              {{ isRecording ? '录制中' : (hasRecordedData ? '待保存' : '空闲') }}
            </span>
          </div>

          <div class="sr-timer">{{ recordedTimeText }}</div>

          <div class="sr-chips">
            <span class="sr-chip">
              <i class="fas fa-tachometer-alt"></i>{{ selectedFrameRate }} fps
            </span>
            <span class="sr-chip">
              <i class="fas fa-expand"></i>{{ selectedResolution }} ·
              {{ resolutionMap[selectedResolution].width }}x{{ resolutionMap[selectedResolution].height }}
            </span>
            <span class="sr-chip">
              <i class="fas fa-microphone"></i>{{ getAudioSourceName(selectedAudioSource) }}
            </span>
          </div>

          <div class="sr-actions">
            <button
              class="sr-btn sr-btn-primary"
              :disabled="isRecording || isSaving"
              @click="startRecording"
            >
              <i class="fas fa-play"></i> 开始录制
            </button>
            <button
              class="sr-btn sr-btn-danger"
              :disabled="!isRecording"
              @click="stopRecording"
            >
              <i class="fas fa-stop"></i> 停止录制
            </button>
            <button
              class="sr-btn sr-btn-ghost"
              :disabled="!hasRecordedData || isRecording || isSaving"
              @click="saveRecording"
            >
              <i class="fas fa-save"></i> {{ isSaving ? '保存中...' : '保存视频' }}
            </button>
          </div>

          <div class="sr-status" :class="'status-' + statusType">
            {{ statusText }}
          </div>
        </section>

        <!-- 设置栏 -->
        <aside class="sr-side">
          <div class="sr-setting-card">
            <div class="sr-setting-head">
              <i class="fas fa-tachometer-alt"></i>
              <span>帧率设置</span>
            </div>
            <div class="sr-field">
              <label for="frame-rate">帧率</label>
              <select id="frame-rate" v-model.number="selectedFrameRate" :disabled="isRecording">
                <option :value="30">30 fps</option>
                <option :value="60">60 fps</option>
                <option :value="75">75 fps</option>
                <option :value="120">120 fps</option>
                <option :value="144">144 fps</option>
              </select>
            </div>
            <p class="sr-setting-hint">更高的帧率需要更强的性能</p>
          </div>

          <div class="sr-setting-card">
            <div class="sr-setting-head">
              <i class="fas fa-expand"></i>
              <span>分辨率设置</span>
            </div>
            <div class="sr-field">
              <label for="resolution">分辨率</label>
              <select
                id="resolution"
                v-model="selectedResolution"
                :disabled="isRecording"
                @change="updatePerformanceWarning"
              >
                <option value="540p">540p</option>
                <option value="720p">720p</option>
                <option value="1080p">1080p</option>
                <option value="1440p">1440p</option>
                <option value="4k">4K</option>
              </select>
            </div>
            <p class="sr-setting-hint">
              当前输出 {{ resolutionMap[selectedResolution].width }}x{{ resolutionMap[selectedResolution].height }}
            </p>
            <div v-show="showPerformanceWarning" class="sr-warning">
              <i class="fas fa-exclamation-triangle"></i>
              高帧率或高分辨率可能影响录制性能，建议使用 60fps + 1080p
            </div>
          </div>

          <div class="sr-setting-card">
            <div class="sr-setting-head">
              <i class="fas fa-microphone"></i>
              <span>音频设置</span>
            </div>
            <div class="sr-field">
              <label for="audio-source">音频源</label>
              <select
                id="audio-source"
                v-model="selectedAudioSource"
                :disabled="isRecording"
                @change="updateAudioSource"
              >
                <option value="system" v-show="isElectron" id="system-audio-option">系统音频</option>
                <option value="microphone">麦克风</option>
                <option value="none">无音频</option>
              </select>
            </div>

            <div class="sr-volume">
              <label for="audio-volume">音量</label>
              <input
                type="range"
                id="audio-volume"
                v-model.number="volumeValue"
                min="0"
                max="100"
                @input="onVolumeChange"
              >
              <span>{{ volumeValue }}%</span>
            </div>

            <div class="sr-audio-status" :class="'is-' + audioStatusType">
              {{ audioStatusText }}
            </div>

            <canvas ref="audioWaveRef" id="audio-wave" width="400" height="60" class="sr-wave"></canvas>
          </div>
        </aside>
      </div>
    </main>

    <div v-if="showWebWarning" class="sr-modal" :style="{ opacity: webWarningOpacity }">
      <div class="sr-modal-card">
        <div class="sr-modal-icon">
          <i class="fas fa-desktop"></i>
        </div>
        <h2>非桌面端环境</h2>
        <p>当前在浏览器中运行，录制能力受限。建议使用 EIM 桌面客户端，以获得完整的屏幕录制体验。</p>
        <p class="sr-modal-note">Web 端仅支持麦克风音频，不支持系统音频录制。</p>
        <button class="sr-btn sr-btn-primary" @click="closeWebWarning">我知道了</button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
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
const statusType = ref('idle')
const recordedTimeText = ref('00:00')
const audioStatusText = ref('检测中...')
const audioStatusType = ref('idle')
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
  recordedTimeText.value = formatTime(recordingTime)
  let hasAudio = false
  if (screenRecorder) {
    hasAudio = screenRecorder.hasAudio()
  }
  statusText.value = hasAudio ? '录制中 · 含音频' : '录制中 · 无声'
  statusType.value = 'info'
}

function onVolumeChange() {
  const volume = volumeValue.value / 100
  if (screenRecorder) {
    screenRecorder.setVolume(volume)
  }
}

function updateAudioSource() {
  statusText.value = `音频源已设置为: ${getAudioSourceName(selectedAudioSource.value)}`
  statusType.value = 'info'
}

async function initAudioDevices() {
  try {
    if (selectedAudioSource.value === 'microphone') {
      try {
        const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
        stream.getTracks().forEach(track => track.stop())
        audioStatusText.value = '麦克风可用'
        audioStatusType.value = 'success'
        return true
      } catch (error) {
        audioStatusText.value = '麦克风权限被拒绝'
        audioStatusType.value = 'error'
        return false
      }
    } else if (selectedAudioSource.value === 'system') {
      audioStatusText.value = '系统音频可用'
      audioStatusType.value = 'success'
      return true
    } else {
      audioStatusText.value = '无音频来源'
      audioStatusType.value = 'idle'
      return true
    }
  } catch (error) {
    console.error('音频检测失败:', error)
    audioStatusText.value = '检测失败'
    audioStatusType.value = 'error'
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

    canvasCtx.fillStyle = '#f8fafc'
    canvasCtx.fillRect(0, 0, canvas.width, canvas.height)
    canvasCtx.lineWidth = 2
    canvasCtx.strokeStyle = '#1e88e5'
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
    recordedTimeText.value = '00:00'
    statusType.value = 'info'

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
        statusType.value = 'warning'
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
    statusType.value = 'error'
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
    statusText.value = `录制已停止 · 时长 ${recordedTimeText.value}`
    statusType.value = 'success'
  } catch (error) {
    console.error('停止录制失败:', error)
    isRecording.value = false
    statusText.value = `停止录制失败: ${error.message}`
    statusType.value = 'error'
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
    statusType.value = 'info'

    let result
    if (isElectron) {
      result = await screenRecorder.saveRecording()
    } else {
      result = await screenRecorder.saveRecording()
    }

    if (result.success) {
      const hasAudio = screenRecorder ? screenRecorder.hasAudio() : false
      statusText.value = `视频已保存 (${hasAudio ? '含音频' : '无声'})`
      statusType.value = 'success'

      if (isElectron && result.taskId) {
        saveDownloadHistory(result)
      }

      setTimeout(() => {
        statusText.value = `视频已保存到: ${result.filePath || '默认下载文件夹'}`
      }, 2000)

      hasRecordedData.value = false
    } else if (result.requireConfig) {
      statusText.value = '请先在「系统设置 > 文件与存储 > 默认下载路径」中配置下载路径'
      statusType.value = 'error'
    } else if (result.cancelled) {
      statusText.value = '保存已取消'
      statusType.value = 'warning'
    }
  } catch (error) {
    console.error('保存录制失败:', error)
    statusText.value = `保存失败: ${error.message}`
    statusType.value = 'error'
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
.sr-page {
  height: 100vh;
  display: flex;
  flex-direction: column;
  background: #f8fafc;
  color: #1e293b;
  font-family: 'PingFang SC', 'Microsoft YaHei', 'Segoe UI', sans-serif;
  overflow: hidden;
}

/* ==================== 顶部栏 ==================== */
.sr-header {
  flex-shrink: 0;
  height: 56px;
  display: flex;
  align-items: center;
  gap: 16px;
  padding: 0 24px;
  background: #ffffff;
  border-bottom: 1px solid #e2e8f0;
}

.sr-back-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 14px;
  font-size: 13px;
  font-family: inherit;
  color: #475569;
  background: transparent;
  border: 1px solid #e2e8f0;
  border-radius: 6px;
  cursor: pointer;
  transition: background-color 0.18s ease, border-color 0.18s ease, color 0.18s ease;
}

.sr-back-btn:hover {
  background: #f1f5f9;
  border-color: #cbd5e1;
  color: #1e293b;
}

.sr-title-wrap {
  display: flex;
  align-items: center;
  gap: 8px;
}

.sr-title-icon {
  color: #1e88e5;
  font-size: 16px;
}

.sr-title {
  margin: 0;
  font-size: 16px;
  font-weight: 600;
  color: #1e293b;
}

.sr-env-badge {
  margin-left: auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 10px;
  font-size: 12px;
  color: #1e88e5;
  background: #eff6ff;
  border: 1px solid #dbeafe;
  border-radius: 999px;
}

.sr-env-badge.web {
  color: #64748b;
  background: #f8fafc;
  border-color: #e2e8f0;
}

/* ==================== 主体布局 ==================== */
.sr-body {
  flex: 1;
  overflow-y: auto;
  padding: 24px 32px;
}

.sr-layout {
  max-width: 1120px;
  margin: 0 auto;
  display: grid;
  grid-template-columns: minmax(0, 1.55fr) minmax(300px, 0.95fr);
  gap: 20px;
  align-items: start;
  animation: srFadeIn 0.28s ease both;
}

@keyframes srFadeIn {
  from { opacity: 0; transform: translateY(6px); }
  to { opacity: 1; transform: translateY(0); }
}

.sr-panel,
.sr-setting-card {
  background: #ffffff;
  border: 1px solid #e8ecf1;
  border-radius: 10px;
  box-shadow: 0 1px 3px rgba(0, 0, 0, 0.05);
}

.sr-panel {
  padding: 24px 26px;
}

/* ==================== 录制控制 ==================== */
.sr-panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 8px;
}

.sr-panel-title {
  font-size: 14px;
  font-weight: 600;
  color: #334155;
}

.sr-state {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #94a3b8;
}

.sr-state-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #cbd5e1;
}

.sr-state.recording {
  color: #dc2626;
}

.sr-state.recording .sr-state-dot {
  background: #dc2626;
  animation: srPulse 1.6s ease-in-out infinite;
}

.sr-state.ready {
  color: #16a34a;
}

.sr-state.ready .sr-state-dot {
  background: #16a34a;
}

@keyframes srPulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.3; }
}

.sr-timer {
  margin: 6px 0 16px;
  font-size: 48px;
  font-weight: 600;
  line-height: 1.15;
  letter-spacing: 0.5px;
  color: #1e293b;
  font-variant-numeric: tabular-nums;
}

.sr-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 26px;
}

.sr-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  font-size: 12px;
  color: #64748b;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  border-radius: 6px;
}

.sr-chip i {
  font-size: 11px;
  color: #94a3b8;
}

.sr-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.sr-btn {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 9px 18px;
  font-size: 13px;
  font-weight: 500;
  font-family: inherit;
  border: 1px solid transparent;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 0.18s ease, border-color 0.18s ease, color 0.18s ease;
}

.sr-btn:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

.sr-btn-primary {
  background: #1e88e5;
  color: #ffffff;
}

.sr-btn-primary:hover:not(:disabled) {
  background: #1976d2;
}

.sr-btn-danger {
  background: #fef2f2;
  color: #dc2626;
  border-color: #fecaca;
}

.sr-btn-danger:hover:not(:disabled) {
  background: #fee2e2;
  border-color: #fca5a5;
}

.sr-btn-ghost {
  background: #f1f5f9;
  color: #475569;
  border-color: #e2e8f0;
}

.sr-btn-ghost:hover:not(:disabled) {
  background: #e2e8f0;
  color: #1e293b;
}

.sr-status {
  margin-top: 22px;
  padding: 10px 12px;
  font-size: 12.5px;
  line-height: 1.5;
  color: #64748b;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  border-radius: 8px;
}

.sr-status.status-info {
  color: #1e88e5;
  background: #eff6ff;
  border-color: #dbeafe;
}

.sr-status.status-success {
  color: #15803d;
  background: #f0fdf4;
  border-color: #dcfce7;
}

.sr-status.status-warning {
  color: #b45309;
  background: #fffbeb;
  border-color: #fde68a;
}

.sr-status.status-error {
  color: #b91c1c;
  background: #fef2f2;
  border-color: #fecaca;
}

/* ==================== 设置卡片 ==================== */
.sr-side {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.sr-setting-card {
  padding: 18px 20px;
}

.sr-setting-head {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 14px;
  padding-bottom: 10px;
  font-size: 13.5px;
  font-weight: 600;
  color: #334155;
  border-bottom: 1px solid #f1f5f9;
}

.sr-setting-head i {
  width: 16px;
  font-size: 13px;
  color: #64748b;
  text-align: center;
}

.sr-field {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.sr-field label {
  font-size: 12px;
  color: #64748b;
}

.sr-field select {
  width: 100%;
  padding: 8px 10px;
  font-size: 13px;
  font-family: inherit;
  color: #1e293b;
  background: #ffffff;
  border: 1px solid #d1d5db;
  border-radius: 6px;
  outline: none;
  cursor: pointer;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}

.sr-field select:focus {
  border-color: #1e88e5;
  box-shadow: 0 0 0 3px rgba(30, 136, 229, 0.12);
}

.sr-field select:disabled {
  background: #f8fafc;
  color: #94a3b8;
  cursor: not-allowed;
}

.sr-setting-hint {
  margin: 12px 0 0;
  font-size: 12px;
  line-height: 1.5;
  color: #94a3b8;
}

.sr-warning {
  margin-top: 10px;
  padding: 9px 10px;
  font-size: 12px;
  line-height: 1.5;
  color: #b45309;
  background: #fffbeb;
  border: 1px solid #fde68a;
  border-radius: 6px;
}

.sr-warning i {
  margin-right: 4px;
}

.sr-volume {
  display: grid;
  grid-template-columns: auto 1fr 44px;
  align-items: center;
  gap: 10px;
  margin-top: 14px;
}

.sr-volume label {
  font-size: 12px;
  color: #64748b;
}

.sr-volume input[type='range'] {
  width: 100%;
  accent-color: #1e88e5;
  cursor: pointer;
}

.sr-volume span {
  font-size: 12px;
  color: #64748b;
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.sr-audio-status {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 14px;
  font-size: 12px;
  color: #94a3b8;
}

.sr-audio-status::before {
  content: '';
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: currentColor;
  opacity: 0.7;
}

.sr-audio-status.is-success {
  color: #16a34a;
}

.sr-audio-status.is-error {
  color: #dc2626;
}

.sr-wave {
  display: none;
  width: 100%;
  height: 48px;
  margin-top: 14px;
  background: #f8fafc;
  border: 1px solid #eef2f7;
  border-radius: 6px;
}

/* ==================== Web 端提示弹窗 ==================== */
.sr-modal {
  position: fixed;
  inset: 0;
  z-index: 9999;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 24px;
  background: rgba(15, 23, 42, 0.35);
  backdrop-filter: blur(4px);
  transition: opacity 0.25s ease;
}

.sr-modal-card {
  width: 440px;
  max-width: 100%;
  padding: 32px;
  text-align: center;
  background: #ffffff;
  border: 1px solid #e8ecf1;
  border-radius: 12px;
  box-shadow: 0 20px 60px rgba(15, 23, 42, 0.18);
  animation: srModalIn 0.22s ease both;
}

@keyframes srModalIn {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}

.sr-modal-icon {
  width: 52px;
  height: 52px;
  margin: 0 auto 16px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
  color: #1e88e5;
  background: #eff6ff;
  border-radius: 50%;
}

.sr-modal-card h2 {
  margin: 0 0 10px;
  font-size: 18px;
  font-weight: 600;
  color: #1e293b;
}

.sr-modal-card p {
  margin: 0 0 8px;
  font-size: 13px;
  line-height: 1.7;
  color: #64748b;
}

.sr-modal-note {
  margin-bottom: 22px !important;
  font-size: 12px !important;
  color: #94a3b8 !important;
}

/* ==================== 滚动条 ==================== */
.sr-body::-webkit-scrollbar {
  width: 8px;
}

.sr-body::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.sr-body::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.sr-body::-webkit-scrollbar-track {
  background: transparent;
}

/* ==================== 窄屏适配 ==================== */
@media (max-width: 960px) {
  .sr-layout {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 600px) {
  .sr-header {
    padding: 0 16px;
    gap: 10px;
  }

  .sr-body {
    padding: 16px;
  }

  .sr-panel {
    padding: 20px;
  }

  .sr-timer {
    font-size: 38px;
  }

  .sr-actions {
    flex-direction: column;
    align-items: stretch;
  }

  .sr-btn {
    justify-content: center;
  }
}
</style>
