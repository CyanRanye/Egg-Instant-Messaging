/** AdminAiModelManagement 组件接口（对应组件：src/views/admin/management/AdminAiModelManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 分页获取 AI 模型列表（含停用） */
export function getAiModelPage(page, size) {
    return request.get(`/admin/ai-models/page?page=${page}&size=${size}`)
}

// ── 提交/创建 ──

/** 新增 AI 模型 */
export function createAiModel(payload) {
    return request.post('/admin/ai-models', payload)
}

// ── 更新 ──

/** 编辑 AI 模型 */
export function updateAiModel(id, payload) {
    return request.post(`/admin/ai-models/${id}`, payload)
}

/** 启用 / 停用 AI 模型 */
export function setAiModelStatus(id, status) {
    return request.post(`/admin/ai-models/${id}/status?status=${status}`)
}

// ── 删除 ──

/** 删除 AI 模型 */
export function removeAiModel(id) {
    return request.post(`/admin/ai-models/delete/${id}`)
}
