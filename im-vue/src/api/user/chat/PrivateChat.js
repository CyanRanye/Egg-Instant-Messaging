/**
 * PrivateChat 组件接口
 * 对应组件：src/views/user/chat/PrivateChat.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const PROFILE_URL = '/profile'
const PROFILE_BY_USERNAME_URL = '/profile/by-username'
const CONTACTS_LIST_URL = '/v1/contacts/list'
const CONVERSATION_SUMMARIES_URL = '/v1/private-messages/conversation-summaries'
const CHAT_HISTORY_URL = '/v1/private-messages/history'
const CHAT_HISTORY_OLDER_URL = '/v1/private-messages/history/older'
const CHAT_HISTORY_NEWER_URL = '/v1/private-messages/history/newer'
const UNREAD_COUNTS_URL = '/v1/private-messages/unread-counts'
const MARK_ALL_AS_READ_URL = '/v1/private-messages/mark-all-as-read'
const MARK_ALL_READ_URL = '/v1/private-messages/mark-all-read'
const UPLOAD_CHAT_VOICE_URL = '/v1/files/upload-chat-voice'
const UPLOAD_CHAT_IMAGE_URL = '/v1/files/upload-chat-image'
const UPLOAD_CHAT_VIDEO_URL = '/v1/files/upload-chat-video'

// ── 查询 ──

/** 获取当前登录用户资料（用于取用户 ID） */
export function getCurrentUserProfile() {
    return request.get(PROFILE_URL)
}

/** 按账户号获取用户资料（昵称、头像、ID） */
export function getUserProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}

/** 获取全部联系人的会话摘要（每个联系人最后一条消息） */
export function getConversationSummaries() {
    return request.get(CONVERSATION_SUMMARIES_URL)
}

/** 获取各联系人的未读消息计数 */
export function getUnreadCounts() {
    return request.get(UNREAD_COUNTS_URL)
}

/** 获取与指定联系人的首屏聊天记录 */
export function getChatHistory(contactId, page, size) {
    return request.get(`${CHAT_HISTORY_URL}?contactId=${contactId}&page=${page}&size=${size}`)
}

/** 向上翻页：获取早于指定时间的聊天记录 */
export function getOlderChatHistory(contactId, beforeTime, lastDisplayedId, size) {
    return request.get(
        `${CHAT_HISTORY_OLDER_URL}?contactId=${contactId}&beforeTime=${encodeURIComponent(beforeTime)}&lastDisplayedId=${lastDisplayedId}&size=${size}`
    )
}

/** 获取晚于指定时间的新聊天记录 */
export function getNewerChatHistory(contactId, afterTime) {
    return request.get(`${CHAT_HISTORY_NEWER_URL}?contactId=${contactId}&afterTime=${encodeURIComponent(afterTime)}`)
}

// ── 提交/创建 ──

/** 分页获取联系人列表（支持 keyword 关键字过滤） */
export function getContactsPage(body) {
    return request.post(CONTACTS_LIST_URL, body)
}

/** 将与指定联系人的消息全部标记为已读 */
export function markContactMessagesAsRead(contactId) {
    return request.post(`${MARK_ALL_AS_READ_URL}?contactId=${contactId}`, {})
}

/** 一键已读：清空全部会话未读 */
export function markAllMessagesAsRead() {
    return request.post(MARK_ALL_READ_URL, {})
}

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
