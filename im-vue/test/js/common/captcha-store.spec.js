import { describe, it, expect, beforeEach, vi, afterEach } from 'vitest'
import {
  getCaptchaPass,
  setCaptchaPass,
  clearCaptchaPass,
  getCaptchaToken,
  describeCaptchaRemain,
} from '@/js/common/captcha-store.js'
import { ensureDeviceId } from '@/js/common/device-id.js'

/**
 * 滑动验证免验证凭证
 *
 * 这个文件决定「同一台设备能否跳过滑动验证」：
 * 过期边界算错会让凭证永不过期（安全风险），
 * 设备校验缺失则会把凭证带到另一台机器上。
 */
const STORAGE_KEY = 'eim_captcha_pass'
const HOUR = 3600 * 1000

describe('凭证存取', () => {
  beforeEach(() => {
    localStorage.clear()
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-12-12T10:00:00'))
  })

  afterEach(() => {
    vi.useRealTimers()
  })

  it('保存后可读回，并带上设备标识', () => {
    const expiresAt = Date.now() + 2 * HOUR
    expect(setCaptchaPass({ token: 'tk-1', expiresAt })).toBe(true)

    const pass = getCaptchaPass()
    expect(pass.token).toBe('tk-1')
    expect(pass.expiresAt).toBe(expiresAt)
    expect(pass.remainSeconds).toBeGreaterThan(7000)

    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY))
    expect(raw.deviceId).toBe(ensureDeviceId())
    expect(raw.savedAt).toBe(Date.now())
  })

  it('必填字段缺失时拒绝保存', () => {
    expect(setCaptchaPass({ token: '', expiresAt: Date.now() + HOUR })).toBe(false)
    expect(setCaptchaPass({ token: 'tk', expiresAt: Number.NaN })).toBe(false)
    expect(setCaptchaPass({ token: 'tk', expiresAt: 'later' })).toBe(false)
    expect(setCaptchaPass()).toBe(false)
    expect(localStorage.getItem(STORAGE_KEY)).toBeNull()
  })

  it('距过期不足 5 分钟时提前作废并清掉本地记录', () => {
    setCaptchaPass({ token: 'tk', expiresAt: Date.now() + 4 * 60 * 1000 })
    expect(getCaptchaPass()).toBeNull()
    expect(localStorage.getItem(STORAGE_KEY)).toBeNull()
  })

  it('过期时间刚过 5 分钟余量仍可用', () => {
    setCaptchaPass({ token: 'tk', expiresAt: Date.now() + 6 * 60 * 1000 })
    expect(getCaptchaPass()?.token).toBe('tk')
  })

  it('设备标识变了（清缓存 / 换浏览器 profile）后凭证作废', () => {
    setCaptchaPass({ token: 'tk', expiresAt: Date.now() + 2 * HOUR, deviceId: 'device-old' })
    expect(getCaptchaPass()).toBeNull()
    expect(localStorage.getItem(STORAGE_KEY)).toBeNull()
  })

  it('存储损坏 / 结构不对时按无凭证处理', () => {
    localStorage.setItem(STORAGE_KEY, '{ broken json')
    expect(getCaptchaPass()).toBeNull()

    localStorage.setItem(STORAGE_KEY, JSON.stringify({ token: '', expiresAt: Date.now() + HOUR }))
    expect(getCaptchaPass()).toBeNull()

    localStorage.setItem(STORAGE_KEY, JSON.stringify({ token: 'tk', expiresAt: 'soon' }))
    expect(getCaptchaPass()).toBeNull()
  })

  it('clearCaptchaPass 清空凭证；getCaptchaToken 无凭证时给空串', () => {
    expect(getCaptchaToken()).toBe('')
    setCaptchaPass({ token: 'tk-2', expiresAt: Date.now() + 2 * HOUR })
    expect(getCaptchaToken()).toBe('tk-2')

    clearCaptchaPass()
    expect(getCaptchaToken()).toBe('')
    expect(getCaptchaPass()).toBeNull()
  })
})

describe('剩余有效期文案', () => {
  it('按天 / 小时 / 分钟降级展示', () => {
    expect(describeCaptchaRemain(86400 * 3)).toBe('3 天内免验证')
    expect(describeCaptchaRemain(86400)).toBe('1 天内免验证')
    expect(describeCaptchaRemain(3600 * 2)).toBe('2 小时内免验证')
    expect(describeCaptchaRemain(3599)).toBe('59 分钟内免验证')
    expect(describeCaptchaRemain(90)).toBe('1 分钟内免验证')
  })

  it('非正数 / 非法值不展示文案', () => {
    expect(describeCaptchaRemain(0)).toBe('')
    expect(describeCaptchaRemain(-10)).toBe('')
    expect(describeCaptchaRemain(Number.NaN)).toBe('')
    expect(describeCaptchaRemain(undefined)).toBe('')
  })
})
