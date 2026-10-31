<template>
  <div class="moments-page">
    <div class="moments-content">
      <div class="moments-header">
        <h1 class="moments-title">好友动态</h1>
        <div class="moments-actions">
          <button class="moments-btn" title="发布动态" @click="openPublishModal">
            <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">
              <rect x="3" y="3" width="18" height="18" rx="2" ry="2"></rect>
              <circle cx="8.5" cy="8.5" r="1.5"></circle>
              <polyline points="21 15 16 10 5 21"></polyline>
            </svg>
          </button>
        </div>
      </div>

      <div class="moments-filter" v-if="friendsList.length > 0">
        <div
          class="moments-filter-item"
          :class="{ active: selectedFriend === 'all' }"
          @click="selectFriend('all')"
        >好友全部动态</div>
        <div
          class="moments-filter-item"
          :class="{ active: selectedFriend === currentUser }"
          @click="selectFriend(currentUser)"
        >我的动态</div>
        <div
          v-for="friend in friendsList"
          :key="friend"
          class="moments-filter-item"
          :class="{ active: selectedFriend === friend }"
          @click="selectFriend(friend)"
        >{{ friend }}</div>
      </div>

      <div class="moments-posts-container">
        <div v-if="posts.length === 0" class="moments-empty-state">
          <div class="moments-empty-icon">
            <svg width="80" height="80" viewBox="0 0 24 24" fill="none" stroke="#dadce0" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round">
              <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"></path>
            </svg>
          </div>
          <div class="moments-empty-text">暂无好友动态</div>
          <button class="moments-empty-btn" @click="openPublishModal">
            <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" style="margin-right:5px">
              <line x1="12" y1="5" x2="12" y2="19"></line>
              <line x1="5" y1="12" x2="19" y2="12"></line>
            </svg>
            发布第一条动态
          </button>
        </div>

        <div
          v-for="post in posts"
          :key="post.id"
          class="moments-post"
        >
          <div class="moments-post-header">
            <img
              class="moments-avatar"
              :src="getAvatarUrl(post)"
              :alt="post.nickname || post.username"
              @click="viewUserProfile(post.username)"
            >
            <div class="moments-user-info">
              <span class="moments-username" @click="viewUserProfile(post.username)">{{ post.nickname || post.username }}</span>
            </div>
          </div>

          <div class="moments-post-content">
            <template v-if="shouldTruncate(post.content)">
              <div v-if="!post._expanded" class="post-content-truncate">{{ post.content || '[无文字内容]' }}</div>
              <div v-else class="post-content-full">{{ post.content || '[无文字内容]' }}</div>
              <span
                v-if="!post._expanded"
                class="read-more-btn"
                @click="post._expanded = true"
              >展开全文</span>
            </template>
            <template v-else>
              {{ post.content || '[无文字内容]' }}
            </template>
          </div>

          <div v-if="post.images && post.images.length > 0" class="moments-post-images" :data-count="post.images.length">
            <img
              v-for="(image, idx) in post.images"
              :key="idx"
              class="moments-post-image"
              :src="getImageUrl(image)"
              alt="朋友圈图片"
              @click="viewImage(getImageUrl(image))"
            >
          </div>

          <div class="moments-post-footer">
            <span class="moments-post-date">{{ formatPostDate(post.createdAt) }}</span>
            <div class="moments-post-actions">
              <button
                class="moments-like-btn"
                :class="{ active: post.liked }"
                @click="likePost(post.id)"
              >
                <svg width="16" height="16" viewBox="0 0 24 24" :fill="post.liked ? '#d93025' : 'none'" :stroke="post.liked ? '#d93025' : 'currentColor'" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                  <path d="M20.84 4.61a5.5 5.5 0 0 0-7.78 0L12 5.67l-1.06-1.06a5.5 5.5 0 0 0-7.78 7.78l1.06 1.06L12 21.23l7.78-7.78 1.06-1.06a5.5 5.5 0 0 0 0-7.78z"></path>
                </svg>
                {{ post.likes || 0 }}
              </button>
              <button class="moments-comment-btn" @click="toggleCommentForm(post.id)">
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                  <path d="M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z"></path>
                </svg>
                {{ post.comments ? post.comments.length : 0 }}
              </button>
              <button
                v-if="post.username === currentUser"
                class="moments-delete-btn"
                @click="deletePost(post.id)"
              >
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                  <polyline points="3 6 5 6 21 6"></polyline>
                  <path d="M19 6v14a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V6m3 0V4a2 2 0 0 1-2-2h4a2 2 0 0 1 2 2v2"></path>
                  <line x1="10" y1="11" x2="10" y2="17"></line>
                  <line x1="14" y1="11" x2="14" y2="17"></line>
                </svg>
              </button>
              <button class="moments-view-btn" @click="viewPost(post)">
                <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
                  <circle cx="12" cy="12" r="10"></circle>
                  <line x1="12" y1="16" x2="12" y2="12"></line>
                  <line x1="12" y1="8" x2="12.01" y2="8"></line>
                </svg>
              </button>
            </div>
          </div>

          <div class="moments-comments" :class="{ expanded: expandedComments[post.id] }" :id="'comments-' + post.id">
            <div v-for="(comment, cIdx) in post.comments" :key="cIdx" class="moments-comment">
              <div class="initials-avatar" @click="viewUserProfile(comment.username)">{{ getInitial(comment.nickname || comment.username) }}</div>
              <div class="moments-comment-content">
                <span class="moments-comment-username" @click="viewUserProfile(comment.username)">{{ comment.nickname || comment.username }}</span>
                <span class="moments-comment-text">{{ comment.content }}</span>
              </div>
            </div>
          </div>

          <div class="moments-comment-form" :class="{ expanded: expandedComments[post.id] }">
            <input
              class="moments-comment-input"
              type="text"
              placeholder="写评论..."
              v-model="commentInputs[post.id]"
              @keydown.enter="submitComment(post.id)"
            >
            <button class="moments-comment-submit" @click="submitComment(post.id)">发送</button>
          </div>
        </div>
      </div>
    </div>

    <div class="moments-modal" :class="{ active: showPublishModal }">
      <div class="moments-modal-content">
        <div class="moments-modal-header">
          <h2 class="moments-modal-title">发布动态</h2>
          <button class="moments-modal-close" @click="closePublishModal">&times;</button>
        </div>
        <div class="moments-modal-body">
          <div class="post-form-group">
            <textarea
              class="post-form-textarea"
              v-model="publishContent"
              placeholder="分享你的想法..."
            ></textarea>
          </div>
          <div class="post-form-group">
            <label class="post-form-image-label">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" style="margin-right:5px">
                <rect x="3" y="3" width="18" height="18" rx="2" ry="2"></rect>
                <circle cx="8.5" cy="8.5" r="1.5"></circle>
                <polyline points="21 15 16 10 5 21"></polyline>
              </svg>
              添加图片
              <input
                type="file"
                class="post-form-image-upload"
                accept="image/*"
                multiple
                @change="handleImageUpload"
                ref="imageUploadRef"
              >
            </label>
            <div class="post-form-image-preview" v-if="imagePreviews.length > 0">
              <div v-for="(preview, idx) in imagePreviews" :key="idx" style="position:relative">
                <img :src="preview" alt="预览图片">
                <button class="post-form-image-remove" @click="removeImage(idx)">&times;</button>
              </div>
            </div>
          </div>
        </div>
        <div class="moments-modal-footer">
          <button class="moments-modal-btn moments-modal-btn-secondary" @click="closePublishModal">取消</button>
          <button class="moments-modal-btn moments-modal-btn-primary" @click="submitPost" :disabled="publishLoading">
            {{ publishLoading ? '发布中...' : '发布' }}
          </button>
        </div>
      </div>
    </div>

    <div class="moments-modal" :class="{ active: showViewPostModal }">
      <div class="moments-modal-content">
        <div class="moments-modal-header">
          <h2 class="moments-modal-title">动态详情</h2>
          <button class="moments-modal-close" @click="showViewPostModal = false">&times;</button>
        </div>
        <div class="moments-modal-body" v-if="viewingPost">
          <div class="moments-post-header">
            <img class="moments-avatar" :src="getAvatarUrl(viewingPost)" :alt="viewingPost.nickname || viewingPost.username">
            <div class="moments-user-info">
              <span class="moments-username">{{ viewingPost.nickname || viewingPost.username }}</span>
              <span class="moments-post-date">{{ formatPostDate(viewingPost.createdAt) }}</span>
            </div>
          </div>
          <div class="post-view-content">{{ viewingPost.content || '[无文字内容]' }}</div>
          <div v-if="viewingPost.images && viewingPost.images.length > 0" class="post-view-images">
            <img
              v-for="(image, idx) in viewingPost.images"
              :key="idx"
              class="post-view-image"
              :src="getImageUrl(image)"
              @click="viewImage(getImageUrl(image))"
            >
          </div>
          <div class="moments-comments in-modal">
            <div v-if="viewingPost.comments && viewingPost.comments.length > 0">
              <div v-for="(comment, cIdx) in viewingPost.comments" :key="cIdx" class="moments-comment">
                <div class="initials-avatar" @click="viewUserProfile(comment.username)">{{ getInitial(comment.nickname || comment.username) }}</div>
                <div class="moments-comment-content">
                  <span class="moments-comment-username" @click="viewUserProfile(comment.username)">{{ comment.nickname || comment.username }}</span>
                  <span class="moments-comment-text">{{ comment.content }}</span>
                </div>
              </div>
            </div>
            <p v-else class="moments-no-comment">暂无评论</p>
          </div>
          <div class="moments-comment-form in-modal">
            <input
              class="moments-comment-input"
              type="text"
              placeholder="写评论..."
              v-model="viewPostCommentInput"
              @keydown.enter="submitViewPostComment"
            >
            <button class="moments-comment-submit" @click="submitViewPostComment">发送</button>
          </div>
        </div>
        <div class="moments-modal-footer">
          <button class="moments-modal-btn moments-modal-btn-secondary" @click="showViewPostModal = false">关闭</button>
        </div>
      </div>
    </div>

    <div class="moments-image-modal" v-if="showImageModal" @click="closeImageModal">
      <button class="moments-image-modal-close" @click="closeImageModal">&times;</button>
      <div class="moments-image-modal-content">
        <img :src="currentImageUrl" alt="预览图片">
      </div>
    </div>

    <div class="moments-toast" :class="{ show: toastMessage }">{{ toastMessage }}</div>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'

