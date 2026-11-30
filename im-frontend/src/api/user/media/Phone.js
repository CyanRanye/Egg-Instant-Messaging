/**
 * Phone 组件接口
 * 对应组件：src/views/user/media/Phone.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const CONTACTS_LIST_URL = '/v1/contacts/list'

// ── 查询 ──

/** 分页获取联系人列表（支持 keyword 关键字过滤） */
export function getContactList(body) {
    return request.post(CONTACTS_LIST_URL, body)
}
