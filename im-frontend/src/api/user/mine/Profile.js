/**
 * Profile 组件接口
 * 对应组件：src/views/user/mine/Profile.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const PROFILE_URL = '/profile'
const USER_SEARCH_URL = '/users/search'
const CHECK_BAN_URL = '/users/check-ban'
const UPDATE_PROFILE_URL = '/profile/update'
const AVATAR_UPLOAD_URL = '/profile/avatar'
const WORKS_URL = '/profile/works'
const CHANGE_PASSWORD_URL = '/users/changePassword'

// ── 查询 ──

/** 获取当前登录用户资料（含作品列表） */
export function getProfile() {
    return request.get(PROFILE_URL)
}

/** 按昵称/账户号搜索用户资料 */
export function getUserProfileByKeyword(keyword) {
    return request.get(`${USER_SEARCH_URL}/${encodeURIComponent(keyword)}`)
}

// ── 提交/创建 ──

/** 查询账户封禁状态 */
export function checkBanStatus(credential) {
    return request.post(CHECK_BAN_URL, { credential })
}

/** 更新个人资料（昵称、性别、年龄、手机、地区、邮箱、简介） */
export function updateProfile(payload) {
    return request.post(UPDATE_PROFILE_URL, payload)
}

/** 上传头像 */
export function uploadAvatar(formData) {
    return request.upload(AVATAR_UPLOAD_URL, formData)
}

/** 上传单个作品 */
export function uploadWork(formData) {
    return request.upload(WORKS_URL, formData)
}

// ── 更新 ──

/** 修改登录密码 */
export function updatePassword(payload) {
    return request.post(CHANGE_PASSWORD_URL, payload)
}

// ── 删除 ──

/** 删除指定作品 */
export function removeWork(workId) {
    return request.post(`${WORKS_URL}/${workId}`)
}
