<template>
  <Teleport to="body">
    <Transition name="ra-fade">
      <div v-if="visible" class="ra-overlay" @click.self="close">
        <div class="ra-card" role="dialog" aria-modal="true" :aria-label="cfg.title">
          <!-- 头部 -->
          <div class="ra-head">
            <div class="ra-head-title">
              <span class="ra-icon" :class="{ 'ra-icon-group': isGroup }">
                <i :class="cfg.icon"></i>
              </span>
              <div>
                <h3>{{ cfg.title }}</h3>
                <p v-if="contextName" class="ra-sub">{{ cfg.subtitleWith(contextName) }}</p>
                <p v-else class="ra-sub">{{ cfg.subtitle }}</p>
              </div>
            </div>
            <button class="ra-close" title="关闭" @click="close">
              <i class="fas fa-times"></i>
            </button>
          </div>

          <!-- 档位选择 -->
          <div class="ra-window">
            <span class="ra-window-label">参考范围</span>
            <div class="ra-seg">
              <button
                v-for="opt in windowOptions"
                :key="opt"
                class="ra-seg-item"
                :class="{ active: windowSize === opt }"
                :disabled="streaming"
                @click="windowSize = opt"
              >
                最近 {{ opt }} 条
              </button>
            </div>
            <span class="ra-window-tip">{{ windowHint }}</span>
          </div>

          <!-- 提问 -->
          <div class="ra-ask">
            <textarea
              ref="questionRef"
              v-model="question"
              class="ra-input"
              rows="2"
              maxlength="500"
              :placeholder="cfg.placeholder"
              :disabled="streaming"
              @keydown="onKeydown"
            ></textarea>
            <div class="ra-ask-bar">
              <span class="ra-count">{{ question.length }}/500</span>
              <button
                v-if="!streaming"
                class="ra-btn ra-btn-primary"
                :disabled="(!question.trim() && !isGroup) || resolving"
                @click="generate"
              >
                <i class="fas fa-paper-plane"></i>
                {{ text ? '重新生成' : cfg.primaryLabel }}
              </button>
              <button v-else class="ra-btn ra-btn-stop" @click="stop">
                <i class="fas fa-stop"></i> 停止
              </button>
            </div>
          </div>

          <!-- 结果 -->
          <div v-if="status !== 'idle' || error" class="ra-result" ref="resultRef">
            <div v-if="error" class="ra-error">
              <i class="fas fa-exclamation-circle"></i>
              <span>{{ error }}</span>
              <button v-if="!streaming" class="ra-link" @click="generate">重试</button>
            </div>
            <div v-if="text" class="ra-text" :class="{ 'is-streaming': streaming }">{{ text }}</div>
            <div v-else-if="streaming && !error" class="ra-thinking">
              <span class="ra-dot"></span><span class="ra-dot"></span><span class="ra-dot"></span>
              {{ cfg.thinking }}
            </div>
            <div v-if="status === 'done' && usedCount > 0" class="ra-meta">
              {{ metaText }}
            </div>
          </div>

          <!-- 底部操作 -->
          <div class="ra-foot">
            <p class="ra-privacy">
              <i class="fas fa-shield-halved"></i>
              {{ privacyText }}
            </p>
            <div class="ra-actions">
              <button class="ra-btn ra-btn-ghost" :disabled="!text" @click="copy">
                <i :class="copied ? 'fas fa-check' : 'fas fa-copy'"></i>
                {{ copied ? '已复制' : '复制' }}
              </button>
              <!-- 群聊助手输出的是摘要，不是可以直接发出去的话，所以不提供「填入输入框」 -->
              <button v-if="cfg.allowInsert" class="ra-btn ra-btn-ghost" :disabled="!text" @click="insert">
                <i class="fas fa-pen"></i> 填入输入框
              </button>
            </div>
          </div>
        </div>
      </div>
    </Transition>
  </Teleport>
</template>

