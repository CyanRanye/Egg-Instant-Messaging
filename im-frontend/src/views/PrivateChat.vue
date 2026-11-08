<template>
  <div class="pc-layout">
    <!-- 左侧会话列表 -->
    <aside class="pc-sidebar">
      <div class="pc-sidebar-top">
        <div class="pc-sidebar-header">
          <div class="pc-title-block">
            <h2>私聊消息</h2>
            <span class="pc-title-sub">好友聊天</span>
          </div>
          <div class="pc-header-actions">
            <button
              v-if="hasAnyUnread"
              class="pc-icon-btn"
              @click="markAllConversationsAsRead"
              title="一键已读"
            >
              <i class="fas fa-check-double"></i>
            </button>
            <button class="pc-icon-btn" :class="{ active: soundEnabled }" @click="toggleSoundPanel" title="消息通知">
              <i :class="soundEnabled ? 'fas fa-volume-up' : 'fas fa-volume-mute'"></i>
            </button>
          </div>
        </div>
        <div class="pc-search-box">
          <i class="fas fa-search pc-search-icon"></i>
          <input
            v-model="searchKeyword"
            type="text"
            placeholder="搜索好友..."
            autocomplete="off"
          />
        </div>
      </div>

      <div class="pc-contact-list" @scroll="onContactListScroll">
        <div
          v-for="contact in sortedContacts"
          :key="contact.username"
          class="pc-contact-item"
          :class="{ active: currentContact === contact.username }"
          @click="selectContact(contact)"
        >
          <div class="pc-contact-avatar" :style="getAvatarStyle(contact.username)">
            <template v-if="!avatarCache[contact.username]">
              {{ getContactInitial(contact) }}
            </template>
          </div>
          <div class="pc-contact-body">
            <div class="pc-contact-row">
              <span class="pc-contact-name">{{ contact.nickname || contact.username }}</span>
              <span class="pc-contact-time">{{ contact.lastMessageTime || '' }}</span>
            </div>
            <div class="pc-contact-row">
              <span class="pc-contact-preview">{{ contact.lastMessage || '暂无消息' }}</span>
              <span
                v-if="unreadCounts[contact.username] > 0"
                class="pc-unread-badge"
              >{{ unreadCounts[contact.username] > 99 ? '99+' : unreadCounts[contact.username] }}</span>
            </div>
          </div>
        </div>
        <div v-if="contactsLoading" class="pc-list-hint">
          <i class="fas fa-spinner fa-spin"></i> 加载中...
        </div>
        <div v-else-if="filteredContacts.length === 0" class="pc-empty-list">
          <i class="fas fa-user-friends"></i>
          <p>{{ searchKeyword ? '未找到匹配的联系人' : '暂无好友' }}</p>
        </div>
        <div v-if="contactsLoadingMore" class="pc-list-hint">
          <i class="fas fa-spinner fa-spin"></i> 加载更多...
        </div>
        <div
          v-else-if="contactsHasMore && !contactsLoading"
          class="pc-list-hint pc-list-more"
          @click="loadMoreContacts"
        >
          加载更多
        </div>
      </div>

      <div v-if="soundPanelVisible" class="pc-sound-panel" @click.stop>
        <div class="pc-sound-panel-header">
          <span>消息通知声音</span>
          <button class="pc-icon-btn-sm" @click="soundPanelVisible = false">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="pc-sound-options">
          <label
            v-for="option in soundOptions"
            :key="option.value"
            class="pc-sound-option"
            :class="{ selected: soundSetting === option.value }"
          >
            <input
              type="radio"
              :value="option.value"
              v-model="soundSetting"
              @change="onSoundChange"
            />
            <span class="pc-sound-label">{{ option.label }}</span>
            <button
              v-if="option.value !== 'off'"
              class="pc-preview-btn"
              @click.prevent="previewSound(option.value)"
              title="试听"
            >
              <i class="fas fa-play"></i>
            </button>
          </label>
        </div>
      </div>
    </aside>

    <!-- 右侧聊天区 -->
    <main class="pc-chat-area">
      <div v-if="!currentContact" class="pc-chat-empty">
        <div class="pc-empty-icon">
          <i class="fas fa-comments"></i>
        </div>
        <h3>在线聊天</h3>
        <p>选择一位好友开始私聊</p>
      </div>

      <div v-else class="pc-chat-window">
        <header class="pc-chat-header">
          <div class="pc-chat-header-left">
            <div class="pc-contact-avatar pc-avatar-sm" :style="getAvatarStyle(currentContact)">
              <template v-if="!avatarCache[currentContact]">
                {{ getContactInitial(currentContact) }}
              </template>
            </div>
            <div class="pc-chat-header-info">
              <div class="pc-chat-header-name">{{ contactName(currentContact) }}</div>
              <div class="pc-chat-header-status" :class="{ online: currentContactOnline }">
                <span class="pc-status-dot" :class="currentContactOnline ? 'online' : 'offline'"></span>
                {{ currentContactOnline ? '在线' : '离线' }}
              </div>
            </div>
          </div>
          <div class="pc-chat-header-right">
            <div v-if="isTyping" class="pc-typing-hint">
              <span class="pc-typing-dots">
                <span></span><span></span><span></span>
              </span>
              对方正在输入...
            </div>
          </div>
        </header>

        <div class="pc-message-list" ref="chatMessagesRef" @scroll="handleScroll">
          <div v-if="isLoadingMore" class="pc-loading-hint">
            <i class="fas fa-spinner fa-spin"></i> 加载历史消息...
          </div>
          <div v-if="isLoading" class="pc-loading-hint">
            <i class="fas fa-spinner fa-spin"></i> 加载中...
          </div>

          <template v-for="(msg, index) in messages" :key="msg.id || index">
            <div v-if="msg.type === 'divider'" class="pc-date-divider">
              <span>{{ msg.text }}</span>
            </div>
            <div
              v-else
              class="pc-message-wrapper"
              :class="msg.type"
            >
              <div class="pc-avatar-spacer">
                <div class="pc-contact-avatar pc-avatar-xs" :style="getAvatarStyle(msg.type === 'sent' ? currentUser : (msg.sender || currentContact))">
                  <template v-if="!avatarCache[msg.type === 'sent' ? currentUser : (msg.sender || currentContact)]">
                    {{ getContactInitial(msg.type === 'sent' ? currentUser : (msg.sender || currentContact)) }}
                  </template>
                </div>
              </div>

              <div v-if="msg.ipRegion" class="pc-message-ip-region">IP属地：{{ msg.ipRegion }}</div>

              <div
                class="pc-message-bubble"
                :class="{
                  sent: msg.type === 'sent',
                  received: msg.type === 'received',
                  recalled: msg.recalled,
                  'pc-bubble-voice': !!msg.voiceUrl && !msg.recalled,
                  'pc-bubble-media': !!(msg.imageUrl || msg.videoUrl) && !msg.recalled
                }"
              >
                <template v-if="msg.recalled">
                  <div class="pc-recalled-content">
                    <i class="fas fa-ban"></i>
                    {{ msg.recalledText }}
                  </div>
                </template>
                <template v-else>
                  <div
                    v-if="msg.voiceUrl"
                    class="pc-voice-msg"
                    :class="{ sent: msg.type === 'sent', playing: playingVoiceId === msg.id }"
                    :style="voiceBubbleStyle(msg)"
                    @click.stop="toggleVoicePlay(msg)"
                    :title="playingVoiceId === msg.id ? '点击暂停' : '点击播放'"
                  >
                    <span class="pc-voice-play">
                      <i
                        class="pc-voice-msg-icon"
                        :class="playingVoiceId === msg.id ? 'fas fa-pause' : 'fas fa-play'"
                      ></i>
                    </span>
                    <span class="pc-voice-msg-bars">
                      <span v-for="n in 5" :key="n" class="pc-voice-msg-bar"></span>
                    </span>
                    <span class="pc-voice-msg-duration">{{ msg.voiceDuration || 1 }}″</span>
                  </div>
                  <div v-if="msg.imageUrl" class="pc-image-container">
                    <img
                      :src="msg.imageUrl"
                      class="pc-message-image"
                      @load="onImageLoad($event, msg)"
                      @error="onImageError($event, msg)"
                      @click.stop="imagePreviewUrl = msg.imageUrl"
                      alt="图片消息"
                    />
                    <div v-if="msg.imageLoading" class="pc-image-loading">
                      <i class="fas fa-spinner fa-spin"></i>
                    </div>
                  </div>
                  <div v-if="msg.videoUrl" class="pc-video-container">
                    <video
                      :src="msg.videoUrl"
                      class="pc-message-video"
                      controls
                      preload="metadata"
                      playsinline
                    ></video>
                    <span class="pc-media-tag"><i class="fas fa-video"></i> 视频</span>
                  </div>
                  <div v-if="msg.content" class="pc-message-text" v-html="msg.content"></div>
                  <div class="pc-message-meta">
                    <span class="pc-message-time">{{ msg.time }}</span>
                    <span
                      v-if="msg.type === 'sent' && msg.sendState === 'failed'"
                      class="pc-message-status"
                    >
                      <button
                        class="pc-retry-btn"
                        :title="msg.failReason || '发送失败，点击重试'"
                        @click.stop="retryMessage(msg)"
                      >
                        <i class="fas fa-exclamation-circle"></i> 发送失败，重试
                      </button>
                    </span>
                  </div>
                </template>
              </div>
              <button
                v-if="msg.type === 'sent' && !msg.recalled && canRecall(msg)"
                class="pc-recall-btn"
                @click.stop="recallMessage(msg)"
                title="撤回消息"
              >
                <i class="fas fa-undo-alt"></i>
              </button>
            </div>
          </template>
        </div>

        <footer class="pc-input-area">
          <div class="pc-composer">
            <div class="pc-input-toolbar">
              <button class="pc-toolbar-btn" @click="triggerFileInput" title="发送图片">
                <i class="fas fa-image"></i>
              </button>
              <button class="pc-toolbar-btn" @click="triggerVideoInput" title="发送视频（仅 MP4）">
                <i class="fas fa-video"></i>
              </button>
              <button
                class="pc-toolbar-btn pc-toolbar-ai"
                @click="openAssistant"
                title="对话小助手：不知道该怎么回？让 AI 给点建议"
              >
                <i class="fas fa-wand-magic-sparkles"></i>
              </button>
            </div>
            <div class="pc-input-row">
              <textarea
                v-model="messageText"
                maxlength="2000"
                class="pc-input-field"
                placeholder="输入消息..."
                rows="1"
                @keydown="handleKeydown"
                @input="onInputChange"
                ref="messageInputRef"
              ></textarea>
              <button
                v-if="voiceSupported"
                class="pc-voice-btn"
                :class="{ 'pc-voice-active': isRecording }"
                @pointerdown.prevent="onMicPointerDown"
                @pointerup.prevent="onMicPointerUp"
                @pointermove="onMicPointerMove"
                @pointercancel="onMicPointerCancel"
                @contextmenu.prevent
                :title="isRecording ? (willCancelVoice ? '松开取消' : '松手发送') : '按住说话'"
              >
                <i class="fas fa-microphone"></i>
              </button>
              <button
                class="pc-send-btn"
                :disabled="!messageText.trim()"
                @click="sendMessage"
                title="发送"
              >
                <i class="fas fa-paper-plane"></i>
              </button>
            </div>
          </div>
          <transition name="pc-voice-fade">
            <div v-if="isRecording || isEncodingVoice" class="pc-voice-overlay">
              <div class="pc-voice-wave">
                <span
                  v-for="n in 20"
                  :key="n"
                  class="pc-wave-bar"
                  :class="{ 'is-live': isRecording }"
                  :style="isRecording ? liveBarStyle(n) : { animationDelay: (n * 0.05) + 's' }"
                ></span>
              </div>
              <div class="pc-voice-text">
                <span v-if="isEncodingVoice" class="pc-voice-hint">
                  <i class="fas fa-spinner fa-spin"></i>
                  正在发送语音…
                </span>
                <span v-else class="pc-voice-hint pc-voice-timer">
                  <i class="fas fa-circle pc-rec-dot"></i>
                  {{ voiceElapsedText }} / 1:00
                </span>
              </div>
              <div class="pc-voice-progress" :class="{ urgent: voiceProgressPercent > 83 }">
                <div class="pc-voice-progress-bar" :style="{ width: voiceProgressPercent + '%' }"></div>
              </div>
              <div class="pc-voice-tip" :class="{ cancel: willCancelVoice }">
                {{ willCancelVoice ? '松开手指，取消发送' : '上滑取消 · 松手发送' }}
              </div>
            </div>
          </transition>
          <input
            type="file"
            ref="fileInputRef"
            style="display: none"
            accept="image/*,.zip"
            @change="handleFileSelect"
          />
          <input
            type="file"
            ref="videoInputRef"
            style="display: none"
            accept="video/mp4,.mp4"
            @change="handleVideoSelect"
          />
        </footer>
      </div>
    </main>

    <transition name="pc-toast">
      <div v-if="errorMessage" class="pc-error-toast">
        <i class="fas fa-exclamation-circle"></i>
        {{ errorMessage }}
      </div>
    </transition>

    <!-- 对话小助手：独立组件，内部 Teleport 到 body，与私聊布局零耦合。
         key 绑定当前会话：换好友时强制重建，避免上一个会话的建议残留在弹窗里 -->
    <ReplyAssistant
      :key="currentContact || 'none'"
      variant="private"
      :visible="assistantVisible"
      :snapshot="assistantSnapshot"
      :context-name="currentContact || ''"
      @close="closeAssistant"
      @insert="insertSuggestion"
    />

    <!-- 统一图片查看器：点击聊天图片在应用内预览，避免打开 Electron 原生窗口 -->
    <ImageViewer v-model="imagePreviewUrl" />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick, reactive, inject, watch } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'
