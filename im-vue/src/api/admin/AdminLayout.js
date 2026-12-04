/** AdminLayout 组件接口（对应组件：src/views/admin/AdminLayout.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取当前管理员信息与菜单权限 */
export function getAdminProfile() {
    return request.get('/admin/me')
}