<script setup>
/**
 * ReplyAssistant —— AI 助手弹窗（对话小助手 / 群聊助手）
 *
 * 刻意不 import 私聊页或群聊页的任何东西：它只接收「快照函数」和「角色标识」，
 * 通过 close / insert 两个事件向外表达意图。两种场景共用一个组件、用 variant 区分，
 * 因为除了档位、文案和是否允许空提问之外，弹窗行为完全一致——复制一份
 * 七百行的弹窗只为改几行文案，以后每改一次交互都要改两个地方。
 */
import { ref, computed, watch, nextTick, onBeforeUnmount } from 'vue'
import { useAiAssist } from '@/composables/useAiAssist.js'
import { api } from '@/js/common/api-client.js'

const props = defineProps({
  visible: { type: Boolean, default: false },
  /** private=私聊对话小助手，group=群聊助手 */
  variant: { type: String, default: 'private' },
  /** 快照函数：(limit) => [{from, content, time}]，由宿主提供，保证打开时才取最新消息 */
  snapshot: { type: Function, default: null },
  /** 角色业务键；不传则自动取该类型下第一个启用的角色 */
  roleCode: { type: String, default: '' },
  /** 上下文名称：私聊是对方用户名，群聊是群名 */
  contextName: { type: String, default: '' },
  /** 群成员数，仅群聊使用，用于让模型知道这是多大的群 */
  memberCount: { type: Number, default: 0 }
})

const emit = defineEmits(['close', 'insert'])

const isGroup = computed(() => props.variant === 'group')

/** 两种形态的文案与档位差异集中在这里，模板里只引用 cfg */
const cfg = computed(() => isGroup.value ? {
  title: '群聊助手',
  icon: 'fas fa-layer-group',
  subtitle: '把这段群聊浓缩成能直接行动的重点',
  subtitleWith: (name) => `把「${name}」的聊天浓缩成重点`,
  placeholder: '可以不填。也可以问：刚才集合时间定了吗？',
  primaryLabel: '整理重点',
  thinking: '正在读这群人的聊天…',
  allowInsert: false,
  roleType: 2,
  windowOptions: [50, 100, 200],
  defaultWindow: 100
} : {
  title: '对话小助手',
  icon: 'fas fa-wand-magic-sparkles',
  subtitle: '帮你想想这句话该怎么回',
  subtitleWith: (name) => `帮你想想怎么回复「${name}」`,
  placeholder: '你想问什么？是否需要我想想该怎么回复？',
  primaryLabel: '获取建议',
  thinking: '正在读这几条消息…',
  allowInsert: true,
  roleType: 1,
  windowOptions: [10, 20],
  defaultWindow: 10
})

const windowOptions = computed(() => cfg.value.windowOptions)
const windowSize = ref(cfg.value.defaultWindow)
const question = ref('')
const usedCount = ref(0)
const copied = ref(false)
const resolving = ref(false)
const questionRef = ref(null)
const resultRef = ref(null)

const { status, text, error, ask, abort } = useAiAssist()

const streaming = computed(() => status.value === 'streaming')

const windowHint = computed(() => {
  if (!props.snapshot) return ''
  const available = props.snapshot(windowSize.value).length
  if (available === 0) return '还没有可参考的聊天记录'
  const unit = isGroup.value ? '消息' : '对话'
  return available < windowSize.value
    ? `${unit}不足 ${windowSize.value} 条，将使用全部 ${available} 条`
    : `将使用最近 ${available} 条`
})

/** 底部隐私提示：明确告诉用户有多少条消息会离开本地 */
const privacyText = computed(() => isGroup.value
  ? `最近 ${windowSize.value} 条群消息会发送给 AI 模型用于整理`
  : `最近 ${windowSize.value} 条消息会发送给 AI 模型用于生成建议`)

