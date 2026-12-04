/** useAiAssist 接口（对应文件：src/composables/useAiAssist.js） */
import { getAccessToken } from '@/js/common/token-manager.js'

// ── 常量 ──

const ASSIST_STREAM_URL = '/api/ai/assist/stream'

// ── 提交/创建 ──

/** 发起 AI 助手流式请求，返回原始 Response（调用方自行读取 SSE 流） */
export function assistStream(payload, signal) {
    const headers = { 'Content-Type': 'application/json' }
    const token = getAccessToken()
    if (token) headers.Authorization = `Bearer ${token}`

    return fetch(ASSIST_STREAM_URL, {
        method: 'POST',
        headers,
        body: JSON.stringify(payload),
        signal
    }).then((response) => {
        if (!response.ok) {
            throw new Error(response.status === 401 ? '登录已过期，请重新登录' : `请求失败（${response.status}）`)
        }
        return response
    })
}
