/** AdminServerLog 组件接口（对应组件：src/views/admin/management/AdminServerLog.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 三个模块的日志概览：开关状态、可用日期、今天已有窗口 */
export function getLogModules() {
    return request.get('/admin/logs/modules')
}

/** 某模块某天三个窗口是否已有日志 */
export function getLogWindows(module, date) {
    return request.get(`/admin/logs/windows?module=${encodeURIComponent(module)}&date=${encodeURIComponent(date)}`)
}

/**
 * 读取日志内容
 *
 * @param {object} params
 * @param {string} params.module 模块标识，如 im-business
 * @param {string} params.date 日期 yyyy-MM-dd
 * @param {number} params.window 窗口 1/2/3
 * @param {'tail'|'before'|'since'} [params.mode] tail=末尾 N 行、before=向上翻页、since=追尾增量
 * @param {number} [params.offset] before 传当前页 startOffset，since 传上次 endOffset
 * @param {number} [params.limit] 最多返回行数
 */
export function getLogContent({ module, date, window, mode = 'tail', offset = 0, limit = 2000 }) {
    const query = new URLSearchParams({
        module,
        date,
        window: String(window),
        mode,
        offset: String(offset),
        limit: String(limit)
    })
    return request.get(`/admin/logs/content?${query.toString()}`)
}
