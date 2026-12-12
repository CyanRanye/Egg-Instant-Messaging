/**
 * PC 端会话权限 / 屏幕采集源 的单元测试
 *
 * 权限判定错放的后果是「任意页面（含被注入的 iframe）都能拿到摄像头、麦克风、屏幕」，
 * 而采集源选择错误会让用户共享到错误的窗口。这里用假 Session 逐条验证策略。
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import {
    setupSessionPermissions,
    registerPermissionIPCHandlers,
} from '../lib/permissions.js'
import { writeStorage } from '../lib/storage.js'
import { storagePath } from '../lib/config.js'
import { state } from '../lib/state.js'

const probes = (globalThis as unknown as { __EIM_ELECTRON__: any }).__EIM_ELECTRON__
const TRUSTED = 'https://127.0.0.1:5173'

interface FakeSession {
    handlers: Record<string, (...args: any[]) => unknown>
}

function fakeSession(): FakeSession {
    const handlers: Record<string, (...args: any[]) => unknown> = {}
    const ses = {
        setPermissionRequestHandler: (fn: any) => { handlers.request = fn },
        setPermissionCheckHandler: (fn: any) => { handlers.check = fn },
        setDisplayMediaRequestHandler: (fn: any) => { handlers.display = fn },
    }
    setupSessionPermissions(ses as never, TRUSTED)
    return { handlers }
}

function allowDecision(handler: (...args: any[]) => unknown, contents: any, permission: string, details?: any): boolean {
    let decision: boolean | undefined
    handler(contents, permission, (value: boolean) => { decision = value }, details)
    assert.notEqual(decision, undefined, '权限处理器必须回调一个明确的布尔结果')
    return decision as boolean
}

function checkDisplayMedia(handler: (...args: any[]) => unknown, frame: any): Promise<any> {
    return new Promise((resolve) => {
        handler({ frame }, resolve)
    })
}

test.beforeEach(() => {
    probes.reset()
    fs.rmSync(storagePath, { force: true })
    state.pendingDisplaySources.clear()
    state.isPermissionDialogActive = false
})

test.after(() => {
    fs.rmSync(storagePath, { force: true })
    state.pendingDisplaySources.clear()
})

test('权限请求：白名单权限 + 可信来源才放行', () => {
    const { handlers } = fakeSession()
    const contents = { getURL: () => `${TRUSTED}/chat` }

    for (const permission of ['media', 'display-capture', 'geolocation', 'notifications', 'fullscreen']) {
        assert.equal(
            allowDecision(handlers.request, contents, permission, { requestingUrl: `${TRUSTED}/chat` }),
            true,
            `${permission} 属于白名单，应放行`,
        )
    }
})

test('权限请求：非白名单权限一律拒绝', () => {
    const { handlers } = fakeSession()
    const contents = { getURL: () => `${TRUSTED}/chat` }
    for (const permission of ['camera', 'microphone', 'serial', 'usb', 'hid', 'idle-detection']) {
        assert.equal(
            allowDecision(handlers.request, contents, permission, { requestingUrl: `${TRUSTED}/chat` }),
            false,
            `${permission} 不在白名单内`,
        )
    }
})

test('权限请求：非可信来源即使权限合法也拒绝（外链/被注入页面）', () => {
    const { handlers } = fakeSession()
    assert.equal(
        allowDecision(handlers.request, { getURL: () => 'https://evil.example.com/' }, 'media', {
            requestingUrl: 'https://evil.example.com/',
        }),
        false,
    )
    assert.equal(
        allowDecision(handlers.request, { getURL: () => 'https://evil.example.com/' }, 'media'),
        false,
        '没有 details 时回退到 contents.getURL()',
    )
    assert.equal(allowDecision(handlers.request, null, 'media'), false, '取不到地址时必须拒绝')
})

test('权限请求：details.requestingUrl 优先于 contents.getURL', () => {
    const { handlers } = fakeSession()
    const contents = { getURL: () => `${TRUSTED}/chat` }
    assert.equal(
        allowDecision(handlers.request, contents, 'media', { requestingUrl: 'https://evil.example.com/' }),
        false,
        '请求来源优先按 details 判定',
    )
})

test('权限查询：与请求处理器使用同一套规则', () => {
    const { handlers } = fakeSession()
    assert.equal(handlers.check({}, 'media', TRUSTED), true)
    assert.equal(handlers.check({}, 'display-capture', `${TRUSTED}/`), true)
    assert.equal(handlers.check({}, 'media', 'https://evil.example.com'), false)
    assert.equal(handlers.check({}, 'camera', TRUSTED), false)
    assert.equal(handlers.check({}, 'media', ''), false)
})

test('屏幕采集：优先使用渲染进程指定的 sourceId，并消费掉该记录', async () => {
    const { handlers } = fakeSession()
    probes.desktopSources = [
        { id: 'screen:0', name: '整个屏幕' },
        { id: 'window:42', name: '聊天窗口' },
    ]
    probes.fromFrame = { id: 7 }
    state.pendingDisplaySources.set(7, { sourceId: 'window:42', audio: false })

    const streams = await checkDisplayMedia(handlers.display, {})
    assert.equal(streams.video.id, 'window:42')
    assert.equal(state.pendingDisplaySources.has(7), false, '记录只消费一次')
    assert.deepEqual(probes.lastSourcesOptions, {
        types: ['screen', 'window'],
        thumbnailSize: { width: 0, height: 0 },
    }, '采集源列表不需要缩略图，避免每个窗口都截图')
})

test('屏幕采集：未指定采集源时回退到第一个源', async () => {
    const { handlers } = fakeSession()
    probes.desktopSources = [{ id: 'screen:0' }, { id: 'window:42' }]
    probes.fromFrame = { id: 9 }

    const streams = await checkDisplayMedia(handlers.display, {})
    assert.equal(streams.video.id, 'screen:0')
})

test('屏幕采集：指定的 sourceId 已不存在时回退到第一个源', async () => {
    const { handlers } = fakeSession()
    probes.desktopSources = [{ id: 'screen:0' }]
    probes.fromFrame = { id: 9 }
    state.pendingDisplaySources.set(9, { sourceId: 'window:404', audio: false })

    const streams = await checkDisplayMedia(handlers.display, {})
    assert.equal(streams.video.id, 'screen:0')
})

test('屏幕采集：系统声只在 Windows 且请求了音频时挂载 loopback', async () => {
    const { handlers } = fakeSession()
    probes.desktopSources = [{ id: 'screen:0' }]
    probes.fromFrame = { id: 11 }

    state.pendingDisplaySources.set(11, { sourceId: 'screen:0', audio: true })
    const withAudio = await checkDisplayMedia(handlers.display, {})
    if (process.platform === 'win32') {
        assert.equal(withAudio.audio, 'loopback')
    } else {
        assert.equal(withAudio.audio, undefined, '非 Windows 平台只能采集视频')
    }

    state.pendingDisplaySources.set(11, { sourceId: 'screen:0', audio: false })
    const withoutAudio = await checkDisplayMedia(handlers.display, {})
    assert.equal(withoutAudio.audio, undefined)
})

test('屏幕采集：没有可用采集源 / 采集失败时回调空对象而不是抛异常', async () => {
    const { handlers } = fakeSession()
    probes.desktopSources = []
    probes.fromFrame = null
    assert.deepEqual(await checkDisplayMedia(handlers.display, {}), {})

    probes.electron.desktopCapturer.getSources = () => {
        throw new Error('权限被系统拒绝')
    }
    try {
        assert.deepEqual(await checkDisplayMedia(handlers.display, {}), {})
    } finally {
        probes.electron.desktopCapturer.getSources = (options: any) => {
            probes.lastSourcesOptions = options
            return Promise.resolve(probes.desktopSources)
        }
    }
})

test('IPC get-permission-status / check-permission: 按存储里的授权状态返回', async () => {
    registerPermissionIPCHandlers()

    writeStorage({})
    assert.deepEqual(await probes.invoke('get-permission-status', {}), {
        permissionsGranted: false,
        screenCaptureGranted: false,
        audioCaptureGranted: false,
    })
    assert.equal(await probes.invoke('check-permission', {}, 'screen'), false)
    assert.equal(await probes.invoke('check-permission', {}, 'unknown-type'), false)

    writeStorage({ permissionsGranted: true, screenCaptureGranted: true })
    assert.deepEqual(await probes.invoke('get-permission-status', {}), {
        permissionsGranted: true,
        screenCaptureGranted: true,
        audioCaptureGranted: false,
    })
    assert.equal(await probes.invoke('check-permission', {}, 'screen'), true)
    assert.equal(await probes.invoke('check-permission', {}, 'screenCapture'), true)
    assert.equal(await probes.invoke('check-permission', {}, 'audio'), false)
    assert.equal(await probes.invoke('check-permission', {}, 'all'), true)
    assert.equal(await probes.invoke('check-permission', {}, 'unknown-type'), true, '未知类型回退到总权限')

    assert.equal(await probes.invoke('check-audio-permission', {}), false, '未授权且没有窗口时不能静默放行')
})

test('IPC reset-permissions: 只清权限字段，不动登录记忆', async () => {
    registerPermissionIPCHandlers()
    writeStorage({
        rememberedUsername: 'alice',
        permissionsGranted: true,
        screenCaptureGranted: true,
        audioCaptureGranted: true,
    })

    assert.deepEqual(await probes.invoke('reset-permissions', {}), { success: true })
    assert.deepEqual(await probes.invoke('get-permission-status', {}), {
        permissionsGranted: false,
        screenCaptureGranted: false,
        audioCaptureGranted: false,
    })
    const raw = JSON.parse(fs.readFileSync(storagePath, 'utf-8'))
    assert.equal(raw.rememberedUsername, 'alice', '重置权限不能顺手清掉记住的用户名')
    assert.equal('permissionsGranted' in raw, false)
})

test('IPC 权限类接口：找不到宿主窗口时返回失败而不是抛异常', async () => {
    registerPermissionIPCHandlers()
    probes.fromWebContents = null
    assert.deepEqual(await probes.invoke('request-screen-permission', { sender: {} }), {
        success: false,
        message: '无法找到窗口',
    })
    assert.deepEqual(await probes.invoke('request-audio-permission', { sender: {} }), {
        success: false,
        message: '无法找到窗口',
    })
    assert.deepEqual(await probes.invoke('request-all-permissions', { sender: {} }), {
        success: false,
        message: '无法找到窗口',
    })
})
