/** LocationShare 接口（对应文件：src/views/user/tools/LocationShare.vue） */
import { request } from '@/api/request.js'

// ── 常量 ──

const CONTACTS_LIST_URL = '/v1/contacts/list'
const PROFILE_BY_USERNAME_URL = '/profile/by-username'

// ── 查询 ──

/** 按账户号获取用户资料（用于取头像） */
export function getUserProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}

// ── 提交/创建 ──

/** 分页获取好友列表（支持 keyword 关键字过滤） */
export function getContactsPage(body) {
    return request.post(CONTACTS_LIST_URL, body)
}
