/** AdminServerMonitor 组件接口（对应组件：src/views/admin/management/AdminServerMonitor.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取系统资源、JVM、磁盘等服务器监控数据 */
export function getMonitorServer() {
    return request.get('/admin/monitor/server')
}

/** 获取 WebSocket 连接数监控数据 */
export function getMonitorWs() {
    return request.get('/admin/monitor/ws')
}

/** 获取 MQ 发送反压监控数据 */
export function getMonitorMq() {
    return request.get('/admin/monitor/mq')
}

/** 获取扇出引擎监控数据 */
export function getMonitorFanout() {
    return request.get('/admin/monitor/fanout')
}
