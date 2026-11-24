<template>
  <div class="sc-layout">
    <!-- 左侧会话列表 -->
    <aside class="sc-sidebar">
      <header class="sc-sidebar-header">
        <div class="sc-title-block">
          <h2>密聊</h2>
          <span class="sc-title-sub">{{ secretStore.sessions.length }} 个会话 · 消息 30 秒后销毁</span>
        </div>
        <button class="sc-icon-btn" :class="{ active: showInfo }" @click="showInfo = !showInfo" title="密聊说明">
          <i class="fas fa-circle-info"></i>
        </button>
      </header>

      <div v-if="showInfo" class="sc-info-tip">
        密聊消息不保存历史，发送 30 秒后自动销毁；从好友聊天或群聊成员头像处发起。
      </div>

      <div class="sc-session-list">
        <button
          v-for="s in secretStore.sessions"
          :key="s.sessionId"
          class="sc-session-item"
          :class="{ active: currentSessionId === s.sessionId }"
          @click="selectSession(s)"
        >
          <span class="sc-avatar sc-avatar-md">
            <img v-if="avatarOf(s)" :src="avatarOf(s)" alt="" @error="onAvatarError(s)" />
            <template v-else>{{ initialOf(s.peerNickname || s.peer) }}</template>
          </span>
          <span class="sc-session-body">
            <span class="sc-session-row">
              <span class="sc-session-name">{{ s.peerNickname || s.peer }}</span>
              <span class="sc-session-time">{{ formatTime(s.time) }}</span>
            </span>
            <span class="sc-session-row">
              <span class="sc-session-hint">密聊中 · 阅后即焚</span>
              <span class="sc-end-btn" role="button" title="断开会话" @click.stop="endSession(s)">
                <i class="fas fa-xmark"></i>
              </span>
            </span>
          </span>
        </button>

        <div v-if="secretStore.sessions.length === 0" class="sc-empty-list">
          <span class="sc-empty-icon"><i class="fas fa-lock"></i></span>
          <p>暂无密聊会话</p>
          <span class="sc-empty-sub">在好友聊天或群聊中点击头像发起</span>
        </div>
      </div>
    </aside>

    <!-- 右侧聊天区 -->
    <main class="sc-chat-area">
      <div v-if="!currentSession" class="sc-chat-empty">
        <span class="sc-empty-icon lg"><i class="fas fa-lock"></i></span>
        <h3>私密对话</h3>
        <p>消息阅后即焚、不留历史</p>
      </div>

      <div v-else class="sc-chat-window">
        <header class="sc-chat-header">
          <div class="sc-header-left">
            <span class="sc-avatar sc-avatar-sm">
              <img v-if="avatarOf(currentSession)" :src="avatarOf(currentSession)" alt="" @error="onAvatarError(currentSession)" />
              <template v-else>{{ initialOf(currentSession.peerNickname || currentSession.peer) }}</template>
            </span>
            <div class="sc-header-info">
              <div class="sc-header-name">{{ currentSession.peerNickname || currentSession.peer }}</div>
              <div class="sc-header-status"><span class="sc-status-dot"></span> 密聊中</div>
            </div>
          </div>
          <button class="sc-ghost-btn" @click="endSession(currentSession)">
            <i class="fas fa-xmark"></i> 结束会话
          </button>
        </header>

        <div class="sc-message-list" ref="messageListRef">
          <div v-if="messages.length === 0" class="sc-no-messages">
            <i class="fas fa-hourglass-half"></i>
            <span>发送的消息 30 秒后自动消失</span>
          </div>

          <div
            v-for="msg in messages"
            :key="msg.id"
            class="sc-message-wrapper"
            :class="msg.mine ? 'sent' : 'received'"
          >
            <span class="sc-avatar sc-avatar-xs">
              <template v-if="msg.mine">
                <img v-if="myAvatar" :src="myAvatar" alt="" @error="myAvatar = ''" />
                <template v-else>{{ initialOf(currentUser) }}</template>
              </template>
              <template v-else>
                <img v-if="avatarOf(currentSession)" :src="avatarOf(currentSession)" alt="" @error="onAvatarError(currentSession)" />
                <template v-else>{{ initialOf(currentSession.peerNickname || currentSession.peer) }}</template>
              </template>
            </span>
            <div class="sc-message-main">
              <div class="sc-message-bubble" :class="msg.mine ? 'sent' : 'received'">{{ msg.content }}</div>
              <span class="sc-burn-countdown" :class="{ urgent: msg.remaining <= 5 }">
                <i class="fas fa-fire"></i> {{ msg.remaining }}s 后销毁
              </span>
            </div>
          </div>
        </div>

        <div class="sc-composer">
          <textarea
            v-model="draft"
            class="sc-input"
            placeholder="输入密聊内容，消息不保存历史…"
            rows="1"
            @keydown.enter.exact.prevent="sendMessage"
          ></textarea>
          <button class="sc-send-btn" :disabled="!draft.trim()" @click="sendMessage" title="发送（Enter）">
            <i class="fas fa-paper-plane"></i>
          </button>
        </div>
      </div>
    </main>
  </div>
