<template>
  <div class="schedule-page">
    <div class="schedule-container">
      <header class="schedule-header">
        <h1><i class="fas fa-calendar-alt"></i>智能日程管理</h1>
        <p>高效管理您的每日任务，合理安排时间，提升工作效率与生活质量</p>
      </header>

      <div class="schedule-stats">
        <div class="schedule-stat-card">
          <h3>今日待办</h3>
          <div class="schedule-stat-value">{{ todayCount }}</div>
          <div class="schedule-stat-desc">需要今天完成的任务</div>
        </div>
        <div class="schedule-stat-card schedule-stat-high">
          <h3>高优先级</h3>
          <div class="schedule-stat-value">{{ highPriorityCount }}</div>
          <div class="schedule-stat-desc">需要优先处理的任务</div>
        </div>
        <div class="schedule-stat-card schedule-stat-medium">
          <h3>中优先级</h3>
          <div class="schedule-stat-value">{{ mediumPriorityCount }}</div>
          <div class="schedule-stat-desc">重要但不紧急的任务</div>
        </div>
        <div class="schedule-stat-card schedule-stat-low">
          <h3>低优先级</h3>
          <div class="schedule-stat-value">{{ lowPriorityCount }}</div>
          <div class="schedule-stat-desc">可以稍后处理的任务</div>
        </div>
      </div>

      <div class="schedule-search">
        <input
          v-model="searchKeyword"
          type="text"
          placeholder="搜索日程..."
          @keyup.enter="searchSchedules"
        />
        <button @click="searchSchedules"><i class="fas fa-search"></i>搜索</button>
      </div>

      <div class="schedule-btn-group">
        <button class="schedule-add-btn" @click="openModal('add')"><i class="fas fa-plus"></i>添加新日程</button>
        <button class="schedule-export-btn" @click="exportSchedules"><i class="fas fa-file-export"></i>导出日程</button>
      </div>

      <div class="schedule-today">
        <h2><i class="fas fa-sun"></i>今日安排</h2>
        <p v-if="todaySchedules.length === 0" class="schedule-empty"><i class="fas fa-calendar-check"></i><br>今日没有安排</p>
        <div
          v-for="s in todaySchedules"
          :key="s.id"
          class="schedule-item schedule-item-today"
          :class="'schedule-item-' + getPriorityClass(s.priority)"
        >
          <div class="schedule-item-time"><i class="far fa-clock"></i> {{ formatTime(s.scheduleTime) }}</div>
          <div class="schedule-item-content">
            {{ s.content }}
            <span class="schedule-item-priority" :class="'schedule-priority-' + getPriorityClass(s.priority)">
              <i :class="getPriorityIcon(s.priority)"></i> {{ getPriorityText(s.priority) }}
            </span>
          </div>
          <div class="schedule-item-actions">
            <button class="schedule-edit-btn" @click="openModal('edit', s)"><i class="far fa-edit"></i> 编辑</button>
            <button class="schedule-delete-btn" @click="deleteSchedule(s.id)"><i class="far fa-trash-alt"></i> 删除</button>
          </div>
        </div>
      </div>

      <div v-if="tomorrowSchedules.length > 0" class="schedule-tomorrow">
        <i class="fas fa-bell"></i>
        <div>
          <strong>明日提醒：</strong>
          <span>{{ tomorrowSchedulesText }}</span>
        </div>
      </div>

      <div class="schedule-list">
        <h2>
          <i class="fas fa-list-ul"></i>全部待办事件
          <span class="schedule-total">({{ allSchedules.length }})</span>
        </h2>
        <div v-if="displaySchedules.length === 0" class="schedule-empty-state">
          <i class="far fa-calendar-alt"></i>
          <h3>暂无日程安排</h3>
          <p>点击"添加新日程"按钮开始创建您的第一个日程</p>
        </div>
        <div v-else class="schedule-timeline">
          <template v-for="(date, dIdx) in groupedDates" :key="date">
            <div class="schedule-timeline-date">
              <i class="far fa-calendar"></i> {{ formatDate(date) }}
            </div>
            <div
              v-for="s in groupedSchedules[date]"
              :key="s.id"
              class="schedule-timeline-item"
              :style="isScheduleToday(s) ? { borderLeft: '3px solid ' + getPriorityColor(s.priority) } : {}"
            >
              <div class="schedule-timeline-time"><i class="far fa-clock"></i> {{ formatTime(s.scheduleTime) }}</div>
              <div class="schedule-timeline-content">
                {{ s.content }}
                <span class="schedule-timeline-priority" :class="'schedule-priority-' + getPriorityClass(s.priority)">
                  <i :class="getPriorityIcon(s.priority)"></i> {{ getPriorityText(s.priority) }}
                </span>
              </div>
              <div class="schedule-timeline-actions">
                <button class="schedule-edit-btn" @click="openModal('edit', s)"><i class="far fa-edit"></i> 编辑</button>
                <button class="schedule-delete-btn" @click="deleteSchedule(s.id)"><i class="far fa-trash-alt"></i> 删除</button>
              </div>
            </div>
          </template>
        </div>
      </div>
    </div>

    <div v-if="showModal" class="schedule-modal" @click.self="closeModal">
      <div class="schedule-modal-content">
        <h2>
          <i :class="editMode ? 'far fa-edit' : 'fas fa-calendar-plus'"></i>
          {{ editMode ? '编辑日程' : '添加新日程' }}
        </h2>
        <form @submit.prevent="saveSchedule">
          <div class="schedule-form-group">
            <label><i class="fas fa-align-left"></i> 日程内容</label>
            <textarea v-model="form.content" required placeholder="请输入日程内容..."></textarea>
            <div v-if="formErrors.content" class="schedule-form-error">{{ formErrors.content }}</div>
          </div>
          <div class="schedule-form-group">
            <label><i class="far fa-clock"></i> 日期时间</label>
            <input v-model="form.scheduleTime" type="datetime-local" required />
            <div v-if="formErrors.scheduleTime" class="schedule-form-error">{{ formErrors.scheduleTime }}</div>
          </div>
          <div class="schedule-form-group">
            <label><i class="fas fa-exclamation-circle"></i> 优先级</label>
            <select v-model="form.priority">
              <option :value="1">高优先级</option>
              <option :value="2">中优先级</option>
              <option :value="3">低优先级</option>
            </select>
          </div>
          <div class="schedule-form-actions">
            <button type="button" class="schedule-close-btn" @click="closeModal"><i class="fas fa-times"></i>取消</button>
            <button type="submit" class="schedule-save-btn"><i class="fas fa-save"></i>保存</button>
          </div>
        </form>
      </div>
    </div>

    <div v-if="showFloatingBtn" class="schedule-floating-btn" @click="openModal('add')">
      <i class="fas fa-plus"></i>
    </div>
  </div>
