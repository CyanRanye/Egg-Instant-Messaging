/** 头像缓存接口（对应文件：src/js/common/avatar-cache.js） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 按用户名获取用户资料（头像缓存读取头像路径的唯一来源） */
export function getUserProfileByUsername(username) {
    return request.get(`/profile/by-username?username=${encodeURIComponent(username)}`)
}
