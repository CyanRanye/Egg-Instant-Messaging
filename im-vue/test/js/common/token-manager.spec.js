import { describe, it, expect, beforeEach, vi } from 'vitest'

/**
 * Token 管理器
 *
 * accessToken 只在内存里（页面刷新即丢），refreshToken 在 HttpOnly Cookie 里。
 * 这里的判定错一个分支的后果：
 *  - 把 5xx/断网当成「未登录」→ 一断网就把用户踢回登录页；
 *  - 把 401 当成成功 → 页面带着废 token 继续请求，整页数据空白；
 *  - 并发刷新没锁 → refreshToken 轮换互踩，双方都变未登录。
 *
 * 模块内部有内存态（token / 冷却窗口），每个用例都用 resetModules 取一份新的。
 */

const REFRESH_URL = '/api/auth/refreshToken'

/** 构造不带签名的 JWT（客户端只读载荷，不做验签） */
function b64urlJson(value) {
  const bytes = new TextEncoder().encode(JSON.stringify(value))
  let binary = ''
  for (const byte of bytes) binary += String.fromCharCode(byte)
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '')
}

function jwt(payload) {
  return `${b64urlJson({ alg: 'HS256' })}.${b64urlJson(payload)}.signature`
}

function jsonResponse(body, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
}

async function loadModule() {
  vi.resetModules()
  return import('@/js/common/token-manager.js')
}

describe('内存 accessToken', () => {
  let tm

  beforeEach(async () => {
    tm = await loadModule()
  })

  it('写入后可同步读取，空值归一化为 null', () => {
    expect(tm.getAccessToken()).toBeNull()
    tm.setAccessToken('token-a')
    expect(tm.getAccessToken()).toBe('token-a')
    tm.setAccessToken('')
    expect(tm.getAccessToken()).toBeNull()
  })
})

describe('JWT 解析', () => {
  let tm

  beforeEach(async () => {
    tm = await loadModule()
  })

  it('isTokenExpired：未来未过期、过去已过期', () => {
    const future = Math.floor(Date.now() / 1000) + 600
    const past = Math.floor(Date.now() / 1000) - 600
    expect(tm.isTokenExpired(jwt({ exp: future, sub: 'alice' }))).toBe(false)
    expect(tm.isTokenExpired(jwt({ exp: past, sub: 'alice' }))).toBe(true)
  })

  it('isTokenExpired：无 exp、乱码一律视为过期（宁可信其过期）', () => {
    expect(tm.isTokenExpired(jwt({ sub: 'alice' }))).toBe(true)
    expect(tm.isTokenExpired('not-a-jwt')).toBe(true)
    expect(tm.isTokenExpired('')).toBe(true)
    expect(tm.isTokenExpired(null)).toBe(true)
  })

  it('decodeToken 读出载荷，非法输入返回 null', () => {
    expect(tm.decodeToken(jwt({ sub: 'alice', name: '爱丽丝' }))).toMatchObject({
      sub: 'alice',
      name: '爱丽丝',
    })
    expect(tm.decodeToken('a.b')).toBeNull()
    expect(tm.decodeToken('')).toBeNull()
    expect(tm.decodeToken(null)).toBeNull()
    expect(tm.decodeToken('a.@@@.c')).toBeNull()
  })
})

