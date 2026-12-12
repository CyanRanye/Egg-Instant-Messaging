<template>
  <div class="gc-layout">
    <!-- 左侧群列表 -->
    <aside class="gc-sidebar">
      <div class="gc-sidebar-top">
        <div class="gc-sidebar-header">
          <div class="gc-title-block">
            <h2>群聊消息</h2>
            <span class="gc-title-sub">群组会话</span>
          </div>
          <div class="gc-header-actions">
            <button class="gc-icon-btn" :class="{ active: soundEnabled }" @click="toggleSoundPanel" title="消息通知">
              <i :class="soundEnabled ? 'fas fa-volume-up' : 'fas fa-volume-mute'"></i>
            </button>
          </div>
        </div>
        <div class="gc-search-box">
          <i class="fas fa-search gc-search-icon"></i>
          <input
            v-model="searchKeyword"
            type="text"
            placeholder="搜索群聊..."
            autocomplete="off"
          />
        </div>
      </div>

      <div class="gc-group-list" @scroll="onGroupListScroll">
        <div
          v-for="group in filteredGroups"
          :key="group.groupId"
          class="gc-group-item"
          :class="{ active: currentGroupId === group.groupId }"
          @click="selectGroup(group)"
        >
          <div class="gc-group-avatar" :style="groupAvatarStyle(group)">
            <template v-if="!group.avatar">{{ groupAvatarLetter(group.groupName) }}</template>
          </div>
          <div class="gc-group-body">
            <div class="gc-group-row">
              <span class="gc-group-name">{{ group.groupName }}</span>
              <span v-if="unreadBadges[group.groupId]" class="gc-unread-badge"></span>
            </div>
            <div class="gc-group-row">
              <span class="gc-group-preview">{{ group.lastMessage || '暂无消息' }}</span>
              <span v-if="group.lastMessageTime" class="gc-group-time">{{ formatTime(group.lastMessageTime) }}</span>
            </div>
            <div class="gc-group-meta">
              {{ group.memberCount || 0 }} 名成员{{ group.description ? ' · ' + group.description : '' }}
            </div>
          </div>
        </div>
        <div v-if="groupsLoading" class="gc-list-hint">
          <i class="fas fa-spinner fa-spin"></i> 加载中...
        </div>
        <div v-else-if="filteredGroups.length === 0" class="gc-empty-list">
          <i class="fas fa-users"></i>
          <p>{{ searchKeyword ? '未找到匹配的群聊' : '暂无群聊，请联系管理员创建' }}</p>
        </div>
        <div v-if="groupsLoadingMore" class="gc-list-hint">
          <i class="fas fa-spinner fa-spin"></i> 加载更多...
        </div>
        <div
          v-else-if="groupsHasMore && !groupsLoading"
          class="gc-list-hint gc-list-more"
          @click="loadMoreGroups"
        >
          加载更多
        </div>
      </div>

      <div v-if="soundPanelVisible" class="gc-sound-panel" @click.stop>
        <div class="gc-sound-panel-header">
          <span>消息通知声音</span>
          <button class="gc-icon-btn-sm" @click="soundPanelVisible = false">
            <i class="fas fa-times"></i>
          </button>
        </div>
        <div class="gc-sound-options">
          <label
            v-for="option in soundOptions"
            :key="option.value"
            class="gc-sound-option"
            :class="{ selected: soundSetting === option.value }"
          >
            <input
              type="radio"
              :value="option.value"
              v-model="soundSetting"
              @change="onSoundChange"
            />
            <span class="gc-sound-label">{{ option.label }}</span>
            <button
              v-if="option.value !== 'off'"
              class="gc-preview-btn"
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
    <main class="gc-chat-area">
      <div v-if="!currentGroup" class="gc-chat-empty">
        <div class="gc-empty-icon">
          <i class="fas fa-users"></i>
        </div>
        <h3>群聊</h3>
        <p>选择一个群聊开始聊天</p>
      </div>

      <div v-else class="gc-chat-window">
        <div class="gc-chat-main">
        <header class="gc-chat-header">
          <div class="gc-chat-header-left">
            <div class="gc-group-avatar gc-avatar-sm" :style="groupAvatarStyle(currentGroupInfo || { groupName: currentGroup })">
              <template v-if="!currentGroupInfo?.avatar">{{ groupAvatarLetter(currentGroup) }}</template>
            </div>
            <div class="gc-chat-header-info">
              <div class="gc-chat-header-name">{{ currentGroup }}</div>
              <div class="gc-chat-header-status">
                <span class="gc-status-dot" :class="socketConnected ? 'online' : 'offline'"></span>
                {{ currentGroupMemberCount || 0 }} 名成员 · {{ socketConnected ? '已连接' : '连接中...' }}
              </div>
            </div>
          </div>
          <div class="gc-chat-header-actions">
            <button
              class="gc-member-toggle"
              :class="{ active: memberPanelOpen }"
              @click="toggleMemberPanel"
              :title="memberPanelOpen ? '收起群成员' : '查看群成员'"
            >
              <i class="fas fa-users"></i>
              <span>{{ membersTotal || currentGroupMemberCount || 0 }}</span>
            </button>
          </div>
        </header>

        <div class="gc-message-list" ref="chatMessagesRef" @scroll="handleScroll">
          <div v-if="isLoadingMore" class="gc-loading-hint">
            <i class="fas fa-spinner fa-spin"></i> 加载历史消息...
          </div>
          <div v-if="isLoading" class="gc-loading-hint">
            <i class="fas fa-spinner fa-spin"></i> 加载中...
          </div>

          <template v-for="(msg, index) in messages" :key="msg.id || index">
            <div v-if="msg.type === 'divider'" class="gc-date-divider">
              <span>{{ msg.text }}</span>
            </div>
            <div v-else-if="msg.type === 'system'" class="gc-system-msg">
              <span>{{ msg.content }}</span>
            </div>
            <div
              v-else
              class="gc-message-wrapper"
              :class="msg.type"
            >
              <!--
                昵称与 IP 属地合并成气泡上方的一行：拆成两行时头部会有两三行小字，
                视觉上比消息本身还重；合并后左对齐气泡起点、右对齐自己的气泡
              -->
              <div
                v-if="msg.type === 'received' || msg.ipRegion"
                class="gc-message-meta"
              >
                <span
                  v-if="msg.type === 'received'"
                  class="gc-sender-name"
                  :title="msg.senderNickname || msg.sender"
                >{{ msg.senderNickname || msg.sender }}</span>
                <span v-if="msg.ipRegion" class="gc-message-ip-region">IP属地：{{ msg.ipRegion }}</span>
              </div>
              <div class="gc-avatar-spacer">
                <!-- 小悠没有账号，头像走固定机器人样式 -->
                <div v-if="msg.isBot" class="gc-member-avatar gc-bot-avatar">
                  <i class="fas fa-robot"></i>
                </div>
                <div
                  v-else-if="msg.avatarUrl"
                  class="gc-member-avatar clickable-avatar"
                  :style="{ backgroundImage: 'url(' + msg.avatarUrl + ')' }"
                  @click.stop="openAvatarMenu(msg, $event)"
                  title="查看资料 / 发起密聊"
                ></div>
                <div
                  v-else
                  class="gc-member-avatar gc-default-avatar clickable-avatar"
                  @click.stop="openAvatarMenu(msg, $event)"
                  title="查看资料 / 发起密聊"
                >
                  {{ msg.avatarLetter }}
                </div>
              </div>
              <div
                class="gc-message-bubble"
                :class="{
                  sent: msg.type === 'sent',
                  received: msg.type === 'received',
                  'gc-bubble-bot': msg.isBot,
                  'gc-bubble-voice': !!msg.voiceUrl,
                  'gc-bubble-media': !!(msg.imageUrl || msg.videoUrl)
                }"
              >
                <div v-if="msg.pending" class="gc-bot-thinking">
                  <span></span><span></span><span></span>
                  <em>小悠正在思考</em>
                </div>
                <div
                  v-if="msg.voiceUrl"
                  class="gc-voice-msg"
                  :class="{ sent: msg.type === 'sent', playing: playingVoiceId === msg.id }"
                  :style="voiceBubbleStyle(msg)"
                  @click.stop="toggleVoicePlay(msg)"
                  :title="playingVoiceId === msg.id ? '点击暂停' : '点击播放'"
                >
                  <span class="gc-voice-play">
                    <i
                      class="gc-voice-msg-icon"
                      :class="playingVoiceId === msg.id ? 'fas fa-pause' : 'fas fa-play'"
                    ></i>
                  </span>
                  <span class="gc-voice-msg-bars">
                    <span v-for="n in 5" :key="n" class="gc-voice-msg-bar"></span>
                  </span>
                  <span class="gc-voice-msg-duration">{{ msg.voiceDuration || 1 }}″</span>
                </div>
                <template v-if="msg.imageUrl">
                  <div class="gc-image-container">
                    <img
                      :src="msg.imageUrl"
                      class="gc-message-image"
                      loading="lazy"
                      @load="onImageLoad($event, msg)"
                      @error="onImageError(msg)"
                      @click.stop="imagePreviewUrl = msg.imageUrl"
                      alt="图片消息"
                    />
                    <div v-if="msg.imageLoading" class="gc-image-loading">
                      <i class="fas fa-spinner fa-spin"></i>
                    </div>
                  </div>
                </template>
                <div v-if="msg.videoUrl" class="gc-video-container">
                  <video
                    :src="msg.videoUrl"
                    class="gc-message-video"
                    controls
                    preload="metadata"
                    playsinline
                  ></video>
                  <span class="gc-media-tag"><i class="fas fa-video"></i> 视频</span>
                </div>
                <div v-if="msg.content" class="gc-message-text" v-html="msg.content"></div>
                <div class="gc-message-time">
                  {{ msg.time }}
                  <span v-if="msg.sendState === 'failed'" class="gc-send-failed">
                    {{ msg.failReason || '发送失败' }}
                  </span>
                </div>
              </div>
            </div>
          </template>
        </div>

        <footer class="gc-input-area">
          <div class="gc-composer">
            <div class="gc-input-toolbar">
              <button class="gc-toolbar-btn" @click="triggerFileInput" title="发送图片">
                <i class="fas fa-image"></i>
              </button>
              <button class="gc-toolbar-btn" @click="triggerVideoInput" title="发送视频（仅 MP4）">
                <i class="fas fa-video"></i>
              </button>
              <button
                class="gc-toolbar-btn gc-toolbar-ai"
                @click="openAssistant"
                title="群聊助手：刷屏太多？让 AI 帮你划重点"
              >
                <i class="fas fa-layer-group"></i>
              </button>
              <!-- 小悠：仅在群主已开启且管理员未停用时出现，全员可用 -->
              <button
                v-if="botStatus?.available"
                class="gc-toolbar-btn gc-toolbar-bot"
                :disabled="botPending"
                @click="summonBot"
                :title="botPending ? '小悠正在思考…' : '召唤小悠：由它接一句当前话题'"
              >
                <i class="fas" :class="botPending ? 'fa-spinner fa-spin' : 'fa-robot'"></i>
              </button>
            </div>
            <div class="gc-input-row">
              <textarea
                v-model="messageText"
                maxlength="2000"
                class="gc-input-field"
                placeholder="输入消息..."
                rows="1"
                @keydown="handleKeydown"
                @input="onInputChange"
                ref="messageInputRef"
              ></textarea>
              <button
                v-if="voiceSupported"
                class="gc-voice-btn"
                :class="{ 'gc-voice-active': isRecording }"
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
                class="gc-send-btn"
                :disabled="!messageText.trim()"
                @click="sendMessage"
                title="发送"
              >
                <i class="fas fa-paper-plane"></i>
              </button>
            </div>
          </div>
          <transition name="gc-voice-fade">
            <div v-if="isRecording || isEncodingVoice" class="gc-voice-overlay">
              <div class="gc-voice-wave">
                <span
                  v-for="n in 20"
                  :key="n"
                  class="gc-wave-bar"
                  :class="{ 'is-live': isRecording }"
                  :style="isRecording ? liveBarStyle(n) : { animationDelay: (n * 0.05) + 's' }"
                ></span>
              </div>
              <div class="gc-voice-text">
                <span v-if="isEncodingVoice" class="gc-voice-hint">
                  <i class="fas fa-spinner fa-spin"></i>
                  正在发送语音…
                </span>
                <span v-else class="gc-voice-hint gc-voice-timer">
                  <i class="fas fa-circle gc-rec-dot"></i>
                  {{ voiceElapsedText }} / 1:00
                </span>
              </div>
              <div class="gc-voice-progress" :class="{ urgent: voiceProgressPercent > 83 }">
                <div class="gc-voice-progress-bar" :style="{ width: voiceProgressPercent + '%' }"></div>
              </div>
              <div class="gc-voice-tip" :class="{ cancel: willCancelVoice }">
                {{ willCancelVoice ? '松开手指，取消发送' : '上滑取消 · 松手发送' }}
              </div>
            </div>
          </transition>
          <input
            type="file"
            ref="fileInputRef"
            style="display: none"
            accept="image/*"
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

        <!-- 群成员 / 群信息面板 -->
        <aside v-if="memberPanelOpen" class="gc-member-panel">
          <header class="gc-member-panel-head">
            <div class="gc-member-panel-title">
              <i class="fas fa-users"></i>
              群成员
              <span>{{ membersTotal || currentGroupMemberCount || 0 }}</span>
            </div>
            <button class="gc-member-panel-close" @click="memberPanelOpen = false" title="收起">
              <i class="fas fa-xmark"></i>
            </button>
          </header>

          <div v-if="currentGroupInfo" class="gc-group-info">
            <div class="gc-group-info-row">
              <div class="gc-group-info-avatar" :style="groupAvatarStyle(currentGroupInfo)">
                <template v-if="!currentGroupInfo.avatar">{{ groupAvatarLetter(currentGroup) }}</template>
              </div>
              <div class="gc-group-info-text">
                <div class="gc-group-info-name">{{ currentGroupInfo.groupName }}</div>
                <div class="gc-group-info-sub">{{ membersTotal || currentGroupMemberCount || 0 }} 名成员</div>
              </div>
            </div>
            <p class="gc-group-info-desc">{{ currentGroupInfo.description || '暂无群介绍' }}</p>
          </div>

          <div class="gc-member-list" @scroll="onMembersScroll">
            <div v-if="isLoadingMembers" class="gc-member-hint">
              <i class="fas fa-spinner fa-spin"></i> 加载成员...
            </div>
            <div
              v-for="member in groupMembers"
              :key="member.username"
              class="gc-member-item"
              @click="openMemberProfile(member)"
            >
              <div class="gc-member-item-avatar" :style="memberAvatarStyle(member)">
                <template v-if="!memberHasAvatar(member)">
                  {{ getAvatarLetter(member) }}
                </template>
              </div>
              <div class="gc-member-item-body">
                <div class="gc-member-item-name">
                  <span class="gc-member-name-text">{{ member.nickname || member.username }}</span>
                  <span v-if="member.isOwner" class="gc-member-role owner">群主</span>
                  <span v-else-if="member.isSelf" class="gc-member-role self">我</span>
                </div>
                <div class="gc-member-item-account">{{ member.username }}</div>
              </div>
              <button
                v-if="!member.isSelf"
                class="gc-member-secret"
                @click.stop="startMemberSecret(member)"
                title="发起密聊"
              >
                <i class="fas fa-lock"></i>
              </button>
            </div>
            <div v-if="membersLoadingMore" class="gc-member-hint">
              <i class="fas fa-spinner fa-spin"></i> 加载更多...
            </div>
            <div v-else-if="!membersHasMore && groupMembers.length" class="gc-member-hint">
              已显示全部成员
            </div>
            <div v-if="!isLoadingMembers && !groupMembers.length" class="gc-member-hint">
              暂无成员
            </div>
          </div>
        </aside>
      </div>
    </main>

    <transition name="gc-toast">
      <div v-if="errorMessage" class="gc-error-toast">
        <i class="fas fa-exclamation-circle"></i>
        {{ errorMessage }}
      </div>
    </transition>

    <!-- 群聊助手：与私聊助手同一个组件，靠 variant 切换档位与文案。
         key 绑定当前群：换群时强制重建，避免上一个群的重点残留 -->
    <ReplyAssistant
      :key="currentGroupId || 'none'"
      variant="group"
      :visible="assistantVisible"
      :snapshot="groupAssistantSnapshot"
      :context-name="currentGroup || ''"
      :member-count="currentGroupMemberCount"
      @close="closeAssistant"
    />

    <!-- 统一图片查看器：点击聊天图片在应用内预览，避免打开 Electron 原生窗口 -->
    <ImageViewer v-model="imagePreviewUrl" />

    <!-- 群成员头像操作菜单：查看资料 / 发起密聊 -->
    <AvatarActionMenu
      :visible="avatarMenu.visible"
      :menu-style="avatarMenu.style"
      @view-profile="onAvatarViewProfile"
      @start-secret-chat="onAvatarStartSecret"
    />
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted, nextTick, reactive, inject, watch } from 'vue'
import { kickToLogin } from '@/js/common/desktop-nav.js'
import { getCachedPublicIp } from '@/js/common/ip-client.js'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'
import { attachHeartbeat } from '../../../utils/wsHeartbeat'
import { useScrollPagedList, watchDebounced, DEFAULT_PAGE_SIZE } from '@/js/common/use-scroll-paged-list.js'
import { buildWsUrl } from '../../../js/common/ws-url.js'
import { useVoiceRecorder, isVoiceRecordSupported, MAX_VOICE_SECONDS } from '@/composables/useVoiceRecorder.js'
import { buildGroupAssistSnapshot } from '@/composables/useAiAssist.js'
import ReplyAssistant from '@/components/ReplyAssistant.vue'
import ImageViewer from '@/components/ImageViewer.vue'
import AvatarActionMenu from '@/components/AvatarActionMenu.vue'
import { useSecretChatStore } from '@/stores/secretChat.js'
import { useAvatar } from '@/composables/useAvatar.js'
import { useChatSound } from '@/composables/useChatSound.js'
import { formatTime, isSameDay, isYesterday, toLocalDateTimeString, getDateDividerText, shouldInsertDateDivider } from '@/composables/useChatTime.js'
import {
  getGroupChatSummaries,
  getGroupChatHistory,
  getOlderGroupMessages,
  getNewerGroupMessages,
  getCurrentUserProfile,
  getProfileByUsername,
  getGroupBotStatus,
  getGroupChatMembers,
  uploadChatVoiceFile,
  uploadChatImageFile,
  uploadChatVideoFile
} from '@/api/user/chat/GroupChat.js'

