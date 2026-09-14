<template>
  <div class="ap-search">
    <!-- 顶部栏 -->
    <header class="ap-search-head">
      <button class="ap-back" @click="$emit('close')" aria-label="返回">
        <i class="fas fa-arrow-left"></i>
      </button>
      <span class="ap-search-title">添加好友</span>
    </header>

    <!-- 搜索框 -->
    <div class="ap-search-bar">
      <div class="ap-search-input-wrap">
        <i class="fas fa-search"></i>
        <input
          v-model="keyword"
          type="text"
          placeholder="输入用户名搜索想添加的好友..."
          @input="onKeywordInput"
          @keydown.enter="doSearch()"
        />
        <button v-if="keyword" class="ap-search-clear" @click="clearKeyword">
          <i class="fas fa-times-circle"></i>
        </button>
      </div>
      <button class="ap-search-btn" :disabled="searching || !keyword.trim()" @click="doSearch()">
        <i v-if="searching" class="fas fa-spinner fa-spin"></i>
        <span v-else>搜索</span>
      </button>
    </div>

    <div class="ap-search-body">
      <!-- 未搜索：推荐用户 -->
      <template v-if="!hasSearched">
        <div v-if="loadingRecommend" class="ap-search-hint">
          <i class="fas fa-spinner fa-spin"></i>
          <p>加载推荐用户...</p>
        </div>
        <div v-else-if="!recommendedUsers.length" class="ap-search-hint">
          <i class="fas fa-search"></i>
          <h3>搜索并添加好友</h3>
          <p>输入用户名，搜索您想要添加的好友</p>
        </div>
        <div v-else>
          <div class="ap-search-item-head">
            <span><i class="fas fa-wand-magic-sparkles"></i> 为你推荐</span>
            <button class="ap-recommend-refresh" :disabled="loadingRecommend" @click="loadRecommended()">
              <i class="fas fa-refresh" :class="{ 'fa-spin': loadingRecommend }"></i> 换一批
            </button>
          </div>
          <ul class="ap-search-list">
            <li
              v-for="u in recommendedUsers"
              :key="u.username"
              class="ap-user-item"
            >
              <div class="ap-user-avatar">
                <img v-if="avatar(u.username)" :src="avatar(u.username)" alt="" />
                <span v-else>{{ (u.username || '?').charAt(0).toUpperCase() }}</span>
              </div>
              <div class="ap-user-meta">
                <span class="ap-user-name">{{ u.username }}</span>
                <span class="ap-user-sub">{{ u.bio || (u.online ? '在线' : '离线') }}</span>
              </div>
              <div class="ap-user-action">
                <span v-if="u.username === me" class="ap-user-tag">当前用户</span>
                <span v-else-if="isFriend(u.username) || u.isFriend" class="ap-user-tag ap-is-friend">已是好友</span>
                <span v-else-if="isPending(u.username)" class="ap-user-tag ap-pending">已发送请求</span>
                <button v-else class="ap-add-btn" @click="sendRequest(u.username)">
                  <i class="fas fa-user-plus"></i> 添加
                </button>
              </div>
            </li>
          </ul>
        </div>
      </template>

      <!-- 搜索结果 -->
      <template v-else>
        <div v-if="searching" class="ap-search-hint">
          <i class="fas fa-spinner fa-spin"></i>
          <p>搜索中...</p>
        </div>
        <div v-else-if="!results.length" class="ap-search-hint">
          <i class="fas fa-search-minus"></i>
          <p>未找到匹配的用户</p>
        </div>
        <div v-else>
          <div class="ap-search-item-head">
            <span>共找到 <strong>{{ total }}</strong> 个用户</span>
          </div>
          <ul class="ap-search-list">
            <li
              v-for="u in results"
              :key="u.username"
              class="ap-user-item"
            >
              <div class="ap-user-avatar">
                <img v-if="avatar(u.username)" :src="avatar(u.username)" alt="" />
                <span v-else>{{ (u.username || '?').charAt(0).toUpperCase() }}</span>
              </div>
              <div class="ap-user-meta">
                <span class="ap-user-name">{{ u.username }}</span>
                <span class="ap-user-sub">{{ u.online ? '在线' : '离线' }}</span>
              </div>
              <div class="ap-user-action">
                <span v-if="u.username === me" class="ap-user-tag">当前用户</span>
                <span v-else-if="u.isFriend" class="ap-user-tag ap-is-friend">已是好友</span>
                <span v-else-if="isPending(u.username)" class="ap-user-tag ap-pending">已发送请求</span>
                <button v-else class="ap-add-btn" @click="sendRequest(u.username)">
                  <i class="fas fa-user-plus"></i> 添加
                </button>
              </div>
            </li>
          </ul>
          <div v-if="totalPages > 1" class="ap-search-page">
            <button :disabled="page <= 1 || searching" @click="doSearch(page - 1)">
              <i class="fas fa-chevron-left"></i> 上一页
            </button>
            <span>{{ page }} / {{ totalPages }}</span>
            <button :disabled="page >= totalPages || searching" @click="doSearch(page + 1)">
              下一页 <i class="fas fa-chevron-right"></i>
            </button>
          </div>
        </div>
      </template>
    </div>

    <!-- 提示条 -->
    <transition name="ap-toast">
      <div v-if="toast.visible" class="ap-search-toast" :class="`ap-toast-${toast.type}`">
        <i :class="toast.type === 'error' ? 'fas fa-times-circle' : 'fas fa-check-circle'"></i>
        <span>{{ toast.text }}</span>
      </div>
    </transition>
  </div>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'