import { useMessagePopupStore } from '@/stores/messagePopup.js'
import { useVoiceRecorder, isVoiceRecordSupported, MAX_VOICE_SECONDS } from '@/composables/useVoiceRecorder.js'
import { useScrollPagedList, watchDebounced, DEFAULT_PAGE_SIZE } from '@/js/common/use-scroll-paged-list.js'
import { buildAssistSnapshot } from '@/composables/useAiAssist.js'
import ReplyAssistant from '@/components/ReplyAssistant.vue'
import ImageViewer from '@/components/ImageViewer.vue'
import { attachHeartbeat } from '../utils/wsHeartbeat'
import { buildWsUrl } from '../js/common/ws-url.js'

const API_BASE_URL = window.location.origin.replace(/^http:/, 'https:')

const searchKeyword = ref('')
const currentContact = ref(null)
const currentContactId = ref(null)
const currentUserId = ref(null)
const currentContactOnline = ref(false)
const messages = ref([])
const messageText = ref('')
const isTyping = ref(false)
const errorMessage = ref('')
const isLoading = ref(false)
const isLoadingMore = ref(false)
const chatMessagesRef = ref(null)
const fileInputRef = ref(null)
const videoInputRef = ref(null)

/** 聊天视频上限：与后端 FileUploadService 保持一致（100MB） */
const MAX_CHAT_VIDEO_SIZE = 100 * 1024 * 1024

// 对话小助手弹窗开关；真正的流式请求由 ReplyAssistant 组件内部持有，
// 这里只负责「什么时候允许它存在」
const assistantVisible = ref(false)
const messageInputRef = ref(null)
// 图片查看器当前预览地址，空字符串表示关闭
const imagePreviewUrl = ref('')

// ---- 语音消息：按住说话 → 浏览器内编码 mp3 → 统一上传 → WS 发送 ----
const voiceSupported = isVoiceRecordSupported()

const { recording: isRecording, encoding: isEncodingVoice, elapsed: voiceElapsed, level: voiceLevel,
  start: startVoiceRecording, stop: stopVoiceRecording, cancel: cancelVoiceRecording,
  dispose: disposeVoiceRecorder } = useVoiceRecorder({
  maxSeconds: MAX_VOICE_SECONDS,
  // 到 60 秒强制切断：由这里直接走"停止并发送"，和微信一致
  onAutoStop: () => { finishVoiceRecording({ auto: true }) }
})

const willCancelVoice = ref(false)
const voiceElapsedText = computed(() => {
  const total = Math.min(MAX_VOICE_SECONDS, Math.floor(voiceElapsed.value))
  return `0:${String(total).padStart(2, '0')}`
})
const voiceProgressPercent = computed(() =>
  Math.min(100, (voiceElapsed.value / MAX_VOICE_SECONDS) * 100))

/** 波形柱：实时音量驱动，越响越高 */
function liveBarStyle(index) {
  const variations = [0.45, 0.75, 1, 0.6, 0.9, 0.5, 0.85, 0.65]
  const factor = variations[index % variations.length]
  const height = 5 + Math.round(30 * voiceLevel.value * factor) + Math.round(3 * factor)
  return { height: `${height}px`, opacity: 0.5 + voiceLevel.value * 0.5 }
}

let voicePointerStartY = 0
let voicePointerId = null
/** 手指/鼠标是否还按在麦克风上（getUserMedia 是异步的，可能松手比授权更快） */
let micPressActive = false

/** 录音期间保持按住状态：指针移出按钮后仍能收到 up 事件 */
function onMicPointerDown(event) {
  if (isRecording.value || isEncodingVoice.value || !currentContact.value) return
  voicePointerStartY = event.clientY
  voicePointerId = event.pointerId
  micPressActive = true
  willCancelVoice.value = false
  try {
    event.currentTarget.setPointerCapture?.(event.pointerId)
  } catch (e) { /* 部分浏览器不支持，忽略 */ }

  startVoiceRecording().then(() => {
    // 授权弹窗还没点完就松手了：直接丢弃，避免"录音永不停止"
    if (!micPressActive) cancelVoiceRecording()
  }).catch((error) => {
    micPressActive = false
    willCancelVoice.value = false
    showError(error.message || '无法开始录音')
  })
}

function onMicPointerMove(event) {
  if (!isRecording.value) return
  if (voicePointerId != null && event.pointerId !== voicePointerId) return
  // 上滑超过 60px 视为取消（微信的交互）
  willCancelVoice.value = voicePointerStartY - event.clientY > 60
}

async function onMicPointerUp(event) {
  if (voicePointerId != null && event.pointerId !== voicePointerId) return
  voicePointerId = null
  micPressActive = false
  if (!isRecording.value) return
  if (willCancelVoice.value) {
    willCancelVoice.value = false
    cancelVoiceRecording()
    return
  }
  await finishVoiceRecording({})
}

function onMicPointerCancel() {
  voicePointerId = null
  micPressActive = false
  willCancelVoice.value = false
  if (isRecording.value) cancelVoiceRecording()
}

/**
 * 停止录音 → 编码 mp3 → 上传 chat-mp3/ → 发 WS。
 * auto=true 表示是 60 秒上限触发的，此时不等用户松手。
 */
async function finishVoiceRecording({ auto = false } = {}) {
  if (!currentContact.value) return
  let result = null
  try {
    result = await stopVoiceRecording()
  } catch (error) {
    showError(error.message || '语音处理失败')
    return
  } finally {
    willCancelVoice.value = false
    if (auto) voicePointerId = null
  }
  if (!result || !result.blob) {
    if (result && result.tooShort) showError('说话时间太短')
    return
  }

  const duration = Math.max(1, Math.min(MAX_VOICE_SECONDS, result.duration))
  try {
    const uploaded = await uploadChatVoice(result.blob)
    const messageId = Date.now()
    const timestamp = new Date().toISOString()
    const rawPayload = {
      type: 'message',
      receiver: currentContact.value,
      senderId: currentUserId.value,
      receiverId: currentContactId.value,
      content: '',
      tp: uploaded.path,
      msgType: 3,
      voiceDuration: duration,
      id: messageId,
      time: timestamp
    }

    sendSocketMessage(rawPayload)
    addMessageToView(currentUser, '', timestamp, messageId, uploaded.path, '', {
      rawPayload,
      msgType: 3,
      voiceDuration: duration
    })
    updateContactLastMessage(currentContact.value, '', timestamp, false, 3)
    scrollToBottom()
  } catch (error) {
    console.error('语音上传失败:', error)
    showError(error.message || '语音发送失败')
  }
}

async function uploadChatVoice(blob) {
  const fileName = `voice_${Date.now()}.mp3`
  const file = new File([blob], fileName, { type: 'audio/mpeg' })
  const formData = new FormData()
  formData.append('file', file)
  const response = await api.post('/v1/files/upload-chat-voice', formData)
  const result = await response.json().catch(() => ({}))
  if (!response.ok || !result.success) {
    throw new Error(result.error || '语音上传失败')
  }
  return { path: sanitize(result.path) }
}

// ---- 语音播放：同一时刻只播一条 ----
const playingVoiceId = ref(null)
let voiceAudio = null

function stopVoicePlayback() {
  if (voiceAudio) {
    voiceAudio.pause()
    voiceAudio = null
  }
  playingVoiceId.value = null
}

function toggleVoicePlay(msg) {
  if (!msg || !msg.voiceUrl) return
  if (playingVoiceId.value === msg.id) {
    stopVoicePlayback()
    return
  }
  stopVoicePlayback()

  const audio = new Audio(msg.voiceUrl)
  voiceAudio = audio
  playingVoiceId.value = msg.id
  audio.onended = () => {
    if (playingVoiceId.value === msg.id) stopVoicePlayback()
  }
  audio.onerror = () => {
    if (playingVoiceId.value === msg.id) stopVoicePlayback()
    showError('语音播放失败，可能已过期')
  }
  audio.play().catch(() => {
    stopVoicePlayback()
    showError('语音播放失败，可能已过期')
  })
}

/** 气泡宽度按时长增长，和微信一致 */
function voiceBubbleStyle(msg) {
  const seconds = Math.max(1, Math.min(MAX_VOICE_SECONDS, Number(msg.voiceDuration) || 1))
  // 新版语音气泡包含播放圆钮与波形，基础宽度相应放大
  return { width: `${Math.min(240, 92 + seconds * 3)}px` }
}

const avatarCache = reactive({})
/**
 * 账户号 -> 昵称。会话/消息里始终用账户号做定位键，
 * 展示时统一走 contactName() 取昵称，取不到才回退账户号。
 */
const contactNicknames = reactive({})
const unreadCounts = reactive({})
const hasAnyUnread = computed(() => Object.values(unreadCounts).some(count => count > 0))
/** 已撤回消息 ID 集合：撤回事件可能先于原消息到达，用于屏蔽后到的原消息 */
const recalledMessageIds = new Set()

/** 会话摘要缓存：后端一次返回全部会话最后一条消息，翻页时复用，避免每页都整表查一次 */
const contactSummaries = new Map()
let summariesLoaded = false

const {
  items: contacts,
  loading: contactsLoading,
  loadingMore: contactsLoadingMore,
  hasMore: contactsHasMore,
  reload: reloadContacts,
  loadMore: loadMoreContacts,
  onScroll: onContactListScroll
} = useScrollPagedList({
  fetchPage: fetchContactsPage,
  keyOf: contact => contact.username,
  afterLoad: async ({ items }) => {
    items.forEach(c => fetchUserAvatar(c.username))
    if (!summariesLoaded) await loadConversationSummaries()
    applyContactSummaries(items)
  },
  onError: () => showError('加载联系人失败')
})

