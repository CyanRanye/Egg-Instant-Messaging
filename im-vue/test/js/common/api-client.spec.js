import { describe, it, expect, beforeEach, afterEach, vi } from 'vitest'

/**
 * 统一请求封装
 *
 * 这里承担四件事，任何一件错了都是线上事故：
 *  1. 自动带 Authorization / 公网 IP 头；
 *  2. 请求体序列化（对象转 JSON，FormData 原样）；
 *  3. 401 时刷新 token 并重放一次，且「网络异常」不能当会话失效；
 *  4. 解包网关 R 结构，让调用方继续用 response.json() 拿业务数据。
 */

const mocks = vi.hoisted(() => ({
  getAccessToken: vi.fn(() => null),
  refreshAccessToken: vi.fn(),
  refreshAccessTokenDetailed: vi.fn(),
  getCachedPublicIp: vi.fn(() => ''),
  refreshPublicIp: vi.fn(),
}))

vi.mock('@/js/common/token-manager.js', () => ({
  getAccessToken: mocks.getAccessToken,
  refreshAccessToken: mocks.refreshAccessToken,
  refreshAccessTokenDetailed: mocks.refreshAccessTokenDetailed,
}))

vi.mock('@/js/common/ip-client.js', () => ({
  getCachedPublicIp: mocks.getCachedPublicIp,
  refreshPublicIp: mocks.refreshPublicIp,
}))

function jsonResponse(body, status = 200, contentType = 'application/json') {
  return new Response(JSON.stringify(body), {
    status,
    headers: { 'Content-Type': contentType },
  })
}

let client

beforeEach(async () => {
  // 模块加载时会启动 5 分钟的主动预刷新定时器，用假定时器避免污染事件循环
  vi.useFakeTimers()
  vi.resetModules()
  mocks.getAccessToken.mockReturnValue(null)
  mocks.getCachedPublicIp.mockReturnValue('')
  mocks.refreshAccessTokenDetailed.mockReset()
  mocks.refreshPublicIp.mockClear()

  globalThis.fetch = vi.fn().mockResolvedValue(jsonResponse({ code: 200, message: 'ok', data: {} }))
  client = await import('@/js/common/api-client.js')
})

afterEach(() => {
  vi.useRealTimers()
})

describe('请求构造', () => {
  it('统一拼上 /api 前缀并透传方法', async () => {
    await client.apiRequest('/users/me', { method: 'GET' })
    expect(globalThis.fetch).toHaveBeenCalledWith('/api/users/me', expect.objectContaining({ method: 'GET' }))
  })

  it('有 token 时自动加 Bearer 头', async () => {
    mocks.getAccessToken.mockReturnValue('jwt-token')
    await client.apiRequest('/users/me')

    const [, init] = globalThis.fetch.mock.calls[0]
    expect(init.headers.Authorization).toBe('Bearer jwt-token')
  })

  it('无 token 时不发空 Authorization 头（空头会被网关判 401）', async () => {
    await client.apiRequest('/users/me')
    const [, init] = globalThis.fetch.mock.calls[0]
    expect('Authorization' in init.headers).toBe(false)
  })

  it('skipAuth 的匿名接口不带凭证，也不占用会话失效逻辑', async () => {
    mocks.getAccessToken.mockReturnValue('jwt-token')
    await client.apiRequest('/auth/qr/create', { skipAuth: true })

    const [, init] = globalThis.fetch.mock.calls[0]
    expect('Authorization' in init.headers).toBe(false)
  })

  it('有公网 IP 缓存时上报 X-Client-Public-IP，没有则后台刷新', async () => {
    mocks.getCachedPublicIp.mockReturnValue('203.0.113.7')
    await client.apiRequest('/users/me')
    expect(globalThis.fetch.mock.calls[0][1].headers['X-Client-Public-IP']).toBe('203.0.113.7')

    mocks.getCachedPublicIp.mockReturnValue('')
    await client.apiRequest('/users/me')
    expect(mocks.refreshPublicIp).toHaveBeenCalled()
    expect('X-Client-Public-IP' in globalThis.fetch.mock.calls[1][1].headers).toBe(false)
  })
})