const API_BASE_URL = typeof window !== 'undefined' ? `https://${window.location.hostname}:8443` : ''

const currentUser = ref('')
const friendsList = ref([])
const selectedFriend = ref('all')
const posts = ref([])
const showPublishModal = ref(false)
const showViewPostModal = ref(false)
const showImageModal = ref(false)
const currentImageUrl = ref('')
const publishContent = ref('')
const publishLoading = ref(false)
const imageFiles = ref([])
const imagePreviews = ref([])
const imageUploadRef = ref(null)
const viewingPost = ref(null)
const viewPostCommentInput = ref('')
const toastMessage = ref('')
const expandedComments = reactive({})
const commentInputs = reactive({})
let toastTimer = null

onMounted(async () => {
  const accessToken = getAccessToken()
  if (!accessToken) {
    showToast('请先登录')
    return
  }

  try {
    const userResponse = await api.get('/profile')
    if (userResponse.ok) {
      const profile = await userResponse.json()
      currentUser.value = profile.username
      await loadFriends()
      await loadMomentsPosts()
    } else {
      showToast('获取用户信息失败')
    }
  } catch (error) {
    console.error('初始化失败:', error)
    showToast('初始化失败')
  }
})

async function loadFriends() {
  try {
    const response = await api.get('/profile')
    if (response.ok) {
      const profile = await response.json()
      const contacts = profile.contacts || ''
      friendsList.value = contacts.split(',').filter(f => f.trim() !== '')
    }
  } catch (error) {
    console.error('获取好友列表失败:', error)
  }
}

