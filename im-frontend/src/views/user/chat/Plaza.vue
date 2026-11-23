<template>
  <div class="plaza">
    <!-- ==================== 左侧边栏 ==================== -->
    <aside class="plaza-side">
      <div class="side-tabs">
        <button class="side-tab" :class="{ active: mode === 'square' }" @click="setMode('square')">
          <span class="side-tab-icon"><i class="fas fa-compass"></i></span>
          <span class="side-tab-text">
            <em>广场</em>
            <small>全站公开帖</small>
          </span>
        </button>
        <button class="side-tab" :class="{ active: mode === 'announcement' }" @click="setMode('announcement')">
          <span class="side-tab-icon"><i class="fas fa-bullhorn"></i></span>
          <span class="side-tab-text">
            <em>公告</em>
            <small>平台最新通知</small>
          </span>
        </button>
        <button class="side-tab" :class="{ active: mode === 'friends' }" @click="openFriendPanel">
          <span class="side-tab-icon"><i class="fas fa-user-group"></i></span>
          <span class="side-tab-text">
            <em>好友</em>
            <small>看看 TA 的近况</small>
          </span>
        </button>
        <button class="side-tab" :class="{ active: mode === 'mine' }" @click="setMode('mine')">
          <span class="side-tab-icon"><i class="fas fa-user"></i></span>
          <span class="side-tab-text">
            <em>我的</em>
            <small>含私密帖</small>
          </span>
        </button>
      </div>

      <div class="side-body">
        <transition name="side-swap" mode="out-in">
          <!-- 好友面板：分页联系人列表 -->
          <div v-if="showFriendPanel" key="friends" class="side-panel">
            <div class="side-panel-head">
              <button class="side-back" @click="closeFriendPanel">
                <i class="fas fa-chevron-left"></i> 返回
              </button>
              <span class="side-panel-title">我的好友</span>
            </div>

            <div class="side-search">
              <i class="fas fa-search"></i>
              <input
                v-model="searchKeyword"
                type="text"
                :placeholder="searchPlaceholder"
                @input="onSearchInput"
              >
              <button v-if="searchKeyword" class="side-search-clear" @click="clearSearch">
                <i class="fas fa-times"></i>
              </button>
            </div>

            <div class="friend-list" ref="friendListRef" @scroll="onFriendScroll">
              <!-- 默认就是全部好友的聚合时间线，点单个好友只是缩小范围 -->
              <button
                class="friend-item"
                :class="{ active: !selectedFriend }"
                @click="selectAllFriends"
              >
                <span class="friend-avatar all">
                  <i class="fas fa-users"></i>
                </span>
                <span class="friend-meta">
                  <em>全部好友动态</em>
                  <small>按发布时间排序</small>
                </span>
              </button>

              <button
                v-for="contact in contacts"
                :key="contact.username"
                class="friend-item"
                :class="{ active: selectedFriend === contact.username }"
                @click="selectFriend(contact)"
              >
                <span class="friend-avatar">
                  <span class="avatar-fallback">{{ initialOf(contact.nickname || contact.username) }}</span>
                  <img
                    v-if="!brokenAvatar.has('c:' + contact.username)"
                    :src="fileUrl(contact.avatar || 'default_avatar.png')"
                    alt=""
                    @error="markBroken('c:' + contact.username)"
                  >
                  <i v-if="contact.online" class="online-dot"></i>
                </span>
                <span class="friend-meta">
                  <em>{{ contact.nickname || contact.username }}</em>
                  <small>@{{ contact.username }}</small>
                </span>
              </button>

              <div v-if="contactsLoading" class="side-loading">
                <span class="spinner"></span> 加载中…
              </div>
              <button
                v-else-if="hasMoreContacts"
                class="side-more"
                @click="loadContacts(false)"
              >加载更多</button>
              <div v-else-if="contacts.length === 0" class="side-empty">
                {{ searchKeyword ? '没有匹配的好友' : '还没有好友' }}
              </div>
            </div>
          </div>

          <!-- 未进入好友列表时：三个大选项的说明态 -->
          <div v-else key="tips" class="side-panel side-panel-tip">
            <div class="tip-card" :class="{ 'tip-mine': mode === 'mine' }">
              <i class="fas" :class="tipIcon"></i>
              <p>{{ tipText }}</p>
            </div>
            <ul class="tip-list" v-if="mode !== 'announcement'">
              <li><i class="fas fa-globe"></i> 公开：全站可见</li>
              <li><i class="fas fa-user-group"></i> 仅限好友：好友可见</li>
              <li><i class="fas fa-lock"></i> 私密：仅自己可见</li>
            </ul>
          </div>
        </transition>
      </div>
    </aside>

    <!-- ==================== 主区域 ==================== -->
    <section class="plaza-main">
      <header class="main-head">
        <div class="head-title">
          <h1>{{ headTitle }}</h1>
          <p v-if="headSubtitle">{{ headSubtitle }}</p>
        </div>

        <div class="head-tools">
          <div class="head-search" v-if="mode !== 'friends' && mode !== 'announcement'">
            <i class="fas fa-search"></i>
            <input
              v-model="searchKeyword"
              type="text"
              :placeholder="searchPlaceholder"
              @input="onSearchInput"
            >
            <button v-if="searchKeyword" class="head-search-clear" @click="clearSearch">
              <i class="fas fa-times"></i>
            </button>
          </div>
          <button class="btn-publish" v-if="mode !== 'announcement'" @click="openPublish">
            <i class="fas fa-pen"></i>
            <span>发帖</span>
          </button>
        </div>
      </header>

      <div class="main-body" ref="feedRef" @scroll="onFeedScroll">
        <PlazaAnnouncement v-if="mode === 'announcement'" />

        <div class="feed" v-else>
          <!-- 首屏加载 -->
          <div v-if="loadingPosts && posts.length === 0" class="state-box">
            <span class="spinner big"></span>
            <p>正在加载帖子…</p>
          </div>

          <!-- 空态 -->
          <div v-else-if="posts.length === 0" class="state-box">
            <div class="empty-icon"><i class="fas fa-comments"></i></div>
            <p class="empty-title">{{ emptyTitle }}</p>
            <p class="empty-sub">{{ emptySubtitle }}</p>
            <button class="btn-publish" @click="openPublish">
              <i class="fas fa-pen"></i><span>去发第一条</span>
            </button>
          </div>

          <!-- 帖子列表 -->
          <template v-else>
            <article
              v-for="post in posts"
              :key="post.id"
              class="post-card"
              @click="openDetail(post)"
            >
              <header class="post-head">
                <span class="post-avatar">
                  <span class="avatar-fallback">{{ initialOf(post.nickname) }}</span>
                  <img
                    v-if="!brokenAvatar.has('p:' + post.id)"
                    :src="fileUrl(post.avatar)"
                    alt=""
                    @error="markBroken('p:' + post.id)"
                  >
                </span>
                <div class="post-who">
                  <div class="post-name">
                    <strong>{{ post.nickname }}</strong>
                    <span class="post-account">@{{ post.username }}</span>
                    <span v-if="post.mine" class="badge-visibility" :class="'v' + post.visibility">
                      {{ visibilityLabel(post.visibility) }}
                    </span>
                  </div>
                  <div class="post-time">
                    <span>{{ formatTime(post.createdAt) }}</span>
                    <span class="dot-sep">·</span>
                    <span class="ip-region"><i class="fas fa-location-dot"></i>{{ post.ipRegion || '未知属地' }}</span>
                    <span v-if="post.updatedAt" class="edited-flag">已编辑</span>
                  </div>
                </div>
                <div class="post-ops" v-if="post.mine">
                  <button class="icon-btn" title="编辑" @click.stop="openEdit(post)"><i class="fas fa-pen"></i></button>
                  <button class="icon-btn danger" title="删除" @click.stop="removePost(post)"><i class="fas fa-trash"></i></button>
                </div>
              </header>

              <div class="post-text" v-if="post.content">
                <p :class="{ clamp: !post._expanded && isLong(post.content) }">{{ post.content }}</p>
                <button v-if="isLong(post.content)" class="text-toggle" @click.stop="post._expanded = !post._expanded">
                  {{ post._expanded ? '收起' : '展开全文' }}
                </button>
              </div>

              <div
                v-if="post.images && post.images.length"
                class="post-grid"
                :class="'grid-' + Math.min(post.images.length, 3)"
              >
                <button
                  v-for="(img, idx) in post.images"
                  :key="idx"
                  class="grid-cell"
                  @click.stop="openLightbox(fileUrl(img))"
                >
                  <img :src="fileUrl(img)" alt="帖子图片">
                </button>
              </div>

              <div v-if="post.voice" class="post-voice" @click.stop>
                <i class="fas fa-microphone-lines"></i>
                <audio :src="fileUrl(post.voice)" controls preload="none"></audio>
                <span v-if="post.voiceDuration">{{ post.voiceDuration }}″</span>
              </div>

              <footer class="post-foot">
                <span class="foot-hint">
                  <i class="far fa-comment-dots"></i>
                  {{ post.commentCount ? post.commentCount + ' 条留言' : '暂无留言' }}
                </span>
                <span class="foot-more">查看详情 <i class="fas fa-chevron-right"></i></span>
              </footer>
            </article>

            <div class="feed-foot">
              <button v-if="hasMorePosts" class="load-more" :disabled="loadingPosts" @click="loadPosts(false)">
                <span v-if="loadingPosts" class="spinner"></span>
                <span v-else>加载更多</span>
              </button>
              <span v-else class="feed-end">没有更多了</span>
            </div>
          </template>
        </div>
      </div>
    </section>

    <!-- ==================== 帖子详情（含留言，唯一可留言入口） ==================== -->
    <div class="mask" :class="{ show: detail.open }" @click.self="closeDetail">
      <div class="detail">
        <header class="detail-head">
          <h2>帖子详情</h2>
          <div class="detail-head-ops">
            <button
              v-if="detail.post && detail.post.mine"
              class="icon-btn"
              title="编辑"
              @click="openEdit(detail.post)"
            ><i class="fas fa-pen"></i></button>
            <button
              v-if="detail.post && detail.post.mine"
              class="icon-btn danger"
              title="删除"
              @click="removePost(detail.post)"
            ><i class="fas fa-trash"></i></button>
            <button class="editor-close" @click="closeDetail"><i class="fas fa-times"></i></button>
          </div>
        </header>

        <div class="detail-body" v-if="detail.post">
          <div class="post-head">
            <span class="post-avatar">
              <span class="avatar-fallback">{{ initialOf(detail.post.nickname) }}</span>
              <img
                v-if="!brokenAvatar.has('p:' + detail.post.id)"
                :src="fileUrl(detail.post.avatar)"
                alt=""
                @error="markBroken('p:' + detail.post.id)"
              >
            </span>
            <div class="post-who">
              <div class="post-name">
                <strong>{{ detail.post.nickname }}</strong>
                <span class="post-account">@{{ detail.post.username }}</span>
                <span v-if="detail.post.mine" class="badge-visibility" :class="'v' + detail.post.visibility">
                  {{ visibilityLabel(detail.post.visibility) }}
                </span>
              </div>
              <div class="post-time">
                <span>{{ formatTime(detail.post.createdAt) }}</span>
                <span class="dot-sep">·</span>
                <span class="ip-region">
                  <i class="fas fa-location-dot"></i>{{ detail.post.ipRegion || '未知属地' }}
                </span>
                <span v-if="detail.post.updatedAt" class="edited-flag">已编辑</span>
              </div>
            </div>
          </div>

          <div class="detail-text" v-if="detail.post.content">{{ detail.post.content }}</div>

          <div
            v-if="detail.post.images && detail.post.images.length"
            class="post-grid detail-grid"
            :class="'grid-' + Math.min(detail.post.images.length, 3)"
          >
            <button
              v-for="(img, idx) in detail.post.images"
              :key="idx"
              class="grid-cell"
              @click="openLightbox(fileUrl(img))"
            >
              <img :src="fileUrl(img)" alt="帖子图片">
            </button>
          </div>

          <div v-if="detail.post.voice" class="post-voice detail-voice">
            <i class="fas fa-microphone-lines"></i>
            <audio :src="fileUrl(detail.post.voice)" controls preload="none"></audio>
            <span v-if="detail.post.voiceDuration">{{ detail.post.voiceDuration }}″</span>
          </div>

          <div class="detail-divider">
            全部留言
            <span>{{ detail.post.commentCount || 0 }}</span>
          </div>

          <div v-if="detail.loading && detail.comments.length === 0" class="comment-loading">
            <span class="spinner"></span> 加载留言…
          </div>

          <div v-for="comment in detail.comments" :key="comment.id" class="comment-item">
            <span class="comment-avatar">
              <span class="avatar-fallback">{{ initialOf(comment.nickname) }}</span>
              <img
                v-if="!brokenAvatar.has('m:' + comment.id)"
                :src="fileUrl(comment.avatar)"
                alt=""
                @error="markBroken('m:' + comment.id)"
              >
            </span>
            <div class="comment-body">
              <div class="comment-top">
                <strong>{{ comment.nickname }}</strong>
                <span class="comment-ip"><i class="fas fa-location-dot"></i>{{ comment.ipRegion || '未知属地' }}</span>
                <span class="comment-time">{{ formatTime(comment.createdAt) }}</span>
              </div>
              <p class="comment-text">{{ comment.content }}</p>
            </div>
          </div>

          <div
            v-if="!detail.loading && detail.comments.length === 0"
            class="comment-empty"
          >还没有留言，来说两句吧</div>

          <button
            v-if="detail.page < detail.totalPages"
            class="comment-more"
            :disabled="detail.loading"
            @click="loadDetailComments(false)"
          >查看更多留言</button>
        </div>

        <footer class="detail-foot">
          <span class="comment-avatar mine">
            <span class="avatar-fallback">{{ initialOf(myNickname || myUsername) }}</span>
            <img
              v-if="myAvatar && !brokenAvatar.has('me')"
              :src="fileUrl(myAvatar)"
              alt=""
              @error="markBroken('me')"
            >
          </span>
          <input
            v-model="detail.draft"
            class="comment-input"
            type="text"
            maxlength="1000"
            placeholder="友善留言…"
            @keydown.enter.prevent="submitDetailComment"
          >
          <button
            class="comment-send"
            :disabled="detail.sending || !detail.draft.trim()"
            @click="submitDetailComment"
          >发送</button>
        </footer>
      </div>
    </div>

    <!-- ==================== 发帖 / 编辑弹窗 ==================== -->
    <div class="mask editor-mask" :class="{ show: showEditor }" @click.self="closeEditor">
      <div class="editor">
        <header class="editor-head">
          <h2>{{ editingPost ? '编辑帖子' : '发布帖子' }}</h2>
          <button class="editor-close" @click="closeEditor"><i class="fas fa-times"></i></button>
        </header>

        <div class="editor-body">
          <textarea
            v-model="draft.content"
            class="editor-text"
            maxlength="5000"
            :placeholder="editingPost ? '修改正文…' : '这一刻的想法…'"
          ></textarea>

          <div class="editor-visibility">
            <span class="field-label">谁可以看</span>
            <div class="vis-group">
              <button
                v-for="opt in visibilityOptions"
                :key="opt.value"
                class="vis-chip"
                :class="{ active: draft.visibility === opt.value }"
                @click="draft.visibility = opt.value"
              >
                <i class="fas" :class="opt.icon"></i>{{ opt.label }}
              </button>
            </div>
          </div>

          <!-- 编辑态：媒体只读展示 -->
          <template v-if="editingPost">
            <div v-if="editingPost.images && editingPost.images.length" class="editor-readonly-media">
              <span class="field-label">图片（编辑时不可更换）</span>
              <div class="post-grid" :class="'grid-' + Math.min(editingPost.images.length, 3)">
                <div v-for="(img, idx) in editingPost.images" :key="idx" class="grid-cell">
                  <img :src="fileUrl(img)" alt="帖子图片">
                </div>
              </div>
            </div>
            <div v-if="editingPost.voice" class="editor-readonly-media">
              <span class="field-label">语音（编辑时不可更换）</span>
              <audio :src="fileUrl(editingPost.voice)" controls preload="none" class="voice-audio"></audio>
            </div>
          </template>

          <!-- 发布态：图片 / 语音 -->
          <template v-else>
            <div class="editor-media">
              <span class="field-label">图片（最多 9 张，与语音互斥）</span>
              <div class="picker-grid">
                <div v-for="(item, idx) in draft.images" :key="idx" class="picker-cell">
                  <img :src="item.url" alt="待上传图片">
                  <button class="picker-remove" @click="removeImage(idx)"><i class="fas fa-times"></i></button>
                </div>
                <label
                  v-if="draft.images.length < 9"
                  class="picker-add"
                  :class="{ disabled: !!draft.voice }"
                  :title="draft.voice ? '已添加语音，不能再选图片' : '添加图片'"
                >
                  <i class="fas fa-plus"></i>
                  <span>{{ draft.images.length }}/9</span>
                  <input
                    ref="imageInputRef"
                    type="file"
                    accept="image/*"
                    multiple
                    :disabled="!!draft.voice"
                    @change="onPickImages"
                  >
                </label>
              </div>
            </div>

            <div class="editor-media">
              <span class="field-label">语音（仅 1 条，与图片互斥）</span>
              <div class="voice-row">
                <template v-if="!draft.voice">
                  <button
                    class="voice-btn"
                    :class="{ recording }"
                    :disabled="draft.images.length > 0"
                    :title="draft.images.length ? '已选择图片，不能再录音' : '按住说话'"
                    @click="toggleRecord"
                  >
                    <i class="fas" :class="recording ? 'fa-stop' : 'fa-microphone'"></i>
                    <span>{{ recording ? '停止 ' + recordSeconds + '″' : '录音' }}</span>
                  </button>
                  <label class="voice-file" :class="{ disabled: draft.images.length > 0 }">
                    <i class="fas fa-folder-open"></i> 选择音频
                    <input
                      type="file"
                      accept="audio/*"
                      :disabled="draft.images.length > 0"
                      @change="onPickVoice"
                    >
                  </label>
                </template>
                <template v-else>
                  <audio :src="draft.voice.url" controls class="voice-audio"></audio>
                  <span class="voice-duration" v-if="draft.voiceDuration">{{ draft.voiceDuration }}″</span>
                  <button class="voice-remove" @click="removeVoice"><i class="fas fa-trash"></i></button>
                </template>
              </div>
            </div>
          </template>
        </div>

        <footer class="editor-foot">
          <span class="editor-count">{{ (draft.content || '').length }}/5000</span>
          <div class="editor-actions">
            <button class="btn-ghost" @click="closeEditor">取消</button>
            <button class="btn-primary" :disabled="submitting" @click="submitDraft">
              <span v-if="submitting" class="spinner"></span>
              <span v-else>{{ editingPost ? '保存' : '发布' }}</span>
            </button>
          </div>
        </footer>
      </div>
    </div>

    <!-- 统一图片查看器：应用内大图预览，避免打开 Electron 原生窗口 -->
    <ImageViewer v-model="lightboxUrl" />

    <div class="toast" :class="{ show: !!toastText }">{{ toastText }}</div>
  </div>
