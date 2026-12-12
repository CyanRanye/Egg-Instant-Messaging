/**
 * PC 端屏幕捕捉 IPC 的单元测试
 *
 * 覆盖两件事：
 *  - 渲染进程指定采集源（screen-capture-prepare）的记录方式与默认值
 *  - get-sources 的授权校验、默认参数与错误语义（未授权不能绕过弹窗直接取源）
 */
import test from 'node:test'
import assert from 'node:assert/strict'
import fs from 'node:fs'
import { registerMediaIPCHandlers } from '../lib/media.js'
import { writeStorage } from '../lib/storage.js'
import { storagePath, CONFIG } from '../lib/config.js'
import { state } from '../lib/state.js'

const probes = (globalThis as unknown as { __EIM_ELECTRON__: any }).__EIM_ELECTRON__

const sender = { id: 21 }

test.beforeEach(() => {
    probes.reset()
    fs.rmSync(storagePath, { force: true })
    state.pendingDisplaySources.clear()
    registerMediaIPCHandlers()
})

test.after(() => {
    fs.rmSync(storagePath, { force: true })
    state.pendingDisplaySources.clear()
})

test('screen-capture-prepare: 按 webContents.id 记录采集源，audio 只认 true', async () => {
    assert.deepEqual(
        await probes.invoke('screen-capture-prepare', { sender }, { sourceId: 'window:9', audio: true }),
        { success: true },
    )
    assert.deepEqual(state.pendingDisplaySources.get(sender.id), { sourceId: 'window:9', audio: true })

    await probes.invoke('screen-capture-prepare', { sender }, { sourceId: undefined, audio: 'yes' })
    assert.deepEqual(
        state.pendingDisplaySources.get(sender.id),
        { sourceId: null, audio: false },
        '缺失采集源时回退主屏，非布尔 true 的 audio 一律视为关闭',
    )
})

test('get-sources: 已授权时返回采集源，默认不带缩略图', async () => {
    writeStorage({ screenCaptureGranted: true })
    probes.desktopSources = [{ id: 'screen:0' }, { id: 'window:3' }]

    const sources = await probes.invoke('get-sources', { sender }, {})
    assert.deepEqual(sources, [{ id: 'screen:0' }, { id: 'window:3' }])
    assert.deepEqual(probes.lastSourcesOptions, {
        types: ['screen', 'window'],
        thumbnailSize: { width: 0, height: 0 },
    })
})

test('get-sources: 调用方指定 types / thumbnailSize 时原样透传', async () => {
    writeStorage({ screenCaptureGranted: true })
    probes.desktopSources = []

    await probes.invoke('get-sources', { sender }, {
        types: ['window'],
        thumbnailSize: { width: 320, height: 180 },
    })
    assert.deepEqual(probes.lastSourcesOptions, {
        types: ['window'],
        thumbnailSize: { width: 320, height: 180 },
    })
})

test('get-sources: 未授权且找不到宿主窗口时直接报错（不能静默取源）', async () => {
    writeStorage({})
    probes.fromWebContents = null

    await assert.rejects(
        () => probes.invoke('get-sources', { sender }, {}),
        /无法找到窗口/,
    )
    assert.equal(probes.lastSourcesOptions, undefined, '未授权时不应触达 desktopCapturer')
})

test('get-sources: 屏幕捕捉被配置关闭时拒绝调用', async () => {
    const original = CONFIG.SCREEN_CAPTURE.ENABLED
    CONFIG.SCREEN_CAPTURE.ENABLED = false
    try {
        await assert.rejects(() => probes.invoke('get-sources', { sender }, {}), /屏幕捕捉功能已禁用/)
    } finally {
        CONFIG.SCREEN_CAPTURE.ENABLED = original
    }
})

test('get-sources: desktopCapturer 失败时包装成可读错误', async () => {
    writeStorage({ screenCaptureGranted: true })
    probes.electron.desktopCapturer.getSources = () => Promise.reject(new Error('系统拒绝'))
    try {
        await assert.rejects(() => probes.invoke('get-sources', { sender }, {}), /无法获取屏幕源: 系统拒绝/)
    } finally {
        probes.electron.desktopCapturer.getSources = (options: any) => {
            probes.lastSourcesOptions = options
            return Promise.resolve(probes.desktopSources)
        }
    }
})
