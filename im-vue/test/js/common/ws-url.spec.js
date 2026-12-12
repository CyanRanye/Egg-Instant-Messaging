import { describe, it, expect, beforeEach } from 'vitest'
import { buildWsUrl } from '@/js/common/ws-url.js'
import { DEVICE_ID_KEY } from '@/js/common/device-id.js'

/**
 * WebSocket 握手地址构造
 *
 * 约定不做 encodeURIComponent（后端手工 split('&') 解析），
 * 参数拼接顺序 / 空值省略一旦错，服务端会解析出错误的 token 或把账号判成离线。
 */
describe('buildWsUrl', () => {
  beforeEach(() => {
    localStorage.clear()
  })

  it('无参数且无 deviceId 时原样返回 base', () => {
    expect(buildWsUrl('wss://host:8443/wss/chat')).toBe('wss://host:8443/wss/chat')
  })

  it('按传入顺序拼接参数，并自动追加 did', () => {
    localStorage.setItem(DEVICE_ID_KEY, 'device-abc')
    expect(buildWsUrl('wss://host:8443/wss/chat', { token: 'jwt-token', popup: 1 }))
      .toBe('wss://host:8443/wss/chat?token=jwt-token&popup=1&did=device-abc')
  })

  it('null / undefined / 空串的参数被省略（不能拼出 token= 这种空值）', () => {
    expect(buildWsUrl('wss://h/wss/chat', { token: '', cip: null, roomId: undefined, popup: 1 }))
      .toBe('wss://h/wss/chat?popup=1')
  })

  it('值为 0 或 false 时仍保留（业务上可能是有意义的值）', () => {
    expect(buildWsUrl('wss://h/wss/chat', { popup: 0, replay: false }))
      .toBe('wss://h/wss/chat?popup=0&replay=false')
  })

  it('did 始终排在最后，便于后端按固定顺序解析', () => {
    localStorage.setItem(DEVICE_ID_KEY, 'd1')
    const url = buildWsUrl('wss://h/wss/chat', { token: 't' })
    expect(url.endsWith('&did=d1')).toBe(true)
    expect(url.indexOf('token=')).toBeLessThan(url.indexOf('did='))
  })

  it('token 中的 JWT 字符（- _ .）不做转义', () => {
    localStorage.setItem(DEVICE_ID_KEY, 'd1')
    const token = 'eyJhbGciOi-JIUzI1NiJ9.eyJzdWIiOiJhbGljZSJ9.sig_nature-1'
    expect(buildWsUrl('wss://h/wss/chat', { token })).toContain(`token=${token}`)
  })
})