async function loadMomentsPosts() {
  try {
    let url = '/pyq/posts'
    if (selectedFriend.value !== 'all') {
      url = `/pyq/posts?username=${encodeURIComponent(selectedFriend.value)}`
    }
    const response = await api.get(url)
    if (response.ok) {
      const data = await response.json()
      posts.value = (Array.isArray(data) ? data : []).map(post => ({
        ...post,
        _expanded: false
      }))
    } else {
      posts.value = []
    }
  } catch (error) {
    console.error('获取动态数据失败:', error)
    posts.value = []
  }
}

function selectFriend(friend) {
  selectedFriend.value = friend
  loadMomentsPosts()
}

function formatPostDate(dateString) {
  const postDate = new Date(dateString)
  const now = new Date()
  const diffInSeconds = Math.floor((now - postDate) / 1000)

  if (diffInSeconds < 60) return `发布于${diffInSeconds}秒前`
  if (diffInSeconds < 3600) return `发布于${Math.floor(diffInSeconds / 60)}分钟前`
  if (diffInSeconds < 86400) return `发布于${Math.floor(diffInSeconds / 3600)}小时前`
  if (diffInSeconds < 604800) return `发布于${Math.floor(diffInSeconds / 86400)}天前`

  const options = { year: 'numeric', month: 'short', day: 'numeric' }
  return postDate.toLocaleDateString('zh-CN', options)
}