const API_BASE_URL = window.location.origin.replace(/^http:/, 'https:')

const searchKeyword = ref('')

/** 群聊摘要对象映射：接口字段 → 侧边栏展示字段 */
function mapGroupSummary(group) {
  return {
    groupId: group.groupId,
    groupName: sanitize(group.groupName),
    memberCount: group.totalMembers || 0,
    // 群头像：后端返回的是对象存储相对路径，对外统一 /uploads/ 前缀
    avatar: sanitizeAvatarUrl(group.avatar),
    description: sanitize(group.description || ''),
    // 最后一条消息：后端已把媒体消息转成 [图片]/[语音]/[视频] 占位
    lastMessage: sanitizePreview(group.lastMessage || ''),
    lastMsgType: Number(group.lastMsgType) || 0,
    lastMessageTime: group.lastMessageTime || ''
  }
}

/** 列表预览只保留纯文本，避免文本消息里的 HTML 把摘要撑变形 */
function sanitizePreview(str) {
  return sanitize(str).replace(/<[^>]*>/g, '').trim()
}

/**
 * 实时刷新群列表的"最后一条消息"预览。
 * 自己发的消息服务端也会广播回来，所以双方都能在同一个入口更新。
 */
function updateGroupLastMessage(groupId, content, time, msgType) {
  const group = groups.value.find(g => String(g.groupId) === String(groupId))
  if (!group) return

  const type = Number(msgType) || 0
  let preview = content
  if (!preview) {
    if (type === 2) preview = '[图片]'
    else if (type === 3) preview = '[语音]'
    else if (type === 4) preview = '[视频]'
  }
  group.lastMessage = sanitizePreview(preview || '')
  group.lastMsgType = type
  group.lastMessageTime = time || new Date().toISOString()
}

/** 分页拉取我加入的群聊摘要，搜索词变化后按群名关键字重新拉第一页 */
async function fetchGroupPage({ page, size, keyword }) {
  const kw = keyword === undefined ? searchKeyword.value.trim() : keyword

  const data = await getGroupChatSummaries({ page, size, keyword: kw })
  // 接口可能返回数组，也可能返回分页对象
  const pageData = Array.isArray(data)
    ? { records: data, page, total: data.length, size, totalPages: 1 }
    : (data || {})

  return {
    ...pageData,
    records: (pageData.records || []).map(mapGroupSummary)
  }
}

const {
  items: groups,
  loading: groupsLoading,
  loadingMore: groupsLoadingMore,
  hasMore: groupsHasMore,
  reload: reloadGroups,
  loadMore: loadMoreGroups,
  onScroll: onGroupListScroll
} = useScrollPagedList({
  fetchPage: fetchGroupPage,
  keyOf: group => group.groupId,
  onError: () => showError('加载群聊列表失败')
})

watchDebounced(searchKeyword, () => { reloadGroups() }, 300)

const currentGroup = ref(null)
const currentGroupInfo = ref(null)
const currentGroupId = ref(null)
const currentUserId = ref(null)
const currentGroupMemberCount = ref(0)
const messages = ref([])
const messageText = ref('')
const errorMessage = ref('')
const isLoading = ref(false)
const isLoadingMore = ref(false)
const socketConnected = ref(false)
const chatMessagesRef = ref(null)
const messageInputRef = ref(null)
const fileInputRef = ref(null)
const videoInputRef = ref(null)

/** 聊天视频上限：与后端 FileUploadService 保持一致（100MB） */
const MAX_CHAT_VIDEO_SIZE = 100 * 1024 * 1024

// 群聊助手弹窗开关；流式请求由 ReplyAssistant 内部持有
const assistantVisible = ref(false)

/**
 * 群聊小悠。
 * botStatus 由 /groups/{id}/ai-bot 返回：available=false 时工具栏不显示召唤按钮，
 * 普通成员只看得到「能不能用」，看不到群主的开关。
 */
const botStatus = ref(null)
const botPending = ref(false)
/** 占位气泡的临时 id，只用于在回复到达时精确移除 */
let botPlaceholderId = null
let botPlaceholderTimer = null
// 图片查看器当前预览地址，空字符串表示关闭
const imagePreviewUrl = ref('')

