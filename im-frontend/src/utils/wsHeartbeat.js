/**
 * WebSocket 应用层心跳。
 *
 * 服务端把 Tomcat 的 maxSessionIdleTimeout 设为 10 分钟（原来是 2 小时），
 * 目的是及时回收僵尸连接占用的每连接固定缓冲区。代价是“长时间没人说话”的
 * 连接会被容器主动断开，所以客户端必须自己保活。
 *
 * 约定：每 8 分钟发一次 __ping__，服务端只回 {"type":"pong"}，
 * 不广播、不落库、不渲染。留 2 分钟余量给网络抖动和定时器漂移。
 *
 * 用法：在 new WebSocket(...) 之后立刻调用。
 *   const ws = new WebSocket(url)
 *   attachHeartbeat(ws)
 * 内部监听 open/close/error 自行启停，不需要页面再管定时器。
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
  ws.addEventListener('close', stop)
  ws.addEventListener('error', stop)

  // 建连完成后再 attach 的情况（onopen 已经触发过），立即补一个定时器
  if (ws.readyState === WebSocket.OPEN) {
    start()
  }

  return stop
}

export { PING_FRAME, HEARTBEAT_INTERVAL_MS }
