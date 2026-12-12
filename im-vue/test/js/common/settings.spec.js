import { describe, it, expect, beforeEach } from 'vitest'
import {
  START_PAGE_KEY,
  START_PAGE_OPTIONS,
  readStartPage,
  writeStartPage,
  readDanmakuDefault,
  writeDanmakuDefault,
  readRemoteLoginAlert,
  writeRemoteLoginAlert,
  readSecretReceiveMode,
  writeSecretReceiveMode,
  readSecretPopupMode,
  writeSecretPopupMode,
  DANMAKU_DEFAULT_KEY,
  SECRET_RECEIVE_MODE_KEY,
} from '@/js/common/settings.js'

/**
 * 双端共用的本地设置项
 *
 * 存量值非法时必须回落到默认，否则主界面会因为「找不到页面」直接白屏；
 * 默认值写反的表现则是「用户明明没关，弹幕/提醒却全没了」。
 */
describe('起始页面', () => {
  beforeEach(() => localStorage.clear())

  it('未设置时默认世界频道', () => {
    expect(readStartPage()).toBe('world-chat')
  })

  it('写入后能读回，且只接受已知 key', () => {
    writeStartPage('plaza')
    expect(readStartPage()).toBe('plaza')

    writeStartPage('not-a-page')
    expect(readStartPage()).toBe('plaza', '非法值不应覆盖已有设置')
    expect(START_PAGE_OPTIONS.some((item) => item.key === 'not-a-page')).toBe(false)
  })

  it('存量非法值（改版删掉的页面）回落到默认，避免主界面白屏', () => {
    localStorage.setItem(START_PAGE_KEY, 'removed-page')
    expect(readStartPage()).toBe('world-chat')
  })

  it('可选项 key 与标签一一对应', () => {
    expect(START_PAGE_OPTIONS.map((item) => item.key)).toEqual([
      'world-chat',
      'private-chat',
      'group-chat',
      'plaza',
      'kuolie',
      'voice-chat-room',
    ])
    expect(START_PAGE_OPTIONS.every((item) => item.label.length > 0)).toBe(true)
  })
})

describe('开关类设置', () => {
  beforeEach(() => localStorage.clear())

  it('直播弹幕默认开启，只有显式写 0 才关', () => {
    expect(readDanmakuDefault()).toBe(true)
    expect(localStorage.getItem(DANMAKU_DEFAULT_KEY)).toBeNull()

    writeDanmakuDefault(false)
    expect(localStorage.getItem(DANMAKU_DEFAULT_KEY)).toBe('0')
    expect(readDanmakuDefault()).toBe(false)

    writeDanmakuDefault(true)
    expect(readDanmakuDefault()).toBe(true)
  })

  it('异地登录提醒默认开启', () => {
    expect(readRemoteLoginAlert()).toBe(true)
    writeRemoteLoginAlert(false)
    expect(readRemoteLoginAlert()).toBe(false)
    writeRemoteLoginAlert(true)
    expect(readRemoteLoginAlert()).toBe(true)
  })
})

describe('密聊偏好', () => {
  beforeEach(() => localStorage.clear())

  it('接收模式默认 none，只接受三个合法值', () => {
    expect(readSecretReceiveMode()).toBe('none')

    writeSecretReceiveMode('friends')
    expect(readSecretReceiveMode()).toBe('friends')
    expect(localStorage.getItem(SECRET_RECEIVE_MODE_KEY)).toBe('friends')

    localStorage.setItem(SECRET_RECEIVE_MODE_KEY, 'everyone')
    expect(readSecretReceiveMode()).toBe('none')
  })

  it('弹窗模式默认 popup，只有 silent 才算静默', () => {
    expect(readSecretPopupMode()).toBe('popup')

    writeSecretPopupMode('silent')
    expect(readSecretPopupMode()).toBe('silent')

    localStorage.setItem('eim.secret-chat.popup-mode', 'whatever')
    expect(readSecretPopupMode()).toBe('popup')
  })
})
