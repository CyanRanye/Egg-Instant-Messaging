<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>广场管理</h2>
        <span class="adm-page-hint">查看平台广场帖子与留言，支持删除违规内容</span>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-card-head">
          <h3 class="adm-card-title"><i class="fas fa-globe"></i> 广场帖子</h3>
        </div>

        <div class="adm-toolbar">
          <div class="adm-search">
            <i class="fas fa-magnifying-glass"></i>
            <input
              class="adm-input"
              type="text"
              v-model="searchQuery"
              placeholder="搜索帖子正文或作者..."
              @input="handleSearch"
            >
          </div>
          <div class="adm-seg">
            <button
              v-for="opt in visibilityOptions"
              :key="opt.value"
              :class="{ active: currentVisibility === opt.value }"
              @click="selectVisibility(opt.value)"
            >{{ opt.label }}</button>
          </div>
        </div>

        <div class="adm-table-wrap" :class="{ loading: tableLoading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>帖子 ID</th>
                <th>内容摘要</th>
                <th>作者</th>
                <th>可见性</th>
                <th>IP属地</th>
                <th>留言数</th>
                <th>发布时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-if="posts.length === 0">
                <td colspan="8" class="adm-empty">没有找到匹配的帖子</td>
              </tr>
              <tr v-for="p in posts" :key="p.id">
                <td>{{ p.id }}</td>
                <td>
                  <div class="post-excerpt">{{ excerpt(p.content) || '[图片/语音]' }}</div>
                  <div v-if="p.images && p.images.length" class="post-sub"><i class="fas fa-image"></i> {{ p.images.length }} 张图</div>
                  <div v-if="p.voice" class="post-sub"><i class="fas fa-microphone"></i> 语音</div>
                </td>
                <td>
                  <div class="adm-user-name">{{ p.nickname || p.username }}</div>
                  <div class="adm-user-account">账户号：{{ p.username }}</div>
                </td>
                <td><span class="adm-tag" :class="visibilityClass(p.visibility)">{{ visibilityLabel(p.visibility) }}</span></td>
                <td>{{ p.ipRegion || '未知' }}</td>
                <td>{{ p.commentCount ?? 0 }}</td>
                <td>{{ formatTime(p.createdAt) }}</td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm" @click="viewDetail(p)">
                      <i class="fas fa-eye"></i> 详情
                    </button>
                    <button class="adm-btn adm-btn-sm adm-btn-danger" @click="prepareDelete(p)">
                      <i class="fas fa-trash"></i> 删除
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <div class="adm-pager" v-if="totalPages > 1">
          <button class="adm-btn adm-btn-sm" :disabled="page <= 1" @click="loadPosts(page - 1)">上一页</button>
          <span class="adm-pager-info">第 {{ page }} / {{ totalPages }} 页（共 {{ total }} 条）</span>
          <button class="adm-btn adm-btn-sm" :disabled="page >= totalPages" @click="loadPosts(page + 1)">下一页</button>
        </div>
      </div>
    </div>

    <!-- 帖子详情 -->
    <div class="adm-modal-overlay" :class="{ show: showDetail }" @click.self="closeDetail">
      <div class="adm-modal adm-modal-lg">
        <div class="adm-modal-head">
          <h3>帖子详情</h3>
          <button class="adm-modal-close" @click="closeDetail">&times;</button>
        </div>
        <div class="adm-modal-body" :class="{ loading: detailLoading }">
          <div class="adm-grid-2">
            <div class="adm-form-group">
              <label>作者</label>
              <input class="adm-input" type="text" :value="detail.nickname || detail.username" readonly>
            </div>
            <div class="adm-form-group">
              <label>发布时间</label>
              <input class="adm-input" type="text" :value="formatTime(detail.createdAt)" readonly>
            </div>
          </div>
          <div class="adm-grid-2">
            <div class="adm-form-group">
              <label>可见性</label>
              <input class="adm-input" type="text" :value="visibilityLabel(detail.visibility)" readonly>
            </div>
            <div class="adm-form-group">
              <label>IP 属地 / 留言数</label>
              <input class="adm-input" type="text" :value="`${detail.ipRegion || '未知'} / ${detail.commentCount ?? 0} 条`" readonly>
            </div>
          </div>

          <div class="adm-form-group">
            <label>帖子正文</label>
            <div class="post-content-box">{{ detail.content || '（无正文）' }}</div>
          </div>

          <div v-if="detail.imageUrls && detail.imageUrls.length" class="adm-form-group">
            <label>图片（{{ detail.imageUrls.length }} 张）</label>
            <div class="post-images">
              <img v-for="(url, i) in detail.imageUrls" :key="i" :src="url" :alt="'图片' + (i + 1)" @click="previewImage = url">
            </div>
          </div>

          <div v-if="detail.voiceUrl" class="adm-form-group">
            <label>语音（{{ detail.voiceDuration || 0 }} 秒）</label>
            <audio :src="detail.voiceUrl" controls style="width:100%"></audio>
          </div>

          <div class="adm-form-group">
            <label>全部留言（共 {{ commentTotal }} 条）</label>
            <div class="comment-list">
              <div v-if="comments.length === 0" class="adm-empty">暂无留言</div>
              <div v-for="c in comments" :key="c.id" class="comment-item">
                <div class="comment-meta">
                  <strong>{{ c.nickname || c.username }}</strong>
                  <span>{{ formatTime(c.createdAt) }}</span>
                  <span v-if="c.ipRegion" class="comment-region">{{ c.ipRegion }}</span>
                </div>
                <div class="comment-content">{{ c.content }}</div>
              </div>
            </div>
            <div class="adm-pager" v-if="commentTotalPages > 1">
              <button class="adm-btn adm-btn-sm" :disabled="commentPage <= 1" @click="loadComments(commentPage - 1)">上一页</button>
              <span class="adm-pager-info">第 {{ commentPage }} / {{ commentTotalPages }} 页</span>
              <button class="adm-btn adm-btn-sm" :disabled="commentPage >= commentTotalPages" @click="loadComments(commentPage + 1)">下一页</button>
            </div>
          </div>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn adm-btn-danger" @click="prepareDelete(detail)"><i class="fas fa-trash"></i> 删除该帖</button>
          <button class="adm-btn" @click="closeDetail">关闭</button>
        </div>
      </div>
    </div>

    <!-- 删除确认 -->
    <div class="adm-modal-overlay" :class="{ show: showDelete }" @click.self="showDelete = false">
      <div class="adm-modal adm-modal-sm">
        <div class="adm-modal-head">
          <h3>删除帖子</h3>
          <button class="adm-modal-close" @click="showDelete = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <p class="danger-warning">
            <i class="fas fa-triangle-exclamation"></i>
            确定删除该帖子吗？帖子正文、全部留言以及关联的图片/语音文件都会被删除，操作不可撤销。
          </p>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" :disabled="deleting" @click="showDelete = false">取消</button>
          <button class="adm-btn adm-btn-danger" :disabled="deleting" @click="confirmDelete">
            <i class="fas fa-trash"></i> {{ deleting ? '删除中...' : '确认删除' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 图片预览 -->
    <div class="img-preview" v-if="previewImage" @click="previewImage = ''">
      <img :src="previewImage" alt="预览">
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted } from 'vue'
import { useRouter } from 'vue-router'
import { api } from '@/js/common/api-client.js'
import { getAccessToken } from '@/js/common/token-manager.js'

const router = useRouter()

const PAGE_SIZE = 20
const posts = ref([])
const searchQuery = ref('')
const currentVisibility = ref('all')
const visibilityOptions = [
  { value: 'all', label: '全部' },
  { value: '1', label: '公开' },
  { value: '2', label: '仅好友' },
  { value: '3', label: '私密' },
]
const page = ref(1)
const total = ref(0)
const totalPages = ref(0)
const tableLoading = ref(false)
let searchTimer = null

// 详情
const showDetail = ref(false)
const detailLoading = ref(false)
const detail = ref({})
const comments = ref([])
const commentPage = ref(1)
const commentTotal = ref(0)
const commentTotalPages = ref(0)
const previewImage = ref('')

// 删除
const showDelete = ref(false)
const deletingPost = ref({})
const deleting = ref(false)

function checkAdminLogin() {
  const token = getAccessToken()
  if (!token) {
    router.push('/admin-login')
    return false
  }
  return true
}

function showToast(message, isError = false) {
  window.parent.postMessage({ type: 'showToast', message, isError }, '*')
}

function formatTime(value) {
  if (!value) return '—'
  const d = new Date(value)
  if (isNaN(d.getTime())) return value
  return d.toLocaleString('zh-CN', { hour12: false })
}

function excerpt(content) {
  if (!content) return ''
  return content.length > 60 ? content.slice(0, 60) + '…' : content
}

function visibilityLabel(v) {
  return ({ 1: '公开', 2: '仅限好友', 3: '私密' })[v] || '公开'
}

function visibilityClass(v) {
  return ({ 1: 'adm-tag-ok', 2: 'adm-tag-info', 3: 'adm-tag-danger' })[v] || 'adm-tag-ok'
}

function handleSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => loadPosts(1), 350)
}