</template>

<script setup>
import { ref, reactive, computed, onMounted, onUnmounted } from 'vue'
import { getAccessToken } from '@/js/common/token-manager.js'
import { api } from '@/js/common/api-client.js'

const API_BASE_URL = window.location.origin.replace(/^http:/, 'https:')

const currentUserId = ref('')
const allSchedules = ref([])
const searchKeyword = ref('')
const showModal = ref(false)
const editMode = ref(false)
const editingId = ref(null)
const showFloatingBtn = ref(false)

const form = reactive({
  content: '',
  scheduleTime: '',
  priority: 2
})

const formErrors = reactive({
  content: '',
  scheduleTime: ''
})

const todaySchedules = computed(() => allSchedules.value.filter(isScheduleToday))
const tomorrowSchedules = computed(() => allSchedules.value.filter(isScheduleTomorrow))
const todayCount = computed(() => todaySchedules.value.length)
const highPriorityCount = computed(() => allSchedules.value.filter(s => s.priority === 1).length)
const mediumPriorityCount = computed(() => allSchedules.value.filter(s => s.priority === 2).length)
const lowPriorityCount = computed(() => allSchedules.value.filter(s => s.priority === 3).length)

const tomorrowSchedulesText = computed(() => {
  return tomorrowSchedules.value.map(s => `${formatTime(s.scheduleTime)} ${s.content}`).join('，')
})

const displaySchedules = computed(() => {
  if (!searchKeyword.value.trim()) return allSchedules.value
  return allSchedules.value.filter(s => s.content.toLowerCase().includes(searchKeyword.value.trim().toLowerCase()))
})

