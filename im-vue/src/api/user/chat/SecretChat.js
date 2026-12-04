/**
 * SecretChat 组件接口
 * 对应组件：src/views/user/chat/SecretChat.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const PROFILE_BY_USERNAME_URL = '/profile/by-username'

// ── 查询 ──

/** 按账户号获取用户资料（用于读取头像） */
export function getUserProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}