// 搜索词变化后按关键字重新拉第一页（后端做过滤，避免只搜到已加载的前几页）
watchDebounced(searchKeyword, () => { reloadContacts() }, 300)

const chatTargetUser = inject('chatTargetUser', null)

/** 已处理过的目标好友：翻页也会触发 watch，同一个目标只自动打开一次 */
let resolvedTargetUser = null
watch([chatTargetUser, contacts], async ([newUser, newContacts]) => {
  if (!newUser || resolvedTargetUser === newUser) return
  resolvedTargetUser = newUser
  const contact = (newContacts || []).find(c => c.username === newUser)
  if (contact) {
    selectContact(contact)
    return
  }
  // 目标好友可能排在第二页之后：向服务端按用户名补查一次
  const fetched = await ensureChatTargetContact()
  if (fetched) selectContact(fetched)
})

const popupStore = useMessagePopupStore()

let socket = null
let currentUser = ''
let reconnectAttempts = 0
let typingTimeout = null
let hasMoreHistory = true
let lastDisplayedMessageId = null
let oldestMessageTime = null
let newestMessageTime = null
let isAtBottom = true

const MAX_RECONNECT_ATTEMPTS = 5
const RECONNECT_DELAY = 3000
const PAGE_SIZE = 10

const soundEnabled = ref(true)
const soundPanelVisible = ref(false)
const soundSetting = ref('chime')
let audioContext = null

const soundOptions = [
  { value: 'chime', label: '清脆铃声' },
  { value: 'ding', label: '经典提示' },
  { value: 'soft', label: '柔和提示' },
  { value: 'off', label: '关闭声音' }
]

function initAudioContext() {
  if (!audioContext) {
    audioContext = new (window.AudioContext || window.webkitAudioContext)()
  }
  if (audioContext.state === 'suspended') {
    audioContext.resume()
  }
}

function playChime() {
  initAudioContext()
  const ctx = audioContext
  const now = ctx.currentTime
  const frequencies = [880, 1108.73, 1318.51]
  frequencies.forEach((freq, i) => {
    const osc = ctx.createOscillator()
    const gain = ctx.createGain()
    osc.type = 'sine'
    osc.frequency.value = freq
    gain.gain.setValueAtTime(0.3, now + i * 0.1)
    gain.gain.exponentialRampToValueAtTime(0.01, now + i * 0.1 + 0.3)
    osc.connect(gain)
    gain.connect(ctx.destination)
    osc.start(now + i * 0.1)
    osc.stop(now + i * 0.1 + 0.3)
  })
}

function playDing() {
  initAudioContext()
  const ctx = audioContext
  const now = ctx.currentTime
  const osc = ctx.createOscillator()
  const gain = ctx.createGain()
  osc.type = 'triangle'
  osc.frequency.setValueAtTime(800, now)
  osc.frequency.setValueAtTime(1000, now + 0.05)
  gain.gain.setValueAtTime(0.3, now)
  gain.gain.exponentialRampToValueAtTime(0.01, now + 0.4)
  osc.connect(gain)
  gain.connect(ctx.destination)
  osc.start(now)
  osc.stop(now + 0.4)
}

function playSoft() {
  initAudioContext()
  const ctx = audioContext
  const now = ctx.currentTime
  const osc = ctx.createOscillator()
  const gain = ctx.createGain()
  osc.type = 'sine'
  osc.frequency.setValueAtTime(600, now)
  osc.frequency.linearRampToValueAtTime(800, now + 0.15)
  gain.gain.setValueAtTime(0.2, now)
  gain.gain.exponentialRampToValueAtTime(0.01, now + 0.5)
  osc.connect(gain)
  gain.connect(ctx.destination)
  osc.start(now)
  osc.stop(now + 0.5)
}

function playMessageSound() {
  if (!soundEnabled.value) return
  switch (soundSetting.value) {
    case 'chime': playChime(); break
    case 'ding': playDing(); break
    case 'soft': playSoft(); break
    case 'off': break
    default: playChime()
  }
}

function syncSoundToPopupStore() {
  popupStore.updateSoundSettings({
    soundEnabled: soundEnabled.value,
    soundSetting: soundSetting.value
  })
}

function previewSound(value) {
  const prevEnabled = soundEnabled.value
  const prevSetting = soundSetting.value
  soundEnabled.value = true
  soundSetting.value = value
  switch (value) {
    case 'chime': playChime(); break
    case 'ding': playDing(); break
    case 'soft': playSoft(); break
  }
  soundEnabled.value = prevEnabled
  soundSetting.value = prevSetting
}

function onSoundChange() {
  if (soundSetting.value === 'off') {
    soundEnabled.value = false
  } else {
    soundEnabled.value = true
  }
  localStorage.setItem('eim_sound_setting', soundSetting.value)
  localStorage.setItem('eim_sound_enabled', soundEnabled.value ? '1' : '0')
  syncSoundToPopupStore()
}

function toggleSoundPanel() {
  soundPanelVisible.value = !soundPanelVisible.value
}

function loadSoundSettings() {
  const saved = localStorage.getItem('eim_sound_setting')
  const enabled = localStorage.getItem('eim_sound_enabled')
  if (saved) {
    soundSetting.value = saved
  }
  if (enabled !== null) {
    soundEnabled.value = enabled === '1'
    if (enabled === '0') {
      soundSetting.value = 'off'
    }
  }
  syncSoundToPopupStore()
}

function getAccessToken() {
    return _getAccessToken()
}

function getCurrentUsername() {
  try {
    const token = getAccessToken()
    if (!token) return '匿名用户'
    const payload = token.split('.')[1]
    const decoded = JSON.parse(atob(payload))
    return decoded.sub || '匿名用户'
  } catch (e) {
    return '匿名用户'
  }
}

function sanitize(str) {
  if (!str) return ''
  return window.DOMPurify.sanitize(String(str))
}

const filteredContacts = computed(() => {
  if (!searchKeyword.value) return contacts.value
  const kw = searchKeyword.value.toLowerCase()
  return contacts.value.filter(c => c.username.toLowerCase().includes(kw))
})

const sortedContacts = computed(() => {
  const list = [...filteredContacts.value]
  list.sort((a, b) => {
    const aUnread = unreadCounts[a.username] || 0
    const bUnread = unreadCounts[b.username] || 0
    if (aUnread > 0 && bUnread === 0) return -1
    if (bUnread > 0 && aUnread === 0) return 1
    if (a.online && !b.online) return -1
    if (!a.online && b.online) return 1
    return 0
  })
  return list
})

/** 会话展示名：昵称优先，缺失时回退账户号 */
function contactName(username) {
  if (!username) return ''
  return contactNicknames[username] || username
}

/** 头像占位字：支持传联系人对象或账户号，用昵称首字，emoji 不会被截成半个字符 */
function getContactInitial(contactOrUsername) {
  const name = typeof contactOrUsername === 'string'
    ? contactName(contactOrUsername)
    : ((contactOrUsername && (contactOrUsername.nickname || contactOrUsername.username)) || '')
  return name ? Array.from(name)[0].toUpperCase() : ''
}

function getAvatarStyle(username) {
  if (avatarCache[username]) {
    return { backgroundImage: `url(${avatarCache[username]})`, backgroundSize: 'cover', backgroundPosition: 'center' }
  }
  return {}
}

async function fetchUserAvatar(username) {
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const response = await api.get(`/profile/by-username?username=${encodeURIComponent(username)}`)
    if (response.ok) {
      const profile = await response.json()
      // 顺带缓存昵称，联系人列表/会话标题统一用它展示
      if (profile.nickname) contactNicknames[username] = profile.nickname
      const url = profile.avatar ? `${API_BASE_URL}/uploads/${profile.avatar}` : null
      avatarCache[username] = url
      return url
    }
  } catch (e) {
    console.error(`获取用户 ${username} 头像失败:`, e)
  }
  avatarCache[username] = null
  return null
}

function formatTime(timeString) {
  const now = new Date()
  const messageDate = new Date(timeString)
  if (isSameDay(now, messageDate)) {
    return messageDate.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })
  } else if (isYesterday(messageDate, now)) {
    return `昨天 ${messageDate.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
  } else if (now.getFullYear() === messageDate.getFullYear()) {
    return `${messageDate.getMonth() + 1}月${messageDate.getDate()}日 ${messageDate.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
  }
  return `${messageDate.getFullYear()}年${messageDate.getMonth() + 1}月${messageDate.getDate()}日 ${messageDate.toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' })}`
}

function isSameDay(date1, date2) {
  return date1.getFullYear() === date2.getFullYear() &&
    date1.getMonth() === date2.getMonth() &&
    date1.getDate() === date2.getDate()
}

function isYesterday(date, now) {
  const yesterday = new Date(now)
  yesterday.setDate(yesterday.getDate() - 1)
  return isSameDay(date, yesterday)
}

function toLocalDateTimeString(date) {
  const year = date.getFullYear()
  const month = String(date.getMonth() + 1).padStart(2, '0')
  const day = String(date.getDate()).padStart(2, '0')
  const hours = String(date.getHours()).padStart(2, '0')
  const minutes = String(date.getMinutes()).padStart(2, '0')
  const seconds = String(date.getSeconds()).padStart(2, '0')
  return `${year}-${month}-${day}T${hours}:${minutes}:${seconds}`
}

function getDateDividerText(date) {
  const now = new Date()
  const msgDate = new Date(date)
  if (isSameDay(now, msgDate)) return '今天'
  if (isYesterday(msgDate, now)) return '昨天'
  if (now.getFullYear() === msgDate.getFullYear()) return `${msgDate.getMonth() + 1}月${msgDate.getDate()}日`
  return `${msgDate.getFullYear()}年${msgDate.getMonth() + 1}月${msgDate.getDate()}日`
}

function shouldInsertDateDivider(messagesList, msgDate) {
  if (messagesList.length === 0) return true
  const lastMsg = messagesList[messagesList.length - 1]
  if (lastMsg.type === 'divider') return false
  if (!lastMsg.timestamp) return false
  return !isSameDay(new Date(lastMsg.timestamp), new Date(msgDate))
}

/**
 * 上屏一条消息。
 * 第 7 个参数是选项对象：{ prepend, rawPayload, msgType, voiceDuration }
 */
function addMessageToView(sender, content, time, messageId, tp, ipRegion, opts = {}) {
  const { prepend = false, rawPayload = null, msgType = 0, voiceDuration = 0 } = opts || {}
  const msgDate = new Date(time)
  const isCurrentUser = sender === currentUser

  const msgObj = {
    id: messageId || Date.now(),
    tempId: messageId,
    type: isCurrentUser ? 'sent' : 'received',
    sender: sender,
    content: sanitize(content || ''),
    imageUrl: null,
    imageLoading: false,
    voiceUrl: null,
    voiceDuration: 0,
    videoUrl: null,
    time: formatTime(time),
    recalled: false,
    ipRegion: ipRegion || '',
    timestamp: msgDate.getTime(),
    // 发送态：只在失败时可重试时用到；正常发送不在气泡上展示任何状态（已无回执）
    sendState: isCurrentUser ? 'sent' : null,
    failReason: '',
    // 重试要复用原始 payload，保证 id（tempId）不变，
    // 服务端 (sender_id, client_id) 唯一索引会把重复投递判为幂等
    rawPayload: isCurrentUser ? rawPayload : null
  }

  if (tp && typeof tp === 'string' && tp.trim() !== '') {
    const cleanTp = sanitize(tp)
    const mediaUrl = cleanTp.startsWith('http')
      ? cleanTp.replace(/^http:/, 'https:')
      : `${API_BASE_URL}/uploads/${cleanTp.replace(/^\/+/, '')}`
    // 语音消息：msgType 缺失时按 .mp3 后缀兜底
    const isVoice = Number(msgType) === 3 || /\.mp3$/i.test(cleanTp.split('?')[0])
    // 视频消息：只认 mp4，msgType 缺失时同样按后缀兜底
    const isVideo = Number(msgType) === 4 || /\.mp4$/i.test(cleanTp.split('?')[0])
    if (isVoice) {
      msgObj.voiceUrl = mediaUrl
      msgObj.voiceDuration = Math.max(1, Math.min(MAX_VOICE_SECONDS, Number(voiceDuration) || 1))
    } else if (isVideo) {
      msgObj.videoUrl = mediaUrl
    } else {
      msgObj.imageUrl = mediaUrl
      msgObj.imageLoading = true
    }
  }

  if (prepend) {
    const dateDividerText = getDateDividerText(msgDate)
    const firstMsg = messages.value[0]
    let needDivider = true
    if (firstMsg) {
      if (firstMsg.type === 'divider') {
        needDivider = false
      } else if (firstMsg.timestamp && isSameDay(new Date(firstMsg.timestamp), msgDate)) {
        needDivider = false
      }
    }
    if (needDivider) {
      messages.value.unshift({ id: 'divider-' + Date.now() + Math.random(), type: 'divider', text: dateDividerText })
    }
    messages.value.unshift(msgObj)
  } else {
    if (shouldInsertDateDivider(messages.value, time)) {
      messages.value.push({ id: 'divider-' + Date.now() + Math.random(), type: 'divider', text: getDateDividerText(msgDate) })
    }
    messages.value.push(msgObj)
  }
}

