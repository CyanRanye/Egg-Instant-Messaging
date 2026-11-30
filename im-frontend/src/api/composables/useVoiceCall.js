/** useVoiceCall 接口（对应文件：src/composables/useVoiceCall.js） */
import { request } from '@/api/request.js'

// ── 常量 ──

const PROFILE_BY_USERNAME_URL = '/profile/by-username'

// ── 查询 ──

/** 按账户号获取用户资料（用于取头像） */
export function getUserProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}
