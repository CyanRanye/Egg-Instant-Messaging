// ============================================================
// Token 管理器 —— accessToken(内存) + refreshToken(HttpOnly Cookie)
// ------------------------------------------------------------
// 安全架构说明：
//  - accessToken  只存 JS 内存变量，页面刷新即丢失；XSS 即使偷到，
//    也只能在当前页面存活期内使用，且无法用于续期。
//  - refreshToken 存 HttpOnly Cookie（后端 Set-Cookie），JS 无法读取，
//    请求时由浏览器自动携带；XSS 拿不到，无法长期续期。
//  - 页面刷新 / 新开标签页后内存 accessToken 为空，通过
//    ensureAccessToken() 用 HttpOnly Cookie 静默换取新 accessToken。
//  - 登出时调用 clearTokens()：清内存 + 后端清 HttpOnly Cookie。
// ============================================================

import { refreshTokenUrl, isSecureContextAllowed } from './env.js';

let accessToken = null;        // 内存中的 accessToken，页面刷新即丢失
let refreshPromise = null;     // 并发刷新锁：同一时刻只允许一个刷新请求

/**
 * 「确定没有凭据」后的冷却窗口。
 *
 * 服务端已经明确回答过「你这儿没有/没有有效的 refreshToken」，
 * 短时间内再问一遍只会得到同样的 401。冷却期内直接返回，不发网络请求：
 *  - 避免页面里多个组件轮番触发刷新，把 401 打成一串；
 *  - 避免游客页、登出后页面变成「零成本刷接口」的入口。
 * 登录成功写入新 accessToken、或用户显式重试时立即解除。
 */
const NO_CREDENTIAL_COOLDOWN_MS = 30 * 1000;
let noCredentialUntil = 0;

/** 冷却期内不再请求刷新接口 */
function inNoCredentialCooldown() {
    return Date.now() < noCredentialUntil;
}

/** 立即解除冷却（登录成功、用户主动重试时调用） */
export function resetRefreshCooldown() {
    noCredentialUntil = 0;
}

/** 刷新地址：允许通过 VITE_REFRESH_URL 指向网关，规避 http 页面丢 Secure Cookie */
const REFRESH_URL = refreshTokenUrl();
const LOGOUT_URL = '/api/auth/logout';

/** 引导结果：供 UI 区分「未登录」与「网络异常」，避免误报登录失效 */
export const BootstrapResult = Object.freeze({
    OK: 'ok',                       // 拿到了可用的 accessToken
    NO_CREDENTIAL: 'no_credential', // Cookie 里没有 refreshToken，确实未登录
    FAILED: 'failed',               // 网络/服务异常，不代表登录态失效
});

/**
 * 同步读取内存中的 accessToken（页面刚刷新、引导刷新完成前可能为 null）
 */
export function getAccessToken() {
    return accessToken;
}

/**
 * 将 accessToken 写入内存（登录成功后调用）
 */
export function setAccessToken(token) {
    accessToken = token || null;
    // 拿到新 token 说明凭据已恢复，解除冷却
    if (accessToken) {
        noCredentialUntil = 0;
    }
}

/**
 * 刷新 Token：refreshToken 在 HttpOnly Cookie 中，由浏览器自动携带；
 * 成功后后端 Set-Cookie 轮换新的 refreshToken，响应 JSON 返回新 accessToken。
 * 带并发锁，防止多个 401 同时触发重复刷新。
 *
 * @returns {Promise<{token: string|null, cause: string}>}
 *   cause 用于区分失败原因，便于上层决定「回登录页」还是「提示网络错误」
 */
export async function refreshAccessTokenDetailed() {
    // 冷却期内已知没有凭据，直接返回，不产生网络请求
    if (inNoCredentialCooldown()) {
        return { token: null, cause: 'no_credential' };
    }

    // 已有进行中的刷新请求，直接复用其结果
    if (refreshPromise) {
        return refreshPromise;
    }

    refreshPromise = (async () => {
        try {
            const response = await fetch(REFRESH_URL, {
                method: 'POST',
                credentials: 'same-origin'
                // 注意：不要设置 Content-Type，避免触发 CORS 预检；
                // 本接口无请求体，靠 Cookie 鉴权
            });

            if (response.ok) {
                const data = await response.json();
                // 网关统一 R 结构：{code, message, data:{accessToken}}
                const token = data?.data?.accessToken || data?.accessToken;
                if (token) {
                    accessToken = token;
                    return { token, cause: 'ok' };
                }
                return { token: null, cause: 'malformed' };
            }

            // 401 = 服务端明确判定 refreshToken 无效（过期/已登出/被顶号）
            // 其余状态码（5xx、502 等）属于服务不可用，不能当作登录失效
            if (response.status === 401 || response.status === 403) {
                // 记住结论，冷却期内不再去问，避免 401 连环打点
                noCredentialUntil = Date.now() + NO_CREDENTIAL_COOLDOWN_MS;
                return { token: null, cause: 'unauthorized' };
            }
            if (response.status === 429) {
                // 被限流：短暂退避，避免多个调用点同时重试把窗口打满
                noCredentialUntil = Date.now() + 5 * 1000;
                console.warn('[Token刷新] 请求被限流，稍后重试');
                return { token: null, cause: 'rate_limited' };
            }
            console.warn('[Token刷新] 服务异常，状态码:', response.status);
            return { token: null, cause: 'server_error' };
        } catch (error) {
            // fetch 抛异常 = 网络不可达 / 证书未通过 / 被浏览器拦截
            console.error('[Token刷新] 请求失败:', error);
            return { token: null, cause: 'network_error' };
        }
    })();

    try {
        return await refreshPromise;
    } finally {
        refreshPromise = null;
    }
}