</template>

<script setup>
import { computed, onMounted, onUnmounted, reactive, ref } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import ImageViewer from '@/components/ImageViewer.vue'
import PlazaAnnouncement from './PlazaAnnouncement.vue'

const API_BASE_URL = typeof window !== 'undefined' ? `https://${window.location.hostname}:8443` : ''
const PAGE_SIZE = 10
const CONTACT_PAGE_SIZE = 20
const DETAIL_COMMENT_SIZE = 10

/* ==================== 基础状态 ==================== */
const myUsername = ref('')
const myNickname = ref('')
const myAvatar = ref('')

/** square-广场 friends-好友 mine-我的 */
const mode = ref('square')
const showFriendPanel = ref(false)
const selectedFriend = ref('')
const selectedFriendName = ref('')

const posts = ref([])
const postPage = ref(0)
const postTotalPages = ref(0)
const loadingPosts = ref(false)

const contacts = ref([])
const contactPage = ref(0)
const contactTotalPages = ref(0)
const contactsLoading = ref(false)
const friendListRef = ref(null)
const feedRef = ref(null)

const searchKeyword = ref('')
const detail = reactive({
  open: false,
  post: null,
  comments: [],
  page: 0,
  totalPages: 0,
  loading: false,
  sending: false,
  draft: ''
})
const brokenAvatar = reactive(new Set())

