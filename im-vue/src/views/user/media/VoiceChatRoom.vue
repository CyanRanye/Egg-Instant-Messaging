<template>
  <div class="vc-layout">
    <!-- 未进入房间：全屏房间列表，一行四个 -->
    <div v-if="!currentRoom" class="vc-lobby">
      <div class="vc-lobby-header">
        <div class="vc-lobby-title">
          <h2>语音聊天室</h2>
          <span class="vc-connection-status">
            <span class="vc-status-dot" :class="connectionStatusClass"></span>
            {{ connectionStatusText }}
          </span>
        </div>
        <div class="vc-lobby-actions">
          <div class="vc-search-box vc-lobby-search">
            <i class="fas fa-search vc-search-icon"></i>
            <input
              v-model="roomSearchKeyword"
              type="text"
              placeholder="搜索房间..."
              autocomplete="off"
            />
          </div>
          <div class="vc-quickjoin">
            <input
              v-model="quickJoinId"
              type="text"
              class="vc-input-field vc-quickjoin-input"
              placeholder="输入 15 位房间 ID 快速入房"
              maxlength="15"
              autocomplete="off"
              @keypress="handleQuickJoinKeyPress"
            />
            <button class="vc-lobby-btn primary" @click="submitQuickJoin">
              <i class="fas fa-bolt"></i> 快速入房
            </button>
          </div>
          <button class="vc-lobby-btn" @click="refreshRoomList" :disabled="loading" title="刷新房间列表">
            <i class="fas fa-sync-alt" :class="{ 'fa-spin': loading }"></i>
          </button>
          <button class="vc-lobby-btn primary" @click="openCreateRoomModal">
            <i class="fas fa-plus"></i> 创建房间
          </button>
        </div>
      </div>

      <div class="vc-lobby-body">
        <div v-if="loading" class="vc-empty-list">
          <i class="fas fa-spinner fa-spin"></i>
          <p>正在加载房间列表...</p>
        </div>
        <div v-else-if="filteredRooms.length === 0" class="vc-empty-list">
          <i class="fas fa-door-closed"></i>
          <p>{{ roomSearchKeyword ? '未找到匹配的房间' : '暂无可用房间，创建一个吧！' }}</p>
        </div>
        <div v-else class="vc-room-grid">
          <div
            v-for="room in filteredRooms"
            :key="room.name"
            class="vc-room-card"
            @click="openJoinModal(room.name)"
          >
            <div class="vc-room-card-head">
              <span class="vc-room-name" v-html="purify.sanitize(room.name)"></span>
              <i v-if="room.locked" class="fas fa-lock vc-room-lock" title="需要密码"></i>
            </div>
            <div class="vc-room-card-owner">
              <i class="fas fa-crown vc-owner-mark"></i>
              <span>{{ room.ownerNickname || '未知房主' }}</span>
            </div>
            <div class="vc-room-card-foot">
              <span><i class="fas fa-users"></i> {{ room.userCount || 0 }}/26</span>
              <span class="vc-room-enter">进入 <i class="fas fa-chevron-right"></i></span>
            </div>
          </div>
        </div>
      </div>
    </div>

    <div class="vc-chat-area" v-else>
      <div class="vc-chat-window">
        <div class="vc-chat-header">
          <div class="vc-chat-header-left">
            <div class="vc-chat-header-info">
              <div class="vc-chat-header-name">
                <span v-html="purify.sanitize(currentRoom)"></span>
                <span class="vc-room-id" v-if="currentRoomId" @click="copyRoomId" :title="'点击复制房间 ID'">
                  <i class="fas fa-hashtag"></i>{{ currentRoomId }}
                </span>
              </div>
              <div class="vc-chat-header-status">
                <span class="vc-status-dot" :class="connectionStatusClass"></span>
                {{ userCount }} 人在线
                <span v-if="roomOwnerNickname" class="vc-header-owner">
                  <i class="fas fa-crown vc-owner-mark"></i>{{ roomOwnerNickname }}
                </span>
                <span v-if="isMicEnabled || isAudioEnabled" class="vc-voice-indicator">
                  <span v-if="isMicEnabled" class="vc-voice-tag mic-on"><i class="fas fa-microphone"></i> 麦克风</span>
                  <span v-if="isAudioEnabled" class="vc-voice-tag audio-on"><i class="fas fa-volume-up"></i> 接收</span>
                </span>
              </div>
            </div>
          </div>
          <div class="vc-chat-header-right">
            <button class="vc-toolbar-btn" :class="{ active: isMicEnabled }" @click="toggleMicrophone" :title="isMicEnabled ? '关闭麦克风' : '开启麦克风'">
              <i :class="isMicEnabled ? 'fas fa-microphone' : 'fas fa-microphone-slash'"></i>
            </button>
            <button class="vc-toolbar-btn" :class="{ active: isAudioEnabled }" @click="toggleAudio" :title="isAudioEnabled ? '关闭接收语音' : '开启接收语音'">
              <i :class="isAudioEnabled ? 'fas fa-volume-up' : 'fas fa-volume-mute'"></i>
            </button>
            <button class="vc-toolbar-btn" :class="{ active: showUserPanel }" @click="showUserPanel = !showUserPanel" title="在线用户">
              <i class="fas fa-users"></i>
            </button>
            <button class="vc-toolbar-btn" @click="openLeaveModal" title="离开房间">
              <i class="fas fa-sign-out-alt"></i>
            </button>
          </div>
        </div>

        <div class="vc-chat-body">
          <div class="vc-message-list" ref="messagesRef">
            <div v-if="messages.length === 0" class="vc-empty-msg">
              <i class="fas fa-comment-dots"></i>
              <p>这是新房间的开始，发送第一条消息吧！</p>
            </div>
            <template v-for="(msg, index) in messages" :key="index">
            <div v-if="msg.isSystem" class="vc-system-msg">
              <span>{{ msg.content }}</span>
            </div>
            <div
              v-else
              class="vc-message-wrapper"
              :class="msg.username === currentUsername ? 'sent' : 'received'"
            >
              <!-- 昵称 + IP 属地合并成气泡上方一行，与群聊保持一致 -->
              <div class="vc-message-meta">
                <span
                  v-if="msg.username !== currentUsername"
                  class="vc-sender-name"
                  :title="msg.nickname || msg.username"
                >{{ msg.nickname || msg.username }}</span>
                <span v-if="msg.ipRegion" class="vc-message-ip-region">IP属地：{{ msg.ipRegion }}</span>
              </div>
              <div class="vc-avatar-spacer">
                <div
                  v-if="msg.avatar"
                  class="vc-msg-avatar"
                  :style="{ backgroundImage: `url(/uploads/${msg.avatar})` }"
                ></div>
                <div v-else class="vc-msg-avatar vc-default-avatar">
                  {{ (msg.nickname || msg.username || '?').slice(0, 1) }}
                </div>
              </div>
              <div
                class="vc-message-bubble"
                :class="msg.username === currentUsername ? 'sent' : 'received'"
              >
                <div class="vc-message-text" v-html="purify.sanitize(msg.content)"></div>
                <div class="vc-message-time">{{ msg.time }}</div>
              </div>
            </div>
            </template>
          </div>

          <div class="vc-typing-indicator">
            <span v-if="typingUser">{{ typingUser }} 对方正在输入...</span>
          </div>

          <div class="vc-input-area">
            <div class="vc-input-row">
              <input
                type="text"
                class="vc-input-field"
                placeholder="输入消息..."
                maxlength="2000"
                v-model="messageInput"
                @keypress="handleKeyPress"
                @input="handleTyping"
              />
              <button class="vc-send-btn" @click="sendMessage" :disabled="!messageInput.trim()" title="发送">
                <i class="fas fa-paper-plane"></i>
              </button>
            </div>
            <div class="vc-error">{{ chatError }}</div>
          </div>
        </div>

        <transition name="vc-slide">
          <div v-if="showUserPanel" class="vc-user-panel">
            <div class="vc-user-panel-header">
              <span><i class="fas fa-users"></i> 在线用户 ({{ users.length }})</span>
              <button class="vc-user-panel-close" @click="showUserPanel = false">
                <i class="fas fa-times"></i>
              </button>
            </div>
            <ul class="vc-user-list">
              <li v-if="users.length === 0" class="vc-user-empty">暂无用户</li>
              <li v-for="user in users" :key="user.username" class="vc-user-item" @click="openMemberCard(user)">
                <span class="vc-user-avatar" :style="getMemberAvatarStyle(user)">
                  <template v-if="!user.avatar">{{ (user.nickname || '?').slice(0, 1) }}</template>
                </span>
                <span class="vc-user-info">
                  <span class="vc-user-name">
                    <span v-html="purify.sanitize(user.nickname || user.username)"></span>
                    <i v-if="user.owner" class="fas fa-crown vc-owner-mark" title="房主"></i>
                    <span v-if="user.username === currentUsername" class="vc-you-tag">(你)</span>
                  </span>
                  <span class="vc-user-ip">{{ user.ipRegion ? 'IP属地：' + user.ipRegion : 'IP属地未知' }}</span>
                </span>
                <!-- 房主对他人直接给出管理操作，不用先点开资料卡 -->
                <span v-if="isOwner && user.username !== currentUsername" class="vc-user-actions" @click.stop>
                  <button class="vc-user-action-btn" title="转让房主" @click="confirmTransferOwner(user)">
                    <i class="fas fa-crown"></i>
                  </button>
                  <button class="vc-user-action-btn danger" title="移出房间" @click="confirmKickMember(user)">
                    <i class="fas fa-user-minus"></i>
                  </button>
                </span>
              </li>
            </ul>

            <div v-if="isOwner" class="vc-user-panel-section vc-owner-actions">
              <div class="vc-owner-actions-title"><i class="fas fa-crown"></i> 房主管理</div>
              <div class="vc-owner-actions-row">
                <button class="vc-panel-btn" @click="openChangePasswordModal">
                  <i class="fas fa-key"></i> {{ roomLocked ? '修改密码' : '设置密码' }}
                </button>
                <button class="vc-panel-btn danger" @click="dissolveRoom">
                  <i class="fas fa-trash"></i> 解散房间
                </button>
              </div>
              <p class="vc-owner-hint">点击成员查看资料；列表右侧可直接转让房主或移出</p>
            </div>

            <div class="vc-user-panel-section">
              <div class="vc-voice-status">
                <span class="vc-voice-status-label">语音状态:</span>
                <span v-html="purify.sanitize(voiceStatus)"></span>
              </div>
              <!-- 谁在开麦：SFU 模式下按正在推流的账号实时渲染 -->
              <div class="vc-speakers">
                <div class="vc-speakers-title">
                  <i class="fas fa-microphone-alt"></i>
                  正在发言 ({{ speakingUsers.length }})
                </div>
                <div v-if="speakingUsers.length === 0" class="vc-speakers-empty">暂无人在发言</div>
                <ul v-else class="vc-speakers-list">
                  <li v-for="name in speakingUsers" :key="name" class="vc-speaker-item">
                    <span class="vc-speaker-avatar">{{ speakingAvatarLetter(name) }}</span>
                    <span class="vc-speaker-name">
                      {{ speakingDisplayName(name) }}
                      <em v-if="name === currentUsername" class="vc-speaker-self">(你)</em>
                    </span>
                    <span class="vc-speaking-wave" aria-hidden="true">
                      <i></i><i></i><i></i>
                    </span>
                  </li>
                </ul>
              </div>
            </div>
          </div>
        </transition>
      </div>
    </div>

    <transition name="vc-toast">
      <div v-if="toast.text" class="vc-toast" :class="toast.type">
        <i :class="toast.type === 'success' ? 'fas fa-check-circle' : 'fas fa-exclamation-circle'"></i>
        {{ toast.text }}
      </div>
    </transition>

    <div class="vc-modal" :style="{ display: showCreateRoomModal ? 'flex' : 'none' }" @click.self="closeAllModals">
      <div class="vc-modal-content">
        <div class="vc-modal-header">
          <h3><i class="fas fa-plus-circle"></i> 创建新房间</h3>
          <button class="vc-modal-close" @click="closeAllModals">&times;</button>
        </div>
        <div class="vc-modal-body">
          <div class="vc-form-group">
            <label>房间名称</label>
            <input type="text" class="vc-input-field" placeholder="输入房间名称" v-model="modalRoomName" />
          </div>
          <div class="vc-form-group">
            <label>房间密码 <span class="vc-optional">（留空则公开）</span></label>
            <input type="password" class="vc-input-field" placeholder="可选，设置后需密码才能加入" v-model="modalPassword" maxlength="32" />
          </div>
          <div class="vc-error">{{ createRoomError }}</div>
        </div>
        <div class="vc-modal-footer">
          <button class="vc-modal-btn cancel" @click="closeAllModals">取消</button>
          <button class="vc-modal-btn confirm" @click="createRoom">创建</button>
        </div>
      </div>
    </div>

    <div class="vc-modal" :style="{ display: showJoinModal ? 'flex' : 'none' }" @click.self="closeAllModals">
      <div class="vc-modal-content">
        <div class="vc-modal-header">
          <h3><i class="fas fa-door-open"></i> 加入房间</h3>
          <button class="vc-modal-close" @click="closeAllModals">&times;</button>
        </div>
        <div class="vc-modal-body">
          <p class="vc-modal-desc">你即将加入房间: <strong v-html="purify.sanitize(joinRoomNameDisplay)"></strong></p>
          <div class="vc-form-group" v-if="joinRoomLocked">
            <label>房间密码</label>
            <input type="password" class="vc-input-field" placeholder="请输入房间密码" v-model="joinPassword" maxlength="32" @keypress="handleJoinKeyPress" />
          </div>
          <div class="vc-form-group vc-identity-hint">
            <i class="fas fa-id-card"></i>
            将以你的实名账号 <strong>{{ currentUsername || '...' }}</strong> 加入
          </div>
          <div class="vc-error">{{ joinError }}</div>
        </div>
        <div class="vc-modal-footer">
          <button class="vc-modal-btn cancel" @click="closeAllModals">取消</button>
          <button class="vc-modal-btn confirm" @click="confirmJoinRoom">加入</button>
        </div>
      </div>
    </div>

    <div class="vc-modal" :style="{ display: showLeaveModal ? 'flex' : 'none' }" @click.self="closeAllModals">
      <div class="vc-modal-content">
        <div class="vc-modal-header">
          <h3><i class="fas fa-sign-out-alt"></i> 离开房间</h3>
          <button class="vc-modal-close" @click="closeAllModals">&times;</button>
        </div>
        <div class="vc-modal-body">
          <p>你确定要离开当前房间吗？</p>
          <p class="vc-modal-desc">离开后需要重新加入才能继续聊天</p>
        </div>
        <div class="vc-modal-footer">
          <button class="vc-modal-btn cancel" @click="closeAllModals">取消</button>
          <button class="vc-modal-btn confirm danger" @click="confirmLeaveRoom">确认离开</button>
        </div>
      </div>
    </div>

    <div class="vc-modal" :style="{ display: showMemberCard ? 'flex' : 'none' }" @click.self="closeAllModals">
      <div class="vc-modal-content vc-member-card">
        <div class="vc-modal-header">
          <h3><i class="fas fa-user-circle"></i> 成员资料</h3>
          <button class="vc-modal-close" @click="closeAllModals">&times;</button>
        </div>
        <div class="vc-modal-body" v-if="selectedMember">
          <div class="vc-member-card-head">
            <span class="vc-user-avatar vc-user-avatar-lg" :style="getMemberAvatarStyle(selectedMember)">
              <template v-if="!selectedMember.avatar">{{ (selectedMember.nickname || '?').slice(0, 1) }}</template>
            </span>
            <div>
              <div class="vc-member-card-name">
                <span v-html="purify.sanitize(selectedMember.nickname || selectedMember.username)"></span>
                <i v-if="selectedMember.owner" class="fas fa-crown vc-owner-mark" title="房主"></i>
              </div>
              <div class="vc-member-card-account">@{{ selectedMember.username }}</div>
            </div>
          </div>
          <div class="vc-member-card-rows" v-if="memberProfileLoading">
            <div class="vc-member-card-loading"><i class="fas fa-spinner fa-spin"></i> 加载详细资料...</div>
          </div>
          <div class="vc-member-card-rows" v-else-if="memberProfile">
            <div class="vc-member-card-row"><span>账号</span><span>{{ memberProfile.username }}</span></div>
            <div class="vc-member-card-row"><span>昵称</span><span>{{ memberProfile.nickname }}</span></div>
            <div class="vc-member-card-row"><span>等级</span><span>Lv.{{ memberProfile.level }} {{ memberProfile.titleName || '' }}</span></div>
            <div class="vc-member-card-row"><span>地区</span><span>{{ memberProfile.region || '未设置' }}</span></div>
            <div class="vc-member-card-row"><span>IP 属地</span><span>{{ selectedMember.ipRegion || memberProfile.ipRegion || '未知' }}</span></div>
            <div class="vc-member-card-row"><span>签名</span><span>{{ memberProfile.bio || '未设置' }}</span></div>
            <div class="vc-member-card-row"><span>加入时间</span><span>{{ formatJoinDate(memberProfile.joinDate) }}</span></div>
          </div>
          <div class="vc-member-card-rows" v-else>
            <div class="vc-member-card-row"><span>账号</span><span>{{ selectedMember.username }}</span></div>
            <div class="vc-member-card-row"><span>IP 属地</span><span>{{ selectedMember.ipRegion || '未知' }}</span></div>
            <div class="vc-member-card-loading">详细资料加载失败，仅显示房间内公开信息</div>
          </div>
        </div>
        <div class="vc-modal-footer">
          <button
            v-if="isOwner && selectedMember && selectedMember.username !== currentUsername"
            class="vc-modal-btn transfer"
            @click="confirmTransferOwner"
          >转让房主</button>
          <button
            v-if="isOwner && selectedMember && selectedMember.username !== currentUsername"
            class="vc-modal-btn confirm danger"
            @click="confirmKickMember"
          >移出房间</button>
          <button class="vc-modal-btn cancel" @click="closeAllModals">关闭</button>
        </div>
      </div>
    </div>

    <div class="vc-modal" :style="{ display: showQuickJoinPassword ? 'flex' : 'none' }" @click.self="closeAllModals">
      <div class="vc-modal-content">
        <div class="vc-modal-header">
          <h3><i class="fas fa-lock"></i> 房间需要密码</h3>
          <button class="vc-modal-close" @click="closeAllModals">&times;</button>
        </div>
        <div class="vc-modal-body">
          <p class="vc-modal-desc">该房间已设置密码，请输入后加入</p>
          <div class="vc-form-group">
            <label>房间密码</label>
            <input
              type="password"
              class="vc-input-field"
              placeholder="请输入房间密码"
              v-model="quickJoinPassword"
              maxlength="32"
              @keypress="handleQuickJoinPasswordKeyPress"
            />
          </div>
          <div class="vc-error">{{ quickJoinError }}</div>
        </div>
        <div class="vc-modal-footer">
          <button class="vc-modal-btn cancel" @click="closeAllModals">取消</button>
          <button class="vc-modal-btn confirm" @click="submitQuickJoinWithPassword">加入</button>
        </div>
      </div>
    </div>

    <div class="vc-modal" :style="{ display: showPasswordModal ? 'flex' : 'none' }" @click.self="closeAllModals">
      <div class="vc-modal-content">
        <div class="vc-modal-header">
          <h3><i class="fas fa-key"></i> {{ roomLocked ? '修改房间密码' : '设置房间密码' }}</h3>
          <button class="vc-modal-close" @click="closeAllModals">&times;</button>
        </div>
        <div class="vc-modal-body">
          <div class="vc-form-group">
            <label>新密码 <span class="vc-optional">（留空则取消密码）</span></label>
            <input type="password" class="vc-input-field" placeholder="输入新密码" v-model="newRoomPassword" maxlength="32" />
          </div>
          <div class="vc-error">{{ ownerActionError }}</div>
        </div>
        <div class="vc-modal-footer">
          <button class="vc-modal-btn cancel" @click="closeAllModals">取消</button>
          <button class="vc-modal-btn confirm" @click="submitChangePassword">保存</button>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onUnmounted, nextTick } from 'vue'
