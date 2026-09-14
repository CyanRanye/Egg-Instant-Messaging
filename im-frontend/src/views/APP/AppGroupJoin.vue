<template>
  <div class="ap-gjoin">
    <!-- 顶部栏 -->
    <header class="ap-gjoin-head">
      <button class="ap-back" @click="$emit('close')" aria-label="返回">
        <i class="fas fa-arrow-left"></i>
      </button>
      <span class="ap-gjoin-title">群聊管理</span>
    </header>

    <!-- Tab 切换 -->
    <div class="ap-gjoin-tabs">
      <button
        class="ap-gjoin-tab"
        :class="{ 'is-active': mode === 'join' }"
        @click="switchMode('join')"
      >
        <i class="fas fa-sign-in-alt"></i> 加入群聊
      </button>
      <button
        class="ap-gjoin-tab"
        :class="{ 'is-active': mode === 'create' }"
        @click="switchMode('create')"
      >
        <i class="fas fa-plus-circle"></i> 创建群聊
      </button>
    </div>

    <!-- 加入群聊 -->
    <div v-show="mode === 'join'" class="ap-gjoin-body">
      <div class="ap-gjoin-search">
        <div class="ap-gjoin-search-wrap">
          <i class="fas fa-search"></i>
          <input
            v-model="keyword"
            type="text"
            placeholder="输入群聊名称搜索想加入的群聊..."
            @input="onKeywordInput"
            @keydown.enter="doSearch()"
          />
          <button v-if="keyword" class="ap-gjoin-clear" @click="clearKeyword">
            <i class="fas fa-times-circle"></i>
          </button>
        </div>
        <button class="ap-gjoin-search-btn" :disabled="searching || !keyword.trim()" @click="doSearch()">
          <i v-if="searching" class="fas fa-spinner fa-spin"></i>
          <span v-else>搜索</span>
        </button>
      </div>

      <div v-if="!hasSearched" class="ap-gjoin-hint">
        <i class="fas fa-users"></i>
        <h3>搜索并加入群聊</h3>
        <p>输入群聊名称，搜索您想要加入的群聊</p>
      </div>
      <div v-else-if="searching" class="ap-gjoin-hint">
        <i class="fas fa-spinner fa-spin"></i>
        <p>搜索中...</p>
      </div>
      <div v-else-if="!results.length" class="ap-gjoin-hint">
        <i class="fas fa-search-minus"></i>
        <p>未找到匹配的群聊</p>
      </div>
      <div v-else>
        <div class="ap-gjoin-item-head">
          <span>共找到 <strong>{{ total }}</strong> 个群聊</span>
        </div>
        <ul class="ap-gjoin-list">
          <li v-for="g in results" :key="g.id" class="ap-gjoin-item">
            <div class="ap-gjoin-avatar" :style="getGroupAvatarStyle(g.name)">
              {{ getGroupAvatarLetter(g.name) }}
            </div>
            <div class="ap-gjoin-meta">
              <span class="ap-gjoin-name">
                {{ g.name }}
                <span v-if="g.isFull" class="ap-gjoin-full">已满</span>
              </span>
              <span class="ap-gjoin-sub">
                <i class="fas fa-users"></i> {{ g.totalMembers }}人 · 群主: {{ g.owner }}
              </span>
            </div>
            <div class="ap-gjoin-action">
              <span v-if="isJoined(g)" class="ap-gjoin-tag ap-is-member">
                <i class="fas fa-check"></i> 已加入
              </span>
              <span v-else-if="isPending(g.id)" class="ap-gjoin-tag ap-pending">已申请</span>
              <button
                v-else-if="g.isFull"
                class="ap-gjoin-btn ap-gjoin-btn-full"
                disabled
              >
                <i class="fas fa-ban"></i> 已满
              </button>
              <button v-else class="ap-gjoin-btn" @click="requestJoin(g.id, g)">
                <i class="fas fa-user-plus"></i> 申请加入
              </button>
            </div>
          </li>
        </ul>
        <div v-if="totalPages > 1" class="ap-gjoin-page">
          <button :disabled="page <= 1 || searching" @click="doSearch(page - 1)">
            <i class="fas fa-chevron-left"></i> 上一页
          </button>
          <span>{{ page }} / {{ totalPages }}</span>
          <button :disabled="page >= totalPages || searching" @click="doSearch(page + 1)">
            下一页 <i class="fas fa-chevron-right"></i>
          </button>
        </div>
      </div>
    </div>

    <!-- 创建群聊 -->
    <div v-show="mode === 'create'" class="ap-gjoin-body">
      <div class="ap-gjoin-form">
        <div class="ap-gjoin-form-group">
          <label><i class="fas fa-signature"></i> 群聊名称</label>
          <input v-model="createName" type="text" placeholder="请输入群聊名称" />
        </div>
        <div class="ap-gjoin-form-group">
          <label><i class="fas fa-align-left"></i> 群聊描述（可选）</label>
          <textarea v-model="createDesc" rows="3" placeholder="介绍一下这个群聊..."></textarea>
        </div>
        <div class="ap-gjoin-form-group ap-gjoin-form-limit">
          <label>命名规范：仅字母、数字、_、-</label>
        </div>
        <button class="ap-gjoin-create-btn" :disabled="creating" @click="createGroup">
          <i v-if="creating" class="fas fa-spinner fa-spin"></i>
          <i v-else class="fas fa-plus-circle"></i> 创建群聊
        </button>
      </div>
    </div>

    <!-- 提示条 -->
    <transition name="ap-toast">
      <div v-if="toast.visible" class="ap-gjoin-toast" :class="`ap-toast-${toast.type}`">
        <i :class="toast.type === 'error' ? 'fas fa-times-circle' : 'fas fa-check-circle'"></i>
        <span>{{ toast.text }}</span>
      </div>
    </transition>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'

