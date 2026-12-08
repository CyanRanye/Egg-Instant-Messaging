<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>日志查询</h2>
        <span class="adm-page-hint">服务器按 8 小时窗口落盘：0-8 / 8-16 / 16-24 各一个文件</span>
      </div>

      <!-- 模块选择 -->
      <div class="log-modules">
        <div
          v-for="m in modules"
          :key="m.code"
          class="log-module"
          :class="{ active: m.code === moduleCode }"
          @click="selectModule(m)"
        >
          <div class="log-module-icon"><i :class="iconOf(m.code)"></i></div>
          <div class="log-module-body">
            <div class="log-module-name">{{ m.label }}</div>
            <div class="log-module-code adm-mono">{{ m.code }}</div>
            <div class="log-module-tags">
              <span class="adm-tag" :class="m.fileEnabled ? 'adm-tag-ok' : 'adm-tag-gray'">
                {{ m.fileEnabled ? '文件日志已开启' : '文件日志未开启' }}
              </span>
              <span
                v-if="m.switchSource === 'local'"
                class="adm-tag adm-tag-warn"
                title="Nacos 未读到该模块配置，按本地默认值判断"
              >本地兜底</span>
            </div>
            <div class="log-module-sub">{{ moduleSummary(m) }}</div>
          </div>
        </div>

        <div v-if="!modules.length" class="log-module log-module-skeleton">
          <div class="adm-loading"><span class="adm-spinner"></span><span>正在读取模块状态…</span></div>
        </div>
      </div>

      <!-- 日期 + 窗口 + 工具 -->
      <div class="adm-toolbar">
        <div class="adm-toolbar-left">
          <input
            type="date"
            class="adm-input log-date"
            v-model="date"
            :max="today"
            @change="onDateChange"
          />
          <button class="adm-btn adm-btn-sm" @click="jumpToday">今天</button>
          <div class="adm-seg log-seg">
            <button
              v-for="w in windowSlots"
              :key="w.window"
              :class="{ active: w.window === windowNo, missing: !w.exists }"
              :title="w.exists ? `${w.range} 共 ${formatBytes(w.size)}` : '该窗口没有日志文件'"
              @click="selectWindow(w.window)"
            >
              窗口 {{ w.window }}
              <span class="log-seg-range">{{ w.range }}</span>
            </button>
          </div>
        </div>

        <div class="adm-toolbar-right">
          <div class="adm-search log-search">
            <i class="fas fa-magnifying-glass"></i>
            <input class="adm-input" v-model="keyword" placeholder="过滤当前日志，如 ERROR、用户名" />
          </div>
          <select class="adm-select log-limit" v-model.number="limit" @change="reload">
            <option :value="500">500 行</option>
            <option :value="2000">2000 行</option>
            <option :value="5000">5000 行</option>
          </select>
          <button class="adm-btn" :disabled="loading" @click="reload">
            <i class="fas fa-rotate-right"></i> 刷新
          </button>
          <button class="adm-btn" :class="{ 'adm-btn-primary': follow }" @click="toggleFollow">
            <i class="fas fa-arrows-rotate"></i> {{ follow ? '追尾中' : '追尾' }}
          </button>
        </div>
      </div>

      <!-- 日志内容 -->
      <div class="adm-card log-card">
        <div class="adm-card-head">
          <h3 class="adm-card-title">
            <i class="fas fa-file-lines"></i>
            <span class="adm-mono">{{ content?.file || '未选择日志' }}</span>
          </h3>
          <span class="adm-card-sub" v-if="content?.exists">
            {{ formatBytes(content.fileSize) }} ·
            <template v-if="keyword.trim()">匹配 {{ rows.length }} / 共 {{ lines.length }} 行</template>
            <template v-else>{{ lines.length }} 行</template>
            <span v-if="lastUpdated"> · {{ lastUpdated }} 更新</span>
          </span>
        </div>

        <div v-if="loading && !lines.length" class="adm-loading log-loading">
          <span class="adm-spinner"></span>
          <span>正在读取日志…</span>
        </div>

        <div v-else-if="emptyMessage" class="log-empty">
          <i class="fas fa-inbox"></i>
          <p class="log-empty-title">{{ emptyMessage }}</p>
          <p class="log-empty-hint">{{ emptyHint }}</p>
        </div>

        <template v-else>
          <div class="log-more" v-if="content?.hasMoreBefore">
            <button class="adm-btn adm-btn-sm" :disabled="loading" @click="loadEarlier">
              加载更早的日志
            </button>
          </div>

          <div class="log-viewer" ref="viewerRef" @scroll="onScroll">
            <div
              v-for="row in rows"
              :key="row.no"
              class="log-line"
              :class="row.level ? 'lv-' + row.level : ''"
            >
              <span class="log-no">{{ row.no }}</span>
              <span class="log-text">
                <template v-for="(seg, i) in row.segs" :key="i">
                  <mark v-if="seg.hit" class="log-hit">{{ seg.text }}</mark>
                  <template v-else>{{ seg.text }}</template>
                </template>
              </span>
            </div>

            <div v-if="!rows.length" class="log-empty log-empty-inline">
              <p class="log-empty-title">没有匹配的行</p>
              <p class="log-empty-hint">换个关键字，或清空过滤条件</p>
            </div>
          </div>

          <div class="log-foot">
            <span v-if="content?.lineTrimmed">部分超长行已截断显示</span>
            <span v-if="follow" class="log-follow-flag">追尾中，每 2.5 秒拉取新增</span>
          </div>
        </template>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
