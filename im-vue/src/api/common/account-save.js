/** 保存账号接口（对应文件：src/js/common/account-save.js） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 获取当前登录用户资料（昵称、头像路径） */
export function getMyProfile() {
    return request.get('/profile')
}