function scrollToBottom(smooth = true) {
  nextTick(() => {
    if (chatMessagesRef.value) {
      chatMessagesRef.value.scrollTo({
        top: chatMessagesRef.value.scrollHeight,
        behavior: smooth ? 'smooth' : 'auto'
      })
    }
  })
}

function showError(msg) {
  errorMessage.value = msg
  setTimeout(() => {
    errorMessage.value = ''
  }, 3000)
}

function initWebSocket() {
  if (socket) socket.close()

  const token = getAccessToken()
  const publicIp = getCachedPublicIp()
  // batch: 1 声明支持合批帧（服务端把同一批的多条消息合成一帧下发）
  const wsUrl = buildWsUrl(`wss://${window.location.hostname}:8443/wss/private-chat`, { token, cip: publicIp, batch: 1 })
  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

  socket.onopen = () => {
    reconnectAttempts = 0
    updateUnreadBadges()
    if (currentContact.value) {
      sendSocketMessage({ type: 'mark_as_read', contact: currentContact.value })
    }
  }

  // 单帧与合批帧共用的处理：合批帧解包后逐条交给本函数，逻辑与单帧完全一致
  const handleFrame = (rawMessage) => {
    try {
      const message = {
        ...rawMessage,
        sender: sanitize(rawMessage.sender),
        receiver: sanitize(rawMessage.receiver),
        content: sanitize(rawMessage.content),
        tp: sanitize(rawMessage.tp),
        messageId: sanitize(String(rawMessage.messageId || ''))
      }
      // 消息自带发送者昵称，顺手更新本地昵称表，列表与会话标题立刻同步
      if (message.sender && message.senderNickname) {
        contactNicknames[message.sender] = sanitize(message.senderNickname)
      }

      switch (message.type) {
        case 'message': {
          // 撤回事件可能先于原消息到达：命中撤回集合的消息不上屏、不更新预览、不弹窗
          if (isMessageRecalled(message.id)) {
            updateUnreadBadges()
            break
          }

          const isCurrentConversation =
            (message.sender === currentContact.value && message.receiver === currentUser) ||
            (message.sender === currentUser && message.receiver === currentContact.value)

          if (isCurrentConversation) {
            addMessageToView(
              message.sender,
              message.content,
              message.time || new Date().toISOString(),
              message.id || Date.now(),
              message.tp,
              message.ipRegion,
              { msgType: message.msgType, voiceDuration: message.voiceDuration }
            )
            scrollToBottom()
            if (message.sender !== currentUser) {
              updateContactLastMessage(message.sender, message.content, message.time, message.replay === true, message.msgType)
              // replay = 重连历史回放：只渲染与清未读，不响提示音（否则
              // 每次进入私聊页都会把 200 条补发逐条响一遍）
              if (!message.replay) {
                playMessageSound()
                markAllAsRead(currentContactId.value)
              }
            }
          } else if (message.receiver === currentUser) {
            updateContactLastMessage(message.sender, message.content, message.time, message.replay === true, message.msgType)
            if (!message.replay) {
              playMessageSound()
              triggerMessagePopup(message)
            }
          }
          updateUnreadBadges()
          break
        }
        case 'unread_count':
          updateUnreadBadges()
          break
        case 'typing':
          if (currentContact.value && currentContact.value === message.sender) {
            isTyping.value = true
            clearTimeout(typingTimeout)
            typingTimeout = setTimeout(() => { isTyping.value = false }, 3000)
          }
          break
        case 'typing_end':
          isTyping.value = false
          break
        case 'recall': {
          // 先记住撤回 ID，后续即使原消息晚到也不会再显示
          rememberRecalledMessage(message.messageId)
          updateUnreadBadges()
          if (currentContact.value && (message.sender === currentContact.value || message.sender === currentUser)) {
            const idx = messages.value.findIndex(m => String(m.id) === String(message.messageId))
            if (idx > -1) {
              const isSelf = message.sender === currentUser
              messages.value[idx].recalled = true
              messages.value[idx].recalledText = isSelf ? '你撤回了一条消息' : `${contactName(message.sender)} 撤回了一条消息`
            }
          }
          break
        }
        case 'status_update':
          if (message.username === currentContact.value) {
            currentContactOnline.value = message.online
          }
          updateContactStatus(message.username, message.online)
          break
        case 'message_ack':
          applyMessageAck(message)
          break
        case 'message_ack_batch':
          // ack 由消费端在批量落库成功后回推，一批消息合并成一帧
          if (Array.isArray(message.acks)) {
            message.acks.forEach(applyMessageAck)
          }
          break
        case 'error': {
          // 服务端拒绝（反压 SERVER_BUSY / 落库不可用 / 发送失败）：
          // 把对应的乐观消息标记为失败并给出重试入口，而不是静默丢掉
          const failed = message.clientId == null ? null : messages.value.find(
            m => m.type === 'sent' && m.tempId != null && String(m.tempId) === String(message.clientId)
          )
          if (failed) {
            failed.sendState = 'failed'
            failed.failReason = message.message || '发送失败'
          }
          if (message.message) {
            showError(message.message)
          }
          break
        }
        default:
          console.warn('未知的消息类型:', message.type)
      }
    } catch (e) {
      console.error('解析消息失败:', e, JSON.stringify(rawMessage))
    }
  }

  socket.onmessage = (event) => {
    let payload
    try {
      payload = JSON.parse(event.data)
    } catch (e) {
      console.error('解析私聊消息失败:', e, event.data)
      return
    }
    // 合批帧：一帧里装多条消息，逐条交给 handleFrame
    if (payload && payload.type === 'frame_batch') {
      for (const item of payload.items || []) handleFrame(item)
      return
    }
    handleFrame(payload)
  }

  async function triggerMessagePopup(message) {
    let avatar = null
    try {
      const response = await api.get(`/profile/by-username?username=${encodeURIComponent(message.sender)}`)
      if (response.ok) {
        const profile = await response.json()
        if (profile.avatar) {
          avatar = `https://${window.location.hostname}:8443/uploads/${profile.avatar}`
        }
      }
    } catch (e) {
      console.error('获取头像用于弹窗失败:', e)
    }

    const displayContent = message.content
      ? (message.content.length > 50 ? message.content.substring(0, 50) + '...' : message.content)
      : (Number(message.msgType) === 3 ? '[语音]' : '[图片]')

    popupStore.showPopup({
      // sender 只用于展示（昵称优先），senderUsername 是账户号，点击跳转仍靠它
      sender: message.senderNickname || contactName(message.sender),
      senderUsername: message.sender,
      avatar: avatar,
      content: displayContent,
      timestamp: message.time || new Date().toISOString()
    })
  }

  socket.onclose = (event) => {
    if (event.code !== 1000 && reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
      const delay = RECONNECT_DELAY * Math.pow(2, reconnectAttempts)
      setTimeout(() => {
        reconnectAttempts++
        initWebSocket()
      }, delay)
    } else {
      showError('连接已断开，请刷新页面重试')
    }
  }

  socket.onerror = () => {
    showError('连接服务器失败，正在重试...')
  }
}

function sendSocketMessage(message) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    const cleanMessage = {
      ...message,
      receiver: sanitize(message.receiver || ''),
      content: sanitize(message.content || ''),
      tp: sanitize(message.tp || ''),
      sender: sanitize(message.sender || '')
    }
    socket.send(JSON.stringify(cleanMessage))
  } else {
    showError('连接已断开，正在尝试重新连接...')
    initWebSocket()
  }
}

function handleKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    sendMessage()
  }
}

function sendMessage() {
  const content = messageText.value.trim()
  if (!content || !currentContact.value) return

  const messageId = Date.now()
  const timestamp = new Date().toISOString()
  const rawPayload = {
    type: 'message',
    receiver: currentContact.value,
    senderId: currentUserId.value,
    receiverId: currentContactId.value,
    content: content,
    id: messageId,
    time: timestamp
  }

  sendSocketMessage(rawPayload)

  addMessageToView(currentUser, content, timestamp, messageId, undefined, '', { rawPayload })
  updateContactLastMessage(currentContact.value, content, timestamp)
  messageText.value = ''
  scrollToBottom()
  nextTick(() => autoResize())

  clearTimeout(typingTimeout)
  sendSocketMessage({ type: 'typing_end', contact: currentContact.value })
}

/**
 * 应用一条落库回执：把本地乐观消息替换成服务端 id 与时间。
 * ack 由消费端在落库成功后批量回推，延迟比"broker 收下"高（几十毫秒）。
 * 只用于替换 id 与时间，不参与"已读/已送达"展示。
 */
function applyMessageAck(ack) {
  if (!ack) return
  const target = messages.value.find(m => m.tempId != null && (
    (ack.clientId != null && String(m.tempId) === String(ack.clientId)) ||
    (ack.id != null && String(m.id) === String(ack.id))
  ))
  if (!target) return
  if (ack.id != null) target.id = ack.id
  target.tempId = null
  target.sendState = 'sent'
  target.failReason = ''
  if (ack.time) {
    target.time = formatTime(ack.time)
    target.timestamp = new Date(ack.time).getTime()
  }
  if (ack.ipRegion) target.ipRegion = ack.ipRegion
}

/**
 * 重试发送：复用原始 payload（id/tempId 不变），
 * 服务端 (sender_id, client_id) 唯一索引保证不会产生重复消息，
 * 所以这里可以安全地"原样再发一次"。
 */
function retryMessage(msg) {
  if (!msg || !msg.rawPayload) return
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    showError('连接已断开，正在尝试重新连接...')
    initWebSocket()
    return
  }
  msg.sendState = 'sent'
  msg.failReason = ''
  sendSocketMessage(msg.rawPayload)
}

function onInputChange() {
  autoResize()
  onTyping()
}

function autoResize() {
  const el = messageInputRef.value
  if (!el) return
  el.style.height = 'auto'
  const lineHeight = parseFloat(getComputedStyle(el).lineHeight) || 22
  const maxHeight = lineHeight * 5
  el.style.height = Math.min(el.scrollHeight, maxHeight) + 'px'
  el.style.overflowY = el.scrollHeight > maxHeight ? 'auto' : 'hidden'
}