/** 结果附注：两种场景的可信度提醒不一样 */
const metaText = computed(() => isGroup.value
  ? `基于最近 ${usedCount.value} 条群消息生成，AI 归纳可能有误，重要结论请回看原文`
  : `基于最近 ${usedCount.value} 条对话生成，仅供参考，发送前请自己再读一遍`)

/**
 * 角色解析结果做模块级缓存：同一会话反复开关弹窗不该反复打接口。
 * 必须按 roleType 分桶——私聊和群聊是两个不同角色，共用一个缓存会让
 * 群聊弹窗拿到 private_reply_helper，然后后端按私聊格式去组装群消息。
 */
const roleCodeCache = new Map()
/** 角色解析失败的具体原因，用于替代「没有可用角色」这类误导性的兜底文案 */
const roleError = ref('')

/**
 * 从错误响应里取出后端给的中文提示。
 * 业务错误体是 {code,message}；Spring 默认错误体也带 message，但值可能是
 * "Internal Server Error"，这种英文原文对用户没有意义，直接丢弃。
 */
async function readBackendMessage(res) {
  try {
    const body = await res.json()
    const msg = body && body.message
    if (msg && /[\u4e00-\u9fa5]/.test(msg)) return msg
  } catch (e) {
    /* 非 JSON 响应，忽略 */
  }
  return ''
}

async function resolveRoleCode() {
  roleError.value = ''
  if (props.roleCode) return props.roleCode
  const cacheKey = cfg.value.roleType
  const cached = roleCodeCache.get(cacheKey)
  if (cached) return cached
  resolving.value = true
  try {
    const res = await api.get(`/ai/assist/roles?roleType=${cfg.value.roleType}`)

    if (!res.ok) {
      if (res.status === 404) {
        roleError.value = '助手接口不存在，说明 im-business 还是旧版本，请重启后端服务'
      } else if (res.status === 401) {
        roleError.value = '登录状态已失效，请重新登录后再试'
      } else {
        roleError.value = (await readBackendMessage(res)) || `获取助手配置失败（HTTP ${res.status}）`
      }
      return ''
    }

    const body = await res.json()
    // api-client 的 unwrapR 已经把 R 拆包：成功时 res.json() 直接是 data 本身，
    // 这里两种形状都兼容，避免再次出现「库里明明有角色却报没有」的误判
    const list = Array.isArray(body) ? body : (body && body.data) || []
    if (list.length === 0) {
      roleError.value = isGroup.value
        ? '管理员还没有启用「群聊助手」角色，请在控制台「AI 角色管理」中新增或启用一条'
        : '管理员还没有启用「对话小助手」角色，请在控制台「AI 角色管理」中新增或启用一条'
      return ''
    }
    roleCodeCache.set(cacheKey, list[0].roleCode)
    return list[0].roleCode
  } catch (e) {
    console.error('[AI助手] 获取角色失败:', e)
    roleError.value = '无法连接服务器，请检查网络后重试'
    return ''
  } finally {
    resolving.value = false
  }
}

async function generate() {
  const q = question.value.trim()
  if (streaming.value) return
  // 私聊必须带提问；群聊允许留空（只做摘要）
  if (!q && !isGroup.value) return

  const roleCode = await resolveRoleCode()
  if (!roleCode) {
    error.value = roleError.value || '助手暂时不可用，请稍后重试'
    status.value = 'error'
    return
  }

  const messages = props.snapshot ? props.snapshot(windowSize.value) : []
  usedCount.value = messages.length

  const payload = { roleCode, windowSize: windowSize.value, question: q, messages }
  if (isGroup.value) {
    // 群名与成员数让模型知道这是多大的群、在聊什么主题，摘要会更贴题
    payload.groupName = props.contextName || ''
    payload.memberCount = props.memberCount || 0
  }

  copied.value = false
  await ask(payload)
  // 流式内容边到边滚，避免长建议被截断在可视区外
  scrollResult()
}

function scrollResult() {
  nextTick(() => {
    if (resultRef.value) {
      resultRef.value.scrollTop = resultRef.value.scrollHeight
    }
  })
}

