/** AdminAccountManagement 组件接口（对应组件：src/views/admin/management/AdminAccountManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取管理员列表（含超管标记、可见菜单数） */
export function getAdminList() {
    return request.get('/admin/admins')
}

/** 按账户号或昵称搜索可添加为管理员的用户 */
export function searchAdminCandidates(keyword) {
    return request.get(`/admin/admins/candidates?keyword=${encodeURIComponent(keyword)}`)
}

// ── 提交/创建 ──

/** 新增管理员 */
export function createAdmin(payload) {
    return request.post('/admin/admins', payload)
}

// ── 更新 ──

/** 更新管理员（超管标记 / 启用状态 / 备注） */
export function updateAdmin(adminId, payload) {
    return request.post(`/admin/admins/${adminId}`, payload)
}

// ── 删除 ──

/** 移除管理员身份 */
export function removeAdmin(adminId) {
    return request.post(`/admin/admins/delete/${adminId}`)
}