function onTyping() {
  if (currentContact.value) {
    clearTimeout(typingTimeout)
    sendSocketMessage({ type: 'typing', contact: currentContact.value })
    typingTimeout = setTimeout(() => {
      sendSocketMessage({ type: 'typing_end', contact: currentContact.value })
    }, 2000)
  }
}

function triggerFileInput() {
  fileInputRef.value?.click()
}

async function handleFileSelect(e) {
  const file = e.target.files[0]
  if (!file) return

  try {
    const validImageTypes = ['image/jpeg', 'image/png', 'image/gif', 'image/webp']
    if (!file.type || !validImageTypes.includes(file.type.toLowerCase())) {
      showError('仅支持以下图片格式: JPEG, PNG, GIF, WEBP')
      return
    }

    const maxSize = 20 * 1024 * 1024
    if (file.size > maxSize) {
      showError(`图片大小不能超过${maxSize / 1024 / 1024}MB`)
      return
    }

    const processedFile = await processImageFile(file)
    const response = await uploadChatImage(processedFile)
    if (response.success) {
      const messageId = Date.now()
      const timestamp = new Date().toISOString()
      const rawPayload = {
        type: 'message',
        receiver: currentContact.value,
        senderId: currentUserId.value,
        receiverId: currentContactId.value,
        content: '',
        tp: sanitize(response.path),
        id: messageId,
        time: timestamp
      }

      sendSocketMessage(rawPayload)

      addMessageToView(currentUser, '', timestamp, messageId, response.path, '',
        { rawPayload, msgType: 2 })
      scrollToBottom()
    } else {
      showError(response.message || '图片上传失败')
    }
  } catch (error) {
    console.error('文件上传失败:', error)
    showError('图片上传失败: ' + (error.message || '未知错误'))
  } finally {
    e.target.value = ''
  }
}

function processImageFile(file) {
  return new Promise((resolve) => {
    if (file.size <= 2 * 1024 * 1024) {
      resolve(file)
      return
    }
    const img = new Image()
    const reader = new FileReader()
    reader.onload = (e) => {
      img.src = e.target.result
      img.onload = () => {
        const canvas = document.createElement('canvas')
        const ctx = canvas.getContext('2d')
        let width = img.width
        let height = img.height
        const maxDimension = 1024
        if (width > height && width > maxDimension) {
          height *= maxDimension / width
          width = maxDimension
        } else if (height > maxDimension) {
          width *= maxDimension / height
          height = maxDimension
        }
        canvas.width = width
        canvas.height = height
        ctx.drawImage(img, 0, 0, width, height)
        canvas.toBlob((blob) => {
          const compressedFile = new File([blob], sanitize(file.name), { type: 'image/jpeg', lastModified: Date.now() })
          resolve(compressedFile)
        }, 'image/jpeg', 0.7)
      }
    }
    reader.readAsDataURL(file)
  })
}

async function uploadChatImage(file) {
  const formData = new FormData()
  formData.append('file', file)
  const response = await api.post('/v1/files/upload-chat-image', formData)
  const result = await response.json()
  if (!response.ok) throw new Error(result.error || result.message || '上传失败')
  return { success: true, path: sanitize(result.path) }
}

// ---- 视频消息：只允许 mp4，先上传到 chat-mp4/ 再发 WS（与图片/语音同一条通道） ----
function triggerVideoInput() {
  videoInputRef.value?.click()
}

/** mp4 判定：扩展名必须是 .mp4；部分系统的 file.type 为空或给 octet-stream，同样放行 */
function isMp4VideoFile(file) {
  const name = (file?.name || '').toLowerCase()
  if (!name.endsWith('.mp4')) return false
  const type = (file.type || '').toLowerCase()
  return !type || type === 'video/mp4' || type === 'application/octet-stream'
}

async function handleVideoSelect(e) {
  const file = e.target.files[0]
  if (!file) return

  try {
    if (!isMp4VideoFile(file)) {
      showError('仅支持 MP4 格式的视频')
      return
    }
    if (file.size > MAX_CHAT_VIDEO_SIZE) {
      showError(`视频大小不能超过${MAX_CHAT_VIDEO_SIZE / 1024 / 1024}MB`)
      return
    }

    const response = await uploadChatVideo(file)
    const messageId = Date.now()
    const timestamp = new Date().toISOString()
    const rawPayload = {
      type: 'message',
      receiver: currentContact.value,
      senderId: currentUserId.value,
      receiverId: currentContactId.value,
      content: '',
      tp: sanitize(response.path),
      msgType: 4,
      id: messageId,
      time: timestamp
    }

    sendSocketMessage(rawPayload)
    addMessageToView(currentUser, '', timestamp, messageId, response.path, '',
      { rawPayload, msgType: 4 })
    scrollToBottom()
  } catch (error) {
    console.error('视频上传失败:', error)
    showError('视频上传失败: ' + (error.message || '未知错误'))
  } finally {
    e.target.value = ''
  }
}

async function uploadChatVideo(file) {
  const formData = new FormData()
  formData.append('file', file)
  const response = await api.post('/v1/files/upload-chat-video', formData)
  const result = await response.json()
  if (!response.ok) throw new Error(result.error || result.message || '上传失败')
  return { success: true, path: sanitize(result.path) }
}

/** 联系人对象映射：接口只返回 username/online，其余展示字段本地补 */
function mapContact(contact) {
  const username = sanitize(contact.username)
  // 昵称缺失时后端已回退账户号，这里再兜一层
  if (contact.nickname) contactNicknames[username] = sanitize(contact.nickname)
  return {
    ...contact,
    username,
    nickname: sanitize(contact.nickname || contact.username || username),
    lastMessage: '',
    lastMessageTime: ''
  }
}

/**
 * 分页拉取联系人。
 * 后端 /v1/contacts/list 已支持 page/size/keyword，返回 PageResult{records,total,page,size,totalPages}。
 * keyword 显式传 undefined 时沿用搜索框内容，传具体值时按该关键字查（补查目标好友用）。
 */
async function fetchContactsPage({ page, size, keyword }) {
  const body = { page, size }
  const kw = keyword === undefined ? searchKeyword.value.trim() : keyword
  if (kw) body.keyword = kw

  const response = await api.post('/v1/contacts/list', body)
  if (!response.ok) throw new Error('网络响应不正常')
  const data = await response.json()
  // 接口可能返回数组，也可能返回分页对象
  const pageData = Array.isArray(data)
    ? { records: data, page, total: data.length, size, totalPages: 1 }
    : (data || {})

  return {
    ...pageData,
    records: (pageData.records || []).map(mapContact)
  }
}

/** 目标好友可能不在已加载的分页里：按用户名补查一页，命中后插到列表头部 */
let resolvingTargetUser = null
async function ensureChatTargetContact() {
  const target = chatTargetUser && chatTargetUser.value
  if (!target) return null

  const existing = contacts.value.find(c => c.username === target)
  if (existing) return existing
  if (resolvingTargetUser === target) return null

  resolvingTargetUser = target
  try {
    const result = await fetchContactsPage({ page: 1, size: DEFAULT_PAGE_SIZE, keyword: target })
    const match = (result.records || []).find(c => c.username === target)
    if (!match) return null
    if (!contacts.value.some(c => c.username === target)) {
      contacts.value = [match, ...contacts.value]
    }
    fetchUserAvatar(match.username)
    return match
  } catch (e) {
    console.error('补查目标联系人失败:', e)
    return null
  } finally {
    if (resolvingTargetUser === target) resolvingTargetUser = null
  }
}

function applyContactSummaries(items) {
  for (const contact of items) {
    const summary = contactSummaries.get(contact.username)
    if (!summary) continue
    contact.lastMessage = summary.lastMessage
    contact.lastMessageTime = summary.lastMessageTime
  }
}

async function loadContacts() {
  const ok = await reloadContacts()
  if (!ok) return
  await ensureChatTargetContact()
}

/**
 * 会话摘要：每个联系人最后一条消息（双向）。
 * 一次批量查询后缓存，翻页时只对刚加载出来的联系人套用，避免重复请求。
 */
async function loadConversationSummaries() {
  try {
    const response = await api.get('/v1/private-messages/conversation-summaries')
    if (!response.ok) return
    const summaries = await response.json()
    for (const [username, item] of Object.entries(summaries || {})) {
      const type = Number(item.msgType)
      const text = type === 3
        ? '[语音]'
        : (type === 4
          ? '[视频]'
          : (item.tp ? '[图片]' : (item.content || '')))
      contactSummaries.set(username, {
        lastMessage: item.mine ? `我: ${text}` : text,
        lastMessageTime: formatTime(item.time)
      })
    }
    summariesLoaded = true
    applyContactSummaries(contacts.value)
  } catch (e) {
    console.error('加载会话摘要失败:', e)
  }
}

function updateContactLastMessage(username, content, time, replay = false, msgType = 0) {
  const contact = contacts.value.find(c => c.username === username)
  if (contact) {
    contact.lastMessage = content || (Number(msgType) === 3
      ? '[语音]'
      : (Number(msgType) === 4 ? '[视频]' : '[图片]'))
    contact.lastMessageTime = formatTime(time)
    // replay = 重连历史回放：只刷新预览，不计未读——未读数以服务端为准
    if (!replay && currentContact.value !== username) {
      if (!unreadCounts[username]) unreadCounts[username] = 0
      unreadCounts[username]++
    }
  }
}

async function selectContact(contact) {
  // 切换会话时正在录的音直接丢弃，避免录到一半发到新会话
  if (isRecording.value) cancelVoiceRecording()
  // 切换好友必须掐断小助手：否则上一个会话的聊天记录还会继续被送去生成建议
  if (assistantVisible.value) closeAssistant()
  stopVoicePlayback()
  currentContact.value = contact.username
  currentContactId.value = contact.id || null
  currentContactOnline.value = contact.online
  await fetchUserAvatar(contact.username)

  // 如果没有 contact.id，通过 profile 接口获取
  if (!currentContactId.value) {
    try {
      const resp = await api.get(`/profile/by-username?username=${encodeURIComponent(contact.username)}`)
      if (resp.ok) {
        const profile = await resp.json()
        currentContactId.value = profile.id
        contact.id = profile.id
      }
    } catch (e) { /* ignore */ }
  }

  // 拿不到有效 id 时不继续加载，避免把 null 拼进 contactId 参数
  if (!isValidContactId(currentContactId.value)) {
    messages.value = []
    showError('无法获取联系人信息，请刷新后重试')
    return
  }

  messages.value = []
  hasMoreHistory = true
  isLoading.value = false
  oldestMessageTime = null
  newestMessageTime = null

  await loadChatHistory(currentContactId.value)

  if (socket && socket.readyState === WebSocket.OPEN) {
    sendSocketMessage({ type: 'mark_as_read', contact: currentContact.value })
  }
  unreadCounts[contact.username] = 0
  updateUnreadBadges()
  scrollToBottom()

  nextTick(() => {
    messageInputRef.value?.focus()
  })
}

/** contactId 合法值校验：挡住 null/undefined/空串以及字符串 "null"/"undefined" */
function isValidContactId(contactId) {
  if (contactId === null || contactId === undefined) return false
  const normalized = String(contactId).trim()
  if (!normalized || normalized === 'null' || normalized === 'undefined') return false
  return !Number.isNaN(Number(normalized))
}

/* ==================== 对话小助手 ==================== */

/**
 * 交给小助手的消息快照。
 * 传函数而不是数组：只有用户点「获取建议」时才真正取值，
 * 避免每条新消息都让弹窗重算一遍。
 */
function assistantSnapshot(limit) {
  return buildAssistSnapshot(messages.value, limit)
}

function openAssistant() {
  assistantVisible.value = true
}

function closeAssistant() {
  // 组件内 watch(visible) 会同步 abort 在途请求，这里只负责关掉
  assistantVisible.value = false
}

