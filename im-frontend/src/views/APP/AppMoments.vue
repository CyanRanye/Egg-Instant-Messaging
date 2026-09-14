<template>
  <div class="ap-moments">
  <!-- 好友筛选 -->
  <div class="ap-moments-filter">
      <div
        class="ap-filter-item"
        :class="{ active: selectedFriend === 'all' }"
        @click="selectFriend('all')"
      >全部动态</div>
      <div
        class="ap-filter-item"
        :class="{ active: selectedFriend === currentUser }"
        @click="selectFriend(currentUser)"
      >我的动态</div>
      <div
        v-for="friend in friendsList"
        :key="friend"
        class="ap-filter-item"
        :class="{ active: selectedFriend === friend }"
        @click="selectFriend(friend)"
      >{{ friend }}</div>
    </div>

    <!-- 动态列表 -->
    <div class="ap-moments-scroll">
      <div v-if="loading" class="ap-moments-loading">
        <span class="spinner"></span> 加载中…
      </div>

      <div v-else-if="posts.length === 0" class="ap-moments-empty">
        <i class="fas fa-camera ap-moments-empty-icon"></i>
        <p class="ap-moments-empty-text">暂无好友动态</p>
        <button class="ap-moments-empty-btn" @click="openPublish">
          <i class="fas fa-plus"></i> 发布第一条动态
        </button>
      </div>

      <div
        v-for="post in posts"
        :key="post.id"
        class="ap-post"
      >
        <div class="ap-post-head">
          <img
            v-if="getAvatarUrl(post)"
            class="ap-post-avatar"
            :src="getAvatarUrl(post)"
            alt="头像"
          />
          <div v-else class="ap-post-avatar ap-post-avatar-letter">{{ getInitial(post.username) }}</div>
          <div class="ap-post-user">
            <div class="ap-post-name">{{ post.username }}</div>
            <div class="ap-post-date">{{ formatPostDate(post.createdAt) }}</div>
          </div>
        </div>

        <div class="ap-post-content">
          <template v-if="shouldTruncate(post.content)">
            <div v-if="!post._expanded" class="ap-post-text-clamp">{{ post.content }}</div>
            <div v-else class="ap-post-text-full">{{ post.content }}</div>
            <span v-if="!post._expanded" class="ap-post-more" @click="post._expanded = true">展开全文</span>
          </template>
          <template v-else>
            <div class="ap-post-text">{{ post.content || '[无文字内容]' }}</div>
          </template>
        </div>

        <div v-if="post.images && post.images.length > 0" class="ap-post-imgs" :class="'is-' + Math.min(post.images.length, 3)">
          <img
            v-for="(image, idx) in post.images"
            :key="idx"
            class="ap-post-img"
            :src="getImageUrl(image)"
            alt="动态图片"
            @click="viewImage(getImageUrl(image))"
          />
        </div>

        <div class="ap-post-actions">
          <button class="ap-action" :class="{ liked: post.liked }" @click="likePost(post)">
            <i class="fas fa-heart"></i><span>{{ post.likes || 0 }}</span>
          </button>
          <button class="ap-action" @click="toggleComments(post)">
            <i class="fas fa-comment-dots"></i><span>{{ (post.comments || []).length }}</span>
          </button>
          <button class="ap-action" @click="openDetail(post)">
            <i class="fas fa-eye"></i>
          </button>
          <button v-if="post.username === currentUser" class="ap-action ap-del" @click="deletePost(post.id)">
            <i class="fas fa-trash"></i>
          </button>
        </div>

        <!-- 评论区 -->
        <div v-if="expandedComments[post.id]" class="ap-cmt">
          <div v-for="(comment, cIdx) in post.comments || []" :key="cIdx" class="ap-cmt-item">
            <span class="ap-cmt-name">{{ comment.username }}</span>
            <span class="ap-cmt-text">：{{ comment.content }}</span>
          </div>
          <div class="ap-cmt-form">
            <input
              v-model="commentInputs[post.id]"
              class="ap-cmt-input"
              type="text"
              placeholder="评论…"
              @keydown.enter="submitComment(post.id)"
            />
            <button class="ap-cmt-btn" @click="submitComment(post.id)">发送</button>
          </div>
        </div>
      </div>
    </div>

    <!-- 悬浮发布按钮 -->
    <button class="ap-moments-fab" @click="openPublish" aria-label="发布动态">
      <i class="fas fa-pen-square"></i>
    </button>

    <!-- 发布弹层 -->
    <div v-if="showPublish" class="ap-mask" @click.self="closePublish">
      <div class="ap-sheet">
        <div class="ap-sheet-head">
          <span class="ap-sheet-title">发布动态</span>
          <button class="ap-sheet-close" @click="closePublish">&times;</button>
        </div>
        <div class="ap-sheet-body">
          <textarea
            v-model="publishContent"
            class="ap-pub-text"
            placeholder="分享你的想法…"
          ></textarea>
          <div class="ap-pub-imgs" v-if="imagePreviews.length > 0">
            <div v-for="(preview, idx) in imagePreviews" :key="idx" class="ap-pub-img">
              <img :src="preview" alt="预览" />
              <button class="ap-pub-img-del" @click="removeImage(idx)">&times;</button>
            </div>
          </div>
          <label class="ap-pub-add">
            <i class="fas fa-image"></i>
            添加图片
            <input
              ref="imageInputRef"
              type="file"
              accept="image/*"
              multiple
              style="display: none"
              @change="handleImageUpload"
            />
          </label>
        </div>
        <div class="ap-sheet-foot">
          <button class="ap-sheet-cancel" @click="closePublish">取消</button>
          <button class="ap-sheet-ok" :disabled="publishLoading" @click="submitPost">
            {{ publishLoading ? '发布中…' : '发布' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 详情弹层 -->
    <div v-if="detailPost" class="ap-mask" @click.self="detailPost = null">
      <div class="ap-sheet ap-detail">
        <div class="ap-sheet-head">
          <span class="ap-sheet-title">动态详情</span>
          <button class="ap-sheet-close" @click="detailPost = null">&times;</button>
        </div>
        <div class="ap-detail-body" v-if="detailPost">
          <div class="ap-post-head">
            <img v-if="getAvatarUrl(detailPost)" class="ap-post-avatar" :src="getAvatarUrl(detailPost)" alt="头像" />
            <div v-else class="ap-post-avatar ap-post-avatar-letter">{{ getInitial(detailPost.username) }}</div>
            <div class="ap-post-user">
              <div class="ap-post-name">{{ detailPost.username }}</div>
              <div class="ap-post-date">{{ formatPostDate(detailPost.createdAt) }}</div>
            </div>
          </div>
          <div class="ap-detail-content">{{ detailPost.content || '[无文字内容]' }}</div>
          <div v-if="detailPost.images && detailPost.images.length > 0" class="ap-post-imgs is-3">
            <img
              v-for="(image, idx) in detailPost.images"
              :key="idx"
              class="ap-post-img"
              :src="getImageUrl(image)"
              alt="动态图片"
              @click="viewImage(getImageUrl(image))"
            />
          </div>
          <div class="ap-detail-cmts">
            <div v-if="(detailPost.comments || []).length > 0">
              <div v-for="(comment, cIdx) in detailPost.comments" :key="cIdx" class="ap-cmt-item">
                <span class="ap-cmt-name">{{ comment.username }}</span>
                <span class="ap-cmt-text">：{{ comment.content }}</span>
              </div>
            </div>
            <p v-else class="ap-detail-no-cmt">暂无评论</p>
          </div>
          <div class="ap-cmt-form">
            <input
              v-model="detailCommentInput"
              class="ap-cmt-input"
              type="text"
              placeholder="评论…"
              @keydown.enter="submitDetailComment"
            />
            <button class="ap-cmt-btn" @click="submitDetailComment">发送</button>
          </div>
        </div>
      </div>
    </div>

    <!-- 图片查看 -->
    <div v-if="imageUrl" class="ap-image-modal" @click="imageUrl = null">
      <img :src="imageUrl" alt="预览" class="ap-image-modal-img" />
    </div>

    <!-- 轻提示 -->
    <transition name="toast">
      <div v-if="toastText" class="ap-toast">{{ toastText }}</div>
    </transition>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted, onUnmounted } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'
import { assetUrl, avatarUrl } from '@/js/common/app-asset.js'

const currentUser = ref('')
const friendsList = ref([])
const selectedFriend = ref('all')
const posts = ref([])
const loading = ref(true)

const showPublish = ref(false)
const publishContent = ref('')
const publishLoading = ref(false)
const imageFiles = ref([])
const imagePreviews = ref([])
const imageInputRef = ref(null)

const detailPost = ref(null)
const detailCommentInput = ref('')

const imageUrl = ref('')
const toastText = ref('')
const expandedComments = reactive({})
const commentInputs = reactive({})

let toastTimer = null

onMounted(async () => {
  if (!getAccessToken()) {
    showToast('请先登录')
    loading.value = false
    return
  }
  try {
    const res = await api.get('/profile')
    if (res.ok) {
      const profile = await res.json()
      currentUser.value = profile.username
      friendsList.value = (profile.contacts || '').split(',').filter((f) => f.trim() !== '')
    }
    await loadPosts()
  } catch (e) {
    console.error('[AppMoments] 初始化失败:', e)
    loading.value = false
  }
})

onUnmounted(() => {
  if (toastTimer) clearTimeout(toastTimer)
})

async function loadPosts() {
  loading.value = true
  try {
    let url = '/pyq/posts'
    if (selectedFriend.value !== 'all') {
      url = `/pyq/posts?username=${encodeURIComponent(selectedFriend.value)}`
    }
    const res = await api.get(url)
    if (res.ok) {
      const data = await res.json()
      posts.value = (Array.isArray(data) ? data : []).map((p) => ({ ...p, _expanded: false }))
    } else {
      posts.value = []
    }
  } catch (e) {
    console.error('[AppMoments] 获取动态失败:', e)
    posts.value = []
  } finally {
    loading.value = false
  }
}

function selectFriend(friend) {
  if (selectedFriend.value === friend) return
  selectedFriend.value = friend
  loadPosts()
}

/* ============================ 展示工具 ============================ */
function getAvatarUrl(post) {
  return avatarUrl(post.avatar || '')
}

function getImageUrl(image) {
  return assetUrl(`uploads/pyq/${image}`)
}

function getInitial(username) {
  return username ? username.charAt(0).toUpperCase() : '?'
}

function shouldTruncate(content) {
  if (!content) return false
  return content.length > 100 || content.split('\n').length > 3
}

function formatPostDate(dateString) {
  const postDate = new Date(dateString)
  if (Number.isNaN(postDate.getTime())) return ''
  const diff = Math.floor((Date.now() - postDate.getTime()) / 1000)
  if (diff < 60) return `${diff}秒前`
  if (diff < 3600) return `${Math.floor(diff / 60)}分钟前`
  if (diff < 86400) return `${Math.floor(diff / 3600)}小时前`
  if (diff < 604800) return `${Math.floor(diff / 86400)}天前`
  const d = new Date(postDate)
  return `${d.getFullYear()}-${d.getMonth() + 1}-${d.getDate()}`
}

/* ============================ 发布 ============================ */
function openPublish() {
  publishContent.value = ''
  imageFiles.value = []
  imagePreviews.value = []
  if (imageInputRef.value) imageInputRef.value.value = ''
  showPublish.value = true
}

function closePublish() {
  showPublish.value = false
}

function handleImageUpload(event) {
  const files = Array.from(event.target.files || [])
  if (files.length > 9) {
    showToast('最多只能上传9张图片')
    return
  }
  imageFiles.value = []
  imagePreviews.value = []
  files.forEach((file) => {
    if (!file.type.startsWith('image/')) {
      showToast('只能上传图片文件')
      return
    }
    imageFiles.value.push(file)
    const reader = new FileReader()
    reader.onload = (e) => imagePreviews.value.push(e.target.result)
    reader.readAsDataURL(file)
  })
}

function removeImage(idx) {
  imagePreviews.value.splice(idx, 1)
  imageFiles.value.splice(idx, 1)
}

async function submitPost() {
  const content = publishContent.value.trim()
  if (!content && imageFiles.value.length === 0) {
    showToast('内容或图片不能为空')
    return
  }
  publishLoading.value = true
  const formData = new FormData()
  formData.append('content', content)
  imageFiles.value.forEach((file) => formData.append('images', file))
  try {
    const res = await api.post('/pyq/post', formData)
    if (res.ok) {
      showToast('发布成功')
      closePublish()
      await loadPosts()
    } else {
      showToast('发布失败')
    }
  } catch (e) {
    console.error('[AppMoments] 发布失败:', e)
    showToast('发布失败')
  } finally {
    publishLoading.value = false
  }
}

/* ============================ 点赞 / 评论 / 删除 ============================ */
async function likePost(post) {
  try {
    const res = await api.post(`/pyq/like/${post.id}`)
    if (res.ok) await loadPosts()
  } catch (e) {
    console.error('[AppMoments] 点赞失败:', e)
  }
}

function toggleComments(post) {
  expandedComments[post.id] = !expandedComments[post.id]
}

async function submitComment(postId) {
  const content = (commentInputs[postId] || '').trim()
  if (!content) {
    showToast('评论内容不能为空')
    return
  }
  try {
    const res = await api.post(`/pyq/comment/${postId}`, { content })
    if (res.ok) {
      commentInputs[postId] = ''
      await loadPosts()
    } else {
      showToast('评论失败')
    }
  } catch (e) {
    console.error('[AppMoments] 评论失败:', e)
    showToast('评论失败')
  }
}

async function deletePost(postId) {
  if (!window.confirm('确定要删除这条动态吗？')) return
  try {
    const res = await api.post(`/pyq/post/${postId}`)
    if (res.ok) {
      showToast('删除成功')
      await loadPosts()
    } else {
      const data = await res.json().catch(() => ({}))
      showToast(data.message || '删除失败')
    }
  } catch (e) {
    console.error('[AppMoments] 删除失败:', e)
    showToast('删除失败')
  }
}

/* ============================ 详情 ============================ */
async function openDetail(post) {
  detailPost.value = post
  detailCommentInput.value = ''
}

async function submitDetailComment() {
  const content = detailCommentInput.value.trim()
  if (!content) {
    showToast('评论内容不能为空')
    return
  }
  if (!detailPost.value || !detailPost.value.id) {
    showToast('无法识别当前帖子')
    return
  }
  try {
    const res = await api.post(`/pyq/comment/${detailPost.value.id}`, { content })
    if (res.ok) {
      detailCommentInput.value = ''
      showToast('评论成功')
      const postRes = await api.get(`/pyq/post/${detailPost.value.id}`)
      if (postRes.ok) {
        const post = await postRes.json()
        detailPost.value = { ...post, _expanded: false }
        detailPost.value.comments = post.comments || []
      }
      await loadPosts()
    } else {
      showToast('评论失败')
    }
  } catch (e) {
    console.error('[AppMoments] 评论失败:', e)
    showToast('评论失败')
  }
}

/* ============================ 图片 / 提示 ============================ */
function viewImage(url) {
  imageUrl.value = url
}

function showToast(message) {
  toastText.value = message
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toastText.value = ''
  }, 2200)
}
</script>

