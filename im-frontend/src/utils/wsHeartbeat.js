/**
 * WebSocket 应用层心跳。
 *
 * 服务端把 Tomcat 的 maxSessionIdleTimeout 设为 10 分钟，
 * 目的是及时回收僵尸连接占用的每连接固定缓冲区
 * 连接会被容器主动断开，所以客户端必须自己保活
 *
 * 约定：每 8 分钟发一次 __ping__，服务端只回 {"type":"pong"}，
 * 不广播、不落库、不渲染。留 2 分钟余量给网络抖动和定时器漂移。

 */
const HEARTBEAT_INTERVAL_MS = 8 * 60 * 1000
const PING_FRAME = '__ping__'

/**
 * 本设备会话是否已终结（被顶号 / 凭证失效 / 已登出）。
 *
 * 所有 WebSocket 端点共用这一个标志：置位后各处的重连逻辑一律不再排新的重连，
 * 避免对已失效的凭证反复发起注定失败的握手。
 * 重新登录成功后由 MainLayout 调用 resetWsSession() 解除。
 */
let sessionEnded = false

/** 标记会话已终结，冻结后续重连 */
export function markSessionEnded() {
  sessionEnded = true
}

/** 当前设备的会话是否已终结 */
export function isSessionEnded() {
  return sessionEnded
}

/** 重新登录成功后解除冻结 */
export function resetWsSession() {
  sessionEnded = false
}

export function attachHeartbeat(ws) {
  if (!ws) return () => {}

  let timer = null
  // 是否曾经握手成功。用于区分「握手被拒」与「建立后断开」：
  // 前者是服务端明确拒绝（会话已吊销），后者通常是网络抖动或正常切页。
  let opened = ws.readyState === WebSocket.OPEN

  const stop = () => {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
  }

  const start = () => {
    stop()
    timer = setInterval(() => {
      // readyState 可能是 CONNECTING/CLOSING，只有 OPEN 才发；发送异常交给页面自己的 onerror 处理
      if (ws.readyState === WebSocket.OPEN) {
        try {
          ws.send(PING_FRAME)
        } catch {
          stop()
        }
      }
    }, HEARTBEAT_INTERVAL_MS)
  }

  ws.addEventListener('open', () => {
    opened = true
    start()
  })
  ws.addEventListener('close', (ev) => {
    stop()
    // 从未握手成功过 = 服务端拒绝建连（会话已吊销 / 服务重启清理过 token）
    if (!opened) {
      notifyHandshakeRejected()
    }
    // 容器关闭连接时携带的 reason，作为 kick 帧之外的兜底
    if (ev && typeof ev.reason === 'string' && ev.reason.indexOf('其他设备') >= 0) {
      notifyKicked({ type: 'kick', reason: ev.reason })
    }
  })
  ws.addEventListener('error', () => {
    stop()
    if (!opened) {
      notifyHandshakeRejected()
    }
  })
  ws.addEventListener('message', onMessage)

  // 建连完成后再 attach 的情况（onopen 已经触发过），立即补一个定时器
  if (opened) {
    start()
  }

  return stop
}

/**
 * 顶号事件统一出口。
 *
 * 服务端在新设备登录时会主动踢掉旧设备的全部连接，并推一帧
 * {"type":"kick","reason":"..."} 再以 NORMAL 关闭。
 * 这里把两条路径（帧 / 关闭原因）都收敛成同一个 window 事件，
 * 页面只需要监听 'eim:kicked'，不必各自处理。
 */
function notifyKicked(detail) {
  // 被顶号后本设备的凭证已作废，继续重连只会被服务端再踢一次，必须冻结重连
  markSessionEnded()
  try {
    window.dispatchEvent(new CustomEvent('eim:kicked', { detail }))
  } catch {
    // 非浏览器环境（如 SSR / 单测）忽略
  }
}

/**
 * 握手被拒事件统一出口。
 *
 * 服务端 AuthHandshakeInterceptor 在验签通过后还会检查会话记录，
 * 不存在（未登录 / 已登出 / 被顶号 / 服务重启清理过 token）就拒绝建连。
 * 浏览器对「握手阶段被拒」的表现是：先 onerror 再 onclose，readyState 从未到过 OPEN。
 * 这里据此与「建立后断开」区分开 —— 后者不该触发任何登出动作。
 *
 * 注意：这不是轮询，只在握手真的被拒时才派发一次，正常运行时零开销。
 */
function notifyHandshakeRejected() {
  // 握手被拒 = 服务端判定凭证已失效，后续重连必然同样被拒。
  // 不冻结的话，各端点的重连定时器会形成「重连 → 被拒 → 再重连」的死循环，
  // 后端日志也被同一条拒绝信息刷屏。
  markSessionEnded()
  try {
    window.dispatchEvent(new CustomEvent('eim:handshake-rejected'))
  } catch {
    // 非浏览器环境忽略
  }
}

function onMessage(ev) {
  const data = ev.data
  // 世界频道是纯文本协议，绝大多数帧在这里就返回，避免每帧都 JSON.parse
  if (typeof data !== 'string' || data.indexOf('"kick"') === -1) {
    return
  }
  try {
    const msg = JSON.parse(data)
    if (msg && msg.type === 'kick') {
      notifyKicked(msg)
    }
  } catch {
    // 不是 JSON，忽略
  }
}

export { PING_FRAME, HEARTBEAT_INTERVAL_MS }