describe('请求体序列化', () => {
  it('对象按 JSON 发送并补 Content-Type', async () => {
    await client.api.post('/messages', { content: '你好' })
    const [, init] = globalThis.fetch.mock.calls[0]

    expect(init.body).toBe(JSON.stringify({ content: '你好' }))
    expect(init.headers['Content-Type']).toBe('application/json')
  })

  it('字符串 body 原样发送（不二次序列化）', async () => {
    await client.api.post('/raw', 'plain-json')
    const [, init] = globalThis.fetch.mock.calls[0]

    expect(init.body).toBe('plain-json')
    expect(init.headers['Content-Type']).toBe('application/json')
  })

  it('显式 text/plain 时不动 body 也不加 JSON 头', async () => {
    await client.api.post('/text', 'a,b,c', { headers: { 'Content-Type': 'text/plain' } })
    const [, init] = globalThis.fetch.mock.calls[0]

    expect(init.body).toBe('a,b,c')
    expect(init.headers['Content-Type']).toBe('text/plain')
  })

  it('FormData 原样透传，由浏览器自己生成 boundary', async () => {
    const form = new FormData()
    form.append('file', new Blob(['x']), 'a.png')

    await client.api.post('/upload', form)
    const [, init] = globalThis.fetch.mock.calls[0]

    expect(init.body).toBe(form)
    expect('Content-Type' in init.headers).toBe(false)
  })

  it('自定义头会被保留', async () => {
    await client.apiRequest('/x', { headers: { 'X-Trace-Id': 'abc' } })
    expect(globalThis.fetch.mock.calls[0][1].headers['X-Trace-Id']).toBe('abc')
  })
})

describe('401 续期与重放', () => {
  it('刷新成功后自动重放原请求，且第二次带上新 token', async () => {
    globalThis.fetch
      .mockResolvedValueOnce(jsonResponse({ code: 401, message: 'expired' }, 401))
      .mockResolvedValueOnce(jsonResponse({ code: 200, message: 'ok', data: { id: 7 } }))
    mocks.refreshAccessTokenDetailed.mockResolvedValue({ token: 'new-token', cause: 'ok' })
    mocks.getAccessToken.mockReturnValueOnce('old-token').mockReturnValue('new-token')

    const response = await client.apiRequest('/users/me')

    expect(globalThis.fetch).toHaveBeenCalledTimes(2)
    expect(globalThis.fetch.mock.calls[1][1].headers.Authorization).toBe('Bearer new-token')
    await expect(response.json()).resolves.toEqual({ id: 7 })
  })

  it('服务端明确拒绝（unauthorized）才派发会话失效事件', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 401, message: 'no cred' }, 401))
    mocks.refreshAccessTokenDetailed.mockResolvedValue({ token: null, cause: 'unauthorized' })

    const handler = vi.fn()
    window.addEventListener(client.AUTH_EXPIRED_EVENT, handler)

    await client.apiRequest('/users/me')

    expect(handler).toHaveBeenCalledTimes(1)
    expect(handler.mock.calls[0][0].detail).toEqual({ reason: 'unauthorized' })
    expect(globalThis.fetch).toHaveBeenCalledTimes(1)

    window.removeEventListener(client.AUTH_EXPIRED_EVENT, handler)
  })

  it('网络异常导致刷新失败时不派发事件（否则一断网就被踢回登录页）', async () => {
    const warn = vi.spyOn(console, 'warn').mockImplementation(() => {})
    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 401, message: 'expired' }, 401))
    mocks.refreshAccessTokenDetailed.mockResolvedValue({ token: null, cause: 'network_error' })

    const handler = vi.fn()
    window.addEventListener(client.AUTH_EXPIRED_EVENT, handler)

    const response = await client.apiRequest('/users/me')

    expect(handler).not.toHaveBeenCalled()
    expect(globalThis.fetch).toHaveBeenCalledTimes(1)
    expect(response.status).toBe(401)

    window.removeEventListener(client.AUTH_EXPIRED_EVENT, handler)
    warn.mockRestore()
  })

  it('重放仍然 401 时不再无限刷新（isRetry 生效）', async () => {
    globalThis.fetch
      .mockResolvedValueOnce(jsonResponse({ code: 401 }, 401))
      .mockResolvedValueOnce(jsonResponse({ code: 401 }, 401))
    mocks.refreshAccessTokenDetailed.mockResolvedValue({ token: 'new-token', cause: 'ok' })

    await client.apiRequest('/users/me')

    expect(globalThis.fetch).toHaveBeenCalledTimes(2)
    expect(mocks.refreshAccessTokenDetailed).toHaveBeenCalledTimes(1)
  })

  it('skipAuth 的 401 不触发刷新（登录页自己发的请求不能把自己踢走）', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 401 }, 401))

    await client.apiRequest('/auth/qr/poll', { skipAuth: true })

    expect(mocks.refreshAccessTokenDetailed).not.toHaveBeenCalled()
    expect(globalThis.fetch).toHaveBeenCalledTimes(1)
  })

  it('刷新接口自身的 401 不再触发刷新', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 401 }, 401))

    await client.apiRequest('/auth/refreshToken')

    expect(mocks.refreshAccessTokenDetailed).not.toHaveBeenCalled()
  })
})