import {
  getLogModules,
  getLogWindows,
  getLogContent
} from '@/api/admin/management/AdminServerLog.js'

const MODULE_ICONS = {
  'im-business': 'fas fa-cubes',
  'im-auth': 'fas fa-shield-halved',
  'im-gateway': 'fas fa-network-wired'
}

const FOLLOW_INTERVAL = 2500

const modules = ref([])
const moduleCode = ref('')
const date = ref(todayString())
const windowSlots = ref([])
const windowNo = ref(1)
const content = ref(null)
const lines = ref([])
const loading = ref(false)
const errorMessage = ref('')
const keyword = ref('')
const limit = ref(2000)
const follow = ref(false)
const lastUpdated = ref('')
const viewerRef = ref(null)
const atBottom = ref(true)

let followTimer = null
let requestToken = 0

const today = todayString()

const currentModule = computed(() => modules.value.find(m => m.code === moduleCode.value) || null)

const rows = computed(() => {
  const kw = keyword.value.trim().toLowerCase()
  const source = kw ? lines.value.filter(line => line.toLowerCase().includes(kw)) : lines.value
  return source.map((text, index) => ({
    no: index + 1,
    level: levelOf(text),
    segs: segments(text, kw)
  }))
})

const emptyMessage = computed(() => {
  if (errorMessage.value) return errorMessage.value
  if (!content.value) return '请选择模块与日期'
  if (!content.value.exists) return content.value.message || '没有当天日志内容'
  return ''
})

const emptyHint = computed(() => {
  const m = currentModule.value
  if (errorMessage.value) return '稍后重试，或检查服务端是否已启动文件日志'
  if (!content.value || content.value.exists) return ''
  if (m && m.rootState === 'missing') return '服务器上找不到该模块的日志目录，请确认 im.log.root 与 im-logs 卷挂载是否正确'
  if (m && m.rootState === 'denied') return '日志目录存在但当前进程没有读取权限'
  if (m && !m.fileEnabled) return '该模块的 im.log.file-enabled 为 false，文件日志关闭时不会产生新文件'
  return '这个窗口在当前日期没有写入内容，换一个窗口或日期看看'
})

function todayString() {
  const now = new Date()
  const pad = v => String(v).padStart(2, '0')
  return `${now.getFullYear()}-${pad(now.getMonth() + 1)}-${pad(now.getDate())}`
}

function iconOf(code) {
  return MODULE_ICONS[code] || 'fas fa-file-lines'
}

