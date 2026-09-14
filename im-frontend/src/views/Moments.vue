<template>
  <div class="moments-page">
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
          <svg width="80" height="80" viewBox="0 0 24 24" fill="none" stroke="#dfe6e9" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round">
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
            :alt="post.username"
            @click="viewUserProfile(post.username)"
          >
          <div class="moments-user-info">
            <span class="moments-username" @click="viewUserProfile(post.username)">{{ post.username }}</span>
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
              <svg width="16" height="16" viewBox="0 0 24 24" :fill="post.liked ? '#ff4d4f' : 'none'" :stroke="post.liked ? '#ff4d4f' : 'currentColor'" stroke-width="2" stroke-linecap="round" stroke-linejoin="round">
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
            <div class="initials-avatar" @click="viewUserProfile(comment.username)">{{ getInitial(comment.username) }}</div>
            <div class="moments-comment-content">
              <span class="moments-comment-username" @click="viewUserProfile(comment.username)">{{ comment.username }}</span>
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
            <img class="moments-avatar" :src="getAvatarUrl(viewingPost)" :alt="viewingPost.username">
            <div class="moments-user-info">
              <span class="moments-username">{{ viewingPost.username }}</span>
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
          <div class="moments-comments" style="max-height: none; overflow: visible;">
            <div v-if="viewingPost.comments && viewingPost.comments.length > 0">
              <div v-for="(comment, cIdx) in viewingPost.comments" :key="cIdx" class="moments-comment">
                <div class="initials-avatar" @click="viewUserProfile(comment.username)">{{ getInitial(comment.username) }}</div>
                <div class="moments-comment-content">
                  <span class="moments-comment-username" @click="viewUserProfile(comment.username)">{{ comment.username }}</span>
                  <span class="moments-comment-text">{{ comment.content }}</span>
                </div>
              </div>
            </div>
            <p v-else style="color:#999;text-align:center;">暂无评论</p>
          </div>
          <div class="moments-comment-form" style="margin-top:15px;max-height:60px;overflow:visible;padding-left:0;">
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

function getInitial(username) {
  return username ? username.charAt(0).toUpperCase() : '?'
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
  background: linear-gradient(180deg, #e8f5e9 0%, #f1f8e9 15%, #fafafa 50%, #fce4ec 100%);
  background-attachment: fixed;
  color: #333333;
  line-height: 1.6;
  height: 100%;
  overflow-y: auto;
  padding-bottom: 20px;
  width: 100%;
  position: relative;
}

.moments-page::before {
  content: '';
  position: fixed;
  top: -50%;
  right: -20%;
  width: 600px;
  height: 600px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(7, 193, 96, 0.06) 0%, transparent 70%);
  pointer-events: none;
  z-index: 0;
}

.moments-page::after {
  content: '';
  position: fixed;
  bottom: -30%;
  left: -15%;
  width: 500px;
  height: 500px;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(233, 30, 99, 0.05) 0%, transparent 70%);
  pointer-events: none;
  z-index: 0;
}