import { getAccessToken as _getAccessToken } from '@/js/common/token-manager.js'
import { RtcMode, RtcScene } from '@/rtc/contract.js'
import { loadRtcConfig } from '@/rtc/config.js'
import { attachHeartbeat } from '../../../utils/wsHeartbeat'
import { buildWsUrl } from '../../../js/common/ws-url.js'
import { getCachedPublicIp } from '../../../js/common/ip-client.js'

const purify = window.DOMPurify()
purify.setConfig({
  FORBID_TAGS: ['style', 'script', 'iframe', 'frame', 'object', 'embed', 'link', 'meta', 'base'],
  FORBID_ATTR: ['onerror', 'onload', 'onclick', 'onmouseover', 'style'],
  ALLOW_DATA_ATTR: false,
  USE_PROFILES: {
    html: true,
    svg: true,
    svgFilters: true,
    mathMl: false
  }
})

let xssAttempts = 0
const MAX_XSS_ATTEMPTS = 3
const SECURITY_WARNINGS = [
  "请不要XSS攻击，当前脚本已失效"
]

const MAX_RECONNECT_ATTEMPTS = 5
const RECONNECT_DELAY = 3000
// 这四类信令只服务于旧内网 mesh；native 已改走 SFU，trtc 由 SDK 接管，均整段跳过
const VOICE_SIGNAL_TYPES = new Set(['VOICE_READY', 'VOICE_OFFER', 'VOICE_ANSWER', 'VOICE_ICE_CANDIDATE'])
let reconnectAttempts = 0
let socket = null
// 必须是 ref：模板里大量 isOwner / 是否自己消息的判断都依赖它，
// 用普通变量时赋值不会触发重渲染，房主看不到管理按钮、自己消息也不会右对齐
const currentUsername = ref(null)
let joinRoomData = null
let typingTimeout = null
let isTyping = false

let localStream = null
let peerConnections = {}
const isAudioEnabled = ref(false)
let dataChannel = null
let voiceSocket = null

// ---- TRTC 语音 ----
// rtcMode 由后端 /api/rtc/config 下发：native 走下面原有的 mesh 逻辑，trtc 由该模块接管媒体面。
// 文字消息、成员列表、房间列表等与语音无关的能力，两种模式走的是同一套 WS，不受影响。
//
// TRTC SDK 体积大（约 1.1MB），必须懒加载：模块用动态 import 按需拉取，
// 因此状态 ref 由组件持有，模块加载后写入同一批 ref，组件侧无需二次同步。
const rtcMode = ref(RtcMode.NATIVE)
const trtcRemoteUsers = ref([])
const trtcSpeakingUsers = ref([])
const trtcVoiceStatus = ref('未连接')
let trtcRtc = null
let trtcLoading = null

// ---- native 语音 SFU（mediasoup，复用 sfu-server）----
let sfuVoice = null
let sfuLoading = null
/** 语音媒体面故障后的重建中标记：避免 recv/send 两条 transport 同时上报时重复重连 */
let voiceSfuRecovering = false
/** 正在推流的账号列表（含自己），驱动「谁在说话」面板 */
const speakingUsers = ref([])

/** 懒加载 TRTC 语音模块（失败后可重试，不会缓存 rejected 的 promise） */
function ensureTrtcModule() {
  if (trtcRtc) return Promise.resolve(trtcRtc)
  if (!trtcLoading) {
    trtcLoading = import('@/rtc-trtc/voiceRoomRtc.js')
      .then(({ createVoiceRoomRtc }) => {
        trtcRtc = createVoiceRoomRtc({
          state: {
            remoteUsers: trtcRemoteUsers,
            speakingUsers: trtcSpeakingUsers,
            voiceStatus: trtcVoiceStatus,
          },
        })
        return trtcRtc
      })
      .catch((e) => {
        trtcLoading = null
        throw e
      })
  }
  return trtcLoading
}

/** 懒加载 native SFU 语音模块 */
function ensureSfuModule() {
  if (sfuVoice) return Promise.resolve(sfuVoice)
  if (!sfuLoading) {
    sfuLoading = import('@/composables/useVoiceRoomSfu.js')
      .then(({ createVoiceRoomSfu }) => {
        sfuVoice = createVoiceRoomSfu()
        return sfuVoice
      })
      .catch((e) => {
        sfuLoading = null
        throw e
      })
  }
  return sfuLoading
}

