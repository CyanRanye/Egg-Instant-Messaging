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

export function attachHeartbeat(ws) {
  if (!ws) return () => {}

  let timer = null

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

  ws.addEventListener('open', start)
  ws.addEventListener('close', (ev) => {
    stop()
    // 容器关闭连接时携带的 reason，作为 kick 帧之外的兜底
    if (ev && typeof ev.reason === 'string' && ev.reason.indexOf('其他设备') >= 0) {
      notifyKicked({ type: 'kick', reason: ev.reason })
    }
  })
  ws.addEventListener('error', stop)
  ws.addEventListener('message', onMessage)

  // 建连完成后再 attach 的情况（onopen 已经触发过），立即补一个定时器
  if (ws.readyState === WebSocket.OPEN) {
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
  try {
    window.dispatchEvent(new CustomEvent('eim:kicked', { detail }))
  } catch {
    // 非浏览器环境（如 SSR / 单测）忽略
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
