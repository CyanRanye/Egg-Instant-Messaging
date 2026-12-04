/** ReplyAssistant 接口（对应文件：src/components/ReplyAssistant.vue） */
import { request } from '@/api/request.js'

// ── 常量 ──

const ASSIST_ROLES_URL = '/ai/assist/roles'

// ── 查询 ──

/** 按角色类型获取启用的 AI 助手角色列表 */
export function getAssistRoles(roleType) {
    return request.get(`${ASSIST_ROLES_URL}?roleType=${roleType}`)
}