const PAGE_SIZE = 20
const emit = defineEmits(['close', 'refresh'])

const mode = ref('join')
const keyword = ref('')
const hasSearched = ref(false)
const searching = ref(false)
const results = ref([])
const page = ref(1)
const totalPages = ref(1)
const total = ref(0)
const pendingGroups = ref({}) // groupId -> true
const joinedIds = ref({}) // 我已是成员的群 id -> true
const joinedNames = ref({}) // 我已是成员的群 name -> true

const createName = ref('')
const createDesc = ref('')
const creating = ref(false)

const GROUP_COLORS = ['#667eea', '#f59e0b', '#ec4899', '#10b981', '#3b82f6', '#8b5cf6', '#ef4444', '#14b8a6']

function hashString(str) {
  let hash = 0
  for (let i = 0; i < str.length; i++) {
    hash = (hash << 5) - hash + str.charCodeAt(i)
    hash |= 0
  }
  return Math.abs(hash)
}

function getGroupAvatarStyle(name) {
  const color = GROUP_COLORS[hashString(name || '') % GROUP_COLORS.length]
  return {
    background: `linear-gradient(135deg, ${color}, ${color}cc)`,
  }
}

function getGroupAvatarLetter(name) {
  return (name || '群').charAt(0).toUpperCase()
}

function isPending(groupId) {
  return pendingGroups.value[groupId] === true
}

/** 已加入群保护：命中我已是成员的群（id 或 name）时标记并禁用申请 */
function isJoined(group) {
  if (joinedIds.value[group.id]) return true
  if (joinedNames.value[group.name]) return true
  return false
}

async function loadMyJoinedGroups() {
  try {
    const response = await api.get('/groups/my-groups')
    if (!response.ok) throw new Error('获取我的群聊失败')
    const data = await response.json() || []
    const ids = {}
    const names = {}
    data.forEach((g) => {
      if (g.id != null) ids[g.id] = true
      if (g.name) names[g.name] = true
    })
    joinedIds.value = ids
    joinedNames.value = names
  } catch (error) {
    console.error('获取我的群聊失败:', error)
  }
}

function switchMode(m) {
  mode.value = m
}

let searchTimer = null
function onKeywordInput() {
  if (!keyword.value.trim()) {
    hasSearched.value = false
    results.value = []
    return
  }
  clearTimeout(searchTimer)
  searchTimer = setTimeout(() => doSearch(), 500)
}

function clearKeyword() {
  keyword.value = ''
  hasSearched.value = false
  results.value = []
}

function doSearch(p = 1) {
  const query = keyword.value.trim()
  if (!query) return
  searching.value = true
  hasSearched.value = true
  if (p === 1) results.value = []
  return api.get(
    `/groups/search?query=${encodeURIComponent(query)}&page=${p}&size=${PAGE_SIZE}`,
  )
    .then(async (response) => {
      if (!response.ok) throw new Error('搜索群聊失败')
      const data = await response.json()
      results.value = data.records || []
      page.value = data.page || 1
      totalPages.value = data.totalPages || 1
      total.value = data.total != null ? data.total : results.value.length
    })
    .catch((error) => {
      console.error('搜索群聊失败:', error)
      showToast(error.message || '搜索群聊失败', 'error')
    })
    .finally(() => { searching.value = false })
}

