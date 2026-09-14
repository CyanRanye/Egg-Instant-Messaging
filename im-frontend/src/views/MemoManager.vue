<template>
  <div class="memo-page">
    <div class="memo-container">
      <header class="memo-header">
        <h1><i class="fas fa-microphone-alt"></i>备忘录</h1>
      </header>

      <div class="memo-intro">
        <h2><i class="fas fa-lightbulb"></i>功能介绍</h2>
        <p>欢迎使用智能备忘录！可以通过语音或文字记录重要事项，支持语音回放和文字编辑，让您随时随地记录灵感。</p>
        <div class="memo-intro-grid">
          <div class="memo-intro-card">
            <h3><i class="fas fa-microphone"></i>语音记录</h3>
            <p>支持高质量语音录制，自动保存为MP3格式，方便回放。</p>
          </div>
          <div class="memo-intro-card">
            <h3><i class="fas fa-keyboard"></i>文字记录</h3>
            <p>可同时添加文字说明，便于快速浏览和搜索。</p>
          </div>
          <div class="memo-intro-card">
            <h3><i class="fas fa-search"></i>快速搜索</h3>
            <p>通过关键词快速查找特定备忘录，轻松管理大量记录。</p>
          </div>
          <div class="memo-intro-card">
            <h3><i class="fas fa-file-export"></i>数据导出</h3>
            <p>一键导出所有备忘录为文本文件，方便备份或打印。</p>
          </div>
        </div>
      </div>

      <div class="memo-stats">
        <div class="memo-stat-card">
          <h3>今日记录</h3>
          <div class="memo-stat-value">{{ todayCount }}</div>
          <div class="memo-stat-desc">今天创建的备忘录</div>
        </div>
        <div class="memo-stat-card">
          <h3>语音备忘</h3>
          <div class="memo-stat-value">{{ audioCount }}</div>
          <div class="memo-stat-desc">包含录音的备忘录</div>
        </div>
        <div class="memo-stat-card">
          <h3>文字备忘</h3>
          <div class="memo-stat-value">{{ textCount }}</div>
          <div class="memo-stat-desc">纯文字的备忘录</div>
        </div>
        <div class="memo-stat-card">
          <h3>总记录数</h3>
          <div class="memo-stat-value">{{ totalCount }}</div>
          <div class="memo-stat-desc">所有备忘录数量</div>
        </div>
      </div>

      <div class="memo-search">
        <input
          v-model="searchKeyword"
          type="text"
          placeholder="搜索备忘录..."
          @keyup.enter="searchMemos"
        />
        <button @click="searchMemos"><i class="fas fa-search"></i>搜索</button>
      </div>

      <div class="memo-btn-group">
        <button class="memo-add-btn" @click="openModal('add')"><i class="fas fa-plus"></i>添加新备忘</button>
        <button class="memo-export-btn" @click="exportMemosToTxt"><i class="fas fa-file-export"></i>导出备忘</button>
      </div>

      <div class="memo-list">
        <h2>
          <i class="fas fa-list-ul"></i>全部备忘录
          <span class="memo-total">({{ allMemos.length }})</span>
        </h2>
        <div v-if="displayMemos.length === 0" class="memo-empty-state">
          <i class="far fa-calendar-alt"></i>
          <h3>暂无备忘录</h3>
          <p>点击"添加新备忘"按钮开始创建您的第一个备忘录</p>
        </div>
        <div v-else class="memo-timeline">
          <template v-for="date in groupedDates" :key="date">
            <div class="memo-timeline-date">
              <i class="far fa-calendar"></i> {{ formatDate(date) }}
            </div>
            <div
              v-for="memo in groupedMemos[date]"
              :key="memo.id"
              class="memo-timeline-item"
            >
              <div class="memo-timeline-time"><i class="far fa-clock"></i> {{ formatTime(memo.createdTime) }}</div>
              <div class="memo-timeline-content">
                {{ memo.content ? (memo.content.length > 50 ? memo.content.substring(0, 50) + '...' : memo.content) : '[语音备忘]' }}
                <i
                  v-if="memo.audioPath"
                  class="fas fa-volume-up memo-audio-icon"
                  title="播放录音"
                  @click="playAudio(memo)"
                ></i>
              </div>
              <div class="memo-timeline-actions">
                <button class="memo-view-btn" @click="viewMemoDetails(memo)"><i class="far fa-eye"></i> 查看</button>
                <button class="memo-edit-btn" @click="openModal('edit', memo)"><i class="far fa-edit"></i> 编辑</button>
                <button class="memo-delete-btn" @click="deleteMemo(memo.id)"><i class="far fa-trash-alt"></i> 删除</button>
              </div>
            </div>
          </template>
        </div>
      </div>
    </div>

    <div v-if="showModal" class="memo-modal" @click.self="closeModal">
      <div class="memo-modal-content">
        <h2>
          <i :class="editMode ? 'far fa-edit' : 'fas fa-plus-circle'"></i>
          {{ editMode ? '编辑备忘' : '添加新备忘' }}
        </h2>
        <form @submit.prevent="saveMemo">
          <div class="memo-form-group">
            <label><i class="fas fa-align-left"></i> 备忘内容</label>
            <textarea v-model="form.content" placeholder="请输入备忘内容..."></textarea>
            <div v-if="formErrors.content" class="memo-form-error">{{ formErrors.content }}</div>
          </div>

          <div class="memo-form-group">
            <label><i class="fas fa-microphone"></i> 语音记录</label>
            <div class="memo-audio-controls">
              <button type="button" class="memo-record-btn" :disabled="isRecording" @click="startRecording"><i class="fas fa-microphone"></i> 开始录音</button>
              <button type="button" class="memo-stop-btn" :disabled="!isRecording" @click="stopRecording"><i class="fas fa-stop"></i> 停止</button>
              <div class="memo-audio-visualizer">
                <div class="memo-audio-visualizer-bar" :style="{ width: visualizerPercent + '%' }"></div>
              </div>
            </div>
            <div class="memo-audio-timer">{{ audioTimerDisplay }}</div>
            <audio v-if="audioBlobUrl" ref="audioPlayerRef" controls class="memo-audio-player" :src="audioBlobUrl"></audio>
            <audio v-if="existingAudioUrl" ref="existingAudioPlayerRef" controls class="memo-audio-player" :src="existingAudioUrl"></audio>
            <div v-if="formErrors.audio" class="memo-form-error">{{ formErrors.audio }}</div>
          </div>

          <div class="memo-form-actions">
            <button type="button" class="memo-close-btn" @click="closeModal"><i class="fas fa-times"></i>取消</button>
            <button type="submit" class="memo-save-btn"><i class="fas fa-save"></i>保存</button>
          </div>
        </form>
      </div>
    </div>

    <div v-if="showDetailModal" class="memo-modal" @click.self="closeDetailModal">
      <div class="memo-modal-content memo-detail-content">
        <h2><i class="far fa-sticky-note"></i> 备忘录详情</h2>
        <div class="memo-detail-body">
          <div class="memo-detail-time">
            <i class="far fa-clock"></i> {{ formatDate(detailMemo.createdTime) }} {{ formatTime(detailMemo.createdTime) }}
          </div>
          <div class="memo-detail-text">
            {{ detailMemo.content || '无文字内容' }}
          </div>
          <div v-if="detailMemo.audioPath" class="memo-detail-audio">
            <audio ref="detailAudioPlayerRef" controls class="memo-audio-player"></audio>
          </div>
        </div>
        <div class="memo-detail-actions">
          <button class="memo-close-btn" @click="closeDetailModal"><i class="fas fa-times"></i> 关闭</button>
        </div>
      </div>
    </div>

    <div v-if="showFloatingBtn" class="memo-floating-btn" @click="openModal('add')">
      <i class="fas fa-plus"></i>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onUnmounted, nextTick } from 'vue'
