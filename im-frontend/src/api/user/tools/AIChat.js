/** AIChat 接口（对应文件：src/views/user/tools/AIChat.vue） */
import { request } from '@/api/request.js'
import { getAccessToken } from '@/js/common/token-manager.js'

// ── 常量 ──

const MODELS_LIST_URL = '/ai/models/list'
const CHAT_STREAM_URL = '/api/ai/chat/stream'

// ── 查询 ──

/** 获取全部模型列表（含停用项，由调用方过滤） */
export function getAiModels() {
    return request.get(MODELS_LIST_URL)
}

// ── 提交/创建 ──

/** 发起流式对话请求，返回原始 Response（调用方自行读取 SSE 流） */
export function chatStream({ model, message, history, signal }) {
    const headers = { 'Content-Type': 'application/json' }
    const accessToken = getAccessToken()
    if (accessToken) headers.Authorization = `Bearer ${accessToken}`

    return fetch(`${CHAT_STREAM_URL}?model=${encodeURIComponent(model)}`, {
        method: 'POST',
        headers,
        body: JSON.stringify({ message, history }),
        signal
    }).then((response) => {
        if (!response.ok) throw new Error('请求失败: ' + response.status)
        return response
    })
}
