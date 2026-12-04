/** Loging 组件接口（对应组件：src/views/Loging.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取当前登录用户资料（昵称、头像） */
export function getProfile() {
    return request.get('/profile')
}

// ── 提交 ──

/** 记录本次登录的异地登录快照 */
export function snapshotRemoteLogin() {
    return request.post('/users/remote-login/snapshot', {})
}

/** 检测账号是否存在异地登录 */
export function checkRemoteLogin() {
    return request.post('/users/remote-login/check', {})
}