import { getAccessToken } from '@/js/common/token-manager.js'
import { api } from '@/js/common/api-client.js'

const API_BASE_URL = window.location.origin.replace(/^http:/, 'https:')

const currentUserId = ref('')
const allMemos = ref([])
const searchKeyword = ref('')
const showModal = ref(false)
const showDetailModal = ref(false)
const editMode = ref(false)
const editingId = ref(null)
const showFloatingBtn = ref(false)
const isRecording = ref(false)
const visualizerPercent = ref(0)
const audioTimerDisplay = ref('00:00')
const audioBlobUrl = ref('')
const existingAudioUrl = ref('')
const hasMicrophonePermission = ref(false)

const audioPlayerRef = ref(null)
const existingAudioPlayerRef = ref(null)
const detailAudioPlayerRef = ref(null)

const detailMemo = ref({})

const form = reactive({
  content: '',
  audioFile: null
})

const formErrors = reactive({
  content: '',
  audio: ''
})

let mediaRecorder = null
let audioChunks = []
let recordingInterval = null
let recordingSeconds = 0
let audioContext = null
let analyser = null
let microphone = null
let recordedBlob = null
let recordedFileName = ''

const todayCount = ref(0)
const audioCount = computed(() => allMemos.value.filter(m => m.audioPath).length)
const textCount = computed(() => allMemos.value.filter(m => m.content && !m.audioPath).length)
const totalCount = computed(() => allMemos.value.length)