function getInitial(name) {
  if (!name) return '?'
  // 按 Unicode 码点取首字，emoji 昵称不会变成半个字符
  return Array.from(String(name))[0].toUpperCase()
}

function getAvatarUrl(post) {
  if (post.avatar) {
    return `${API_BASE_URL}/uploads/${post.avatar}`
  }
  return 'default_avatar.png'
}

function getImageUrl(image) {
  return `${API_BASE_URL}/uploads/pyq/${image}`
}

function shouldTruncate(content) {
  if (!content) return false
  return content.length > 100 || content.split('\n').length > 3
}

function openPublishModal() {
  publishContent.value = ''
  imageFiles.value = []
  imagePreviews.value = []
  if (imageUploadRef.value) {
    imageUploadRef.value.value = ''
  }
  showPublishModal.value = true
}

function closePublishModal() {
  showPublishModal.value = false
}

function handleImageUpload(event) {
  const files = event.target.files
  if (files.length > 9) {
    showToast('最多只能上传9张图片')
    return
  }

  imageFiles.value = []
  imagePreviews.value = []

  for (let i = 0; i < files.length; i++) {
    const file = files[i]
    if (!file.type.startsWith('image/')) {
      showToast('只能上传图片文件')
      continue
    }
    imageFiles.value.push(file)

    const reader = new FileReader()
    reader.onload = function (e) {
      imagePreviews.value.push(e.target.result)
    }
    reader.readAsDataURL(file)
  }
}

function removeImage(idx) {
  imagePreviews.value.splice(idx, 1)
  imageFiles.value.splice(idx, 1)

  const dt = new DataTransfer()
  imageFiles.value.forEach(f => dt.items.add(f))
  if (imageUploadRef.value) {
    imageUploadRef.value.files = dt.files
  }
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
  imageFiles.value.forEach(file => {
    formData.append('images', file)
  })

  try {
    const response = await api.post('/pyq/post', formData)
    if (response.ok) {
      showToast('发布成功')
      closePublishModal()
      publishContent.value = ''
      imagePreviews.value = []
      imageFiles.value = []
      await loadMomentsPosts()
    } else {
      showToast('发布失败')
    }
  } catch (error) {
    console.error('发布失败:', error)
    showToast('发布失败')
  } finally {
    publishLoading.value = false
  }
}

async function likePost(postId) {
  try {
    const response = await api.post(`/pyq/like/${postId}`)
    if (response.ok) {
      await loadMomentsPosts()
    }
  } catch (error) {
    console.error('点赞失败:', error)
  }
}

function toggleCommentForm(postId) {
  expandedComments[postId] = !expandedComments[postId]
  if (expandedComments[postId] && commentInputs[postId] === undefined) {
    commentInputs[postId] = ''
  }
}

async function submitComment(postId) {
  const content = (commentInputs[postId] || '').trim()
  if (!content) {
    showToast('评论内容不能为空')
    return
  }

  try {
    const response = await api.post(`/pyq/comment/${postId}`, { content })
    if (response.ok) {
      commentInputs[postId] = ''
      await loadMomentsPosts()
    } else {
      showToast('评论失败')
    }
  } catch (error) {
    console.error('评论失败:', error)
    showToast('评论失败')
  }
}

async function deletePost(postId) {
  if (!confirm('确定要删除这条动态吗？')) return

  try {
    const response = await api.post(`/pyq/post/${postId}`)
    if (response.ok) {
      showToast('删除成功')
      await loadMomentsPosts()
    } else {
      const errorData = await response.json()
      showToast(errorData.message || '删除失败')
    }
  } catch (error) {
    console.error('删除失败:', error)
    showToast('删除失败')
  }
}

function viewPost(post) {
  viewingPost.value = post
  viewPostCommentInput.value = ''
  showViewPostModal.value = true
}

