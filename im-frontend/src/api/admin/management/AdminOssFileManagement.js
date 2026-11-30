/** AdminOssFileManagement 组件接口（对应组件：src/views/admin/management/AdminOssFileManagement.vue） */
import { request } from '@/api/request.js'

// ── 查询 ──

/** 按前缀分页获取 OSS 对象列表（token 为翻页游标） */
export function getOssObjects({ prefix, token } = {}) {
    const params = new URLSearchParams({ prefix: prefix || '' })
    if (token) params.set('token', token)
    return request.get(`/admin/oss/objects?${params.toString()}`)
}

/** 下载 OSS 文件（返回 blob 与原始响应） */
export function downloadOssFile(key) {
    return request.blob(`/admin/oss/download?key=${encodeURIComponent(key)}`)
}

// ── 提交/创建 ──

/** 上传文件到 OSS（FormData 原样透传） */
export function uploadOssFile(formData) {
    return request.upload('/admin/oss/upload', formData)
}

/** 新建 OSS 文件夹 */
export function createOssFolder(payload) {
    return request.post('/admin/oss/folder', payload)
}

// ── 删除 ──

/** 删除 OSS 文件或文件夹（key 以 / 结尾表示文件夹） */
export function removeOssObject(key) {
    return request.post('/admin/oss/delete', { key })
}