const displayMemos = computed(() => {
  if (!searchKeyword.value.trim()) return allMemos.value
  return allMemos.value.filter(m => m.content && m.content.toLowerCase().includes(searchKeyword.value.trim().toLowerCase()))
})

const groupedMemos = computed(() => {
  const map = {}
  displayMemos.value.forEach(m => {
    const date = m.createdTime.split('T')[0]
    if (!map[date]) map[date] = []
    map[date].push(m)
  })
  return map
})

const groupedDates = computed(() => Object.keys(groupedMemos.value).sort().reverse())

function formatDate(dateString) {
  const date = new Date(dateString)
  const today = new Date()
  const tomorrow = new Date()
  tomorrow.setDate(today.getDate() + 1)
  if (date.toDateString() === today.toDateString()) return '今天'
  if (date.toDateString() === tomorrow.toDateString()) return '明天'
  return date.toLocaleDateString('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' })
}

function formatTime(dateTimeString) {
  const date = new Date(dateTimeString)
  return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false })
}

function loadUserInfo() {
  const accessToken = getAccessToken()
  if (!accessToken) {
    window.location.href = 'login.html'
    return
  }
  try {
    const payload = accessToken.split('.')[1]
    const decoded = JSON.parse(atob(payload))
    currentUserId.value = decoded.sub || ''
  } catch (e) {
    console.error('加载用户信息失败:', e)
  }
}

async function checkMicrophonePermission() {
  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    stream.getTracks().forEach(track => track.stop())
    hasMicrophonePermission.value = true
  } catch (error) {
    console.error('麦克风访问被拒绝:', error)
    hasMicrophonePermission.value = false
  }
}

async function loadMemos() {
  const accessToken = getAccessToken()
  if (!accessToken || !currentUserId.value) return
  try {
    const response = await api.get('/bwl', {
      headers: { 'X-User-Id': currentUserId.value }
    })
    if (!response.ok) throw new Error('获取备忘录失败')
    allMemos.value = await response.json()
  } catch (error) {
    console.error('加载备忘录失败:', error)
  }
}

async function loadTodayCount() {
  const accessToken = getAccessToken()
  if (!accessToken || !currentUserId.value) return
  try {
    const response = await api.get('/bwl/today', {
      headers: { 'X-User-Id': currentUserId.value }
    })
    if (response.ok) {
      const todayMemos = await response.json()
      todayCount.value = todayMemos.length
    }
  } catch (error) {
    console.error('加载今日备忘录数量失败:', error)
  }
}

function searchMemos() {
  // computed 自动响应 searchKeyword 变化
}

function openModal(mode, memo = null) {
  formErrors.content = ''
  formErrors.audio = ''
  audioBlobUrl.value = ''
  existingAudioUrl.value = ''
  recordedBlob = null
  recordedFileName = ''
  audioTimerDisplay.value = '00:00'
  recordingSeconds = 0
  visualizerPercent.value = 0

  if (mode === 'add') {
    editMode.value = false
    editingId.value = null
    form.content = ''
    form.audioFile = null
  } else if (mode === 'edit' && memo) {
    editMode.value = true
    editingId.value = memo.id
    form.content = memo.content || ''
    form.audioFile = memo.audioPath || null
    if (memo.audioPath) {
      loadAudioForEdit(memo.audioPath)
    }
  }
  showModal.value = true
}

function closeModal() {
  showModal.value = false
  stopRecording()
  cleanupAudio()
}