describe('刷新 accessToken', () => {
  let tm

  beforeEach(async () => {
    tm = await loadModule()
    globalThis.fetch = vi.fn()
  })

  it('网关 R 结构：取 data.accessToken 并写回内存', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 200, data: { accessToken: 'new-token' } }))

    const result = await tm.refreshAccessTokenDetailed()
    expect(result).toEqual({ token: 'new-token', cause: 'ok' })
    expect(tm.getAccessToken()).toBe('new-token')
    expect(globalThis.fetch).toHaveBeenCalledWith(
      REFRESH_URL,
      expect.objectContaining({ method: 'POST', credentials: 'same-origin' }),
    )
  })

  it('兼容裸 { accessToken } 结构', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({ accessToken: 'bare-token' }))
    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: 'bare-token', cause: 'ok' })
  })

  it('状态码成功但没 token：判定为 malformed，不写入内存', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 200, data: {} }))
    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: null, cause: 'malformed' })
    expect(tm.getAccessToken()).toBeNull()
  })

  it('401 / 403 = 服务端明确拒绝：进入冷却，后续不再打网络', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({}, 401))

    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: null, cause: 'unauthorized' })
    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: null, cause: 'no_credential' })
    expect(globalThis.fetch).toHaveBeenCalledTimes(1)
  })

  it('冷却可被 resetRefreshCooldown 解除（用户主动重试）', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({}, 401))
    await tm.refreshAccessTokenDetailed()

    tm.resetRefreshCooldown()
    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 200, data: { accessToken: 'after-retry' } }))
    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: 'after-retry', cause: 'ok' })
    expect(globalThis.fetch).toHaveBeenCalledTimes(2)
  })

  it('写入新 token 会自动解除冷却', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({}, 401))
    await tm.refreshAccessTokenDetailed()

    tm.setAccessToken('manual-token')
    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 200, data: { accessToken: 'x' } }))
    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: 'x', cause: 'ok' })
  })

  it('429 限流：短暂退避并返回 rate_limited', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    globalThis.fetch.mockResolvedValue(jsonResponse({}, 429))

    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: null, cause: 'rate_limited' })
    // 退避窗口内不再请求
    await tm.refreshAccessTokenDetailed()
    expect(globalThis.fetch).toHaveBeenCalledTimes(1)
    warn.mockRestore()
  })

  it('5xx = 服务不可用，不能当成登录失效（不进冷却）', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    globalThis.fetch.mockResolvedValue(jsonResponse({}, 502))

    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: null, cause: 'server_error' })

    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 200, data: { accessToken: 'recovered' } }))
    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: 'recovered', cause: 'ok' })
    expect(globalThis.fetch).toHaveBeenCalledTimes(2)
    warn.mockRestore()
  })

  it('fetch 抛异常 = 网络不可达', async () => {
    const error = vi.spyOn(console, 'error').mockImplementation(() => {})
    globalThis.fetch.mockRejectedValue(new Error('offline'))

    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: null, cause: 'network_error' })
    error.mockRestore()
  })

  it('并发调用只发一次刷新请求', async () => {
    let resolveFetch
    globalThis.fetch.mockImplementation(() => new Promise((resolve) => { resolveFetch = resolve }))

    const first = tm.refreshAccessTokenDetailed()
    const second = tm.refreshAccessTokenDetailed()
    expect(globalThis.fetch).toHaveBeenCalledTimes(1)

    resolveFetch(jsonResponse({ code: 200, data: { accessToken: 'shared' } }))
    await expect(first).resolves.toEqual({ token: 'shared', cause: 'ok' })
    await expect(second).resolves.toEqual({ token: 'shared', cause: 'ok' })
  })

  it('refreshAccessToken 只回 token 或 null', async () => {
    globalThis.fetch.mockResolvedValueOnce(jsonResponse({ code: 200, data: { accessToken: 'ok-token' } }))
    await expect(tm.refreshAccessToken()).resolves.toBe('ok-token')

    globalThis.fetch.mockResolvedValueOnce(jsonResponse({}, 401))
    await expect(tm.refreshAccessToken()).resolves.toBeNull()
  })
})

describe('启动引导 bootstrapAuth', () => {
  let tm

  beforeEach(async () => {
    tm = await loadModule()
    globalThis.fetch = vi.fn()
  })

  it('内存已有 token：直接 OK，不发请求', async () => {
    tm.setAccessToken('memory-token')
    await expect(tm.bootstrapAuth()).resolves.toEqual({
      result: 'ok',
      token: 'memory-token',
      cause: 'memory',
    })
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })

  it('无 token 且服务端明确拒绝 → no_credential（确实没登录）', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({}, 401))
    await expect(tm.bootstrapAuth()).resolves.toEqual({
      result: 'no_credential',
      token: null,
      cause: 'unauthorized',
    })
  })

  it('无 token 且服务异常 → failed（不能把网络问题当登录失效）', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    globalThis.fetch.mockResolvedValue(jsonResponse({}, 500))

    const result = await tm.bootstrapAuth()
    expect(result.result).toBe('failed')
    expect(result.token).toBeNull()
    warn.mockRestore()
  })
})

describe('登出清理 clearTokens', () => {
  let tm

  beforeEach(async () => {
    tm = await loadModule()
    globalThis.fetch = vi.fn()
    localStorage.clear()
  })

  it('清内存与历史 localStorage 里的 token 键', async () => {
    tm.setAccessToken('token')
    localStorage.setItem('accessToken', 'legacy')
    localStorage.setItem('refreshToken', 'legacy2')

    await tm.clearTokens({ server: false })

    expect(tm.getAccessToken()).toBeNull()
    expect(localStorage.getItem('accessToken')).toBeNull()
    expect(localStorage.getItem('refreshToken')).toBeNull()
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })

  it('默认会通知后端清 HttpOnly Cookie', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({}))
    await tm.clearTokens()
    expect(globalThis.fetch).toHaveBeenCalledWith('/api/auth/logout', expect.objectContaining({ method: 'POST' }))
  })

  it('被动终结（被顶号）传 server:false 时不打扰后端，避免连带杀掉新设备会话', async () => {
    await tm.clearTokens({ server: false })
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })

  it('登出后进入冷却，不会立刻再问一次刷新接口', async () => {
    await tm.clearTokens({ server: false })
    await expect(tm.refreshAccessTokenDetailed()).resolves.toEqual({ token: null, cause: 'no_credential' })
    expect(globalThis.fetch).not.toHaveBeenCalled()
  })
})
