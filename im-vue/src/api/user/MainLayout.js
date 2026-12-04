/**
 * MainLayout 组件接口
 * 对应组件：src/views/user/MainLayout.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const PROFILE_URL = '/profile'
const LOGOUT_URL = '/users/logout'

// ── 查询 ──

/** 获取当前登录用户资料（昵称、头像） */
export function getProfile() {
    return request.get(PROFILE_URL)
}

// ── 提交/创建 ──

/** 退出登录（deviceId 走 query：该接口未启用请求体加密） */
export function logout(deviceId) {
    return request.post(`${LOGOUT_URL}?deviceId=${encodeURIComponent(deviceId)}`)
}
