import { describe, it, expect } from 'vitest'
import {
  displayName,
  displayInitial,
  nameFromCache,
  nicknameLength,
  validateNickname,
  NICKNAME_MAX_LENGTH,
} from '@/utils/displayName.js'

/**
 * 展示名工具
 *
 * 账户号不该直接出现在界面上：优先级弄错会让「改了昵称但列表不更新」，
 * 或用 emoji 当昵称时头像占位变成乱码方块。
 */
describe('displayName', () => {
  it('按 nickname → displayName → username 的优先级取展示名', () => {
    expect(displayName({ nickname: '爱丽丝', displayName: 'd', username: 'alice' })).toBe('爱丽丝')
    expect(displayName({ displayName: '展示名', username: 'alice' })).toBe('展示名')
    expect(displayName({ username: 'alice' })).toBe('alice')
  })

  it('空昵称不算命中，继续向后兜底', () => {
    expect(displayName({ nickname: '', displayName: '展示名', username: 'alice' })).toBe('展示名')
    expect(displayName({ nickname: '', username: 'alice' })).toBe('alice')
  })

  it('字符串直接当作展示名，空串走 fallback', () => {
    expect(displayName('张三')).toBe('张三')
    expect(displayName('')).toBe('')
    expect(displayName('', '匿名')).toBe('匿名')
  })

  it('null / undefined / 空对象走 fallback', () => {
    expect(displayName(null, '匿名')).toBe('匿名')
    expect(displayName(undefined, '匿名')).toBe('匿名')
    expect(displayName({}, '匿名')).toBe('匿名')
    expect(displayName(null)).toBe('')
  })
})

describe('displayInitial', () => {
  it('取首字符并转大写', () => {
    expect(displayInitial({ nickname: 'alice' })).toBe('A')
    expect(displayInitial({ username: 'bob' })).toBe('B')
  })

  it('按 Unicode 码点切分，emoji 不会被截成半个字符', () => {
    expect(displayInitial({ nickname: '😀小明' })).toBe('😀')
  })

  it('中文昵称保留原文，无名字时用默认问号', () => {
    expect(displayInitial({ nickname: '爱丽丝' })).toBe('爱')
    expect(displayInitial(null)).toBe('?')
    expect(displayInitial({}, '-')).toBe('-')
  })
})

describe('nameFromCache', () => {
  const cache = { alice: '爱丽丝' }

  it('命中缓存用昵称', () => {
    expect(nameFromCache(cache, 'alice')).toBe('爱丽丝')
  })

  it('未命中回退账户号，空账户号返回空串', () => {
    expect(nameFromCache(cache, 'bob')).toBe('bob')
    expect(nameFromCache(cache, '')).toBe('')
    expect(nameFromCache(null, 'alice')).toBe('alice')
  })
})

describe('昵称长度与校验', () => {
  it('长度按 Unicode 码点计（与服务端 NicknameRules 一致）', () => {
    expect(nicknameLength('abc')).toBe(3)
    expect(nicknameLength('爱丽丝')).toBe(3)
    expect(nicknameLength('😀😀')).toBe(2)
    expect(nicknameLength(null)).toBe(0)
    expect(nicknameLength(undefined)).toBe(0)
  })

  it('36 个字符是上限，超出报错', () => {
    expect(NICKNAME_MAX_LENGTH).toBe(36)
    expect(validateNickname('a'.repeat(36))).toBe('')
    expect(validateNickname('a'.repeat(37))).toBe('昵称最多 36 个字符')
    expect(validateNickname('好'.repeat(36))).toBe('')
    expect(validateNickname('好'.repeat(37))).toBe('昵称最多 36 个字符')
  })

  it('空白昵称被拒绝，前后空格不计入长度', () => {
    expect(validateNickname('')).toBe('昵称不能为空')
    expect(validateNickname('   ')).toBe('昵称不能为空')
    expect(validateNickname(null)).toBe('昵称不能为空')
    expect(validateNickname(`  ${'a'.repeat(36)}  `)).toBe('')
  })
})