/** 建议只填回输入框，绝不自动发送——发不发、改不改，由用户自己决定 */
function insertSuggestion(text) {
  messageText.value = text
  closeAssistant()
  nextTick(() => {
    onInputChange()
    messageInputRef.value?.focus()
  })
}

/** 标记与联系人的消息全部已读；contactId 无效时直接跳过，避免后端类型转换报错 */
function markAllAsRead(contactId) {
  if (!isValidContactId(contactId)) return
  api.post(`/v1/private-messages/mark-all-as-read?contactId=${contactId}`, {})
}

async function loadChatHistory(contact) {
  if (!isValidContactId(contact)) {
    isLoading.value = false
    return
  }
  isLoading.value = true
  try {
    const response = await api.get(`/v1/private-messages/history?contactId=${contact}&page=0&size=${PAGE_SIZE}`)
    if (!response.ok) throw new Error('网络响应不正常')
    const data = await response.json()
    const msgs = data.content || []
    const sorted = [...msgs].sort((a, b) => {
      const timeA = new Date(a.sentTime).getTime()
      const timeB = new Date(b.sentTime).getTime()
      if (timeA !== timeB) return timeA - timeB
      return (a.id || 0) - (b.id || 0)
    })

    sorted.forEach(msg => {
      if (isMessageRecalled(msg.id)) return
      addMessageToView(
        sanitize(msg.sender),
        msg.content || '',
        msg.sentTime,
        msg.id,
        msg.tp,
        msg.ipRegion,
        { msgType: msg.msgType, voiceDuration: msg.voiceDuration }
      )
    })

    if (msgs.length > 0) {
      newestMessageTime = new Date(msgs[0].sentTime).toISOString()
      oldestMessageTime = new Date(msgs[msgs.length - 1].sentTime).toISOString()
      lastDisplayedMessageId = msgs[msgs.length - 1].id
      hasMoreHistory = data.hasNext || msgs.length === PAGE_SIZE
      markAllAsRead(contact)
    } else {
      hasMoreHistory = false
    }
  } catch (error) {
    console.error('加载聊天历史失败:', error)
    showError('加载聊天历史失败')
  } finally {
    isLoading.value = false
  }
}

async function loadOlderMessages() {
  if (!currentContact.value || !isValidContactId(currentContactId.value)
      || !oldestMessageTime || isLoadingMore.value || !hasMoreHistory) return
  isLoadingMore.value = true

  const container = chatMessagesRef.value
  const scrollHeightBefore = container ? container.scrollHeight : 0
  const scrollTopBefore = container ? container.scrollTop : 0

  try {
    const beforeTime = encodeURIComponent(toLocalDateTimeString(new Date(oldestMessageTime)))
    const response = await api.get(`/v1/private-messages/history/older?contactId=${currentContactId.value}&beforeTime=${beforeTime}&lastDisplayedId=${lastDisplayedMessageId}&size=${PAGE_SIZE}`)
    if (!response.ok) throw new Error('网络响应不正常')
    const data = await response.json()
    const msgs = data.content || []

    if (msgs.length > 0) {
      const sorted = [...msgs].sort((a, b) => {
        const timeA = new Date(a.sentTime).getTime()
        const timeB = new Date(b.sentTime).getTime()
        if (timeA !== timeB) return timeA - timeB
        return (a.id || 0) - (b.id || 0)
      })
      for (let i = sorted.length - 1; i >= 0; i--) {
        const msg = sorted[i]
        if (isMessageRecalled(msg.id)) continue
        addMessageToView(
          sanitize(msg.sender),
          msg.content || '',
          msg.sentTime,
          msg.id,
          msg.tp,
          msg.ipRegion,
          { prepend: true, msgType: msg.msgType, voiceDuration: msg.voiceDuration }
        )
      }
      const lastMsg = msgs[msgs.length - 1]
      oldestMessageTime = new Date(lastMsg.sentTime).toISOString()
      lastDisplayedMessageId = lastMsg.id
      hasMoreHistory = data.hasMore || msgs.length === PAGE_SIZE

      nextTick(() => {
        if (container) {
          const scrollHeightAfter = container.scrollHeight
          container.scrollTop = scrollTopBefore + (scrollHeightAfter - scrollHeightBefore)
        }
      })
    }
  } catch (error) {
    console.error('加载历史消息失败:', error)
    showError('加载历史消息失败')
  } finally {
    isLoadingMore.value = false
  }
}

async function loadNewerMessages() {
  if (!currentContact.value || !isValidContactId(currentContactId.value)
      || !newestMessageTime || isLoading.value) return
  isLoading.value = true
  try {
    const afterTime = encodeURIComponent(toLocalDateTimeString(new Date(newestMessageTime)))
    const response = await api.get(`/v1/private-messages/history/newer?contactId=${currentContactId.value}&afterTime=${afterTime}`)
    if (!response.ok) throw new Error('网络响应不正常')
    const msgs = await response.json()
    if (msgs.length > 0) {
      const sorted = [...msgs].sort((a, b) => {
        const timeA = new Date(a.sentTime).getTime()
        const timeB = new Date(b.sentTime).getTime()
        if (timeA !== timeB) return timeA - timeB
        return (a.id || 0) - (b.id || 0)
      })
      sorted.forEach(msg => {
        if (isMessageRecalled(msg.id)) return
        addMessageToView(
          sanitize(msg.sender),
          msg.content || '',
          msg.sentTime,
          msg.id,
          msg.tp,
          msg.ipRegion,
          { msgType: msg.msgType, voiceDuration: msg.voiceDuration }
        )
      })
      const lastMsg = sorted[sorted.length - 1]
      newestMessageTime = new Date(lastMsg.sentTime).toISOString()
      markAllAsRead(currentContactId.value)
    }
  } catch (error) {
    console.error('加载新消息失败:', error)
  } finally {
    isLoading.value = false
  }
}

function handleScroll() {
  const container = chatMessagesRef.value
  if (!container || !currentContact.value) return

  const scrollTop = container.scrollTop
  const scrollHeight = container.scrollHeight
  const clientHeight = container.clientHeight

  isAtBottom = scrollTop >= scrollHeight - clientHeight - 10

  if (scrollTop < 50 && hasMoreHistory && !isLoadingMore.value) {
    loadOlderMessages()
  }
}

function isMessageRecalled(id) {
  return id !== null && id !== undefined && recalledMessageIds.has(String(id))
}

function rememberRecalledMessage(id) {
  if (id === null || id === undefined) return
  recalledMessageIds.add(String(id))
  // 只保留最近 500 条，避免页面长期打开时无限增长
  if (recalledMessageIds.size > 500) {
    recalledMessageIds.delete(recalledMessageIds.values().next().value)
  }
}

async function updateUnreadBadges() {
  try {
    const response = await api.get('/v1/private-messages/unread-counts')
    if (response.ok) {
      const counts = await response.json()
      // 先清零，避免服务端已清空但本地残留旧 key
      Object.keys(unreadCounts).forEach(contact => { unreadCounts[contact] = 0 })
      Object.entries(counts).forEach(([contact, count]) => {
        unreadCounts[contact] = count
      })
    }
  } catch (error) {
    console.error('获取未读消息计数失败:', error)
  }
}

/** 一键已读：清空服务端所有未读，并同步本地会话徽标 */
async function markAllConversationsAsRead() {
  try {
    const response = await api.post('/v1/private-messages/mark-all-read', {})
    if (!response.ok) throw new Error('一键已读失败')
    Object.keys(unreadCounts).forEach(contact => { unreadCounts[contact] = 0 })
    updateUnreadBadges()
  } catch (error) {
    console.error('一键已读失败:', error)
    showError('一键已读失败，请稍后重试')
  }
}

function updateContactStatus(username, online) {
  const contact = contacts.value.find(c => c.username === username)
  if (contact) {
    contact.online = online
  }
}

const RECALL_TIME_LIMIT = 2 * 60 * 1000

function canRecall(msg) {
  // 必须已经拿到服务端 Snowflake ID（19 位）；本地临时 ID 是 13 位毫秒时间戳。
  // 否则撤回的是临时 ID，服务端删不到真正的消息。
  const idText = String(msg.id || '')
  const hasServerId = idText.length >= 16 && !Number.isNaN(Number(idText))
  return msg.type === 'sent' && !msg.recalled && hasServerId
    && msg.timestamp && (Date.now() - msg.timestamp <= RECALL_TIME_LIMIT)
}

async function recallMessage(msg) {
  if (!currentContact.value || !msg || msg.recalled) return

  msg.recalled = true
  msg.recalledText = '你撤回了一条消息'

  sendSocketMessage({
    type: 'recall',
    messageId: msg.id,
    receiver: currentContact.value,
    senderId: currentUserId.value
  })
}

function onImageLoad(event, msg) {
  event.target.style.opacity = '1'
  if (msg) msg.imageLoading = false
}

function onImageError(event, msg) {
  if (msg) msg.imageLoading = false
}

function closeSoundPanel(e) {
  if (soundPanelVisible.value && !e.target.closest('.pc-sound-panel') && !e.target.closest('.pc-icon-btn')) {
    soundPanelVisible.value = false
  }
}

onMounted(async () => {
  const token = getAccessToken()
  if (!token) {
    window.location.href = '/login'
    return
  }
  currentUser = getCurrentUsername()
  // 获取当前用户 ID
  try {
    const profileResp = await api.get('/profile')
    if (profileResp.ok) {
      const profile = await profileResp.json()
      currentUserId.value = profile.id
    }
  } catch (e) {
    console.error('获取用户信息失败:', e)
  }
  fetchUserAvatar(currentUser)
  loadSoundSettings()
  await loadContacts()
  // 进入私聊页时关闭弹窗长连接，避免同一账号同时存在两条私聊 WS：
  // 服务端按 username 投递，后连的弹窗连接会把页面连接挤掉
  popupStore.suspendPopupWebSocket()
  initWebSocket()
  document.addEventListener('click', closeSoundPanel)
  popupStore.inPrivateChat = true
})

onUnmounted(() => {
  document.removeEventListener('click', closeSoundPanel)
  clearTimeout(typingTimeout)
  // 离开私聊页：小助手的在途请求必须立即中断，不能让它继续在后台生成
  closeAssistant()
  popupStore.inPrivateChat = false
  if (socket) socket.close(1000)
  // 释放麦克风与播放器，避免离开页面后还在占用设备
  disposeVoiceRecorder()
  stopVoicePlayback()
  setTimeout(() => {
    popupStore.resumePopupWebSocket()
  }, 500)
  if (audioContext) {
    audioContext.close()
    audioContext = null
  }
})
</script>

<style scoped>
/* ============================================================
 * 统一视觉：极简白 + 蓝
 * 背景 #f8fafc / 卡片 #ffffff / 描边 #e8ecf1 / 主蓝 #1e88e5
 * ============================================================ */
.pc-layout {
  --pc-bg: #f8fafc;
  --pc-panel: #ffffff;
  --pc-line: #e2e8f0;
  --pc-line-soft: #eef2f7;
  --pc-text: #1e293b;
  --pc-text-2: #64748b;
  --pc-text-3: #94a3b8;
  --pc-accent: #1e88e5;
  --pc-accent-hover: #1976d2;
  --pc-accent-soft: #eff6ff;
  --pc-accent-line: #dbeafe;
  --pc-danger: #dc2626;

  display: flex;
  gap: 16px;
  width: 100%;
  height: 100%;
  padding: 16px;
  box-sizing: border-box;
  background: var(--pc-bg);
  color: var(--pc-text);
  font-family: 'PingFang SC', 'Microsoft YaHei', 'Segoe UI', sans-serif;
  overflow: hidden;
}