async function submitViewPostComment() {
  const content = viewPostCommentInput.value.trim()
  if (!content) {
    showToast('评论内容不能为空')
    return
  }
  if (!viewingPost.value || !viewingPost.value.id) {
    showToast('无法识别当前帖子')
    return
  }

  try {
    const response = await api.post(`/pyq/comment/${viewingPost.value.id}`, { content })
    if (response.ok) {
      viewPostCommentInput.value = ''
      showToast('评论成功')
      await loadMomentsPosts()

      const postResponse = await api.get(`/pyq/post/${viewingPost.value.id}`)
      if (postResponse.ok) {
        const post = await postResponse.json()
        viewingPost.value = { ...post, _expanded: false }
      }
    } else {
      showToast('评论失败')
    }
  } catch (error) {
    console.error('评论失败:', error)
    showToast('评论失败')
  }
}

function viewImage(imageUrl) {
  currentImageUrl.value = imageUrl
  showImageModal.value = true
}

function closeImageModal() {
  showImageModal.value = false
}

function showToast(message) {
  toastMessage.value = message
  if (toastTimer) clearTimeout(toastTimer)
  toastTimer = setTimeout(() => {
    toastMessage.value = ''
  }, 3000)
}

function viewUserProfile(username) {
  // 预留：可跳转到用户个人主页
}
</script>

<style scoped>
.moments-page {
  --m-bg: #f0f2f5;
  --m-panel: #ffffff;
  --m-border: #e8eaed;
  --m-border-soft: #f1f3f4;
  --m-text: #1a1a1a;
  --m-text-2: #5f6368;
  --m-text-3: #9aa0a6;
  --m-accent: #1a73e8;
  --m-accent-hover: #1765cc;
  --m-accent-soft: #e8f0fe;
  --m-danger: #d93025;
  --m-danger-soft: #fce8e6;
  --m-hover: #f5f6f8;

  background: var(--m-bg);
  color: var(--m-text);
  line-height: 1.6;
  height: 100%;
  width: 100%;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  position: relative;
  font-family: 'PingFang SC', 'Microsoft YaHei', sans-serif;
}

/* ==================== 可滚动内容区 ==================== */
.moments-content {
  flex: 1;
  overflow-y: auto;
}

/* ==================== 顶部栏 ==================== */
.moments-header {
  position: sticky;
  top: 0;
  z-index: 10;
  background: var(--m-panel);
  border-bottom: 1px solid var(--m-border);
  padding: 12px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.moments-title {
  font-size: 16px;
  font-weight: 700;
  letter-spacing: 0.3px;
  margin: 0;
  color: var(--m-text);
}

.moments-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.moments-btn {
  width: 34px;
  height: 34px;
  background: transparent;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--m-text-2);
  transition: all 0.18s ease;
}

.moments-btn:hover {
  background: var(--m-hover);
  color: var(--m-accent);
}

.moments-btn svg {
  width: 18px;
  height: 18px;
}

/* ==================== 好友筛选 ==================== */
.moments-filter {
  overflow-x: auto;
  white-space: nowrap;
  padding: 10px 20px;
  background: var(--m-panel);
  border-bottom: 1px solid var(--m-border);
  scrollbar-width: none;
}

.moments-filter::-webkit-scrollbar {
  display: none;
}

.moments-filter-item {
  display: inline-block;
  padding: 5px 13px;
  margin-right: 6px;
  border-radius: 8px;
  background: var(--m-bg);
  color: var(--m-text-2);
  cursor: pointer;
  font-size: 13px;
  transition: all 0.18s ease;
  border: 1px solid transparent;
}

.moments-filter-item.active {
  background: var(--m-accent-soft);
  color: var(--m-accent);
  border-color: #d2e3fc;
}

.moments-filter-item:hover:not(.active) {
  background: #e8eaed;
  color: var(--m-text);
}