function moduleSummary(m) {
  if (!m.fileEnabled) return '未开启文件日志，只能看到历史已落盘的文件'
  if (m.rootState === 'missing') return '日志目录不存在'
  if (!m.todayWindows.length) return '今天还没有写入任何窗口'
  return `今天已写 ${m.todayWindows.length} 个窗口：${m.todayWindows.join('、')}`
}

function formatBytes(bytes) {
  if (!bytes && bytes !== 0) return '—'
  const units = ['B', 'KB', 'MB', 'GB']
  let value = Number(bytes)
  let index = 0
  while (value >= 1024 && index < units.length - 1) {
    value /= 1024
    index++
  }
  return `${value >= 100 || index === 0 ? Math.round(value) : value.toFixed(1)} ${units[index]}`
}

/** 行首的日志级别：文件日志格式为「时间 [线程] 级别 logger - 内容」 */
function levelOf(text) {
  const match = /\b(ERROR|WARN|INFO|DEBUG|TRACE)\b/.exec(text)
  return match ? match[1] : ''
}

/** 关键字高亮切片：不用 v-html，避免日志内容里的标签被执行 */
function segments(text, lowerKeyword) {
  if (!lowerKeyword) return [{ text, hit: false }]
  const lower = text.toLowerCase()
  const result = []
  let cursor = 0
  let hit = lower.indexOf(lowerKeyword, cursor)
  while (hit !== -1) {
    if (hit > cursor) result.push({ text: text.slice(cursor, hit), hit: false })
    result.push({ text: text.slice(hit, hit + lowerKeyword.length), hit: true })
    cursor = hit + lowerKeyword.length
    hit = lower.indexOf(lowerKeyword, cursor)
  }
  if (cursor < text.length) result.push({ text: text.slice(cursor), hit: false })
  return result.length ? result : [{ text, hit: false }]
}

function currentHourWindow() {
  return Math.floor(new Date().getHours() / 8) + 1
}

async function loadModules() {
  try {
    modules.value = await getLogModules()
  } catch (e) {
    errorMessage.value = e.message || '读取模块状态失败'
    modules.value = []
  }
}

async function loadWindows() {
  if (!moduleCode.value) return
  try {
    windowSlots.value = await getLogWindows(moduleCode.value, date.value)
  } catch (e) {
    windowSlots.value = []
    errorMessage.value = e.message || '读取窗口状态失败'
  }
}

/** 默认落在「有日志的窗口」：今天优先当前时段，否则取最后一个已存在的窗口 */
function pickDefaultWindow() {
  const existing = windowSlots.value.filter(w => w.exists).map(w => w.window)
  if (!existing.length) return 1
  if (date.value === today) {
    const now = currentHourWindow()
    if (existing.includes(now)) return now
  }
  return existing[existing.length - 1]
}

async function selectModule(m) {
  stopFollow()
  moduleCode.value = m.code
  errorMessage.value = ''
  content.value = null
  lines.value = []
  await loadWindows()
  windowNo.value = pickDefaultWindow()
  await loadContent('tail', 0)
}

async function selectWindow(value) {
  stopFollow()
  windowNo.value = value
  await loadContent('tail', 0)
}

async function onDateChange() {
  stopFollow()
  if (!date.value) {
    date.value = today
  }
  errorMessage.value = ''
  content.value = null
  lines.value = []
  await loadWindows()
  windowNo.value = pickDefaultWindow()
  await loadContent('tail', 0)
}

async function jumpToday() {
  if (date.value === today) {
    await reload()
    return
  }
  date.value = today
  await onDateChange()
}

async function loadContent(mode, offset) {
  if (!moduleCode.value || !date.value) return
  const token = ++requestToken
  loading.value = true
  errorMessage.value = ''
  try {
    const res = await getLogContent({
      module: moduleCode.value,
      date: date.value,
      window: windowNo.value,
      mode,
      offset,
      limit: limit.value
    })
    if (token !== requestToken) return
    content.value = res
    lines.value = res.exists ? res.lines || [] : []
    lastUpdated.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
    if (mode === 'tail') scrollToBottom()
  } catch (e) {
    if (token !== requestToken) return
    errorMessage.value = e.message || '读取日志失败'
    content.value = null
    lines.value = []
  } finally {
    if (token === requestToken) loading.value = false
  }
}