<style scoped>
.ap-moments {
  /* 作为 AppMain 主 Tab 渲染：撑满内容区（头部与底部导航由框架保留） */
  position: relative;
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  background: #eef1f5;
  overflow: hidden;
}

/* ============================ 好友筛选 ============================ */
.ap-moments-filter {
  flex: 0 0 auto;
  display: flex;
  gap: 8px;
  overflow-x: auto;
  padding: 8px 12px;
  background: #fff;
  border-bottom: 1px solid #eef2f7;
  -webkit-overflow-scrolling: touch;
  scrollbar-width: none;
}
.ap-moments-filter::-webkit-scrollbar { display: none; }
.ap-filter-item {
  flex: 0 0 auto;
  padding: 5px 14px;
  border-radius: 999px;
  background: #f1f5f9;
  color: #64748b;
  font-size: 13px;
  cursor: pointer;
  white-space: nowrap;
}
.ap-filter-item.active {
  background: #e7f7ef;
  color: #07c160;
  font-weight: 600;
}

/* ============================ 动态列表 ============================ */
.ap-moments-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  -webkit-overflow-scrolling: touch;
  padding: 10px 12px;
  padding-bottom: 20px;
}

/* 悬浮发布按钮 */
.ap-moments-fab {
  position: absolute;
  right: 18px;
  bottom: 24px;
  width: 52px;
  height: 52px;
  border: none;
  border-radius: 50%;
  background: #07c160;
  color: #fff;
  font-size: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
  cursor: pointer;
  box-shadow: 0 4px 14px rgba(7, 193, 96, 0.4);
  z-index: 20;
}
.ap-moments-fab:active { transform: scale(0.94); }
.ap-moments-loading {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  padding: 40px 0;
  color: #94a3b8;
  font-size: 13px;
}
.spinner {
  width: 18px;
  height: 18px;
  border-radius: 50%;
  border: 2px solid #dbeafe;
  border-top-color: #07c160;
  animation: apSpin 0.8s linear infinite;
}
@keyframes apSpin { to { transform: rotate(360deg); } }

