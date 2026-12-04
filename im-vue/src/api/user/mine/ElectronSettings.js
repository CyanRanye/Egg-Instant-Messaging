/**
 * ElectronSettings 组件接口
 * 对应组件：src/views/user/mine/ElectronSettings.vue
 */
import { request } from '@/api/request.js'

// ── 提交/创建 ──

/** 清除异地登录快照（关闭异地登录提醒时调用） */
export function resetRemoteLoginSnapshot() {
    return request.post('/users/remote-login/snapshot', {})
}

/** 退出登录 */
export function logout() {
    return request.post('/users/logout')
}