function cleanupAudio() {
  if (audioBlobUrl.value) {
    URL.revokeObjectURL(audioBlobUrl.value)
    audioBlobUrl.value = ''
  }
  if (existingAudioUrl.value) {
    URL.revokeObjectURL(existingAudioUrl.value)
    existingAudioUrl.value = ''
  }
  recordedBlob = null
  recordedFileName = ''
}

async function loadAudioForEdit(audioPath) {
  const accessToken = getAccessToken()
  try {
    const response = await fetch(`${API_BASE_URL}/api/bwl/download/${audioPath}`, {
      headers: {
        'Authorization': `Bearer ${accessToken}`,
        'X-User-Id': currentUserId.value
      }
    })
    if (!response.ok) throw new Error('获取音频文件失败')
    const blob = await response.blob()
    existingAudioUrl.value = URL.createObjectURL(blob)
  } catch (error) {
    console.error('加载音频失败:', error)
  }
}

async function startRecording() {
  if (!hasMicrophonePermission.value) {
    alert('麦克风访问被拒绝，请检查浏览器权限设置')
    return
  }

  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    audioChunks = []
    recordingSeconds = 0
    audioTimerDisplay.value = '00:00'

    audioContext = new (window.AudioContext || window.webkitAudioContext)()
    analyser = audioContext.createAnalyser()
    analyser.fftSize = 256
    microphone = audioContext.createMediaStreamSource(stream)
    microphone.connect(analyser)

    mediaRecorder = new MediaRecorder(stream)
    mediaRecorder.ondataavailable = (e) => {
      if (e.data.size > 0) audioChunks.push(e.data)
    }
    mediaRecorder.onstop = () => {
      stream.getTracks().forEach(track => track.stop())
      if (audioChunks.length > 0) {
        recordedBlob = new Blob(audioChunks, { type: 'audio/mp3' })
        recordedFileName = `recording_${Date.now()}.mp3`
        if (audioBlobUrl.value) URL.revokeObjectURL(audioBlobUrl.value)
        audioBlobUrl.value = URL.createObjectURL(recordedBlob)
        existingAudioUrl.value = ''
        form.audioFile = recordedFileName
        nextTick(() => {
          if (audioPlayerRef.value) {
            audioPlayerRef.value.load()
          }
        })
      }
      if (audioContext) audioContext.close()
      if (microphone) microphone.disconnect()
      audioContext = null
      analyser = null
      microphone = null
    }

    mediaRecorder.start()
    isRecording.value = true
    visualizerPercent.value = 0

    recordingInterval = setInterval(() => {
      updateAudioVisualizer()
      recordingSeconds += 0.03
      const minutes = Math.floor(recordingSeconds / 60)
      const seconds = Math.floor(recordingSeconds % 60)
      audioTimerDisplay.value = `${minutes.toString().padStart(2, '0')}:${seconds.toString().padStart(2, '0')}`
    }, 30)
  } catch (error) {
    console.error('录音失败:', error)
    alert('录音失败，请检查麦克风权限或重试')
  }
}

function updateAudioVisualizer() {
  if (!analyser) return
  const bufferLength = analyser.frequencyBinCount
  const dataArray = new Uint8Array(bufferLength)
  analyser.getByteFrequencyData(dataArray)
  let sum = 0
  for (let i = 0; i < bufferLength; i++) sum += dataArray[i]
  const average = sum / bufferLength
  visualizerPercent.value = Math.min(average / 100, 1) * 100
}

function stopRecording() {
  if (mediaRecorder && mediaRecorder.state !== 'inactive') {
    mediaRecorder.stop()
    clearInterval(recordingInterval)
    isRecording.value = false
  }
}

async function saveMemo() {
  formErrors.content = ''
  formErrors.audio = ''

  if (!form.content.trim() && !recordedBlob && !form.audioFile) {
    formErrors.content = '请输入备忘内容或录制语音'
    return
  }

  const formData = new FormData()
  formData.append('content', form.content.trim())

  if (recordedBlob) {
    formData.append('audioFile', recordedBlob, recordedFileName)
  }

  const url = editMode.value
    ? `/bwl/${editingId.value}`
    : `/bwl`

  try {
    const response = await api.post(url, formData, {
      headers: { 'X-User-Id': currentUserId.value }
    })
    if (!response.ok) throw new Error(response.statusText)
    closeModal()
    await loadMemos()
    await loadTodayCount()
  } catch (error) {
    console.error('保存备忘录失败:', error)
    alert('保存备忘录失败，请重试')
  }
}