/**
 * 刷新 Token（简化签名）：只关心是否拿到 token
 * @returns {Promise<string|null>} 新 accessToken，失败为 null
 */
export async function refreshAccessToken() {
    const { token } = await refreshAccessTokenDetailed();
    return token;
}

/**
 * 启动引导：内存无 accessToken 时（页面刷新/新开标签），
 * 用 HttpOnly Cookie 静默换取新 accessToken；有则直接返回。
 *
 * @returns {Promise<string|null>}
 */
export async function ensureAccessToken() {
    if (accessToken) {
        return accessToken;
    }
    return await refreshAccessToken();
}

/**
 * 应用启动引导
 *
 * 与 ensureAccessToken 的区别：返回结构化结果而非裸 token，
 * 让调用方能区分「确实没登录」和「暂时连不上服务器」。
 * 这个区分很重要——页面冷启动时若把网络异常当成登录失效，
 * 用户会被毫无理由地踢回登录页。
 *
 * @returns {Promise<{result: string, token: string|null, cause: string}>}
 */
export async function bootstrapAuth() {
    if (accessToken) {
        return { result: BootstrapResult.OK, token: accessToken, cause: 'memory' };
    }

    // 非安全上下文下 Secure Cookie 不会被携带，提前给出可读的告警
    if (!isSecureContextAllowed()) {
        console.warn(
            '[Auth引导] 当前不是安全上下文（' + location.origin + '），' +
            '后端的 Secure Cookie 无法写入/携带。' +
            '请改用 https 访问，或配置 VITE_REFRESH_URL 指向网关 https 地址。'
        );
    }

    const { token, cause } = await refreshAccessTokenDetailed();

    if (token) {
        return { result: BootstrapResult.OK, token, cause };
    }

    // 服务端明确拒绝 → 确实没登录；其余 → 环境问题
    const result = cause === 'unauthorized'
        ? BootstrapResult.NO_CREDENTIAL
        : BootstrapResult.FAILED;

    return { result, token: null, cause };
}

/**
 * 登出清理：清空内存 accessToken 与 localStorage 残留键，
 * 默认并调用后端清除 HttpOnly refreshToken Cookie。
 *
 * @param {object} [options]
 * @param {boolean} [options.server=true] 是否通知后端登出。
 *   「被顶号 / 会话失效」这类被动终结必须传 { server: false }：
 *   此时本设备的 refreshToken 已在服务端失效，通知后端没有意义，
 *   而且后端会按账号维度删除会话记录，把新设备的有效会话一并杀掉
 *   （表现：新设备 WebSocket 无限「会话已失效」）。
 */
export async function clearTokens(options = {}) {
    const { server = true } = options;
    accessToken = null;
    // 登出后立刻再问一次刷新必然是 401，先进入冷却，避免登出瞬间多打一枪
    noCredentialUntil = Date.now() + NO_CREDENTIAL_COOLDOWN_MS;
    // 清理失效的 localStorage 键
    try {
        localStorage.removeItem('accessToken');
        localStorage.removeItem('refreshToken');
    } catch (e) {
        // ignore
    }
    if (!server) return;
    try {
        await fetch(LOGOUT_URL, { method: 'POST', credentials: 'same-origin' });
    } catch (error) {
        console.error('[登出] 清除 HttpOnly Cookie 失败:', error);
    }
}

/**
 * 获取当前有效的 EIM accessToken：
 *  - 内存中有且未过期 → 直接返回
 *  - 内存为空或已过期 → 尝试用 HttpOnly Cookie 静默换取新 token
 *  - 仍失败（未登录 EIM / cookie 已失效）→ 返回 null
 * 用于 EIM 站内需要携带 EIM 登录态的请求。
 */
export async function getValidAccessToken() {
    const current = accessToken;
    if (current && !isTokenExpired(current)) {
        return current;
    }
    return await refreshAccessToken();
}

export function isTokenExpired(token) {
    try {
        const payload = JSON.parse(atob(token.split('.')[1]));
        return !payload.exp || Date.now() >= payload.exp * 1000;
    } catch (e) {
        return true;
    }
}

/**
 * 解析 JWT 载荷
 * @param {string} token
 * @returns {object|null}
 */
export function decodeToken(token) {
    if (!token) return null;
    try {
        const payload = token.split('.')[1];
        const decoded = atob(payload.replace(/-/g, '+').replace(/_/g, '/'));
        return JSON.parse(
            decodeURIComponent(
                decoded.split('').map((c) => '%' + ('00' + c.charCodeAt(0).toString(16)).slice(-2)).join('')
            )
        );
    } catch (e) {
        return null;
    }
}