.moments-header {
  position: sticky;
  top: 0;
  z-index: 100;
  background: linear-gradient(135deg, #07c160 0%, #06ad56 50%, #05a04d 100%);
  color: #ffffff;
  padding: 12px 20px;
  display: flex;
  justify-content: space-between;
  align-items: center;
  box-shadow: 0 2px 12px rgba(7, 193, 96, 0.25);
  width: 100%;
}

.moments-title {
  font-size: 17px;
  font-weight: 500;
  letter-spacing: 0.5px;
  margin: 0;
}

.moments-actions {
  display: flex;
  align-items: center;
  gap: 18px;
}

.moments-btn {
  background: none;
  border: none;
  cursor: pointer;
  display: flex;
  align-items: center;
  justify-content: center;
  color: #ffffff;
  font-size: 13px;
  padding: 4px;
  transition: all 0.2s ease;
  opacity: 0.9;
}

.moments-btn:hover {
  opacity: 1;
}

.moments-btn svg {
  width: 20px;
  height: 20px;
}

.moments-filter {
  overflow-x: auto;
  white-space: nowrap;
  padding: 12px 20px;
  background-color: #fff;
  border-bottom: 1px solid #e8e8e8;
  box-shadow: 0 1px 4px rgba(0, 0, 0, 0.04);
  scrollbar-width: none;
  margin-bottom: 0;
  width: 100%;
}

.moments-filter::-webkit-scrollbar {
  display: none;
}

.moments-filter-item {
  display: inline-block;
  padding: 6px 14px;
  margin-right: 8px;
  border-radius: 4px;
  background-color: #f7f7f7;
  color: #999999;
  cursor: pointer;
  font-size: 13px;
  transition: all 0.2s ease;
  border: 1px solid transparent;
}

.moments-filter-item.active {
  background-color: #e8f0fe;
  color: #576b95;
  border-color: #576b95;
}

.moments-filter-item:hover:not(.active) {
  background-color: #e0e0e0;
}

.moments-posts-container {
  max-width: 800px;
  margin: 0 auto;
  position: relative;
  z-index: 1;
}

.moments-post {
  background-color: #ffffff;
  padding: 16px 16px 12px 16px;
  margin: 10px 0;
  border-radius: 8px;
  box-shadow: 0 1px 6px rgba(0, 0, 0, 0.06);
  animation: wxFadeIn 0.3s ease;
}

@keyframes wxFadeIn {
  from { opacity: 0; transform: translateY(8px); }
  to { opacity: 1; transform: translateY(0); }
}

.moments-post-header {
  display: flex;
  align-items: flex-start;
  margin-bottom: 6px;
}

.moments-avatar {
  width: 42px;
  height: 42px;
  border-radius: 4px;
  object-fit: cover;
  margin-right: 12px;
  cursor: pointer;
  flex-shrink: 0;
  display: block;
}

.initials-avatar {
  width: 42px;
  height: 42px;
  border-radius: 4px;
  background-color: #576b95;
  color: white;
  display: flex;
  align-items: center;
  justify-content: center;
  font-weight: 500;
  margin-right: 12px;
  cursor: pointer;
  flex-shrink: 0;
  font-size: 17px;
}

.moments-user-info {
  flex: 1;
  min-width: 0;
  padding-top: 2px;
}

.moments-username {
  font-weight: 500;
  font-size: 15px;
  color: #576b95;
  cursor: pointer;
  line-height: 1.4;
}

.moments-username:hover {
  text-decoration: underline;
}

.moments-post-content {
  font-size: 15px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  margin-bottom: 8px;
  padding-left: 54px;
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
  color: #576b95;
  font-size: 14px;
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
  gap: 3px;
  margin-bottom: 8px;
  padding-left: 54px;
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
  border-radius: 2px;
}

.moments-post-image {
  width: 100%;
  aspect-ratio: 1;
  object-fit: cover;
  cursor: pointer;
  transition: opacity 0.2s;
  background-color: #f0f0f0;
}

.moments-post-image:hover {
  opacity: 0.85;
}

.moments-post-footer {
  display: flex;
  justify-content: space-between;
  align-items: center;
  padding-left: 54px;
  min-height: 28px;
}

.moments-post-date {
  font-size: 12px;
  color: #b2b2b2;
  flex-shrink: 0;
}

.moments-post-actions {
  display: flex;
  align-items: center;
  gap: 4px;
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
  padding: 4px 8px;
  border-radius: 2px;
  color: #999999;
  transition: all 0.2s ease;
}

.moments-like-btn.active {
  color: #ff4d4f;
}

.moments-like-btn:hover,
.moments-comment-btn:hover,
.moments-view-btn:hover {
  background-color: #f7f7f7;
}

.moments-delete-btn {
  color: #f44336;
}

.moments-delete-btn:hover {
  background-color: #fbe9e7;
}

.moments-like-btn svg,
.moments-comment-btn svg,
.moments-delete-btn svg,
.moments-view-btn svg {
  margin-right: 3px;
  width: 14px;
  height: 14px;
}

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

.moments-comment {
  display: flex;
  margin-bottom: 6px;
  padding: 6px 8px;
  border-radius: 3px;
  background-color: #f7f7f7;
  animation: wxFadeIn 0.2s ease;
}

.moments-comment .initials-avatar {
  width: 28px;
  height: 28px;
  min-width: 28px;
  font-size: 12px;
  margin-right: 8px;
}

.moments-comment-content {
  flex: 1;
  min-width: 0;
}

.moments-comment-username {
  font-weight: 500;
  font-size: 13px;
  color: #576b95;
  cursor: pointer;
  margin-right: 4px;
}

.moments-comment-username:hover {
  text-decoration: underline;
}

.moments-comment-text {
  font-size: 14px;
  color: #333333;
}

.moments-comment-form {
  display: flex;
  align-items: center;
  margin-top: 6px;
  max-height: 0;
  overflow: hidden;
  transition: max-height 0.3s ease;
  padding-left: 54px;
}

.moments-comment-form.expanded {
  max-height: 60px;
}

.moments-comment-input {
  flex: 1;
  padding: 6px 12px;
  border: 1px solid #e6e6e6;
  border-radius: 4px;
  outline: none;
  font-size: 14px;
  transition: all 0.2s ease;
  background-color: #f7f7f7;
}

.moments-comment-input:focus {
  border-color: #576b95;
  background-color: #fff;
}

.moments-comment-submit {
  margin-left: 8px;
  padding: 6px 14px;
  background-color: #576b95;
  color: white;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 13px;
  transition: all 0.2s ease;
  white-space: nowrap;
}

.moments-comment-submit:hover {
  background-color: #456184;
}

.moments-empty-state {
  text-align: center;
  padding: 60px 20px;
  background-color: #ffffff;
  margin: 16px 0;
  border-radius: 8px;
  box-shadow: 0 1px 6px rgba(0, 0, 0, 0.06);
}

.moments-empty-icon {
  margin-bottom: 16px;
}

.moments-empty-text {
  font-size: 15px;
  color: #999999;
  margin-bottom: 20px;
}

.moments-empty-btn {
  padding: 8px 18px;
  background-color: #576b95;
  color: white;
  border: none;
  border-radius: 4px;
  cursor: pointer;
  font-size: 14px;
  display: inline-flex;
  align-items: center;
  transition: all 0.2s ease;
}

.moments-empty-btn:hover {
  background-color: #456184;
}

.moments-modal {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background-color: rgba(0, 0, 0, 0.5);
  display: none;
  justify-content: center;
  align-items: center;
  z-index: 1000;
  opacity: 0;
  transition: opacity 0.25s ease;
}

.moments-modal.active {
  display: flex;
  opacity: 1;
}

.moments-modal-content {
  background-color: white;
  border-radius: 8px;
  width: 90%;
  max-width: 500px;
  max-height: 90vh;
  overflow-y: auto;
  transform: translateY(20px);
  transition: transform 0.25s ease;
  position: relative;
}

.moments-modal.active .moments-modal-content {
  transform: translateY(0);
}

.moments-modal-header {
  padding: 14px 16px;
  border-bottom: 1px solid #e6e6e6;
  display: flex;
  justify-content: space-between;
  align-items: center;
}

.moments-modal-title {
  font-size: 17px;
  font-weight: 500;
  margin: 0;
}

.moments-modal-close {
  background: none;
  border: none;
  font-size: 22px;
  cursor: pointer;
  color: #999999;
  padding: 0 4px;
}

.moments-modal-close:hover {
  color: #333333;
}

.moments-modal-body {
  padding: 16px;
}

.moments-modal-footer {
  padding: 12px 16px;
  border-top: 1px solid #e6e6e6;
  display: flex;
  justify-content: flex-end;
  gap: 10px;
}

.moments-modal-btn {
  padding: 7px 16px;
  border-radius: 4px;
  cursor: pointer;
  font-size: 14px;
  transition: all 0.2s ease;
}

.moments-modal-btn-primary {
  background-color: #576b95;
  color: white;
  border: none;
}

.moments-modal-btn-primary:hover {
  background-color: #456184;
}

.moments-modal-btn-primary:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.moments-modal-btn-secondary {
  background-color: #f7f7f7;
  color: #333333;
  border: 1px solid #e6e6e6;
}

.moments-modal-btn-secondary:hover {
  background-color: #e0e0e0;
}

.post-form-group {
  margin-bottom: 14px;
}

.post-form-textarea {
  width: 100%;
  min-height: 120px;
  padding: 10px;
  border: 1px solid #e6e6e6;
  border-radius: 4px;
  resize: vertical;
  font-size: 15px;
  transition: all 0.2s ease;
  line-height: 1.6;
  box-sizing: border-box;
}

.post-form-textarea:focus {
  border-color: #576b95;
  outline: none;
}

.post-form-image-upload {
  display: none;
}

.post-form-image-label {
  display: inline-flex;
  align-items: center;
  padding: 6px 14px;
  background-color: #f7f7f7;
  color: #333333;
  border-radius: 4px;
  cursor: pointer;
  font-size: 14px;
  transition: all 0.2s ease;
  border: 1px solid #e6e6e6;
}

.post-form-image-label:hover {
  background-color: #e0e0e0;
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
  border-radius: 3px;
}

.post-form-image-remove {
  position: absolute;
  top: -8px;
  right: -8px;
  width: 22px;
  height: 22px;
  background-color: #f44336;
  color: white;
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
  font-size: 15px;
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
  border-radius: 3px;
  cursor: pointer;
}

.post-view-image:hover {
  opacity: 0.9;
}

.moments-image-modal {
  position: fixed;
  top: 0;
  left: 0;
  right: 0;
  bottom: 0;
  background-color: rgba(0, 0, 0, 0.92);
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
  color: white;
  font-size: 28px;
  cursor: pointer;
  opacity: 0.8;
}

.moments-image-modal-close:hover {
  opacity: 1;
}

.moments-toast {
  position: fixed;
  bottom: 80px;
  left: 50%;
  transform: translateX(-50%);
  background-color: rgba(0, 0, 0, 0.75);
  color: white;
  padding: 10px 20px;
  border-radius: 6px;
  font-size: 14px;
  opacity: 0;
  transition: opacity 0.3s ease;
  z-index: 1002;
  pointer-events: none;
  white-space: nowrap;
}

.moments-toast.show {
  opacity: 1;
}

@media (max-width: 600px) {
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
  .moments-post {
    padding: 12px 12px 10px 12px;
  }
  .moments-post-images[data-count="1"] {
    max-width: 100%;
  }
  .moments-modal-content {
    width: 95%;
  }
}
</style>