function selectVisibility(value) {
  currentVisibility.value = value
  loadPosts(1)
}

async function loadPosts(targetPage = page.value) {
  const currentPage = Math.max(1, Number(targetPage) || 1)
  try {
    tableLoading.value = true
    const params = new URLSearchParams({ page: String(currentPage), size: String(PAGE_SIZE) })
    if (currentVisibility.value !== 'all') params.set('visibility', currentVisibility.value)
    const keyword = searchQuery.value.trim()
    if (keyword) params.set('keyword', keyword)

    const response = await api.get(`/admin/plaza/posts?${params.toString()}`)
    if (!response.ok) {
      if (response.status === 401) router.push('/admin-login')
      throw new Error('获取帖子数据失败')
    }
    const data = await response.json()
    posts.value = data.records || []
    page.value = data.page ?? currentPage
    total.value = data.total ?? 0
    totalPages.value = data.totalPages ?? 0
  } catch (error) {
    showToast(error.message, true)
    console.error('加载帖子数据错误:', error)
  } finally {
    tableLoading.value = false
  }
}

async function viewDetail(p) {
  try {
    detailLoading.value = true
    showDetail.value = true
    const response = await api.get(`/admin/plaza/post/${p.id}`)
    if (!response.ok) throw new Error('获取帖子详情失败')
    detail.value = await response.json() || {}
    commentPage.value = 1
    await loadComments(1)
  } catch (error) {
    showToast(error.message, true)
  } finally {
    detailLoading.value = false
  }
}

