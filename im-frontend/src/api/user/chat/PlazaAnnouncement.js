/**
 * PlazaAnnouncement 组件接口
 * 对应组件：src/views/user/chat/PlazaAnnouncement.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const ANNOUNCEMENTS_PAGE_URL = '/announcements/page'

// ── 查询 ──

/** 分页获取平台公告（支持 keyword 搜索） */
export function getAnnouncementsPage(body) {
    return request.post(ANNOUNCEMENTS_PAGE_URL, body)
}