const showEditor = ref(false)
const editingPost = ref(null)
const submitting = ref(false)
const draft = reactive({
  content: '',
  visibility: 1,
  images: [],
  voice: null,
  voiceDuration: 0
})
const imageInputRef = ref(null)

const recording = ref(false)
const recordSeconds = ref(0)
let mediaRecorder = null
let recordChunks = []
let recordTimer = null

const lightboxUrl = ref('')
const toastText = ref('')
let toastTimer = null
let searchTimer = null
let fetchToken = 0

/**
 * 待上传文件放在响应式状态之外：File/Blob 被 Proxy 包裹后
 * FormData.append 的内部品牌检查会失败（报 TypeError），
 * 所以草稿里只存 id + 预览地址，提交时再按 id 取真实文件。
 */
const fileBag = new Map()

const visibilityOptions = [
  { value: 1, label: '公开', icon: 'fa-globe' },
  { value: 2, label: '仅限好友', icon: 'fa-user-group' },
  { value: 3, label: '私密', icon: 'fa-lock' }
]

/* ==================== 计算属性 ==================== */
const headTitle = computed(() => {
  if (mode.value === 'announcement') return '平台公告'
  if (mode.value === 'mine') return '我的帖子'
  if (mode.value === 'friends') {
    return selectedFriend.value ? `${selectedFriendName.value || selectedFriend.value} 的帖子` : '好友动态'
  }
  return '广场'
})

const headSubtitle = computed(() => {
  if (mode.value === 'announcement') return '平台动态与通知，按发布时间倒序排列'
  if (mode.value === 'mine') return '公开、仅限好友、私密帖都在这里'
  if (mode.value === 'friends') {
    return selectedFriend.value
      ? '仅展示该好友的公开与仅限好友帖子'
      : '全部好友的公开与仅限好友帖子'
  }
  return '任何人都可以发帖，留言区交流'
})

const emptyTitle = computed(() => {
  if (mode.value === 'mine') return '你还没有发过帖子'
  if (mode.value === 'friends') {
    return selectedFriend.value ? 'TA 还没有可展示的帖子' : '好友们还没发过帖子'
  }
  return searchKeyword.value ? '没有找到相关帖子' : '广场还很安静'
})

const emptySubtitle = computed(() => {
  if (mode.value === 'mine') return '发布后可以选择公开、仅限好友或私密'
  if (mode.value === 'friends') {
    return selectedFriend.value ? '换一位好友看看，或自己去发一条' : '左侧可以按好友筛选，也可以直接发一条'
  }
  return searchKeyword.value ? '换个关键词试试' : '来发第一条帖子，让广场热闹起来'
})

const searchPlaceholder = computed(() => {
  if (showFriendPanel.value) return '搜索好友昵称或账户号'
  if (mode.value === 'mine') return '搜索我的帖子'
  return '搜索广场帖子'
})

const tipIcon = computed(() => {
  if (mode.value === 'announcement') return 'fa-bullhorn'
  return mode.value === 'mine' ? 'fa-user' : 'fa-compass'
})

const tipText = computed(() => {
  if (mode.value === 'announcement') return '平台公告集中在这里查看，按发布时间倒序排列。'
  if (mode.value === 'mine') return '这里汇总你自己的全部帖子，私密帖只有你能看到。'
  return '广场汇总全站公开帖，任何人的帖子都可以留言互动。'
})

const hasMorePosts = computed(() => postPage.value < postTotalPages.value)
const hasMoreContacts = computed(() => contactPage.value < contactTotalPages.value)

/* ==================== 工具方法 ==================== */
function fileUrl(key) {
  if (!key) return `${API_BASE_URL}/uploads/default_avatar.png`
  if (key.startsWith('http') || key.startsWith('data:') || key.startsWith('blob:')) return key
  return `${API_BASE_URL}/uploads/${key.replace(/^\/+/, '')}`
}

function initialOf(name) {
  if (!name) return '?'
  return Array.from(String(name))[0].toUpperCase()
}

function markBroken(key) {
  brokenAvatar.add(key)
}

function visibilityLabel(value) {
  if (value === 3) return '私密'
  if (value === 2) return '仅限好友'
  return '公开'
}

function isLong(text) {
  return !!text && (text.length > 140 || text.split('\n').length > 4)
}

function formatTime(value) {
  if (!value) return ''
  const time = new Date(value)
  if (Number.isNaN(time.getTime())) return ''
  const diff = Math.floor((Date.now() - time.getTime()) / 1000)
  if (diff < 60) return '刚刚'
  if (diff < 3600) return `${Math.floor(diff / 60)} 分钟前`
  if (diff < 86400) return `${Math.floor(diff / 3600)} 小时前`
  if (diff < 86400 * 7) return `${Math.floor(diff / 86400)} 天前`
  const sameYear = time.getFullYear() === new Date().getFullYear()
  return time.toLocaleDateString('zh-CN', sameYear
    ? { month: '2-digit', day: '2-digit' }
    : { year: 'numeric', month: '2-digit', day: '2-digit' })
}

function showToast(message) {
  toastText.value = message
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => { toastText.value = '' }, 2600)
}

/* ==================== 初始化 ==================== */
onMounted(async () => {
  if (!getAccessToken()) {
    showToast('请先登录')
    return
  }
  try {
    const response = await api.get('/profile')
    if (response.ok) {
      const profile = await response.json()
      myUsername.value = profile.username || ''
      myNickname.value = profile.nickname || profile.username || ''
      myAvatar.value = profile.avatar || ''
    }
  } catch (error) {
    console.error('[广场] 获取用户信息失败:', error)
  }
  await loadPosts(true)
})

