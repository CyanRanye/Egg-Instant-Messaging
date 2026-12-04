/** AuthPanel 组件接口（对应组件：src/components/AuthPanel.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 查询本设备滑动验证凭证是否仍被服务端认可 */
export function getCaptchaStatus(payload) {
    return request.post('/captcha/status', payload)
}

// ── 提交 ──

/** 检查账号是否被封禁 */
export function checkAccountBan(credential) {
    return request.post('/users/check-ban', { credential })
}

/** 校验账户号与密码是否匹配 */
export function verifyCredentials(payload) {
    return request.post('/users/verifyCredentials', payload)
}

/** 检查账号当前是否在线（用于强制登录确认） */
export function checkAccountLogin(payload) {
    return request.post('/users/checkLogin', payload)
}

/** 密码登录 */
export function login(payload) {
    return request.post('/users/login', payload)
}

/** 强制登录，令其他设备的会话下线 */
export function forceLogin(payload) {
    return request.post('/users/forceLogin', payload)
}

/** 发送邮箱验证码 */
export function sendEmailCode(payload) {
    return request.post('/auth/email/send-code', payload)
}

/** 邮箱验证码登录 */
export function loginByEmail(payload) {
    return request.post('/auth/email/login', payload)
}

/** 管理员控制台登录 */
export function loginAsAdmin(payload) {
    return request.post('/admin/users/login', payload)
}

/** 注册新账号 */
export function registerUser(payload) {
    return request.post('/users/register', payload)
}