describe('响应解包', () => {
  it('R 结构成功：json() 给业务数据，text() 给消息', async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse({ code: 200, message: '操作成功', data: { id: 1, name: '群聊' } }),
    )

    const response = await client.api.get('/groups/1')
    await expect(response.json()).resolves.toEqual({ id: 1, name: '群聊' })
    await expect(response.text()).resolves.toBe('操作成功')
  })

  it('成功且 data 是字符串时 text() 直接给 data', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse({ code: 200, message: 'ok', data: '删除成功' }))

    const response = await client.api.delete('/groups/1')
    await expect(response.text()).resolves.toBe('删除成功')
  })

  it('R 结构失败：json() 给完整 body，text() 给 message', async () => {
    globalThis.fetch.mockResolvedValue(
      jsonResponse({ code: 500, message: '群不存在', data: null }, 400),
    )

    const response = await client.api.get('/groups/404')
    expect(response.ok).toBe(false)
    await expect(response.json()).resolves.toEqual({ code: 500, message: '群不存在', data: null })
    await expect(response.text()).resolves.toBe('群不存在')
  })

  it('非 JSON 响应（文件流 / 纯文本）原样返回', async () => {
    const raw = new Response('binary', { status: 200, headers: { 'Content-Type': 'application/octet-stream' } })
    globalThis.fetch.mockResolvedValue(raw)

    const response = await client.api.get('/download/file')
    expect(response).toBe(raw)
  })

  it('裸 JSON（没有 code/message）重建后仍可读取，不被当成 R 吞掉 data', async () => {
    globalThis.fetch.mockResolvedValue(jsonResponse([{ id: 1 }, { id: 2 }]))

    const response = await client.api.get('/list')
    await expect(response.json()).resolves.toEqual([{ id: 1 }, { id: 2 }])
  })

  it('响应体不是合法 JSON 时原样返回，不抛异常', async () => {
    const broken = new Response('not-json', { status: 200, headers: { 'Content-Type': 'application/json' } })
    globalThis.fetch.mockResolvedValue(broken)

    const response = await client.api.get('/weird')
    expect(response).toBe(broken)
  })
})

describe('便捷方法', () => {
  it.each([
    ['get', 'GET'],
    ['post', 'POST'],
    ['put', 'PUT'],
    ['delete', 'DELETE'],
  ])('api.%s 使用 %s 方法', async (method, verb) => {
    if (method === 'get' || method === 'delete') await client.api[method]('/x')
    else await client.api[method]('/x', { a: 1 })

    expect(globalThis.fetch.mock.calls[0][1].method).toBe(verb)
  })

  it('网络层异常向上抛出，由调用方决定兜底文案', async () => {
    globalThis.fetch.mockRejectedValue(new Error('network down'))
    await expect(client.api.get('/users/me')).rejects.toThrow('network down')
  })
})