function closeDetail() {
  showDetail.value = false
  previewImage.value = ''
}

async function loadComments(targetPage = commentPage.value) {
  const pid = detail.value.id
  if (!pid) return
  const currentPage = Math.max(1, Number(targetPage) || 1)
  try {
    const response = await api.get(`/admin/plaza/post/${pid}/comments?page=${currentPage}&size=10`)
    if (!response.ok) throw new Error('获取留言失败')
    const data = await response.json()
    comments.value = data.records || []
    commentPage.value = data.page ?? currentPage
    commentTotal.value = data.total ?? 0
    commentTotalPages.value = data.totalPages ?? 0
  } catch (error) {
    showToast(error.message, true)
  }
}

function prepareDelete(p) {
  deletingPost.value = p
  showDelete.value = true
}

async function confirmDelete() {
  if (deleting.value) return
  const pid = deletingPost.value.id
  if (!pid) return
  try {
    deleting.value = true
    const response = await api.post(`/admin/plaza/post/delete/${pid}`)
    if (!response.ok) {
      const err = await response.json()
      throw new Error(err.message || '删除失败')
    }
    const data = await response.json()
    showToast(data?.message || '帖子已删除')
    showDelete.value = false
    showDetail.value = false
    await loadPosts(page.value)
  } catch (error) {
    showToast(error.message, true)
  } finally {
    deleting.value = false
  }
}

onMounted(() => {
  if (!checkAdminLogin()) return
  loadPosts(1)
})

onUnmounted(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
</script>

<style scoped>
.adm-tag-ok { color: var(--adm-ok, #16a34a); }
.adm-tag-info { color: var(--adm-accent, #2f6bff); }
.adm-tag-danger { color: var(--adm-danger, #e5484d); }
.adm-modal-lg { max-width: 720px; }
.adm-modal-sm { max-width: 440px; }
.post-excerpt { font-size: 13px; color: var(--adm-text, #1f2430); max-width: 320px; word-break: break-word; }
.post-sub { font-size: 11px; color: var(--adm-text-3, #9aa1af); margin-top: 3px; }
.post-sub i { margin-right: 3px; }
.post-content-box {
  padding: 12px;
  border: 1px solid var(--adm-line, #edeff3);
  border-radius: 10px;
  background: var(--adm-line-2, #f4f6f9);
  font-size: 13px;
  line-height: 1.7;
  white-space: pre-wrap;
  word-break: break-word;
  max-height: 260px;
  overflow-y: auto;
}
.post-images { display: flex; flex-wrap: wrap; gap: 8px; }
.post-images img {
  width: 96px; height: 96px; object-fit: cover;
  border-radius: 8px; cursor: pointer; border: 1px solid var(--adm-line, #edeff3);
}
.comment-list { display: flex; flex-direction: column; gap: 8px; max-height: 320px; overflow-y: auto; }
.comment-item {
  padding: 10px 12px;
  border: 1px solid var(--adm-line, #edeff3);
  border-radius: 10px;
}
.comment-meta { display: flex; align-items: center; gap: 10px; font-size: 12px; color: var(--adm-text-3, #9aa1af); }
.comment-meta strong { color: var(--adm-text, #1f2430); font-size: 13px; }
.comment-region { margin-left: auto; }
.comment-content { margin-top: 5px; font-size: 13px; color: var(--adm-text-2, #6b7280); word-break: break-word; }
.danger-warning {
  display: flex; gap: 8px; padding: 12px; margin: 0;
  border-radius: 10px; background: #fff5f5; color: #b42318;
  font-size: 13px; line-height: 1.6;
}
.img-preview {
  position: fixed; inset: 0; z-index: 9999;
  background: rgba(0, 0, 0, 0.82);
  display: flex; align-items: center; justify-content: center;
  cursor: zoom-out;
}
.img-preview img { max-width: 90%; max-height: 90%; object-fit: contain; }
</style>