const ICE_CANDIDATE_INTERVAL = 100
const ICE_SERVERS = [
  { urls: "stun:stun.l.google.com:19302" },
  { urls: "stun:stun1.l.google.com:19302" },
  { urls: "stun:stun2.l.google.com:19302" },
  { urls: "stun:stun3.l.google.com:19302" },
  { urls: "stun:stun4.l.google.com:19302" }
]
let lastIceCandidateTimers = {}
let pendingIceCandidates = {}
let iceRestartAttempts = {}
const MAX_ICE_RESTART_ATTEMPTS = 3

const HEARTBEAT_INTERVAL = 20000
const HEARTBEAT_TIMEOUT = 30000
let heartbeatInterval = null
let heartbeatTimeout = null
let lastHeartbeatTime = Date.now()

const currentRoom = ref(null)
const rooms = ref([])
const roomSearchKeyword = ref('')
const loading = ref(true)
const messages = ref([])
const users = ref([])
const userCount = ref(0)
const messageInput = ref('')
const typingUser = ref('')
const chatError = ref('')
const createRoomError = ref('')
const joinError = ref('')
const voiceStatus = ref('未连接')
const isMicEnabled = ref(false)
const connectionStatusClass = ref('connecting')
const connectionStatusText = ref('连接中...')
const showUserPanel = ref(false)
// 统一提示条：success 用于复制成功等正向反馈，error 用于失败
const toast = ref({ text: '', type: 'error' })
let toastTimer = null

/** 展示提示条，3 秒后自动消失 */
function showToast(text, type = 'error') {
  if (!text) return
  clearTimeout(toastTimer)
  toast.value = { text: purify.sanitize(text), type }
  toastTimer = setTimeout(() => {
    toast.value = { text: '', type }
  }, 3000)
}

// TRTC 侧的重连/异常状态由 SDK 事件推上来，这里同步到面板上的语音状态文案
watch(trtcVoiceStatus, (v) => {
  if (rtcMode.value === RtcMode.TRTC) voiceStatus.value = v
})

// TRTC 模式：把 SDK 的说话状态同步到统一面板；本地开麦时把自己补进去
watch([trtcRemoteUsers, trtcSpeakingUsers], () => {
  if (rtcMode.value !== RtcMode.TRTC) return
  const list = [...(trtcSpeakingUsers.value || [])]
  if (isMicEnabled.value && currentUsername.value && !list.includes(currentUsername.value)) {
    list.push(currentUsername.value)
  }
  speakingUsers.value = list
})

watch(isMicEnabled, (on) => {
  // TRTC 模式下麦克风开关影响发言列表，SFU 由模块自己回调
  if (rtcMode.value !== RtcMode.TRTC) return
  const list = [...(trtcSpeakingUsers.value || [])]
  if (on && currentUsername.value && !list.includes(currentUsername.value)) {
    list.push(currentUsername.value)
  }
  speakingUsers.value = list
})

const showCreateRoomModal = ref(false)
const showJoinModal = ref(false)
const showLeaveModal = ref(false)
const showMemberCard = ref(false)
const showPasswordModal = ref(false)
const showQuickJoinPassword = ref(false)

// ---- 快速入房 ----
const quickJoinId = ref('')
const quickJoinPassword = ref('')
const quickJoinError = ref('')
/** 输入 ID 后命中的房间名，密码弹窗确认时直接用它 */
const quickJoinRoomName = ref('')
const quickJoinRoomLocked = ref(false)

/** 当前房间的对外 ID 与房主昵称 */
const currentRoomId = ref('')
const roomOwnerNickname = ref('')

const modalRoomName = ref('')
const modalPassword = ref('')
const joinPassword = ref('')
const joinRoomNameDisplay = ref('')
const joinRoomLocked = ref(false)
const roomLocked = ref(false)
const roomOwner = ref('')
const newRoomPassword = ref('')
const ownerActionError = ref('')
const selectedMember = ref(null)
const memberProfile = ref(null)
const memberProfileLoading = ref(false)

const isOwner = computed(() =>
  !!currentUsername.value && !!roomOwner.value && currentUsername.value === roomOwner.value
)

/** 成员头像样式：有头像文件走 /uploads/，否则走占位字 */
function getMemberAvatarStyle(member) {
  if (!member || !member.avatar) return {}
  return {
    backgroundImage: `url(/uploads/${encodeURIComponent(member.avatar)})`,
    backgroundSize: 'cover',
    backgroundPosition: 'center'
  }
}

const messagesRef = ref(null)
const peerConnectionsRef = ref(null)

const filteredRooms = computed(() => {
  if (!roomSearchKeyword.value) return rooms.value
  const kw = roomSearchKeyword.value.toLowerCase()
  return rooms.value.filter(r => r.name.toLowerCase().includes(kw))
})

function isPotentialXSS(input) {
  if (!input || input.trim() === '') return false
  const suspiciousPatterns = [
    /<script/i,
    /javascript:/i,
    /onerror=/i,
    /onload=/i,
    /eval\(/i,
    /document\./i,
    /window\./i,
    /alert\(/i,
    /prompt\(/i,
    /confirm\(/i,
    /<iframe/i,
    /<object/i,
    /<embed/i,
    /data:/i,
    /vbscript:/i
  ]
  const cleanInput = purify.sanitize(input)
  if (cleanInput !== input) {
    console.warn('检测到可疑内容，净化前后不一致:', { original: input, clean: cleanInput })
    return true
  }
  for (const pattern of suspiciousPatterns) {
    if (pattern.test(input)) {
      console.warn(`检测到可疑内容: ${input}`)
      return true
    }
  }
  return false
}

function handleXSSAttack(inputElement) {
  xssAttempts++
  const warning = SECURITY_WARNINGS[Math.floor(Math.random() * SECURITY_WARNINGS.length)]
  alert(warning)
  if (inputElement) inputElement.value = ''
  logAttackAttempt(inputElement ? inputElement.id : 'unknown', inputElement ? inputElement.value : '')
}

function logAttackAttempt(fieldName, maliciousInput) {
  const logData = {
    timestamp: new Date().toISOString(),
    field: fieldName,
    attempts: xssAttempts,
    input: maliciousInput
  }
  console.warn('XSS攻击尝试记录:', logData)
}

function getAccessToken() {
    return _getAccessToken()
}

function initWebSocket() {
  const token = getAccessToken()
  // cip：住处内网部署时网关只看到 10.x/192.168.x，必须把客户端公网出口 IP 带上去，
  // 后端才能把 IP 属地解析成省份（群聊同款做法）。不带则成员列表只会显示"局域网"。
  const publicIp = getCachedPublicIp()
  const wsUrl = buildWsUrl(`wss://${window.location.hostname}:8443/wss/lts-chat`, { token, cip: publicIp })

  connectionStatusClass.value = 'connecting'
  connectionStatusText.value = '连接中...'

  socket = new WebSocket(wsUrl)
  attachHeartbeat(socket)

  socket.onopen = () => {
    console.log('WebSocket连接已建立')
    reconnectAttempts = 0
    loading.value = true
    connectionStatusClass.value = 'connected'
    connectionStatusText.value = '已连接'
    // 重连成功后清掉上一次的断线提示，否则会一直挂在输入框下方
    chatError.value = ''
    requestRoomList()
  }

  socket.onmessage = (event) => {
    try {
      console.log('WebSocket raw data:', event.data)
      const message = JSON.parse(event.data)
      handleMessage(message)
    } catch (e) {
      console.error('解析消息失败:', e, '原始数据:', event.data)
      logAttackAttempt('websocket_message', event.data)
    }
  }

  socket.onerror = (error) => {
    console.error('WebSocket错误:', error)
    connectionStatusClass.value = 'disconnected'
    connectionStatusText.value = '连接错误'
    chatError.value = '连接服务器失败，正在重试...'
  }

  socket.onclose = (event) => {
    console.log(`WebSocket连接已关闭，代码: ${event.code}, 原因: ${event.reason}`)
    connectionStatusClass.value = 'disconnected'
    connectionStatusText.value = '已断开'

    if (reconnectAttempts < MAX_RECONNECT_ATTEMPTS) {
      const delay = RECONNECT_DELAY * Math.pow(2, reconnectAttempts)
      console.log(`将在 ${delay / 1000}秒后尝试第 ${reconnectAttempts + 1} 次重连...`)

      setTimeout(() => {
        reconnectAttempts++
        initWebSocket()
      }, delay)
    } else {
      console.log('已达到最大重连次数，停止尝试')
      chatError.value = '连接已断开，请刷新页面重试'
    }
  }
}

function requestRoomList() {
  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: "LIST_ROOMS" }))
  }
}

/** 刷新房间列表：连接断开时先重连，避免按钮点了没反应 */
function refreshRoomList() {
  if (loading.value) return
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    reconnectAttempts = 0
    initWebSocket()
    return
  }
  loading.value = true
  requestRoomList()
  // 兜底：服务端未响应时 3 秒后解除 loading，避免一直转圈
  setTimeout(() => { loading.value = false }, 3000)
}

/** 快速入房：先按 ID 找房间，有密码再弹密码框 */
function submitQuickJoin() {
  const id = quickJoinId.value.trim()
  quickJoinError.value = ''
  if (!id) {
    quickJoinError.value = '请输入房间 ID'
    return
  }
  const target = rooms.value.find(r => r.roomId === id)
  if (!target) {
    quickJoinError.value = '房间不存在或已结束'
    showErrorMessage('房间不存在或已结束')
    return
  }
  if (target.locked) {
    quickJoinRoomName.value = target.name
    quickJoinRoomLocked.value = true
    quickJoinPassword.value = ''
    quickJoinError.value = ''
    showQuickJoinPassword.value = true
    return
  }
  doQuickJoin(id, '')
}

function submitQuickJoinWithPassword() {
  if (!quickJoinRoomName.value) return
  doQuickJoin(quickJoinId.value.trim(), quickJoinPassword.value)
}

function doQuickJoin(roomId, password) {
  if (!socket || socket.readyState !== WebSocket.OPEN) {
    quickJoinError.value = '连接未就绪，请稍后再试'
    return
  }
  socket.send(JSON.stringify({ type: 'QUICK_JOIN', roomId, password }))
  showQuickJoinPassword.value = false
  quickJoinId.value = ''
}

function handleQuickJoinKeyPress(e) {
  if (e.key === 'Enter') submitQuickJoin()
}

function handleQuickJoinPasswordKeyPress(e) {
  if (e.key === 'Enter') submitQuickJoinWithPassword()
}

/** 复制房间 ID */
function copyRoomId() {
  if (!currentRoomId.value) return
  const text = currentRoomId.value
  try {
    if (navigator.clipboard && window.isSecureContext) {
      navigator.clipboard.writeText(text)
    } else {
      const ta = document.createElement('textarea')
      ta.value = text
      ta.style.position = 'fixed'
      ta.style.opacity = '0'
      document.body.appendChild(ta)
      ta.select()
      document.execCommand('copy')
      ta.remove()
    }
    showSuccessMessage('房间 ID 已复制')
  } catch (e) {
    showErrorMessage('复制失败，请手动选择')
  }
}

function openCreateRoomModal() {
  modalRoomName.value = ''
  modalPassword.value = ''
  createRoomError.value = ''
  showCreateRoomModal.value = true
}

function createRoom() {
  const roomName = modalRoomName.value.trim()

  if (isPotentialXSS(roomName) || isPotentialXSS(modalPassword.value)) {
    handleXSSAttack(document.getElementById('modalRoomName'))
    return
  }
  if (!roomName) {
    createRoomError.value = "请输入房间名称"
    return
  }

  if (socket && socket.readyState === WebSocket.OPEN) {
    const message = {
      type: "CREATE_ROOM",
      roomName: purify.sanitize(roomName),
      password: modalPassword.value
    }
    socket.send(JSON.stringify(message))
    createRoomError.value = ""
    closeAllModals()
  } else {
    createRoomError.value = "连接未就绪，请稍后再试"
  }
}

function openJoinModal(roomName) {
  const target = rooms.value.find(r => r.name === roomName)
  joinRoomData = { roomName: purify.sanitize(roomName) }
  joinRoomNameDisplay.value = purify.sanitize(roomName)
  joinRoomLocked.value = !!(target && target.locked)
  joinPassword.value = ''
  joinError.value = ''
  showJoinModal.value = true
}

