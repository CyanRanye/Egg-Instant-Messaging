/**
 * 扩列组件接口
 * 对应组件：src/views/user/chat/ExpandMatch.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const PROFILE_URL = '/profile'
const PROFILE_BY_USERNAME_URL = '/profile/by-username'
const SEND_FRIEND_REQUEST_URL = '/v1/contacts/send-request'

// ── 查询 ──

/** 获取当前登录用户资料（用于读取属地） */
export function getMyProfile() {
    return request.get(PROFILE_URL)
}

/** 按账户号获取对方公开资料（聊天结束后查看资料） */
export function getProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}

// ── 提交 ──

/** 向对方发送好友申请 */
export function sendFriendRequest(targetUsername) {
    return request.post(SEND_FRIEND_REQUEST_URL, { targetUsername })
}