/* ==================== 左侧会话列表 ==================== */
.pc-sidebar {
  width: 300px;
  min-width: 280px;
  max-height: 100%;
  display: flex;
  flex-direction: column;
  position: relative;
  background: var(--pc-panel);
  border: 1px solid #e8ecf1;
  border-radius: 12px;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.04);
  overflow: hidden;
  flex-shrink: 0;
}

.pc-sidebar-top {
  flex-shrink: 0;
}

.pc-sidebar-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 18px 18px 12px;
}

.pc-title-block h2 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
  color: var(--pc-text);
  letter-spacing: 0.2px;
}

.pc-title-sub {
  display: block;
  margin-top: 2px;
  font-size: 11px;
  color: var(--pc-text-3);
}

.pc-header-actions {
  display: flex;
  gap: 2px;
}

.pc-icon-btn {
  width: 32px;
  height: 32px;
  border: none;
  background: transparent;
  border-radius: 8px;
  cursor: pointer;
  color: var(--pc-text-2);
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.pc-icon-btn:hover {
  background: #f1f5f9;
  color: var(--pc-accent);
}

.pc-icon-btn.active {
  color: var(--pc-accent);
}

.pc-search-box {
  position: relative;
  padding: 0 16px 12px;
  border-bottom: 1px solid var(--pc-line-soft);
}

.pc-search-icon {
  position: absolute;
  left: 28px;
  top: 50%;
  transform: translateY(-50%);
  margin-top: -6px;
  color: var(--pc-text-3);
  font-size: 12px;
  pointer-events: none;
}

.pc-search-box input {
  width: 100%;
  height: 36px;
  padding: 0 12px 0 34px;
  box-sizing: border-box;
  border: 1px solid transparent;
  border-radius: 8px;
  background: var(--pc-bg);
  outline: none;
  font-size: 13px;
  font-family: inherit;
  color: var(--pc-text);
  transition: background-color 0.16s ease, border-color 0.16s ease, box-shadow 0.16s ease;
}

.pc-search-box input::placeholder {
  color: var(--pc-text-3);
}

.pc-search-box input:focus {
  background: var(--pc-panel);
  border-color: var(--pc-accent);
  box-shadow: 0 0 0 3px rgba(30, 136, 229, 0.1);
}

.pc-contact-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 6px 8px 8px;
  scrollbar-width: thin;
  scrollbar-color: #dadce0 transparent;
}

.pc-contact-list::-webkit-scrollbar {
  width: 6px;
}

.pc-contact-list::-webkit-scrollbar-track {
  background: transparent;
}

.pc-contact-list::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.pc-contact-list::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.pc-contact-item {
  display: flex;
  align-items: center;
  gap: 11px;
  position: relative;
  padding: 9px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 0.16s ease;
}

.pc-contact-item:hover {
  background: #f5f7fa;
}

.pc-contact-item.active {
  background: var(--pc-accent-soft);
}

.pc-contact-item.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 10px;
  bottom: 10px;
  width: 3px;
  border-radius: 2px;
  background: var(--pc-accent);
}

.pc-contact-avatar {
  width: 42px;
  height: 42px;
  border-radius: 50%;
  background: linear-gradient(135deg, #42a5f5 0%, #1e88e5 100%);
  background-size: cover;
  background-position: center;
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  font-size: 15px;
  flex-shrink: 0;
}

.pc-contact-body {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}

.pc-contact-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.pc-contact-row + .pc-contact-row {
  margin-top: 3px;
}

.pc-contact-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--pc-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.pc-contact-time {
  flex-shrink: 0;
  font-size: 11px;
  color: var(--pc-text-3);
  font-variant-numeric: tabular-nums;
}

.pc-contact-preview {
  flex: 1;
  font-size: 12px;
  color: var(--pc-text-2);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.pc-unread-badge {
  flex-shrink: 0;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  border-radius: 9px;
  background: var(--pc-danger);
  color: #fff;
  font-size: 10.5px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
}

.pc-empty-list {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  color: var(--pc-text-3);
}

.pc-empty-list i {
  font-size: 28px;
  margin-bottom: 10px;
  opacity: 0.5;
}

.pc-empty-list p {
  margin: 0;
  font-size: 12.5px;
}

.pc-list-hint {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 12px;
  color: var(--pc-text-3);
  font-size: 11.5px;
}

.pc-list-more {
  cursor: pointer;
  color: var(--pc-accent);
}

.pc-list-more:hover {
  text-decoration: underline;
}

/* ---- 通知声音面板 ---- */
.pc-sound-panel {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 10;
  padding: 14px 16px 16px;
  background: var(--pc-panel);
  border-top: 1px solid var(--pc-line);
  box-shadow: 0 -8px 24px rgba(15, 23, 42, 0.08);
  animation: pcSlideUp 0.18s ease both;
}

.pc-sound-panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--pc-text);
}

