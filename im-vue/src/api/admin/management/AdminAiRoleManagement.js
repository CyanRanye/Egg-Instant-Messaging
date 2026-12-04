/** AdminAiRoleManagement 组件接口（对应组件：src/views/admin/management/AdminAiRoleManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取全部 AI 模型（含停用，供角色下拉选择） */
export function getAllAiModels() {
    return request.get('/ai/models/list')
}

/** 分页获取 AI 角色列表（含停用） */
export function getAiRolePage(page, size) {
    return request.get(`/admin/ai-roles/page?page=${page}&size=${size}`)
}

// ── 提交/创建 ──

/** 新增 AI 角色 */
export function createAiRole(payload) {
    return request.post('/admin/ai-roles', payload)
}

// ── 更新 ──

/** 编辑 AI 角色 */
export function updateAiRole(id, payload) {
    return request.post(`/admin/ai-roles/${id}`, payload)
}

/** 启用 / 停用 AI 角色 */
export function setAiRoleStatus(id, status) {
    return request.post(`/admin/ai-roles/${id}/status?status=${status}`)
}

// ── 删除 ──

/** 删除 AI 角色 */
export function removeAiRole(id) {
    return request.post(`/admin/ai-roles/delete/${id}`)
}