import { avatarUrl } from '@/js/common/app-asset.js'

const PAGE_SIZE = 20
const emit = defineEmits(['close'])

const keyword = ref('')
const hasSearched = ref(false)
const searching = ref(false)
const results = ref([])
const page = ref(1)
const totalPages = ref(1)
const total = ref(0)

const loadingRecommend = ref(false)
const recommendedUsers = ref([])
let recommendSeed = null

const me = localStorage.getItem('username') || ''

const avatarCache = ref({})
const pendingRequests = ref({}) // username -> true（已发送过请求）

function avatar(username) {
  return avatarCache.value[username] || ''
}

function isFriend(username) {
  return recommendedUsers.value.some((u) => u.username === username && u.isFriend) ||
    results.value.some((u) => u.username === username && u.isFriend)
}

function isPending(username) {
  return pendingRequests.value[username] === true
}

let searchTimer = null

function onKeywordInput() {
  // 清空时回到推荐
  if (!keyword.value.trim()) {
    hasSearched.value = false
    results.value = []
    return
  }
  // 输入停顿后自动搜索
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
  return api.post('/v1/contacts/search', { searchQuery: query, page: p, size: PAGE_SIZE })
    .then(async (response) => {
      if (!response.ok) {
        const text = await response.text().catch(() => '搜索用户失败')
        throw new Error(text)
      }
      const data = await response.json()
      results.value = data.records || []
      page.value = data.page || 1
      totalPages.value = data.totalPages || 1
      total.value = data.total != null ? data.total : results.value.length
      ;(data.records || []).forEach((u) => { if (u.username) fetchAvatar(u.username) })
    })
    .catch((error) => {
      console.error('搜索用户失败:', error)
      showToast(error.message || '搜索用户失败', 'error')
    })
    .finally(() => { searching.value = false })
}

async function loadRecommended() {
  loadingRecommend.value = true
  try {
    const response = await api.post('/users/recommend', {
      page: 1,
      currentUsername: me,
      seed: recommendSeed,
    })
    if (!response.ok) throw new Error('获取推荐用户失败')
    const data = await response.json()
    recommendSeed = data.seed || null
    recommendedUsers.value = (data.users || [])
      .filter((u) => u.username !== me)
      .map((u) => ({ ...u, online: false, isCurrentUser: false, isFriend: false }))
    recommendedUsers.value.forEach((u) => { if (u.username) fetchAvatar(u.username) })
  } catch (error) {
    console.error('获取推荐用户失败:', error)
  } finally {
    loadingRecommend.value = false
  }
}

async function sendRequest(username) {
  try {
    const response = await api.post('/v1/contacts/send-request', { targetUsername: username })
    if (!response.ok) {
      const text = await response.text().catch(() => '发送好友请求失败')
      throw new Error(text)
    }
    const message = await response.text()
    pendingRequests.value[username] = true
    showToast(message || '好友请求已发送', 'success')
  } catch (error) {
    showToast(error.message || '发送好友请求失败', 'error')
  }
}