onUnmounted(() => {
  if (searchTimer) clearTimeout(searchTimer)
  if (toastTimer) clearTimeout(toastTimer)
  if (recordTimer) clearInterval(recordTimer)
  if (mediaRecorder && mediaRecorder.state !== 'inactive') {
    try { mediaRecorder.stop() } catch (e) { /* ignore */ }
  }
  if (mediaRecorder && mediaRecorder.stream) {
    mediaRecorder.stream.getTracks().forEach(track => track.stop())
  }
  draft.images.forEach(item => URL.revokeObjectURL(item.url))
  if (draft.voice) URL.revokeObjectURL(draft.voice.url)
  fileBag.clear()
})

/* ==================== 模式切换 ==================== */
function setMode(next) {
  if (mode.value === next && !showFriendPanel.value) return
  mode.value = next
  showFriendPanel.value = false
  selectedFriend.value = ''
  selectedFriendName.value = ''
  searchKeyword.value = ''
  resetFeed()
  if (next === 'announcement') {
    // 公告由独立组件自行分页加载，不触发帖子接口
    return
  }
  if (next === 'friends') {
    loadContacts(true)
  }
  loadPosts(true)
}

/**
 * 进入「好友」：侧边栏切换到联系人列表，主区域直接展示**全部好友**的聚合时间线
 * （不需要先点某位好友），联系人列表只是可选的筛选入口。
 */
function openFriendPanel() {
  mode.value = 'friends'
  showFriendPanel.value = true
  selectedFriend.value = ''
  selectedFriendName.value = ''
  resetFeed()
  contacts.value = []
  contactPage.value = 0
  loadContacts(true)
  loadPosts(true)
}

function closeFriendPanel() {
  // 「返回」回到三个大选项的状态：直接落回广场，避免停留在一个没有内容的空视图
  showFriendPanel.value = false
  selectedFriend.value = ''
  selectedFriendName.value = ''
  searchKeyword.value = ''
  mode.value = 'square'
  resetFeed()
  loadPosts(true)
}

/** 聚合时间线（全部好友），也是好友页签的默认视图 */
function selectAllFriends() {
  selectedFriend.value = ''
  selectedFriendName.value = ''
  searchKeyword.value = ''
  resetFeed()
  loadPosts(true)
}

function selectFriend(contact) {
  selectedFriend.value = contact.username
  selectedFriendName.value = contact.nickname || contact.username
  searchKeyword.value = ''
  resetFeed()
  loadPosts(true)
}

function resetFeed() {
  posts.value = []
  postPage.value = 0
  postTotalPages.value = 0
}

/* ==================== 帖子加载 ==================== */
function currentScope() {
  if (mode.value === 'mine') return 'mine'
  if (mode.value === 'friends') return 'friends'
  return 'square'
}

async function loadPosts(reset) {
  if (loadingPosts.value && !reset) return

  const token = reset ? ++fetchToken : fetchToken
  const nextPage = reset ? 1 : postPage.value + 1
  loadingPosts.value = true

  try {
    const body = {
      scope: currentScope(),
      page: nextPage,
      size: PAGE_SIZE,
      keyword: searchKeyword.value.trim() || null
    }
    // friends 不传 targetUsername 即「全部好友」聚合时间线
    if (body.scope === 'friends' && selectedFriend.value) {
      body.targetUsername = selectedFriend.value
    }

    const response = await api.post('/plaza/posts', body)
    if (token !== fetchToken) return

    if (response.ok) {
      const pageData = await response.json()
      const records = (pageData && pageData.records ? pageData.records : []).map(post => ({
        ...post,
        _expanded: false
      }))
      posts.value = reset ? records : posts.value.concat(records)
      postPage.value = pageData ? pageData.page : nextPage
      postTotalPages.value = pageData ? pageData.totalPages : 0
    } else {
      const errorData = await response.json().catch(() => ({}))
      showToast(errorData.message || '帖子加载失败')
      if (reset) resetFeed()
    }
  } catch (error) {
    console.error('[广场] 加载帖子失败:', error)
    showToast('帖子加载失败')
  } finally {
    if (token === fetchToken) loadingPosts.value = false
  }
}

function onFeedScroll(event) {
  const el = event.target
  if (!hasMorePosts.value || loadingPosts.value) return
  if (el.scrollTop + el.clientHeight >= el.scrollHeight - 120) {
    loadPosts(false)
  }
}

/* ==================== 好友加载 ==================== */
async function loadContacts(reset) {
  if (contactsLoading.value && !reset) return
  const nextPage = reset ? 1 : contactPage.value + 1
  contactsLoading.value = true

  try {
    const response = await api.post('/v1/contacts/list', {
      page: nextPage,
      size: CONTACT_PAGE_SIZE,
      keyword: searchKeyword.value.trim() || null
    })
    if (response.ok) {
      const pageData = await response.json()
      const records = pageData && pageData.records ? pageData.records : []
      contacts.value = reset ? records : contacts.value.concat(records)
      contactPage.value = pageData ? pageData.page : nextPage
      contactTotalPages.value = pageData ? pageData.totalPages : 0
    } else {
      const errorData = await response.json().catch(() => ({}))
      showToast(errorData.message || '好友加载失败')
    }
  } catch (error) {
    console.error('[广场] 加载好友失败:', error)
    showToast('好友加载失败')
  } finally {
    contactsLoading.value = false
  }
}

function onFriendScroll(event) {
  const el = event.target
  if (!hasMoreContacts.value || contactsLoading.value) return
  if (el.scrollTop + el.clientHeight >= el.scrollHeight - 60) {
    loadContacts(false)
  }
}

/* ==================== 搜索 ==================== */
function onSearchInput() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    if (showFriendPanel.value) {
      contacts.value = []
      contactPage.value = 0
      loadContacts(true)
    } else {
      resetFeed()
      loadPosts(true)
    }
  }, 320)
}

function clearSearch() {
  searchKeyword.value = ''
  onSearchInput()
}

/* ==================== 帖子详情（留言只在这里发） ==================== */
function openDetail(post) {
  detail.open = true
  detail.post = post
  detail.comments = []
  detail.page = 0
  detail.totalPages = 0
  detail.draft = ''
  detail.sending = false
  loadDetailComments(true)
}

function closeDetail() {
  detail.open = false
  detail.post = null
  detail.comments = []
  detail.page = 0
  detail.totalPages = 0
  detail.draft = ''
}

async function loadDetailComments(reset) {
  if (!detail.post) return
  if (detail.loading && !reset) return
  const nextPage = reset ? 1 : detail.page + 1
  detail.loading = true

  try {
    const response = await api.post('/plaza/comments', {
      postId: detail.post.id,
      page: nextPage,
      size: DETAIL_COMMENT_SIZE
    })
    if (response.ok) {
      const pageData = await response.json()
      const records = pageData && pageData.records ? pageData.records : []
      detail.comments = reset ? records : detail.comments.concat(records)
      detail.page = pageData ? pageData.page : nextPage
      detail.totalPages = pageData ? pageData.totalPages : 0
    } else {
      const errorData = await response.json().catch(() => ({}))
      showToast(errorData.message || '留言加载失败')
    }
  } catch (error) {
    console.error('[广场] 加载留言失败:', error)
    showToast('留言加载失败')
  } finally {
    detail.loading = false
  }
}

async function submitDetailComment() {
  const content = detail.draft.trim()
  if (!content || !detail.post) return
  detail.sending = true

  try {
    const response = await api.post('/plaza/comment', { postId: detail.post.id, content })
    if (response.ok) {
      const created = await response.json()
      detail.draft = ''
      // 列表与详情共用同一个帖子对象，计数改一次两边同步
      detail.post.commentCount = (detail.post.commentCount || 0) + 1
      if (detail.page >= detail.totalPages) {
        detail.comments.push(created)
      }
      showToast('留言成功')
    } else {
      const errorData = await response.json().catch(() => ({}))
      showToast(errorData.message || '留言失败')
    }
  } catch (error) {
    console.error('[广场] 留言失败:', error)
    showToast('留言失败')
  } finally {
    detail.sending = false
  }
}

/* ==================== 发布 / 编辑 ==================== */
function resetDraft() {
  draft.content = ''
  draft.visibility = 1
  draft.images.forEach(item => URL.revokeObjectURL(item.url))
  draft.images = []
  if (draft.voice) URL.revokeObjectURL(draft.voice.url)
  draft.voice = null
  draft.voiceDuration = 0
  recordSeconds.value = 0
  fileBag.clear()
  if (imageInputRef.value) imageInputRef.value.value = ''
}

