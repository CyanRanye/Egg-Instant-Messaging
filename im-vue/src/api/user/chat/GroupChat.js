/**
 * GroupChat 组件接口
 * 对应组件：src/views/user/chat/GroupChat.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const GROUP_CHAT_SUMMARY_URL = '/group-chat/summary'
const GROUP_CHAT_HISTORY_URL = '/group-chat/history'
const PROFILE_URL = '/profile'
const PROFILE_BY_USERNAME_URL = '/profile/by-username'
const UPLOAD_CHAT_VOICE_URL = '/v1/files/upload-chat-voice'
const UPLOAD_CHAT_IMAGE_URL = '/v1/files/upload-chat-image'
const UPLOAD_CHAT_VIDEO_URL = '/v1/files/upload-chat-video'

// ── 查询 ──

/** 分页获取我加入的群聊摘要（支持 keyword 关键字过滤） */
export function getGroupChatSummaries({ page, size, keyword }) {
    const params = new URLSearchParams({ page: String(page), size: String(size) })
    if (keyword) params.set('keyword', keyword)
    return request.get(`${GROUP_CHAT_SUMMARY_URL}?${params.toString()}`)
}

/** 获取指定群的最近聊天记录 */
export function getGroupChatHistory(groupId, { page, size }) {
    return request.get(`${GROUP_CHAT_HISTORY_URL}/${groupId}?page=${page}&size=${size}`)
}

/** 向上翻页：获取早于指定时间的聊天记录 */
export function getOlderGroupMessages(groupId, { beforeTime, lastDisplayedId, size }) {
    return request.get(
        `${GROUP_CHAT_HISTORY_URL}/${groupId}/older?beforeTime=${encodeURIComponent(beforeTime)}&lastDisplayedId=${lastDisplayedId}&size=${size}`
    )
}

/** 获取晚于指定时间的新聊天记录 */
export function getNewerGroupMessages(groupId, { afterTime }) {
    return request.get(`${GROUP_CHAT_HISTORY_URL}/${groupId}/newer?afterTime=${encodeURIComponent(afterTime)}`)
}

/** 获取当前登录用户资料（用于取用户 ID） */
export function getCurrentUserProfile() {
    return request.get(PROFILE_URL)
}

/** 按账户号获取用户资料（昵称、头像、ID） */
export function getProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}

/** 获取群机器人「小悠」在本群的可用状态 */
export function getGroupBotStatus(groupId) {
    return request.get(`/groups/${groupId}/ai-bot`)
}

/** 分页获取群成员（含昵称、头像、群主/自己标记） */
export function getGroupChatMembers(groupId, { page = 1, size = 50, keyword = '' } = {}) {
    const params = new URLSearchParams({ page: String(page), size: String(size) })
    if (keyword) params.set('keyword', keyword)
    return request.get(`/groups/${groupId}/members?${params.toString()}`)
}

// ── 提交/创建 ──

/** 上传聊天语音文件 */
export function uploadChatVoiceFile(formData) {
    return request.upload(UPLOAD_CHAT_VOICE_URL, formData)
}

/** 上传聊天图片文件 */
export function uploadChatImageFile(formData) {
    return request.upload(UPLOAD_CHAT_IMAGE_URL, formData)
}

/** 上传聊天视频文件 */
export function uploadChatVideoFile(formData) {
    return request.upload(UPLOAD_CHAT_VIDEO_URL, formData)
}
