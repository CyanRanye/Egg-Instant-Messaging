/** AdminSensitiveWordManagement 组件接口（对应组件：src/views/admin/management/AdminSensitiveWordManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 分页获取敏感词列表 */
export function getSensitiveWordPage(page, size) {
    return request.get(`/admin/sensitive-words/page?page=${page}&size=${size}`)
}

// ── 提交/创建 ──

/** 新增敏感词 */
export function createSensitiveWord(payload) {
    return request.post('/admin/sensitive-words', payload)
}

// ── 更新 ──

/** 启用 / 停用敏感词 */
export function setSensitiveWordEnabled(id, enabled) {
    return request.post(`/admin/sensitive-words/${id}/enabled?enabled=${enabled}`)
}

// ── 删除 ──

/** 删除敏感词 */
export function removeSensitiveWord(id) {
    return request.post(`/admin/sensitive-words/delete/${id}`)
}
