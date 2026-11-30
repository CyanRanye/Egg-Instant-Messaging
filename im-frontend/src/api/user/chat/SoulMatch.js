/**
 * SoulMatch 组件接口
 * 对应组件：src/views/user/chat/SoulMatch.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const PROFILE_URL = '/profile'

// ── 查询 ──

/** 获取当前登录用户资料（用于读取属地） */
export function getUserProfile() {
    return request.get(PROFILE_URL)
}
