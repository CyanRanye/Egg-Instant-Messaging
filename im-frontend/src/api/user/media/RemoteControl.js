/**
 * RemoteControl 组件接口
 * 对应组件：src/views/user/media/RemoteControl.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const CONTACTS_LIST_URL = '/v1/contacts/list'
const PROFILE_BY_USERNAME_URL = '/profile/by-username'

// ── 查询 ──

/** 按账户号获取用户资料（头像、昵称） */
export function getProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}

/** 分页获取好友列表（支持 keyword 关键字过滤） */
export function getContactList(body) {
    return request.post(CONTACTS_LIST_URL, body)
}
