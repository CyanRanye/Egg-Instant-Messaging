import { describe, it, expect } from 'vitest'
import { assetUrl, avatarUrl, wsBaseUrl } from '@/js/common/asset-url.js'

/**
 * 静态资源 / WebSocket 地址拼接
 *
 * Web 端与 Electron 端约定「页面与网关同主机、固定 8443 端口」，
 * 拼错的表现是头像全部裂图、WSS 连不上（页面还在，只是永远收不到消息）。
 */
describe('assetUrl', () => {
  it('相对路径拼到网关 https://{hostname}:8443', () => {
    expect(assetUrl('uploads/a.png')).toBe(`https://${window.location.hostname}:8443/uploads/a.png`)
  })

  it('带前导斜杠时不会拼出双斜杠', () => {
    expect(assetUrl('/uploads/a.png')).toBe(`https://${window.location.hostname}:8443/uploads/a.png`)
    expect(assetUrl('uploads/a.png')).toBe(`https://${window.location.hostname}:8443/uploads/a.png`)
  })

  it('完整地址与 data: 原样返回', () => {
    for (const url of [
      'https://cdn.example.com/a.png',
      'http://cdn.example.com/a.png',
      '//cdn.example.com/a.png',
      'data:image/png;base64,AAA',
    ]) {
      expect(assetUrl(url)).toBe(url)
    }
  })

  it('空路径返回空串，避免渲染出「https://host:8443/」这种垃圾地址', () => {
    expect(assetUrl('')).toBe('')
    expect(assetUrl(null)).toBe('')
    expect(assetUrl(undefined)).toBe('')
  })
})

describe('avatarUrl', () => {
  it('纯文件名补 /uploads/ 前缀', () => {
    expect(avatarUrl('uuid_1.png')).toBe(`https://${window.location.hostname}:8443/uploads/uuid_1.png`)
  })

  it('已带前导斜杠时同样归一化', () => {
    expect(avatarUrl('/uuid_1.png')).toBe(`https://${window.location.hostname}:8443/uploads/uuid_1.png`)
  })

  it('完整 URL 与 data: 原样返回（不重复拼网关）', () => {
    expect(avatarUrl('https://cdn.example.com/a.png')).toBe('https://cdn.example.com/a.png')
    expect(avatarUrl('data:image/png;base64,AAA')).toBe('data:image/png;base64,AAA')
  })

  it('无头像返回空串，由组件渲染默认头像', () => {
    expect(avatarUrl('')).toBe('')
    expect(avatarUrl(null)).toBe('')
    expect(avatarUrl(undefined)).toBe('')
  })
})

describe('wsBaseUrl', () => {
  it('固定 wss + 8443', () => {
    expect(wsBaseUrl()).toBe(`wss://${window.location.hostname}:8443`)
    expect(wsBaseUrl().startsWith('wss://')).toBe(true)
  })
})
