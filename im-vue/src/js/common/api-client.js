import { getCachedPublicIp, refreshPublicIp } from './ip-client.js';
import { getAccessToken, refreshAccessToken, refreshAccessTokenDetailed } from './token-manager.js';

export { refreshAccessToken };

const API_BASE_URL = '/api';

/**
 * 会话失效事件
 *
 * 刷新令牌被服务端明确拒绝（401/403）时会派发此事件，
 * 由全局统一处理跳转登录页，避免每个页面各自判断、行为分叉。
 * 注意：只有「服务端明确拒绝」才派发，网络异常不会——
 * 否则一断网就会被踢回登录页。
 */
export const AUTH_EXPIRED_EVENT = 'eim:auth-expired';

function emitAuthExpired(reason) {
    try {
        window.dispatchEvent(new CustomEvent(AUTH_EXPIRED_EVENT, { detail: { reason } }));
    } catch (e) {
        console.error('[Auth] 派发会话失效事件失败:', e);
    }
}
// 检测是否为 JSON body（对象或字符串，需要序列化后发送）
function isJsonBody(body) {
    return body && (typeof body === 'object' || typeof body === 'string');
}

// 主动预刷新Token - 在accessToken过期前主动刷新
// 幂等：本模块加载时会自启一次，App.vue 挂载后又调用一次，
// 不做保护就会有两条定时器，刷新请求成倍。
let proactiveTimer = null;
export function startProactiveTokenRefresh() {
    if (proactiveTimer) return;
    tryRefreshToken();
    proactiveTimer = setInterval(tryRefreshToken, 5 * 60 * 1000);
}

async function tryRefreshToken() {
    const token = getAccessToken();
    if (!token) return;
    try {
        const payload = JSON.parse(atob(token.split('.')[1]));
        const exp = payload.exp * 1000;
        const now = Date.now();
        const remaining = exp - now;
        if (remaining < 10 * 60 * 1000) {
            await refreshAccessToken();
        }
    } catch (e) {
        console.error('[Token预刷新] 检查失败:', e);
    }
}

// 统一请求函数
// 传输安全由 HTTPS/TLS 承担，应用层不再对报文做加解密，
// 请求体与响应体均为明文 JSON。
//
// skipAuth：匿名接口（扫码登录的 create/poll/cancel 等）用。
// 这类请求本就不持有凭证，服务端返回 401 也不能代表「用户会话失效」，
// 否则登录页自己发的请求会把用户“踢”回登录页（表现为页面闪一下、请求重复）。
export async function apiRequest(url, options = {}, isRetry = false) {
    const { headers = {}, body, skipAuth = false, ...rest } = options;

    // 自动添加Authorization头（无 token 时不发空头，空 Authorization 会被部分代理/网关直接判 401）
    const accessToken = skipAuth ? null : getAccessToken();
    let clientPublicIp = getCachedPublicIp();
    if (!clientPublicIp) {
        // 缓存缺失/过期时后台重新获取（不阻塞本次请求，下次请求即带上）
        refreshPublicIp();
    }
    const defaultHeaders = {
        ...headers
    };
    if (accessToken) {
        defaultHeaders['Authorization'] = `Bearer ${accessToken}`;
    }
    // 内网部署时上报公网出口 IP，供后端查询 IP 属地
    if (clientPublicIp) {
        defaultHeaders['X-Client-Public-IP'] = clientPublicIp;
    }

    // 请求体序列化：FormData / 文件上传 / 纯文本原样透传，其余按 JSON 发送
    let requestBody = body;
    if (isJsonBody(body) && !(body instanceof FormData) && defaultHeaders['Content-Type'] !== 'text/plain') {
        requestBody = typeof body === 'string' ? body : JSON.stringify(body);
        if (!defaultHeaders['Content-Type']) {
            defaultHeaders['Content-Type'] = 'application/json';
        }
    }

    const response = await fetch(`${API_BASE_URL}${url}`, {
        headers: defaultHeaders,
        body: requestBody,
        ...rest
    });

    // Token过期处理：401且不是刷新请求本身
    // skipAuth 的匿名请求不参与：它们的 401 是服务端拒绝这个动作本身，
    // 与当前用户会话无关，不能触发刷新与全局登出。
    if (!skipAuth && response.status === 401 && !isRetry && url !== '/auth/refreshToken') {
        const { token: newAccessToken, cause } = await refreshAccessTokenDetailed();

        if (newAccessToken) {
            // 刷新成功，重试原请求
            return apiRequest(url, options, true);
        }

        // 只有服务端明确拒绝才算会话失效；网络/5xx 异常不算，
        // 否则短暂断网就会把用户踢回登录页。
        if (cause === 'unauthorized') {
            emitAuthExpired(cause);
        } else {
            console.warn('[Auth] 刷新未成功但非会话失效，原因:', cause);
        }
    }

    return unwrapR(response);
}

/**
 * 统一解包 R 响应体（{code, message, data, timestamp}）
 * 保持 Response 形状不变，调用方用法不变：
 * - 成功分支：response.json() 返回 data（业务数据），response.text() 返回可读消息
 * - 失败分支：response.json() 返回完整 body（含 errorData.message），response.text() 返回 message
 * 非 R 结构（文件流/SSE/裸 JSON）原样透传，不受影响。
 */
async function unwrapR(response) {
    const contentType = response.headers.get('Content-Type') || '';
    // 非 JSON（二进制下载、SSE 流式、纯文本等）→ 原样返回
    if (!contentType.includes('application/json')) return response;

    // 一次性读 body 缓存（之后 json/text 都用缓存，不重复读流）
    let body;
    try {
        body = await response.json();
    } catch {
        return response;
    }

    // 判定 R 结构：数字 code + message 字段（网关 429 等无 data 也命中）
    const isR = body && typeof body === 'object'
             && typeof body.code === 'number' && 'message' in body;
    if (!isR) {
        // 裸 JSON（数组/Map）原样返回，但 body 已被读取，重建 Response 恢复可读性
        return new Response(JSON.stringify(body), {
            status: response.status,
            statusText: response.statusText,
            headers: response.headers
        });
    }

    // 覆写实例方法：json()/text() 基于缓存 body，可重复调用
    response.json = async () => (response.ok ? body.data : body);
    response.text = async () => {
        if (response.ok) {
            // 成功且 data 为字符串（如"删除成功"）时返回 data，否则返回 message
            return typeof body.data === 'string' ? body.data : (body.message ?? JSON.stringify(body));
        }
        return body.message ?? JSON.stringify(body);
    };
    return response;
}

// 便捷方法
export const api = {
    get: (url, options) => apiRequest(url, { method: 'GET', ...options }),
    post: (url, body, options) => apiRequest(url, { method: 'POST', body, ...options }),
    put: (url, body, options) => apiRequest(url, { method: 'PUT', body, ...options }),
    delete: (url, options) => apiRequest(url, { method: 'DELETE', ...options })
};

export default apiRequest;

// 模块加载后立即启动Token主动预刷新
startProactiveTokenRefresh();
