/**
 * AdminDashboard 组件接口
 * 对应组件：src/views/admin/management/AdminDashboard.vue
 */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取后台首页统计数据（用户总数、在线数、年龄/性别/地区/注册分布） */
export function getDashboardData() {
    return request.get('/admin/users/dashboard')
}