// ---- 语音消息：按住说话 → 浏览器内编码 mp3 → 统一上传 → WS 发送 ----
const voiceSupported = isVoiceRecordSupported()

const { recording: isRecording, encoding: isEncodingVoice, elapsed: voiceElapsed, level: voiceLevel,
  start: startVoiceRecording, stop: stopVoiceRecording, cancel: cancelVoiceRecording,
  dispose: disposeVoiceRecorder } = useVoiceRecorder({
  maxSeconds: MAX_VOICE_SECONDS,
  // 到 60 秒强制切断：直接"停止并发送"，和微信一致
  onAutoStop: () => { finishVoiceRecording({ auto: true }) }
})

const willCancelVoice = ref(false)
const voiceElapsedText = computed(() => {
  const total = Math.min(MAX_VOICE_SECONDS, Math.floor(voiceElapsed.value))
  return `0:${String(total).padStart(2, '0')}`
})
const voiceProgressPercent = computed(() =>
  Math.min(100, (voiceElapsed.value / MAX_VOICE_SECONDS) * 100))

/** 波形柱：实时音量驱动 */
function liveBarStyle(index) {
  const variations = [0.45, 0.75, 1, 0.6, 0.9, 0.5, 0.85, 0.65]
  const factor = variations[index % variations.length]
  const height = 5 + Math.round(30 * voiceLevel.value * factor) + Math.round(3 * factor)
  return { height: `${height}px`, opacity: 0.5 + voiceLevel.value * 0.5 }
}

const avatarCache = reactive({})
const { getAvatarLetter } = useAvatar({ avatarCache })
const unreadBadges = reactive({})

const chatTargetGroupName = inject('chatTargetGroupName', null)
const navigateTo = inject('navigateTo')

/**
 * 点群聊消息头像查看发送者资料。
 * 小悠机器人（msg.isBot）没有用户档案，点击不跳转。
 */
function viewProfile(msg) {
  if (!msg || msg.isBot) return
  const user = msg.sender
  if (!user) return
  navigateTo('profile', { user })
}

/** 群成员头像操作菜单：查看资料 / 发起密聊 */
const secretStore = useSecretChatStore()
const avatarMenu = reactive({ visible: false, user: '', style: {} })
function openAvatarMenu(msg, event) {
  if (!msg || msg.isBot || !msg.sender) return
  const rect = event.currentTarget.getBoundingClientRect()
  avatarMenu.visible = true
  avatarMenu.user = msg.sender
  avatarMenu.style = {
    top: Math.min(rect.bottom + 6, window.innerHeight - 100) + 'px',
    left: Math.min(rect.left, window.innerWidth - 160) + 'px'
  }
}
function closeAvatarMenu() {
  avatarMenu.visible = false
}
function onAvatarViewProfile() {
  const user = avatarMenu.user
  closeAvatarMenu()
  navigateTo('profile', { user })
}
function onAvatarStartSecret() {
  const user = avatarMenu.user
  closeAvatarMenu()
  if (!secretStore.isEnabled()) {
    showError('你当前未开启密聊接收，请先在系统设置中开启')
    return
  }
  navigateTo('secret-chat', { user })
}

/** 已处理过的目标群：翻页也会触发 watch，同一个目标只自动打开一次 */
let resolvedTargetGroup = null
watch([chatTargetGroupName, groups], async ([newGroupName, newGroups]) => {
  if (!newGroupName || resolvedTargetGroup === newGroupName) return
  resolvedTargetGroup = newGroupName
  const group = (newGroups || []).find(g => g.groupName === newGroupName)
  if (group) {
    selectGroup(group)
    return
  }
  // 目标群可能排在第二页之后：向服务端按群名补查一次
  const fetched = await ensureChatTargetGroup()
  if (fetched) selectGroup(fetched)
})

let socket = null
let currentUser = ''
let reconnectAttempts = 0
let hasMoreHistory = true
let lastDisplayedMessageId = null
let oldestMessageTime = null
let newestMessageTime = null
let isAtBottom = true
let scrollReady = false

const MAX_RECONNECT_ATTEMPTS = 5
const RECONNECT_DELAY = 3000
const PAGE_SIZE = 20

const {
  soundEnabled, soundPanelVisible, soundSetting, soundOptions,
  playMessageSound, previewSound, onSoundChange, toggleSoundPanel,
  loadSoundSettings, closeAudio,
} = useChatSound({
  storageKey: 'eim_group_sound',
  defaultEnabled: false,
  defaultSetting: 'off',
  offForcesSetting: false,
})



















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

/** 群头像地址：存储相对路径 → /uploads/ 前缀；已是绝对地址的统一升 https */
function sanitizeAvatarUrl(path) {
  if (!path || typeof path !== 'string') return ''
  const clean = sanitize(path).replace(/^\/+/, '')
  if (!clean) return ''
  return clean.startsWith('http') ? clean.replace(/^http:/, 'https:') : `${API_BASE_URL}/uploads/${clean}`
}

function joinGroup(groupId) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    sendSocketMessage({ type: 'join', groupId: groupId })
  }
}

function addSystemMessage(content, time) {
  const msgObj = {
    id: 'system-' + Date.now() + Math.random(),
    type: 'system',
    content: sanitize(content || ''),
    time: formatTime(time),
    timestamp: time ? new Date(time).getTime() : Date.now()
  }
  messages.value.push(msgObj)
}













async function fetchUserAvatar(username) {
  if (!username) return null
  if (avatarCache[username] !== undefined) return avatarCache[username]
  try {
    const profile = await getProfileByUsername(username)
    if (profile) {
      const avatar = profile.avatar
      const url = avatar && avatar !== 'default_avatar.png' && avatar !== 'default_avatar.jpg'
        ? `${API_BASE_URL}/uploads/${avatar}`
        : null
      avatarCache[username] = url
      return url
    }
  } catch (e) {
    console.error(`获取用户 ${username} 头像失败:`, e)
  }
  avatarCache[username] = null
  return null
}

/* ==================== 群成员面板 ==================== */
const memberPanelOpen = ref(false)
let membersLoadedGroupId = null