function confirmJoinRoom() {
  if (socket && socket.readyState === WebSocket.OPEN) {
    const message = {
      type: "JOIN_ROOM",
      roomName: joinRoomData.roomName,
      password: joinPassword.value
    }
    socket.send(JSON.stringify(message))
    joinError.value = ""
    closeAllModals()
  } else {
    joinError.value = "连接未就绪，请稍后再试"
  }
}

function handleJoinKeyPress(e) {
  if (e.key === 'Enter') confirmJoinRoom()
}

function handleKeyPress(e) {
  if (e.key === 'Enter') sendMessage()
}

function sendMessage() {
  const message = messageInput.value.trim()

  if (isPotentialXSS(message)) {
    handleXSSAttack(document.querySelector('.vc-input-field'))
    return
  }

  if (message && socket && socket.readyState === WebSocket.OPEN) {
    const chatMessage = {
      type: "SEND_MESSAGE",
      content: purify.sanitize(message)
    }

    socket.send(JSON.stringify(chatMessage))
    messageInput.value = ""

    if (isTyping) {
      socket.send(JSON.stringify({ type: "TYPING", isTyping: false }))
      isTyping = false
      typingUser.value = ''
    }
  }
}

function handleTyping() {
  if (!isTyping) {
    isTyping = true
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: "TYPING", isTyping: true }))
    }
  }

  clearTimeout(typingTimeout)
  typingTimeout = setTimeout(() => {
    if (isTyping) {
      isTyping = false
      if (socket && socket.readyState === WebSocket.OPEN) {
        socket.send(JSON.stringify({ type: "TYPING", isTyping: false }))
      }
      typingUser.value = ''
    }
  }, 2000)
}

function sendOwnerAction(action, extra = {}) {
  if (!socket || socket.readyState !== WebSocket.OPEN) return false
  socket.send(JSON.stringify({ type: 'OWNER_ACTION', action, ...extra }))
  return true
}

function openChangePasswordModal() {
  newRoomPassword.value = ''
  ownerActionError.value = ''
  showPasswordModal.value = true
}

function submitChangePassword() {
  if (isPotentialXSS(newRoomPassword.value)) {
    handleXSSAttack(document.querySelector('.vc-input-field'))
    return
  }
  if (sendOwnerAction('change_password', { password: newRoomPassword.value })) {
    ownerActionError.value = ''
    showPasswordModal.value = false
  } else {
    ownerActionError.value = '连接未就绪，请稍后再试'
  }
}

function dissolveRoom() {
  if (!window.confirm('确定解散房间吗？所有成员都会被移出，此操作不可撤销。')) return
  sendOwnerAction('dissolve')
}

function openMemberCard(member) {
  selectedMember.value = member
  memberProfile.value = null
  memberProfileLoading.value = true
  showMemberCard.value = true
  loadMemberProfile(member.username)
}

async function loadMemberProfile(username) {
  try {
    const { getProfileByUsername } = await import('@/api/user/media/LiveStream.js')
    const res = await getProfileByUsername(username)
    const payload = res && res.data !== undefined ? res.data : res
    memberProfile.value = payload && (payload.code === 0 || payload.success !== false)
      ? (payload.data || payload)
      : null
  } catch (e) {
    console.warn('[voice] 加载成员资料失败', e)
    memberProfile.value = null
  } finally {
    memberProfileLoading.value = false
  }
}

function confirmKickMember(memberArg) {
  const member = memberArg || selectedMember.value
  if (!member) return
  if (!window.confirm(`确定将 ${member.nickname || member.username} 移出房间吗？`)) return
  if (sendOwnerAction('kick', { targetUsername: member.username })) {
    showMemberCard.value = false
  }
}

/** 转让房主：转让后自己变普通成员，需二次确认防止误触 */
function confirmTransferOwner(memberArg) {
  const member = memberArg || selectedMember.value
  if (!member) return
  if (!window.confirm(`确定把房主转让给 ${member.nickname || member.username} 吗？转让后你将成为普通成员。`)) return
  if (sendOwnerAction('transfer', { targetUsername: member.username })) {
    showMemberCard.value = false
  }
}

function formatJoinDate(raw) {
  if (!raw) return '未知'
  const d = new Date(raw)
  return isNaN(d.getTime()) ? String(raw) : d.toLocaleDateString()
}

function openLeaveModal() {
  showLeaveModal.value = true
}

function confirmLeaveRoom() {
  if (rtcMode.value === RtcMode.TRTC) {
    if (trtcRtc) trtcRtc.leave().catch((e) => console.warn('[voice] 退出 TRTC 房间失败', e))
  } else if (sfuVoice && sfuVoice.active) {
    sfuVoice.leave().catch(() => {})
    sfuVoice = null
    sfuLoading = null
  }

  if (isMicEnabled.value && (!sfuVoice || !sfuVoice.active)) {
    disableMicrophone()
  }
  isMicEnabled.value = false
  isAudioEnabled.value = false
  voiceStatus.value = '未连接'

  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({ type: "LEAVE_ROOM" }))
  }
  resetRoomState()
}

function handleMessage(message) {
  console.log("Received message:", message)

  if (!message || typeof message !== 'object' || !message.type) {
    console.error('无效的消息格式:', message)
    return
  }

  // SFU 响应先给 sfu 模块匹配 requestId，消费掉就不再走业务 switch
  if (message.type === 'sfu_response' && sfuVoice && sfuVoice.handleMessage(message)) {
    return
  }

  // trtc / native(SFU) 都不再处理旧 mesh 信令
  if (VOICE_SIGNAL_TYPES.has(message.type)) {
    return
  }

  switch (message.type) {
    case "ROOM_LIST":
      if (!currentRoom.value && Array.isArray(message.rooms)) {
        loading.value = false
        rooms.value = message.rooms
      }
      break
    case "JOIN_SUCCESS":
      handleJoinSuccess(message)
      break
    case "USER_JOIN":
      handleUserJoin(message)
      break
    case "USER_LEAVE":
      handleUserLeave(message)
      break
    case "USERNAME_CHANGE":
      // 实名化后服务端不再发此消息；保留空分支避免老服务端推送时报错
      break
    case "MEMBERS_UPDATE":
      if (Array.isArray(message.users)) {
        users.value = message.users
        userCount.value = message.users.length
        if (typeof message.owner === 'string') {
          roomOwner.value = message.owner
          roomOwnerNickname.value = ownerNicknameFrom(message.users, message.owner)
        }
        if (typeof message.locked === 'boolean') roomLocked.value = message.locked
        if (message.notice) {
          displayMessage({ username: '系统', content: message.notice, timestamp: Date.now() })
        }
      }
      break
    case "ROOM_PASSWORD_CHANGED":
      roomLocked.value = !!message.locked
      // 这是操作成功反馈，走绿色提示，不能用错误样式
      showSuccessMessage(message.locked ? '房间密码已更新' : '房间密码已取消')
      break
    case "KICKED_FROM_ROOM":
      handleKickedFromRoom(message)
      break
    case "ROOM_DISSOLVED":
      handleRoomDissolved(message)
      break
    case "SEND_MESSAGE":
      displayMessage(message)
      break
    case "TYPING":
      handleTypingIndicator(message)
      break
    case "ERROR":
      if (message.message) {
        showErrorMessage(purify.sanitize(message.message))
      }
      break
    case "VOICE_READY":
      if (message.username !== currentUsername.value && (isMicEnabled.value || isAudioEnabled.value)) {
        if (message.ready) {
          initiateVoiceConnection(purify.sanitize(message.username))
        } else {
          closePeerConnection(purify.sanitize(message.username))
        }
      }
      break
    case "VOICE_OFFER":
      if (message.username !== currentUsername.value && (isMicEnabled.value || isAudioEnabled.value)) {
        handleVoiceOffer(message.offer, purify.sanitize(message.username))
      }
      break
    case "VOICE_ANSWER":
      if (message.username !== currentUsername.value && (isMicEnabled.value || isAudioEnabled.value)) {
        handleVoiceAnswer(message.answer, purify.sanitize(message.username))
      }
      break
    case "VOICE_ICE_CANDIDATE":
      if (message.username !== currentUsername.value && (isMicEnabled.value || isAudioEnabled.value)) {
        handleNewIceCandidate(message.candidate, purify.sanitize(message.username))
      }
      break
    default:
      console.warn('未知的消息类型:', message.type)
  }
}

/** 发言者展示名：优先成员昵称，查不到用账号号 */
function speakingDisplayName(username) {
  const member = users.value.find(u => u && u.username === username)
  return (member && member.nickname) || username
}

/** 发言者头像占位首字 */
function speakingAvatarLetter(username) {
  const name = speakingDisplayName(username)
  return Array.from(name || '?')[0].toUpperCase()
}

/** 从成员列表里取房主昵称 */
function ownerNicknameFrom(members, ownerUsername) {
  if (!Array.isArray(members) || !ownerUsername) return ''
  const found = members.find(m => m && m.username === ownerUsername)
  return found && found.nickname ? found.nickname : ownerUsername
}

function handleJoinSuccess(message) {
  if (!message.roomName || !message.username || !Array.isArray(message.users)) {
    console.error('无效的加入成功消息:', message)
    return
  }

  currentRoom.value = purify.sanitize(message.roomName)
  currentUsername.value = purify.sanitize(message.username)
  userCount.value = message.users.length
  users.value = message.users
  roomOwner.value = typeof message.owner === 'string' ? message.owner : message.username
  roomLocked.value = !!message.locked
  currentRoomId.value = message.roomId || ''
  roomOwnerNickname.value = ownerNicknameFrom(message.users, roomOwner.value)
  messages.value = []
  showUserPanel.value = false

  const welcomeMessage = {
    username: '系统',
    content: `欢迎加入房间 ${currentRoom.value}!`,
    timestamp: Date.now()
  }
  displayMessage(welcomeMessage)

  initVoiceConnection()
}

function handleUserJoin(message) {
  if (!message.username || !Array.isArray(message.users)) {
    console.error('无效的用户加入消息:', message)
    return
  }

  users.value = message.users
  userCount.value = message.users.length

  // native(SFU) 靠 get_producers 轮询发现新流，不需要 VOICE_READY 通知对端建连

  const joinMessage = {
    username: '系统',
    content: `${purify.sanitize(message.username)} 加入了房间`,
    timestamp: Date.now()
  }
  displayMessage(joinMessage)
}

function handleUserLeave(message) {
  if (!message.username || !Array.isArray(message.users)) {
    console.error('无效的用户离开消息:', message)
    return
  }

  users.value = message.users
  userCount.value = message.users.length
  if (typeof message.owner === 'string') {
    roomOwner.value = message.owner
    roomOwnerNickname.value = ownerNicknameFrom(message.users, message.owner)
  }

  const leaveMessage = {
    username: '系统',
    content: `${purify.sanitize(message.username)} 离开了房间`,
    timestamp: Date.now()
  }
  displayMessage(leaveMessage)

  if (message.username === currentUsername.value) {
    currentRoom.value = null
    currentUsername.value = null
  }
}

function resetRoomState() {
  if (rtcMode.value === RtcMode.TRTC) {
    if (trtcRtc) trtcRtc.leave().catch(() => {})
  } else if (sfuVoice && sfuVoice.active) {
    sfuVoice.leave().catch(() => {})
    sfuVoice = null
    sfuLoading = null
  }
  isMicEnabled.value = false
  isAudioEnabled.value = false
  voiceStatus.value = '未连接'
  speakingUsers.value = []
  currentRoom.value = null
  currentUsername.value = null
  currentRoomId.value = ''
  roomOwner.value = ''
  roomOwnerNickname.value = ''
  roomLocked.value = false
  users.value = []
  userCount.value = 0
  messages.value = []
  showUserPanel.value = false
  showMemberCard.value = false
  showPasswordModal.value = false
  showQuickJoinPassword.value = false
  selectedMember.value = null
  memberProfile.value = null
  closeAllModals()
  requestRoomList()
}

