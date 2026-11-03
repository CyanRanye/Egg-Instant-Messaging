/**
 * useAiAssist —— 对话小助手流式请求封装
 *
 * 与页面的关系是「可随时被掐断」：调用方在弹窗关闭、切换好友、离开页面时
 * 调一次 abort()，fetch 立即中断，浏览器断开会同步触发后端的 clientGone 判定，
 * 后端随即停止向模型取数并释放 ARK 订阅。前端中断只是第一步，
 * 真正让模型「停止思考」的是服务端看到连接断开。
 */
import { ref, onUnmounted } from 'vue'
import { getAccessToken } from '@/js/common/token-manager.js'

export const ASSIST_IDLE = 'idle'
export const ASSIST_STREAMING = 'streaming'
export const ASSIST_DONE = 'done'
export const ASSIST_ERROR = 'error'

const ENDPOINT = '/api/ai/assist/stream'

export function useAiAssist() {
  const status = ref(ASSIST_IDLE)
  const text = ref('')
  const error = ref('')

  // 当前在途请求；每次 ask 都会换成新的，旧请求在 finally 里自行退出
  let controller = null

  /**
   * 立刻中断在途请求。
   * 幂等：没有在途请求时只是把状态复位，重复调用无副作用。
   */
  function abort() {
    if (controller) {
      try {
        controller.abort()
      } catch (e) {
        /* 已结束的 controller 再 abort 会抛，忽略即可 */
      }
      controller = null
    }
    if (status.value === ASSIST_STREAMING) {
      status.value = ASSIST_IDLE
    }
  }

  /**
   * 发起一次建议请求。
   * @param {{roleCode: string, windowSize: number, question: string, messages: Array}} payload
   */
  async function ask(payload) {
    abort()
    text.value = ''
    error.value = ''
    status.value = ASSIST_STREAMING

    const current = new AbortController()
    controller = current
    let finished = false

    try {
      const token = getAccessToken()
      const headers = { 'Content-Type': 'application/json' }
      if (token) headers.Authorization = `Bearer ${token}`

      const response = await fetch(ENDPOINT, {
        method: 'POST',
        headers,
        body: JSON.stringify(payload),
        signal: current.signal
      })

      if (!response.ok) {
        throw new Error(response.status === 401 ? '登录已过期，请重新登录' : `请求失败（${response.status}）`)
      }
      if (!response.body) {
        throw new Error('当前环境不支持流式响应')
      }

      const reader = response.body.getReader()
      const decoder = new TextDecoder()
      let buffer = ''

      while (true) {
        const { done, value } = await reader.read()
        if (done) break

        buffer += decoder.decode(value, { stream: true })
        // SSE 以空行分隔事件；最后一段可能不完整，留在 buffer 里等下一批
        const blocks = buffer.split('\n\n')
        buffer = blocks.pop() || ''

        for (const block of blocks) {
          const line = block.split('\n').find(l => l.startsWith('data:'))
          if (!line) continue
          const raw = line.slice(5).trim()
          if (!raw) continue

          let event
          try {
            event = JSON.parse(raw)
          } catch (e) {
            continue
          }
          if (event.t === 'd') {
            text.value += event.c || ''
          } else if (event.t === 'e') {
            error.value = event.c || '生成失败'
            status.value = ASSIST_ERROR
            finished = true
          } else if (event.t === 'end') {
            finished = true
          }
        }
      }

      // 主动中断不当作失败：调用方已经在关弹窗了，没必要弹错误
      if (current.signal.aborted) return
      if (status.value !== ASSIST_ERROR) {
        status.value = finished ? ASSIST_DONE : ASSIST_ERROR
        if (!finished) error.value = '连接中断，请重试'
      }
    } catch (e) {
      if (e && e.name === 'AbortError') return
      error.value = (e && e.message) || '请求失败，请稍后重试'
      status.value = ASSIST_ERROR
    } finally {
      if (controller === current) controller = null
    }
  }

  // 组件销毁时兜底：防止调用方漏掉 abort 导致连接悬挂
  onUnmounted(abort)

  return { status, text, error, ask, abort }
}

/**
 * 把私聊页的消息数组转成助手需要的纯文本快照。
 *
 * 需要过滤掉的东西比想象中多：日期分割线（type=divider）、撤回的消息、
 * 发送失败的消息，以及内容为 DOM 字符串（经过 DOMPurify）的正文。
 * 图片/语音没有文本，但「对方发了张图」本身是上下文，降级成占位符保留。
 *
 * @param {Array} messages  页面内存里的消息数组
 * @param {number} limit    最多取多少条
 */
export function buildAssistSnapshot(messages, limit) {
  if (!Array.isArray(messages) || messages.length === 0) return []
  const picked = []

  for (let i = messages.length - 1; i >= 0 && picked.length < limit; i--) {
    const msg = messages[i]
    if (!msg || msg.type === 'divider') continue
    if (msg.recalled) continue
    if (msg.sendState === 'failed') continue

    let content = htmlToPlainText(msg.content)
    if (!content) {
      if (msg.imageUrl) content = '[图片]'
      else if (msg.videoUrl) content = '[视频]'
      else if (msg.voiceUrl) content = `[语音${msg.voiceDuration ? ' ' + msg.voiceDuration + '秒' : ''}]`
      else continue
    }

    picked.push({
      from: msg.type === 'sent' ? 'me' : 'peer',
      content,
      time: msg.time || ''
    })
  }

  // 从后往前收集，这里翻回按时间正序
  return picked.reverse()
}

/**
 * 把群聊页的消息数组转成群聊助手需要的快照。
 *
 * 与私聊的差别只有两点：
 *   1. 发言人不能折叠成「对方」——群里十几号人，折叠掉就分不清谁答应了什么；
 *   2. 要额外过滤系统提示（type='system'，如「XX 加入了群聊」），
 *      这类消息不是人说的，喂给模型会污染摘要。
 *
 * @param {Array} messages 页面内存里的消息数组
 * @param {number} limit   最多取多少条
 */
export function buildGroupAssistSnapshot(messages, limit) {
  if (!Array.isArray(messages) || messages.length === 0) return []
  const picked = []

  for (let i = messages.length - 1; i >= 0 && picked.length < limit; i--) {
    const msg = messages[i]
    if (!msg) continue
    if (msg.type === 'divider' || msg.type === 'system') continue
    if (msg.recalled) continue
    if (msg.sendState === 'failed') continue

    let content = htmlToPlainText(msg.content)
    if (!content) {
      if (msg.imageUrl) content = '[图片]'
      else if (msg.videoUrl) content = '[视频]'
      else if (msg.voiceUrl) content = `[语音${msg.voiceDuration ? ' ' + msg.voiceDuration + '秒' : ''}]`
      else continue
    }

    const isMe = msg.type === 'sent'
    picked.push({
      from: isMe ? 'me' : (msg.sender || ''),
      content,
      time: msg.time || ''
    })
  }

  return picked.reverse()
}

/** DOMPurify 处理过的正文仍是 HTML 片段，喂给模型前必须转成纯文本 */
function htmlToPlainText(html) {
  if (!html) return ''
  const div = document.createElement('div')
  div.innerHTML = String(html)
  return (div.textContent || '').replace(/\u00a0/g, ' ').trim()
}
