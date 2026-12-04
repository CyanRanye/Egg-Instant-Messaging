/**
 * 扫码登录接口
 *
 * create / poll / cancel 三个端点在网关白名单内（PC 此时无凭证），
 * 安全性由「一次性票据 + 独立 pollSecret」保证。
 */
import { request } from '@/api/request.js'

/** 创建登录票据，返回 { ticketId, pollSecret, qrPayload, deviceId, expireAt } */
export function createQrTicket() {
  // skipAuth：此时 PC 尚未登录，401 不能当作「会话失效」去刷新令牌/跳登录页
  return request.post('/auth/qr/create', {}, { skipAuth: true })
}

/**
 * 轮询票据状态。
 * 状态为 ISSUED 时同一次响应直接带回 accessToken，避免多一次往返。
 */
export function pollQrTicket(ticketId, pollSecret) {
  const query = `?ticket=${encodeURIComponent(ticketId)}&secret=${encodeURIComponent(pollSecret)}`
  return request.get(`/auth/qr/poll${query}`, { skipAuth: true })
}

/** 取消票据（用户关闭弹窗） */
export function cancelQrTicket(ticketId, pollSecret) {
  return request.post('/auth/qr/cancel', { ticketId, pollSecret }, { skipAuth: true })
}

/** APP 扫码：绑定当前账号，不触发任何下线 */
export function scanQrTicket(ticketId) {
  return request.post('/auth/qr/scan', { ticketId })
}

/** APP 确认授权：返回 ready 后由 APP 主动登出 */
export function authorizeQrTicket(ticketId) {
  return request.post('/auth/qr/authorize', { ticketId })
}