function handleKickedFromRoom(message) {
  if (message.roomName && message.roomName !== currentRoom.value) return
  if (isMicEnabled.value) {
    disableMicrophone()
    isMicEnabled.value = false
  }
  isAudioEnabled.value = false
  if (rtcMode.value === RtcMode.TRTC && trtcRtc) {
    trtcRtc.setReceive(false).catch(() => {})
  }
  showErrorMessage(message.reason || '你已被移出房间')
  resetRoomState()
}

function handleRoomDissolved(message) {
  if (message.roomName && message.roomName !== currentRoom.value) return
  if (isMicEnabled.value) {
    disableMicrophone()
    isMicEnabled.value = false
  }
  isAudioEnabled.value = false
  if (rtcMode.value === RtcMode.TRTC && trtcRtc) {
    trtcRtc.setReceive(false).catch(() => {})
  }
  showErrorMessage(message.reason || '房间已被房主解散')
  resetRoomState()
}

function handleTypingIndicator(message) {
  if (!message.username || typeof message.isTyping !== 'boolean') {
    console.error('无效的输入指示消息:', message)
    return
  }

  if (message.isTyping && message.username !== currentUsername.value) {
    typingUser.value = purify.sanitize(message.username)
  } else {
    typingUser.value = ''
  }
}

function displayMessage(message) {
  if (!message.username || !message.content || !message.timestamp) {
    console.error('无效的消息格式:', message)
    return
  }

  const date = new Date(message.timestamp)
  const timeString = date.toLocaleTimeString()

  messages.value.push({
    username: message.username,
    nickname: message.nickname || '',
    avatar: message.avatar || '',
    ipRegion: message.ipRegion || '',
    content: message.content,
    time: timeString,
    isSystem: message.username === '系统'
  })

  nextTick(() => {
    if (messagesRef.value) {
      messagesRef.value.scrollTop = messagesRef.value.scrollHeight
    }
  })
}

/**
 * 错误提示：只走顶部提示条，不再写入 chatError。
 * 旧实现把一次性错误塞进输入框下方的常驻区域，导致提示永远挂在下面去不掉。
 */
function showErrorMessage(message) {
  if (!message) return
  showToast(message, 'error')
}

/** 正向反馈（复制成功等）走绿色提示条 */
function showSuccessMessage(message) {
  if (!message) return
  showToast(message, 'success')
}

function closeAllModals() {
  showCreateRoomModal.value = false
  showJoinModal.value = false
  showLeaveModal.value = false
  showMemberCard.value = false
  showPasswordModal.value = false
  showQuickJoinPassword.value = false
}

async function initVoiceConnection() {
  voiceStatus.value = '准备连接...'
  voiceSocket = socket

  // 先解析模式：只有 trtc 模式才让 TRTC 接管媒体面，其余场景仍走 native 逻辑
  let config
  try {
    config = await loadRtcConfig({ scene: RtcScene.VOICE_ROOM, roomKey: currentRoom.value })
  } catch (e) {
    console.error('[voice] 解析 RTC 模式失败，按 native 处理', e)
    config = { mode: RtcMode.NATIVE }
  }

  rtcMode.value = config.mode === RtcMode.TRTC ? RtcMode.TRTC : RtcMode.NATIVE

  try {
    if (rtcMode.value === RtcMode.TRTC) {
      const rtc = await ensureTrtcModule()
      await rtc.join({ roomKey: currentRoom.value, preset: config })
      // TRTC 进房即自动接收音频，UI 状态必须跟上
      isAudioEnabled.value = true
      voiceStatus.value = '已加入语音'
    } else {
      // native 模式：走 mediasoup SFU，不再建 per-peer P2P mesh
      const sfu = await ensureSfuModule()
      if (!socket || socket.readyState !== WebSocket.OPEN) {
        throw new Error('信令连接未就绪')
      }
      await sfu.join({
        socket,
        roomId: currentRoom.value,
        user: currentUsername.value,
        hooks: {
          onStateChange: (state) => {
            if (state === 'connected') voiceStatus.value = '语音已连接（SFU）'
          },
          onError: (err) => {
            console.error('[voice-sfu] 异常', err)
            voiceStatus.value = '语音异常: ' + (err?.message || err)
          },
          onSpeakersChange: (list) => {
            speakingUsers.value = list
          },
          onTransportFailed: (state) => {
            handleVoiceTransportFailure(state)
          },
        },
      })
      isAudioEnabled.value = true
      voiceStatus.value = '已加入语音'
    }
  } catch (e) {
    console.error('[voice] 加入语音失败', e)
    voiceStatus.value = '语音加入失败：' + (e?.message || '未知错误')
  }
}

/**
 * 语音媒体面自愈：SFU 重启/摘除时信令连接不断，音频会静默消失，
 * 这里重建整个语音会话（不重建聊天 WebSocket）。
 */
function handleVoiceTransportFailure(state) {
  if (voiceSfuRecovering || !currentRoom.value) return
  voiceSfuRecovering = true
  console.warn(`[voice-sfu] 媒体 transport 异常(${state})，重建语音连接`)
  voiceStatus.value = '语音重连中...'
  const sfu = sfuVoice
  setTimeout(async () => {
    try {
      if (sfu) await sfu.leave()
      isMicEnabled.value = false
      isAudioEnabled.value = false
      if (currentRoom.value && socket && socket.readyState === WebSocket.OPEN) {
        await initVoiceConnection()
      }
    } catch (e) {
      console.error('[voice-sfu] 重连失败', e)
      voiceStatus.value = '语音重连失败：' + (e?.message || e)
    } finally {
      voiceSfuRecovering = false
    }
  }, 1500)
}

function toggleMicrophone() {
  // trtc 模式：媒体面交给 SDK 处理（setMic）
  if (rtcMode.value === RtcMode.TRTC) {
    const next = !isMicEnabled.value
    ;(async () => {
      try {
        const rtc = await ensureTrtcModule()
        await rtc.setMic(next)
        isMicEnabled.value = next
      } catch (err) {
        console.error('麦克风切换失败:', err)
        voiceStatus.value = '麦克风操作失败: ' + (err?.message || '未知错误')
      }
    })()
    return
  }

  // native 模式：SFU 推流，不再发 VOICE_READY / 建 mesh
  if (sfuVoice && sfuVoice.active) {
    const next = !isMicEnabled.value
    ;(async () => {
      try {
        if (next) {
          await sfuVoice.enableMic()
        } else {
          await sfuVoice.disableMic()
        }
        isMicEnabled.value = next
        voiceStatus.value = next ? '麦克风已开启（SFU）' : '麦克风已关闭'
      } catch (err) {
        console.error('麦克风切换失败:', err)
        voiceStatus.value = '麦克风操作失败: ' + (err?.message || err)
      }
    })()
    return
  }

  if (!isMicEnabled.value) {
    enableMicrophone().then(() => {
      isMicEnabled.value = true
      voiceStatus.value = '麦克风已开启'
    }).catch(err => {
      console.error('麦克风开启失败:', err)
      voiceStatus.value = '麦克风开启失败: ' + err.message
    })
  } else {
    disableMicrophone()
    isMicEnabled.value = false
    voiceStatus.value = '麦克风已关闭'
  }
}

async function enableMicrophone() {
  try {
    localStream = await navigator.mediaDevices.getUserMedia({ audio: true })
    voiceStatus.value = '麦克风已准备就绪'

    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({
        type: "VOICE_READY",
        ready: true
      }))
    }

    // 如果已有建立的语音连接，把麦克风音轨补进去并重新协商，
    // 否则"先开接收、后开麦"时对端听不到自己
    const existingPeers = Object.keys(peerConnections)
    for (const userId of existingPeers) {
      const pc = peerConnections[userId]
      if (!pc) continue

      localStream.getTracks().forEach(track => {
        const alreadyAdded = pc.getSenders().some(s => s.track && s.track.id === track.id)
        if (!alreadyAdded) {
          pc.addTrack(track, localStream)
        }
      })

      try {
        const offer = await pc.createOffer()
        await pc.setLocalDescription(offer)
        if (socket && socket.readyState === WebSocket.OPEN) {
          socket.send(JSON.stringify({
            type: "VOICE_OFFER",
            targetUserId: userId,
            offer: offer
          }))
        }
      } catch (err) {
        console.error('开启麦克风后重新协商失败:', err)
      }
    }

    startHeartbeat()
  } catch (err) {
    voiceStatus.value = '无法访问麦克风: ' + err.message
    throw err
  }
}

function disableMicrophone() {
  if (localStream) {
    localStream.getTracks().forEach(track => track.stop())
    localStream = null
  }

  Object.keys(peerConnections).forEach(userId => {
    closePeerConnection(userId)
  })

  if (socket && socket.readyState === WebSocket.OPEN) {
    socket.send(JSON.stringify({
      type: "VOICE_READY",
      ready: false
    }))
  }

  stopHeartbeat()
  pendingIceCandidates = {}
}

function toggleAudio() {
  isAudioEnabled.value = !isAudioEnabled.value

  // trtc 模式：只拦播放，不重新进房
  if (rtcMode.value === RtcMode.TRTC) {
    voiceStatus.value = isAudioEnabled.value ? '已开启接收语音' : '已关闭接收语音'
    // 模块尚未加载时（还没进房）只需记住开关状态，进房后会自动接收
    if (trtcRtc) {
      trtcRtc.setReceive(isAudioEnabled.value).catch((err) => {
        console.error('切换接收语音失败:', err)
        voiceStatus.value = '切换接收语音失败: ' + (err?.message || '未知错误')
      })
    }
    return
  }

  // native SFU：只静音已挂载的远端 audio 元素，不重新协商
  if (sfuVoice && sfuVoice.active) {
    sfuVoice.setReceiveEnabled(isAudioEnabled.value)
    voiceStatus.value = isAudioEnabled.value ? '已开启接收语音（SFU）' : '已关闭接收语音'
    return
  }

  if (isAudioEnabled.value) {
    voiceStatus.value = '已开启接收语音'

    Object.values(peerConnections).forEach(pc => {
      const audioElem = document.getElementById(`audio-${pc.remoteUserId}`)
      if (audioElem) audioElem.muted = false
    })

    users.value.forEach(user => {
      if (user === currentUsername.value) return
      if (!peerConnections[user]) initiateVoiceConnection(user)
    })
  } else {
    voiceStatus.value = '已关闭接收语音'
    Object.values(peerConnections).forEach(pc => {
      const audioElem = document.getElementById(`audio-${pc.remoteUserId}`)
      if (audioElem) audioElem.muted = true
    })
  }
}

function startHeartbeat() {
  stopHeartbeat()
  heartbeatInterval = setInterval(() => {
    if (socket && socket.readyState === WebSocket.OPEN) {
      socket.send(JSON.stringify({ type: "KEEPALIVE" }))
      lastHeartbeatTime = Date.now()

      clearTimeout(heartbeatTimeout)
      heartbeatTimeout = setTimeout(() => {
        if (Date.now() - lastHeartbeatTime > HEARTBEAT_TIMEOUT) {
          console.log('心跳超时，正在重连语音...')
          socket.close()
        }
      }, HEARTBEAT_TIMEOUT)
    }
  }, HEARTBEAT_INTERVAL)
}

function stopHeartbeat() {
  clearInterval(heartbeatInterval)
  clearTimeout(heartbeatTimeout)
  heartbeatInterval = null
  heartbeatTimeout = null
}

/**
 * 旧 mesh 面板渲染，已由「正在发言」响应式列表取代。
 * 保留空实现是因为 mesh 回调里仍有调用点；native 已走 SFU，这里不会再被触发。
 */
function updatePeerConnectionsDisplay() {
  // no-op
}