async function requestJoin(groupId, group) {
  try {
    const response = await api.post('/groups/join-request', { groupId })
    if (!response.ok) throw new Error('您已是该群员')
    pendingGroups.value[groupId] = true
    showToast(`已向「${group.name}」提交加入申请`, 'success')
    emit('refresh')
  } catch (error) {
    showToast(error.message || '申请加入失败', 'error')
    // 后端判定已加入 / 已申请时，刷新本地保护状态
    if (/已.*群?成员|已.*申请/.test(error.message || '')) {
      await loadMyJoinedGroups()
    }
  }
}

function normalizeGroupName(name) {
  return name.replace(/[^\w-]/g, '_').slice(0, 40)
}

async function createGroup() {
  const name = createName.value.trim()
  if (!name) {
    showToast('请输入群聊名称', 'error')
    return
  }
  const normalized = normalizeGroupName(name)
  creating.value = true
  try {
    const response = await api.post('/groups', { name: normalized, description: createDesc.value.trim() })
    if (!response.ok) throw new Error('该群名已存在')
    showToast('群聊创建成功', 'success')
    createName.value = ''
    createDesc.value = ''
    emit('refresh')
  } catch (error) {
    showToast('创建群聊失败: ' + error.message, 'error')
  } finally {
    creating.value = false
  }
}

/* ---- toast ---- */
const toast = ref({ visible: false, text: '', type: 'success' })
let toastTimer = null
function showToast(message, type = 'success') {
  toast.value = { visible: true, text: message, type }
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toast.value.visible = false }, 2500)
}

onMounted(() => { loadMyJoinedGroups() })
</script>