.pc-icon-btn-sm {
  width: 26px;
  height: 26px;
  border: none;
  background: transparent;
  border-radius: 6px;
  cursor: pointer;
  color: var(--pc-text-2);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.pc-icon-btn-sm:hover {
  background: #f1f5f9;
  color: var(--pc-text);
}

.pc-sound-options {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.pc-sound-option {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 0.16s ease;
}

.pc-sound-option:hover {
  background: #f5f7fa;
}

.pc-sound-option.selected {
  background: var(--pc-accent-soft);
}

.pc-sound-option input[type='radio'] {
  accent-color: var(--pc-accent);
  cursor: pointer;
}

.pc-sound-label {
  flex: 1;
  font-size: 12.5px;
  color: var(--pc-text);
}

.pc-preview-btn {
  width: 26px;
  height: 26px;
  border: none;
  background: #f1f5f9;
  border-radius: 50%;
  cursor: pointer;
  color: var(--pc-text-2);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 9px;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.pc-preview-btn:hover {
  background: var(--pc-accent);
  color: #fff;
}

/* ==================== 右侧聊天区 ==================== */
.pc-chat-area {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  background: var(--pc-panel);
  border: 1px solid #e8ecf1;
  border-radius: 12px;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.04);
  overflow: hidden;
}

.pc-chat-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: var(--pc-panel);
}

.pc-empty-icon {
  width: 68px;
  height: 68px;
  margin-bottom: 18px;
  border-radius: 50%;
  background: var(--pc-accent-soft);
  display: flex;
  align-items: center;
  justify-content: center;
}

.pc-empty-icon i {
  font-size: 26px;
  color: var(--pc-accent);
}

.pc-chat-empty h3 {
  margin: 0 0 6px;
  font-size: 17px;
  font-weight: 600;
  color: var(--pc-text);
}

.pc-chat-empty p {
  margin: 0;
  font-size: 12.5px;
  color: var(--pc-text-3);
}

.pc-chat-window {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
  background: var(--pc-panel);
  overflow: hidden;
}

/* ---- 会话头部 ---- */
.pc-chat-header {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 20px;
  background: var(--pc-panel);
  border-bottom: 1px solid var(--pc-line);
}

.pc-chat-header-left {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.pc-contact-avatar.pc-avatar-sm {
  width: 38px;
  height: 38px;
  font-size: 14px;
}

.pc-contact-avatar.pc-avatar-xs {
  width: 30px;
  height: 30px;
  font-size: 11px;
}

.pc-chat-header-info {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.pc-chat-header-name {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--pc-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.pc-chat-header-status {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  align-self: flex-start;
  padding: 1px 8px;
  border-radius: 10px;
  background: var(--pc-bg);
  border: 1px solid var(--pc-line-soft);
  font-size: 10.5px;
  color: var(--pc-text-3);
}

.pc-chat-header-status.online {
  color: #16a34a;
  background: #f0fdf4;
  border-color: #dcfce7;
}

.pc-status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  display: inline-block;
}

.pc-status-dot.online {
  background: #16a34a;
}

.pc-status-dot.offline {
  background: #cbd5e1;
}

.pc-chat-header-right {
  display: flex;
  align-items: center;
  flex-shrink: 0;
}

.pc-typing-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  color: var(--pc-accent);
}

.pc-typing-dots {
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.pc-typing-dots span {
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: var(--pc-accent);
  animation: pcBounce 1.4s infinite both;
}

.pc-typing-dots span:nth-child(2) {
  animation-delay: 0.2s;
}

.pc-typing-dots span:nth-child(3) {
  animation-delay: 0.4s;
}

/* ---- 消息列表 ---- */
.pc-message-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 24px 20px;
  background: var(--pc-bg);
  scrollbar-width: thin;
  scrollbar-color: #dadce0 transparent;
}

.pc-message-list::-webkit-scrollbar {
  width: 6px;
}

.pc-message-list::-webkit-scrollbar-track {
  background: transparent;
}

.pc-message-list::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.pc-message-list::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.pc-loading-hint {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
  padding: 14px;
  font-size: 11.5px;
  color: var(--pc-text-3);
}

.pc-date-divider {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 18px 0;
}

.pc-date-divider::before,
.pc-date-divider::after {
  content: '';
  flex: 1;
  height: 1px;
  background: var(--pc-line);
}

.pc-date-divider span {
  font-size: 10.5px;
  color: var(--pc-text-3);
  white-space: nowrap;
}

.pc-message-wrapper {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: 8px;
  margin-bottom: 14px;
  animation: pcMsgIn 0.18s ease both;
}

.pc-message-wrapper.sent {
  flex-direction: row-reverse;
}

.pc-message-wrapper.received {
  justify-content: flex-start;
}

.pc-avatar-spacer {
  flex-shrink: 0;
}

.pc-message-ip-region {
  width: 100%;
  padding: 0 4px;
  margin-bottom: 4px;
  font-size: 10px;
  color: var(--pc-text-3);
}

.pc-message-wrapper.sent .pc-message-ip-region {
  text-align: right;
}

/* ---- 气泡基础 ---- */
.pc-message-bubble {
  position: relative;
  max-width: 65%;
  padding: 9px 13px;
  border-radius: 14px;
  line-height: 1.55;
  word-break: break-word;
}

.pc-message-bubble.sent {
  background: var(--pc-accent);
  color: #fff;
  border-bottom-right-radius: 4px;
  box-shadow: 0 1px 2px rgba(30, 136, 229, 0.25);
}

.pc-message-bubble.received {
  background: var(--pc-panel);
  color: var(--pc-text);
  border: 1px solid #e8ecf1;
  border-bottom-left-radius: 4px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.pc-message-bubble.recalled {
  background: #f1f5f9 !important;
  color: var(--pc-text-3) !important;
  border: none !important;
  border-radius: 10px !important;
  box-shadow: none !important;
}

.pc-recalled-content {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 11.5px;
  font-style: italic;
}

.pc-message-text {
  font-size: 13.5px;
  line-height: 1.6;
}

.pc-message-text :deep(a) {
  color: inherit;
  text-decoration: underline;
}

.pc-message-meta {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  gap: 6px;
  margin-top: 3px;
}

.pc-message-time {
  font-size: 10.5px;
  opacity: 0.85;
  font-variant-numeric: tabular-nums;
}

.pc-message-bubble.sent .pc-message-time {
  color: rgba(255, 255, 255, 0.8);
}

.pc-message-bubble.received .pc-message-time {
  color: var(--pc-text-3);
}

.pc-message-status {
  display: flex;
  align-items: center;
}

.pc-retry-btn {
  border: none;
  background: #fff;
  color: var(--pc-danger);
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 10px;
  font-family: inherit;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.pc-retry-btn:hover {
  background: #fef2f2;
}

/* ---- 语音消息：轻蓝胶囊 + 播放圆钮 + 波形 ---- */
.pc-message-bubble.pc-bubble-voice {
  padding: 8px 12px;
  background: var(--pc-accent-soft);
  color: var(--pc-accent);
  border: 1px solid var(--pc-accent-line);
  box-shadow: none;
}

.pc-message-bubble.pc-bubble-voice.sent {
  background: var(--pc-accent);
  color: #fff;
  border-color: var(--pc-accent);
}

.pc-voice-msg {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 84px;
  cursor: pointer;
  user-select: none;
}

.pc-voice-msg.sent {
  flex-direction: row-reverse;
}

.pc-voice-play {
  width: 24px;
  height: 24px;
  flex-shrink: 0;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(255, 255, 255, 0.9);
  color: var(--pc-accent);
}

.pc-voice-msg.sent .pc-voice-play {
  background: rgba(255, 255, 255, 0.22);
  color: #fff;
}

.pc-voice-msg-icon {
  font-size: 9px;
  line-height: 1;
}

.pc-voice-msg-bars {
  flex: 1;
  min-width: 0;
  height: 18px;
  display: flex;
  align-items: center;
  gap: 2px;
}

.pc-voice-msg-bar {
  width: 2px;
  height: 8px;
  border-radius: 1px;
  background: currentColor;
  opacity: 0.5;
  transform-origin: center;
}

.pc-voice-msg-bar:nth-child(1) { height: 7px; }
.pc-voice-msg-bar:nth-child(2) { height: 12px; }
.pc-voice-msg-bar:nth-child(3) { height: 16px; }
.pc-voice-msg-bar:nth-child(4) { height: 10px; }
.pc-voice-msg-bar:nth-child(5) { height: 6px; }

.pc-voice-msg.playing .pc-voice-msg-bar {
  animation: pcVoiceMsgBar 0.9s ease-in-out infinite;
}

.pc-voice-msg.playing .pc-voice-msg-bar:nth-child(1) { animation-delay: 0s; }
.pc-voice-msg.playing .pc-voice-msg-bar:nth-child(2) { animation-delay: 0.12s; }
.pc-voice-msg.playing .pc-voice-msg-bar:nth-child(3) { animation-delay: 0.24s; }
.pc-voice-msg.playing .pc-voice-msg-bar:nth-child(4) { animation-delay: 0.36s; }
.pc-voice-msg.playing .pc-voice-msg-bar:nth-child(5) { animation-delay: 0.48s; }

.pc-voice-msg-duration {
  flex-shrink: 0;
  font-size: 10.5px;
  opacity: 0.85;
  font-variant-numeric: tabular-nums;
}

/* ---- 图片 / 视频：统一媒体卡片 ---- */
.pc-message-bubble.pc-bubble-media {
  padding: 5px;
  background: var(--pc-panel);
  color: var(--pc-text);
  border: 1px solid #e8ecf1;
  border-radius: 12px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.pc-message-bubble.pc-bubble-media.sent {
  background: var(--pc-panel);
  color: var(--pc-text);
  border-color: #e8ecf1;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.pc-bubble-media .pc-message-meta {
  padding: 5px 6px 2px;
  margin-top: 0;
}

.pc-bubble-media .pc-message-time {
  color: var(--pc-text-3) !important;
}

.pc-image-container {
  position: relative;
  max-width: 280px;
  border-radius: 9px;
  overflow: hidden;
  background: #f1f5f9;
}

.pc-message-image {
  display: block;
  width: 100%;
  max-height: 240px;
  object-fit: cover;
  border-radius: 9px;
  opacity: 0;
  cursor: zoom-in;
  transition: opacity 0.25s ease;
}

.pc-image-loading {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(248, 250, 252, 0.7);
  color: var(--pc-text-2);
  font-size: 16px;
}

.pc-video-container {
  position: relative;
  max-width: 300px;
  border-radius: 9px;
  overflow: hidden;
  background: #0f172a;
}

.pc-message-video {
  display: block;
  width: 100%;
  max-height: 260px;
  border-radius: 9px;
  background: #000;
}

.pc-media-tag {
  position: absolute;
  top: 8px;
  left: 8px;
  z-index: 2;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 3px 8px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.92);
  border: 1px solid var(--pc-accent-line);
  color: var(--pc-accent);
  font-size: 10px;
  font-weight: 500;
  pointer-events: none;
  backdrop-filter: blur(4px);
}

/* ---- 撤回按钮 ---- */
.pc-recall-btn {
  flex-shrink: 0;
  width: 26px;
  height: 26px;
  margin: 0 1px;
  border: none;
  background: transparent;
  border-radius: 50%;
  cursor: pointer;
  color: var(--pc-text-3);
  font-size: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: 0;
  transition: opacity 0.15s ease, background-color 0.15s ease, color 0.15s ease;
}

.pc-message-wrapper:hover .pc-recall-btn {
  opacity: 1;
}

.pc-recall-btn:hover {
  background: #fee2e2;
  color: var(--pc-danger);
}

/* ==================== 输入区 ==================== */
.pc-input-area {
  position: relative;
  flex-shrink: 0;
  padding: 12px 20px 16px;
  background: var(--pc-panel);
  border-top: 1px solid var(--pc-line);
}

.pc-composer {
  padding: 6px 8px 8px;
  background: var(--pc-bg);
  border: 1px solid var(--pc-line);
  border-radius: 12px;
  transition: background-color 0.18s ease, border-color 0.18s ease, box-shadow 0.18s ease;
}

.pc-composer:focus-within {
  background: var(--pc-panel);
  border-color: #bfdbfe;
  box-shadow: 0 0 0 3px rgba(30, 136, 229, 0.08);
}

.pc-input-toolbar {
  display: flex;
  gap: 2px;
  padding: 0 2px 4px;
}

.pc-toolbar-btn {
  width: 30px;
  height: 30px;
  border: none;
  background: transparent;
  border-radius: 6px;
  cursor: pointer;
  color: var(--pc-text-2);
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.pc-toolbar-btn:hover {
  background: #eef2f7;
  color: var(--pc-accent);
}

.pc-toolbar-ai {
  color: var(--pc-accent);
  background: var(--pc-accent-soft);
}

.pc-toolbar-ai:hover {
  background: #dbeafe;
  color: var(--pc-accent-hover);
}

.pc-input-row {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 0 2px;
}

.pc-input-field {
  flex: 1;
  min-width: 0;
  padding: 6px 4px;
  border: none;
  background: transparent;
  outline: none;
  resize: none;
  overflow-y: hidden;
  font-size: 13.5px;
  font-family: inherit;
  line-height: 1.5;
  color: var(--pc-text);
}

.pc-input-field::placeholder {
  color: var(--pc-text-3);
}

.pc-send-btn {
  flex-shrink: 0;
  width: 36px;
  height: 36px;
  border: none;
  border-radius: 9px;
  background: var(--pc-accent);
  color: #fff;
  font-size: 13px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease;
}

.pc-send-btn:hover:not(:disabled) {
  background: var(--pc-accent-hover);
}

.pc-send-btn:disabled {
  background: #e2e8f0;
  color: var(--pc-text-3);
  cursor: not-allowed;
}

/* ---- 按住说话 ---- */
.pc-voice-btn {
  flex-shrink: 0;
  width: 36px;
  height: 36px;
  border: none;
  border-radius: 50%;
  background: #eef2f7;
  color: var(--pc-text-2);
  font-size: 13px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.pc-voice-btn:hover {
  background: var(--pc-accent-soft);
  color: var(--pc-accent);
}

.pc-voice-btn.pc-voice-active {
  background: var(--pc-danger);
  color: #fff;
  animation: pcVoicePulse 1.4s ease-in-out infinite;
}

.pc-voice-overlay {
  position: absolute;
  left: 20px;
  right: 20px;
  bottom: calc(100% + 10px);
  z-index: 100;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  padding: 18px 24px 14px;
  background: var(--pc-panel);
  border: 1px solid var(--pc-line);
  border-radius: 12px;
  box-shadow: 0 12px 32px rgba(15, 23, 42, 0.12);
}

.pc-voice-wave {
  display: flex;
  align-items: center;
  gap: 3px;
  height: 40px;
}

.pc-wave-bar {
  width: 3px;
  border-radius: 2px;
  background: var(--pc-accent);
  animation: pcWaveAnim 0.6s ease-in-out infinite alternate;
}

.pc-wave-bar.is-live {
  animation: none;
  transition: height 0.08s linear;
}

.pc-voice-text {
  width: 100%;
  max-height: 72px;
  min-height: 22px;
  overflow-y: auto;
  font-size: 12.5px;
  line-height: 1.6;
  text-align: center;
  word-break: break-all;
}

.pc-voice-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--pc-text-3);
}

.pc-voice-timer {
  color: var(--pc-text);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.pc-rec-dot {
  font-size: 7px;
  color: var(--pc-danger);
  animation: pcVoicePulse 1.2s ease-in-out infinite;
}

.pc-voice-progress {
  width: 100%;
  height: 4px;
  border-radius: 2px;
  background: var(--pc-line-soft);
  overflow: hidden;
}

.pc-voice-progress-bar {
  height: 100%;
  background: var(--pc-accent);
  transition: width 0.1s linear;
}

.pc-voice-progress.urgent .pc-voice-progress-bar {
  background: var(--pc-danger);
}

.pc-voice-tip {
  padding: 3px 12px;
  border-radius: 10px;
  background: var(--pc-bg);
  color: var(--pc-text-3);
  font-size: 10.5px;
}

.pc-voice-tip.cancel {
  background: var(--pc-danger);
  color: #fff;
}

.pc-voice-fade-enter-active,
.pc-voice-fade-leave-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}

.pc-voice-fade-enter-from,
.pc-voice-fade-leave-to {
  opacity: 0;
  transform: translateY(6px);
}

/* ==================== 错误提示 ==================== */
.pc-error-toast {
  position: fixed;
  top: 24px;
  left: 50%;
  z-index: 2000;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 18px;
  border-radius: 10px;
  background: var(--pc-panel);
  border: 1px solid #fecaca;
  border-left: 3px solid var(--pc-danger);
  color: #b91c1c;
  font-size: 12.5px;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.12);
  white-space: nowrap;
}

.pc-error-toast i {
  color: var(--pc-danger);
}

.pc-toast-enter-active {
  animation: pcToastIn 0.2s ease both;
}

.pc-toast-leave-active {
  animation: pcToastIn 0.2s ease reverse both;
}

/* ==================== 动画 ==================== */
@keyframes pcMsgIn {
  from { opacity: 0; transform: translateY(4px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes pcBounce {
  0%, 80%, 100% { transform: scale(0.6); opacity: 0.4; }
  40% { transform: scale(1); opacity: 1; }
}

@keyframes pcSlideUp {
  from { opacity: 0; transform: translateY(100%); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes pcToastIn {
  from { opacity: 0; transform: translate(-50%, -12px); }
  to { opacity: 1; transform: translate(-50%, 0); }
}

@keyframes pcVoicePulse {
  0%, 100% { box-shadow: 0 0 0 0 rgba(220, 38, 38, 0.35); }
  50% { box-shadow: 0 0 0 8px rgba(220, 38, 38, 0); }
}

@keyframes pcWaveAnim {
  0% { height: 6px; opacity: 0.4; }
  50% { height: 30px; opacity: 1; }
  100% { height: 10px; opacity: 0.6; }
}

@keyframes pcVoiceMsgBar {
  0%, 100% { transform: scaleY(0.55); opacity: 0.45; }
  50% { transform: scaleY(1); opacity: 1; }
}

/* ==================== 窄屏适配 ==================== */
@media (max-width: 1000px) {
  .pc-sidebar {
    width: 260px;
    min-width: 240px;
  }
}

@media (max-width: 760px) {
  .pc-layout {
    gap: 10px;
    padding: 10px;
  }

  .pc-sidebar {
    width: 220px;
    min-width: 200px;
  }

  .pc-message-list {
    padding: 14px 14px 16px;
  }

  .pc-input-area {
    padding: 10px 12px 12px;
  }

  .pc-message-bubble {
    max-width: 76%;
  }
}
</style>