async function createPeerConnection(remoteUserId) {
  // 已存在时复用，支持 renegotiation（如开启麦克风后重新协商音频）
  if (peerConnections[remoteUserId]) return peerConnections[remoteUserId]

  const configuration = {
    iceServers: ICE_SERVERS,
    iceTransportPolicy: 'all',
    iceCandidatePoolSize: 0,
    bundlePolicy: 'max-bundle',
    rtcpMuxPolicy: 'require'
  }

  const pc = new RTCPeerConnection(configuration)
  peerConnections[remoteUserId] = pc
  pc.remoteUserId = remoteUserId
  iceRestartAttempts[remoteUserId] = 0

  if (localStream) {
    localStream.getTracks().forEach(track => {
      pc.addTrack(track, localStream)
    })
  } else {
    // 未开启麦克风时，仍协商一条仅接收方向的音频轨，
    // 否则本端发起的 offer 不含 audio m-line，对端即使开麦也无法把声音传过来
    pc.addTransceiver('audio', { direction: 'recvonly' })
  }

  dataChannel = pc.createDataChannel('chat', {
    negotiated: true,
    id: 0,
    ordered: true
  })

  pc.onicecandidate = event => {
    if (event.candidate && socket && socket.readyState === WebSocket.OPEN) {
      const now = Date.now()
      const lastTime = lastIceCandidateTimers[remoteUserId] || 0
      if (now - lastTime > ICE_CANDIDATE_INTERVAL) {
        lastIceCandidateTimers[remoteUserId] = now
        socket.send(JSON.stringify({
          type: "VOICE_ICE_CANDIDATE",
          targetUserId: remoteUserId,
          candidate: event.candidate.toJSON()
        }))
      }
    }
  }

  pc.oniceconnectionstatechange = () => {
    if (pc.iceConnectionState === 'failed') {
      if (iceRestartAttempts[remoteUserId] < MAX_ICE_RESTART_ATTEMPTS) {
        iceRestartAttempts[remoteUserId]++
        pc.restartIce()
      } else {
        closePeerConnection(remoteUserId)
      }
    }
  }

  pc.onconnectionstatechange = () => {
    updatePeerConnectionsDisplay()
    if (pc.connectionState === 'connected') {
      iceRestartAttempts[remoteUserId] = 0
    } else if (pc.connectionState === 'failed') {
      if (iceRestartAttempts[remoteUserId] < MAX_ICE_RESTART_ATTEMPTS) {
        iceRestartAttempts[remoteUserId]++
        pc.restartIce()
      } else {
        closePeerConnection(remoteUserId)
      }
    }
  }

  pc.onicegatheringstatechange = () => {
    if (pc.iceGatheringState === 'complete') {
      delete lastIceCandidateTimers[remoteUserId]
    }
  }

  pc.ontrack = event => {
    let audioElem = document.getElementById(`audio-${remoteUserId}`)
    if (!audioElem) {
      audioElem = document.createElement('audio')
      audioElem.id = `audio-${remoteUserId}`
      audioElem.autoplay = true
      audioElem.controls = false
      audioElem.style.display = 'none'
      document.body.appendChild(audioElem)
    }

    audioElem.srcObject = event.streams[0]
    // 用 muted 跟随接收开关：即使当前关闭接收也保留元素，
    // 之后开启接收时 toggleAudio 能直接取消静音
    audioElem.muted = !isAudioEnabled.value
    if (isAudioEnabled.value) {
      voiceStatus.value = `接收到 ${remoteUserId} 的语音`
    }
  }

  return pc
}

async function closePeerConnection(userId) {
  const pc = peerConnections[userId]
  if (!pc) return

  pc.close()
  delete peerConnections[userId]

  const audioElem = document.getElementById(`audio-${userId}`)
  if (audioElem) {
    audioElem.remove()
  }

  updatePeerConnectionsDisplay()
}

async function handleVoiceOffer(offer, fromUserId) {
  const pc = await createPeerConnection(fromUserId)

  await pc.setRemoteDescription(new RTCSessionDescription(offer))

  processPendingIceCandidates(fromUserId)

  const answer = await pc.createAnswer()
  await pc.setLocalDescription(answer)

  socket.send(JSON.stringify({
    type: "VOICE_ANSWER",
    targetUserId: fromUserId,
    answer: answer
  }))
}

async function handleVoiceAnswer(answer, fromUserId) {
  const pc = peerConnections[fromUserId]
  if (!pc) return

  await pc.setRemoteDescription(new RTCSessionDescription(answer))

  processPendingIceCandidates(fromUserId)
}

async function handleNewIceCandidate(candidate, fromUserId) {
  const pc = peerConnections[fromUserId]
  if (!pc) return

  if (!pc.remoteDescription && !pc.currentRemoteDescription) {
    if (!pendingIceCandidates[fromUserId]) pendingIceCandidates[fromUserId] = []
    if (pendingIceCandidates[fromUserId].length < 20) {
      pendingIceCandidates[fromUserId].push(candidate)
    }
    return
  }

  processPendingIceCandidates(fromUserId)

  try {
    await pc.addIceCandidate(new RTCIceCandidate(candidate))
  } catch (err) {
    console.error('添加ICE候选失败:', err)
  }
}

function processPendingIceCandidates(userId) {
  const candidates = pendingIceCandidates[userId]
  if (!candidates || candidates.length === 0) return

  const pc = peerConnections[userId]
  if (!pc) {
    delete pendingIceCandidates[userId]
    return
  }

  const pending = candidates.splice(0)
  pending.forEach(c => {
    pc.addIceCandidate(new RTCIceCandidate(c)).catch(() => {})
  })
}

async function initiateVoiceConnection(remoteUserId) {
  if ((!isMicEnabled.value && !isAudioEnabled.value) || peerConnections[remoteUserId]) return

  const pc = await createPeerConnection(remoteUserId)

  try {
    const offer = await pc.createOffer()
    await pc.setLocalDescription(offer)

    socket.send(JSON.stringify({
      type: "VOICE_OFFER",
      targetUserId: remoteUserId,
      offer: offer
    }))
  } catch (err) {
    console.error('创建语音提议失败:', err)
    closePeerConnection(remoteUserId)
  }
}

/**
 * 关标签页 / 关窗口兜底
 *
 * 这两种情况下 onUnmounted 常常来不及执行，TRTC 侧会退化成"异常掉线"：
 * 服务端要等 90 秒才清理该用户，而这 90 秒照样计入在房时长（照样计费）。
 * 这里做尽力而为的主动退房。
 *
 * 刻意不设置 event.returnValue —— 否则浏览器会弹"确认离开此网站"对话框。
 */
let pageUnloadHandled = false
function handlePageUnload() {
  if (pageUnloadHandled) return
  pageUnloadHandled = true
  if (trtcRtc?.inRoom?.value) {
    trtcRtc.leaveOnUnload()
  } else if (sfuVoice && sfuVoice.active) {
    sfuVoice.leave().catch(() => {})
  }
}

onMounted(() => {
  initWebSocket()
  // pagehide 在移动端与 bfcache 场景比 beforeunload 可靠，两个都挂，靠 pageUnloadHandled 去重
  window.addEventListener('beforeunload', handlePageUnload)
  window.addEventListener('pagehide', handlePageUnload)
})

onUnmounted(() => {
  window.removeEventListener('beforeunload', handlePageUnload)
  window.removeEventListener('pagehide', handlePageUnload)
  stopHeartbeat()

  // 组件卸载必须销毁媒体实例，否则麦克风指示灯会一直亮
  if (rtcMode.value === RtcMode.TRTC) {
    if (trtcRtc) trtcRtc.leave().catch((e) => console.warn('[voice] 卸载时退出 TRTC 失败', e))
  } else if (sfuVoice && sfuVoice.active) {
    sfuVoice.leave().catch(() => {})
  } else if (isMicEnabled.value) {
    disableMicrophone()
  }

  Object.keys(peerConnections).forEach(userId => {
    closePeerConnection(userId)
  })

  if (socket) {
    socket.close()
  }
})
</script>

<style scoped>
.vc-layout {
  display: flex;
  height: 100%;
  width: 100%;
  background: #f8fafc;
  overflow: hidden;
}

.vc-sidebar {
  width: 300px;
  min-width: 280px;
  max-height: 100%;
  background: #fff;
  display: flex;
  flex-direction: column;
  border-right: 1px solid #eef2f7;
  position: relative;
  z-index: 2;
  flex-shrink: 0;
}

.vc-sidebar-top {
  flex-shrink: 0;
}

.vc-sidebar-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  border-bottom: 1px solid #f0f2f5;
}

.vc-sidebar-header h2 {
  font-size: 1.25rem;
  font-weight: 700;
  color: #1a1a1a;
  margin: 0;
}

.vc-search-box {
  padding: 10px 16px;
  position: relative;
  border-bottom: 1px solid #f0f2f5;
}

.vc-search-icon {
  position: absolute;
  left: 28px;
  top: 50%;
  transform: translateY(-50%);
  color: #9aa0a6;
  font-size: 0.85rem;
  pointer-events: none;
}

.vc-search-box input {
  width: 100%;
  padding: 10px 14px 10px 36px;
  border: none;
  border-radius: 8px;
  background: #f0f2f5;
  outline: none;
  font-size: 0.9rem;
  color: #1a1a1a;
  transition: all 0.2s;
}

.vc-search-box input::placeholder {
  color: #9aa0a6;
}

.vc-search-box input:focus {
  background: #e8eaed;
}

.vc-connection-status {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 20px;
  font-size: 0.78rem;
  color: #5f6368;
  border-bottom: 1px solid #f0f2f5;
}

.vc-status-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  display: inline-block;
  flex-shrink: 0;
}

.vc-status-dot.connected {
  background: #34a853;
  box-shadow: 0 0 6px rgba(52, 168, 83, 0.4);
}

.vc-status-dot.connecting {
  background: #fbbc04;
  box-shadow: 0 0 6px rgba(251, 188, 4, 0.4);
  animation: vcPulse 1.5s infinite;
}

.vc-status-dot.disconnected {
  background: #ea4335;
  animation: vcPulse 1.5s infinite;
}

@keyframes vcPulse {
  0% { opacity: 0.5; }
  50% { opacity: 1; }
  100% { opacity: 0.5; }
}

.vc-room-list {
  flex: 1;
  overflow-y: auto;
  scrollbar-width: thin;
  scrollbar-color: #c4c4c4 transparent;
}

.vc-room-list::-webkit-scrollbar {
  width: 5px;
}

.vc-room-list::-webkit-scrollbar-thumb {
  background: #c4c4c4;
  border-radius: 10px;
}

.vc-room-item {
  display: flex;
  align-items: center;
  padding: 12px 16px;
  cursor: pointer;
  transition: all 0.15s;
  gap: 12px;
  position: relative;
}

.vc-room-item:hover {
  background: #f5f6f8;
}

.vc-room-item.active {
  background: #e8f0fe;
}

.vc-room-avatar {
  width: 48px;
  height: 48px;
  border-radius: 12px;
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  font-size: 1.1rem;
  flex-shrink: 0;
  box-shadow: 0 2px 8px rgba(26, 115, 232, 0.15);
}

.vc-room-body {
  flex: 1;
  min-width: 0;
  overflow: hidden;
}

.vc-room-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vc-room-name {
  font-weight: 600;
  font-size: 0.95rem;
  color: #1a1a1a;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vc-room-meta {
  font-size: 0.78rem;
  color: #9aa0a6;
  margin-top: 2px;
  display: flex;
  gap: 12px;
}

.vc-room-meta span {
  display: flex;
  align-items: center;
  gap: 4px;
}

.vc-empty-list {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px 20px;
  color: #9aa0a6;
}

.vc-empty-list i {
  font-size: 2.5rem;
  margin-bottom: 12px;
  opacity: 0.5;
}

.vc-empty-list p {
  font-size: 0.9rem;
  margin: 0;
}

.vc-sidebar-footer {
  padding: 12px 16px;
  border-top: 1px solid #f0f2f5;
  flex-shrink: 0;
}

.vc-create-btn {
  width: 100%;
  padding: 10px 16px;
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  border: none;
  border-radius: 10px;
  cursor: pointer;
  font-size: 0.9rem;
  font-weight: 600;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  transition: all 0.2s;
  box-shadow: 0 2px 8px rgba(26, 115, 232, 0.25);
}

.vc-create-btn:hover {
  transform: translateY(-1px);
  box-shadow: 0 4px 14px rgba(26, 115, 232, 0.35);
}

.vc-chat-area {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  background: #fff;
  overflow: hidden;
}

.vc-chat-empty {
  flex: 1;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: #fff;
}