async function deleteMemo(id) {
  if (!confirm('确定要删除这个备忘录吗？')) return
  try {
    const response = await api.post(`/bwl/delete/${id}`, null, {
      headers: { 'X-User-Id': currentUserId.value }
    })
    if (!response.ok) throw new Error(response.statusText)
    await loadMemos()
    await loadTodayCount()
  } catch (error) {
    console.error('删除备忘录失败:', error)
    alert('删除备忘录失败，请重试')
  }
}

async function playAudio(memo) {
  if (!memo.audioPath) return
  const accessToken = getAccessToken()
  try {
    const response = await fetch(`${API_BASE_URL}/api/bwl/download/${memo.audioPath}`, {
      headers: {
        'Authorization': `Bearer ${accessToken}`,
        'X-User-Id': currentUserId.value
      }
    })
    if (!response.ok) throw new Error('获取音频文件失败')
    const blob = await response.blob()
    const audioUrl = URL.createObjectURL(blob)
    const audio = new Audio(audioUrl)
    audio.onended = () => URL.revokeObjectURL(audioUrl)
    audio.play()
  } catch (error) {
    console.error('加载音频失败:', error)
  }
}

function viewMemoDetails(memo) {
  detailMemo.value = memo
  showDetailModal.value = true
  nextTick(async () => {
    if (memo.audioPath && detailAudioPlayerRef.value) {
      const accessToken = getAccessToken()
      try {
        const response = await fetch(`${API_BASE_URL}/api/bwl/download/${memo.audioPath}`, {
          headers: {
            'Authorization': `Bearer ${accessToken}`,
            'X-User-Id': currentUserId.value
          }
        })
        if (!response.ok) throw new Error('获取音频文件失败')
        const blob = await response.blob()
        const audioUrl = URL.createObjectURL(blob)
        detailAudioPlayerRef.value.src = audioUrl
        detailAudioPlayerRef.value.onended = () => URL.revokeObjectURL(audioUrl)
      } catch (error) {
        console.error('加载音频失败:', error)
      }
    }
  })
}

function closeDetailModal() {
  showDetailModal.value = false
  if (detailAudioPlayerRef.value) {
    detailAudioPlayerRef.value.src = ''
  }
}

