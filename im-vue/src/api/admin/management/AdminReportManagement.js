/** AdminReportManagement 组件接口（对应组件：src/views/admin/management/AdminReportManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 分页查询举报记录（支持按状态、关键字筛选） */
export function getAdminReportPage({ page, size, status, keyword } = {}) {
    const params = new URLSearchParams({ page: String(page), size: String(size) })
    if (status) params.set('status', status)
    if (keyword) params.set('keyword', keyword)
    return request.get(`/admin/reports?${params.toString()}`)
}

// ── 更新 ──

/** 处理举报（封禁或驳回） */
export function processAdminReport(reportId, payload) {
    return request.post(`/admin/reports/process/${reportId}`, payload)
}