</template>

<script setup>
import { computed, ref, reactive, onMounted, onUnmounted, nextTick, inject, watch } from 'vue'
import { useSecretChatStore } from '@/stores/secretChat.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { avatarUrl } from '@/js/common/asset-url.js'
import { api } from '@/js/common/api-client.js'

const secretStore = useSecretChatStore()
const currentUser = ref('')
const secretTargetUser = inject('secretTargetUser', null)

const currentSessionId = ref(null)
const showInfo = ref(false)
const draft = ref('')
const messageListRef = ref(null)

/** 头像加载失败的用户集合：避免裂图反复请求，直接回落首字头像 */
const brokenAvatars = reactive({})
/** 自己的头像（用于右侧发送方向），登录后拉一次 */
const myAvatar = ref('')

async function loadMyAvatar() {
  if (!currentUser.value) return
  try {
    const res = await api.get(`/profile/by-username?username=${encodeURIComponent(currentUser.value)}`)
    if (res.ok) {
      const profile = await res.json()
      if (profile.avatar && profile.avatar !== 'default_avatar.png') {
        myAvatar.value = avatarUrl(profile.avatar)
      }
    }
  } catch (e) { /* 拿不到就用首字头像 */ }
}

/** 消息仅存内存，每条带 30 秒倒计时，到点从界面移除（对齐服务端删除） */
const messages = ref([])
let sweepTimer = null

const currentSession = computed(() =>
  secretStore.sessions.find(s => s.sessionId === currentSessionId.value) || null
)

function avatarOf(session) {
  if (!session || !session.peerAvatar) return ''
  if (brokenAvatars[session.peer]) return ''
  return avatarUrl(session.peerAvatar)
}

function onAvatarError(session) {
  if (session && session.peer) brokenAvatars[session.peer] = true
}

/** 无头像时的占位字：昵称首字（按码点取，emoji 不会被截断） */
function initialOf(name) {
  return Array.from(name || '?')[0].toUpperCase()
}

function formatTime(ts) {
  if (!ts) return ''
  const d = new Date(ts)
  const now = new Date()
  if (d.toDateString() === now.toDateString()) {
    return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  }
  return `${d.getMonth() + 1}/${d.getDate()}`
}

function selectSession(s) {
  currentSessionId.value = s.sessionId
  refreshMessages()
}

/** 从 store 的内存缓存刷新当前会话消息（只含未到期的） */
function refreshMessages() {
  if (!currentSessionId.value) {
    messages.value = []
    return
  }
  messages.value = secretStore.messagesOf(currentSessionId.value).map(m => ({
    id: m.id,
    sessionId: m.sessionId,
    sender: m.sender,
    content: m.content,
    mine: m.sender === currentUser.value,
    expiresAt: m.expiresAt,
    remaining: Math.max(0, Math.ceil((m.expiresAt - Date.now()) / 1000))
  }))
  nextTick(() => {
    if (messageListRef.value) messageListRef.value.scrollTop = messageListRef.value.scrollHeight
  })
}