<style scoped>
.ap-gjoin {
  /* 渲染在群聊页内容区内（AppMain 框架），填充内容区而不是整屏覆盖 */
  position: absolute;
  inset: 0;
  z-index: 900;
  display: flex;
  flex-direction: column;
  background: #f0f2f5;
}
.ap-gjoin-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 10px 8px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
}
.ap-back {
  width: 38px;
  height: 38px;
  border: none;
  background: transparent;
  border-radius: 50%;
  color: #3b82f6;
  font-size: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.ap-gjoin-title { font-weight: 700; font-size: 16px; color: #1f2937; }

.ap-gjoin-tabs {
  flex: 0 0 auto;
  display: flex;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
  padding: 0 12px;
  gap: 12px;
}
.ap-gjoin-tab {
  flex: 1;
  border: none;
  background: transparent;
  padding: 13px 0 11px;
  font-size: 14px;
  color: #64748b;
  border-bottom: 2px solid transparent;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}
.ap-gjoin-tab.is-active {
  color: #3b82f6;
  font-weight: 600;
  border-bottom-color: #3b82f6;
}

.ap-gjoin-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px;
}

/* 搜索 */
.ap-gjoin-search {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}
.ap-gjoin-search-wrap {
  flex: 1;
  position: relative;
}
.ap-gjoin-search-wrap > i {
  position: absolute;
  left: 12px;
  top: 50%;
  transform: translateY(-50%);
  color: #9aa3b2;
  font-size: 13px;
  pointer-events: none;
}
.ap-gjoin-search-wrap input {
  width: 100%;
  padding: 10px 32px;
  border: 1px solid #eef2f7;
  outline: none;
  border-radius: 12px;
  background: #fff;
  font-size: 14px;
  color: #1f2937;
}
.ap-gjoin-search-wrap input::placeholder { color: #9aa3b2; }
.ap-gjoin-clear {
  position: absolute;
  right: 8px;
  top: 50%;
  transform: translateY(-50%);
  border: none;
  background: transparent;
  color: #9aa3b2;
  font-size: 14px;
}
.ap-gjoin-search-btn {
  flex: 0 0 auto;
  padding: 0 16px;
  border: none;
  border-radius: 12px;
  background: linear-gradient(135deg, #3b82f6, #60a5fa);
  color: #fff;
  font-size: 14px;
  font-weight: 600;
}
.ap-gjoin-search-btn:disabled { background: #c4d3f0; }

.ap-gjoin-hint {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 48px 20px;
  color: #9aa3b2;
  text-align: center;
}
.ap-gjoin-hint i { font-size: 34px; opacity: 0.5; margin-bottom: 10px; }
.ap-gjoin-hint h3 { margin: 0 0 4px; font-size: 15px; color: #64748b; font-weight: 600; }
.ap-gjoin-hint p { margin: 0; font-size: 13px; }

.ap-gjoin-item-head {
  padding: 2px 2px 10px;
  font-size: 13px;
  color: #64748b;
}
.ap-gjoin-list {
  list-style: none;
  margin: 0;
  padding: 0;
  background: #fff;
  border-radius: 14px;
  overflow: hidden;
}
.ap-gjoin-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border-bottom: 1px solid #f5f7fa;
}
.ap-gjoin-item:last-child { border-bottom: none; }
.ap-gjoin-avatar {
  width: 42px;
  height: 42px;
  border-radius: 12px;
  flex-shrink: 0;
  color: #fff;
  font-weight: 700;
  font-size: 18px;
  display: flex;
  align-items: center;
  justify-content: center;
}
.ap-gjoin-meta { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.ap-gjoin-name {
  font-weight: 600;
  font-size: 15px;
  color: #1f2937;
  display: flex;
  align-items: center;
  gap: 6px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.ap-gjoin-full {
  flex-shrink: 0;
  font-size: 11px;
  color: #f5573e;
  background: #ffe9e4;
  padding: 1px 6px;
  border-radius: 6px;
  font-weight: 400;
}
.ap-gjoin-sub { font-size: 12px; color: #9aa3b2; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.ap-gjoin-action { flex-shrink: 0; }
.ap-gjoin-tag {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 12px;
  border-radius: 10px;
  font-size: 12px;
  background: #f2f5f9;
  color: #9aa3b2;
}
.ap-gjoin-tag.ap-is-member { background: #e6f4ec; color: #0f9d58; }
.ap-gjoin-tag.ap-pending { background: #fff7e6; color: #d97706; }
.ap-gjoin-btn {
  border: none;
  padding: 6px 14px;
  border-radius: 10px;
  background: linear-gradient(135deg, #3b82f6, #60a5fa);
  color: #fff;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 4px;
}
.ap-gjoin-btn.ap-gjoin-btn-full { background: #9aa3b2; }

.ap-gjoin-page {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding: 14px 0 4px;
  font-size: 13px;
  color: #64748b;
}
.ap-gjoin-page button {
  border: 1px solid #dfe6ee;
  background: #fff;
  color: #3b82f6;
  border-radius: 10px;
  padding: 7px 14px;
  font-size: 13px;
}
.ap-gjoin-page button:disabled { color: #c4d3f0; border-color: #eef2f7; }

/* 创建 */
.ap-gjoin-form {
  background: #fff;
  border-radius: 14px;
  padding: 16px;
}
.ap-gjoin-form-group { display: flex; flex-direction: column; gap: 6px; margin-bottom: 14px; }
.ap-gjoin-form-group label { font-size: 12px; color: #64748b; }
.ap-gjoin-form-group input,
.ap-gjoin-form-group textarea {
  padding: 10px 12px;
  border: 1px solid #eef2f7;
  border-radius: 10px;
  font-size: 14px;
  outline: none;
  background: #fafbfc;
  color: #1f2937;
  font-family: inherit;
  resize: none;
}
.ap-gjoin-form-group input:focus,
.ap-gjoin-form-group textarea:focus { border-color: #3b82f6; background: #fff; }
.ap-gjoin-form-limit label { color: #9aa3b2; font-weight: 400; }
.ap-gjoin-create-btn {
  width: 100%;
  padding: 12px 0;
  border: none;
  border-radius: 12px;
  background: linear-gradient(135deg, #3b82f6, #60a5fa);
  color: #fff;
  font-size: 15px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}
.ap-gjoin-create-btn:disabled { background: #c4d3f0; }

.ap-gjoin-toast {
  position: fixed;
  top: 58px;
  left: 50%;
  transform: translateX(-50%);
  padding: 10px 18px;
  border-radius: 10px;
  font-size: 13px;
  color: #fff;
  display: flex;
  align-items: center;
  gap: 8px;
  box-shadow: 0 4px 16px rgba(0, 0, 0, 0.15);
  z-index: 1500;
}
.ap-toast-success { background: #0f9d58; }
.ap-toast-error { background: #f5573e; }
.ap-toast-enter-active { animation: apToastIn 0.25s ease; }
.ap-toast-leave-active { animation: apToastIn 0.25s ease reverse; }
@keyframes apToastIn {
  from { opacity: 0; transform: translate(-50%, -16px); }
  to { opacity: 1; transform: translate(-50%, 0); }
}
</style>