watch(text, scrollResult)

/** 停止：中断请求，已生成的内容保留 */
function stop() {
  abort()
}

function close() {
  // 关弹窗必须掐断：否则后端会继续向模型要 token，白白计费
  abort()
  emit('close')
}

async function copy() {
  if (!text.value) return
  try {
    await navigator.clipboard.writeText(text.value)
    copied.value = true
    setTimeout(() => (copied.value = false), 1600)
  } catch (e) {
    console.error('[对话小助手] 复制失败:', e)
  }
}

function insert() {
  if (!text.value) return
  emit('insert', text.value)
}

function onKeydown(e) {
  // Enter 直接发送、Shift+Enter 换行，符合聊天输入习惯
  if (e.key === 'Enter' && !e.shiftKey && !e.isComposing) {
    e.preventDefault()
    generate()
  } else if (e.key === 'Escape') {
    close()
  }
}

// 打开时聚焦输入框；宿主把它关掉时兜底中断，防止 visible 被外部直接改成 false
watch(
  () => props.visible,
  (val) => {
    if (val) {
      nextTick(() => questionRef.value && questionRef.value.focus())
    } else {
      abort()
    }
  }
)

onBeforeUnmount(abort)

defineExpose({ abort })
</script>

<style scoped>
.ra-overlay {
  position: fixed;
  inset: 0;
  z-index: 3000;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 16px;
  background: rgba(17, 24, 39, 0.32);
  backdrop-filter: blur(2px);
}

.ra-card {
  width: min(520px, 100%);
  max-height: min(78vh, 640px);
  display: flex;
  flex-direction: column;
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 24px 64px rgba(15, 23, 42, 0.24);
  overflow: hidden;
}

.ra-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  padding: 16px 16px 12px;
  border-bottom: 1px solid #f0f2f5;
}

.ra-head-title {
  display: flex;
  gap: 10px;
  align-items: center;
}

