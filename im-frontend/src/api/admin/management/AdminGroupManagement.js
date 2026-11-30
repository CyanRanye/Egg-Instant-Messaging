/** AdminGroupManagement 组件接口（对应组件：src/views/admin/management/AdminGroupManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 分页查询平台群聊（支持按群名或群主关键字搜索） */
export function getAdminGroupPage({ page, size, keyword } = {}) {
    const params = new URLSearchParams({ page: String(page), size: String(size) })
    if (keyword) params.set('keyword', keyword)
    return request.get(`/admin/groups?${params.toString()}`)
}

/** 获取群聊详情（群主、人数、机器人开关等） */
export function getAdminGroupDetail(groupId) {
    return request.get(`/admin/groups/${groupId}`)
}

/** 分页获取某群的全部聊天消息 */
export function getAdminGroupMessages(groupId, { page, size } = {}) {
    return request.get(`/admin/groups/${groupId}/messages?page=${page}&size=${size}`)
}

// ── 提交/操作 ──

/** 清空某群全部消息 */
export function clearGroupMessages(groupId) {
    return request.post(`/admin/groups/${groupId}/messages/clear`)
}

/** 强制解散群聊（keepMessages 为 true 时保留聊天记录） */
export function disbandAdminGroup(groupId, keepMessages, options) {
    return request.post(`/admin/groups/${groupId}/disband?keepMessages=${keepMessages}`, {}, options)
}

// ── 删除 ──

/** 删除某群的一条消息 */
export function removeGroupMessage(groupId, messageId) {
    return request.post(`/admin/groups/${groupId}/messages/delete/${messageId}`)
}