/* ==================== 动态列表 ==================== */
.moments-posts-container {
  max-width: 820px;
  margin: 0 auto;
  padding: 12px 20px 24px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.moments-post {
  background: var(--m-panel);
  padding: 16px;
  border-radius: 10px;
  border: 1px solid var(--m-border-soft);
  animation: mFadeIn 0.22s ease;
}

@keyframes mFadeIn {
  from { opacity: 0; transform: translateY(6px); }
  to { opacity: 1; transform: translateY(0); }
}

.moments-post-header {
  display: flex;
  align-items: flex-start;
  margin-bottom: 8px;
}

.moments-avatar {
  width: 40px;
  height: 40px;
  border-radius: 8px;
  object-fit: cover;
  margin-right: 12px;
  cursor: pointer;
  flex-shrink: 0;
  display: block;
  background: var(--m-bg);
}

.initials-avatar {
  width: 40px;
  height: 40px;
  border-radius: 8px;
  background: linear-gradient(135deg, #667eea 0%, #764ba2 100%);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 700;
  margin-right: 12px;
  cursor: pointer;
  flex-shrink: 0;
  font-size: 15px;
}

.moments-user-info {
  flex: 1;
  min-width: 0;
  padding-top: 2px;
}

.moments-username {
  font-weight: 600;
  font-size: 14px;
  color: var(--m-accent);
  cursor: pointer;
  line-height: 1.4;
}

.moments-username:hover {
  text-decoration: underline;
}

.moments-post-content {
  font-size: 14px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  margin-bottom: 8px;
  padding-left: 52px;
  color: var(--m-text);
}

.post-content-truncate {
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
  text-overflow: ellipsis;
}

.post-content-full {
  display: block;
}

.read-more-btn {
  color: var(--m-accent);
  font-size: 13px;
  cursor: pointer;
  display: inline-block;
  margin-top: 2px;
}

.read-more-btn:hover {
  text-decoration: underline;
}

.moments-post-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 4px;
  margin-bottom: 10px;
  padding-left: 52px;
  max-width: 100%;
}

.moments-post-images[data-count="1"] {
  grid-template-columns: 1fr;
  max-width: 260px;
}

.moments-post-images[data-count="1"] .moments-post-image {
  aspect-ratio: auto;
  max-height: 260px;
  width: 100%;
  height: auto;
  object-fit: contain;
}

.moments-post-image {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  cursor: pointer;
  transition: opacity 0.18s ease;
  background-color: var(--m-bg);
  border-radius: 6px;
}

.moments-post-image:hover {
  opacity: 0.88;
}

.moments-post-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-left: 52px;
  min-height: 28px;
}

.moments-post-date {
  font-size: 12px;
  color: var(--m-text-3);
  flex-shrink: 0;
}

.moments-post-actions {
  display: flex;
  align-items: center;
  gap: 2px;
}

.moments-like-btn,
.moments-comment-btn,
.moments-delete-btn,
.moments-view-btn {
  background: none;
  border: none;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  font-size: 12px;
  padding: 5px 8px;
  border-radius: 6px;
  color: var(--m-text-2);
  transition: all 0.18s ease;
  font-family: inherit;
}

.moments-like-btn.active {
  color: var(--m-danger);
}

.moments-like-btn:hover,
.moments-comment-btn:hover,
.moments-view-btn:hover {
  background: var(--m-hover);
  color: var(--m-text);
}

.moments-delete-btn {
  color: var(--m-danger);
}

.moments-delete-btn:hover {
  background: var(--m-danger-soft);
}

.moments-like-btn svg,
.moments-comment-btn svg,
.moments-delete-btn svg,
.moments-view-btn svg {
  margin-right: 4px;
  width: 14px;
  height: 14px;
}

/* ==================== 评论 ==================== */
.moments-comments {
  max-height: 0;
  overflow: hidden;
  transition: max-height 0.3s ease;
  margin-top: 0;
}

.moments-comments.expanded {
  max-height: 500px;
  overflow-y: auto;
}

.moments-comments.in-modal {
  max-height: none;
  overflow: visible;
}

.moments-comment {
  display: flex;
  margin-bottom: 4px;
  padding: 8px 10px;
  border-radius: 8px;
  background: var(--m-bg);
  animation: mFadeIn 0.2s ease;
}

.moments-comment .initials-avatar {
  width: 28px;
  height: 28px;
  min-width: 28px;
  font-size: 12px;
  margin-right: 8px;
  border-radius: 6px;
}

.moments-comment-content {
  flex: 1;
  min-width: 0;
}

.moments-comment-username {
  font-weight: 600;
  font-size: 13px;
  color: var(--m-accent);
  cursor: pointer;
  margin-right: 4px;
}

.moments-comment-username:hover {
  text-decoration: underline;
}

.moments-comment-text {
  font-size: 13px;
  color: var(--m-text);
}

.moments-no-comment {
  color: var(--m-text-3);
  text-align: center;
  font-size: 13px;
}

