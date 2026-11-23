<template>
  <div class="ann">
    <div class="ann-toolbar">
      <div class="ann-search">
        <i class="fas fa-search"></i>
        <input
          v-model="keywordInput"
          type="text"
          placeholder="搜索公告名称、标签或内容"
          @input="onSearchInput"
        >
        <button v-if="keywordInput" class="ann-search-clear" @click="clearSearch">
          <i class="fas fa-times"></i>
        </button>
      </div>
      <span class="ann-total">共 {{ total }} 条公告</span>
    </div>

    <div class="ann-list">
      <div v-if="loading && list.length === 0" class="ann-state">
        <span class="ann-spinner"></span>
        <p>正在加载公告…</p>
      </div>

      <div v-else-if="list.length === 0" class="ann-state">
        <div class="ann-empty-icon"><i class="fas fa-bullhorn"></i></div>
        <p>{{ keyword ? '没有找到相关公告' : '暂无平台公告' }}</p>
      </div>

      <article v-for="item in list" :key="item.id" class="ann-card">
        <header class="ann-card-head">
          <span class="ann-tag">{{ item.tag }}</span>
          <h3 class="ann-title">{{ item.title }}</h3>
          <time class="ann-time">{{ formatTime(item.publishTime) }}</time>
        </header>
        <p class="ann-content" :class="{ clamp: !expanded.has(item.id) && isLong(item.content) }">
          {{ item.content }}
        </p>
        <footer class="ann-card-foot">
          <span class="ann-publisher"><i class="fas fa-user-tie"></i> 发布人：{{ item.publisher }}</span>
          <button v-if="isLong(item.content)" class="ann-toggle" @click="toggleExpand(item.id)">
            {{ expanded.has(item.id) ? '收起' : '展开全文' }}
            <i class="fas" :class="expanded.has(item.id) ? 'fa-chevron-up' : 'fa-chevron-down'"></i>
          </button>
        </footer>
      </article>
    </div>

    <div v-if="totalPages > 1" class="ann-pager">
      <button class="ann-page-btn" :disabled="page <= 1 || loading" @click="load(page - 1)">上一页</button>
      <button
        v-for="n in visiblePages"
        :key="n"
        class="ann-page-btn"
        :class="{ active: n === page }"
        :disabled="loading"
        @click="load(n)"
      >{{ n }}</button>
      <button class="ann-page-btn" :disabled="page >= totalPages || loading" @click="load(page + 1)">下一页</button>
      <span class="ann-pager-info">第 {{ page }} / {{ totalPages }} 页</span>
    </div>
  </div>
</template>

<script setup>
import { computed, onUnmounted, reactive, ref } from 'vue'
import { api } from '@/js/common/api-client.js'

const PAGE_SIZE = 8

const list = ref([])
const keyword = ref('')
const keywordInput = ref('')
const page = ref(1)
const total = ref(0)
const totalPages = ref(0)
const loading = ref(false)
const expanded = reactive(new Set())
let searchTimer = null
let fetchToken = 0

const visiblePages = computed(() => {
  const pages = []
  const max = totalPages.value
  if (max <= 7) {
    for (let i = 1; i <= max; i++) pages.push(i)
    return pages
  }
  let start = Math.max(1, page.value - 3)
  let end = Math.min(max, start + 6)
  start = Math.max(1, end - 6)
  for (let i = start; i <= end; i++) pages.push(i)
  return pages
})

function isLong(text) {
  return !!text && (text.length > 160 || text.split('\n').length > 5)
}

function toggleExpand(id) {
  if (expanded.has(id)) expanded.delete(id)
  else expanded.add(id)
}

function formatTime(value) {
  if (!value) return ''
  const time = new Date(value)
  if (Number.isNaN(time.getTime())) return value
  return time.toLocaleString('zh-CN', { hour12: false })
}

async function load(targetPage = 1) {
  const token = ++fetchToken
  loading.value = true
  try {
    const res = await api.post('/announcements/page', {
      page: targetPage,
      size: PAGE_SIZE,
      keyword: keyword.value.trim() || null
    })
    if (token !== fetchToken) return
    if (res.ok) {
      const data = await res.json()
      list.value = (data && data.records) || []
      total.value = (data && data.total) || 0
      totalPages.value = (data && data.totalPages) || 0
      page.value = data ? data.page : targetPage
      expanded.clear()
    } else {
      list.value = []
      total.value = 0
      totalPages.value = 0
      page.value = 1
    }
  } catch (error) {
    console.error('[公告] 加载失败:', error)
    if (token === fetchToken) {
      list.value = []
      total.value = 0
      totalPages.value = 0
    }
  } finally {
    if (token === fetchToken) loading.value = false
  }
}

