<template>
  <div class="ap-contacts">
    <!-- 顶级 Tab：好友 / 群组 -->
    <div class="ap-main-tabs">
      <button
        class="ap-main-tab"
        :class="{ 'is-active': mainTab === 'contacts' }"
        @click="switchMain('contacts')"
      >
        <i class="fas fa-address-book"></i> 好友
      </button>
      <button
        class="ap-main-tab"
        :class="{ 'is-active': mainTab === 'groups' }"
        @click="switchMain('groups')"
      >
        <i class="fas fa-users"></i> 群组
      </button>
    </div>

    <!-- ===================== 好友模块 ===================== -->
    <template v-if="mainTab === 'contacts'">
      <div class="ap-sub-tabs">
        <button
          v-for="t in contactSubTabs"
          :key="t.key"
          class="ap-sub-tab"
          :class="{ 'is-active': contactSubTab === t.key }"
          @click="switchContactSubTab(t.key)"
        >
          <i :class="t.icon"></i>
          <span>{{ t.label }}</span>
          <span v-if="t.key === 'requests' && friendRequests.length" class="ap-tab-badge">
            {{ friendRequests.length }}
          </span>
        </button>
      </div>

      <!-- 好友列表 -->
      <div v-if="contactSubTab === 'contacts'" class="ap-body">
        <div class="ap-friend-toolbar">
          <div class="ap-filter">
            <button
              v-for="f in statusFilters"
              :key="f.key"
              class="ap-filter-btn"
              :class="{ 'is-active': currentFilter === f.key }"
              @click="currentFilter = f.key"
            >
              {{ f.label }}
            </button>
          </div>
          <div class="ap-friend-search">
            <i class="fas fa-search"></i>
            <input v-model="friendSearch" type="text" placeholder="搜索好友..." />
          </div>
        </div>

        <div v-if="loadingContacts" class="ap-empty"><i class="fas fa-spinner fa-spin"></i></div>
        <div v-else-if="!groupedContacts.length" class="ap-empty">
          <i class="fas fa-user-slash"></i>
          <p>{{ friendSearch ? '没有找到匹配的好友' : '暂无好友' }}</p>
        </div>
        <div v-else class="ap-contact-list">
          <div v-for="group in groupedContacts" :key="group.key" class="ap-contact-group">
            <div class="ap-contact-group-head" @click="toggleGroup(group.key)">
              <span class="ap-group-key">{{ group.key }}</span>
              <span class="ap-group-count">{{ group.contacts.length }}</span>
              <i :class="['fas', collapsed.includes(group.key) ? 'fa-chevron-right' : 'fa-chevron-down']"></i>
            </div>
            <div v-show="!collapsed.includes(group.key)" class="ap-contact-group-body">
              <div v-for="c in group.contacts" :key="c.username" class="ap-contact-row">
                <div class="ap-contact-main" @click="openPrivateChat(c.username)">
                  <div class="ap-avatar" :style="avatarStyle(c.username)">
                    <span v-if="!avatarSrc(c.username)">{{ letter(c.username) }}</span>
                  </div>
                  <div class="ap-contact-info">
                    <span class="ap-contact-name">{{ c.username }}</span>
                    <span class="ap-contact-status" :class="c.online ? 'on' : ''">
                      {{ c.online ? '在线' : '离线' }}
                    </span>
                  </div>
                </div>
                <div class="ap-contact-actions">
                  <button class="ap-act ap-act-primary" @click.stop="openPrivateChat(c.username)" aria-label="聊天">
                    <i class="fas fa-comment"></i>
                  </button>
                  <button class="ap-act ap-act-danger" @click.stop="confirmDelete(c.username)" aria-label="删除">
                    <i class="fas fa-trash-alt"></i>
                  </button>
                  <button class="ap-act ap-act-warn" @click.stop="confirmBlock(c.username)" aria-label="拉黑">
                    <i class="fas fa-ban"></i>
                  </button>
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>

      <!-- 好友请求 -->
      <div v-else-if="contactSubTab === 'requests'" class="ap-body">
        <div v-if="!friendRequests.length" class="ap-empty"><i class="fas fa-bell-slash"></i><p>暂无好友请求</p></div>
        <div v-else class="ap-request-list">
          <div v-for="r in friendRequests" :key="r.requestId" class="ap-request-row">
            <div class="ap-avatar" :style="avatarStyle(r.fromUser)">
              <span v-if="!avatarSrc(r.fromUser)">{{ letter(r.fromUser) }}</span>
            </div>
            <div class="ap-request-detail">
              <span class="ap-request-name">{{ r.fromUser }}</span>
              <span class="ap-request-text">请求添加你为好友</span>
              <span class="ap-request-time">{{ formatTime(r.createdAt) }}</span>
            </div>
            <div class="ap-request-actions">
              <button class="ap-btn-mini ap-btn-accept" @click="handleFriendRequest(r.requestId, true)">
                <i class="fas fa-check"></i> 接受
              </button>
              <button class="ap-btn-mini ap-btn-reject" @click="handleFriendRequest(r.requestId, false)">
                <i class="fas fa-times"></i> 拒绝
              </button>
            </div>
          </div>
        </div>
      </div>

      <!-- 黑名单 -->
      <div v-else-if="contactSubTab === 'blacklist'" class="ap-body">
        <div v-if="!blacklistUsers.length" class="ap-empty"><i class="fas fa-user-slash"></i><p>黑名单为空</p></div>
        <div v-else class="ap-contact-list">
          <div v-for="u in blacklistUsers" :key="u.username" class="ap-contact-row">
            <div class="ap-contact-main">
              <div class="ap-avatar" :style="avatarStyle(u.username)">
                <span v-if="!avatarSrc(u.username)">{{ letter(u.username) }}</span>
              </div>
              <div class="ap-contact-info">
                <span class="ap-contact-name">{{ u.username }}</span>
                <span class="ap-contact-status">已拉黑</span>
              </div>
            </div>
            <div class="ap-contact-actions">
              <button class="ap-act ap-act-primary" @click.stop="confirmUnblock(u.username)" aria-label="解除拉黑">
                <i class="fas fa-user-check"></i>
              </button>
            </div>
          </div>
        </div>
      </div>
    </template>

    <!-- ===================== 群组模块 ===================== -->
    <template v-else>
      <div class="ap-sub-tabs ap-sub-tabs-4">
        <button
          v-for="t in groupSubTabs"
          :key="t.key"
          class="ap-sub-tab"
          :class="{ 'is-active': groupSubTab === t.key }"
          @click="switchGroupSubTab(t.key)"
        >
          <i :class="t.icon"></i>
          <span>{{ t.label }}</span>
          <span v-if="t.key === 'pending-requests' && pendingRequests.length" class="ap-tab-badge">
            {{ pendingRequests.length }}
          </span>
        </button>
      </div>

      <!-- 我的群聊 -->
      <div v-if="groupSubTab === 'my-groups'" class="ap-body">
        <div v-if="loadingMyGroups" class="ap-empty"><i class="fas fa-spinner fa-spin"></i></div>
        <div v-else-if="!myGroups.length" class="ap-empty"><i class="fas fa-users-slash"></i><p>您还没有加入任何群聊</p></div>
        <div v-else class="ap-group-list">
          <div v-for="g in myGroups" :key="g.id" class="ap-group-card">
            <div class="ap-group-card-body">
              <div class="ap-group-name">
                <span class="ap-group-avatar" :style="groupAvatarStyle(g.name)">{{ g.name[0]?.toUpperCase() }}</span>
                <span class="ap-group-name-text">
                  {{ g.name }}
                  <i v-if="g.isOwner" class="fas fa-crown ap-owner"></i>
                </span>
              </div>
              <div class="ap-group-meta">
                <span><i class="fas fa-users"></i> {{ g.totalMembers }}人</span>
                <span><i class="fas fa-user"></i> 群主: {{ g.owner }}</span>
                <span><i class="fas fa-calendar-alt"></i> {{ formatTime(g.createdAt) }}</span>
              </div>
              <div v-if="g.description" class="ap-group-desc">{{ g.description }}</div>
            </div>
            <div class="ap-group-card-actions">
              <button class="ap-btn-mini ap-btn-primary" @click="openGroupChat(g)"><i class="fas fa-comment"></i> 聊天</button>
              <button class="ap-btn-mini ap-btn-reject" @click="confirmLeave(g)"><i class="fas fa-sign-out-alt"></i> {{ g.isOwner ? '解散' : '退出' }}</button>
            </div>
          </div>
        </div>
      </div>

      <!-- 我管理的群 -->
      <div v-else-if="groupSubTab === 'managed-groups'" class="ap-body">
        <div v-if="loadingManagedGroups" class="ap-empty"><i class="fas fa-spinner fa-spin"></i></div>
        <div v-else-if="!managedGroups.length" class="ap-empty"><i class="fas fa-crown"></i><p>您还没有创建任何群聊</p></div>
        <div v-else class="ap-group-list">
          <div v-for="g in managedGroups" :key="g.id" class="ap-group-card">
            <div class="ap-group-card-body">
              <div class="ap-group-name">
                <span class="ap-group-avatar" :style="groupAvatarStyle(g.name)">{{ g.name[0]?.toUpperCase() }}</span>
                <span class="ap-group-name-text">{{ g.name }}<i class="fas fa-crown ap-owner"></i></span>
              </div>
              <div class="ap-group-meta">
                <span><i class="fas fa-users"></i> {{ g.totalMembers }}人</span>
                <span><i class="fas fa-calendar-alt"></i> {{ formatTime(g.createdAt) }}</span>
              </div>
              <div v-if="g.description" class="ap-group-desc">{{ g.description }}</div>
            </div>
            <div class="ap-group-card-actions">
              <button class="ap-btn-mini ap-btn-primary" @click="openGroupChat(g)"><i class="fas fa-comment"></i> 聊天</button>
              <button class="ap-btn-mini ap-btn-accept" @click="openManageMembers(g.id)"><i class="fas fa-user-cog"></i> 管理</button>
              <button class="ap-btn-mini ap-btn-reject" @click="confirmDisband(g)"><i class="fas fa-sign-out-alt"></i> 解散</button>
            </div>
          </div>
        </div>
      </div>

      <!-- 我的申请 -->
      <div v-else-if="groupSubTab === 'my-requests'" class="ap-body">
        <div v-if="loadingMyRequests" class="ap-empty"><i class="fas fa-spinner fa-spin"></i></div>
        <div v-else-if="!myRequests.length" class="ap-empty"><i class="fas fa-bell-slash"></i><p>没有待处理的申请</p></div>
        <div v-else class="ap-request-list">
          <div v-for="r in myRequests" :key="r.id" class="ap-request-row ap-request-row-col">
            <div class="ap-request-detail">
              <span class="ap-request-name">{{ r.groupName }}</span>
              <span class="ap-request-text">群主: {{ r.groupOwner }}</span>
              <span class="ap-request-time">申请时间: {{ formatTime(r.createdAt) }}</span>
            </div>
            <button class="ap-btn-mini ap-btn-reject" @click="cancelJoin(r.id)"><i class="fas fa-times"></i> 取消</button>
          </div>
        </div>
      </div>

      <!-- 待处理申请 -->
      <div v-else-if="groupSubTab === 'pending-requests'" class="ap-body">
        <div v-if="loadingPendingRequests" class="ap-empty"><i class="fas fa-spinner fa-spin"></i></div>
        <div v-else-if="!pendingRequests.length" class="ap-empty"><i class="fas fa-inbox"></i><p>没有待处理的申请</p></div>
        <div v-else class="ap-request-list">
          <div v-for="r in pendingRequests" :key="r.id" class="ap-request-row ap-request-row-col">
            <div class="ap-request-detail">
              <span class="ap-request-name">{{ r.applicant }} 申请加入 {{ r.groupName }}</span>
              <span class="ap-request-time">申请时间: {{ formatTime(r.createdAt) }}</span>
            </div>
            <div class="ap-request-actions">
              <button class="ap-btn-mini ap-btn-accept" @click="handleJoinRequest(r.id, true)"><i class="fas fa-check"></i> 接受</button>
              <button class="ap-btn-mini ap-btn-reject" @click="handleJoinRequest(r.id, false)"><i class="fas fa-times"></i> 拒绝</button>
            </div>
          </div>
        </div>
      </div>
    </template>

    <!-- ===================== 成员管理（全屏页）===================== -->
    <transition name="ap-fade">
      <div v-if="showMembers" class="ap-full">
        <div class="ap-full-bar">
          <button class="ap-full-back" @click="showMembers = false">
            <i class="fas fa-arrow-left"></i><span>管理群成员</span>
          </button>
        </div>
        <div class="ap-full-body">
          <div v-if="loadingMembers" class="ap-empty"><i class="fas fa-spinner fa-spin"></i></div>
          <ul v-else class="ap-member-list">
            <li v-for="m in groupMembers" :key="m.username" class="ap-member-row">
              <div class="ap-avatar ap-avatar-sm" :style="avatarStyle(m.username)">
                <span v-if="!avatarSrc(m.username)">{{ letter(m.username) }}</span>
              </div>
              <span class="ap-member-name">{{ m.username }}</span>
              <button class="ap-btn-mini ap-btn-reject" @click="kickMember(m.username)">
                踢出
              </button>
            </li>
          </ul>
        </div>
      </div>
    </transition>
  </div>

  <!-- 通用确认（全屏页，teleport 到 body 避免覆盖） -->
  <teleport to="body">
    <!-- 通用确认：底部抽屉式（沿用 AppMoments 发布动态的底部抽屉做法） -->
    <transition name="ap-sheet">
      <div v-if="confirm" class="ap-confirm-mask" @click.self="confirm = null">
        <div class="ap-confirm-sheet">
          <div class="ap-confirm-head">
            <span class="ap-confirm-title">{{ confirm.title }}</span>
            <button class="ap-confirm-close" @click="confirm = null">&times;</button>
          </div>
          <div class="ap-confirm-body">
            <i :class="confirm.icon || 'fas fa-circle-question'" class="ap-confirm-icon"></i>
            <p class="ap-confirm-text">{{ confirm.text }}</p>
          </div>
          <div class="ap-confirm-foot">
            <button class="ap-btn-mini ap-btn-reject" @click="confirm = null">取消</button>
            <button class="ap-btn-mini ap-btn-accept" @click="runConfirm">{{ confirm.okText || '确定' }}</button>
          </div>
        </div>
      </div>
    </transition>

    <!-- 提示条 -->
    <transition name="ap-toast">
      <div v-if="toast.visible" class="ap-toast" :class="`ap-toast-${toast.type}`">
        <i :class="toastIcon"></i><span>{{ toast.text }}</span>
      </div>
    </transition>
  </teleport>