function exportMemosToTxt() {
  if (allMemos.value.length === 0) {
    alert('没有可导出的备忘录')
    return
  }
  let txt = '我的备忘录\n\n'
  const map = {}
  allMemos.value.forEach(m => {
    const date = m.createdTime.split('T')[0]
    if (!map[date]) map[date] = []
    map[date].push(m)
  })
  Object.keys(map).sort().reverse().forEach(date => {
    txt += `${formatDate(date)}\n`
    txt += '='.repeat(formatDate(date).length) + '\n\n'
    map[date].forEach(m => {
      const time = formatTime(m.createdTime)
      const type = m.audioPath ? '[语音]' : '[文字]'
      txt += `${time} ${type} ${m.content || ''}\n`
    })
    txt += '\n'
  })
  const blob = new Blob([txt], { type: 'text/plain' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `备忘录_${new Date().toISOString().split('T')[0]}.txt`
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  URL.revokeObjectURL(url)
}

let scrollHandler = null

onMounted(() => {
  loadUserInfo()
  checkMicrophonePermission()
  loadMemos()
  loadTodayCount()
  scrollHandler = () => {
    showFloatingBtn.value = window.scrollY > 300
  }
  window.addEventListener('scroll', scrollHandler)
})

onUnmounted(() => {
  if (scrollHandler) window.removeEventListener('scroll', scrollHandler)
  if (recordingInterval) clearInterval(recordingInterval)
  if (mediaRecorder && mediaRecorder.state !== 'inactive') {
    mediaRecorder.stream.getTracks().forEach(track => track.stop())
  }
  cleanupAudio()
})
</script>

<style scoped>
.memo-page {
  --memo-blue: #2680eb;
  --memo-blue-light: #e6f2ff;
  --memo-blue-dark: #1a6fda;
  --memo-green: #00aa55;
  --memo-green-dark: #008844;
  --memo-red: #ff3000;
  --memo-red-dark: #e62e00;
  --memo-gray: #f5f5f5;
  --memo-gray-dark: #e6e6e6;
  --memo-text: #333;
  --memo-text-light: #666;
  --memo-text-lighter: #999;

  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif;
  margin: 0;
  padding: 0;
  background: linear-gradient(135deg, #f5f7fa 0%, #c3cfe2 100%);
  color: var(--memo-text);
  line-height: 1.6;
  height: 100%;
  overflow-y: auto;
  overflow-x: hidden;
}

.memo-container {
  max-width: 1400px;
  margin: 0 auto;
  padding: 30px;
}

.memo-header {
  background: linear-gradient(135deg, var(--memo-blue), var(--memo-blue-dark));
  color: #fff;
  padding: 30px 0;
  margin-bottom: 30px;
  border-radius: 12px;
  box-shadow: 0 8px 16px rgba(0, 0, 0, 0.1);
  text-align: center;
  transition: all 0.3s ease;
  position: relative;
  overflow: hidden;
}

.memo-header:hover {
  box-shadow: 0 12px 24px rgba(0, 0, 0, 0.15);
  transform: translateY(-2px);
}

.memo-header::before {
  content: "";
  position: absolute;
  top: -50%;
  left: -50%;
  width: 200%;
  height: 200%;
  background: radial-gradient(circle, rgba(255, 255, 255, 0.1) 0%, rgba(255, 255, 255, 0) 70%);
  transform: rotate(30deg);
  animation: memoShine 6s infinite linear;
}

@keyframes memoShine {
  0% { transform: rotate(30deg) translate(-10%, -10%); }
  100% { transform: rotate(30deg) translate(10%, 10%); }
}

.memo-header h1 {
  margin: 0;
  font-weight: 600;
  font-size: 2.2rem;
  text-shadow: 0 2px 4px rgba(0, 0, 0, 0.2);
}

.memo-header h1 i {
  margin-right: 12px;
}

.memo-intro {
  background: linear-gradient(135deg, #f8f9fa, #e9ecef);
  padding: 20px;
  border-radius: 8px;
  box-shadow: 0 4px 6px rgba(0, 0, 0, 0.05);
  transition: transform 0.3s ease;
  margin-bottom: 30px;
}

.memo-intro:hover {
  transform: translateY(-5px);
}

.memo-intro h2 {
  margin-top: 0;
  color: var(--memo-text);
}

.memo-intro > p {
  color: var(--memo-text-light);
  margin-bottom: 20px;
}

.memo-intro-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(250px, 1fr));
  gap: 20px;
}

.memo-intro-card {
  background: #fff;
  padding: 20px;
  border-radius: 8px;
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.08);
  transition: all 0.3s ease;
  border-left: 4px solid var(--memo-blue);
}

.memo-intro-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.1);
}

.memo-intro-card h3 {
  color: var(--memo-blue);
  margin-top: 0;
}

.memo-intro-card p {
  color: var(--memo-text-light);
  margin: 0;
}

.memo-stats {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
  gap: 20px;
  margin-bottom: 30px;
}

.memo-stat-card {
  background: #fff;
  border-radius: 12px;
  padding: 25px;
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.08);
  transition: all 0.3s ease;
  text-align: center;
}

.memo-stat-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 8px 25px rgba(0, 0, 0, 0.12);
}

.memo-stat-card h3 {
  margin: 0 0 10px;
  color: var(--memo-text);
  font-size: 1rem;
}

.memo-stat-value {
  font-size: 2.5rem;
  font-weight: 700;
  color: var(--memo-blue);
  margin-bottom: 8px;
}

.memo-stat-desc {
  font-size: 0.85rem;
  color: var(--memo-text-lighter);
}

.memo-search {
  background: #fff;
  border-radius: 8px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.08);
  padding: 20px;
  margin-bottom: 20px;
  display: flex;
  align-items: center;
  gap: 10px;
  transition: all 0.3s ease;
}

.memo-search:hover {
  box-shadow: 0 6px 16px rgba(0, 0, 0, 0.12);
}

.memo-search input {
  flex: 1;
  padding: 12px 15px;
  border: 1px solid #ddd;
  border-radius: 4px;
  font-size: 1em;
  transition: all 0.3s ease;
  box-shadow: inset 0 1px 3px rgba(0, 0, 0, 0.05);
  outline: none;
}

