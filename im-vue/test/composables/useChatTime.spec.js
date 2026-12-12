import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest'
import {
  formatTime,
  isSameDay,
  isYesterday,
  toLocalDateTimeString,
  getDateDividerText,
  shouldInsertDateDivider,
} from '@/composables/useChatTime.js'

/**
 * 聊天时间格式化
 *
 * 时间档位判断错的表现：今天发的消息显示成日期、跨年消息丢年份、
 * 分割线在消息列表里重复插入 —— 都不会抛异常，只会让人看错时间线。
 */

const FIXED_NOW = new Date(2026, 11, 12, 15, 30, 0) // 2026-12-12 15:30 本地时间

beforeEach(() => {
  vi.useFakeTimers()
  vi.setSystemTime(FIXED_NOW)
})

afterEach(() => {
  vi.useRealTimers()
})

describe('isSameDay', () => {
  it('忽略时分秒，只比年月日', () => {
    expect(isSameDay(new Date(2026, 11, 12, 0, 0, 1), new Date(2026, 11, 12, 23, 59, 59))).toBe(true)
    expect(isSameDay(new Date(2026, 11, 12), new Date(2026, 11, 13))).toBe(false)
    expect(isSameDay(new Date(2025, 11, 12), new Date(2026, 11, 12))).toBe(false)
  })
})

describe('isYesterday', () => {
  it('只认前一天，跨月也能算对', () => {
    expect(isYesterday(new Date(2026, 11, 11, 9, 0), new Date(2026, 11, 12, 9, 0))).toBe(true)
    expect(isYesterday(new Date(2026, 10, 30, 9, 0), new Date(2026, 11, 1, 9, 0))).toBe(true)
    expect(isYesterday(new Date(2026, 11, 10), new Date(2026, 11, 12))).toBe(false)
  })
})

describe('formatTime', () => {
  const timeOnly = /^\d{1,2}:\d{2}(\s?[AP]M)?$/

  it('今天的消息只显示时:分', () => {
    const text = formatTime(new Date(2026, 11, 12, 9, 5).toISOString())
    expect(text).toMatch(timeOnly)
  })

  it('昨天的消息带「昨天」前缀', () => {
    const text = formatTime(new Date(2026, 11, 11, 9, 5).toISOString())
    expect(text.startsWith('昨天 ')).toBe(true)
    expect(text).toMatch(/昨天 \d{1,2}:\d{2}/)
  })

  it('今年内的更早日期显示 月日 + 时间', () => {
    const text = formatTime(new Date(2026, 0, 3, 8, 7).toISOString())
    expect(text.startsWith('1月3日 ')).toBe(true)
  })

  it('跨年日期带年份', () => {
    const text = formatTime(new Date(2025, 11, 31, 23, 59).toISOString())
    expect(text.startsWith('2025年12月31日 ')).toBe(true)
  })

  it('空值返回空串（历史消息没有时间戳时不留脏字符）', () => {
    expect(formatTime('')).toBe('')
    expect(formatTime(null)).toBe('')
    expect(formatTime(undefined)).toBe('')
  })
})

describe('toLocalDateTimeString', () => {
  it('输出本地时间 yyyy-MM-ddTHH:mm:ss，各位补零', () => {
    expect(toLocalDateTimeString(new Date(2026, 0, 2, 3, 4, 5))).toBe('2026-01-02T03:04:05')
    expect(toLocalDateTimeString(new Date(2026, 11, 31, 23, 59, 59))).toBe('2026-12-31T23:59:59')
  })
})

describe('getDateDividerText', () => {
  it('今天 / 昨天 / 今年内 / 跨年 四档', () => {
    expect(getDateDividerText(new Date(2026, 11, 12, 8, 0))).toBe('今天')
    expect(getDateDividerText(new Date(2026, 11, 11, 8, 0))).toBe('昨天')
    expect(getDateDividerText(new Date(2026, 10, 5))).toBe('11月5日')
    expect(getDateDividerText(new Date(2025, 10, 5))).toBe('2025年11月5日')
  })
})

describe('shouldInsertDateDivider', () => {
  const sameDay = new Date(2026, 11, 12, 10, 0).toISOString()
  const nextDay = new Date(2026, 11, 13, 9, 0).toISOString()

  it('空列表一定插入（首条消息上方要有日期）', () => {
    expect(shouldInsertDateDivider([], nextDay)).toBe(true)
  })

  it('上一条已经是分割线时不再重复插入', () => {
    expect(shouldInsertDateDivider([{ type: 'divider' }], nextDay)).toBe(false)
  })

  it('上一条没有时间戳（图片/系统消息）时不插入，避免误判跨天', () => {
    expect(shouldInsertDateDivider([{ type: 'message', content: 'hi' }], nextDay)).toBe(false)
  })

  it('跨天才插入，同一天不插入', () => {
    expect(shouldInsertDateDivider([{ type: 'message', timestamp: sameDay }], sameDay)).toBe(false)
    expect(shouldInsertDateDivider([{ type: 'message', timestamp: sameDay }], nextDay)).toBe(true)
  })
})
