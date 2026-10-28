/**
 * 在线状态维护（已由 WebSocket 连接接管）。
 *
 * 服务端现在以「有没有活着的 WebSocket 连接」判定在线：
 * 建连时连接计数 +1，断开时 -1，归零才真正离线。
 * 因此客户端不需要再定时调用 HTTP 心跳接口。
 *
 * 这里保留同名导出，是为了让直播页 / 远程控制页等调用方不必同步改动；
 * 后续可随页面重构一起删除。
 */
export function startHeartbeat() {
  // no-op：心跳由 attachHeartbeat 在 WebSocket 上完成
}

export function stopHeartbeat() {
  // no-op
}