.ap-moments-empty {
  padding: 60px 20px;
  text-align: center;
  color: #94a3b8;
}
.ap-moments-empty-icon { font-size: 44px; color: #cbd5e1; margin-bottom: 12px; }
.ap-moments-empty-text { font-size: 14px; margin-bottom: 20px; }
.ap-moments-empty-btn {
  border: none;
  background: #07c160;
  color: #fff;
  font-size: 14px;
  padding: 9px 18px;
  border-radius: 999px;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}
.ap-moments-empty-btn:active { opacity: 0.85; }

.ap-post {
  background: #fff;
  border-radius: 12px;
  padding: 12px 14px;
  margin-bottom: 10px;
  box-shadow: 0 1px 4px rgba(15, 23, 42, 0.05);
}
.ap-post-head {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}
.ap-post-avatar {
  width: 40px;
  height: 40px;
  flex: 0 0 40px;
  border-radius: 50%;
  object-fit: cover;
  background: linear-gradient(135deg, #07c160, #059669);
}
.ap-post-avatar-letter {
  display: flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  font-weight: 700;
  font-size: 17px;
}
.ap-post-user { min-width: 0; }
.ap-post-name {
  font-size: 15px;
  font-weight: 600;
  color: #1f2937;
}
.ap-post-date { font-size: 12px; color: #94a3b8; margin-top: 2px; }

.ap-post-content {
  font-size: 15px;
  line-height: 1.6;
  color: #1f2937;
  white-space: pre-wrap;
  word-break: break-word;
  margin-bottom: 8px;
}
.ap-post-text-clamp {
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}
.ap-post-text-full { white-space: pre-wrap; }
.ap-post-more {
  color: #07c160;
  font-size: 13px;
  cursor: pointer;
}

.ap-post-imgs {
  display: grid;
  gap: 4px;
  margin-bottom: 8px;
}
.ap-post-imgs.is-1 { grid-template-columns: 1fr; }
.ap-post-imgs.is-2, .ap-post-imgs.is-3 { grid-template-columns: repeat(3, 1fr); }
.ap-post-img {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  border-radius: 6px;
  background: #f1f5f9;
  cursor: pointer;
}

.ap-post-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  padding-top: 8px;
  border-top: 1px solid #f1f5f9;
}
.ap-action {
  border: none;
  background: transparent;
  color: #94a3b8;
  font-size: 13px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 10px;
  border-radius: 6px;
  cursor: pointer;
}
.ap-action:active { background: #f1f5f9; }
.ap-action.liked { color: #f5573e; }
.ap-del { color: #f5573e; margin-left: auto; }

/* ============================ 评论区 ============================ */
.ap-cmt {
  background: #f7f9fc;
  border-radius: 8px;
  padding: 8px 10px;
  margin-top: 8px;
}
.ap-cmt-item {
  font-size: 13px;
  color: #334155;
  line-height: 1.6;
  margin-bottom: 4px;
  word-break: break-word;
}
.ap-cmt-name { color: #576b95; font-weight: 600; }
.ap-cmt-form {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 6px;
}
.ap-cmt-input {
  flex: 1;
  min-width: 0;
  height: 32px;
  border: 1px solid #e2e8f0;
  border-radius: 999px;
  background: #fff;
  padding: 0 12px;
  font-size: 13px;
  outline: none;
}
.ap-cmt-input:focus { border-color: #07c160; }
.ap-cmt-btn {
  border: none;
  background: #07c160;
  color: #fff;
  font-size: 13px;
  height: 32px;
  padding: 0 14px;
  border-radius: 999px;
  cursor: pointer;
}
.ap-cmt-btn:active { opacity: 0.85; }

/* ============================ 弹层 ============================ */
.ap-mask {
  position: fixed;
  inset: 0;
  z-index: 1100;
  background: rgba(15, 23, 42, 0.5);
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding: 0;
}
.ap-sheet {
  width: 100%;
  max-width: 480px;
  background: #fff;
  border-radius: 16px 16px 0 0;
  padding-bottom: env(safe-area-inset-bottom, 0px);
  display: flex;
  flex-direction: column;
  max-height: 88%;
}
.ap-sheet-head {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 14px 16px;
  position: relative;
  border-bottom: 1px solid #f1f5f9;
}
.ap-sheet-title { font-size: 16px; font-weight: 700; color: #1f2937; }
.ap-sheet-close {
  position: absolute;
  right: 10px;
  top: 8px;
  border: none;
  background: transparent;
  font-size: 24px;
  color: #94a3b8;
  cursor: pointer;
  width: 32px;
  height: 32px;
}
.ap-sheet-body {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding: 14px 16px;
}
.ap-pub-text {
  width: 100%;
  min-height: 110px;
  border: 1px solid #e2e8f0;
  border-radius: 10px;
  padding: 10px;
  font-size: 15px;
  line-height: 1.6;
  resize: none;
  outline: none;
  box-sizing: border-box;
}
.ap-pub-text:focus { border-color: #07c160; }
.ap-pub-imgs {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  margin-top: 12px;
}
.ap-pub-img {
  position: relative;
  aspect-ratio: 1;
}
.ap-pub-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  border-radius: 8px;
}
.ap-pub-img-del {
  position: absolute;
  top: -7px;
  right: -7px;
  width: 22px;
  height: 22px;
  border: none;
  border-radius: 50%;
  background: #f5573e;
  color: #fff;
  font-size: 13px;
  line-height: 1;
  cursor: pointer;
}
.ap-pub-add {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  margin-top: 14px;
  padding: 8px 14px;
  border: 1px dashed #cbd5e1;
  border-radius: 8px;
  color: #64748b;
  font-size: 14px;
  cursor: pointer;
}
.ap-pub-add:active { background: #f8fafc; }
.ap-sheet-foot {
  flex: 0 0 auto;
  display: flex;
  gap: 10px;
  padding: 12px 16px;
  border-top: 1px solid #f1f5f9;
}
.ap-sheet-cancel,
.ap-sheet-ok {
  flex: 1;
  height: 40px;
  border-radius: 10px;
  font-size: 14px;
  font-weight: 600;
  cursor: pointer;
}
.ap-sheet-cancel { border: 1px solid #e2e8f0; background: #fff; color: #64748b; }
.ap-sheet-ok { border: none; background: #07c160; color: #fff; }
.ap-sheet-ok:disabled { opacity: 0.6; }

/* 详情 */
.ap-detail { padding-bottom: env(safe-area-inset-bottom, 0px); }
.ap-detail-body { overflow-y: auto; padding: 14px 16px; }
.ap-detail-content {
  font-size: 15px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
  margin: 6px 0 10px;
}
.ap-detail-cmts {
  background: #f7f9fc;
  border-radius: 8px;
  padding: 8px 10px;
  margin-top: 8px;
}
.ap-detail-no-cmt { text-align: center; color: #94a3b8; font-size: 13px; margin: 6px 0; }

/* 图片查看 */
.ap-image-modal {
  position: fixed;
  inset: 0;
  z-index: 1200;
  background: rgba(0, 0, 0, 0.92);
  display: flex;
  align-items: center;
  justify-content: center;
}
.ap-image-modal-img {
  max-width: 94%;
  max-height: 92%;
  object-fit: contain;
}

/* 轻提示 */
.ap-toast {
  position: fixed;
  left: 50%;
  bottom: calc(84px + env(safe-area-inset-bottom, 0px));
  transform: translateX(-50%);
  z-index: 1300;
  max-width: 78%;
  padding: 10px 16px;
  border-radius: 999px;
  background: rgba(30, 41, 59, 0.92);
  color: #fff;
  font-size: 13px;
  box-shadow: 0 8px 24px rgba(15, 23, 42, 0.24);
  white-space: nowrap;
}
.toast-enter-active, .toast-leave-active { transition: opacity 0.2s ease, transform 0.2s ease; }
.toast-enter-from, .toast-leave-to { opacity: 0; transform: translateX(-50%) translateY(8px); }
</style>