</template>

<script setup>
import { ref, reactive, computed, inject, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'
import { avatarUrl } from '@/js/common/app-asset.js'

const navigateTo = inject('navigateTo', () => {})

/* ---------------- 通用 ---------------- */
const toast = ref({ visible: false, text: '', type: 'success' })
let toastTimer = null
const toastIcon = computed(() =>
  ({ success: 'fas fa-check-circle', error: 'fas fa-times-circle' }[toast.type] || 'fas fa-info-circle')
)
function showToast(text, type = 'success') {
  toast.value = { visible: true, text, type }
  clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toast.value.visible = false }, 2200)
}

const confirm = ref(null)
function runConfirm() {
  const fn = confirm.value.onOk
  confirm.value = null
  if (fn) fn()
}
function openConfirm(title, text, onOk, okText) {
  confirm.value = { title, text, onOk, okText }
}

const avatarCache = reactive({})
function avatarSrc(username) {
  return avatarCache[username] || ''
}
function letter(username) {
  return (username || '?').charAt(0).toUpperCase()
}
function avatarStyle(username) {
  if (avatarCache[username]) {
    return { backgroundImage: `url(${avatarCache[username]})`, backgroundSize: 'cover', backgroundPosition: 'center' }
  }
  return {}
}
async function fetchAvatar(username) {
  if (avatarCache[username] !== undefined) return
  avatarCache[username] = ''
  try {
    const resp = await api.get(`/profile/by-username?username=${encodeURIComponent(username)}`)
    if (resp.ok) {
      const p = await resp.json()
      avatarCache[username] = avatarUrl(p.avatar)
    }
  } catch (e) { /* ignore */ }
}