function onSearchInput() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    keyword.value = keywordInput.value
    load(1)
  }, 320)
}

function clearSearch() {
  keywordInput.value = ''
  keyword.value = ''
  load(1)
}

load(1)

onUnmounted(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<style scoped>
.ann {
  --a-accent: #2f6bff;
  --a-text: #1f2430;
  --a-text-2: #5b6270;
  --a-text-3: #9aa1af;
  --a-line: #eceef3;
  height: 100%;
  overflow-y: auto;
  padding: 18px 22px 30px;
  background: #f7f8fa;
}

.ann-toolbar {
  max-width: 720px;
  margin: 0 auto 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.ann-search {
  flex: 1;
  max-width: 320px;
  height: 34px;
  padding: 0 10px;
  display: flex;
  align-items: center;
  gap: 7px;
  background: #fff;
  border: 1px solid var(--a-line);
  border-radius: 10px;
  transition: border-color 0.2s ease;
}

.ann-search:focus-within {
  border-color: #cddcff;
}

.ann-search i {
  font-size: 12px;
  color: var(--a-text-3);
}

.ann-search input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  background: transparent;
  font-size: 13px;
  color: var(--a-text);
  font-family: inherit;
}

.ann-search-clear {
  border: none;
  background: transparent;
  color: var(--a-text-3);
  cursor: pointer;
  font-size: 11px;
  padding: 2px 3px;
}

.ann-total {
  font-size: 12px;
  color: var(--a-text-3);
}

.ann-list {
  max-width: 720px;
  margin: 0 auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ann-state {
  padding: 50px 20px;
  text-align: center;
  color: var(--a-text-3);
  font-size: 13px;
  background: #fff;
  border: 1px solid var(--a-line);
  border-radius: 14px;
}

.ann-empty-icon {
  font-size: 28px;
  color: #c8d6f5;
  margin-bottom: 10px;
}

.ann-state p {
  margin: 8px 0 0;
}

.ann-spinner {
  display: inline-block;
  width: 22px;
  height: 22px;
  border: 2px solid #e3eaff;
  border-top-color: var(--a-accent);
  border-radius: 50%;
  animation: ann-spin 0.8s linear infinite;
}

@keyframes ann-spin {
  to { transform: rotate(360deg); }
}

.ann-card {
  background: #fff;
  border: 1px solid var(--a-line);
  border-radius: 14px;
  padding: 16px 18px 12px;
  transition: border-color 0.2s ease, box-shadow 0.2s ease;
}

.ann-card:hover {
  border-color: #dde6f8;
  box-shadow: 0 8px 24px rgba(31, 45, 76, 0.06);
}

.ann-card-head {
  display: flex;
  align-items: center;
  gap: 9px;
  flex-wrap: wrap;
}

.ann-tag {
  padding: 2px 8px;
  border-radius: 6px;
  background: var(--a-accent);
  color: #fff;
  font-size: 11px;
  font-weight: 600;
}

.ann-title {
  flex: 1;
  min-width: 0;
  margin: 0;
  font-size: 15px;
  font-weight: 650;
  color: var(--a-text);
}

.ann-time {
  font-size: 11.5px;
  color: var(--a-text-3);
  white-space: nowrap;
}

.ann-content {
  margin: 11px 0 10px;
  font-size: 13.5px;
  line-height: 1.75;
  color: var(--a-text-2);
  white-space: pre-wrap;
  word-break: break-word;
}

.ann-content.clamp {
  display: -webkit-box;
  -webkit-line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.ann-card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding-top: 9px;
  border-top: 1px solid #f4f5f8;
}

.ann-publisher {
  font-size: 11.5px;
  color: var(--a-text-3);
}

.ann-publisher i {
  margin-right: 4px;
}

.ann-toggle {
  border: none;
  background: transparent;
  color: var(--a-accent);
  font-size: 12px;
  cursor: pointer;
  padding: 0;
}

.ann-toggle i {
  margin-left: 3px;
}

.ann-pager {
  max-width: 720px;
  margin: 16px auto 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex-wrap: wrap;
}

.ann-page-btn {
  min-width: 32px;
  height: 30px;
  padding: 0 9px;
  border: 1px solid var(--a-line);
  border-radius: 8px;
  background: #fff;
  color: var(--a-text-2);
  font-size: 12px;
  font-family: inherit;
  cursor: pointer;
}

.ann-page-btn:hover:not(:disabled):not(.active) {
  border-color: #cddcff;
  color: var(--a-accent);
}

.ann-page-btn.active {
  background: var(--a-accent);
  border-color: var(--a-accent);
  color: #fff;
}

.ann-page-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.ann-pager-info {
  margin-left: 6px;
  font-size: 12px;
  color: var(--a-text-3);
}
</style>
