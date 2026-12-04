/**
 * ContactsAndGroups 组件接口
 * 对应组件：src/views/user/chat/ContactsAndGroups.vue
 */
import { request } from '@/api/request.js'

// ── 常量 ──

const CONTACTS_LIST_URL = '/v1/contacts/list'
const FRIEND_REQUESTS_URL = '/v1/contacts/request-list'
const BLACKLIST_URL = '/v1/contacts/blacklist'
const RECOMMEND_USERS_URL = '/users/recommend'
const CONTACT_SEARCH_URL = '/v1/contacts/search'
const SEND_FRIEND_REQUEST_URL = '/v1/contacts/send-request'
const HANDLE_FRIEND_REQUEST_URL = '/v1/contacts/handle-request'
const DELETE_CONTACT_URL = '/v1/contacts/delete'
const BLOCK_CONTACT_URL = '/v1/contacts/block'
const UNBLOCK_CONTACT_URL = '/v1/contacts/unblock'
const PROFILE_BY_USERNAME_URL = '/profile/by-username'

// ── 查询 ──

/** 分页获取好友列表（支持 keyword 关键字过滤） */
export function getContactList(body) {
    return request.post(CONTACTS_LIST_URL, body)
}

/** 获取收到的好友请求列表 */
export function getFriendRequests() {
    return request.post(FRIEND_REQUESTS_URL, {})
}

/** 获取黑名单用户列表 */
export function getBlacklist() {
    return request.post(BLACKLIST_URL, {})
}

/** 获取推荐用户（分页，seed 控制「换一批」） */
export function getRecommendedUsers(body) {
    return request.post(RECOMMEND_USERS_URL, body)
}

/** 按账户号或昵称搜索用户（分页） */
export function searchContacts(body) {
    return request.post(CONTACT_SEARCH_URL, body)
}

/** 分页获取指定群的成员列表 */
export function getGroupMembers(groupId, { page, size }) {
    return request.get(`/groups/${groupId}/members?page=${page}&size=${size}`)
}

/** 分页获取我加入的群聊 */
export function getMyGroups({ page, size }) {
    return request.get(`/groups/my-groups?page=${page}&size=${size}`)
}

/** 分页获取我管理的群聊 */
export function getManagedGroups({ page, size }) {
    return request.get(`/groups/managed-groups?page=${page}&size=${size}`)
}

/** 获取我的入群申请列表 */
export function getMyGroupRequests() {
    return request.get('/groups/my-requests')
}

/** 获取待我审核的入群申请列表 */
export function getPendingGroupRequests() {
    return request.get('/groups/pending-requests')
}

/** 按关键字搜索群聊（分页） */
export function searchGroupChats({ query, page, size }) {
    return request.get(`/groups/search?query=${encodeURIComponent(query)}&page=${page}&size=${size}`)
}

/** 按账户号获取用户资料 */
export function getProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}

/** 获取群机器人「小悠」在本群的可用状态 */
export function getGroupBotInfo(groupId) {
    return request.get(`/groups/${groupId}/ai-bot`)
}

// ── 提交/创建 ──

/** 发送好友请求 */
export function createFriendRequest(body) {
    return request.post(SEND_FRIEND_REQUEST_URL, body)
}

/** 接受/拒绝好友请求 */
export function handleContactRequest(body) {
    return request.post(HANDLE_FRIEND_REQUEST_URL, body)
}

/** 创建群聊 */
export function createGroup(body) {
    return request.post('/groups', body)
}

/** 上传群头像（仅群主） */
export function uploadGroupAvatarFile(groupId, formData) {
    return request.upload(`/groups/${groupId}/avatar`, formData)
}

/** 提交入群申请 */
export function createGroupJoinRequest(body) {
    return request.post('/groups/join-request', body)
}

/** 取消入群申请 */
export function cancelGroupJoinRequest(body) {
    return request.post('/groups/cancel-request', body)
}

/** 接受/拒绝入群申请 */
export function handleGroupJoinRequest(body) {
    return request.post('/groups/handle-request', body)
}

/** 开启群机器人「小悠」 */
export function enableGroupBot(groupId) {
    return request.post(`/groups/${groupId}/ai-bot`)
}

/** 退出群聊（群主调用即解散） */
export function leaveGroup(groupId) {
    return request.post(`/groups/${groupId}/leave`)
}

/** 踢出群成员 */
export function kickGroupMember(groupId, body) {
    return request.post(`/groups/${groupId}/kick`, body)
}

// ── 更新 ──

/** 更新群聊信息（当前开放群介绍） */
export function updateGroupInfo(groupId, body) {
    return request.post(`/groups/${groupId}/info`, body)
}

/** 拉黑用户 */
export function blockContact(body) {
    return request.post(BLOCK_CONTACT_URL, body)
}

/** 解除拉黑 */
export function unblockContact(body) {
    return request.post(UNBLOCK_CONTACT_URL, body)
}

// ── 删除 ──

/** 删除好友 */
export function removeContact(body) {
    return request.post(DELETE_CONTACT_URL, body)
}

/** 移除群机器人「小悠」 */
export function removeGroupBot(groupId) {
    return request.post(`/groups/${groupId}/ai-bot/remove`)
}