.memo-search input:focus {
  border-color: var(--memo-blue);
  box-shadow: 0 0 0 3px rgba(38, 128, 235, 0.2);
}

.memo-search button,
.memo-btn-group button {
  padding: 12px 20px;
  background: var(--memo-blue);
  color: #fff;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 1em;
  transition: all 0.3s ease;
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.1);
  white-space: nowrap;
}

.memo-search button:hover,
.memo-btn-group button:hover {
  background: var(--memo-blue-dark);
  transform: translateY(-2px);
  box-shadow: 0 4px 8px rgba(0, 0, 0, 0.15);
}

.memo-search button:active,
.memo-btn-group button:active {
  transform: translateY(0);
}

.memo-btn-group {
  display: flex;
  gap: 10px;
  margin-bottom: 30px;
}

.memo-add-btn {
  background: var(--memo-green) !important;
}

.memo-add-btn:hover {
  background: var(--memo-green-dark) !important;
}

.memo-export-btn {
  background: #666 !important;
}

.memo-export-btn:hover {
  background: #555 !important;
}

.memo-list {
  background: #fff;
  padding: 20px;
  border-radius: 8px;
  box-shadow: 0 4px 6px rgba(0, 0, 0, 0.05);
}

.memo-list h2 {
  margin-top: 0;
}

.memo-total {
  font-size: 0.8em;
  color: var(--memo-text-light);
  font-weight: normal;
}

.memo-empty-state {
  text-align: center;
  padding: 40px 20px;
  color: var(--memo-text-light);
}

.memo-empty-state i {
  font-size: 3em;
  margin-bottom: 20px;
  color: #ddd;
  opacity: 0.5;
}

.memo-timeline {
  margin-top: 20px;
}

.memo-timeline-date {
  font-weight: bold;
  margin: 20px 0 10px;
  color: var(--memo-blue);
  font-size: 1.1em;
}

.memo-timeline-item {
  display: flex;
  align-items: center;
  padding: 15px;
  margin-bottom: 15px;
  background: #fff;
  border-radius: 8px;
  border-left: 4px solid var(--memo-blue);
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.05);
  transition: all 0.3s ease;
  gap: 10px;
}

.memo-timeline-item:hover {
  transform: translateX(5px);
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.1);
}

.memo-timeline-time {
  min-width: 100px;
  color: var(--memo-text-light);
  flex-shrink: 0;
}

.memo-timeline-content {
  flex: 1;
  word-break: break-all;
}

.memo-audio-icon {
  margin-left: 10px;
  cursor: pointer;
  color: var(--memo-blue);
  transition: color 0.2s;
}

.memo-audio-icon:hover {
  color: var(--memo-blue-dark);
}

.memo-timeline-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.memo-timeline-actions button {
  padding: 8px 14px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 0.9em;
  color: #fff;
  transition: all 0.3s ease;
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.1);
  white-space: nowrap;
}

.memo-timeline-actions button:hover {
  transform: translateY(-2px);
  box-shadow: 0 4px 8px rgba(0, 0, 0, 0.15);
}

.memo-view-btn {
  background: #666;
}

.memo-view-btn:hover {
  background: #555;
}

.memo-edit-btn {
  background: var(--memo-blue);
}

.memo-edit-btn:hover {
  background: var(--memo-blue-dark);
}

.memo-delete-btn {
  background: var(--memo-red);
}

.memo-delete-btn:hover {
  background: var(--memo-red-dark);
}

.memo-modal {
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(0, 0, 0, 0.5);
  z-index: 1000;
  display: flex;
  justify-content: center;
  align-items: center;
  backdrop-filter: blur(5px);
}

.memo-modal-content {
  background: #fff;
  padding: 30px;
  border-radius: 8px;
  width: 90%;
  max-width: 600px;
  max-height: 90vh;
  overflow-y: auto;
  animation: memoModalIn 0.3s ease;
  box-shadow: 0 10px 25px rgba(0, 0, 0, 0.2);
}

.memo-detail-content {
  max-width: 800px;
}

@keyframes memoModalIn {
  from { transform: translateY(-20px); opacity: 0; }
  to { transform: translateY(0); opacity: 1; }
}