async function fetchAvatar(username) {
  if (avatarCache.value[username] !== undefined) return
  avatarCache.value[username] = ''
  try {
    const resp = await api.get(`/profile/by-username?username=${encodeURIComponent(username)}`)
    if (resp.ok) {
      const profile = await resp.json()
      avatarCache.value[username] = avatarUrl(profile.avatar)
    }
  } catch (e) {
    console.error(`获取用户 ${username} 头像失败:`, e)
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

onMounted(() => {
  loadRecommended()
})
</script>

<style scoped>
.ap-search {
  /* 渲染在聊天页内容区内（AppMain 框架），填充内容区而不是整屏覆盖 */
  position: absolute;
  inset: 0;
  z-index: 900;
  display: flex;
  flex-direction: column;
  background: #f0f2f5;
}
.ap-search-head {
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
.ap-search-title { font-weight: 700; font-size: 16px; color: #1f2937; }

.ap-search-bar {
  flex: 0 0 auto;
  display: flex;
  gap: 8px;
  padding: 10px 12px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
}
.ap-search-input-wrap {
  flex: 1;
  position: relative;
}
.ap-search-input-wrap > i {
  position: absolute;
  left: 12px;
  top: 50%;
  transform: translateY(-50%);
  color: #9aa3b2;
  font-size: 13px;
  pointer-events: none;
}
.ap-search-input-wrap input {
  width: 100%;
  padding: 10px 34px 10px 34px;
  border: none;
  outline: none;
  border-radius: 12px;
  background: #f2f5f9;
  font-size: 14px;
  color: #1f2937;
}
.ap-search-input-wrap input::placeholder { color: #9aa3b2; }
.ap-search-clear {
  position: absolute;
  right: 8px;
  top: 50%;
  transform: translateY(-50%);
  border: none;
  background: transparent;
  color: #9aa3b2;
  font-size: 14px;
}
.ap-search-btn {
  flex: 0 0 auto;
  padding: 0 16px;
  border: none;
  border-radius: 12px;
  background: linear-gradient(135deg, #3b82f6, #60a5fa);
  color: #fff;
  font-size: 14px;
  font-weight: 600;
}
.ap-search-btn:disabled { background: #c4d3f0; }

.ap-search-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 12px;
}
.ap-search-hint {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 48px 20px;
  color: #9aa3b2;
  text-align: center;
}
.ap-search-hint i { font-size: 34px; opacity: 0.5; margin-bottom: 10px; }
.ap-search-hint h3 { margin: 0 0 4px; font-size: 15px; color: #64748b; font-weight: 600; }
.ap-search-hint p { margin: 0; font-size: 13px; }

.ap-search-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 2px 2px 10px;
  font-size: 13px;
  color: #64748b;
}
.ap-recommend-refresh {
  border: none;
  background: transparent;
  color: #3b82f6;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 4px;
}

.ap-search-list {
  list-style: none;
  margin: 0;
  padding: 0;
  background: #fff;
  border-radius: 14px;
  overflow: hidden;
}
.ap-user-item {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  border-bottom: 1px solid #f5f7fa;
}
.ap-user-item:last-child { border-bottom: none; }
.ap-user-avatar {
  width: 42px;
  height: 42px;
  border-radius: 50%;
  flex-shrink: 0;
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: #fff;
  font-weight: 600;
  font-size: 16px;
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}
.ap-user-avatar img { width: 100%; height: 100%; object-fit: cover; }
.ap-user-meta { flex: 1; min-width: 0; display: flex; flex-direction: column; }
.ap-user-name {
  font-weight: 600;
  font-size: 15px;
  color: #1f2937;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.ap-user-sub { font-size: 12px; color: #9aa3b2; margin-top: 1px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.ap-user-action { flex-shrink: 0; }
.ap-user-tag {
  display: inline-flex;
  align-items: center;
  padding: 5px 12px;
  border-radius: 10px;
  font-size: 12px;
  background: #f2f5f9;
  color: #9aa3b2;
}
.ap-user-tag.ap-is-friend { background: #e6f4ec; color: #0f9d58; }
.ap-user-tag.ap-pending { background: #fff7e6; color: #d97706; }
.ap-add-btn {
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

.ap-search-page {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 12px;
  padding: 14px 0 4px;
  font-size: 13px;
  color: #64748b;
}
.ap-search-page button {
  border: 1px solid #dfe6ee;
  background: #fff;
  color: #3b82f6;
  border-radius: 10px;
  padding: 7px 14px;
  font-size: 13px;
}
.ap-search-page button:disabled { color: #c4d3f0; border-color: #eef2f7; }

.ap-search-toast {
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