/** AutoLogin 组件接口（对应组件：src/views/AutoLogin.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取当前管理员信息（用于校验是否有控制台权限） */
export function getAdminProfile() {
    return request.get('/admin/me')
}