async function reload() {
  await loadWindows()
  if (!windowSlots.value.some(w => w.window === windowNo.value && w.exists)) {
    windowNo.value = pickDefaultWindow()
  }
  await loadContent('tail', 0)
}

async function loadEarlier() {
  if (!content.value?.exists || loading.value) return
  const viewer = viewerRef.value
  const beforeHeight = viewer ? viewer.scrollHeight : 0
  loading.value = true
  try {
    const res = await getLogContent({
      module: moduleCode.value,
      date: date.value,
      window: windowNo.value,
      mode: 'before',
      offset: content.value.startOffset,
      limit: limit.value
    })
    if (!res.exists) return
    lines.value = [...(res.lines || []), ...lines.value]
    content.value = { ...content.value, startOffset: res.startOffset, hasMoreBefore: res.hasMoreBefore }
    nextTick(() => {
      const el = viewerRef.value
      if (el && beforeHeight) {
        el.scrollTop = el.scrollHeight - beforeHeight
      }
    })
  } catch (e) {
    errorMessage.value = e.message || '加载更早日志失败'
  } finally {
    loading.value = false
  }
}

function toggleFollow() {
  if (follow.value) {
    stopFollow()
    return
  }
  follow.value = true
  tickFollow()
  followTimer = setInterval(tickFollow, FOLLOW_INTERVAL)
}

function stopFollow() {
  follow.value = false
  if (followTimer) {
    clearInterval(followTimer)
    followTimer = null
  }
}

async function tickFollow() {
  const current = content.value
  if (!current?.exists || loading.value) return
  try {
    const res = await getLogContent({
      module: moduleCode.value,
      date: date.value,
      window: windowNo.value,
      mode: 'since',
      offset: current.endOffset,
      limit: 500
    })
    if (!res.exists) return
    if (res.hasMoreBefore) {
      // 文件被重建（长度比游标还短），游标失效，整页重来
      await loadContent('tail', 0)
      return
    }
    content.value = { ...current, endOffset: res.endOffset, hasMoreAfter: res.hasMoreAfter, fileSize: res.fileSize }
    if ((res.lines || []).length) {
      lines.value = [...lines.value, ...res.lines]
      const max = Math.max(limit.value * 3, 6000)
      if (lines.value.length > max) {
        lines.value = lines.value.slice(lines.value.length - max)
      }
      lastUpdated.value = new Date().toLocaleTimeString('zh-CN', { hour12: false })
      if (atBottom.value) scrollToBottom()
    }
  } catch (e) {
    stopFollow()
    errorMessage.value = e.message || '追尾失败，已停止'
  }
}

function scrollToBottom() {
  nextTick(() => {
    const el = viewerRef.value
    if (el) el.scrollTop = el.scrollHeight
    atBottom.value = true
  })
}

function onScroll() {
  const el = viewerRef.value
  if (!el) return
  atBottom.value = el.scrollHeight - el.scrollTop - el.clientHeight < 60
}

onMounted(async () => {
  await loadModules()
  if (modules.value.length) {
    await selectModule(modules.value[0])
  }
})

onUnmounted(() => {
  stopFollow()
})
</script>

<style scoped>
.log-modules {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(240px, 1fr));
  gap: 14px;
  margin-bottom: 16px;
}

.log-module {
  display: flex;
  gap: 14px;
  padding: 16px 18px;
  background: #fff;
  border: 1px solid var(--adm-line);
  border-radius: var(--adm-radius);
  box-shadow: var(--adm-shadow);
  cursor: pointer;
  transition: border-color 0.2s ease, box-shadow 0.2s ease, transform 0.2s ease;
}

.log-module:hover {
  transform: translateY(-2px);
  box-shadow: var(--adm-shadow-lg);
}