function addMessage(frame) {
  // 自动切到收到消息的会话（store 已缓存内容，refreshMessages 会取到）
  const mine = frame.sender === currentUser.value
  if (!mine && currentSessionId.value !== frame.sessionId) {
    currentSessionId.value = frame.sessionId
  }
  refreshMessages()
}

function sendMessage() {
  const content = draft.value.trim()
  if (!content || !currentSessionId.value) return
  const clientId = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
  const ok = secretStore.sendMessage(currentSessionId.value, content, clientId)
  if (!ok) {
    alert('密聊连接已断开，请稍后重试')
    return
  }
  // 本地不预先插入：等服务端回推 secret_message 帧再上屏，保证与销毁计时一致
  draft.value = ''
}

function endSession(s) {
  if (!s) return
  secretStore.endChat(s.sessionId)
  messages.value = messages.value.filter(m => m.sessionId !== s.sessionId)
  if (currentSessionId.value === s.sessionId) currentSessionId.value = null
}

/** 处理从好友/群聊头像菜单跳转过来的发起请求 */
function tryStartFromTarget() {
  const target = secretTargetUser && secretTargetUser.value
  if (!target) return
  const clientId = `${Date.now()}-${Math.random().toString(36).slice(2, 8)}`
  const ok = secretStore.startChat(target, clientId)
  secretTargetUser.value = null
  if (!ok) {
    alert('密聊功能已关闭，请先在系统设置中开启接收密聊')
    return
  }
  // 结果（成功建会话 / 被拒）由后续 session_started 或 error 帧驱动
  currentSessionId.value = null
}

let unwatchMessages = null
let unwatchError = null
let unwatchSessions = null

/** 密聊防截屏只在密聊页面生效：进入按设置开启，离开立即恢复 */
async function applyAntiCapture() {
  try {
    const settings = await window.electronAPI?.getSettings?.()
    await window.electronAPI?.setContentProtection?.(!!(settings && settings.secretChatAntiCapture))
  } catch (e) { /* 平台不支持则忽略 */ }
}

function disableAntiCapture() {
  try { window.electronAPI?.setContentProtection?.(false) } catch (e) { /* ignore */ }
}

onMounted(() => {
  try {
    const payload = JSON.parse(atob(getAccessToken().split('.')[1]))
    currentUser.value = payload.sub || ''
  } catch (e) { /* ignore */ }

  loadMyAvatar()
  secretStore.setInSecretChat(true)
  secretStore.initWebSocket()
  tryStartFromTarget()
  applyAntiCapture()

  unwatchMessages = watch(
    () => secretStore.lastMessageFrame,
    (frame) => { if (frame) addMessage(frame) }
  )
  // 发起失败等错误统一在这里提示（含 WSS 稍后才连上的场景）
  unwatchError = watch(
    () => secretStore.lastError,
    () => {
      const err = secretStore.consumeError()
      if (err) alert(err)
    }
  )
  // 会话列表首次到达（或被对端发起）时，自动选中第一个会话
  unwatchSessions = watch(
    () => secretStore.sessions.length,
    () => {
      if (!currentSessionId.value && secretStore.sessions.length) {
        currentSessionId.value = secretStore.sessions[0].sessionId
        refreshMessages()
      }
    },
    { immediate: true }
  )
  // 每秒刷新倒计时与销毁到期的消息（store 内存缓存是唯一事实源）
  sweepTimer = setInterval(() => refreshMessages(), 1000)
})

onUnmounted(() => {
  secretStore.setInSecretChat(false)
  secretStore.clearPendingStart()
  disableAntiCapture()
  if (unwatchMessages) unwatchMessages()
  if (unwatchError) unwatchError()
  if (unwatchSessions) unwatchSessions()
  if (sweepTimer) clearInterval(sweepTimer)
  messages.value = []
})
</script>

