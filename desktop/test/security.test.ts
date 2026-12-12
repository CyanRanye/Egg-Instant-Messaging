/**
 * PC 端窗口加固 / 外链放行 的单元测试
 *
 * 这里挡的是「页面用 window.open 拉起任意本地程序」「被恶意页面导航走」两类问题，
 * 出错时不会有任何日志，只表现为「点了没反应」或「悄悄打开了别的程序」。
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import { openExternalUrl, hardenWebContents, applyAppSecurity } from '../lib/security.js'

// setup.cjs 注入的可观测桩（见 test/setup.cjs）
const probes = (globalThis as unknown as { __EIM_ELECTRON__: any }).__EIM_ELECTRON__

interface FakeContents {
    handlers: Record<string, (...args: any[]) => void>
    opened: number
    closed: number
    setWindowOpenHandler(fn: (details: { url: string }) => { action: string }): void
    on(event: string, fn: (...args: any[]) => void): void
    isDevToolsOpened(): boolean
    closeDevTools(): void
    openDevTools(options: any): void
}

function fakeContents(): FakeContents {
    const contents: FakeContents = {
        handlers: {},
        opened: 0,
        closed: 0,
        setWindowOpenHandler(fn) {
            contents.handlers.windowOpen = fn as any
        },
        on(event, fn) {
            contents.handlers[event] = fn
        },
        isDevToolsOpened() {
            return false
        },
        closeDevTools() {
            contents.closed += 1
        },
        openDevTools() {
            contents.opened += 1
        },
    }
    return contents
}

function keyEvent(key: string, extra: Record<string, unknown> = {}) {
    const calls = { prevented: 0 }
    return {
        calls,
        event: { preventDefault: () => { calls.prevented += 1 } },
        input: { type: 'keyDown', key, ...extra },
    }
}

const TRUSTED = 'https://127.0.0.1:5173'

test.beforeEach(() => probes.reset())

test('openExternalUrl: 只放行 http / https / mailto', () => {
    assert.equal(openExternalUrl('https://example.com/a'), true)
    assert.equal(openExternalUrl('http://example.com'), true)
    assert.equal(openExternalUrl('mailto:a@b.com'), true)
    assert.deepEqual(probes.externalOpened, [
        'https://example.com/a',
        'http://example.com',
        'mailto:a@b.com',
    ])
})

test('openExternalUrl: 其它协议一律丢弃，不唤起系统程序', () => {
    probes.reset()
    for (const url of [
        'file:///C:/Windows/System32/calc.exe',
        'javascript:alert(1)',
        'data:text/html,<script>1</script>',
        'ms-settings:',
        'vscode://file/C:/secret',
        'steam://run/1',
    ]) {
        assert.equal(openExternalUrl(url), false, `${url} 不应被放行`)
    }
    assert.deepEqual(probes.externalOpened, [], '非法协议不能产生任何 openExternal 调用')
})

test('openExternalUrl: 空值 / 非字符串 / 非法 URL 都不放行', () => {
    assert.equal(openExternalUrl(''), false)
    assert.equal(openExternalUrl(undefined as unknown as string), false)
    assert.equal(openExternalUrl('not a url'), false)
    assert.deepEqual(probes.externalOpened, [])
})

test('hardenWebContents: window.open 一律拒绝创建新窗口', () => {
    const contents = fakeContents()
    hardenWebContents(contents as any, TRUSTED)

    const result = contents.handlers.windowOpen({ url: 'https://example.com/x' })
    assert.deepEqual(result, { action: 'deny' })
    assert.deepEqual(probes.externalOpened, ['https://example.com/x'], '外链交给系统浏览器')
})

test('hardenWebContents: 应用自身地址不新开窗口也不外跳', () => {
    const contents = fakeContents()
    hardenWebContents(contents as any, TRUSTED)

    const result = contents.handlers.windowOpen({ url: `${TRUSTED}/chat` })
    assert.deepEqual(result, { action: 'deny' })
    assert.deepEqual(probes.externalOpened, [])
})

test('hardenWebContents: 页面跳转到外部地址被拦下并交给系统浏览器', () => {
    const contents = fakeContents()
    hardenWebContents(contents as any, TRUSTED)

    const navEvent = { prevented: 0, preventDefault() { this.prevented += 1 } }
    contents.handlers['will-navigate'](navEvent, 'https://evil.example.com/')
    assert.equal(navEvent.prevented, 1)
    assert.deepEqual(probes.externalOpened, ['https://evil.example.com/'])
})

test('hardenWebContents: 应用自身页面跳转不受影响（iframe 内的 8443 服务页）', () => {
    const contents = fakeContents()
    hardenWebContents(contents as any, TRUSTED)

    const navEvent = { prevented: 0, preventDefault() { this.prevented += 1 } }
    contents.handlers['will-navigate'](navEvent, `${TRUSTED}/im/admin`)
    assert.equal(navEvent.prevented, 0, '同源跳转必须放行')
    assert.deepEqual(probes.externalOpened, [])
})

test('hardenWebContents: 开发模式下 F12 打开/关闭控制台', () => {
    const contents = fakeContents()
    hardenWebContents(contents as any, TRUSTED)

    const first = keyEvent('F12')
    contents.handlers['before-input-event'](first.event, first.input)
    assert.equal(first.calls.prevented, 1, 'F12 必须拦下，避免系统默认行为')
    assert.equal(contents.opened, 1)

    contents.isDevToolsOpened = () => true
    const second = keyEvent('f12')
    contents.handlers['before-input-event'](second.event, second.input)
    assert.equal(contents.closed, 1, '控制台已打开时 F12 关闭')
})

test('hardenWebContents: Ctrl+Shift+I/J/C 拦下但不打开控制台', () => {
    const contents = fakeContents()
    hardenWebContents(contents as any, TRUSTED)

    for (const key of ['i', 'J', 'c']) {
        const k = keyEvent(key, { control: true, shift: true })
        contents.handlers['before-input-event'](k.event, k.input)
        assert.equal(k.calls.prevented, 1, `Ctrl+Shift+${key} 必须拦下`)
    }
    assert.equal(contents.opened, 0, '只有 F12 负责打开控制台')
})

test('hardenWebContents: 普通按键与 keyUp 不做任何处理', () => {
    const contents = fakeContents()
    hardenWebContents(contents as any, TRUSTED)

    const plain = keyEvent('a')
    contents.handlers['before-input-event'](plain.event, plain.input)
    assert.equal(plain.calls.prevented, 0)

    const keyUp = keyEvent('F12', { type: 'keyUp' })
    contents.handlers['before-input-event'](keyUp.event, keyUp.input)
    assert.equal(keyUp.calls.prevented, 0, 'keyUp 不应重复触发')
    assert.equal(contents.opened, 0)
})

test('hardenWebContents: 生产模式 F12 只拦截，不打开控制台', () => {
    probes.electron.app.isPackaged = true
    try {
        // IS_DEV 是模块常量，必须重新加载模块才能走到生产分支
        const resolved = require.resolve('../lib/security.js')
        delete require.cache[resolved]
        const prod = require(resolved) as typeof import('../lib/security.js')
        assert.equal(prod.IS_DEV, false)

        const contents = fakeContents()
        prod.hardenWebContents(contents as any, TRUSTED)
        const k = keyEvent('F12')
        contents.handlers['before-input-event'](k.event, k.input)
        assert.equal(k.calls.prevented, 1)
        assert.equal(contents.opened, 0, '生产包不允许打开开发者工具')
    } finally {
        probes.electron.app.isPackaged = false
        const resolved = require.resolve('../lib/security.js')
        delete require.cache[resolved]
    }
})

test('applyAppSecurity: 生产模式移除默认菜单（自带刷新/开发者工具快捷键）', () => {
    applyAppSecurity()
    assert.equal(probes.appMenu, undefined, '开发模式保留默认菜单')

    probes.electron.app.isPackaged = true
    try {
        const resolved = require.resolve('../lib/security.js')
        delete require.cache[resolved]
        const prod = require(resolved) as typeof import('../lib/security.js')
        prod.applyAppSecurity()
        assert.equal(probes.appMenu, null, '生产模式必须把应用菜单置空')
    } finally {
        probes.electron.app.isPackaged = false
        const resolved = require.resolve('../lib/security.js')
        delete require.cache[resolved]
    }
})
