import { describe, it, expect, beforeEach, vi, afterEach } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'

/**
 * 消息弹窗 store
 *
 * 它决定了「新消息是否弹窗 / 是否响提示音 / 勿扰是否生效」：
 * 判定错的表现是勿扰期间仍在弹窗响铃、或关掉声音后依然出声，
 * 用户只会觉得「设置没生效」，而控制台不会有任何异常。
 */

const mocks = vi.hoisted(() => ({
  updateDndSetting: vi.fn(() => Promise.resolve()),
  getUserProfileByUsername: vi.fn(),
  getAccessToken: vi.fn(() => null),
  ensureAccessToken: vi.fn(() => Promise.resolve(null)),
  getCachedPublicIp: vi.fn(() => ''),
}))

vi.mock('@/api/stores/messagePopup.js', () => ({
  updateDndSetting: mocks.updateDndSetting,
  getUserProfileByUsername: mocks.getUserProfileByUsername,
}))

vi.mock('@/js/common/token-manager.js', () => ({
  getAccessToken: mocks.getAccessToken,
  ensureAccessToken: mocks.ensureAccessToken,
}))

vi.mock('@/js/common/ip-client.js', () => ({
  getCachedPublicIp: mocks.getCachedPublicIp,
}))

const { useMessagePopupStore } = await import('@/stores/messagePopup.js')

function createStore() {
  setActivePinia(createPinia())
  return useMessagePopupStore()
}

const sampleMessage = {
  sender: '爱丽丝',
  senderUsername: 'alice',
  avatar: 'uploads/a.png',
  content: '在吗',
  timestamp: '2026-12-12T10:00:00',
}

beforeEach(() => {
  vi.useFakeTimers()
  localStorage.clear()
  window.__resetAudioLog()
  mocks.updateDndSetting.mockClear()
})

afterEach(() => {
  vi.useRealTimers()
})

describe('初始状态', () => {
  it('默认开声音、清脆铃声、非勿扰、无弹窗', () => {
    const store = createStore()
    expect(store.soundEnabled).toBe(true)
    expect(store.soundSetting).toBe('chime')
    expect(store.dndEnabled).toBe(false)
    expect(store.popupData.visible).toBe(false)
    expect(store.soundOptions.map((item) => item.value)).toEqual(['chime', 'ding', 'soft', 'off'])
  })
})

describe('本地设置读取', () => {
  it('读取提示音档位与勿扰开关', () => {
    localStorage.setItem('eim_sound_setting', 'ding')
    localStorage.setItem('eim_dnd_enabled', '1')

    const store = createStore()
    store.loadSoundSettings()

    expect(store.soundSetting).toBe('ding')
    expect(store.dndEnabled).toBe(true)
  })

  it('eim_sound_enabled=0 时关声音并把档位置为 off', () => {
    localStorage.setItem('eim_sound_enabled', '0')
    localStorage.setItem('eim_sound_setting', 'chime')

    const store = createStore()
    store.loadSoundSettings()

    expect(store.soundEnabled).toBe(false)
    expect(store.soundSetting).toBe('off')
  })

  it('没有存储值时保持默认（不清空已有内存状态）', () => {
    const store = createStore()
    store.loadSoundSettings()
    expect(store.soundSetting).toBe('chime')
    expect(store.dndEnabled).toBe(false)
  })
})

describe('勿扰开关', () => {
  it('切换后写入本地并上报服务端', async () => {
    const store = createStore()

    await store.toggleDnd()
    expect(store.dndEnabled).toBe(true)
    expect(localStorage.getItem('eim_dnd_enabled')).toBe('1')
    expect(mocks.updateDndSetting).toHaveBeenCalledWith(true)

    await store.toggleDnd()
    expect(store.dndEnabled).toBe(false)
    expect(localStorage.getItem('eim_dnd_enabled')).toBe('0')
    expect(mocks.updateDndSetting).toHaveBeenLastCalledWith(false)
  })

  it('上报失败不影响本地状态（本地是事实源）', async () => {
    mocks.updateDndSetting.mockRejectedValueOnce(new Error('offline'))
    const store = createStore()

    await store.toggleDnd()
    expect(store.dndEnabled).toBe(true)
    expect(localStorage.getItem('eim_dnd_enabled')).toBe('1')
  })

  it('Electron 环境下同步写入桌面端设置', async () => {
    const setSettings = vi.fn()
    window.electronAPI = { setSettings }

    const store = createStore()
    await store.toggleDnd()

    expect(setSettings).toHaveBeenCalledWith({ dndEnabled: true })
  })
})

