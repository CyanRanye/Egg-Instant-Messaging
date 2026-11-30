/** AdminUserManagement 组件接口（对应组件：src/views/admin/management/AdminUserManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 分页查询用户（支持关键字搜索与服务端排序） */
export function getAdminUserPage({ page, size, sortField, sortDirection, keyword } = {}) {
    const params = new URLSearchParams({
        page: String(page),
        size: String(size),
        sortField,
        sortDirection
    })
    if (keyword) params.set('keyword', keyword)
    return request.get(`/admin/users?${params.toString()}`)
}

// ── 提交/创建 ──

/** 新增用户 */
export function createUser(payload) {
    return request.post('/admin/users/addEmployee', payload)
}

// ── 更新 ──

/** 更新用户信息 */
export function updateUser(userId, payload) {
    return request.post(`/admin/users/${userId}`, payload)
}

// ── 删除 ──

/** 删除用户 */
export function removeUser(userId) {
    return request.post(`/admin/users/delete/${userId}`)
}