.log-module.active {
  border-color: var(--adm-accent);
  box-shadow: 0 0 0 3px rgba(47, 107, 255, 0.1);
}

.log-module-skeleton {
  cursor: default;
  justify-content: center;
}

.log-module-icon {
  flex: 0 0 40px;
  width: 40px;
  height: 40px;
  border-radius: 11px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--adm-accent-soft);
  color: var(--adm-accent);
  font-size: 16px;
}

.log-module.active .log-module-icon {
  background: var(--adm-accent);
  color: #fff;
}

.log-module-body {
  min-width: 0;
  flex: 1;
}

.log-module-name {
  font-size: 14px;
  font-weight: 600;
  color: var(--adm-text);
}

.log-module-code {
  margin-top: 2px;
  color: var(--adm-text-3);
  font-size: 11.5px;
}

.log-module-tags {
  display: flex;
  gap: 6px;
  margin-top: 8px;
  flex-wrap: wrap;
}

.log-module-sub {
  margin-top: 8px;
  font-size: 12px;
  color: var(--adm-text-2);
  line-height: 1.5;
}

.log-date {
  width: 156px;
}

.log-seg {
  flex-wrap: wrap;
}

.log-seg-range {
  margin-left: 4px;
  font-size: 11px;
  opacity: 0.7;
}

.adm-seg button.missing {
  color: var(--adm-text-3);
  text-decoration: line-through;
  text-decoration-color: rgba(154, 161, 175, 0.6);
}

.log-search {
  max-width: 260px;
  flex: 0 1 260px;
}

.log-search input {
  height: 36px;
}

.log-limit {
  width: 108px;
}

.log-card {
  display: flex;
  flex-direction: column;
}

.log-loading {
  padding: 40px 0;
}

.log-empty {
  text-align: center;
  padding: 44px 16px;
  color: var(--adm-text-3);
}

.log-empty i {
  font-size: 26px;
  color: var(--adm-line);
  margin-bottom: 12px;
  display: block;
}

.log-empty-title {
  margin: 0;
  font-size: 13.5px;
  color: var(--adm-text-2);
}

.log-empty-hint {
  margin: 6px 0 0;
  font-size: 12px;
  color: var(--adm-text-3);
  line-height: 1.6;
}

.log-empty-inline {
  padding: 30px 16px;
}

.log-more {
  padding: 0 0 10px;
  text-align: center;
}

.log-viewer {
  height: 540px;
  overflow: auto;
  background: #0f172a;
  border-radius: 10px;
  padding: 10px 0;
  font-family: 'SFMono-Regular', Consolas, 'Courier New', monospace;
  font-size: 12.5px;
  line-height: 1.62;
  color: #cbd5e1;
}

.log-viewer::-webkit-scrollbar {
  width: 10px;
  height: 10px;
}

.log-viewer::-webkit-scrollbar-thumb {
  background: #334155;
  border-radius: 6px;
}

.log-viewer::-webkit-scrollbar-track {
  background: transparent;
}

.log-line {
  display: flex;
  gap: 14px;
  padding: 0 14px;
}

.log-line:hover {
  background: rgba(255, 255, 255, 0.04);
}

.log-no {
  flex: 0 0 46px;
  text-align: right;
  color: #475569;
  user-select: none;
}

.log-text {
  flex: 1;
  min-width: 0;
  white-space: pre-wrap;
  word-break: break-word;
}

.log-line.lv-ERROR .log-text {
  color: #f87171;
}

.log-line.lv-WARN .log-text {
  color: #fbbf24;
}

.log-line.lv-DEBUG .log-text,
.log-line.lv-TRACE .log-text {
  color: #7c8798;
}

.log-hit {
  background: #fde68a;
  color: #111827;
  border-radius: 2px;
  padding: 0 1px;
}

.log-foot {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  margin-top: 10px;
  font-size: 12px;
  color: var(--adm-text-3);
  min-height: 16px;
}

.log-follow-flag {
  color: var(--adm-accent);
}
</style>
