<template>
  <div class="adm-page">
    <div class="adm-page-inner">
      <div class="adm-page-head">
        <h2>群聊管理</h2>
        <span class="adm-page-hint">查看平台全部群聊、聊天记录，并支持强制解散</span>
      </div>

      <div class="adm-card" style="--i: 0">
        <div class="adm-card-head">
          <h3 class="adm-card-title"><i class="fas fa-comments"></i> 群聊列表</h3>
        </div>

        <div class="adm-toolbar">
          <div class="adm-search">
            <i class="fas fa-magnifying-glass"></i>
            <input
              class="adm-input"
              type="text"
              v-model="searchQuery"
              placeholder="搜索群名或群主..."
              @input="handleSearch"
            >
          </div>
        </div>

        <div class="adm-table-wrap" :class="{ loading: tableLoading }">
          <table class="adm-table">
            <thead>
              <tr>
                <th>群 ID</th>
                <th>群聊名称</th>
                <th>群主</th>
                <th>人数</th>
                <th>小悠机器人</th>
                <th>创建时间</th>
                <th>操作</th>
              </tr>
            </thead>
            <tbody>
              <tr v-if="groups.length === 0">
                <td colspan="7" class="adm-empty">没有找到匹配的群聊</td>
              </tr>
              <tr v-for="g in groups" :key="g.id">
                <td>{{ g.id }}</td>
                <td>
                  <div class="adm-user-name">{{ g.name }}</div>
                  <div v-if="g.description" class="adm-user-account">{{ g.description }}</div>
                </td>
                <td>{{ g.owner }}</td>
                <td>{{ g.totalMembers }}</td>
                <td>
                  <span class="adm-tag" :class="g.botEnabled ? 'adm-tag-ok' : 'adm-tag-idle'">
                    {{ g.botEnabled ? '已开启' : '未开启' }}
                  </span>
                </td>
                <td>{{ formatTime(g.createdAt) }}</td>
                <td>
                  <div class="adm-actions">
                    <button class="adm-btn adm-btn-sm" @click="viewDetail(g)">
                      <i class="fas fa-circle-info"></i> 详情
                    </button>
                    <button class="adm-btn adm-btn-sm" @click="openMessages(g)">
                      <i class="fas fa-comment-dots"></i> 消息
                    </button>
                    <button class="adm-btn adm-btn-sm adm-btn-danger" @click="prepareDisband(g)">
                      <i class="fas fa-trash"></i> 解散
                    </button>
                  </div>
                </td>
              </tr>
            </tbody>
          </table>
        </div>

        <div class="adm-pager" v-if="totalPages > 1">
          <button class="adm-btn adm-btn-sm" :disabled="page <= 1" @click="loadGroups(page - 1)">上一页</button>
          <span class="adm-pager-info">第 {{ page }} / {{ totalPages }} 页（共 {{ total }} 条）</span>
          <button class="adm-btn adm-btn-sm" :disabled="page >= totalPages" @click="loadGroups(page + 1)">下一页</button>
        </div>
      </div>
    </div>

    <!-- 群详情 -->
    <div class="adm-modal-overlay" :class="{ show: showDetail }" @click.self="showDetail = false">
      <div class="adm-modal">
        <div class="adm-modal-head">
          <h3>群聊详情</h3>
          <button class="adm-modal-close" @click="showDetail = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="adm-form-group">
            <label>群聊名称</label>
            <input class="adm-input" type="text" :value="detail.name" readonly>
          </div>
          <div class="adm-grid-2">
            <div class="adm-form-group">
              <label>群主</label>
              <input class="adm-input" type="text" :value="detail.owner" readonly>
            </div>
            <div class="adm-form-group">
              <label>群人数</label>
              <input class="adm-input" type="text" :value="detail.totalMembers" readonly>
            </div>
          </div>
          <div class="adm-grid-2">
            <div class="adm-form-group">
              <label>小悠机器人</label>
              <input class="adm-input" type="text" :value="detail.botEnabled ? '已开启' : '未开启'" readonly>
            </div>
            <div class="adm-form-group">
              <label>消息总数</label>
              <input class="adm-input" type="text" :value="detail.messageCount ?? '—'" readonly>
            </div>
          </div>
          <div class="adm-form-group">
            <label>群介绍</label>
            <textarea class="adm-textarea" :value="detail.description || '无'" readonly></textarea>
          </div>
          <div class="adm-form-group">
            <label>创建时间</label>
            <input class="adm-input" type="text" :value="formatTime(detail.createdAt)" readonly>
          </div>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" @click="showDetail = false">关闭</button>
        </div>
      </div>
    </div>

    <!-- 群消息管理 -->
    <div class="adm-modal-overlay" :class="{ show: showMessages }" @click.self="closeMessages">
      <div class="adm-modal adm-modal-lg">
        <div class="adm-modal-head">
          <h3>群聊消息 — {{ msgGroupName }}</h3>
          <button class="adm-modal-close" @click="closeMessages">&times;</button>
        </div>
        <div class="adm-modal-body">
          <div class="msg-toolbar">
            <span class="msg-hint">共 {{ msgTotal }} 条消息（第 {{ msgPage }}/{{ msgTotalPages || 1 }} 页）</span>
            <button class="adm-btn adm-btn-sm adm-btn-danger" :disabled="clearing" @click="prepareClearMessages">
              <i class="fas fa-trash-can"></i> {{ clearing ? '清空中...' : '清空全部消息' }}
            </button>
          </div>

          <div class="msg-list" :class="{ loading: msgLoading }">
            <div v-if="messages.length === 0" class="adm-empty">该群暂无消息</div>
            <div v-for="m in messages" :key="m.id" class="msg-item">
              <div class="msg-meta">
                <span class="msg-sender">{{ m.senderNickname || m.sender }}</span>
                <span class="msg-time">{{ formatTime(m.sentTime) }}</span>
                <span class="adm-tag msg-type">{{ msgTypeLabel(m.msgType) }}</span>
              </div>
              <div class="msg-content">{{ m.content || msgMediaLabel(m.msgType) }}</div>
              <button class="adm-btn adm-btn-sm adm-btn-danger" :disabled="deletingMsgId === m.id" @click="deleteMessage(m)">
                <i class="fas fa-xmark"></i> {{ deletingMsgId === m.id ? '删除中' : '删除' }}
              </button>
            </div>
          </div>

          <div class="adm-pager" v-if="msgTotalPages > 1">
            <button class="adm-btn adm-btn-sm" :disabled="msgPage <= 1" @click="loadMessages(msgPage - 1)">上一页</button>
            <button class="adm-btn adm-btn-sm" :disabled="msgPage >= msgTotalPages" @click="loadMessages(msgPage + 1)">下一页</button>
          </div>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" @click="closeMessages">关闭</button>
        </div>
      </div>
    </div>

    <!-- 解散群聊确认 -->
    <div class="adm-modal-overlay" :class="{ show: showDisband }" @click.self="closeDisband">
      <div class="adm-modal">
        <div class="adm-modal-head">
          <h3>强制解散群聊</h3>
          <button class="adm-modal-close" @click="closeDisband">&times;</button>
        </div>
        <div class="adm-modal-body">
          <p class="disband-warning">
            <i class="fas fa-triangle-exclamation"></i>
            即将解散群聊「{{ disbandGroup.name }}」。解散后成员关系、群主关系、入群申请与机器人绑定都会被删除，操作不可撤销。
          </p>
          <div class="adm-form-group">
            <label>群聊消息处理方式</label>
            <div class="disband-options">
              <label class="disband-option" :class="{ active: keepMessages === true }">
                <input type="radio" v-model="keepMessages" :value="true">
                <span><strong>保留消息</strong><em>解散群聊，但保留全部聊天记录</em></span>
              </label>
              <label class="disband-option" :class="{ active: keepMessages === false }">
                <input type="radio" v-model="keepMessages" :value="false">
                <span><strong>不保留消息</strong><em>解散群聊，并分批删除全部聊天记录</em></span>
              </label>
            </div>
          </div>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" :disabled="disbanding" @click="closeDisband">取消</button>
          <button class="adm-btn adm-btn-danger" :disabled="disbanding" @click="confirmDisband">
            <i class="fas fa-trash"></i> {{ disbanding ? disbandProgress : '确认解散' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 清空消息确认 -->
    <div class="adm-modal-overlay" :class="{ show: showClearConfirm }" @click.self="showClearConfirm = false">
      <div class="adm-modal adm-modal-sm">
        <div class="adm-modal-head">
          <h3>清空全部消息</h3>
          <button class="adm-modal-close" @click="showClearConfirm = false">&times;</button>
        </div>
        <div class="adm-modal-body">
          <p class="disband-warning">确定清空群聊「{{ msgGroupName }}」的全部消息吗？此操作不可撤销。</p>
        </div>
        <div class="adm-modal-foot">
          <button class="adm-btn" @click="showClearConfirm = false">取消</button>
          <button class="adm-btn adm-btn-danger" @click="confirmClearMessages">确认清空</button>
        </div>
      </div>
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
const groups = ref([])
const searchQuery = ref('')
const page = ref(1)
const total = ref(0)
const totalPages = ref(0)
const tableLoading = ref(false)
let searchTimer = null

// 详情
const showDetail = ref(false)
const detail = ref({})

// 消息管理
const showMessages = ref(false)
const msgGroupId = ref(null)
const msgGroupName = ref('')
const messages = ref([])
const msgPage = ref(1)
const msgTotal = ref(0)
const msgTotalPages = ref(0)
const msgLoading = ref(false)
const deletingMsgId = ref(null)
const clearing = ref(false)
const showClearConfirm = ref(false)

// 解散
const showDisband = ref(false)
const disbandGroup = ref({})
const keepMessages = ref(true)
const disbanding = ref(false)
const disbandProgress = ref('解散中...')
let disbandTimer = null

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

function msgTypeLabel(type) {
  return ({ 1: '文本', 2: '图片', 3: '语音', 4: '视频' })[type] || '文本'
}

function msgMediaLabel(type) {
  return ({ 2: '[图片]', 3: '[语音]', 4: '[视频]' })[type] || ''
}

function handleSearch() {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => loadGroups(1), 350)
}

async function loadGroups(targetPage = page.value) {
  const currentPage = Math.max(1, Number(targetPage) || 1)
  try {
    tableLoading.value = true
    const params = new URLSearchParams({ page: String(currentPage), size: String(PAGE_SIZE) })
    const keyword = searchQuery.value.trim()
    if (keyword) params.set('keyword', keyword)

    const response = await api.get(`/admin/groups?${params.toString()}`)
    if (!response.ok) {
      if (response.status === 401) router.push('/admin-login')
      throw new Error('获取群聊数据失败')
    }
    const data = await response.json()
    groups.value = data.records || []
    page.value = data.page ?? currentPage
    total.value = data.total ?? 0
    totalPages.value = data.totalPages ?? 0
  } catch (error) {
    showToast(error.message, true)
    console.error('加载群聊数据错误:', error)
  } finally {
    tableLoading.value = false
  }
}

async function viewDetail(g) {
  try {
    const response = await api.get(`/admin/groups/${g.id}`)
    if (!response.ok) throw new Error('获取群详情失败')
    detail.value = await response.json() || {}
    showDetail.value = true
  } catch (error) {
    showToast(error.message, true)
  }
}

function openMessages(g) {
  msgGroupId.value = g.id
  msgGroupName.value = g.name
  messages.value = []
  msgPage.value = 1
  showMessages.value = true
  loadMessages(1)
}

function closeMessages() {
  showMessages.value = false
  msgGroupId.value = null
}

async function loadMessages(targetPage = msgPage.value) {
  if (!msgGroupId.value) return
  const currentPage = Math.max(1, Number(targetPage) || 1)
  try {
    msgLoading.value = true
    const response = await api.get(`/admin/groups/${msgGroupId.value}/messages?page=${currentPage}&size=${PAGE_SIZE}`)
    if (!response.ok) throw new Error('获取消息失败')
    const data = await response.json()
    messages.value = data.records || []
    msgPage.value = data.page ?? currentPage
    msgTotal.value = data.total ?? 0
    msgTotalPages.value = data.totalPages ?? 0
  } catch (error) {
    showToast(error.message, true)
  } finally {
    msgLoading.value = false
  }
}

async function deleteMessage(m) {
  if (deletingMsgId.value) return
  try {
    deletingMsgId.value = m.id
    const response = await api.post(`/admin/groups/${msgGroupId.value}/messages/delete/${m.id}`)
    if (!response.ok) {
      const err = await response.json()
      throw new Error(err.message || '删除失败')
    }
    showToast('消息已删除')
    if (messages.value.length <= 1 && msgPage.value > 1) loadMessages(msgPage.value - 1)
    else loadMessages(msgPage.value)
  } catch (error) {
    showToast(error.message, true)
  } finally {
    deletingMsgId.value = null
  }
}

function prepareClearMessages() {
  showClearConfirm.value = true
}

async function confirmClearMessages() {
  if (clearing.value) return
  try {
    clearing.value = true
    showClearConfirm.value = false
    const response = await api.post(`/admin/groups/${msgGroupId.value}/messages/clear`)
    if (!response.ok) {
      const err = await response.json()
      throw new Error(err.message || '清空失败')
    }
    const data = await response.json()
    showToast(data?.message || '已清空全部消息')
    msgPage.value = 1
    await loadMessages(1)
  } catch (error) {
    showToast(error.message, true)
  } finally {
    clearing.value = false
  }
}

function prepareDisband(g) {
  disbandGroup.value = g
  keepMessages.value = true
  disbandProgress.value = '解散中...'
  showDisband.value = true
}

function closeDisband() {
  if (disbanding.value) return
  showDisband.value = false
}

/**
 * 强制解散群聊。不保留消息时后端需分批删除，耗时可能很长，
 * 因此给该请求挂 3 小时超时的 AbortController（通过 api.post 的 options.signal 透传给 fetch）。
 */
async function confirmDisband() {
  if (disbanding.value) return
  const gid = disbandGroup.value.id
  const controller = new AbortController()
  const timeoutMs = 3 * 60 * 60 * 1000
  let seconds = 0
  disbanding.value = true
  disbandProgress.value = '解散中 0s...'
  // 进度提示：每 10 秒刷新一次，避免用户以为卡死
  disbandTimer = setInterval(() => {
    seconds += 10
    disbandProgress.value = `解散中 ${seconds}s...`
  }, 10000)
  const abortTimer = setTimeout(() => controller.abort(), timeoutMs)

  try {
    const response = await api.post(`/admin/groups/${gid}/disband?keepMessages=${keepMessages.value}`, {}, { signal: controller.signal })
    if (!response.ok) {
      const err = await response.json()
      throw new Error(err.message || '解散失败')
    }
    showToast('群聊已解散')
    showDisband.value = false
    if (showDetail.value) showDetail.value = false
    if (showMessages.value) closeMessages()
    await loadGroups(page.value)
  } catch (error) {
    if (error.name === 'AbortError') {
      showToast('请求超时（3 小时），请检查后端处理结果', true)
    } else {
      showToast(error.message, true)
    }
  } finally {
    clearTimeout(abortTimer)
    clearInterval(disbandTimer)
    disbandTimer = null
    disbanding.value = false
  }
}

onMounted(() => {
  if (!checkAdminLogin()) return
  loadGroups(1)
})

onUnmounted(() => {
  if (searchTimer) clearTimeout(searchTimer)
  if (disbandTimer) clearInterval(disbandTimer)
})
</script>

<style scoped>
.adm-tag-ok { color: var(--adm-ok, #16a34a); }
.adm-tag-idle { color: var(--adm-text-3, #9aa1af); }
.adm-modal-lg { max-width: 720px; }
.adm-modal-sm { max-width: 420px; }
.msg-toolbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
}
.msg-hint { font-size: 13px; color: var(--adm-text-2, #6b7280); }
.msg-list { display: flex; flex-direction: column; gap: 8px; max-height: 480px; overflow-y: auto; }
.msg-list.loading { opacity: 0.6; }
.msg-item {
  display: flex;
  align-items: flex-start;
  gap: 12px;
  padding: 10px 12px;
  border: 1px solid var(--adm-line, #edeff3);
  border-radius: 10px;
}
.msg-meta { display: flex; flex-direction: column; gap: 2px; min-width: 120px; }
.msg-sender { font-size: 13px; font-weight: 600; color: var(--adm-text, #1f2430); }
.msg-time { font-size: 11px; color: var(--adm-text-3, #9aa1af); }
.msg-type { align-self: flex-start; font-size: 11px; }
.msg-content { flex: 1; font-size: 13px; color: var(--adm-text-2, #6b7280); word-break: break-word; }
.disband-warning {
  display: flex;
  gap: 8px;
  padding: 12px;
  margin: 0 0 16px;
  border-radius: 10px;
  background: #fff5f5;
  color: #b42318;
  font-size: 13px;
  line-height: 1.6;
}
.disband-options { display: flex; flex-direction: column; gap: 10px; }
.disband-option {
  display: flex;
  align-items: flex-start;
  gap: 10px;
  padding: 12px;
  border: 1px solid var(--adm-line, #edeff3);
  border-radius: 10px;
  cursor: pointer;
}
.disband-option.active { border-color: var(--adm-danger, #e5484d); background: #fff8f8; }
.disband-option input { margin-top: 2px; }
.disband-option span { display: flex; flex-direction: column; gap: 3px; }
.disband-option strong { font-size: 13px; color: var(--adm-text, #1f2430); }
.disband-option em { font-size: 12px; font-style: normal; color: var(--adm-text-2, #6b7280); }
</style>