function memberAvatarUrl(avatar) {
  if (!avatar) return null
  if (avatar === 'default_avatar.png' || avatar === 'default_avatar.jpg') return null
  if (/^https?:\/\//i.test(avatar)) return avatar
  return `${API_BASE_URL}/uploads/${avatar.replace(/^\/+/, '')}`
}

function memberHasAvatar(member) {
  if (!member) return false
  if (avatarCache[member.username]) return true
  const avatar = member.avatar || ''
  return avatar !== '' && avatar !== 'default_avatar.png' && avatar !== 'default_avatar.jpg'
}

async function fetchMembersPage({ page, size }) {
  const groupId = currentGroupId.value
  if (!groupId) return { records: [], page, size, total: 0, totalPages: 0 }
  const data = await getGroupChatMembers(groupId, { page, size })
  const pageData = Array.isArray(data)
    ? { records: data, page, total: data.length, size, totalPages: 1 }
    : (data || {})
  return { ...pageData, records: pageData.records || [] }
}

const {
  items: groupMembers,
  loading: isLoadingMembers,
  loadingMore: membersLoadingMore,
  hasMore: membersHasMore,
  total: membersTotal,
  reload: reloadMembers,
  loadMore: loadMoreMembers,
  onScroll: onMembersScroll,
  reset: resetMembers
} = useScrollPagedList({
  fetchPage: fetchMembersPage,
  keyOf: member => member.username,
  size: 50,
  afterLoad: ({ items }) => {
    items.forEach(member => {
      if (member.avatar) {
        avatarCache[member.username] = memberAvatarUrl(member.avatar)
      } else if (avatarCache[member.username] === undefined) {
        // 接口没带头像时按账户号补一次；已缓存的不重复请求
        fetchUserAvatar(member.username)
      }
    })
  },
  onError: () => showError('加载群成员失败')
})

function memberAvatarStyle(member) {
  const url = avatarCache[member.username] || memberAvatarUrl(member.avatar)
  return url ? { backgroundImage: `url(${url})` } : {}
}

function toggleMemberPanel() {
  memberPanelOpen.value = !memberPanelOpen.value
  if (!memberPanelOpen.value) return
  if (membersLoadedGroupId !== currentGroupId.value) {
    membersLoadedGroupId = currentGroupId.value
    reloadMembers()
  }
}

function openMemberProfile(member) {
  const user = member && member.username
  if (!user) return
  navigateTo('profile', { user })
}

/** 群成员面板里直接发起密聊，省去先进资料页再操作 */
function startMemberSecret(member) {
  const user = member && member.username
  if (!user || member.isSelf) return
  if (!secretStore.isEnabled()) {
    showError('你当前未开启密聊接收，请先在系统设置中开启')
    return
  }
  navigateTo('secret-chat', { user })
}

/**
 * 群头像显示：优先用群主上传的头像（/uploads/ 前缀），
 * 没有头像时按群名稳定取一个渐变色做底 + 群名首字。
 */
const GROUP_AVATAR_COLORS = [
  '#1e88e5', '#42a5f5', '#1976d2', '#2563eb', '#1565c0',
  '#3b82f6', '#60a5fa', '#1d4ed8', '#0284c7', '#0ea5e9'
]

function groupAvatarLetter(groupName) {
  return (groupName || '?').charAt(0).toUpperCase()
}

function groupAvatarStyle(group) {
  if (group && group.avatar) {
    return {
      backgroundImage: `url(${group.avatar})`,
      backgroundSize: 'cover',
      backgroundPosition: 'center'
    }
  }
  const name = (group && group.groupName) || ''
  const hash = name.split('').reduce((acc, c) => acc + c.charCodeAt(0), 0)
  return { background: GROUP_AVATAR_COLORS[hash % GROUP_AVATAR_COLORS.length] }
}

const filteredGroups = computed(() => {
  if (!searchKeyword.value) return groups.value
  const kw = searchKeyword.value.toLowerCase()
  return groups.value.filter(g => g.groupName.toLowerCase().includes(kw))
})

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

/**
 * 找实时消息按 (timestamp, id) 应该插入的位置；返回列表长度表示追加到末尾。
 * 日期分隔符与系统提示不参与比较，新消息排在它们前面即可。
 */
function findInsertIndexByTime(list, msgObj) {
  for (let i = list.length - 1; i >= 0; i--) {
    const item = list[i]
    if (item.type === 'divider' || item.type === 'system') continue
    if (compareMessageOrder(item, msgObj) <= 0) return i + 1
  }
  return 0
}

/** 时间相同用消息 ID 兜底：服务端自增 ID 与落库顺序一致，比随机比较稳定 */
function compareMessageOrder(a, b) {
  const timeA = a.timestamp || 0
  const timeB = b.timestamp || 0
  if (timeA !== timeB) return timeA - timeB
  return (Number(a.id) || 0) - (Number(b.id) || 0)
}

/**
 * 上屏一条群消息。
 * 第 7 个参数是选项对象：{ prepend, msgType, voiceDuration, senderNickname, senderType }
 */
function addMessageToView(sender, content, time, messageId, imagePath, ipRegion, opts = {}) {
  if (!sender) return
  const {
    prepend = false,
    msgType = 0,
    voiceDuration = 0,
    senderNickname = '',
    senderType = 1
  } = opts || {}
  const isBot = Number(senderType) === 2
  const msgDate = new Date(time)
  // 机器人永远不是「我」：靠 senderType 判定，不靠账户号比较，
  // 否则真有用户占用 xiaoyou 这个名字时，他的消息会被渲染成 AI 气泡
  const isCurrentUser = !isBot && sender === currentUser

  const msgObj = {
    id: messageId || Date.now() + Math.random(),
    type: isCurrentUser ? 'sent' : 'received',
    sender: sanitize(sender),
    // 展示名：昵称优先，缺失时回退账户号；sender 始终是账户号
    senderNickname: sanitize(senderNickname || sender),
    content: sanitize(content || ''),
    imageUrl: null,
    imageLoading: false,
    voiceUrl: null,
    voiceDuration: 0,
    videoUrl: null,
    time: formatTime(time),
    timestamp: msgDate.getTime(),
    ipRegion: ipRegion || '',
    avatarUrl: null,
    avatarLetter: isBot ? '悠' : getAvatarLetter(sender),
    isBot,
    // 服务端回 error（如反压 SERVER_BUSY）时置为 failed，气泡上标"发送失败"
    sendState: isCurrentUser ? 'sent' : null,
    failReason: ''
  }

  if (imagePath && typeof imagePath === 'string' && imagePath.trim() !== '') {
    const cleanPath = sanitize(imagePath)
    const mediaUrl = cleanPath.startsWith('http')
      ? cleanPath.replace(/^http:/, 'https:')
      : `${API_BASE_URL}/uploads/${cleanPath.replace(/^\/+/, '')}`
    // 语音消息：msgType 缺失时按 .mp3 后缀兜底
    const isVoice = Number(msgType) === 3 || /\.mp3$/i.test(cleanPath.split('?')[0])
    // 视频消息：只认 mp4，msgType 缺失时同样按后缀兜底
    const isVideo = Number(msgType) === 4 || /\.mp4$/i.test(cleanPath.split('?')[0])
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
    if (messages.value.length > 0) {
      const firstMsg = messages.value[0]
      if (firstMsg.type !== 'divider' && firstMsg.timestamp && !isSameDay(new Date(firstMsg.timestamp), msgDate)) {
        messages.value.unshift({ id: 'divider-' + Date.now() + Math.random(), type: 'divider', text: getDateDividerText(msgDate) })
      }
    }
    messages.value.unshift(msgObj)
  } else {
    // 实时帧可能后发先至（并发消费 + 下发帧没有 seq），直接 push 会永久固定在到达顺序上。
    // 正常情况（到达即有序）仍然追加；只有确实晚到时才按 (timestamp, id) 插回正确位置。
    const insertAt = findInsertIndexByTime(messages.value, msgObj)
    if (insertAt >= messages.value.length) {
      if (shouldInsertDateDivider(messages.value, time)) {
        messages.value.push({ id: 'divider-' + Date.now() + Math.random(), type: 'divider', text: getDateDividerText(msgDate) })
      }
      messages.value.push(msgObj)
    } else {
      messages.value.splice(insertAt, 0, msgObj)
    }
  }

  // 小悠没有用户档案，头像走固定的机器人样式，不必浪费一次头像查询
  if (!isBot) {
    fetchUserAvatar(sender).then(url => {
      if (url) {
        const idx = messages.value.findIndex(m => m.id === msgObj.id)
        if (idx > -1) {
          messages.value[idx].avatarUrl = url
        }
      }
    })
  }
}

function initWebSocket() {
  if (socket) socket.close()

  const token = getAccessToken()
  const publicIp = getCachedPublicIp()
  // batch: 1 声明支持合批帧（服务端据此把一窗里的多条消息合成一帧下发）
  const wsUrl = buildWsUrl(`wss://${window.location.hostname}:8443/wss/group-chat`, { token, cip: publicIp, batch: 1 })
  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

  socket.onopen = () => {
    reconnectAttempts = 0
    socketConnected.value = true
    // 后端已支持一条连接订阅多个群：把「我的群」全部分页拉齐后逐条 join，
    // 这样即使不在某个群窗口里，也能收到它的消息并刷新列表预览。
    // 当前浏览的群先 join，保证它立刻开始渲染；离开本组件时 socket.close
    // 会自动退订全部频道，符合「进入才订阅、离开即断开」的约定。
    if (currentGroupId.value) {
      sendSocketMessage({ type: 'join', groupId: Number(currentGroupId.value) })
    }
    subscribeAllGroups(socket)
  }

  /**
   * 把当前用户加入的全部群订阅到这条连接上（后端 sink.channels 支持多群）。
   * 用 token 里取当前用户名不现实，直接走「我的群」分页接口拿 id。
   */
  async function subscribeAllGroups(activeSocket) {
    try {
      const seen = new Set()
      for (let page = 1; page <= 20; page++) {
        const data = await getGroupChatSummaries({ page, size: 50 })
        const records = Array.isArray(data) ? data : (data?.records || [])
        let count = 0
        for (const g of records) {
          const id = g.groupId || g.id
          if (id && !seen.has(Number(id))) {
            seen.add(Number(id))
            if (activeSocket === socket && socket.readyState === WebSocket.OPEN) {
              socket.send(JSON.stringify({ type: 'join', groupId: Number(id) }))
            }
            count++
          }
        }
        const totalPages = Array.isArray(data) ? 1 : (data?.totalPages || 1)
        if (count === 0 || page >= totalPages) break
      }
    } catch (e) {
      console.warn('[群聊] 批量订阅群失败:', e)
    }
  }

  // 单帧处理：合批帧解包后也走这里，保证两条路径逻辑完全一致
  const handleFrame = (data) => {
    try {
      const message = {
        ...data,
        sender: sanitize(data.sender),
        senderNickname: sanitize(data.senderNickname || ''),
        content: sanitize(data.content),
        groupId: data.groupId,
        imagePath: sanitize(data.imagePath || '')
      }

      if (message.type === 'system') {
        if (message.groupId === currentGroupId.value) {
          addSystemMessage(message.content, message.sentTime)
          if (isAtBottom) scrollToBottom()
        }
        return
      }

      if (message.type === 'joined') {
        return
      }

      // 召唤状态帧：只针对发起人，不弹到群里
      if (message.type === 'bot_state') {
        handleBotState(message)
        return
      }

      // 任何一条群消息（含自己发的广播）都刷新左栏预览，避免列表一直停在旧的最后一条
      if (message.type === 'message' && message.groupId) {
        updateGroupLastMessage(message.groupId, message.content, message.sentTime, message.msgType)
      }

      if (message.type === 'error') {
        // 反压 / 落库失败：把对应的乐观消息标成失败，避免气泡永远停在"已发送"的样子
        if (message.clientId != null) {
          const idx = messages.value.findIndex(m => String(m.id) === String(message.clientId))
          if (idx > -1) {
            messages.value[idx].sendState = 'failed'
            messages.value[idx].failReason = message.message || '发送失败'
          }
        }
        showError(message.message || '操作失败')
        return
      }

      if (message.type !== 'message') {
        return
      }

      /**
       * 小悠的回复：先撤掉「正在思考」占位，再按普通消息上屏。
       * 判定用 senderType 而不是 sender === 'xiaoyou'，与后端保持同一套身份规则。
       */
      if (Number(message.senderType) === 2) {
        clearBotPlaceholder()
        botPending.value = false
        clearTimeout(botPlaceholderTimer)
      }

      if (message.sender === currentUser) {
        // 自己发的消息：用广播回填数据库 ID 与 IP 属地（clientId 匹配本地乐观渲染的消息）
        if (message.clientId) {
          const idx = messages.value.findIndex(m => String(m.id) === String(message.clientId))
          if (idx > -1) {
            if (message.id) messages.value[idx].id = message.id
            if (message.ipRegion) messages.value[idx].ipRegion = message.ipRegion
          }
        }
        return
      }

      if (message.groupId === currentGroupId.value) {
        addMessageToView(
          message.sender,
          message.content,
          message.sentTime || new Date().toISOString(),
          message.id || Date.now(),
          message.imagePath,
          message.ipRegion,
          {
            msgType: message.msgType,
            voiceDuration: message.voiceDuration,
            senderNickname: message.senderNickname,
            senderType: message.senderType
          }
        )
        if (isAtBottom) scrollToBottom()
        playMessageSound()
      } else {
        unreadBadges[message.groupId] = (unreadBadges[message.groupId] || 0) + 1
        playMessageSound()
      }
    } catch (e) {
      console.error('解析群聊消息失败:', e, JSON.stringify(data))
    }
  }

  socket.onmessage = (event) => {
    let payload
    try {
      payload = JSON.parse(event.data)
    } catch (e) {
      console.error('解析群聊消息失败:', e, event.data)
      return
    }
    // 合批帧：一帧里装了多条消息，逐条交给 handleFrame
    if (payload && payload.type === 'frame_batch') {
      for (const item of payload.items || []) handleFrame(item)
      return
    }
    handleFrame(payload)
  }

  socket.onclose = (event) => {
    socketConnected.value = false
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
    socketConnected.value = false
    showError('连接服务器失败，正在重试...')
  }
}

function sendSocketMessage(message) {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify(message))
  } else {
    showError('连接已断开，正在尝试重新连接...')
    initWebSocket()
  }
}

let voicePointerStartY = 0
let voicePointerId = null
/** 手指/鼠标是否还按在麦克风上（getUserMedia 是异步的，可能松手比授权更快） */
let micPressActive = false

