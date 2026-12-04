/** messagePopup store 接口（对应文件：src/stores/messagePopup.js） */
import { request } from '@/api/request.js'

// ── 常量 ──

const PROFILE_BY_USERNAME_URL = '/profile/by-username'
const USERS_DND_URL = '/users/dnd'

// ── 查询 ──

/** 按账户号获取用户资料（用于弹窗展示昵称与头像） */
export function getUserProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}

// ── 提交 ──

/** 上报勿扰开关状态（服务端用于让主叫拿到更准确的提示） */
export function updateDndSetting(enabled) {
    return request.post(USERS_DND_URL, { enabled })
}