const GROUP_COLORS = ['#10b981', '#f59e0b', '#8b5cf6', '#ec4899', '#06b6d4', '#f97316', '#6366f1', '#14b8a6', '#e11d48', '#3b82f6']
function groupAvatarStyle(name) {
  const hash = (name || '').split('').reduce((a, ch) => a + ch.charCodeAt(0), 0)
  const color = GROUP_COLORS[hash % GROUP_COLORS.length]
  return { background: `linear-gradient(135deg, ${color}, ${color}dd)` }
}

function formatTime(ts) {
  const d = new Date(ts)
  if (isNaN(d)) return ''
  const p = (n) => String(n).padStart(2, '0')
  return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())} ${p(d.getHours())}:${p(d.getMinutes())}`
}

/* ---------------- 顶级 & 子 Tab ---------------- */
const mainTab = ref('contacts')
const contactSubTab = ref('contacts')
const groupSubTab = ref('my-groups')

const contactSubTabs = [
  { key: 'contacts', label: '好友列表', icon: 'fas fa-address-book' },
  { key: 'requests', label: '好友请求', icon: 'fas fa-bell' },
  { key: 'blacklist', label: '黑名单', icon: 'fas fa-ban' },
]
const groupSubTabs = [
  { key: 'my-groups', label: '我的群', icon: 'fas fa-users' },
  { key: 'managed-groups', label: '我管理的', icon: 'fas fa-crown' },
  { key: 'my-requests', label: '我的申请', icon: 'fas fa-paper-plane' },
  { key: 'pending-requests', label: '待处理', icon: 'fas fa-inbox' },
]
const statusFilters = [
  { key: 'all', label: '全部' },
  { key: 'online', label: '在线' },
  { key: 'offline', label: '离线' },
]

function switchMain(tab) {
  mainTab.value = tab
  if (tab === 'contacts') loadContacts()
  if (tab === 'groups') loadMyGroups()
}
function switchContactSubTab(tab) {
  contactSubTab.value = tab
  if (tab === 'requests') loadFriendRequests()
  if (tab === 'blacklist') loadBlacklist()
}
function switchGroupSubTab(tab) {
  groupSubTab.value = tab
  if (tab === 'my-groups') loadMyGroups()
  if (tab === 'managed-groups') loadManagedGroups()
  if (tab === 'my-requests') loadMyRequests()
  if (tab === 'pending-requests') loadPendingRequests()
}

/* ---------------- 好友 ---------------- */
const allContacts = ref([])
const friendRequests = ref([])
const blacklistUsers = ref([])
const loadingContacts = ref(false)
const friendSearch = ref('')
const currentFilter = ref('all')
const collapsed = ref([])

const groupedContacts = computed(() => {
  let filtered = allContacts.value
  if (currentFilter.value === 'online') filtered = filtered.filter((c) => c.online)
  else if (currentFilter.value === 'offline') filtered = filtered.filter((c) => !c.online)
  if (friendSearch.value.trim()) {
    const term = friendSearch.value.trim().toLowerCase()
    filtered = filtered.filter((c) => c.username && c.username.toLowerCase().includes(term))
  }
  filtered = [...filtered].sort((a, b) => (a.username || '').localeCompare(b.username || ''))
  const groups = {}
  filtered.forEach((c) => {
    const firstChar = (c.username || '#')[0].toUpperCase()
    const key = /[A-Z]/.test(firstChar) ? firstChar : '#'
    if (!groups[key]) groups[key] = []
    groups[key].push(c)
  })
  return Object.keys(groups)
    .sort((a, b) => { if (a === '#') return 1; if (b === '#') return -1; return a.localeCompare(b) })
    .map((key) => ({ key, contacts: groups[key] }))
})
function toggleGroup(key) {
  collapsed.value = collapsed.value.includes(key)
    ? collapsed.value.filter((k) => k !== key)
    : [...collapsed.value, key]
}

async function loadContacts() {
  loadingContacts.value = true
  try {
    const resp = await api.post('/v1/contacts/list', {})
    allContacts.value = await resp.json().catch(() => []) || []
    allContacts.value.forEach((c) => { if (c.username) fetchAvatar(c.username) })
  } catch (e) {
    console.error('加载好友失败:', e)
  } finally {
    loadingContacts.value = false
  }
}

async function loadFriendRequests() {
  try {
    const resp = await api.post('/v1/contacts/request-list', {})
    friendRequests.value = await resp.json().catch(() => []) || []
    friendRequests.value.forEach((r) => { if (r.fromUser) fetchAvatar(r.fromUser) })
  } catch (e) { console.error('加载好友请求失败:', e) }
}

async function loadBlacklist() {
  try {
    const resp = await api.post('/v1/contacts/blacklist', {})
    blacklistUsers.value = await resp.json().catch(() => []) || []
    blacklistUsers.value.forEach((u) => { if (u.username) fetchAvatar(u.username) })
  } catch (e) { console.error('加载黑名单失败:', e) }
}

function openPrivateChat(username) {
  navigateTo('private-chat', { user: username })
}
function confirmDelete(username) {
  openConfirm('删除好友', `确定要删除好友 ${username} 吗？`, () => doDelete(username))
}
async function doDelete(username) {
  try {
    const resp = await api.post('/v1/contacts/delete', { targetUsername: username })
    if (!resp.ok) throw new Error('删除失败')
    showToast(await decodeText(resp, '删除成功'))
    loadContacts()
  } catch (e) {
    showToast(e.message || '删除失败', 'error')
  }
}
function confirmBlock(username) {
  openConfirm('拉黑好友', `确定要拉黑 ${username} 吗？拉黑后将不再接收其消息。`, () => doBlock(username))
}
async function doBlock(username) {
  try {
    const resp = await api.post('/v1/contacts/block', { targetUsername: username })
    if (!resp.ok) throw new Error('拉黑失败')
    showToast(await decodeText(resp, '拉黑成功'))
    loadContacts()
    loadBlacklist()
  } catch (e) { showToast(e.message || '拉黑失败', 'error') }
}
function confirmUnblock(username) {
  openConfirm('解除拉黑', `确定要解除对 ${username} 的拉黑吗？`, () => doUnblock(username))
}
async function doUnblock(username) {
  try {
    const resp = await api.post('/v1/contacts/unblock', { targetUsername: username })
    if (!resp.ok) throw new Error('解除拉黑失败')
    showToast(await decodeText(resp, '已解除拉黑'))
    loadBlacklist()
  } catch (e) { showToast(e.message || '解除拉黑失败', 'error') }
}

async function handleFriendRequest(requestId, accept) {
  try {
    const resp = await api.post('/v1/contacts/handle-request', { requestId, accept })
    if (!resp.ok) throw new Error('操作失败')
    showToast(accept ? '已接受好友请求' : '已拒绝好友请求')
    loadFriendRequests()
    loadContacts()
  } catch (e) { showToast(e.message || '操作失败', 'error') }
}

async function decodeText(resp, fallback) {
  try {
    const text = await resp.text()
    return text || fallback
  } catch (e) { return fallback }
}

/* ---------------- 群组 ---------------- */
const myGroups = ref([])
const managedGroups = ref([])
const myRequests = ref([])
const pendingRequests = ref([])
const loadingMyGroups = ref(false)
const loadingManagedGroups = ref(false)
const loadingMyRequests = ref(false)
const loadingPendingRequests = ref(false)

async function loadMyGroups() {
  loadingMyGroups.value = true
  try {
    const resp = await api.get('/groups/my-groups')
    if (!resp.ok) throw new Error('获取群聊失败')
    myGroups.value = await resp.json().catch(() => []) || []
  } catch (e) { showToast(e.message || '加载群聊失败', 'error') }
  finally { loadingMyGroups.value = false }
}
async function loadManagedGroups() {
  loadingManagedGroups.value = true
  try {
    const resp = await api.get('/groups/managed-groups')
    if (!resp.ok) throw new Error('获取管理的群聊失败')
    managedGroups.value = await resp.json().catch(() => []) || []
  } catch (e) { showToast(e.message || '加载管理的群聊失败', 'error') }
  finally { loadingManagedGroups.value = false }
}
async function loadMyRequests() {
  loadingMyRequests.value = true
  try {
    const resp = await api.get('/groups/my-requests')
    if (!resp.ok) throw new Error('获取我的申请失败')
    myRequests.value = await resp.json().catch(() => []) || []
  } catch (e) { showToast(e.message || '加载我的申请失败', 'error') }
  finally { loadingMyRequests.value = false }
}
async function loadPendingRequests() {
  loadingPendingRequests.value = true
  try {
    const resp = await api.get('/groups/pending-requests')
    if (!resp.ok) throw new Error('获取待处理申请失败')
    pendingRequests.value = await resp.json().catch(() => []) || []
  } catch (e) { showToast(e.message || '加载待处理申请失败', 'error') }
  finally { loadingPendingRequests.value = false }
}

function openGroupChat(g) {
  navigateTo('group-chat', { groupName: g.name })
}
function confirmLeave(g) {
  openConfirm(g.isOwner ? '解散群聊' : '退出群聊',
    g.isOwner ? `确定要解散群聊「${g.name}」吗？此操作不可撤销。` : `确定要退出群聊「${g.name}」吗？`,
    () => doLeaveGroup(g), g.isOwner ? '解散' : '退出')
}
function confirmDisband(g) {
  openConfirm('解散群聊', `确定要解散群聊「${g.name}」吗？此操作不可撤销。`, () => doLeaveGroup(g), '解散')
}
async function doLeaveGroup(g) {
  try {
    const resp = await api.post(`/groups/${g.id}/leave`)
    if (!resp.ok) throw new Error('操作失败')
    showToast(g.isOwner ? '群聊已解散' : '已退出群聊')
    loadMyGroups()
    loadManagedGroups()
  } catch (e) { showToast(e.message || '操作失败', 'error') }
}

function cancelJoin(requestId) {
  openConfirm('取消申请', '确定要取消这个加入申请吗？', () => doCancelJoin(requestId))
}
async function doCancelJoin(requestId) {
  try {
    const resp = await api.post('/groups/cancel-request', { requestId: parseInt(requestId) })
    if (!resp.ok) throw new Error('取消申请失败')
    showToast('已取消加入申请')
    loadMyRequests()
  } catch (e) { showToast(e.message || '取消申请失败', 'error') }
}

async function handleJoinRequest(requestId, accept) {
  try {
    const resp = await api.post('/groups/handle-request', { requestId: parseInt(requestId), accept })
    if (!resp.ok) throw new Error('操作失败')
    showToast(accept ? '已接受加入申请' : '已拒绝加入申请')
    loadPendingRequests()
    loadMyGroups()
    loadManagedGroups()
  } catch (e) { showToast(e.message || '操作失败', 'error') }
}

/* ---------------- 成员管理 ---------------- */
const showMembers = ref(false)
const groupMembers = ref([])
const loadingMembers = ref(false)
let manageGroupId = null

async function openManageMembers(groupId) {
  manageGroupId = groupId
  showMembers.value = true
  loadingMembers.value = true
  groupMembers.value = []
  try {
    const resp = await api.get(`/groups/${groupId}/members`)
    if (!resp.ok) throw new Error('获取群成员失败')
    groupMembers.value = await resp.json().catch(() => []) || []
    groupMembers.value.forEach((m) => { if (m.username) fetchAvatar(m.username) })
  } catch (e) { showToast(e.message || '加载成员失败', 'error') }
  finally { loadingMembers.value = false }
}

function kickMember(username) {
  openConfirm('踢出成员', `确定要踢出成员 ${username} 吗？`, () => doKickMember(username))
}
async function doKickMember(username) {
  try {
    const resp = await api.post(`/groups/${manageGroupId}/kick`, { username })
    if (!resp.ok) throw new Error('踢出成员失败')
    showToast(`已踢出成员 ${username}`)
    groupMembers.value = groupMembers.value.filter((m) => m.username !== username)
    loadManagedGroups()
    loadMyGroups()
  } catch (e) { showToast(e.message || '踢出成员失败', 'error') }
}

onMounted(() => {
  loadContacts()
  loadMyGroups()
})
</script>

<style scoped>
.ap-contacts {
  height: 100%;
  display: flex;
  flex-direction: column;
  background: #f0f2f5;
}

/* 顶级 tab */
.ap-main-tabs {
  display: flex;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
  padding: 0 12px;
  gap: 12px;
}
.ap-main-tab {
  flex: 1;
  border: none;
  background: transparent;
  padding: 13px 0 11px;
  font-size: 15px;
  color: #64748b;
  border-bottom: 2px solid transparent;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
}
.ap-main-tab.is-active { color: #3b82f6; font-weight: 600; border-bottom-color: #3b82f6; }

/* 子 tab */
.ap-sub-tabs {
  display: flex;
  background: #fff;
  padding: 8px 12px 12px;
  gap: 8px;
  border-bottom: 1px solid #eef2f7;
}
.ap-sub-tab {
  position: relative;
  border: none;
  background: #f2f5f9;
  color: #64748b;
  border-radius: 10px;
  padding: 7px 12px;
  font-size: 13px;
  display: flex;
  align-items: center;
  gap: 5px;
}
.ap-sub-tab.is-active { background: #e6f0ff; color: #3b82f6; font-weight: 600; }
.ap-tab-badge {
  position: absolute;
  top: -4px;
  right: -4px;
  min-width: 16px;
  height: 16px;
  padding: 0 3px;
  border-radius: 8px;
  background: #f5573e;
  color: #fff;
  font-size: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.ap-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
  padding: 10px 12px;
  padding-bottom: calc(14px + env(safe-area-inset-bottom, 0px));
}

.ap-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 48px 20px;
  color: #9aa3b2;
}
.ap-empty i { font-size: 32px; opacity: 0.5; margin-bottom: 8px; }
.ap-empty p { margin: 0; font-size: 13px; }

/* 好友列表 */
.ap-friend-toolbar { margin-bottom: 10px; }
.ap-filter { display: flex; gap: 8px; margin-bottom: 8px; }
.ap-filter-btn {
  padding: 5px 12px;
  border: none;
  border-radius: 8px;
  background: #fff;
  color: #64748b;
  font-size: 12px;
}
.ap-filter-btn.is-active { background: #3b82f6; color: #fff; }
.ap-friend-search {
  position: relative;
}
.ap-friend-search > i {
  position: absolute; left: 12px; top: 50%; transform: translateY(-50%);
  color: #9aa3b2; font-size: 13px;
}
.ap-friend-search input {
  width: 100%;
  padding: 9px 12px 9px 34px;
  border: none; outline: none; border-radius: 12px; background: #fff; font-size: 14px; color: #1f2937;
}
.ap-friend-search input::placeholder { color: #9aa3b2; }

.ap-contact-list { background: #fff; border-radius: 14px; overflow: hidden; margin-bottom: 10px; }
.ap-contact-group-head {
  display: flex; align-items: center; gap: 8px; padding: 8px 14px;
  cursor: pointer; background: #fafbfc;
}
.ap-group-key { font-weight: 700; color: #1f2937; }
.ap-group-count { color: #9aa3b2; font-size: 12px; }
.ap-contact-group-head i { margin-left: auto; color: #9aa3b2; font-size: 12px; }
.ap-contact-row {
  display: flex; align-items: center; gap: 10px; padding: 10px 14px;
  border-top: 1px solid #f5f7fa;
}
.ap-contact-main { flex: 1; min-width: 0; display: flex; align-items: center; gap: 12px; }
.ap-avatar {
  width: 42px; height: 42px; border-radius: 50%; flex-shrink: 0;
  background: linear-gradient(135deg, #667eea, #764ba2);
  color: #fff; font-weight: 600; font-size: 16px;
  display: flex; align-items: center; justify-content: center; overflow: hidden;
}
.ap-avatar-sm { width: 34px; height: 34px; font-size: 14px; }
.ap-contact-info { flex: 1; min-width: 0; display: flex; flex-direction: column; }
.ap-contact-name { font-weight: 600; font-size: 15px; color: #1f2937; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.ap-contact-status { font-size: 12px; color: #9aa3b2; margin-top: 1px; }
.ap-contact-status.on { color: #34a853; }
.ap-contact-actions { display: flex; gap: 6px; flex-shrink: 0; }
.ap-act {
  width: 32px; height: 32px; border: none; border-radius: 50%;
  display: flex; align-items: center; justify-content: center; font-size: 14px;
}
.ap-act-primary { background: #e6f0ff; color: #3b82f6; }
.ap-act-danger { background: #ffe9e4; color: #f5573e; }
.ap-act-warn { background: #fff7e6; color: #d97706; }

/* 好友请求 */
.ap-request-list { background: #fff; border-radius: 14px; overflow: hidden; }
.ap-request-row {
  display: flex; align-items: center; gap: 12px; padding: 12px 14px;
  border-bottom: 1px solid #f5f7fa;
}
.ap-request-row:last-child { border-bottom: none; }
.ap-request-row-col { align-items: flex-start; }
.ap-request-detail { flex: 1; min-width: 0; display: flex; flex-direction: column; }
.ap-request-name { font-weight: 600; font-size: 15px; color: #1f2937; }
.ap-request-text { font-size: 13px; color: #64748b; margin-top: 2px; }
.ap-request-time { font-size: 11px; color: #9aa3b2; margin-top: 2px; }
.ap-request-actions { display: flex; gap: 6px; flex-shrink: 0; }

/* 按钮 */
.ap-btn-mini {
  border: none; border-radius: 10px; padding: 7px 12px; font-size: 13px;
  display: flex; align-items: center; gap: 5px; font-weight: 600;
  flex-shrink: 0;
}
.ap-btn-accept { background: #e6f4ec; color: #0f9d58; }
.ap-btn-reject { background: #ffe9e4; color: #f5573e; }
.ap-btn-primary { background: #e6f0ff; color: #3b82f6; }

/* 群组列表 */
.ap-group-list { display: flex; flex-direction: column; gap: 10px; }
.ap-group-card { background: #fff; border-radius: 14px; overflow: hidden; }
.ap-group-card-body { padding: 14px; }
.ap-group-name { display: flex; align-items: center; gap: 10px; margin-bottom: 8px; }
.ap-group-avatar {
  width: 40px; height: 40px; border-radius: 10px; color: #fff; font-weight: 700; font-size: 18px;
  display: flex; align-items: center; justify-content: center; flex-shrink: 0;
}
.ap-group-name-text { font-weight: 700; font-size: 16px; color: #1f2937; display: flex; align-items: center; gap: 6px; }
.ap-owner { color: #f59e0b; font-size: 14px; }
.ap-group-meta { display: flex; flex-wrap: wrap; gap: 10px; font-size: 12px; color: #64748b; margin-bottom: 6px; }
.ap-group-desc { font-size: 13px; color: #9aa3b2; }
.ap-group-card-actions { display: flex; gap: 8px; padding: 10px 14px; border-top: 1px solid #f5f7fa; }

/* 成员管理 */
.ap-mask {
  position: fixed; inset: 0; z-index: 1600;
  background: rgba(15, 23, 42, 0.4);
  display: flex; align-items: center; justify-content: center;
}
.ap-mask-enter-active, .ap-mask-leave-active { transition: opacity 0.2s ease; }
.ap-mask-enter-from, .ap-mask-leave-to { opacity: 0; }
.ap-dialog {
  width: 86%; max-width: 360px; max-height: 80vh; overflow-y: auto;
  background: #fff; border-radius: 16px; padding: 16px;
  box-shadow: 0 10px 40px rgba(0, 0, 0, 0.2);
}
.ap-members { width: 90%; }
.ap-dialog-head { display: flex; align-items: center; justify-content: space-between; margin-bottom: 12px; }
.ap-dialog-head h3 { margin: 0; font-size: 16px; color: #1f2937; }
.ap-dialog-close { width: 30px; height: 30px; border: none; background: transparent; border-radius: 50%; color: #64748b; }
.ap-dialog-body { margin-bottom: 8px; }
.ap-dialog-foot { display: flex; gap: 10px; justify-content: flex-end; }
.ap-confirm-text { color: #4b5563; font-size: 14px; margin: 0; }
.ap-member-list { list-style: none; margin: 0; padding: 0; }
.ap-member-row { display: flex; align-items: center; gap: 12px; padding: 9px 0; border-bottom: 1px solid #f5f7fa; }
.ap-member-row:last-child { border-bottom: none; }
.ap-member-name { flex: 1; font-size: 14px; color: #1f2937; }

/* 全屏子页（成员管理用） */
.ap-full {
  position: absolute; inset: 0; z-index: 90;
  background: #f6f7f9;
  display: flex; flex-direction: column; overflow: hidden;
}
.ap-full-bar {
  flex: 0 0 auto; height: 50px; display: flex; align-items: center;
  padding: 0 8px; background: #fff; border-bottom: 1px solid #eef2f7;
}
.ap-full-back {
  display: flex; align-items: center; gap: 8px;
  border: none; background: transparent;
  font-size: 15px; font-weight: 600; color: #1f2d3d; padding: 6px 8px;
}
.ap-full-body { flex: 1; min-height: 0; overflow-y: auto; padding: 16px; }

/* 通用确认：底部抽屉式（仿 AppMoments 发布动态） */
.ap-confirm-mask {
  position: fixed; inset: 0; z-index: 300;
  background: rgba(15, 23, 42, 0.5);
  display: flex; align-items: flex-end; justify-content: center;
}
.ap-confirm-sheet {
  width: 100%; max-width: 480px;
  background: #fff;
  border-radius: 16px 16px 0 0;
  padding-bottom: calc(env(safe-area-inset-bottom, 0px) + 4px);
  display: flex; flex-direction: column;
  box-shadow: 0 -6px 30px rgba(15, 23, 42, 0.14);
}
.ap-confirm-head {
  flex: 0 0 auto; display: flex; align-items: center; justify-content: center;
  padding: 14px 16px; position: relative; border-bottom: 1px solid #f1f5f9;
}
.ap-confirm-title { font-size: 16px; font-weight: 700; color: #1f2937; }
.ap-confirm-close {
  position: absolute; right: 10px; top: 8px; border: none; background: transparent;
  font-size: 24px; color: #94a3b8; cursor: pointer; width: 32px; height: 32px;
}
.ap-confirm-body {
  display: flex; flex-direction: column; align-items: center; gap: 10px;
  padding: 28px 24px; text-align: center;
}
.ap-confirm-icon { font-size: 34px; color: #f59e0b; }
.ap-confirm-body .ap-confirm-text {
  color: #4b5563; font-size: 14px; line-height: 1.7; margin: 0; word-break: break-word;
}
.ap-confirm-foot {
  flex: 0 0 auto; display: flex; gap: 10px; padding: 12px 16px; border-top: 1px solid #f1f5f9;
}
.ap-confirm-foot .ap-btn-mini { flex: 1; height: 44px; font-size: 14px; }
.ap-sheet-enter-active, .ap-sheet-leave-active { transition: transform 0.25s ease, opacity 0.2s ease; }
.ap-sheet-enter-from, .ap-sheet-leave-to { opacity: 0; transform: translateY(100%); }
.ap-sheet-enter-to, .ap-sheet-leave-from { transform: translateY(0); }

/* toast */
.ap-toast {
  position: fixed; top: 60px; left: 50%; transform: translateX(-50%);
  padding: 10px 18px; border-radius: 10px; font-size: 13px; color: #fff;
  display: flex; align-items: center; gap: 8px; box-shadow: 0 4px 16px rgba(0,0,0,0.15);
  z-index: 1700;
}
.ap-toast-success { background: #0f9d58; }
.ap-toast-error { background: #f5573e; }
.ap-toast-enter-active { animation: apToastIn 0.25s ease; }
.ap-toast-leave-active { animation: apToastIn 0.25s ease reverse; }
@keyframes apToastIn { from { opacity: 0; transform: translate(-50%, -16px); } to { opacity: 1; transform: translate(-50%, 0); } }
</style>