describe('弹窗展示', () => {
  it('勿扰开启且不在私聊页时直接忽略弹窗', async () => {
    const store = createStore()
    store.dndEnabled = true

    await store.showPopup(sampleMessage)

    expect(store.popupData.visible).toBe(false)
    expect(window.__audioLog.oscillators).toHaveLength(0)
  })

  it('私聊页内的勿扰仍然弹窗（用户就在这个会话里）', async () => {
    const store = createStore()
    store.dndEnabled = true
    store.inPrivateChat = true

    await store.showPopup(sampleMessage)

    expect(store.popupData.visible).toBe(true)
  })

  it('正常弹窗写入字段并响铃，2 秒后自动收起', async () => {
    const store = createStore()

    await store.showPopup(sampleMessage)

    expect(store.popupData).toMatchObject({
      visible: true,
      sender: '爱丽丝',
      senderUsername: 'alice',
      avatar: 'uploads/a.png',
      content: '在吗',
      timestamp: '2026-12-12T10:00:00',
    })
    expect(window.__audioLog.oscillators).toHaveLength(3)

    vi.advanceTimersByTime(1999)
    expect(store.popupData.visible).toBe(true)
    vi.advanceTimersByTime(1)
    expect(store.popupData.visible).toBe(false)
  })

  it('缺少时间戳时补当前时间，缺少头像时置空（模板据此渲染默认头像）', async () => {
    const store = createStore()
    await store.showPopup({ sender: 'bob', senderUsername: 'bob', content: 'hi' })

    expect(store.popupData.timestamp).toBeTruthy()
    expect(store.popupData.avatar).toBeNull()
  })

  it('连续来消息会重置自动收起计时器', async () => {
    const store = createStore()

    await store.showPopup(sampleMessage)
    vi.advanceTimersByTime(1500)
    await store.showPopup({ ...sampleMessage, content: '第二条' })

    vi.advanceTimersByTime(1500)
    expect(store.popupData.visible).toBe(true)
    expect(store.popupData.content).toBe('第二条')

    vi.advanceTimersByTime(500)
    expect(store.popupData.visible).toBe(false)
  })

  it('hidePopup 立即收起并清掉计时器', async () => {
    const store = createStore()
    await store.showPopup(sampleMessage)

    store.hidePopup()
    expect(store.popupData.visible).toBe(false)

    vi.advanceTimersByTime(5000)
    expect(store.popupData.visible).toBe(false)
  })

  it('Electron 最小化时闪任务栏，恢复后停止闪烁', async () => {
    const flashFrame = vi.fn()
    window.electronAPI = {
      getWindowState: vi.fn(() => Promise.resolve({ visible: true, minimized: true })),
      flashFrame,
      showTrayNotification: vi.fn(),
    }

    const store = createStore()
    await store.showPopup(sampleMessage)

    expect(flashFrame).toHaveBeenCalledWith(true)
    expect(store.electronFlashActive).toBe(true)

    store.stopElectronFlash()
    expect(flashFrame).toHaveBeenLastCalledWith(false)
    expect(store.electronFlashActive).toBe(false)
  })

  it('Electron 窗口隐藏时发托盘通知而不是闪任务栏', async () => {
    const flashFrame = vi.fn()
    const showTrayNotification = vi.fn()
    window.electronAPI = {
      getWindowState: vi.fn(() => Promise.resolve({ visible: false, minimized: false })),
      flashFrame,
      showTrayNotification,
    }

    const store = createStore()
    await store.showPopup(sampleMessage)

    expect(showTrayNotification).toHaveBeenCalledWith({ title: '爱丽丝', body: '在吗' })
    expect(flashFrame).not.toHaveBeenCalled()
  })
})

describe('提示音档位', () => {
  it('关闭声音后任何档位都不出声', () => {
    const store = createStore()
    store.soundEnabled = false
    store.soundSetting = 'chime'

    store.playMessageSound()
    expect(window.__audioLog.oscillators).toHaveLength(0)
  })

  it('off 档位不出声', () => {
    const store = createStore()
    store.soundSetting = 'off'

    store.playMessageSound()
    expect(window.__audioLog.oscillators).toHaveLength(0)
  })

  it('ding / soft 各一个音，未知档位退回清脆铃声（三连音）', () => {
    const store = createStore()

    store.soundSetting = 'ding'
    store.playMessageSound()
    expect(window.__audioLog.oscillators).toHaveLength(1)

    window.__resetAudioLog()
    store.soundSetting = 'soft'
    store.playMessageSound()
    expect(window.__audioLog.oscillators).toHaveLength(1)

    window.__resetAudioLog()
    store.soundSetting = 'unknown-tone'
    store.playMessageSound()
    expect(window.__audioLog.oscillators).toHaveLength(3)
  })

  it('updateSoundSettings 支持字段级更新', () => {
    const store = createStore()
    store.updateSoundSettings({ soundSetting: 'soft' })
    expect(store.soundSetting).toBe('soft')
    expect(store.soundEnabled).toBe(true)

    store.updateSoundSettings({ soundEnabled: false })
    expect(store.soundEnabled).toBe(false)
  })
})

describe('待跳转会话', () => {
  it('set / clear 成对使用，避免点开弹窗后停在空会话', () => {
    const store = createStore()
    expect(store.pendingChatUser).toBeNull()

    store.setPendingChatUser('alice')
    expect(store.pendingChatUser).toBe('alice')

    store.clearPendingChatUser()
    expect(store.pendingChatUser).toBeNull()
  })
})
