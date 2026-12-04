/** AdminPlazaManagement 组件接口（对应组件：src/views/admin/management/AdminPlazaManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 分页查询广场帖子（支持按可见性、关键字筛选） */
export function getAdminPostPage({ page, size, visibility, keyword } = {}) {
    const params = new URLSearchParams({ page: String(page), size: String(size) })
    if (visibility) params.set('visibility', visibility)
    if (keyword) params.set('keyword', keyword)
    return request.get(`/admin/plaza/posts?${params.toString()}`)
}

/** 获取帖子详情 */
export function getAdminPostDetail(postId) {
    return request.get(`/admin/plaza/post/${postId}`)
}

/** 分页获取帖子的留言列表 */
export function getAdminPostComments(postId, { page, size } = {}) {
    return request.get(`/admin/plaza/post/${postId}/comments?page=${page}&size=${size}`)
}

// ── 删除 ──

/** 删除帖子（级联删除留言与媒体文件） */
export function removeAdminPost(postId) {
    return request.post(`/admin/plaza/post/delete/${postId}`)
}
