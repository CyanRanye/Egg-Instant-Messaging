/** AdminPermissionManagement 组件接口（对应组件：src/views/admin/management/AdminPermissionManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取管理员列表（权限配置左侧列表） */
export function getAdminList() {
    return request.get('/admin/admins')
}

/** 获取可授权菜单列表 */
export function getGrantableMenuList() {
    return request.get('/admin/menus/grantable')
}

/** 获取指定管理员已授权的菜单 ID 列表 */
export function getAdminMenuIds(adminId) {
    return request.get(`/admin/admins/${adminId}/menus`)
}

// ── 更新 ──

/** 保存指定管理员的菜单授权 */
export function updateAdminMenus(adminId, menuIds) {
    return request.post(`/admin/admins/${adminId}/menus`, { menuIds })
}