.ra-icon {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(135deg, #1a73e8, #6f4ef2);
  color: #fff;
  font-size: 0.9rem;
}

/* 群聊助手换个色，避免两个入口看起来是同一个功能 */
.ra-icon-group {
  background: linear-gradient(135deg, #0f9d58, #1a73e8);
}

.ra-head h3 {
  margin: 0;
  font-size: 0.98rem;
  font-weight: 600;
  color: #1a1a1a;
}

.ra-sub {
  margin: 2px 0 0;
  font-size: 0.76rem;
  color: #8a9099;
}

.ra-close {
  border: none;
  background: transparent;
  color: #9aa0a6;
  font-size: 1rem;
  width: 28px;
  height: 28px;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.2s;
}

.ra-close:hover {
  background: #f0f2f5;
  color: #1a1a1a;
}

.ra-window {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 12px 16px 0;
  flex-wrap: wrap;
}

.ra-window-label {
  font-size: 0.78rem;
  color: #5f6368;
}

.ra-seg {
  display: inline-flex;
  padding: 2px;
  background: #f0f2f5;
  border-radius: 9px;
}

.ra-seg-item {
  border: none;
  background: transparent;
  padding: 5px 12px;
  font-size: 0.78rem;
  color: #5f6368;
  border-radius: 7px;
  cursor: pointer;
  transition: all 0.18s;
}

.ra-seg-item.active {
  background: #fff;
  color: #1a73e8;
  font-weight: 600;
  box-shadow: 0 1px 3px rgba(15, 23, 42, 0.12);
}

.ra-seg-item:disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.ra-window-tip {
  font-size: 0.74rem;
  color: #9aa0a6;
}

.ra-ask {
  padding: 10px 16px 0;
}

.ra-input {
  width: 100%;
  box-sizing: border-box;
  resize: none;
  padding: 10px 12px;
  border: 1px solid #e8eaed;
  border-radius: 10px;
  background: #f8f9fb;
  font-family: inherit;
  font-size: 0.88rem;
  line-height: 1.5;
  color: #1a1a1a;
  outline: none;
  transition: all 0.2s;
}

.ra-input:focus {
  border-color: #1a73e8;
  background: #fff;
  box-shadow: 0 0 0 3px rgba(26, 115, 232, 0.08);
}

.ra-input::placeholder {
  color: #9aa0a6;
}

.ra-ask-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
}

.ra-count {
  font-size: 0.72rem;
  color: #b0b6bd;
}

.ra-result {
  margin: 12px 16px 0;
  padding: 12px;
  background: #f8f9fb;
  border: 1px solid #eef1f4;
  border-radius: 10px;
  max-height: 300px;
  overflow-y: auto;
}

.ra-text {
  font-size: 0.87rem;
  line-height: 1.75;
  color: #1a1a1a;
  white-space: pre-wrap;
  word-break: break-word;
}

/* 流式输出时的光标，纯 CSS，不额外插入字符 */
.ra-text.is-streaming::after {
  content: '';
  display: inline-block;
  width: 6px;
  height: 14px;
  margin-left: 2px;
  vertical-align: -2px;
  background: #1a73e8;
  animation: ra-blink 1s steps(2, start) infinite;
}

@keyframes ra-blink {
  to {
    visibility: hidden;
  }
}

.ra-thinking {
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 0.82rem;
  color: #8a9099;
}

.ra-dot {
  width: 5px;
  height: 5px;
  border-radius: 50%;
  background: #b0b6bd;
  animation: ra-bounce 1.2s infinite ease-in-out;
}

.ra-dot:nth-child(2) {
  animation-delay: 0.15s;
}

.ra-dot:nth-child(3) {
  animation-delay: 0.3s;
}

@keyframes ra-bounce {
  0%, 80%, 100% {
    transform: translateY(0);
    opacity: 0.5;
  }
  40% {
    transform: translateY(-3px);
    opacity: 1;
  }
}

.ra-error {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  font-size: 0.82rem;
  line-height: 1.6;
  color: #d93025;
}

.ra-error i {
  margin-top: 3px;
  flex-shrink: 0;
}

.ra-error span {
  flex: 1;
  word-break: break-word;
}

.ra-link {
  border: none;
  background: transparent;
  color: #1a73e8;
  font-size: 0.8rem;
  cursor: pointer;
  padding: 0;
  text-decoration: underline;
}

.ra-meta {
  margin-top: 10px;
  padding-top: 8px;
  border-top: 1px dashed #e5e8ec;
  font-size: 0.72rem;
  color: #9aa0a6;
}

.ra-foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 16px 14px;
}

.ra-privacy {
  margin: 0;
  font-size: 0.72rem;
  color: #9aa0a6;
  display: flex;
  align-items: center;
  gap: 5px;
}

.ra-actions {
  display: flex;
  gap: 8px;
  flex-shrink: 0;
}

.ra-btn {
  border: none;
  border-radius: 9px;
  padding: 7px 14px;
  font-size: 0.82rem;
  font-family: inherit;
  cursor: pointer;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  transition: all 0.2s;
}

.ra-btn:disabled {
  cursor: not-allowed;
  opacity: 0.45;
}

.ra-btn-primary {
  background: #1a73e8;
  color: #fff;
}

.ra-btn-primary:not(:disabled):hover {
  background: #1765cc;
}

.ra-btn-stop {
  background: #fdecea;
  color: #d93025;
}

.ra-btn-ghost {
  background: #f0f2f5;
  color: #3c4043;
}

.ra-btn-ghost:not(:disabled):hover {
  background: #e6e9ed;
}

.ra-fade-enter-active,
.ra-fade-leave-active {
  transition: opacity 0.18s ease;
}

.ra-fade-enter-from,
.ra-fade-leave-to {
  opacity: 0;
}
</style>