const groupedSchedules = computed(() => {
  const map = {}
  displaySchedules.value.forEach(s => {
    const date = s.scheduleTime.split('T')[0]
    if (!map[date]) map[date] = []
    map[date].push(s)
  })
  return map
})

const groupedDates = computed(() => Object.keys(groupedSchedules.value).sort())

function getPriorityText(p) {
  switch (p) {
    case 1: return '高优先级'
    case 2: return '中优先级'
    case 3: return '低优先级'
    default: return ''
  }
}

function getPriorityClass(p) {
  switch (p) {
    case 1: return 'high'
    case 2: return 'medium'
    case 3: return 'low'
    default: return ''
  }
}

function getPriorityIcon(p) {
  switch (p) {
    case 1: return 'fas fa-exclamation-triangle'
    case 2: return 'fas fa-exclamation-circle'
    case 3: return 'fas fa-info-circle'
    default: return 'fas fa-circle'
  }
}

function getPriorityColor(p) {
  switch (p) {
    case 1: return '#ff3000'
    case 2: return '#ff6a00'
    case 3: return '#00aa55'
    default: return '#2680eb'
  }
}

function isScheduleToday(s) {
  return new Date(s.scheduleTime).toDateString() === new Date().toDateString()
}

function isScheduleTomorrow(s) {
  const tomorrow = new Date()
  tomorrow.setDate(tomorrow.getDate() + 1)
  return new Date(s.scheduleTime).toDateString() === tomorrow.toDateString()
}

function formatTime(dateTimeString) {
  const date = new Date(dateTimeString)
  return date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hour12: false })
}

function formatDate(dateString) {
  const date = new Date(dateString)
  const today = new Date()
  const tomorrow = new Date()
  tomorrow.setDate(today.getDate() + 1)
  if (date.toDateString() === today.toDateString()) return '今天'
  if (date.toDateString() === tomorrow.toDateString()) return '明天'
  return date.toLocaleDateString('zh-CN', { year: 'numeric', month: 'long', day: 'numeric', weekday: 'long' })
}

