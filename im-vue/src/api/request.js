import { api } from '@/js/common/api-client.js'

/**
 * 统一响应解包：成功返回业务数据（R.data），失败抛出带后端提示的 Error。
 * 所有 src/api 下的接口模块都通过本文件发请求，组件只处理业务数据与异常。
 */
async function unwrap(response) {
    if (!response) return null

    if (!response.ok) {
        let message = `请求失败（${response.status}）`
        let body = null
        try {
            body = await response.json()
            message = body?.errorData?.message || body?.message || body?.error || message
        } catch (e) {
            // 非 JSON 错误体（网关页、空响应）保持默认提示
        }
        const error = new Error(message)
        // 保留状态码与响应体，供需要按状态码分支的调用方使用
        error.status = response.status
        error.body = body
        throw error
    }

    if (response.status === 204) return null

    const contentType = response.headers.get('Content-Type') || ''
    // 非 JSON 响应（文件流、纯文本）原样返回，由调用方自行处理
    if (!contentType.includes('application/json')) return response

    try {
        return await response.json()
    } catch (e) {
        return null
    }
}

export const request = {
    get: (url, options) => api.get(url, options).then(unwrap),
    post: (url, body, options) => api.post(url, body, options).then(unwrap),
    put: (url, body, options) => api.put(url, body, options).then(unwrap),
    delete: (url, options) => api.delete(url, options).then(unwrap),
    /** 表单/文件上传：FormData 原样透传 */
    upload: (url, formData, options) => api.post(url, formData, options).then(unwrap),
    /** 文件下载：返回 blob 与原始响应（用于读取 Content-Disposition） */
    blob: async (url, options) => {
        const response = await api.get(url, options)
        if (!response.ok) {
            let message = `请求失败（${response.status}）`
            try {
                message = (await response.text()) || message
            } catch (e) {
                // 忽略读取失败，使用默认提示
            }
            throw new Error(message)
        }
        return { blob: await response.blob(), response }
    }
}