function addDraftImage(file) {
  const id = `img_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`
  fileBag.set(id, file)
  draft.images.push({ id, url: URL.createObjectURL(file) })
}

function addDraftVoice(file, duration) {
  const id = `voice_${Date.now()}`
  fileBag.set(id, file)
  draft.voice = { id, url: URL.createObjectURL(file) }
  draft.voiceDuration = duration || 0
}

function openPublish() {
  if (recording.value) stopRecord()
  editingPost.value = null
  resetDraft()
  showEditor.value = true
}

function openEdit(post) {
  if (recording.value) stopRecord()
  editingPost.value = post
  draft.content = post.content || ''
  draft.visibility = post.visibility || 1
  draft.images = []
  draft.voice = null
  draft.voiceDuration = 0
  showEditor.value = true
}

function closeEditor() {
  if (recording.value) stopRecord()
  showEditor.value = false
  editingPost.value = null
  resetDraft()
}

function onPickImages(event) {
  const files = Array.from(event.target.files || [])
  if (!files.length) return
  if (draft.voice) {
    showToast('已添加语音，不能再选图片')
    return
  }

  const room = 9 - draft.images.length
  if (files.length > room) {
    showToast(`最多只能上传 9 张图片，还能再选 ${room} 张`)
  }

  files.slice(0, room).forEach(file => {
    if (!file.type.startsWith('image/')) {
      showToast('只能选择图片文件')
      return
    }
    if (file.size > 5 * 1024 * 1024) {
      showToast(`「${file.name}」超过 5MB，已跳过`)
      return
    }
    addDraftImage(file)
  })

  event.target.value = ''
}

function removeImage(index) {
  const item = draft.images[index]
  if (item) {
    URL.revokeObjectURL(item.url)
    fileBag.delete(item.id)
  }
  draft.images.splice(index, 1)
}

async function toggleRecord() {
  if (recording.value) {
    stopRecord()
    return
  }
  if (draft.images.length) {
    showToast('已选择图片，不能再录音')
    return
  }
  if (draft.voice) {
    showToast('语音只能上传一条，请先删除已有语音')
    return
  }
  if (!navigator.mediaDevices || typeof MediaRecorder === 'undefined') {
    showToast('当前环境不支持录音，请从本地选择音频')
    return
  }

  try {
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    mediaRecorder = new MediaRecorder(stream)
    recordChunks = []

    mediaRecorder.ondataavailable = (event) => {
      if (event.data && event.data.size > 0) recordChunks.push(event.data)
    }
    mediaRecorder.onstop = () => {
      stream.getTracks().forEach(track => track.stop())
      const type = mediaRecorder.mimeType || 'audio/webm'
      const blob = new Blob(recordChunks, { type })
      if (blob.size > 0) {
        const file = new File([blob], `voice_${Date.now()}.webm`, { type })
        addDraftVoice(file, recordSeconds.value)
      }
      recordSeconds.value = 0
    }

    mediaRecorder.start()
    recording.value = true
    recordSeconds.value = 0
    recordTimer = setInterval(() => {
      recordSeconds.value += 1
      if (recordSeconds.value >= 60) stopRecord()
    }, 1000)
  } catch (error) {
    console.error('[广场] 录音失败:', error)
    showToast('无法访问麦克风，请从本地选择音频')
  }
}

function stopRecord() {
  if (recordTimer) {
    clearInterval(recordTimer)
    recordTimer = null
  }
  if (mediaRecorder && mediaRecorder.state !== 'inactive') {
    try { mediaRecorder.stop() } catch (e) { /* ignore */ }
  }
  recording.value = false
}

function onPickVoice(event) {
  const file = (event.target.files || [])[0]
  event.target.value = ''
  if (!file) return
  if (draft.images.length) {
    showToast('已选择图片，不能再添加语音')
    return
  }
  if (draft.voice) {
    showToast('语音只能上传一条')
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    showToast('语音不能超过 10MB')
    return
  }
  addDraftVoice(file, 0)
}

function removeVoice() {
  if (draft.voice) {
    URL.revokeObjectURL(draft.voice.url)
    fileBag.delete(draft.voice.id)
  }
  draft.voice = null
  draft.voiceDuration = 0
}

async function submitDraft() {
  const content = (draft.content || '').trim()

  if (editingPost.value) {
    const hasMedia = (editingPost.value.images && editingPost.value.images.length) || editingPost.value.voice
    if (!content && !hasMedia) {
      showToast('正文不能为空')
      return
    }
    submitting.value = true
    try {
      const response = await api.post('/plaza/post/update', {
        postId: editingPost.value.id,
        content,
        visibility: draft.visibility
      })
      if (response.ok) {
        showToast('已保存')
        const target = posts.value.find(item => item.id === editingPost.value.id)
        if (target) {
          target.content = content || null
          target.visibility = draft.visibility
          target.updatedAt = new Date().toISOString()
        }
        closeEditor()
      } else {
        const errorData = await response.json().catch(() => ({}))
        showToast(errorData.message || '保存失败')
      }
    } catch (error) {
      console.error('[广场] 编辑失败:', error)
      showToast('保存失败')
    } finally {
      submitting.value = false
    }
    return
  }

  if (!content && draft.images.length === 0 && !draft.voice) {
    showToast('正文、图片、语音至少填写一项')
    return
  }

  const formData = new FormData()
  formData.append('content', content)
  formData.append('visibility', String(draft.visibility))
  if (draft.voice) {
    const voiceFile = fileBag.get(draft.voice.id)
    if (voiceFile) formData.append('voice', voiceFile, voiceFile.name)
    formData.append('voiceDuration', String(draft.voiceDuration || 0))
  }
  draft.images.forEach(item => {
    const file = fileBag.get(item.id)
    if (file) formData.append('images', file, file.name)
  })

  submitting.value = true
  try {
    const response = await api.post('/plaza/post/publish', formData)
    if (response.ok) {
      showToast('发布成功')
      closeEditor()
      resetFeed()
      await loadPosts(true)
      if (feedRef.value) feedRef.value.scrollTop = 0
    } else {
      const errorData = await response.json().catch(() => ({}))
      showToast(errorData.message || '发布失败')
    }
  } catch (error) {
    console.error('[广场] 发布失败:', error)
    showToast('发布失败')
  } finally {
    submitting.value = false
  }
}

async function removePost(post) {
  if (!window.confirm('删除这条帖子？留言会一并删除，且无法恢复。')) return
  try {
    const response = await api.post('/plaza/post/delete', { postId: post.id })
    if (response.ok) {
      showToast('已删除')
      posts.value = posts.value.filter(item => item.id !== post.id)
      // 详情里删的：直接关掉弹窗，避免停留在一个已不存在的帖子上
      if (detail.post && detail.post.id === post.id) {
        closeDetail()
      }
    } else {
      const errorData = await response.json().catch(() => ({}))
      showToast(errorData.message || '删除失败')
    }
  } catch (error) {
    console.error('[广场] 删除失败:', error)
    showToast('删除失败')
  }
}

function openLightbox(url) {
  lightboxUrl.value = url
}
</script>

<style scoped>
.plaza {
  --p-accent: #2f6bff;
  --p-accent-dark: #2559e0;
  --p-accent-soft: #eff4ff;
  --p-bg: #f7f8fa;
  --p-panel: #ffffff;
  --p-line: #eceef3;
  --p-line-soft: #f4f5f8;
  --p-text: #1f2430;
  --p-text-2: #5b6270;
  --p-text-3: #9aa1af;
  --p-danger: #e5484d;
  --p-danger-soft: #fff1f1;

  display: flex;
  height: 100%;
  width: 100%;
  background: var(--p-bg);
  color: var(--p-text);
  font-family: 'PingFang SC', 'Microsoft YaHei', system-ui, sans-serif;
  font-size: 14px;
  overflow: hidden;
  position: relative;
}

/* ==================== 左侧边栏 ==================== */
.plaza-side {
  flex: 0 0 216px;
  width: 216px;
  background: var(--p-panel);
  border-right: 1px solid var(--p-line);
  display: flex;
  flex-direction: column;
  min-height: 0;
}

.side-tabs {
  padding: 14px 10px 8px;
  display: flex;
  flex-direction: column;
  gap: 4px;
  border-bottom: 1px solid var(--p-line-soft);
}

.side-tab {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 9px 10px;
  border: none;
  background: transparent;
  border-radius: 10px;
  cursor: pointer;
  text-align: left;
  color: var(--p-text-2);
  transition: background 0.2s ease, color 0.2s ease, transform 0.2s ease;
}

.side-tab:hover {
  background: var(--p-line-soft);
  color: var(--p-text);
}