.vc-empty-icon {
  width: 80px;
  height: 80px;
  border-radius: 50%;
  background: linear-gradient(135deg, #e8f0fe, #d2e3fc);
  display: flex;
  align-items: center;
  justify-content: center;
  margin-bottom: 20px;
}

.vc-empty-icon i {
  font-size: 2.5rem;
  color: #1a73e8;
}

.vc-chat-empty h3 {
  font-size: 1.2rem;
  font-weight: 600;
  color: #1a1a1a;
  margin: 0 0 8px;
}

.vc-chat-empty p {
  font-size: 0.9rem;
  color: #5f6368;
  margin: 0 0 24px;
}

.vc-features {
  display: flex;
  gap: 16px;
  margin-top: 8px;
}

.vc-feature {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  padding: 16px 24px;
  background: #f8f9fb;
  border-radius: 12px;
  border: 1px solid #e8eaed;
  transition: all 0.2s;
}

.vc-feature:hover {
  background: #e8f0fe;
  border-color: #d2e3fc;
}

.vc-feature i {
  font-size: 1.5rem;
  color: #1a73e8;
}

.vc-feature span {
  font-size: 0.82rem;
  color: #5f6368;
  font-weight: 500;
}

.vc-chat-window {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  background: #fff;
  overflow: hidden;
  position: relative;
}

.vc-chat-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 20px;
  border-bottom: 1px solid #f0f2f5;
  background: #fff;
  flex-shrink: 0;
}

.vc-chat-header-left {
  display: flex;
  align-items: center;
  gap: 12px;
}

.vc-avatar-sm {
  width: 40px;
  height: 40px;
  font-size: 0.95rem;
  border-radius: 10px;
}

.vc-chat-header-info {
  display: flex;
  flex-direction: column;
}

.vc-chat-header-name {
  font-weight: 600;
  font-size: 1rem;
  color: #1a1a1a;
}

.vc-chat-header-status {
  font-size: 0.78rem;
  color: #5f6368;
  display: flex;
  align-items: center;
  gap: 5px;
  flex-wrap: wrap;
}

.vc-voice-indicator {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-left: 4px;
}

.vc-voice-tag {
  font-size: 0.7rem;
  padding: 1px 7px;
  border-radius: 4px;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 3px;
}

.vc-voice-tag.mic-on {
  background: #e8f0fe;
  color: #1a73e8;
}

.vc-voice-tag.audio-on {
  background: #e6f4ea;
  color: #137333;
}

.vc-chat-header-right {
  display: flex;
  align-items: center;
  gap: 4px;
}

.vc-toolbar-btn {
  width: 36px;
  height: 36px;
  border: none;
  background: transparent;
  border-radius: 50%;
  cursor: pointer;
  color: #5f6368;
  font-size: 1rem;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s;
}

.vc-toolbar-btn:hover {
  background: #f0f2f5;
  color: #1a73e8;
}

.vc-toolbar-btn.active {
  color: #1a73e8;
  background: #e8f0fe;
}

.vc-chat-body {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}

.vc-message-list {
  flex: 1;
  overflow-y: auto;
  padding: 16px 20px;
  background: #f8fafc;
  scrollbar-width: thin;
  scrollbar-color: #cbd5e1 transparent;
}

.vc-message-list::-webkit-scrollbar {
  width: 5px;
}

.vc-message-list::-webkit-scrollbar-thumb {
  background: #c4c4c4;
  border-radius: 10px;
}

.vc-empty-msg {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 40px;
  color: #9aa0a6;
}

.vc-empty-msg i {
  font-size: 2.5rem;
  margin-bottom: 12px;
  opacity: 0.4;
}

.vc-empty-msg p {
  font-size: 0.9rem;
  margin: 0;
}

.vc-message-wrapper {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  column-gap: 8px;
  row-gap: 4px;
  margin-bottom: 14px;
  --vc-avatar-w: 32px;
  animation: vcMsgIn 0.2s ease;
}

.vc-message-wrapper.sent {
  flex-direction: row-reverse;
}

.vc-message-wrapper.received {
  flex-direction: row;
}

.vc-avatar-spacer {
  flex-shrink: 0;
}

/* 昵称 + IP 属地同一行，贴住容器边缘（自己的消息贴右边缘），与群聊一致 */
.vc-message-meta {
  order: -2;
  flex: 0 0 100%;
  display: flex;
  align-items: baseline;
  gap: 6px;
  min-width: 0;
}

.vc-message-wrapper.sent .vc-message-meta {
  justify-content: flex-end;
}

.vc-sender-name {
  font-size: 12px;
  font-weight: 600;
  line-height: 1.4;
  color: #64748b;
  max-width: 62%;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  user-select: none;
}

.vc-message-ip-region {
  flex-shrink: 0;
  font-size: 10.5px;
  line-height: 1.4;
  color: #94a3b8;
  white-space: nowrap;
}

.vc-msg-avatar {
  width: var(--vc-avatar-w, 32px);
  height: var(--vc-avatar-w, 32px);
  border-radius: 50%;
  background-size: cover;
  background-position: center;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 600;
  font-size: 0.78rem;
  flex-shrink: 0;
}

.vc-default-avatar {
  background: linear-gradient(135deg, #42a5f5 0%, #1e88e5 100%);
  color: #fff;
}

.vc-system-msg {
  display: flex;
  justify-content: center;
  margin: 8px 0 14px;
}

.vc-system-msg span {
  max-width: 85%;
  padding: 5px 12px;
  border-radius: 10px;
  background: #eef2f7;
  color: #94a3b8;
  font-size: 0.75rem;
  line-height: 1.5;
  text-align: center;
}

.vc-system-avatar {
  width: 34px;
  height: 34px;
  border-radius: 50%;
  background: #e8f0fe;
  color: #1a73e8;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 0.8rem;
  flex-shrink: 0;
}

.vc-message-bubble {
  max-width: 62%;
  padding: 9px 13px;
  border-radius: 14px;
  position: relative;
  word-break: break-word;
  line-height: 1.55;
}

.vc-message-bubble.sent {
  background: #1e88e5;
  color: #fff;
  border-bottom-right-radius: 4px;
  box-shadow: 0 1px 2px rgba(30, 136, 229, 0.25);
}

.vc-message-bubble.received {
  background: #fff;
  color: #1e293b;
  border: 1px solid #e8ecf1;
  border-bottom-left-radius: 4px;
  box-shadow: 0 1px 2px rgba(15, 23, 42, 0.04);
}

.vc-message-text {
  font-size: 0.93rem;
  line-height: 1.55;
}

.vc-message-time {
  font-size: 0.68rem;
  margin-top: 4px;
}

.vc-message-bubble.sent .vc-message-time {
  color: rgba(255, 255, 255, 0.8);
  text-align: right;
}

.vc-message-bubble.received .vc-message-time {
  color: #94a3b8;
  text-align: left;
}

.vc-typing-indicator {
  height: 20px;
  padding: 0 20px;
  font-size: 0.75rem;
  color: #9aa0a6;
}

.vc-input-area {
  flex-shrink: 0;
  border-top: 1px solid #f0f2f5;
  background: #fff;
  padding: 8px 16px 12px;
}

.vc-input-row {
  display: flex;
  align-items: center;
  gap: 10px;
}

.vc-input-field {
  flex: 1;
  padding: 10px 14px;
  border: 1px solid #e8eaed;
  border-radius: 12px;
  outline: none;
  font-size: 0.93rem;
  font-family: inherit;
  color: #1a1a1a;
  background: #f8f9fb;
  transition: all 0.2s;
}

.vc-input-field::placeholder {
  color: #9aa0a6;
}

.vc-input-field:focus {
  border-color: #1a73e8;
  background: #fff;
  box-shadow: 0 0 0 3px rgba(26, 115, 232, 0.08);
}

.vc-send-btn {
  width: 42px;
  height: 42px;
  border: none;
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  border-radius: 12px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 1.1rem;
  transition: all 0.2s;
  flex-shrink: 0;
  box-shadow: 0 2px 8px rgba(26, 115, 232, 0.25);
}

.vc-send-btn:hover {
  transform: translateY(-1px);
  box-shadow: 0 4px 12px rgba(26, 115, 232, 0.35);
}

.vc-send-btn:disabled {
  background: #e8eaed;
  color: #9aa0a6;
  box-shadow: none;
  cursor: not-allowed;
  transform: none;
}

.vc-error {
  color: #ea4335;
  font-size: 0.78rem;
  margin-top: 4px;
  padding: 0 4px;
}

.vc-user-panel {
  position: absolute;
  right: 0;
  top: 0;
  bottom: 0;
  width: 260px;
  background: #fff;
  border-left: 1px solid #e8eaed;
  box-shadow: -4px 0 20px rgba(0, 0, 0, 0.06);
  display: flex;
  flex-direction: column;
  z-index: 10;
  overflow-y: auto;
}

.vc-user-panel-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 14px 16px;
  border-bottom: 1px solid #f0f2f5;
  font-weight: 600;
  font-size: 0.9rem;
  color: #1a1a1a;
}

.vc-user-panel-header i {
  color: #1a73e8;
  margin-right: 6px;
}

.vc-user-panel-close {
  width: 28px;
  height: 28px;
  border: none;
  background: transparent;
  border-radius: 50%;
  cursor: pointer;
  color: #5f6368;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s;
}

.vc-user-panel-close:hover {
  background: #f0f2f5;
}

.vc-user-list {
  list-style: none;
  padding: 8px;
  margin: 0;
  max-height: 200px;
  overflow-y: auto;
}

.vc-user-item {
  padding: 8px 12px;
  border-radius: 8px;
  font-size: 0.85rem;
  color: #1a1a1a;
  transition: background 0.15s;
}

.vc-user-item:hover {
  background: #f0f2f5;
}

.vc-you-tag {
  color: #1a73e8;
  font-weight: 600;
  margin-left: 4px;
}

.vc-room-lock {
  margin-left: 6px;
  color: #f57c00;
  font-size: 0.8rem;
}

.vc-user-item {
  display: flex;
  align-items: center;
  gap: 10px;
  cursor: pointer;
}

.vc-user-avatar {
  flex: 0 0 32px;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: #e8f0fe;
  color: #1a73e8;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 0.85rem;
  font-weight: 600;
}

.vc-user-avatar-lg {
  flex-basis: 56px;
  width: 56px;
  height: 56px;
  font-size: 1.4rem;
}

.vc-user-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.vc-user-name {
  font-size: 0.85rem;
  color: #1a1a1a;
}

.vc-user-ip {
  font-size: 0.72rem;
  color: #9aa0a6;
  font-family: monospace;
}

.vc-owner-mark {
  color: #f9a825;
  margin-left: 4px;
}

.vc-user-item {
  position: relative;
}

.vc-user-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  margin-left: auto;
  flex-shrink: 0;
}

.vc-user-action-btn {
  width: 26px;
  height: 26px;
  border-radius: 6px;
  border: 1px solid #e2e8f0;
  background: #fff;
  color: #64748b;
  font-size: 0.7rem;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  transition: all 0.15s;
}

.vc-user-action-btn:hover {
  background: #fef3c7;
  border-color: #fcd34d;
  color: #b45309;
}

.vc-user-action-btn.danger:hover {
  background: #fef2f2;
  border-color: #fca5a5;
  color: #dc2626;
}

/* ==================== 正在发言面板 ==================== */
.vc-speakers {
  margin-top: 10px;
  padding-top: 10px;
  border-top: 1px solid #eef2f7;
}

.vc-speakers-title {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 0.76rem;
  color: #64748b;
  margin-bottom: 8px;
}

.vc-speakers-title i {
  color: #16a34a;
}

.vc-speakers-empty {
  font-size: 0.74rem;
  color: #94a3b8;
  padding: 6px 0;
}

.vc-speakers-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 180px;
  overflow-y: auto;
}

.vc-speaker-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 5px 8px;
  border-radius: 8px;
  background: #f0fdf4;
  border: 1px solid #dcfce7;
}