.moments-comment-form {
  display: flex;
  align-items: center;
  margin-top: 6px;
  max-height: 0;
  overflow: hidden;
  transition: max-height 0.3s ease;
  padding-left: 52px;
}

.moments-comment-form.expanded {
  max-height: 60px;
}

.moments-comment-form.in-modal {
  margin-top: 15px;
  max-height: 60px;
  overflow: visible;
  padding-left: 0;
}

.moments-comment-input {
  flex: 1;
  min-width: 0;
  padding: 7px 12px;
  border: 1px solid var(--m-border);
  border-radius: 8px;
  outline: none;
  font-size: 13px;
  font-family: inherit;
  transition: all 0.18s ease;
  background: var(--m-bg);
  color: var(--m-text);
}

.moments-comment-input:focus {
  border-color: var(--m-accent);
  background: var(--m-panel);
  box-shadow: 0 0 0 3px var(--m-accent-soft);
}

.moments-comment-submit {
  margin-left: 8px;
  padding: 7px 14px;
  background: var(--m-accent);
  color: #fff;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  transition: background 0.18s ease;
  white-space: nowrap;
}

.moments-comment-submit:hover {
  background: var(--m-accent-hover);
}

/* ==================== 空状态 ==================== */
.moments-empty-state {
  text-align: center;
  padding: 56px 20px;
  background: var(--m-panel);
  border-radius: 10px;
  border: 1px solid var(--m-border-soft);
}

.moments-empty-icon {
  margin-bottom: 12px;
}

.moments-empty-text {
  font-size: 14px;
  color: var(--m-text-2);
  margin-bottom: 18px;
}

.moments-empty-btn {
  padding: 9px 18px;
  background: var(--m-accent);
  color: #fff;
  border: none;
  border-radius: 8px;
  cursor: pointer;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  display: inline-flex;
  align-items: center;
  transition: background 0.18s ease;
}

.moments-empty-btn:hover {
  background: var(--m-accent-hover);
}

/* ==================== 发布 / 详情弹窗（蒙层限制在本页内） ==================== */
.moments-modal {
  position: absolute;
  inset: 0;
  z-index: 100;
  background: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(3px);
  display: none;
  justify-content: center;
  align-items: center;
  opacity: 0;
  transition: opacity 0.18s ease;
}

.moments-modal.active {
  display: flex;
  opacity: 1;
}

.moments-modal-content {
  background: var(--m-panel);
  border: 1px solid var(--m-border);
  border-radius: 12px;
  width: 90%;
  max-width: 520px;
  max-height: 85%;
  overflow-y: auto;
  transform: translateY(8px);
  transition: transform 0.18s ease;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.14);
}

.moments-modal.active .moments-modal-content {
  transform: translateY(0);
}

