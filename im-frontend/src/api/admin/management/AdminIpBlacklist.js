/** AdminIpBlacklist 组件接口（对应组件：src/views/admin/management/AdminIpBlacklist.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 分页查询 IP 黑名单 */
export function getIpBlacklistPage(page, size) {
    return request.get(`/admin/ip-blacklist?page=${page}&size=${size}`)
}

// ── 提交/创建 ──

/** 新增 IP 黑名单 */
export function addIpBlacklist(payload) {
    return request.post('/admin/ip-blacklist', payload)
}

// ── 删除 ──

/** 将指定 IP 移出黑名单 */
export function removeIpBlacklist(ip) {
    return request.post(`/admin/ip-blacklist/delete/${encodeURIComponent(ip)}`)
}