.side-tab:active {
  transform: scale(0.985);
}

.side-tab.active {
  background: var(--p-accent-soft);
  color: var(--p-accent);
}

.side-tab-icon {
  flex: 0 0 26px;
  width: 26px;
  height: 26px;
  border-radius: 8px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--p-line-soft);
  font-size: 12px;
  transition: background 0.2s ease, color 0.2s ease;
}

.side-tab.active .side-tab-icon {
  background: #fff;
  color: var(--p-accent);
  box-shadow: 0 1px 4px rgba(47, 107, 255, 0.16);
}

.side-tab-text {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.25;
}

.side-tab-text em {
  font-style: normal;
  font-size: 13.5px;
  font-weight: 600;
}

.side-tab-text small {
  font-size: 11px;
  color: var(--p-text-3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.side-body {
  flex: 1;
  min-height: 0;
  position: relative;
  overflow: hidden;
}

.side-panel {
  height: 100%;
  display: flex;
  flex-direction: column;
  min-height: 0;
}

/* 丝滑切换：新面板右侧滑入，旧面板左侧淡出 */
.side-swap-enter-active,
.side-swap-leave-active {
  transition: opacity 0.2s ease, transform 0.24s cubic-bezier(0.22, 1, 0.36, 1);
}

.side-swap-enter-from {
  opacity: 0;
  transform: translateX(14px);
}

.side-swap-leave-to {
  opacity: 0;
  transform: translateX(-14px);
}

.side-panel-head {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px 4px;
}

.side-back {
  border: none;
  background: transparent;
  color: var(--p-text-2);
  font-size: 12px;
  cursor: pointer;
  padding: 3px 6px;
  border-radius: 6px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.side-back:hover {
  background: var(--p-line-soft);
  color: var(--p-accent);
}

.side-panel-title {
  font-size: 12px;
  color: var(--p-text-3);
}

.side-search {
  margin: 6px 12px 8px;
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 0 8px;
  height: 32px;
  background: var(--p-bg);
  border: 1px solid transparent;
  border-radius: 9px;
  transition: border-color 0.2s ease, background 0.2s ease;
}

.side-search:focus-within {
  background: #fff;
  border-color: #cddcff;
}

.side-search i {
  font-size: 11px;
  color: var(--p-text-3);
}

.side-search input {
  flex: 1;
  min-width: 0;
  border: none;
  background: transparent;
  outline: none;
  font-size: 12.5px;
  color: var(--p-text);
  font-family: inherit;
}

.side-search-clear {
  border: none;
  background: transparent;
  color: var(--p-text-3);
  cursor: pointer;
  font-size: 11px;
  padding: 2px 3px;
}

.friend-list {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 0 10px 12px;
}

.friend-list::-webkit-scrollbar {
  width: 5px;
}

.friend-list::-webkit-scrollbar-thumb {
  background: #e2e5ec;
  border-radius: 3px;
}

.friend-item {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 7px 8px;
  border: none;
  border-radius: 9px;
  background: transparent;
  cursor: pointer;
  text-align: left;
  color: var(--p-text);
  transition: background 0.18s ease;
}

.friend-item:hover {
  background: var(--p-line-soft);
}

.friend-item.active {
  background: var(--p-accent-soft);
}

.friend-avatar {
  position: relative;
  flex: 0 0 30px;
  width: 30px;
  height: 30px;
  border-radius: 9px;
  overflow: hidden;
  background: #eef1f6;
}

/* 「全部好友动态」入口：用图标代替头像，和真实好友区分开 */
.friend-avatar.all {
  background: var(--p-accent-soft);
  color: var(--p-accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
}

.friend-avatar img,
.post-avatar img,
.comment-avatar img {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.avatar-fallback {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 12px;
  font-weight: 600;
  color: var(--p-accent);
  background: var(--p-accent-soft);
}

.online-dot {
  position: absolute;
  right: -1px;
  bottom: -1px;
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: #22c55e;
  border: 1.5px solid #fff;
  z-index: 2;
}

.friend-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.3;
}

.friend-meta em {
  font-style: normal;
  font-size: 13px;
  font-weight: 600;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.friend-meta small {
  font-size: 11px;
  color: var(--p-text-3);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.side-loading,
.side-empty {
  padding: 14px 8px;
  font-size: 12px;
  color: var(--p-text-3);
  text-align: center;
}

.side-more {
  width: 100%;
  margin-top: 6px;
  padding: 7px;
  border: 1px dashed #dfe3eb;
  border-radius: 8px;
  background: #fff;
  color: var(--p-text-2);
  font-size: 12px;
  cursor: pointer;
}

.side-more:hover {
  border-color: #c6d8ff;
  color: var(--p-accent);
}

/* 说明态 */
.side-panel-tip {
  padding: 12px;
  gap: 10px;
}

.tip-card {
  background: linear-gradient(160deg, #f4f8ff 0%, #eef4ff 100%);
  border: 1px solid #e2ecff;
  border-radius: 12px;
  padding: 12px;
  color: var(--p-text-2);
}

.tip-card i {
  color: var(--p-accent);
  font-size: 14px;
  margin-bottom: 6px;
  display: block;
}

.tip-card p {
  margin: 0;
  font-size: 12px;
  line-height: 1.65;
}

.tip-list {
  list-style: none;
  margin: 0;
  padding: 4px 2px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.tip-list li {
  font-size: 11.5px;
  color: var(--p-text-3);
  display: flex;
  align-items: center;
  gap: 7px;
}

.tip-list li i {
  width: 12px;
  text-align: center;
  color: #b6c6e6;
}

/* ==================== 主区域 ==================== */
.plaza-main {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
}

.main-head {
  flex: 0 0 auto;
  padding: 14px 22px;
  background: var(--p-panel);
  border-bottom: 1px solid var(--p-line);
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
}

.head-title h1 {
  margin: 0;
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.2px;
}

.head-title p {
  margin: 3px 0 0;
  font-size: 11.5px;
  color: var(--p-text-3);
}

.head-tools {
  display: flex;
  align-items: center;
  gap: 10px;
}

.head-search {
  display: flex;
  align-items: center;
  gap: 7px;
  height: 34px;
  padding: 0 10px;
  width: 230px;
  background: var(--p-bg);
  border: 1px solid transparent;
  border-radius: 10px;
  transition: border-color 0.2s ease, background 0.2s ease;
}

.head-search:focus-within {
  background: #fff;
  border-color: #cddcff;
}

.head-search i {
  font-size: 12px;
  color: var(--p-text-3);
}

.head-search input {
  flex: 1;
  min-width: 0;
  border: none;
  outline: none;
  background: transparent;
  font-size: 13px;
  color: var(--p-text);
  font-family: inherit;
}

.head-search-clear {
  border: none;
  background: transparent;
  color: var(--p-text-3);
  cursor: pointer;
  font-size: 11px;
}

.btn-publish {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 34px;
  padding: 0 15px;
  border: none;
  border-radius: 10px;
  background: var(--p-accent);
  color: #fff;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  cursor: pointer;
  box-shadow: 0 4px 12px rgba(47, 107, 255, 0.24);
  transition: background 0.2s ease, transform 0.16s ease, box-shadow 0.2s ease;
}

.btn-publish:hover {
  background: var(--p-accent-dark);
  box-shadow: 0 6px 16px rgba(47, 107, 255, 0.3);
}

.btn-publish:active {
  transform: scale(0.97);
}

.main-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  scroll-behavior: smooth;
}

.main-body::-webkit-scrollbar {
  width: 7px;
}

.main-body::-webkit-scrollbar-thumb {
  background: #dfe3ea;
  border-radius: 4px;
}

.feed {
  max-width: 720px;
  margin: 0 auto;
  padding: 16px 22px 30px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

/* ==================== 帖子卡片 ==================== */
.post-card {
  background: var(--p-panel);
  border: 1px solid var(--p-line-soft);
  border-radius: 14px;
  padding: 16px 18px 12px;
  cursor: pointer;
  transition: border-color 0.2s ease, box-shadow 0.24s ease, transform 0.2s ease;
  animation: card-in 0.26s ease both;
}

.post-card:hover {
  border-color: #dde6f8;
  box-shadow: 0 8px 24px rgba(31, 45, 76, 0.07);
  transform: translateY(-1px);
}

@keyframes card-in {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}

.post-head {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}

.post-avatar {
  position: relative;
  flex: 0 0 40px;
  width: 40px;
  height: 40px;
  border-radius: 12px;
  overflow: hidden;
  background: #eef1f6;
}

.post-avatar .avatar-fallback {
  font-size: 15px;
}

.post-who {
  flex: 1;
  min-width: 0;
}

.post-name {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.post-name strong {
  font-size: 14px;
  font-weight: 600;
}

.post-account {
  font-size: 11.5px;
  color: var(--p-text-3);
}

.badge-visibility {
  font-size: 10.5px;
  padding: 1px 6px;
  border-radius: 5px;
  background: #f1f3f7;
  color: var(--p-text-2);
}

.badge-visibility.v1 {
  background: #eef7ee;
  color: #2f8f4e;
}

.badge-visibility.v2 {
  background: #eef4ff;
  color: var(--p-accent);
}

.badge-visibility.v3 {
  background: #fdf0f0;
  color: var(--p-danger);
}

.post-time {
  display: flex;
  align-items: center;
  gap: 6px;
  margin-top: 3px;
  font-size: 11.5px;
  color: var(--p-text-3);
  flex-wrap: wrap;
}

.ip-region i,
.comment-ip i {
  margin-right: 3px;
  font-size: 10px;
}

.edited-flag {
  color: #c2c8d4;
}

.post-ops {
  display: flex;
  gap: 2px;
}

.icon-btn {
  width: 28px;
  height: 28px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--p-text-3);
  cursor: pointer;
  font-size: 12px;
  transition: background 0.18s ease, color 0.18s ease;
}

.icon-btn:hover {
  background: var(--p-line-soft);
  color: var(--p-accent);
}

.icon-btn.danger:hover {
  background: var(--p-danger-soft);
  color: var(--p-danger);
}

.post-text {
  margin: 10px 0 0;
  padding-left: 50px;
}

.post-text p {
  margin: 0;
  font-size: 14px;
  line-height: 1.72;
  white-space: pre-wrap;
  word-break: break-word;
  color: var(--p-text);
}

.post-text p.clamp {
  display: -webkit-box;
  -webkit-line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.text-toggle {
  margin-top: 4px;
  border: none;
  background: transparent;
  color: var(--p-accent);
  font-size: 12.5px;
  cursor: pointer;
  padding: 0;
}

.post-grid {
  margin: 10px 0 0;
  padding-left: 50px;
  display: grid;
  gap: 5px;
  max-width: 440px;
}

.post-grid.grid-1 {
  grid-template-columns: 1fr;
  max-width: 260px;
}

.post-grid.grid-2 {
  grid-template-columns: repeat(2, 1fr);
}

.post-grid.grid-3 {
  grid-template-columns: repeat(3, 1fr);
}

.grid-cell {
  padding: 0;
  border: none;
  background: #eef1f6;
  border-radius: 8px;
  overflow: hidden;
  cursor: pointer;
  aspect-ratio: 1;
  display: block;
  width: 100%;
}

.post-grid.grid-1 .grid-cell {
  aspect-ratio: auto;
  max-height: 300px;
}

.grid-cell img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  transition: transform 0.25s ease;
}

.grid-cell:hover img {
  transform: scale(1.03);
}

.post-voice {
  margin: 10px 0 0;
  padding-left: 50px;
  display: flex;
  align-items: center;
  gap: 9px;
  color: var(--p-accent);
}

.post-voice i {
  font-size: 14px;
}

.voice-audio {
  flex: 1;
  max-width: 320px;
  height: 34px;
}

.post-voice span {
  font-size: 12px;
  color: var(--p-text-3);
}

.post-foot {
  margin-top: 10px;
  padding-left: 50px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.foot-hint {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 26px;
  padding: 0 9px;
  border-radius: 8px;
  background: #f6f8fc;
  color: var(--p-text-2);
  font-size: 12.5px;
}

.foot-hint i {
  font-size: 12px;
  color: #9fb3d9;
}

.foot-more {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 12px;
  color: var(--p-text-3);
  opacity: 0;
  transition: opacity 0.2s ease, color 0.2s ease, transform 0.2s ease;
}

.foot-more i {
  font-size: 10px;
}

.post-card:hover .foot-more {
  opacity: 1;
  color: var(--p-accent);
  transform: translateX(2px);
}

/* ==================== 留言（只在详情弹窗里出现） ==================== */
.comment-loading {
  font-size: 12px;
  color: var(--p-text-3);
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 6px 0;
}

.comment-item {
  display: flex;
  gap: 8px;
  padding: 6px 0;
}

.comment-avatar {
  position: relative;
  flex: 0 0 26px;
  width: 26px;
  height: 26px;
  border-radius: 8px;
  overflow: hidden;
  background: #eef1f6;
}

.comment-avatar .avatar-fallback {
  font-size: 11px;
}

.comment-body {
  flex: 1;
  min-width: 0;
}

.comment-top {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.comment-top strong {
  font-size: 12.5px;
  font-weight: 600;
  color: var(--p-accent);
}

.comment-ip,
.comment-time {
  font-size: 11px;
  color: var(--p-text-3);
}

.comment-text {
  margin: 2px 0 0;
  font-size: 13px;
  line-height: 1.6;
  color: var(--p-text);
  white-space: pre-wrap;
  word-break: break-word;
}

.comment-empty {
  padding: 6px 2px;
  font-size: 12px;
  color: var(--p-text-3);
}

.comment-more {
  margin: 4px 0 2px;
  border: none;
  background: transparent;
  color: var(--p-accent);
  font-size: 12px;
  cursor: pointer;
  padding: 0;
}

.comment-avatar.mine {
  flex: 0 0 26px;
  width: 26px;
  height: 26px;
}
.comment-input {
  flex: 1;
  min-width: 0;
  height: 30px;
  padding: 0 10px;
  border: 1px solid var(--p-line);
  border-radius: 8px;
  background: #fff;
  font-size: 12.5px;
  font-family: inherit;
  color: var(--p-text);
  outline: none;
  transition: border-color 0.18s ease;
}

.comment-input:focus {
  border-color: #b9cdff;
}

.comment-send {
  height: 30px;
  padding: 0 12px;
  border: none;
  border-radius: 8px;
  background: var(--p-accent);
  color: #fff;
  font-size: 12.5px;
  font-family: inherit;
  cursor: pointer;
  transition: background 0.18s ease, opacity 0.18s ease;
}

.comment-send:disabled {
  opacity: 0.45;
  cursor: not-allowed;
}

/* ==================== 状态与加载 ==================== */
.state-box {
  background: var(--p-panel);
  border: 1px solid var(--p-line-soft);
  border-radius: 14px;
  padding: 48px 24px;
  text-align: center;
  color: var(--p-text-2);
}

.empty-icon {
  width: 52px;
  height: 52px;
  margin: 0 auto 12px;
  border-radius: 16px;
  background: var(--p-accent-soft);
  color: var(--p-accent);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 20px;
}

.empty-title {
  margin: 0 0 4px;
  font-size: 14px;
  font-weight: 600;
  color: var(--p-text);
}

.empty-sub {
  margin: 0 0 16px;
  font-size: 12.5px;
  color: var(--p-text-3);
}

.state-box .btn-publish {
  margin: 0 auto;
}

.feed-foot {
  padding: 8px 0 4px;
  text-align: center;
}

.load-more {
  height: 34px;
  padding: 0 20px;
  border: 1px solid var(--p-line);
  border-radius: 10px;
  background: #fff;
  color: var(--p-text-2);
  font-size: 13px;
  font-family: inherit;
  cursor: pointer;
  transition: border-color 0.18s ease, color 0.18s ease;
}

.load-more:hover:not(:disabled) {
  border-color: #c6d8ff;
  color: var(--p-accent);
}

.feed-end {
  font-size: 12px;
  color: #c2c8d4;
}

.spinner {
  display: inline-block;
  width: 13px;
  height: 13px;
  border: 2px solid #dbe3f5;
  border-top-color: var(--p-accent);
  border-radius: 50%;
  animation: spin 0.7s linear infinite;
  vertical-align: -2px;
}

.spinner.big {
  width: 24px;
  height: 24px;
  margin-bottom: 10px;
}

@keyframes spin {
  to { transform: rotate(360deg); }
}

/* ==================== 帖子详情弹窗（留言唯一入口） ==================== */
.mask.editor-mask {
  z-index: 60;
}

.detail {
  width: 92%;
  max-width: 600px;
  max-height: 88%;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 24px 60px rgba(15, 23, 42, 0.2);
  display: flex;
  flex-direction: column;
  overflow: hidden;
  transform: translateY(10px) scale(0.985);
  opacity: 0;
  transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.2s ease;
}

.mask.show .detail {
  transform: translateY(0) scale(1);
  opacity: 1;
}

.detail-head {
  flex: 0 0 auto;
  padding: 14px 18px;
  border-bottom: 1px solid var(--p-line-soft);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.detail-head h2 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
}

.detail-head-ops {
  display: flex;
  align-items: center;
  gap: 2px;
}

.detail-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 16px 18px 18px;
}

.detail-body::-webkit-scrollbar {
  width: 6px;
}

.detail-body::-webkit-scrollbar-thumb {
  background: #e2e5ec;
  border-radius: 3px;
}

.detail-text {
  margin-top: 12px;
  font-size: 14px;
  line-height: 1.75;
  white-space: pre-wrap;
  word-break: break-word;
  color: var(--p-text);
}

.detail-grid {
  padding-left: 0;
  margin-top: 12px;
  max-width: 100%;
}

.detail-voice {
  padding-left: 0;
  margin-top: 12px;
}

.detail-divider {
  margin: 18px 0 8px;
  padding-top: 14px;
  border-top: 1px solid var(--p-line-soft);
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 12.5px;
  color: var(--p-text-3);
}

.detail-divider span {
  min-width: 20px;
  padding: 1px 6px;
  border-radius: 6px;
  background: var(--p-accent-soft);
  color: var(--p-accent);
  font-size: 11.5px;
  text-align: center;
}

.detail-foot {
  flex: 0 0 auto;
  padding: 12px 16px;
  border-top: 1px solid var(--p-line-soft);
  background: #fff;
  display: flex;
  align-items: center;
  gap: 8px;
}

.detail-foot .comment-avatar.mine {
  flex: 0 0 26px;
  width: 26px;
  height: 26px;
}

.detail-foot .comment-input {
  height: 34px;
}

.detail-foot .comment-send {
  height: 34px;
  padding: 0 16px;
}

/* ==================== 发帖弹窗 ==================== */
.mask {
  position: absolute;
  inset: 0;
  z-index: 50;
  background: rgba(31, 36, 48, 0.28);
  backdrop-filter: blur(2px);
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: 0;
  visibility: hidden;
  transition: opacity 0.2s ease, visibility 0.2s;
}

.mask.show {
  opacity: 1;
  visibility: visible;
}

.editor {
  width: 92%;
  max-width: 560px;
  max-height: 86%;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 24px 60px rgba(15, 23, 42, 0.2);
  display: flex;
  flex-direction: column;
  transform: translateY(10px) scale(0.985);
  opacity: 0;
  transition: transform 0.24s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.2s ease;
}

.mask.show .editor {
  transform: translateY(0) scale(1);
  opacity: 1;
}

.editor-head {
  padding: 15px 18px;
  border-bottom: 1px solid var(--p-line-soft);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.editor-head h2 {
  margin: 0;
  font-size: 15px;
  font-weight: 600;
}

.editor-close {
  width: 28px;
  height: 28px;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: var(--p-text-3);
  cursor: pointer;
}

.editor-close:hover {
  background: var(--p-line-soft);
  color: var(--p-text);
}

.editor-body {
  padding: 16px 18px;
  overflow-y: auto;
  flex: 1;
  min-height: 0;
}

.editor-text {
  width: 100%;
  min-height: 110px;
  padding: 11px 12px;
  border: 1px solid var(--p-line);
  border-radius: 10px;
  resize: vertical;
  font-size: 14px;
  line-height: 1.7;
  font-family: inherit;
  color: var(--p-text);
  background: #fbfcfe;
  outline: none;
  box-sizing: border-box;
  transition: border-color 0.18s ease, background 0.18s ease;
}

.editor-text:focus {
  border-color: #b9cdff;
  background: #fff;
}

.editor-visibility {
  margin-top: 14px;
}

.field-label {
  display: block;
  font-size: 12px;
  color: var(--p-text-3);
  margin-bottom: 7px;
}

.vis-group {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.vis-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 30px;
  padding: 0 12px;
  border: 1px solid var(--p-line);
  border-radius: 8px;
  background: #fff;
  color: var(--p-text-2);
  font-size: 12.5px;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.18s ease;
}

.vis-chip:hover {
  border-color: #cddcff;
  color: var(--p-accent);
}

.vis-chip.active {
  background: var(--p-accent-soft);
  border-color: #cddcff;
  color: var(--p-accent);
  font-weight: 600;
}

.editor-media {
  margin-top: 16px;
}

.editor-readonly-media {
  margin-top: 14px;
}

.picker-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
}

.picker-cell {
  position: relative;
  aspect-ratio: 1;
  border-radius: 9px;
  overflow: hidden;
  background: #eef1f6;
}

.picker-cell img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.picker-remove {
  position: absolute;
  top: 3px;
  right: 3px;
  width: 19px;
  height: 19px;
  border: none;
  border-radius: 50%;
  background: rgba(31, 36, 48, 0.55);
  color: #fff;
  font-size: 10px;
  cursor: pointer;
}

.picker-add {
  aspect-ratio: 1;
  border: 1px dashed #d4dae6;
  border-radius: 9px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 3px;
  color: var(--p-text-3);
  font-size: 11px;
  cursor: pointer;
  transition: border-color 0.18s ease, color 0.18s ease;
}

.picker-add i {
  font-size: 14px;
}

.picker-add:hover {
  border-color: #b9cdff;
  color: var(--p-accent);
}

.picker-add.disabled,
.voice-file.disabled {
  opacity: 0.5;
  cursor: not-allowed;
  pointer-events: none;
}

.picker-add input,
.voice-file input {
  display: none;
}

.voice-row {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-wrap: wrap;
}

.voice-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 13px;
  border: 1px solid var(--p-line);
  border-radius: 9px;
  background: #fff;
  color: var(--p-text-2);
  font-size: 12.5px;
  font-family: inherit;
  cursor: pointer;
  transition: all 0.18s ease;
}

.voice-btn:hover:not(:disabled) {
  border-color: #cddcff;
  color: var(--p-accent);
}

.voice-btn.recording {
  background: var(--p-danger-soft);
  border-color: #f7cdcd;
  color: var(--p-danger);
}

.voice-btn:disabled {
  opacity: 0.5;
  cursor: not-allowed;
}

.voice-file {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 32px;
  padding: 0 13px;
  border: 1px solid var(--p-line);
  border-radius: 9px;
  color: var(--p-text-2);
  font-size: 12.5px;
  cursor: pointer;
}

.voice-file:hover {
  border-color: #cddcff;
  color: var(--p-accent);
}

.voice-duration {
  font-size: 12px;
  color: var(--p-text-3);
}

.voice-remove {
  width: 30px;
  height: 30px;
  border: 1px solid var(--p-line);
  border-radius: 8px;
  background: #fff;
  color: var(--p-danger);
  cursor: pointer;
}

.editor-foot {
  padding: 12px 18px;
  border-top: 1px solid var(--p-line-soft);
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.editor-count {
  font-size: 11.5px;
  color: var(--p-text-3);
}

.editor-actions {
  display: flex;
  gap: 9px;
}

.btn-ghost,
.btn-primary {
  height: 34px;
  padding: 0 16px;
  border-radius: 9px;
  font-size: 13px;
  font-family: inherit;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  transition: all 0.18s ease;
}

.btn-ghost {
  border: 1px solid var(--p-line);
  background: #fff;
  color: var(--p-text-2);
}

.btn-ghost:hover {
  background: var(--p-line-soft);
}

.btn-primary {
  border: none;
  background: var(--p-accent);
  color: #fff;
  font-weight: 600;
}

.btn-primary:hover:not(:disabled) {
  background: var(--p-accent-dark);
}

.btn-primary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.btn-primary .spinner {
  border-color: rgba(255, 255, 255, 0.4);
  border-top-color: #fff;
}

/* ==================== Toast ==================== */
.toast {
  position: absolute;
  left: 50%;
  bottom: 26px;
  transform: translateX(-50%) translateY(8px);
  padding: 9px 18px;
  border-radius: 9px;
  background: rgba(31, 36, 48, 0.92);
  color: #fff;
  font-size: 12.5px;
  opacity: 0;
  pointer-events: none;
  transition: opacity 0.2s ease, transform 0.24s ease;
  z-index: 300;
}

.toast.show {
  opacity: 1;
  transform: translateX(-50%) translateY(0);
}

/* ==================== 窄屏 ==================== */
@media (max-width: 980px) {
  .plaza-side {
    flex: 0 0 180px;
    width: 180px;
  }

  .head-search {
    width: 170px;
  }
}

@media (max-width: 760px) {
  .plaza-side {
    display: none;
  }

  .post-text,
  .post-grid,
  .post-voice,
  .post-foot {
    padding-left: 0;
  }

  .feed {
    padding: 12px 12px 24px;
  }
}

@media (prefers-reduced-motion: reduce) {
  .side-swap-enter-active,
  .side-swap-leave-active,
  .post-card,
  .editor,
  .mask,
  .toast {
    transition-duration: 0.01ms !important;
    animation-duration: 0.01ms !important;
  }
}
</style>
