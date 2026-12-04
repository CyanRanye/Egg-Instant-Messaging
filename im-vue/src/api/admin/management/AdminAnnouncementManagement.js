/** AdminAnnouncementManagement 组件接口（对应组件：src/views/admin/management/AdminAnnouncementManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 分页查询公告（支持按关键字、标签筛选） */
export function getAnnouncementPage({ page, size, keyword, tag } = {}) {
    const params = new URLSearchParams({ page: String(page), size: String(size) })
    if (keyword) params.set('keyword', keyword)
    if (tag) params.set('tag', tag)
    return request.get(`/admin/announcements/page?${params.toString()}`)
}

// ── 提交/创建 ──

/** 发布公告 */
export function createAnnouncement(payload) {
    return request.post('/admin/announcements/create', payload)
}

// ── 更新 ──

/** 更新公告 */
export function updateAnnouncement(payload) {
    return request.post('/admin/announcements/update', payload)
}

// ── 删除 ──

/** 删除公告 */
export function removeAnnouncement(id) {
    return request.post(`/admin/announcements/delete/${id}`)
}
