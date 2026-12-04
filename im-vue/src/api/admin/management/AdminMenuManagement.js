/** AdminMenuManagement 组件接口（对应组件：src/views/admin/management/AdminMenuManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取全部菜单 */
export function getMenuList() {
    return request.get('/admin/menus')
}

// ── 提交/创建 ──

/** 新增菜单 */
export function createMenu(payload) {
    return request.post('/admin/menus', payload)
}

// ── 更新 ──

/** 更新菜单（含启用状态） */
export function updateMenu(id, payload) {
    return request.post(`/admin/menus/${id}`, payload)
}

// ── 删除 ──

/** 删除菜单 */
export function removeMenu(id) {
    return request.post(`/admin/menus/delete/${id}`)
}
