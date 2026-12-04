/**
 * Plaza 组件接口
 * 对应组件：src/views/user/chat/Plaza.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const PROFILE_URL = '/profile'
const PLAZA_POSTS_URL = '/plaza/posts'
const PLAZA_COMMENTS_URL = '/plaza/comments'
const PLAZA_COMMENT_URL = '/plaza/comment'
const PLAZA_POST_UPDATE_URL = '/plaza/post/update'
const PLAZA_POST_PUBLISH_URL = '/plaza/post/publish'
const PLAZA_POST_DELETE_URL = '/plaza/post/delete'
const CONTACTS_LIST_URL = '/v1/contacts/list'

// ── 查询 ──

/** 获取当前登录用户资料（用户名、昵称、头像） */
export function getUserProfile() {
    return request.get(PROFILE_URL)
}

/** 分页获取广场帖子（scope: square/mine/friends，支持 keyword 与 targetUsername） */
export function getPlazaPosts(body) {
    return request.post(PLAZA_POSTS_URL, body)
}

/** 分页获取联系人列表（好友面板） */
export function getContactsPage(body) {
    return request.post(CONTACTS_LIST_URL, body)
}

/** 分页获取帖子留言 */
export function getPostComments(body) {
    return request.post(PLAZA_COMMENTS_URL, body)
}

// ── 提交/创建 ──

/** 发表帖子留言 */
export function createPostComment(body) {
    return request.post(PLAZA_COMMENT_URL, body)
}

/** 发布帖子（含图片/语音，FormData 原样透传） */
export function publishPlazaPost(formData) {
    return request.upload(PLAZA_POST_PUBLISH_URL, formData)
}

// ── 更新 ──

/** 编辑帖子正文与可见范围 */
export function updatePlazaPost(body) {
    return request.post(PLAZA_POST_UPDATE_URL, body)
}

// ── 删除 ──

/** 删除帖子（留言一并删除） */
export function removePlazaPost(postId) {
    return request.post(PLAZA_POST_DELETE_URL, { postId })
}