.moments-modal-header {
  padding: 16px 20px;
  border-bottom: 1px solid var(--m-border-soft);
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.moments-modal-title {
  font-size: 15px;
  font-weight: 600;
  margin: 0;
  color: var(--m-text);
}

.moments-modal-close {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: none;
  border: none;
  font-size: 18px;
  cursor: pointer;
  color: var(--m-text-2);
  display: flex;
  align-items: center;
  justify-content: center;
  transition: all 0.18s ease;
  flex-shrink: 0;
}

.moments-modal-close:hover {
  background: var(--m-hover);
  color: var(--m-text);
}

.moments-modal-body {
  padding: 20px;
}

.moments-modal-footer {
  padding: 12px 20px;
  border-top: 1px solid var(--m-border-soft);
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.moments-modal-btn {
  padding: 8px 18px;
  border-radius: 8px;
  cursor: pointer;
  font-size: 13px;
  font-weight: 600;
  font-family: inherit;
  transition: all 0.18s ease;
}

.moments-modal-btn-primary {
  background: var(--m-accent);
  color: #fff;
  border: none;
}

.moments-modal-btn-primary:hover {
  background: var(--m-accent-hover);
}

.moments-modal-btn-primary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.moments-modal-btn-secondary {
  background: var(--m-panel);
  color: var(--m-text-2);
  border: 1px solid var(--m-border);
}

.moments-modal-btn-secondary:hover {
  background: var(--m-hover);
  color: var(--m-text);
}

.post-form-group {
  margin-bottom: 14px;
}

.post-form-textarea {
  width: 100%;
  min-height: 120px;
  padding: 10px 12px;
  border: 1px solid var(--m-border);
  border-radius: 8px;
  resize: vertical;
  font-size: 14px;
  font-family: inherit;
  transition: all 0.18s ease;
  line-height: 1.6;
  box-sizing: border-box;
  background: var(--m-bg);
  color: var(--m-text);
}

.post-form-textarea:focus {
  border-color: var(--m-accent);
  background: var(--m-panel);
  box-shadow: 0 0 0 3px var(--m-accent-soft);
  outline: none;
}

.post-form-image-upload {
  display: none;
}

.post-form-image-label {
  display: inline-flex;
  align-items: center;
  padding: 7px 14px;
  background: var(--m-panel);
  color: var(--m-text-2);
  border-radius: 8px;
  cursor: pointer;
  font-size: 13px;
  transition: all 0.18s ease;
  border: 1px solid var(--m-border);
}

.post-form-image-label:hover {
  background: var(--m-hover);
  color: var(--m-text);
}

.post-form-image-preview {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  margin-top: 12px;
}

.post-form-image-preview img {
  width: 100%;
  height: 90px;
  object-fit: cover;
  border-radius: 6px;
}

.post-form-image-remove {
  position: absolute;
  top: -8px;
  right: -8px;
  width: 22px;
  height: 22px;
  background: var(--m-danger);
  color: #fff;
  border: none;
  border-radius: 50%;
  display: flex;
  justify-content: center;
  align-items: center;
  cursor: pointer;
  font-size: 12px;
  line-height: 1;
}

.post-view-content {
  margin-bottom: 12px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  font-size: 14px;
  color: var(--m-text);
}

.post-view-images {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 4px;
  margin-bottom: 12px;
}

.post-view-image {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  border-radius: 6px;
  cursor: pointer;
}

.post-view-image:hover {
  opacity: 0.9;
}

/* ==================== 大图查看器：保留全屏深色底（看照片需要暗背景） ==================== */
.moments-image-modal {
  position: fixed;
  inset: 0;
  background-color: rgba(32, 33, 36, 0.92);
  display: flex;
  justify-content: center;
  align-items: center;
  z-index: 1001;
}

.moments-image-modal-content {
  max-width: 92%;
  max-height: 92%;
}

.moments-image-modal-content img {
  max-width: 100%;
  max-height: 92vh;
  object-fit: contain;
}

.moments-image-modal-close {
  position: absolute;
  top: 16px;
  right: 16px;
  background: none;
  border: none;
  color: #fff;
  font-size: 26px;
  cursor: pointer;
  opacity: 0.7;
  transition: opacity 0.18s ease;
}

.moments-image-modal-close:hover {
  opacity: 1;
}

/* ==================== Toast ==================== */
.moments-toast {
  position: absolute;
  bottom: 24px;
  left: 50%;
  transform: translateX(-50%);
  background: var(--m-panel);
  border: 1px solid var(--m-border);
  color: var(--m-text);
  padding: 9px 18px;
  border-radius: 8px;
  font-size: 13px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
  opacity: 0;
  transition: opacity 0.24s ease;
  z-index: 200;
  pointer-events: none;
  white-space: nowrap;
}

.moments-toast.show {
  opacity: 1;
}

/* ==================== 滚动条 ==================== */
.moments-content::-webkit-scrollbar,
.moments-modal-content::-webkit-scrollbar {
  width: 8px;
}

.moments-content::-webkit-scrollbar-thumb,
.moments-modal-content::-webkit-scrollbar-thumb {
  background: #dadce0;
  border-radius: 4px;
}

.moments-content::-webkit-scrollbar-thumb:hover,
.moments-modal-content::-webkit-scrollbar-thumb:hover {
  background: #bdc1c6;
}

.moments-content::-webkit-scrollbar-track,
.moments-modal-content::-webkit-scrollbar-track {
  background: transparent;
}

/* ==================== 窄屏适配 ==================== */
@media (max-width: 600px) {
  .moments-posts-container {
    padding: 12px 12px 20px;
  }

  .moments-post {
    padding: 14px;
  }

  .moments-post-content {
    padding-left: 0;
  }

  .moments-post-images {
    padding-left: 0;
  }

  .moments-post-footer {
    padding-left: 0;
  }

  .moments-comment-form {
    padding-left: 0;
  }

  .moments-post-images[data-count="1"] {
    max-width: 100%;
  }

  .moments-modal-content {
    width: 95%;
  }
}
</style>
