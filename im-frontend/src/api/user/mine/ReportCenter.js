/**
 * ReportCenter 组件接口
 * 对应组件：src/views/user/mine/ReportCenter.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const MY_REPORTS_URL = '/report/my-reports'
const CONTACTS_SEARCH_URL = '/v1/contacts/search'
const UPLOAD_REPORT_IMAGE_URL = '/v1/files/upload-report-image'
const SUBMIT_REPORT_URL = '/report/submit'
const WITHDRAW_REPORT_URL = '/report/withdraw'

// ── 查询 ──

/** 获取当前用户资料（昵称、账户号） */
export function getProfile() {
    return request.get('/profile')
}

/** 获取我的举报记录列表 */
export function getMyReports() {
    return request.get(MY_REPORTS_URL)
}

// ── 提交/创建 ──

/** 按昵称/账户号搜索可举报的用户 */
export function searchContacts(payload) {
    return request.post(CONTACTS_SEARCH_URL, payload)
}

/** 上传举报证据图片（固定落到 /uploads/report/） */
export function uploadReportImage(formData) {
    return request.upload(UPLOAD_REPORT_IMAGE_URL, formData)
}

/** 提交举报 */
export function createReport(payload) {
    return request.post(SUBMIT_REPORT_URL, payload)
}

// ── 更新 ──

/** 撤回指定举报 */
export function withdrawReport(reportId) {
    return request.post(`${WITHDRAW_REPORT_URL}/${reportId}`)
}