function onMicPointerDown(event) {
  if (isRecording.value || isEncodingVoice.value || !currentGroup.value) return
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
 * auto=true 表示是 60 秒上限触发的。
 */
async function finishVoiceRecording({ auto = false } = {}) {
  if (!currentGroup.value) return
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
    const timestamp = new Date().toISOString()
    const messageId = Date.now()
    sendSocketMessage({
      type: 'message',
      groupId: currentGroupId.value,
      senderId: currentUserId.value,
      content: '',
      imagePath: uploaded.path,
      msgType: 3,
      voiceDuration: duration,
      time: timestamp,
      clientId: messageId
    })
    addMessageToView(currentUser, '', timestamp, messageId, uploaded.path, '', {
      msgType: 3,
      voiceDuration: duration
    })
    updateGroupLastMessage(currentGroupId.value, '', timestamp, 3)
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
  const result = await uploadChatVoiceFile(formData)
  if (!result || !result.success) {
    throw new Error((result && result.error) || '语音上传失败')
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

function handleKeydown(e) {
  if (e.key === 'Enter' && !e.shiftKey) {
    e.preventDefault()
    sendMessage()
  }
}

function sendMessage() {
  const content = messageText.value.trim()
  if (!content || !currentGroup.value) return

  const timestamp = new Date().toISOString()
  const messageId = Date.now()

  sendSocketMessage({
    type: 'message',
    groupId: currentGroupId.value,
    senderId: currentUserId.value,
    content: content,
    time: timestamp,
    clientId: messageId
  })

  addMessageToView(currentUser, content, timestamp, messageId, undefined, '')
  updateGroupLastMessage(currentGroupId.value, content, timestamp, 1)
  messageText.value = ''
  scrollToBottom()
  nextTick(() => autoResize())
}

function onInputChange() {
  autoResize()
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
      const timestamp = new Date().toISOString()
      const messageId = Date.now()
      sendSocketMessage({
        type: 'message',
        groupId: currentGroupId.value,
        senderId: currentUserId.value,
        content: '',
        imagePath: sanitize(response.path),
        msgType: 2,
        time: timestamp,
        clientId: messageId
      })
      addMessageToView(currentUser, '', timestamp, messageId, response.path, '')
      updateGroupLastMessage(currentGroupId.value, '', timestamp, 2)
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
  const result = await uploadChatImageFile(formData)
  if (!result || !result.success) {
    throw new Error((result && (result.error || result.message)) || '上传失败')
  }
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
    const timestamp = new Date().toISOString()
    const messageId = Date.now()
    sendSocketMessage({
      type: 'message',
      groupId: currentGroupId.value,
      senderId: currentUserId.value,
      content: '',
      imagePath: sanitize(response.path),
      msgType: 4,
      time: timestamp,
      clientId: messageId
    })
    addMessageToView(currentUser, '', timestamp, messageId, response.path, '', { msgType: 4 })
    updateGroupLastMessage(currentGroupId.value, '', timestamp, 4)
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
  const result = await uploadChatVideoFile(formData)
  if (!result || !result.success) {
    throw new Error((result && (result.error || result.message)) || '上传失败')
  }
  return { success: true, path: sanitize(result.path) }
}

/** 目标群可能不在已加载的分页里：按群名补查一页，命中后插到列表头部 */
let resolvingTargetGroup = null
async function ensureChatTargetGroup() {
  const target = chatTargetGroupName && chatTargetGroupName.value
  if (!target) return null

  const existing = groups.value.find(g => g.groupName === target)
  if (existing) return existing
  if (resolvingTargetGroup === target) return null

  resolvingTargetGroup = target
  try {
    const result = await fetchGroupPage({ page: 1, size: DEFAULT_PAGE_SIZE, keyword: target })
    const match = (result.records || []).find(g => g.groupName === target)
    if (!match) return null
    if (!groups.value.some(g => g.groupId === match.groupId)) {
      groups.value = [match, ...groups.value]
    }
    return match
  } catch (e) {
    console.error('补查目标群聊失败:', e)
    return null
  } finally {
    if (resolvingTargetGroup === target) resolvingTargetGroup = null
  }
}

async function loadGroups() {
  const ok = await reloadGroups()
  if (!ok) return
  await ensureChatTargetGroup()
}

/* ==================== 群聊助手 ==================== */

/**
 * 交给群聊助手的消息快照。
 * 传函数而不是数组：只有点「整理重点」时才真正取值，
 * 避免群里每来一条消息就让弹窗重算一遍。
 */
function groupAssistantSnapshot(limit) {
  return buildGroupAssistSnapshot(messages.value, limit)
}

function openAssistant() {
  assistantVisible.value = true
}

function closeAssistant() {
  // 组件内 watch(visible) 会同步 abort 在途请求
  assistantVisible.value = false
}

/* ==================== 群聊小悠 ==================== */

/** 拉取小悠在本群的可用状态（换群、进入页面时各拉一次） */
async function loadBotStatus() {
  if (!currentGroupId.value) {
    botStatus.value = null
    return
  }
  try {
    botStatus.value = await getGroupBotStatus(currentGroupId.value)
  } catch (e) {
    // 状态拉不到就当不可用：宁可少一个按钮，也不要在不可用的群里让用户点了报错
    console.error('加载群聊小悠状态失败:', e)
    botStatus.value = null
  }
}

/**
 * 召唤小悠。
 * 立即插入「正在思考」占位并锁住按钮，等服务端的 bot_state 或最终消息回来再解锁；
 * 没有占位的话，模型 3~10 秒的沉默会被当成按钮没生效，用户会连点。
 */
function summonBot() {
  if (!botStatus.value?.available || botPending.value) return
  if (!socketConnected.value) {
    showError('连接已断开，正在尝试重新连接...')
    return
  }
  botPending.value = true
  showBotPlaceholder()
  sendSocketMessage({ type: 'summon_bot', clientId: `bot-${Date.now()}` })

  // 兜底：服务端异常没回帧时自己收起占位，避免永远停在「正在思考」
  clearTimeout(botPlaceholderTimer)
  botPlaceholderTimer = setTimeout(() => {
    if (!botPending.value) return
    botPending.value = false
    clearBotPlaceholder()
    showError('小悠没有回应，请稍后再试')
  }, 20000)
}

/** 占位气泡：与普通消息同结构，靠 pending 标记渲染成「正在思考」 */
function showBotPlaceholder() {
  if (botPlaceholderId) return
  botPlaceholderId = `bot-pending-${Date.now()}`
  messages.value.push({
    id: botPlaceholderId,
    type: 'received',
    sender: 'xiaoyou',
    senderNickname: '小悠',
    content: '',
    avatarLetter: '悠',
    isBot: true,
    pending: true,
    timestamp: Date.now(),
    time: formatTime(new Date().toISOString()),
    ipRegion: ''
  })
  if (isAtBottom) scrollToBottom()
}

/** 移除占位：只按临时 id 精确删除，不误伤已经到达的真实回复 */
function clearBotPlaceholder() {
  if (!botPlaceholderId) return
  const id = botPlaceholderId
  botPlaceholderId = null
  messages.value = messages.value.filter(m => m.id !== id)
}

/** 服务端回帧：thinking 保持占位，rejected/failed 收起占位并提示原因 */
function handleBotState(message) {
  if (message.state === 'thinking') {
    if (!botPlaceholderId) showBotPlaceholder()
    botPending.value = true
    return
  }
  botPending.value = false
  clearTimeout(botPlaceholderTimer)
  clearBotPlaceholder()
  if (message.state === 'rejected' || message.state === 'failed') {
    showError(message.message || '暂时无法召唤小悠')
  }
}

async function selectGroup(group) {
  // 换群必须掐断群聊助手：否则上一个群的聊天记录还会继续被送去生成摘要
  if (assistantVisible.value) closeAssistant()
  // 切换群聊时正在录的音直接丢弃，避免录到一半发到另一个群
  if (isRecording.value) cancelVoiceRecording()
  stopVoicePlayback()
  // 换群时成员面板收起，避免继续显示上一个群的成员
  memberPanelOpen.value = false
  membersLoadedGroupId = null
  resetMembers()
  currentGroup.value = group.groupName
  currentGroupInfo.value = group
  currentGroupId.value = group.groupId
  currentGroupMemberCount.value = group.memberCount || 0
  unreadBadges[group.groupId] = 0

  // 换群：上一个群的占位与在途状态不能带过来，否则新群会顶着一个假的「正在思考」
  botStatus.value = null
  botPending.value = false
  clearTimeout(botPlaceholderTimer)
  botPlaceholderId = null

  messages.value = []
  hasMoreHistory = true
  isLoading.value = false
  isLoadingMore.value = false
  oldestMessageTime = null
  newestMessageTime = null
  scrollReady = false

  joinGroup(group.groupId)
  // 不阻塞历史消息加载：小悠状态只决定工具栏多不多一个按钮
  loadBotStatus()
  await loadChatHistory()
  scrollToBottom()

  setTimeout(() => {
    scrollReady = true
  }, 200)
}

async function loadChatHistory() {
  if (!currentGroup.value) return
  isLoading.value = true

  try {
    const data = await getGroupChatHistory(currentGroupId.value, { page: 0, size: PAGE_SIZE })
    const msgs = data.content || []

    if (msgs.length > 0) {
      newestMessageTime = new Date(msgs[0].sentTime).toISOString()
      oldestMessageTime = new Date(msgs[msgs.length - 1].sentTime).toISOString()
      lastDisplayedMessageId = msgs[msgs.length - 1].id
      hasMoreHistory = data.hasNext === true || msgs.length === PAGE_SIZE

      const sorted = [...msgs].sort((a, b) => {
        const timeA = new Date(a.sentTime).getTime()
        const timeB = new Date(b.sentTime).getTime()
        if (timeA !== timeB) return timeA - timeB
        return (a.id || 0) - (b.id || 0)
      })
      sorted.forEach(msg => {
        addMessageToView(
          sanitize(msg.sender),
          msg.content || '',
          msg.sentTime,
          msg.id,
          msg.imagePath,
          msg.ipRegion,
          { msgType: msg.msgType, voiceDuration: msg.voiceDuration, senderNickname: msg.senderNickname, senderType: msg.senderType }
        )
      })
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
  if (!currentGroup.value || !oldestMessageTime || isLoadingMore.value || !hasMoreHistory) return
  isLoadingMore.value = true

  const container = chatMessagesRef.value
  const scrollHeightBefore = container ? container.scrollHeight : 0
  const scrollTopBefore = container ? container.scrollTop : 0

  try {
    const beforeTime = toLocalDateTimeString(new Date(oldestMessageTime), true)
    const data = await getOlderGroupMessages(currentGroupId.value, {
      beforeTime,
      lastDisplayedId: lastDisplayedMessageId,
      size: PAGE_SIZE
    })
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
        addMessageToView(
          sanitize(msg.sender),
          msg.content || '',
          msg.sentTime,
          msg.id,
          msg.imagePath,
          msg.ipRegion,
          { prepend: true, msgType: msg.msgType, voiceDuration: msg.voiceDuration, senderNickname: msg.senderNickname, senderType: msg.senderType }
        )
      }
      const lastMsg = msgs[msgs.length - 1]
      oldestMessageTime = new Date(lastMsg.sentTime).toISOString()
      lastDisplayedMessageId = lastMsg.id
      hasMoreHistory = data.hasMore === true || msgs.length === PAGE_SIZE

      nextTick(() => {
        if (container) {
          const scrollHeightAfter = container.scrollHeight
          container.scrollTop = scrollTopBefore + (scrollHeightAfter - scrollHeightBefore)
        }
      })
    } else {
      hasMoreHistory = false
    }
  } catch (error) {
    console.error('加载历史消息失败:', error)
    showError('加载历史消息失败')
  } finally {
    isLoadingMore.value = false
  }
}

async function loadNewerMessages() {
  if (!currentGroup.value || !newestMessageTime || isLoading.value) return
  isLoading.value = true

  try {
    const afterTime = toLocalDateTimeString(new Date(newestMessageTime), true)
    const data = await getNewerGroupMessages(currentGroupId.value, { afterTime })
    const msgs = data.content || []

    if (msgs.length > 0) {
      const sorted = [...msgs].sort((a, b) => {
        const timeA = new Date(a.sentTime).getTime()
        const timeB = new Date(b.sentTime).getTime()
        if (timeA !== timeB) return timeA - timeB
        return (a.id || 0) - (b.id || 0)
      })
      sorted.forEach(msg => {
        addMessageToView(
          sanitize(msg.sender),
          msg.content || '',
          msg.sentTime,
          msg.id,
          msg.imagePath,
          msg.ipRegion,
          { msgType: msg.msgType, voiceDuration: msg.voiceDuration, senderNickname: msg.senderNickname, senderType: msg.senderType }
        )
      })
      newestMessageTime = new Date(msgs[msgs.length - 1].sentTime).toISOString()
    }
  } catch (error) {
    console.error('加载新消息失败:', error)
  } finally {
    isLoading.value = false
  }
}

function handleScroll() {
  const container = chatMessagesRef.value
  if (!container || !currentGroup.value || !scrollReady) return

  const scrollTop = container.scrollTop
  const scrollHeight = container.scrollHeight
  const clientHeight = container.clientHeight

  isAtBottom = scrollTop >= scrollHeight - clientHeight - 10

  if (scrollTop < 50 && hasMoreHistory && !isLoadingMore.value) {
    loadOlderMessages()
  }
}

function onImageLoad(event, msg) {
  event.target.style.opacity = '1'
  if (msg) msg.imageLoading = false
}

function onImageError(msg) {
  if (msg) msg.imageLoading = false
}

function closeSoundPanel(e) {
  if (soundPanelVisible.value && !e.target.closest('.gc-sound-panel') && !e.target.closest('.gc-icon-btn')) {
    soundPanelVisible.value = false
  }
  if (avatarMenu.visible && !e.target.closest('.aam-menu') && !e.target.closest('.clickable-avatar')) {
    avatarMenu.visible = false
  }
}

onMounted(async () => {
  const token = getAccessToken()
  if (!token) {
    kickToLogin()
    return
  }
  currentUser = getCurrentUsername()
  // 获取当前用户 ID
  try {
    const profile = await getCurrentUserProfile()
    if (profile) {
      currentUserId.value = profile.id
    }
  } catch (e) {
    console.error('获取用户信息失败:', e)
  }
  loadSoundSettings()
  await loadGroups()
  initWebSocket()
  document.addEventListener('click', closeSoundPanel)
})

onUnmounted(() => {
  document.removeEventListener('click', closeSoundPanel)
  if (socket) socket.close(1000)
  // 离开群聊页：助手的在途请求必须立即中断
  closeAssistant()
  // 释放麦克风与播放器，避免离开页面后还在占用设备
  disposeVoiceRecorder()
  stopVoicePlayback()
  closeAudio()
})
</script>

<style scoped>
/* ============================================================
 * 统一视觉：极简白 + 蓝
 * 背景 #f8fafc / 卡片 #ffffff / 描边 #e8ecf1 / 主蓝 #1e88e5
 * ============================================================ */
.gc-layout {
  --gc-bg: #f8fafc;
  --gc-panel: #ffffff;
  --gc-line: #e2e8f0;
  --gc-line-soft: #eef2f7;
  --gc-text: #1e293b;
  --gc-text-2: #64748b;
  --gc-text-3: #94a3b8;
  --gc-accent: #1e88e5;
  --gc-accent-hover: #1976d2;
  --gc-accent-soft: #eff6ff;
  --gc-accent-line: #dbeafe;
  --gc-danger: #dc2626;
  --gc-success: #16a34a;

  display: flex;
  gap: 0;
  width: 100%;
  height: 100%;
  padding: 0;
  box-sizing: border-box;
  background: var(--gc-panel);
  color: var(--gc-text);
  font-family: 'PingFang SC', 'Microsoft YaHei', 'Segoe UI', sans-serif;
  overflow: hidden;
}

/* ==================== 左侧群列表 ==================== */
.gc-sidebar {
  width: 300px;
  min-width: 280px;
  max-height: 100%;
  display: flex;
  flex-direction: column;
  position: relative;
  background: var(--gc-panel);
  border: none;
  border-right: 1px solid var(--gc-line-soft);
  border-radius: 0;
  box-shadow: none;
  overflow: hidden;
  flex-shrink: 0;
}

.gc-sidebar-top {
  flex-shrink: 0;
}

.gc-sidebar-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 18px 18px 12px;
}

.gc-title-block h2 {
  margin: 0;
  font-size: 17px;
  font-weight: 600;
  color: var(--gc-text);
  letter-spacing: 0.2px;
}

.gc-title-sub {
  display: block;
  margin-top: 2px;
  font-size: 11px;
  color: var(--gc-text-3);
}

.gc-header-actions {
  display: flex;
  gap: 2px;
}

.gc-icon-btn {
  width: 32px;
  height: 32px;
  border: none;
  background: transparent;
  border-radius: 8px;
  cursor: pointer;
  color: var(--gc-text-2);
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.gc-icon-btn:hover {
  background: #f1f5f9;
  color: var(--gc-accent);
}

.gc-icon-btn.active {
  color: var(--gc-accent);
}

.gc-search-box {
  position: relative;
  padding: 0 16px 12px;
  border-bottom: 1px solid var(--gc-line-soft);
}

.gc-search-icon {
  position: absolute;
  left: 28px;
  top: 50%;
  transform: translateY(-50%);
  margin-top: -6px;
  color: var(--gc-text-3);
  font-size: 12px;
  pointer-events: none;
}

.gc-search-box input {
  width: 100%;
  height: 36px;
  padding: 0 12px 0 34px;
  box-sizing: border-box;
  border: 1px solid transparent;
  border-radius: 8px;
  background: var(--gc-bg);
  outline: none;
  font-size: 13px;
  font-family: inherit;
  color: var(--gc-text);
  transition: background-color 0.16s ease, border-color 0.16s ease, box-shadow 0.16s ease;
}

.gc-search-box input::placeholder {
  color: var(--gc-text-3);
}

.gc-search-box input:focus {
  background: var(--gc-panel);
  border-color: var(--gc-accent);
  box-shadow: 0 0 0 3px rgba(30, 136, 229, 0.1);
}

.gc-group-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 6px 8px 8px;
  scrollbar-width: thin;
  scrollbar-color: #dadce0 transparent;
}

.gc-group-list::-webkit-scrollbar {
  width: 6px;
}

.gc-group-list::-webkit-scrollbar-track {
  background: transparent;
}

.gc-group-list::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.gc-group-list::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.gc-group-item {
  display: flex;
  align-items: center;
  gap: 11px;
  position: relative;
  padding: 9px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 0.16s ease;
}

.gc-group-item:hover {
  background: #f5f7fa;
}

.gc-group-item.active {
  background: var(--gc-accent-soft);
}

.gc-group-item.active::before {
  content: '';
  position: absolute;
  left: 0;
  top: 10px;
  bottom: 10px;
  width: 3px;
  border-radius: 2px;
  background: var(--gc-accent);
}

.gc-group-avatar {
  width: 42px;
  height: 42px;
  border-radius: 10px;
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

.gc-group-body {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}

.gc-group-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.gc-group-row + .gc-group-row {
  margin-top: 2px;
}

.gc-group-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--gc-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.gc-group-preview {
  flex: 1;
  min-width: 0;
  font-size: 12px;
  color: var(--gc-text-2);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.gc-group-time {
  flex-shrink: 0;
  font-size: 10.5px;
  color: var(--gc-text-3);
  font-variant-numeric: tabular-nums;
}

.gc-group-meta {
  margin-top: 3px;
  font-size: 10.5px;
  color: var(--gc-text-3);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.gc-unread-badge {
  flex-shrink: 0;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--gc-danger);
}

.gc-empty-list {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  color: var(--gc-text-3);
}

.gc-empty-list i {
  font-size: 28px;
  margin-bottom: 10px;
  opacity: 0.5;
}

.gc-empty-list p {
  margin: 0;
  font-size: 12.5px;
}

.gc-list-hint {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 12px;
  color: var(--gc-text-3);
  font-size: 11.5px;
}

.gc-list-more {
  cursor: pointer;
  color: var(--gc-accent);
}

.gc-list-more:hover {
  text-decoration: underline;
}

/* ---- 通知声音面板 ---- */
.gc-sound-panel {
  position: absolute;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 10;
  padding: 14px 16px 16px;
  background: var(--gc-panel);
  border-top: 1px solid var(--gc-line);
  box-shadow: 0 -8px 24px rgba(15, 23, 42, 0.08);
  animation: gcSlideUp 0.18s ease both;
}

.gc-sound-panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
  font-size: 12.5px;
  font-weight: 600;
  color: var(--gc-text);
}

.gc-icon-btn-sm {
  width: 26px;
  height: 26px;
  border: none;
  background: transparent;
  border-radius: 6px;
  cursor: pointer;
  color: var(--gc-text-2);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 11px;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.gc-icon-btn-sm:hover {
  background: #f1f5f9;
  color: var(--gc-text);
}

.gc-sound-options {
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.gc-sound-option {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 0.16s ease;
}

.gc-sound-option:hover {
  background: #f5f7fa;
}

.gc-sound-option.selected {
  background: var(--gc-accent-soft);
}

.gc-sound-option input[type='radio'] {
  accent-color: var(--gc-accent);
  cursor: pointer;
}

.gc-sound-label {
  flex: 1;
  font-size: 12.5px;
  color: var(--gc-text);
}

.gc-preview-btn {
  width: 26px;
  height: 26px;
  border: none;
  background: #f1f5f9;
  border-radius: 50%;
  cursor: pointer;
  color: var(--gc-text-2);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 9px;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.gc-preview-btn:hover {
  background: var(--gc-accent);
  color: #fff;
}

/* ==================== 右侧聊天区 ==================== */
.gc-chat-area {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  background: var(--gc-panel);
  border: none;
  border-radius: 0;
  box-shadow: none;
  overflow: hidden;
}

.gc-chat-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: var(--gc-panel);
}

.gc-empty-icon {
  width: 68px;
  height: 68px;
  margin-bottom: 18px;
  border-radius: 50%;
  background: var(--gc-accent-soft);
  display: flex;
  align-items: center;
  justify-content: center;
}

.gc-empty-icon i {
  font-size: 26px;
  color: var(--gc-accent);
}

.gc-chat-empty h3 {
  margin: 0 0 6px;
  font-size: 17px;
  font-weight: 600;
  color: var(--gc-text);
}

.gc-chat-empty p {
  margin: 0;
  font-size: 12.5px;
  color: var(--gc-text-3);
}

.gc-chat-window {
  flex: 1;
  display: flex;
  flex-direction: row;
  min-height: 0;
  background: var(--gc-panel);
  overflow: hidden;
}

.gc-chat-main {
  flex: 1;
  min-width: 0;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

/* ---- 群成员面板 ---- */
.gc-chat-header-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex: 0 0 auto;
}

.gc-member-toggle {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 10px;
  border: 1px solid var(--gc-line);
  border-radius: 8px;
  background: var(--gc-panel);
  color: var(--gc-text-2);
  font-size: 12px;
  font-family: inherit;
  cursor: pointer;
  transition: color 0.16s ease, border-color 0.16s ease, background-color 0.16s ease;
}

.gc-member-toggle:hover,
.gc-member-toggle.active {
  color: var(--gc-accent);
  border-color: var(--gc-accent);
  background: var(--gc-accent-soft);
}

.gc-member-panel {
  flex: 0 0 280px;
  min-width: 0;
  display: flex;
  flex-direction: column;
  background: var(--gc-panel);
  border-left: 1px solid var(--gc-line);
  overflow: hidden;
}

.gc-member-panel-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 14px 14px 10px;
  border-bottom: 1px solid var(--gc-line-soft);
}

.gc-member-panel-title {
  display: flex;
  align-items: center;
  gap: 7px;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--gc-text);
}

.gc-member-panel-title i {
  color: var(--gc-accent);
  font-size: 13px;
}

.gc-member-panel-title span {
  font-size: 11.5px;
  font-weight: 500;
  color: var(--gc-text-3);
}

.gc-member-panel-close {
  width: 26px;
  height: 26px;
  border: none;
  border-radius: 7px;
  background: transparent;
  color: var(--gc-text-3);
  font-size: 12px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.gc-member-panel-close:hover {
  background: var(--gc-bg);
  color: var(--gc-text);
}

.gc-group-info {
  flex: 0 0 auto;
  padding: 12px 14px;
  border-bottom: 1px solid var(--gc-line-soft);
  background: var(--gc-bg);
}

.gc-group-info-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.gc-group-info-avatar {
  flex: 0 0 40px;
  width: 40px;
  height: 40px;
  border-radius: 10px;
  background-color: var(--gc-accent-soft);
  background-size: cover;
  background-position: center;
  color: var(--gc-accent);
  font-size: 15px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
}

.gc-group-info-text {
  min-width: 0;
}

.gc-group-info-name {
  font-size: 13.5px;
  font-weight: 600;
  color: var(--gc-text);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.gc-group-info-sub {
  margin-top: 2px;
  font-size: 11px;
  color: var(--gc-text-3);
}

.gc-group-info-desc {
  margin: 8px 0 0;
  font-size: 11.5px;
  line-height: 1.55;
  color: var(--gc-text-3);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.gc-member-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 6px 8px 10px;
  scrollbar-width: thin;
  scrollbar-color: #dadce0 transparent;
}

.gc-member-list::-webkit-scrollbar {
  width: 6px;
}

.gc-member-list::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.gc-member-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px;
  border-radius: 8px;
  cursor: pointer;
  transition: background-color 0.16s ease;
}

.gc-member-item:hover {
  background: #f5f7fa;
}

.gc-member-item-avatar {
  flex: 0 0 36px;
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background-color: var(--gc-accent-soft);
  background-size: cover;
  background-position: center;
  color: var(--gc-accent);
  font-size: 13px;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
}

.gc-member-item-body {
  flex: 1;
  min-width: 0;
}

.gc-member-item-name {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
  font-size: 13px;
  font-weight: 500;
  color: var(--gc-text);
}

.gc-member-name-text {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.gc-member-role {
  flex: 0 0 auto;
  padding: 1px 5px;
  border-radius: 4px;
  font-size: 9.5px;
  font-weight: 600;
}

.gc-member-role.owner {
  color: #b26a00;
  background: #fff4e5;
}

.gc-member-role.self {
  color: var(--gc-accent);
  background: var(--gc-accent-soft);
}

.gc-member-item-account {
  margin-top: 2px;
  font-size: 10.5px;
  color: var(--gc-text-3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.gc-member-secret {
  flex: 0 0 26px;
  width: 26px;
  height: 26px;
  border: 1px solid transparent;
  border-radius: 7px;
  background: transparent;
  color: var(--gc-text-3);
  font-size: 11px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: 0.55;
  transition: opacity 0.16s ease, color 0.16s ease, background-color 0.16s ease, border-color 0.16s ease;
}

.gc-member-item:hover .gc-member-secret {
  opacity: 1;
}

.gc-member-secret:hover {
  color: var(--gc-accent);
  background: var(--gc-accent-soft);
  border-color: var(--gc-accent-soft);
}

.gc-member-hint {
  padding: 14px 0;
  text-align: center;
  font-size: 11.5px;
  color: var(--gc-text-3);
}

/* ---- 会话头部 ---- */
.gc-chat-header {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 20px;
  background: var(--gc-panel);
  border-bottom: 1px solid var(--gc-line);
}

.gc-chat-header-left {
  display: flex;
  align-items: center;
  gap: 11px;
  min-width: 0;
}

.gc-group-avatar.gc-avatar-sm {
  width: 38px;
  height: 38px;
  font-size: 14px;
  border-radius: 10px;
}

.gc-chat-header-info {
  display: flex;
  flex-direction: column;
  gap: 3px;
  min-width: 0;
}

.gc-chat-header-name {
  font-size: 14.5px;
  font-weight: 600;
  color: var(--gc-text);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.gc-chat-header-status {
  display: inline-flex;
  align-items: center;
  align-self: flex-start;
  gap: 5px;
  padding: 1px 8px;
  border-radius: 10px;
  background: var(--gc-bg);
  border: 1px solid var(--gc-line-soft);
  font-size: 10.5px;
  color: var(--gc-text-3);
}

.gc-status-dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  display: inline-block;
}

.gc-status-dot.online {
  background: var(--gc-success);
}

.gc-status-dot.offline {
  background: #f59e0b;
}

/* ---- 消息列表 ---- */
.gc-message-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 18px 24px 20px;
  background: var(--gc-bg);
  scrollbar-width: thin;
  scrollbar-color: #dadce0 transparent;
}

.gc-message-list::-webkit-scrollbar {
  width: 6px;
}

.gc-message-list::-webkit-scrollbar-track {
  background: transparent;
}

.gc-message-list::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.gc-message-list::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.gc-loading-hint {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
  padding: 14px;
  font-size: 11.5px;
  color: var(--gc-text-3);
}

.gc-date-divider {
  display: flex;
  align-items: center;
  gap: 10px;
  margin: 18px 0;
}

.gc-date-divider::before,
.gc-date-divider::after {
  content: '';
  flex: 1;
  height: 1px;
  background: var(--gc-line);
}

.gc-date-divider span {
  font-size: 10.5px;
  color: var(--gc-text-3);
  white-space: nowrap;
}

.gc-system-msg {
  display: flex;
  justify-content: center;
  padding: 4px 10px;
  margin-bottom: 10px;
}

.gc-system-msg span {
  max-width: 80%;
  padding: 4px 14px;
  border-radius: 999px;
  background: #f1f5f9;
  color: var(--gc-text-2);
  font-size: 11px;
  line-height: 1.6;
  text-align: center;
}

.gc-message-wrapper {
  display: flex;
  flex-wrap: wrap;
  /* 头像与气泡顶部对齐：气泡再高，头像也钉在第一行，不会掉到底部 */
  align-items: flex-start;
  /* 行内（头像与气泡）8px，行间（昵称行与气泡）收紧到 4px，头部不空 */
  column-gap: 8px;
  row-gap: 4px;
  margin-bottom: 14px;
  /* 头像尺寸提成变量：meta 行与头像共用，改尺寸时不会只改一半 */
  --gc-avatar-w: 30px;
  animation: gcMsgIn 0.18s ease both;
}

.gc-message-wrapper.sent {
  flex-direction: row-reverse;
}

.gc-message-wrapper.received {
  flex-direction: row;
}

.gc-avatar-spacer {
  flex-shrink: 0;
}

/* 昵称与 IP 属地同一行，贴住容器左边缘（自己的消息贴右边缘） */
.gc-message-meta {
  order: -2;
  flex: 0 0 100%;
  display: flex;
  align-items: baseline;
  gap: 6px;
  min-width: 0;
  padding: 0;
}

.gc-message-wrapper.sent .gc-message-meta {
  justify-content: flex-end;
}

.gc-sender-name {
  font-size: 12px;
  font-weight: 600;
  line-height: 1.4;
  color: var(--gc-text-2);
  max-width: 62%;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  user-select: none;
}

/* 可点击头像：hover 手型 + 轻微放大，提示可查看资料（小悠机器人不带头像点击） */
.clickable-avatar {
  cursor: pointer;
  transition: transform 0.18s ease, box-shadow 0.18s ease;
}
.clickable-avatar:hover {
  transform: scale(1.08);
  box-shadow: 0 2px 10px rgba(0, 0, 0, 0.18);
}

.gc-member-avatar {
  /* 与 meta 行的缩进共用同一个变量，改尺寸时两边一起变 */
  width: var(--gc-avatar-w, 30px);
  height: var(--gc-avatar-w, 30px);
  border-radius: 50%;
  background-size: cover;
  background-position: center;
  flex-shrink: 0;
}

.gc-default-avatar {
  background: linear-gradient(135deg, #42a5f5 0%, #1e88e5 100%);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  font-size: 11px;
}

/* IP 属地跟在昵称后面，不抢视觉焦点 */
.gc-message-ip-region {
  flex-shrink: 0;
  font-size: 10.5px;
  line-height: 1.4;
  color: var(--gc-text-3);
  white-space: nowrap;
}

/* ---- 气泡基础 ---- */
.gc-message-bubble {
  position: relative;
  max-width: 62%;
  padding: 9px 13px;
  border-radius: 14px;
  line-height: 1.55;
  word-break: break-word;
}

.gc-message-bubble.sent {
  background: var(--gc-accent);
  color: #fff;
  border-bottom-right-radius: 4px;
  box-shadow: 0 1px 2px rgba(30, 136, 229, 0.25);
}

.gc-message-bubble.received {
  background: var(--gc-panel);
  color: var(--gc-text);
  border: 1px solid #e8ecf1;
  border-bottom-left-radius: 4px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

/* ---- 小悠：机器人与真人在视觉上要能一眼区分开 ---- */
.gc-bot-avatar {
  background: linear-gradient(135deg, #8b5cf6 0%, #6366f1 100%);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
}

.gc-message-bubble.gc-bubble-bot {
  background: linear-gradient(180deg, #f7f5ff 0%, #f2f0ff 100%);
  border: 1px solid #e4defc;
}

.gc-message-bubble.gc-bubble-bot .gc-message-text::before {
  content: 'AI';
  display: inline-block;
  margin-right: 6px;
  padding: 0 4px;
  border-radius: 4px;
  background: #8b5cf6;
  color: #fff;
  font-size: 9px;
  line-height: 14px;
  vertical-align: 1px;
  letter-spacing: 0.5px;
}

/* 占位气泡：三个跳点 + 文案，避免「点了没反应」 */
.gc-bot-thinking {
  display: flex;
  align-items: center;
  gap: 4px;
  font-size: 12.5px;
  color: var(--gc-text-2);
}

.gc-bot-thinking span {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #8b5cf6;
  opacity: 0.35;
  animation: gc-bot-blink 1.2s infinite ease-in-out;
}

.gc-bot-thinking span:nth-child(2) { animation-delay: 0.15s; }
.gc-bot-thinking span:nth-child(3) { animation-delay: 0.3s; }

.gc-bot-thinking em {
  margin-left: 4px;
  font-style: normal;
}

@keyframes gc-bot-blink {
  0%, 80%, 100% { opacity: 0.25; transform: translateY(0); }
  40% { opacity: 1; transform: translateY(-2px); }
}

.gc-message-text {
  font-size: 13.5px;
  line-height: 1.6;
}

.gc-message-text :deep(a) {
  color: inherit;
  text-decoration: underline;
}

.gc-message-time {
  margin-top: 3px;
  font-size: 10.5px;
  opacity: 0.85;
  font-variant-numeric: tabular-nums;
}

.gc-message-bubble.sent .gc-message-time {
  color: rgba(255, 255, 255, 0.8);
  text-align: right;
}

.gc-message-bubble.received .gc-message-time {
  color: var(--gc-text-3);
  text-align: left;
}

/* 发送失败标记：反压（服务繁忙）等错误时出现在时间戳后面 */
.gc-send-failed {
  margin-left: 6px;
  padding: 1px 7px;
  border-radius: 999px;
  background: #fff;
  color: var(--gc-danger);
  font-size: 9.5px;
}

/* ---- 语音消息：轻蓝胶囊 + 播放圆钮 + 波形 ---- */
.gc-message-bubble.gc-bubble-voice {
  padding: 8px 12px;
  background: var(--gc-accent-soft);
  color: var(--gc-accent);
  border: 1px solid var(--gc-accent-line);
  box-shadow: none;
}

.gc-message-bubble.gc-bubble-voice.sent {
  background: var(--gc-accent);
  color: #fff;
  border-color: var(--gc-accent);
}

.gc-voice-msg {
  display: flex;
  align-items: center;
  gap: 8px;
  min-width: 84px;
  cursor: pointer;
  user-select: none;
}

.gc-voice-msg.sent {
  flex-direction: row-reverse;
}

.gc-voice-play {
  width: 24px;
  height: 24px;
  flex-shrink: 0;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(255, 255, 255, 0.9);
  color: var(--gc-accent);
}

.gc-voice-msg.sent .gc-voice-play {
  background: rgba(255, 255, 255, 0.22);
  color: #fff;
}

.gc-voice-msg-icon {
  font-size: 9px;
  line-height: 1;
}

.gc-voice-msg-bars {
  flex: 1;
  min-width: 0;
  height: 18px;
  display: flex;
  align-items: center;
  gap: 2px;
}

.gc-voice-msg-bar {
  width: 2px;
  height: 8px;
  border-radius: 1px;
  background: currentColor;
  opacity: 0.5;
  transform-origin: center;
}

.gc-voice-msg-bar:nth-child(1) { height: 7px; }
.gc-voice-msg-bar:nth-child(2) { height: 12px; }
.gc-voice-msg-bar:nth-child(3) { height: 16px; }
.gc-voice-msg-bar:nth-child(4) { height: 10px; }
.gc-voice-msg-bar:nth-child(5) { height: 6px; }

.gc-voice-msg.playing .gc-voice-msg-bar {
  animation: gcVoiceMsgBar 0.9s ease-in-out infinite;
}

.gc-voice-msg.playing .gc-voice-msg-bar:nth-child(1) { animation-delay: 0s; }
.gc-voice-msg.playing .gc-voice-msg-bar:nth-child(2) { animation-delay: 0.12s; }
.gc-voice-msg.playing .gc-voice-msg-bar:nth-child(3) { animation-delay: 0.24s; }
.gc-voice-msg.playing .gc-voice-msg-bar:nth-child(4) { animation-delay: 0.36s; }
.gc-voice-msg.playing .gc-voice-msg-bar:nth-child(5) { animation-delay: 0.48s; }

.gc-voice-msg-duration {
  flex-shrink: 0;
  font-size: 10.5px;
  opacity: 0.85;
  font-variant-numeric: tabular-nums;
}

/* ---- 图片 / 视频：统一媒体卡片 ---- */
.gc-message-bubble.gc-bubble-media {
  padding: 5px;
  background: var(--gc-panel);
  color: var(--gc-text);
  border: 1px solid #e8ecf1;
  border-radius: 12px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.gc-message-bubble.gc-bubble-media.sent {
  background: var(--gc-panel);
  color: var(--gc-text);
  border-color: #e8ecf1;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.gc-bubble-media .gc-message-time {
  padding: 5px 6px 2px;
  margin-top: 0;
  color: var(--gc-text-3) !important;
  text-align: right !important;
}

.gc-image-container {
  position: relative;
  max-width: 280px;
  border-radius: 9px;
  overflow: hidden;
  background: #f1f5f9;
  cursor: pointer;
}

.gc-message-image {
  display: block;
  width: 100%;
  max-height: 240px;
  object-fit: cover;
  border-radius: 9px;
  opacity: 0;
  cursor: zoom-in;
  transition: opacity 0.25s ease;
}

.gc-image-loading {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  background: rgba(248, 250, 252, 0.7);
  color: var(--gc-text-2);
  font-size: 16px;
}

.gc-video-container {
  position: relative;
  max-width: 300px;
  border-radius: 9px;
  overflow: hidden;
  background: #0f172a;
}

.gc-message-video {
  display: block;
  width: 100%;
  max-height: 260px;
  border-radius: 9px;
  background: #000;
}

.gc-media-tag {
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
  border: 1px solid var(--gc-accent-line);
  color: var(--gc-accent);
  font-size: 10px;
  font-weight: 500;
  pointer-events: none;
  backdrop-filter: blur(4px);
}

/* ==================== 输入区 ==================== */
.gc-input-area {
  position: relative;
  flex-shrink: 0;
  padding: 12px 20px 16px;
  background: var(--gc-panel);
  border-top: 1px solid var(--gc-line);
}

.gc-composer {
  padding: 6px 8px 8px;
  background: var(--gc-bg);
  border: 1px solid var(--gc-line);
  border-radius: 12px;
  transition: background-color 0.18s ease, border-color 0.18s ease, box-shadow 0.18s ease;
}

.gc-composer:focus-within {
  background: var(--gc-panel);
  border-color: #bfdbfe;
  box-shadow: 0 0 0 3px rgba(30, 136, 229, 0.08);
}

.gc-input-toolbar {
  display: flex;
  gap: 2px;
  padding: 0 2px 4px;
}

.gc-toolbar-btn {
  width: 30px;
  height: 30px;
  border: none;
  background: transparent;
  border-radius: 6px;
  cursor: pointer;
  color: var(--gc-text-2);
  font-size: 13px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.gc-toolbar-btn:hover {
  background: #eef2f7;
  color: var(--gc-accent);
}

/* 群聊助手入口：与普通工具按钮区分开，但沿用主蓝配色 */
.gc-toolbar-ai {
  color: var(--gc-accent);
  background: var(--gc-accent-soft);
}

.gc-toolbar-ai:hover {
  background: #dbeafe;
  color: var(--gc-accent-hover);
}

/* 小悠入口：紫色与 AI 气泡呼应，与群聊助手的蓝色区分开 */
.gc-toolbar-bot {
  color: #7c3aed;
  background: #f1ecfe;
}

.gc-toolbar-bot:hover {
  background: #e6dcfd;
  color: #6d28d9;
}

.gc-toolbar-bot:disabled {
  cursor: not-allowed;
  opacity: 0.65;
}

.gc-input-row {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 0 2px;
}

.gc-input-field {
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
  color: var(--gc-text);
}

.gc-input-field::placeholder {
  color: var(--gc-text-3);
}

.gc-send-btn {
  flex-shrink: 0;
  width: 36px;
  height: 36px;
  border: none;
  border-radius: 9px;
  background: var(--gc-accent);
  color: #fff;
  font-size: 13px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease;
}

.gc-send-btn:hover:not(:disabled) {
  background: var(--gc-accent-hover);
}

.gc-send-btn:disabled {
  background: #e2e8f0;
  color: var(--gc-text-3);
  cursor: not-allowed;
}

/* ---- 按住说话 ---- */
.gc-voice-btn {
  flex-shrink: 0;
  width: 36px;
  height: 36px;
  border: none;
  border-radius: 50%;
  background: #eef2f7;
  color: var(--gc-text-2);
  font-size: 13px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background-color 0.16s ease, color 0.16s ease;
}

.gc-voice-btn:hover {
  background: var(--gc-accent-soft);
  color: var(--gc-accent);
}

.gc-voice-btn.gc-voice-active {
  background: var(--gc-danger);
  color: #fff;
  animation: gcVoicePulse 1.4s ease-in-out infinite;
}

.gc-voice-overlay {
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
  background: var(--gc-panel);
  border: 1px solid var(--gc-line);
  border-radius: 12px;
  box-shadow: 0 12px 32px rgba(15, 23, 42, 0.12);
}

.gc-voice-wave {
  display: flex;
  align-items: center;
  gap: 3px;
  height: 40px;
}

.gc-wave-bar {
  width: 3px;
  border-radius: 2px;
  background: var(--gc-accent);
  animation: gcWaveAnim 0.6s ease-in-out infinite alternate;
}

.gc-wave-bar.is-live {
  animation: none;
  transition: height 0.08s linear;
}

.gc-voice-text {
  width: 100%;
  max-height: 72px;
  min-height: 22px;
  overflow-y: auto;
  font-size: 12.5px;
  line-height: 1.6;
  text-align: center;
  word-break: break-all;
}

.gc-voice-hint {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: var(--gc-text-3);
}

.gc-voice-timer {
  color: var(--gc-text);
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.gc-rec-dot {
  font-size: 7px;
  color: var(--gc-danger);
  animation: gcVoicePulse 1.2s ease-in-out infinite;
}

.gc-voice-progress {
  width: 100%;
  height: 4px;
  border-radius: 2px;
  background: var(--gc-line-soft);
  overflow: hidden;
}

.gc-voice-progress-bar {
  height: 100%;
  background: var(--gc-accent);
  transition: width 0.1s linear;
}

.gc-voice-progress.urgent .gc-voice-progress-bar {
  background: var(--gc-danger);
}

.gc-voice-tip {
  padding: 3px 12px;
  border-radius: 10px;
  background: var(--gc-bg);
  color: var(--gc-text-3);
  font-size: 10.5px;
}

.gc-voice-tip.cancel {
  background: var(--gc-danger);
  color: #fff;
}

.gc-voice-fade-enter-active,
.gc-voice-fade-leave-active {
  transition: opacity 0.18s ease, transform 0.18s ease;
}

.gc-voice-fade-enter-from,
.gc-voice-fade-leave-to {
  opacity: 0;
  transform: translateY(6px);
}

/* ==================== 错误提示 ==================== */
.gc-error-toast {
  position: fixed;
  top: 24px;
  left: 50%;
  z-index: 2000;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 18px;
  border-radius: 10px;
  background: var(--gc-panel);
  border: 1px solid #fecaca;
  border-left: 3px solid var(--gc-danger);
  color: #b91c1c;
  font-size: 12.5px;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.12);
  white-space: nowrap;
}

.gc-error-toast i {
  color: var(--gc-danger);
}

.gc-toast-enter-active {
  animation: gcToastIn 0.2s ease both;
}

.gc-toast-leave-active {
  animation: gcToastIn 0.2s ease reverse both;
}

/* ==================== 动画 ==================== */
@keyframes gcMsgIn {
  from { opacity: 0; transform: translateY(4px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes gcSlideUp {
  from { opacity: 0; transform: translateY(100%); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes gcToastIn {
  from { opacity: 0; transform: translate(-50%, -12px); }
  to { opacity: 1; transform: translate(-50%, 0); }
}

@keyframes gcVoicePulse {
  0%, 100% { box-shadow: 0 0 0 0 rgba(220, 38, 38, 0.35); }
  50% { box-shadow: 0 0 0 8px rgba(220, 38, 38, 0); }
}

@keyframes gcWaveAnim {
  0% { height: 6px; opacity: 0.4; }
  50% { height: 30px; opacity: 1; }
  100% { height: 10px; opacity: 0.6; }
}

@keyframes gcVoiceMsgBar {
  0%, 100% { transform: scaleY(0.55); opacity: 0.45; }
  50% { transform: scaleY(1); opacity: 1; }
}

/* ==================== 窄屏适配 ==================== */
@media (max-width: 1000px) {
  .gc-sidebar {
    width: 260px;
    min-width: 240px;
  }

  .gc-member-panel {
    flex-basis: 240px;
  }
}

@media (max-width: 760px) {
  .gc-sidebar {
    width: 220px;
    min-width: 200px;
  }

  .gc-chat-window {
    position: relative;
  }

  .gc-member-panel {
    position: absolute;
    top: 0;
    right: 0;
    bottom: 0;
    width: min(78%, 280px);
    z-index: 6;
    box-shadow: -8px 0 24px rgba(15, 23, 42, 0.12);
  }

  .gc-message-list {
    padding: 14px 14px 16px;
  }

  .gc-input-area {
    padding: 10px 12px 12px;
  }

  .gc-message-bubble {
    max-width: 76%;
  }
}
</style>