<style scoped>
/* ============ 整体：简约白 ============ */
.sc-layout {
  display: flex;
  width: 100%;
  height: 100%;
  background: #fff;
  overflow: hidden;
}

/* ============ 左侧会话列表 ============ */
.sc-sidebar {
  width: 300px;
  min-width: 300px;
  display: flex;
  flex-direction: column;
  background: #fff;
  border-right: 1px solid #f0f0f0;
}

.sc-sidebar-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  padding: 20px 18px 14px;
}

.sc-title-block h2 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
  color: #111;
  letter-spacing: 0.2px;
}

.sc-title-sub {
  display: block;
  margin-top: 4px;
  font-size: 12px;
  color: #9aa0a8;
}

.sc-icon-btn {
  border: none;
  background: transparent;
  color: #9aa0a8;
  cursor: pointer;
  width: 28px;
  height: 28px;
  border-radius: 8px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background 0.15s, color 0.15s;
}
.sc-icon-btn:hover,
.sc-icon-btn.active { background: #f5f6f8; color: #2f6fed; }

.sc-info-tip {
  margin: 0 18px 12px;
  padding: 10px 12px;
  background: #f7f9fc;
  color: #5a6270;
  font-size: 12px;
  line-height: 1.7;
  border-radius: 10px;
}

.sc-session-list {
  flex: 1;
  overflow-y: auto;
  padding: 4px 8px 12px;
}

.sc-session-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 11px;
  padding: 10px;
  border: none;
  background: transparent;
  border-radius: 10px;
  cursor: pointer;
  text-align: left;
  font-family: inherit;
  font-size: inherit;
  color: inherit;
  transition: background 0.15s;
}
.sc-session-item:hover { background: #f7f8fa; }
.sc-session-item.active { background: #f0f5ff; }

.sc-session-body { flex: 1; min-width: 0; display: block; }
.sc-session-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.sc-session-name {
  font-size: 14px;
  font-weight: 500;
  color: #1f2329;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sc-session-time { font-size: 11px; color: #b0b5bd; flex-shrink: 0; }
.sc-session-hint { font-size: 12px; color: #9aa0a8; }

.sc-end-btn {
  width: 20px;
  height: 20px;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #c4c9d0;
  font-size: 11px;
  opacity: 0;
  transition: opacity 0.15s, background 0.15s, color 0.15s;
}
.sc-session-item:hover .sc-end-btn { opacity: 1; }
.sc-end-btn:hover { background: #fdecec; color: #e24b4a; }

/* ============ 头像 ============ */
.sc-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  border-radius: 50%;
  overflow: hidden;
  flex-shrink: 0;
  background: #eef2f8;
  color: #5b6a86;
  font-size: 14px;
  font-weight: 600;
  user-select: none;
}
.sc-avatar img { width: 100%; height: 100%; object-fit: cover; display: block; }
.sc-avatar-md { width: 40px; height: 40px; }
.sc-avatar-sm { width: 36px; height: 36px; font-size: 13px; }
.sc-avatar-xs { width: 28px; height: 28px; font-size: 12px; }

/* ============ 空状态 ============ */
.sc-empty-list {
  padding: 56px 20px;
  text-align: center;
  color: #9aa0a8;
}
.sc-empty-icon {
  width: 46px;
  height: 46px;
  margin: 0 auto;
  border-radius: 50%;
  background: #f5f6f8;
  color: #b6bcc6;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
}
.sc-empty-icon.lg { width: 64px; height: 64px; font-size: 24px; }
.sc-empty-list p { margin: 14px 0 4px; color: #5a6270; font-size: 14px; }
.sc-empty-sub { font-size: 12px; color: #a8aeb8; }

/* ============ 右侧聊天区 ============ */
.sc-chat-area {
  flex: 1;
  display: flex;
  flex-direction: column;
  background: #fff;
  min-width: 0;
}

.sc-chat-empty {
  margin: auto;
  text-align: center;
  color: #a8aeb8;
  padding: 40px;
}
.sc-chat-empty h3 { margin: 18px 0 6px; color: #1f2329; font-size: 16px; font-weight: 600; }
.sc-chat-empty p { margin: 0; font-size: 13px; color: #9aa0a8; }

.sc-chat-window { display: flex; flex-direction: column; height: 100%; min-height: 0; }

.sc-chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 22px;
  border-bottom: 1px solid #f0f0f0;
  background: #fff;
}
.sc-header-left { display: flex; align-items: center; gap: 11px; min-width: 0; }
.sc-header-info { min-width: 0; }
.sc-header-name {
  font-size: 15px;
  font-weight: 600;
  color: #1f2329;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.sc-header-status {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 2px;
  font-size: 12px;
  color: #9aa0a8;
}
.sc-status-dot { width: 6px; height: 6px; border-radius: 50%; background: #2fbf71; }

.sc-ghost-btn {
  border: 1px solid #e8eaee;
  background: #fff;
  color: #5a6270;
  font-size: 12px;
  padding: 7px 12px;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.15s;
  flex-shrink: 0;
}
.sc-ghost-btn:hover { border-color: #f0c9c9; color: #e24b4a; background: #fdf7f7; }

/* ============ 消息区 ============ */
.sc-message-list {
  flex: 1;
  overflow-y: auto;
  padding: 22px 22px 8px;
  background: #fff;
}

.sc-no-messages {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  margin-top: 60px;
  color: #b6bcc6;
  font-size: 12px;
}
.sc-no-messages i { font-size: 18px; color: #d2d7de; }

.sc-message-wrapper {
  display: flex;
  align-items: flex-start;
  gap: 9px;
  margin-bottom: 18px;
}
.sc-message-wrapper.sent { flex-direction: row-reverse; }

.sc-message-main { display: flex; flex-direction: column; max-width: 68%; min-width: 0; }
.sc-message-wrapper.sent .sc-message-main { align-items: flex-end; }

.sc-message-bubble {
  padding: 10px 14px;
  font-size: 14px;
  line-height: 1.65;
  word-break: break-word;
  white-space: pre-wrap;
  border-radius: 12px;
}
.sc-message-bubble.received {
  background: #f5f6f8;
  color: #1f2329;
  border-top-left-radius: 4px;
}
.sc-message-bubble.sent {
  background: #2f6fed;
  color: #fff;
  border-top-right-radius: 4px;
}

.sc-burn-countdown {
  margin-top: 6px;
  font-size: 11px;
  color: #b0b5bd;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}
.sc-burn-countdown.urgent { color: #e24b4a; }

/* ============ 输入区 ============ */
.sc-composer {
  display: flex;
  align-items: flex-end;
  gap: 10px;
  padding: 14px 22px 18px;
  border-top: 1px solid #f0f0f0;
  background: #fff;
}
.sc-input {
  flex: 1;
  resize: none;
  max-height: 120px;
  border: 1px solid #e8eaee;
  background: #fbfcfd;
  border-radius: 12px;
  padding: 11px 14px;
  font-size: 14px;
  line-height: 1.6;
  font-family: inherit;
  color: #1f2329;
  transition: border-color 0.15s, background 0.15s;
}
.sc-input:focus {
  outline: none;
  border-color: #c9d8f7;
  background: #fff;
}
.sc-input::placeholder { color: #b0b5bd; }

.sc-send-btn {
  width: 40px;
  height: 40px;
  border: none;
  border-radius: 12px;
  background: #2f6fed;
  color: #fff;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: background 0.15s;
  flex-shrink: 0;
}
.sc-send-btn:hover:not(:disabled) { background: #1f5fdd; }
.sc-send-btn:disabled { background: #e8eaee; color: #b6bcc6; cursor: not-allowed; }
</style>
