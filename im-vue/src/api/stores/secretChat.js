/** secretChat store 接口（对应文件：src/stores/secretChat.js） */
import { request } from '@/api/request.js'

// ── 常量 ──

const SECRET_CHAT_PREFERENCES_URL = '/v1/secret-chat/preferences'

// ── 查询 ──

/** 获取服务端保存的密聊偏好（接收模式、弹窗模式） */
export function getSecretChatPreferences() {
    return request.get(SECRET_CHAT_PREFERENCES_URL)
}

// ── 提交 ──

/** 上报密聊偏好（接收模式、弹窗模式） */
export function updateSecretChatPreferences(preferences) {
    return request.post(SECRET_CHAT_PREFERENCES_URL, preferences)
}
