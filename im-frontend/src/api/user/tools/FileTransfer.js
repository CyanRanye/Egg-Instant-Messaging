/** FileTransfer 接口（对应文件：src/views/user/tools/FileTransfer.vue） */
import { request } from '@/api/request.js'

// ── 常量 ──

const CONTACTS_LIST_URL = '/v1/contacts/list'
const PROFILE_BY_USERNAME_URL = '/profile/by-username'
const SHARED_FILES_URL = '/v1/files/shared-files'
const MY_FILES_URL = '/v1/files/my-files'
const FILES_UPLOAD_URL = '/v1/files/upload'
const FILES_DOWNLOAD_URL = '/v1/files/download'
const FILES_DELETE_URL = '/v1/files/delete'

// ── 查询 ──

/** 按账户号获取用户资料（用于取头像） */
export function getUserProfileByUsername(username) {
    return request.get(`${PROFILE_BY_USERNAME_URL}?username=${encodeURIComponent(username)}`)
}

/** 获取与指定联系人共享的全部文件 */
export function getSharedFiles(contact) {
    return request.get(`${SHARED_FILES_URL}?contact=${encodeURIComponent(contact)}`)
}

/** 获取我参与的全部文件（发送与接收） */
export function getMyFiles() {
    return request.get(MY_FILES_URL)
}

/** 下载文件，返回 blob 与原始响应（用于读取 Content-Disposition） */
export function downloadFileBlob(fileId) {
    return request.blob(`${FILES_DOWNLOAD_URL}/${fileId}`)
}

// ── 提交/创建 ──

/** 分页获取联系人列表（支持 keyword 关键字过滤） */
export function getContactsPage(body) {
    return request.post(CONTACTS_LIST_URL, body)
}

/** 上传文件给指定接收人（FormData 原样透传） */
export function uploadFile(formData) {
    return request.upload(FILES_UPLOAD_URL, formData)
}

// ── 删除 ──

/** 删除指定文件 */
export function deleteFileById(fileId) {
    return request.post(`${FILES_DELETE_URL}/${fileId}`)
}