.vc-speaker-avatar {
  flex-shrink: 0;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: linear-gradient(135deg, #4ade80, #16a34a);
  color: #fff;
  font-size: 0.65rem;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.vc-speaker-name {
  flex: 1;
  min-width: 0;
  font-size: 0.76rem;
  color: #166534;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.vc-speaker-self {
  font-style: normal;
  color: #16a34a;
  opacity: 0.75;
}

/* 三根跳动的音量条 */
.vc-speaking-wave {
  display: inline-flex;
  align-items: flex-end;
  gap: 2px;
  height: 12px;
  flex-shrink: 0;
}

.vc-speaking-wave i {
  display: block;
  width: 2px;
  border-radius: 1px;
  background: #16a34a;
  animation: vcWave 0.9s ease-in-out infinite;
}

.vc-speaking-wave i:nth-child(1) { height: 5px; animation-delay: 0s; }
.vc-speaking-wave i:nth-child(2) { height: 10px; animation-delay: 0.2s; }
.vc-speaking-wave i:nth-child(3) { height: 7px; animation-delay: 0.4s; }

@keyframes vcWave {
  0%, 100% { transform: scaleY(0.5); }
  50% { transform: scaleY(1); }
}

.vc-modal-btn.transfer {
  background: #f59e0b;
  color: #fff;
}

.vc-modal-btn.transfer:hover {
  background: #d97706;
}

.vc-owner-actions {
  border-top: 1px solid #e8eaed;
  padding-top: 10px;
}

.vc-owner-actions-title {
  font-size: 0.8rem;
  color: #5f6368;
  margin-bottom: 8px;
}

.vc-owner-actions-row {
  display: flex;
  gap: 8px;
}

.vc-owner-actions-row .vc-panel-btn {
  flex: 1;
  font-size: 0.75rem;
}

.vc-owner-hint {
  font-size: 0.7rem;
  color: #9aa0a6;
  margin: 8px 0 0;
}

.vc-optional {
  color: #9aa0a6;
  font-weight: 400;
  font-size: 0.75rem;
}

.vc-identity-hint {
  background: #f1f3f4;
  border-radius: 6px;
  padding: 8px 10px;
  font-size: 0.78rem;
  color: #5f6368;
}

.vc-identity-hint i {
  margin-right: 6px;
  color: #1a73e8;
}

.vc-member-card .vc-modal-body {
  min-width: 300px;
}

.vc-member-card-head {
  display: flex;
  align-items: center;
  gap: 14px;
  padding-bottom: 12px;
  border-bottom: 1px solid #e8eaed;
}

.vc-member-card-name {
  font-size: 1.05rem;
  font-weight: 600;
  color: #202124;
}

.vc-member-card-account {
  font-size: 0.75rem;
  color: #9aa0a6;
  margin-top: 2px;
}

.vc-member-card-rows {
  padding-top: 8px;
}

.vc-member-card-row {
  display: flex;
  justify-content: space-between;
  gap: 16px;
  padding: 5px 0;
  font-size: 0.8rem;
}

.vc-member-card-row span:first-child {
  color: #9aa0a6;
}

.vc-member-card-row span:last-child {
  color: #202124;
  text-align: right;
}

.vc-member-card-loading {
  font-size: 0.75rem;
  color: #9aa0a6;
  padding: 8px 0;
}

.vc-user-empty {
  padding: 12px;
  text-align: center;
  color: #9aa0a6;
  font-size: 0.85rem;
}

.vc-user-panel-section {
  padding: 12px 16px;
  border-top: 1px solid #f0f2f5;
}

.vc-username-change {
  display: flex;
  gap: 8px;
}

.vc-input-field-sm {
  flex: 1;
  padding: 8px 12px;
  border: 1px solid #e8eaed;
  border-radius: 8px;
  outline: none;
  font-size: 0.82rem;
  font-family: inherit;
  color: #1a1a1a;
  background: #f8f9fb;
  transition: all 0.2s;
}

.vc-input-field-sm::placeholder {
  color: #9aa0a6;
}

.vc-input-field-sm:focus {
  border-color: #1a73e8;
  background: #fff;
}

.vc-panel-btn {
  padding: 8px 12px;
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  font-size: 0.82rem;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.2s;
  box-shadow: 0 1px 4px rgba(26, 115, 232, 0.2);
}

.vc-panel-btn:hover {
  transform: translateY(-1px);
  box-shadow: 0 3px 10px rgba(26, 115, 232, 0.3);
}

.vc-voice-status {
  padding: 8px 10px;
  background: #f8f9fb;
  border-radius: 6px;
  font-size: 0.8rem;
  color: #5f6368;
}

.vc-voice-status-label {
  font-weight: 600;
  margin-right: 4px;
}

.vc-peer-connections {
  margin-top: 8px;
  max-height: 120px;
  overflow-y: auto;
  padding: 6px;
  background: #f8f9fb;
  border-radius: 6px;
  border: 1px solid #e8eaed;
}

.vc-slide-enter-active,
.vc-slide-leave-active {
  transition: all 0.25s ease;
}

.vc-slide-enter-from,
.vc-slide-leave-to {
  transform: translateX(100%);
  opacity: 0;
}

.vc-toast {
  position: fixed;
  top: 24px;
  left: 50%;
  transform: translateX(-50%);
  color: #fff;
  padding: 9px 20px;
  border-radius: 10px;
  font-size: 0.86rem;
  z-index: 2000;
  display: flex;
  align-items: center;
  gap: 8px;
  white-space: nowrap;
}

.vc-toast.error {
  background: #ea4335;
  box-shadow: 0 4px 16px rgba(234, 67, 53, 0.28);
}

.vc-toast.success {
  background: #16a34a;
  box-shadow: 0 4px 16px rgba(22, 163, 74, 0.28);
}

.vc-toast-enter-active {
  animation: vcSlideDown 0.3s ease;
}

.vc-toast-leave-active {
  animation: vcSlideDown 0.3s ease reverse;
}

.vc-modal {
  display: none;
  position: fixed;
  top: 0;
  left: 0;
  width: 100%;
  height: 100%;
  background-color: rgba(0, 0, 0, 0.4);
  z-index: 1000;
  justify-content: center;
  align-items: center;
  backdrop-filter: blur(3px);
}

.vc-modal-content {
  background: #fff;
  border-radius: 14px;
  width: 90%;
  max-width: 420px;
  box-shadow: 0 10px 40px rgba(0, 0, 0, 0.15);
  animation: vcModalIn 0.25s ease-out;
}

@keyframes vcModalIn {
  from {
    opacity: 0;
    transform: translateY(-20px) scale(0.96);
  }
  to {
    opacity: 1;
    transform: translateY(0) scale(1);
  }
}

.vc-modal-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding: 18px 24px;
  border-bottom: 1px solid #f0f2f5;
}

.vc-modal-header h3 {
  font-size: 1.1rem;
  font-weight: 600;
  color: #1a1a1a;
  margin: 0;
  display: flex;
  align-items: center;
  gap: 8px;
}

.vc-modal-header h3 i {
  color: #1a73e8;
}

.vc-modal-close {
  background: none;
  border: none;
  font-size: 1.5rem;
  color: #9aa0a6;
  cursor: pointer;
  padding: 0 4px;
  line-height: 1;
  transition: color 0.2s;
}

.vc-modal-close:hover {
  color: #1a1a1a;
}

.vc-modal-body {
  padding: 20px 24px;
}

.vc-modal-desc {
  font-size: 0.88rem;
  color: #5f6368;
  margin: 0 0 16px;
}

.vc-form-group {
  margin-bottom: 16px;
}

.vc-form-group label {
  display: block;
  margin-bottom: 6px;
  font-weight: 500;
  font-size: 0.85rem;
  color: #5f6368;
}

.vc-form-group .vc-input-field {
  width: 100%;
}

.vc-modal-footer {
  display: flex;
  justify-content: flex-end;
  gap: 10px;
  padding: 16px 24px;
  border-top: 1px solid #f0f2f5;
}

.vc-modal-btn {
  padding: 8px 20px;
  border-radius: 8px;
  border: none;
  cursor: pointer;
  font-size: 0.88rem;
  font-weight: 500;
  transition: all 0.2s;
}

.vc-modal-btn.cancel {
  background: #f0f2f5;
  color: #5f6368;
}

.vc-modal-btn.cancel:hover {
  background: #e8eaed;
}

.vc-modal-btn.confirm {
  background: linear-gradient(135deg, #1a73e8, #4285f4);
  color: #fff;
  box-shadow: 0 2px 6px rgba(26, 115, 232, 0.25);
}

.vc-modal-btn.confirm:hover {
  transform: translateY(-1px);
  box-shadow: 0 4px 12px rgba(26, 115, 232, 0.35);
}

.vc-modal-btn.confirm.danger {
  background: linear-gradient(135deg, #ea4335, #ff6b6b);
  box-shadow: 0 2px 6px rgba(234, 67, 53, 0.25);
}

.vc-modal-btn.confirm.danger:hover {
  box-shadow: 0 4px 12px rgba(234, 67, 53, 0.35);
}

@keyframes vcMsgIn {
  from { opacity: 0; transform: translateY(6px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes vcSlideDown {
  from { opacity: 0; transform: translate(-50%, -16px); }
  to { opacity: 1; transform: translate(-50%, 0); }
}

@media (max-width: 768px) {
  .vc-layout {
    flex-direction: column;
  }

  .vc-sidebar {
    width: 100%;
    min-width: 0;
    max-height: 40%;
  }

  .vc-chat-window {
    margin: 0;
    border-radius: 0;
  }

  .vc-user-panel {
    width: 100%;
    max-width: 280px;
  }

  .vc-features {
    flex-wrap: wrap;
    justify-content: center;
  }
}

/* ==================== 全屏房间列表（未入房） ==================== */
.vc-lobby {
  flex: 1;
  display: flex;
  flex-direction: column;
  min-width: 0;
  min-height: 0;
  background: #f8fafc;
  overflow: hidden;
}

.vc-lobby-header {
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
  padding: 16px 24px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
}

.vc-lobby-title {
  display: flex;
  align-items: baseline;
  gap: 12px;
  min-width: 0;
}

.vc-lobby-title h2 {
  margin: 0;
  font-size: 1.05rem;
  font-weight: 600;
  color: #1e293b;
  white-space: nowrap;
}

.vc-lobby-actions {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.vc-lobby-search {
  width: 200px;
}

.vc-quickjoin {
  display: flex;
  align-items: center;
  gap: 8px;
}

.vc-quickjoin-input {
  width: 230px;
  font-family: var(--font-mono, monospace);
  letter-spacing: 0.5px;
}

.vc-lobby-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 14px;
  border-radius: 8px;
  border: 1px solid #e2e8f0;
  background: #fff;
  color: #475569;
  font-size: 0.82rem;
  cursor: pointer;
  white-space: nowrap;
  transition: all 0.15s;
}

.vc-lobby-btn:hover:not(:disabled) {
  background: #f1f5f9;
  border-color: #cbd5e1;
}

.vc-lobby-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.vc-lobby-btn.primary {
  background: #1e88e5;
  border-color: #1e88e5;
  color: #fff;
}

.vc-lobby-btn.primary:hover:not(:disabled) {
  background: #1976d2;
  border-color: #1976d2;
}

.vc-lobby-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 20px 24px 32px;
}

/* 一行四个房间 */
.vc-room-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 1280px) {
  .vc-room-grid { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}

@media (max-width: 960px) {
  .vc-room-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
}

.vc-room-card {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 16px;
  border-radius: 12px;
  border: 1px solid #e8ecf1;
  background: #fff;
  cursor: pointer;
  transition: all 0.18s ease;
  min-width: 0;
}

.vc-room-card:hover {
  border-color: #cfe3fb;
  box-shadow: 0 4px 14px rgba(30, 136, 229, 0.1);
  transform: translateY(-2px);
}

.vc-room-card-head {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.vc-room-card-head .vc-room-name {
  font-size: 0.92rem;
  font-weight: 600;
  color: #1e293b;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.vc-room-card-owner {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 0.76rem;
  color: #64748b;
  min-width: 0;
}

.vc-room-card-owner span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.vc-room-card-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 0.74rem;
  color: #94a3b8;
  padding-top: 8px;
  border-top: 1px solid #f1f5f9;
}

.vc-room-enter {
  color: #1e88e5;
  display: inline-flex;
  align-items: center;
  gap: 3px;
}

.vc-room-enter i {
  font-size: 0.62rem;
}

/* 房间 ID 徽标（聊天头部） */
.vc-room-id {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  margin-left: 8px;
  padding: 1px 7px;
  border-radius: 6px;
  background: #f1f5f9;
  color: #64748b;
  font-size: 0.7rem;
  font-family: var(--font-mono, monospace);
  font-weight: 400;
  cursor: pointer;
  vertical-align: middle;
}

.vc-room-id:hover {
  background: #e2e8f0;
  color: #1e88e5;
}

.vc-header-owner {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  margin-left: 8px;
  color: #92400e;
}
</style>