function formatDateTimeForInput(date) {
  const y = date.getFullYear()
  const m = String(date.getMonth() + 1).padStart(2, '0')
  const d = String(date.getDate()).padStart(2, '0')
  const h = String(date.getHours()).padStart(2, '0')
  const mi = String(date.getMinutes()).padStart(2, '0')
  return `${y}-${m}-${d}T${h}:${mi}`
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

async function loadSchedules() {
  const accessToken = getAccessToken()
  if (!accessToken || !currentUserId.value) return
  try {
    const response = await api.get('/schedules', {
      headers: { 'X-User-Id': currentUserId.value }
    })
    if (!response.ok) throw new Error('获取日程失败')
    allSchedules.value = await response.json()
  } catch (error) {
    console.error('加载日程失败:', error)
  }
}

function searchSchedules() {
  // computed 自动响应 searchKeyword 变化，无需手动操作
}

function openModal(mode, schedule = null) {
  formErrors.content = ''
  formErrors.scheduleTime = ''
  if (mode === 'add') {
    editMode.value = false
    editingId.value = null
    form.content = ''
    const now = new Date()
    now.setHours(now.getHours() + 1)
    now.setMinutes(0, 0, 0)
    form.scheduleTime = formatDateTimeForInput(now)
    form.priority = 2
  } else if (mode === 'edit' && schedule) {
    editMode.value = true
    editingId.value = schedule.id
    form.content = schedule.content
    form.scheduleTime = formatDateTimeForInput(new Date(schedule.scheduleTime))
    form.priority = schedule.priority
  }
  showModal.value = true
}

function closeModal() {
  showModal.value = false
}

async function saveSchedule() {
  formErrors.content = ''
  formErrors.scheduleTime = ''
  let valid = true
  if (!form.content.trim()) {
    formErrors.content = '请输入日程内容'
    valid = false
  }
  if (!form.scheduleTime) {
    formErrors.scheduleTime = '请选择日期时间'
    valid = false
  }
  if (!valid) return

  const data = {
    content: form.content.trim(),
    scheduleTime: form.scheduleTime,
    priority: form.priority
  }

  const url = editMode.value
    ? `/schedules/${editingId.value}`
    : `/schedules`

  try {
    const response = await api.post(url, data, {
      headers: { 'X-User-Id': currentUserId.value }
    })
    if (!response.ok) throw new Error(response.statusText)
    closeModal()
    await loadSchedules()
  } catch (error) {
    console.error('保存日程失败:', error)
    alert('保存日程失败，请重试')
  }
}

async function deleteSchedule(id) {
  if (!confirm('确定要删除这个日程吗？')) return
  try {
    const response = await api.post(`/schedules/delete/${id}`, null, {
      headers: { 'X-User-Id': currentUserId.value }
    })
    if (!response.ok) throw new Error(response.statusText)
    await loadSchedules()
  } catch (error) {
    console.error('删除日程失败:', error)
    alert('删除日程失败，请重试')
  }
}

function exportSchedules() {
  if (allSchedules.value.length === 0) {
    alert('没有可导出的日程')
    return
  }
  let txt = '我的日程安排\n\n'
  const map = {}
  allSchedules.value.forEach(s => {
    const date = s.scheduleTime.split('T')[0]
    if (!map[date]) map[date] = []
    map[date].push(s)
  })
  Object.keys(map).sort().forEach(date => {
    txt += `${formatDate(date)}\n`
    txt += '='.repeat(formatDate(date).length) + '\n\n'
    map[date].forEach(s => {
      txt += `${formatTime(s.scheduleTime)} [${getPriorityText(s.priority)}] ${s.content}\n`
    })
    txt += '\n'
  })
  const blob = new Blob([txt], { type: 'text/plain' })
  const url = URL.createObjectURL(blob)
  const a = document.createElement('a')
  a.href = url
  a.download = `日程安排_${new Date().toISOString().split('T')[0]}.txt`
  document.body.appendChild(a)
  a.click()
  document.body.removeChild(a)
  URL.revokeObjectURL(url)
}

let scrollHandler = null

onMounted(() => {
  loadUserInfo()
  loadSchedules()
  scrollHandler = () => {
    showFloatingBtn.value = window.scrollY > 300
  }
  window.addEventListener('scroll', scrollHandler)
})

onUnmounted(() => {
  if (scrollHandler) {
    window.removeEventListener('scroll', scrollHandler)
  }
})
</script>

<style scoped>
.schedule-page {
  --sch-blue: #2680eb;
  --sch-blue-light: #e6f2ff;
  --sch-blue-dark: #1a6fda;
  --sch-orange: #ff6a00;
  --sch-orange-light: #fff0e6;
  --sch-green: #00aa55;
  --sch-green-light: #e6f7f0;
  --sch-red: #ff3000;
  --sch-red-light: #ffebe6;
  --sch-gray: #f5f5f5;
  --sch-gray-dark: #e6e6e6;
  --sch-text: #333;
  --sch-text-light: #666;
  --sch-text-lighter: #999;

  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, sans-serif;
  margin: 0;
  padding: 0;
  background: linear-gradient(135deg, #f5f7fa 0%, #c3cfe2 100%);
  color: var(--sch-text);
  line-height: 1.6;
  height: 100%;
  overflow-y: auto;
  overflow-x: hidden;
}

.schedule-container {
  max-width: 1400px;
  margin: 0 auto;
  padding: 30px;
}

.schedule-header {
  background: linear-gradient(135deg, var(--sch-blue), var(--sch-blue-dark));
  color: #fff;
  padding: 30px 0;
  margin-bottom: 40px;
  border-radius: 12px;
  box-shadow: 0 8px 16px rgba(0, 0, 0, 0.1);
  text-align: center;
  transition: all 0.3s ease;
  position: relative;
  overflow: hidden;
}

.schedule-header:hover {
  box-shadow: 0 12px 24px rgba(0, 0, 0, 0.15);
  transform: translateY(-2px);
}

.schedule-header::before {
  content: "";
  position: absolute;
  top: -50%;
  left: -50%;
  width: 200%;
  height: 200%;
  background: radial-gradient(circle, rgba(255, 255, 255, 0.1) 0%, rgba(255, 255, 255, 0) 70%);
  transform: rotate(30deg);
  animation: schShine 6s infinite linear;
}

@keyframes schShine {
  0% { transform: rotate(30deg) translate(-10%, -10%); }
  100% { transform: rotate(30deg) translate(10%, 10%); }
}

.schedule-header h1 {
  margin: 0;
  font-weight: 600;
  font-size: 2.5rem;
  text-shadow: 0 2px 4px rgba(0, 0, 0, 0.2);
}

.schedule-header h1 i {
  margin-right: 15px;
}

.schedule-header p {
  max-width: 800px;
  margin: 15px auto 0;
  font-size: 1.1em;
  opacity: 0.9;
  word-wrap: break-word;
}

.schedule-stats {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 20px;
  margin-bottom: 30px;
}

.schedule-stat-card {
  background: #fff;
  border-radius: 12px;
  padding: 25px;
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.08);
  transition: all 0.3s ease;
  text-align: center;
}

.schedule-stat-card:hover {
  transform: translateY(-3px);
  box-shadow: 0 8px 25px rgba(0, 0, 0, 0.12);
}

.schedule-stat-card h3 {
  margin: 0 0 10px;
  color: var(--sch-text);
  font-size: 1rem;
}

.schedule-stat-value {
  font-size: 2.5rem;
  font-weight: 700;
  color: var(--sch-blue);
  margin-bottom: 8px;
}

.schedule-stat-high .schedule-stat-value { color: var(--sch-red); }
.schedule-stat-medium .schedule-stat-value { color: var(--sch-orange); }
.schedule-stat-low .schedule-stat-value { color: var(--sch-green); }

.schedule-stat-desc {
  font-size: 0.85rem;
  color: var(--sch-text-lighter);
}

.schedule-search {
  background: #fff;
  border-radius: 8px;
  box-shadow: 0 4px 12px rgba(0, 0, 0, 0.08);
  padding: 20px;
  margin-bottom: 20px;
  display: flex;
  align-items: center;
  transition: all 0.3s ease;
}

.schedule-search:hover {
  box-shadow: 0 6px 16px rgba(0, 0, 0, 0.12);
}

.schedule-search input {
  flex: 1;
  padding: 12px 20px;
  border: 1px solid var(--sch-gray-dark);
  border-radius: 6px;
  font-size: 1.1em;
  transition: all 0.3s ease;
  box-sizing: border-box;
}

.schedule-search input:focus {
  border-color: var(--sch-blue);
  outline: none;
  box-shadow: 0 0 0 3px rgba(38, 128, 235, 0.2);
}

.schedule-search button {
  background: var(--sch-blue);
  color: #fff;
  border: none;
  border-radius: 6px;
  padding: 12px 25px;
  margin-left: 15px;
  cursor: pointer;
  font-size: 1.1em;
  transition: all 0.3s ease;
  display: flex;
  align-items: center;
  flex-shrink: 0;
}

.schedule-search button:hover {
  background: var(--sch-blue-dark);
  transform: translateY(-2px);
}

.schedule-search button i {
  margin-right: 8px;
}

.schedule-btn-group {
  display: flex;
  margin-bottom: 30px;
}

.schedule-add-btn {
  background: linear-gradient(135deg, var(--sch-blue), var(--sch-blue-dark));
  color: #fff;
  padding: 15px 30px;
  font-size: 1.2em;
  border-radius: 8px;
  border: none;
  box-shadow: 0 6px 12px rgba(0, 0, 0, 0.1);
  transition: all 0.3s ease;
  display: flex;
  align-items: center;
  cursor: pointer;
}

.schedule-add-btn:hover {
  transform: translateY(-5px);
  box-shadow: 0 10px 20px rgba(0, 0, 0, 0.15);
}

.schedule-add-btn i {
  margin-right: 12px;
}

.schedule-export-btn {
  background: linear-gradient(135deg, var(--sch-green), #009944);
  color: #fff;
  padding: 15px 30px;
  font-size: 1.2em;
  border-radius: 8px;
  border: none;
  box-shadow: 0 6px 12px rgba(0, 0, 0, 0.1);
  transition: all 0.3s ease;
  display: flex;
  align-items: center;
  cursor: pointer;
  margin-left: 15px;
}

.schedule-export-btn:hover {
  transform: translateY(-5px);
  box-shadow: 0 10px 20px rgba(0, 0, 0, 0.15);
}

.schedule-export-btn i {
  margin-right: 12px;
}

.schedule-today {
  background: #fff;
  border-left: 6px solid var(--sch-blue);
  padding: 25px;
  margin-bottom: 30px;
  border-radius: 12px;
  box-shadow: 0 8px 16px rgba(0, 0, 0, 0.08);
  transition: all 0.3s ease;
}

.schedule-today:hover {
  transform: translateY(-3px);
  box-shadow: 0 12px 24px rgba(0, 0, 0, 0.12);
}

.schedule-today h2 {
  margin: 0 0 15px;
  color: var(--sch-blue);
  font-weight: 600;
  font-size: 1.5rem;
  display: flex;
  align-items: center;
}

.schedule-today h2 i {
  margin-right: 12px;
}

.schedule-tomorrow {
  background: var(--sch-blue-light);
  padding: 20px;
  margin-bottom: 30px;
  border-radius: 12px;
  border-left: 6px solid var(--sch-blue);
  display: flex;
  align-items: center;
  transition: all 0.3s ease;
}

.schedule-tomorrow:hover {
  transform: translateY(-2px);
  box-shadow: 0 6px 12px rgba(0, 0, 0, 0.1);
}

.schedule-tomorrow > i {
  margin-right: 15px;
  font-size: 1.5em;
  color: var(--sch-blue);
  flex-shrink: 0;
}

.schedule-tomorrow div {
  word-wrap: break-word;
}

.schedule-empty {
  color: var(--sch-text-lighter);
  font-style: italic;
  padding: 15px;
  text-align: center;
}

.schedule-item {
  padding: 20px;
  border-bottom: 1px solid var(--sch-gray-dark);
  display: flex;
  justify-content: space-between;
  align-items: center;
  transition: all 0.3s ease;
  position: relative;
}

.schedule-item:last-child {
  border-bottom: none;
}

.schedule-item:hover {
  background: var(--sch-gray);
  transform: translateX(10px);
}

.schedule-item-today {
  background: var(--sch-blue-light);
  border-left: 6px solid var(--sch-blue);
  animation: schBorderPulse 2s infinite;
}

.schedule-item-high { animation: schBorderPulseRed 2s infinite; }
.schedule-item-medium { animation: schBorderPulseOrange 2s infinite; }
.schedule-item-low { animation: schBorderPulseGreen 2s infinite; }

@keyframes schBorderPulse {
  0%, 100% { border-left-color: var(--sch-blue); }
  50% { border-left-color: #a7c7ff; }
}

@keyframes schBorderPulseRed {
  0%, 100% { border-left-color: var(--sch-red); }
  50% { border-left-color: #ff8a80; }
}

@keyframes schBorderPulseOrange {
  0%, 100% { border-left-color: var(--sch-orange); }
  50% { border-left-color: #ffd180; }
}

@keyframes schBorderPulseGreen {
  0%, 100% { border-left-color: var(--sch-green); }
  50% { border-left-color: #81c784; }
}

.schedule-item-time {
  color: var(--sch-blue);
  font-size: 1em;
  margin-right: 20px;
  font-weight: 500;
  min-width: 100px;
  display: flex;
  align-items: center;
  flex-shrink: 0;
}

.schedule-item-time i {
  margin-right: 8px;
}

.schedule-item-content {
  flex-grow: 1;
  font-size: 1.1em;
  word-wrap: break-word;
  max-width: 60%;
}

.schedule-item-priority {
  display: inline-flex;
  align-items: center;
  padding: 5px 15px;
  border-radius: 20px;
  font-size: 0.9em;
  font-weight: bold;
  margin-left: 15px;
}

.schedule-priority-high {
  background: var(--sch-red-light);
  color: var(--sch-red);
}

.schedule-priority-medium {
  background: var(--sch-orange-light);
  color: var(--sch-orange);
}

.schedule-priority-low {
  background: var(--sch-green-light);
  color: var(--sch-green);
}

.schedule-item-actions {
  display: flex;
  gap: 15px;
  flex-shrink: 0;
}

.schedule-edit-btn {
  background: var(--sch-blue-light);
  color: var(--sch-blue);
  border: none;
  border-radius: 6px;
  padding: 8px 16px;
  cursor: pointer;
  font-size: 1em;
  transition: all 0.2s ease;
  display: flex;
  align-items: center;
}

.schedule-edit-btn:hover {
  background: var(--sch-blue);
  color: #fff;
  transform: translateY(-2px);
}

.schedule-edit-btn i {
  margin-right: 8px;
}

.schedule-delete-btn {
  background: var(--sch-red-light);
  color: var(--sch-red);
  border: none;
  border-radius: 6px;
  padding: 8px 16px;
  cursor: pointer;
  font-size: 1em;
  transition: all 0.2s ease;
  display: flex;
  align-items: center;
}

.schedule-delete-btn:hover {
  background: var(--sch-red);
  color: #fff;
  transform: translateY(-2px);
}

.schedule-delete-btn i {
  margin-right: 8px;
}

.schedule-list {
  background: #fff;
  border-radius: 12px;
  box-shadow: 0 8px 16px rgba(0, 0, 0, 0.08);
  margin-bottom: 30px;
  overflow: hidden;
  transition: all 0.3s ease;
}

.schedule-list:hover {
  box-shadow: 0 12px 24px rgba(0, 0, 0, 0.12);
}

.schedule-list h2 {
  padding: 20px;
  margin: 0;
  border-bottom: 1px solid var(--sch-gray-dark);
  font-weight: 600;
  font-size: 1.5rem;
  display: flex;
  align-items: center;
}

.schedule-list h2 i {
  margin-right: 12px;
}

.schedule-total {
  font-size: 0.8em;
  color: var(--sch-text-light);
  margin-left: auto;
}

.schedule-empty-state {
  padding: 40px;
  text-align: center;
  color: var(--sch-text-lighter);
}

.schedule-empty-state i {
  font-size: 3rem;
  margin-bottom: 15px;
  display: block;
}

.schedule-empty-state h3 {
  margin: 0 0 10px;
  color: var(--sch-text);
}

.schedule-timeline {
  position: relative;
  padding: 20px 20px 20px 80px;
}

.schedule-timeline::before {
  content: '';
  position: absolute;
  left: 50px;
  top: 0;
  bottom: 0;
  width: 3px;
  background: linear-gradient(to bottom, var(--sch-blue), var(--sch-green));
}

.schedule-timeline-date {
  position: relative;
  margin: 40px 0 20px;
  font-weight: 600;
  color: var(--sch-blue);
  font-size: 1.3em;
  display: flex;
  align-items: center;
}

.schedule-timeline-date::before {
  content: '';
  position: absolute;
  left: -45px;
  top: 50%;
  transform: translateY(-50%);
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: var(--sch-blue);
  border: 4px solid #fff;
  box-shadow: 0 0 0 3px var(--sch-blue);
  z-index: 1;
}

.schedule-timeline-item {
  position: relative;
  margin-bottom: 25px;
  padding: 20px;
  background: #fff;
  border-radius: 10px;
  box-shadow: 0 5px 15px rgba(0, 0, 0, 0.08);
  transition: all 0.3s ease;
  border-left: 3px solid var(--sch-blue);
}

.schedule-timeline-item:hover {
  box-shadow: 0 8px 25px rgba(0, 0, 0, 0.15);
  transform: translateY(-5px);
}

.schedule-timeline-item::before {
  content: '';
  position: absolute;
  left: -40px;
  top: 25px;
  width: 15px;
  height: 15px;
  border-radius: 50%;
  background: var(--sch-blue);
  border: 3px solid #fff;
  z-index: 1;
}

.schedule-timeline-time {
  font-size: 1em;
  color: var(--sch-blue);
  margin-bottom: 10px;
  display: flex;
  align-items: center;
}

.schedule-timeline-time i {
  margin-right: 10px;
}

.schedule-timeline-content {
  font-size: 1.1em;
  line-height: 1.6;
  word-wrap: break-word;
}

.schedule-timeline-priority {
  display: inline-flex;
  align-items: center;
  margin-top: 12px;
  padding: 5px 15px;
  border-radius: 20px;
  font-size: 0.9em;
  font-weight: bold;
}

.schedule-timeline-actions {
  display: flex;
  gap: 15px;
  margin-top: 20px;
}

.schedule-modal {
  display: flex;
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background: rgba(0, 0, 0, 0.5);
  z-index: 1000;
  justify-content: center;
  align-items: center;
  animation: schFadeIn 0.3s ease;
}

.schedule-modal-content {
  background: #fff;
  padding: 30px;
  border-radius: 12px;
  width: 90%;
  max-width: 600px;
  box-shadow: 0 15px 30px rgba(0, 0, 0, 0.2);
  animation: schModalOpen 0.3s ease;
}

.schedule-modal-content h2 {
  margin: 0 0 25px;
  color: var(--sch-text);
}

.schedule-modal-content h2 i {
  margin-right: 10px;
}

@keyframes schFadeIn {
  from { opacity: 0; }
  to { opacity: 1; }
}

@keyframes schModalOpen {
  from { transform: translateY(-20px); opacity: 0; }
  to { transform: translateY(0); opacity: 1; }
}

.schedule-form-group {
  margin-bottom: 25px;
}

.schedule-form-group label {
  display: block;
  margin-bottom: 12px;
  font-weight: 500;
  color: var(--sch-text);
  font-size: 1.1em;
}

.schedule-form-group label i {
  margin-right: 8px;
}

.schedule-form-group textarea,
.schedule-form-group input,
.schedule-form-group select {
  width: 100%;
  padding: 15px;
  border: 1px solid var(--sch-gray-dark);
  border-radius: 8px;
  box-sizing: border-box;
  font-size: 1.1em;
  transition: all 0.3s ease;
}

.schedule-form-group textarea {
  height: 120px;
  resize: vertical;
}

.schedule-form-group textarea:focus,
.schedule-form-group input:focus,
.schedule-form-group select:focus {
  border-color: var(--sch-blue);
  outline: none;
  box-shadow: 0 0 0 3px rgba(38, 128, 235, 0.2);
}

.schedule-form-error {
  color: var(--sch-red);
  font-size: 0.9em;
  margin-top: 8px;
}

.schedule-form-actions {
  display: flex;
  justify-content: flex-end;
  gap: 15px;
  margin-top: 30px;
}

.schedule-close-btn {
  background: var(--sch-gray);
  color: var(--sch-text-light);
  border: none;
  border-radius: 6px;
  padding: 10px 24px;
  cursor: pointer;
  font-size: 1em;
  display: flex;
  align-items: center;
  transition: all 0.2s ease;
}

.schedule-close-btn:hover {
  background: var(--sch-gray-dark);
  color: var(--sch-text);
  transform: translateY(-2px);
}

.schedule-close-btn i {
  margin-right: 8px;
}

.schedule-save-btn {
  background: linear-gradient(135deg, var(--sch-blue), var(--sch-blue-dark));
  color: #fff;
  border: none;
  border-radius: 6px;
  padding: 10px 24px;
  cursor: pointer;
  font-size: 1em;
  display: flex;
  align-items: center;
  transition: all 0.2s ease;
}

.schedule-save-btn:hover {
  opacity: 0.9;
  transform: translateY(-2px);
}

.schedule-save-btn i {
  margin-right: 8px;
}

.schedule-floating-btn {
  position: fixed;
  bottom: 30px;
  right: 30px;
  width: 60px;
  height: 60px;
  border-radius: 50%;
  background: linear-gradient(135deg, var(--sch-blue), var(--sch-blue-dark));
  color: #fff;
  display: flex;
  justify-content: center;
  align-items: center;
  cursor: pointer;
  box-shadow: 0 6px 20px rgba(38, 128, 235, 0.4);
  z-index: 999;
  transition: all 0.3s ease;
  font-size: 1.5rem;
}

.schedule-floating-btn:hover {
  transform: scale(1.1);
  box-shadow: 0 8px 25px rgba(38, 128, 235, 0.5);
}

@media (max-width: 768px) {
  .schedule-container {
    padding: 15px;
  }

  .schedule-header h1 {
    font-size: 1.8rem;
  }

  .schedule-stats {
    grid-template-columns: repeat(2, 1fr);
  }

  .schedule-btn-group {
    flex-direction: column;
  }

  .schedule-export-btn {
    margin-left: 0;
    margin-top: 10px;
  }

  .schedule-item {
    flex-direction: column;
    align-items: flex-start;
  }

  .schedule-item-time,
  .schedule-item-content {
    max-width: 100%;
    margin-bottom: 10px;
  }

  .schedule-item-actions {
    margin-top: 10px;
  }

  .schedule-timeline {
    padding-left: 50px;
  }
}
</style>