.memo-modal-content h2 {
  margin-top: 0;
}

.memo-form-group {
  margin-bottom: 20px;
}

.memo-form-group label {
  display: block;
  margin-bottom: 8px;
  font-weight: bold;
  color: var(--memo-text);
}

.memo-form-group textarea {
  width: 100%;
  padding: 12px;
  border: 1px solid #ddd;
  border-radius: 4px;
  font-size: 1em;
  transition: all 0.3s ease;
  min-height: 100px;
  resize: vertical;
  box-sizing: border-box;
  outline: none;
}

.memo-form-group textarea:focus {
  border-color: var(--memo-blue);
  box-shadow: 0 0 0 3px rgba(38, 128, 235, 0.2);
}

.memo-form-error {
  color: var(--memo-red);
  font-size: 0.9em;
  margin-top: 5px;
}

.memo-audio-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-top: 5px;
}

.memo-audio-controls button {
  padding: 10px 15px;
  border: none;
  border-radius: 4px;
  font-size: 0.9em;
  color: #fff;
  cursor: pointer;
  transition: all 0.3s ease;
  white-space: nowrap;
}

.memo-audio-controls button:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.memo-record-btn {
  background: var(--memo-red);
}

.memo-record-btn:hover:not(:disabled) {
  background: var(--memo-red-dark);
}

.memo-stop-btn {
  background: #666;
}

.memo-stop-btn:hover:not(:disabled) {
  background: #555;
}

.memo-audio-visualizer {
  flex: 1;
  height: 30px;
  background: #f0f0f0;
  border-radius: 4px;
  overflow: hidden;
  box-shadow: inset 0 1px 3px rgba(0, 0, 0, 0.1);
}

.memo-audio-visualizer-bar {
  height: 100%;
  background: linear-gradient(90deg, var(--memo-blue), #4dabf7);
  width: 0%;
  transition: width 0.1s;
}

.memo-audio-timer {
  font-size: 0.9em;
  color: var(--memo-text-light);
  text-align: center;
  margin-top: 5px;
}

.memo-audio-player {
  width: 100%;
  margin-top: 10px;
  border-radius: 4px;
}

.memo-form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.memo-form-actions button {
  padding: 12px 20px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 1em;
  color: #fff;
  transition: all 0.3s ease;
  box-shadow: 0 2px 5px rgba(0, 0, 0, 0.1);
}

.memo-form-actions button:hover {
  transform: translateY(-2px);
  box-shadow: 0 4px 8px rgba(0, 0, 0, 0.15);
}

.memo-close-btn {
  background: var(--memo-red);
}

.memo-close-btn:hover {
  background: var(--memo-red-dark);
}

.memo-save-btn {
  background: var(--memo-green);
}

.memo-save-btn:hover {
  background: var(--memo-green-dark);
}

.memo-detail-body {
  margin-bottom: 20px;
}

.memo-detail-time {
  color: var(--memo-text-light);
  margin-bottom: 10px;
}

.memo-detail-text {
  background: #f8f9fa;
  padding: 15px;
  border-radius: 5px;
  margin-bottom: 15px;
  white-space: pre-wrap;
  word-break: break-all;
}

.memo-detail-audio {
  margin-top: 15px;
}

.memo-detail-actions {
  display: flex;
  justify-content: flex-end;
}

.memo-detail-actions button {
  padding: 10px 20px;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 1em;
  color: #fff;
  transition: all 0.3s ease;
}

.memo-detail-actions button:hover {
  transform: translateY(-2px);
}

.memo-floating-btn {
  position: fixed;
  bottom: 30px;
  right: 30px;
  width: 60px;
  height: 60px;
  background: var(--memo-green);
  color: #fff;
  border-radius: 50%;
  display: flex;
  justify-content: center;
  align-items: center;
  font-size: 1.5em;
  cursor: pointer;
  box-shadow: 0 4px 15px rgba(0, 0, 0, 0.2);
  transition: all 0.3s ease;
  z-index: 100;
}

.memo-floating-btn:hover {
  background: var(--memo-green-dark);
  transform: scale(1.1) translateY(-5px);
  box-shadow: 0 6px 20px rgba(0, 0, 0, 0.3);
}

.memo-floating-btn:active {
  transform: scale(0.95);
}
</style>