'use strict'

import os from 'node:os'
import path from 'node:path'
import v8 from 'node:v8'
import vm from 'node:vm'
import { app, BrowserWindow, shell } from 'electron'
import { state } from './state'
import { showCustomDialog } from './dialog'
import { writeStorage } from './storage'
import { createDesktopLoginWindow } from './windows'
import { cleanupAndExit } from './lifecycle'
import { openExternalUrl } from './security'
import { handle, on } from '../types/ipc'
import type { Settings } from '../types/domain'

// 上一次 CPU 采样，用于计算两次请求之间的使用率
let lastCpuSample: { idle: number; total: number } | null = null

function readCpuTimes(): { idle: number; total: number } {
    const cpus = os.cpus()
    let idle = 0
    let total = 0
    for (const cpu of cpus) {
        for (const value of Object.values(cpu.times)) total += value
        idle += cpu.times.idle
    }
    return { idle, total }
}

// app.commandLine 的 js-flags 不会作用于已经启动的主进程 V8，
// 只能在运行时打开 --expose_gc，再从一个新上下文里取 gc 函数
let mainGcFn: (() => void) | null = null

function getMainGc(): (() => void) | null {
    const globalGc = (global as { gc?: () => void }).gc
    if (typeof globalGc === 'function') return globalGc
    if (mainGcFn) return mainGcFn
    try {
        v8.setFlagsFromString('--expose_gc')
        const fn = vm.runInNewContext('gc')
        if (typeof fn === 'function') mainGcFn = fn as () => void
    } catch (e) {
        console.error('启用主进程 GC 失败:', e)
    }
    return mainGcFn
}

// 渲染进程：通过调试协议触发完整 GC，不依赖 --expose-gc
async function collectRendererGarbage(contents: Electron.WebContents): Promise<boolean> {
    const dbg = contents.debugger
    try {
        if (!dbg.isAttached()) dbg.attach('1.3')
        await dbg.sendCommand('HeapProfiler.collectGarbage')
        return true
    } catch (e) {
        return false
    } finally {
        try { if (dbg.isAttached()) dbg.detach() } catch (e) { /* ignore */ }
    }
}

// 系统 / 窗口 / 设置类 IPC
export function registerSystemIPCHandlers(): void {
    // 应用卸载
    handle('uninstall-app', async () => {
        const uninstallerPath = path.join(
            path.dirname(app.getPath('exe')),
            'Uninstall EIM即时通讯平台.exe'
        )
        const window = Array.from(state.windows)[0]
        const response = await showCustomDialog(window, {
            type: 'question',
            title: '确认卸载',
            message: '确定要卸载 EIM即时通讯平台 吗？',
            detail: '这将从您的计算机中移除该应用程序及其所有组件。',
            buttons: ['确定卸载', '取消']
        })
        if (response === 0) {
            shell.openPath(uninstallerPath)
            cleanupAndExit()
            return { success: true }
        }
        return { success: false, cancelled: true }
    })

    // 窗口控制
    on('window-control', (event, action) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return

        switch (action) {
            case 'minimize': window.minimize(); break
            case 'maximize': window.isMaximized() ? window.unmaximize() : window.maximize(); break
            case 'close': window.close(); break
            case 'hide': window.hide(); break
            case 'new-window': createDesktopLoginWindow(); break
        }
    })

    // 打开外部链接：统一交给系统默认浏览器，且只放行 http(s)/mailto
    on('open-external', (event, url) => {
        openExternalUrl(url)
    })

    // 窗口状态查询 - 用于消息弹窗联动
    handle('get-window-state', (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { minimized: false, visible: false }
        return {
            minimized: window.isMinimized(),
            visible: window.isVisible()
        }
    })

    // 密聊防截屏：只作用于发起调用的窗口，进入密聊开、离开密聊关
    handle('set-content-protection', (event, enabled) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false }
        try {
            window.setContentProtection(!!enabled)
            return { success: true }
        } catch (e) {
            // Windows/macOS 之外或系统不支持时忽略
            return { success: false, message: (e as Error).message }
        }
    })

    // 任务栏图标闪烁控制 - 用于消息通知
    handle('flash-frame', (event, flash) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return
        // 窗口隐藏到托盘时无任务栏按钮，无法闪烁
        if (flash && !window.isVisible()) return
        window.flashFrame(flash)
    })

    // 托盘气泡通知 - 窗口隐藏到托盘时使用
    handle('show-tray-notification', (event, { title, body }) => {
        if (!state.tray) return
        if (!state.settingsStore!.get('trayNotification')) return

        const showPreview = state.settingsStore!.get('messagePreview')
        state.tray.displayBalloon({
            title: title || '新消息',
            content: showPreview ? (body || '您有一条新消息') : '您有一条新消息'
        })
    })

    // 获取所有设置
    handle('get-settings', () => {
        return state.settingsStore!.store
    })

    // 当前桌面端版本（package.json version）
    handle('get-app-version', () => app.getVersion())

    // 更新设置
    handle('set-settings', (event, partial) => {
        const needsRestartKeys: Array<keyof Settings> = ['hardwareAcceleration', 'maxMemory']
        let restartNeeded = false
        const store = state.settingsStore!

        for (const key of Object.keys(partial) as Array<keyof Settings>) {
            const oldValue = store.get(key)
            store.set(key, partial[key] as never)

            if (needsRestartKeys.includes(key) && oldValue !== partial[key]) {
                restartNeeded = true
            }
        }

        // 实时应用不需要重启的设置
        const window = BrowserWindow.fromWebContents(event.sender)
        if (window) {
            if (partial.alwaysOnTop !== undefined) {
                window.setAlwaysOnTop(partial.alwaysOnTop)
            }

        }

        // 密聊防截屏由密聊页面挂载时自行开关，这里只保存偏好，不再影响所有窗口
        return { success: true, restartNeeded }
    })

    // 清除本地数据
    handle('clear-local-data', (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false }

        // 清除自定义存储（权限状态等）
        writeStorage({})

        // 清除本窗口分区中的登录态（账号表条目仍保留，下次仍可自动登录）

        // 清除已配置的下载路径
        if (state.settingsStore) {
            state.settingsStore.set('downloadPath', '')
        }

        // 清除会话存储
        window.webContents.session.clearStorageData({
            storages: ['localstorage', 'cookies', 'indexdb', 'shadercache', 'websql'] as unknown as Electron.ClearStorageDataOptions['storages']
        })

        return { success: true }
    })

    // 获取系统资源信息（CPU、内存、各进程占用）
    handle('get-system-info', () => {
        // 用上一次采样做差分，避免每次请求都 sleep 100ms 阻塞回复
        const sample = readCpuTimes()
        let cpuPercent = 0
        if (lastCpuSample) {
            const idleDiff = sample.idle - lastCpuSample.idle
            const totalDiff = sample.total - lastCpuSample.total
            cpuPercent = totalDiff > 0 ? Math.round((1 - idleDiff / totalDiff) * 100) : 0
        }
        lastCpuSample = sample

        // app.getAppMetrics 直接给出每个进程的工作集与 CPU，不需要额外采样
        const metrics = app.getAppMetrics()
        let totalBytes = 0
        const processes = metrics.map((m) => {
            const bytes = ((m.memory && m.memory.workingSetSize) || 0) * 1024
            totalBytes += bytes
            return {
                type: m.type,
                pid: m.pid,
                memory: bytes,
                cpu: Math.round((m.cpu && m.cpu.percentCPUUsage) || 0)
            }
        })

        const totalMem = os.totalmem()
        const freeMem = os.freemem()
        const memUsage = process.memoryUsage()

        return {
            cpu: Math.max(0, Math.min(100, cpuPercent)),
            memory: {
                total: totalMem,
                used: totalMem - freeMem,
                usagePercent: Math.round(((totalMem - freeMem) / totalMem) * 100)
            },
            process: {
                // rss 是桌面端所有进程的工作集总和（主进程 + 渲染进程 + GPU 等）
                rss: totalBytes,
                // 堆数据只反映主进程
                heapUsed: memUsage.heapUsed,
                heapTotal: memUsage.heapTotal
            },
            processes
        }
    })

    // 当前窗口所在分区的磁盘缓存大小
    handle('get-cache-size', async (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false, message: '无法获取窗口实例' }
        try {
            const bytes = await window.webContents.session.getCacheSize()
            return { success: true, bytes }
        } catch (e) {
            return { success: false, message: (e as Error).message }
        }
    })

    // 清理磁盘缓存：只清缓存类数据，绝不动 cookies / localstorage / indexdb（会掉登录）
    handle('clean-cache', async (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false, message: '无法获取窗口实例' }

        const ses = window.webContents.session
        try {
            await ses.clearCache()
            if (typeof ses.clearCodeCaches === 'function') {
                await ses.clearCodeCaches({})
            }
            await ses.clearStorageData({ storages: ['cachestorage', 'shadercache'] })
            await ses.clearHostResolverCache()
            return { success: true, message: '磁盘缓存已清理' }
        } catch (e) {
            console.error('清理缓存失败:', e)
            return { success: false, message: '清理缓存失败: ' + (e as Error).message }
        }
    })

    /**
     * 清理内存：每种方式单独执行，由用户自己选择
     *   renderer-cache    清理渲染进程 Blink 内存缓存
     *   renderer-gc       触发渲染进程 V8 GC
     *   main-gc           触发主进程 V8 GC
     *   reload-background 重载隐藏的后台窗口（最有效，但会丢界面状态）
     *   crash-restart     强制结束渲染进程并重启应用
     */
    handle('clean-memory', async (event, target) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false, message: '无法获取窗口实例' }

        try {
            switch (target) {
                case 'renderer-cache': {
                    await window.webContents.executeJavaScript(
                        'window.electronAPI && window.electronAPI.clearBlinkCache && window.electronAPI.clearBlinkCache()'
                    )
                    return { success: true, message: '渲染进程缓存已清理' }
                }
                case 'renderer-gc': {
                    const ok = await collectRendererGarbage(window.webContents)
                    if (ok) return { success: true, message: '渲染进程内存已回收' }
                    // 调试器被占用（例如开发者工具已打开）时，退回页面内的 gc
                    const fallback = await window.webContents.executeJavaScript(
                        'typeof gc === "function" ? (gc(), true) : false'
                    ).catch(() => false)
                    return fallback
                        ? { success: true, message: '渲染进程内存已回收' }
                        : { success: false, message: '渲染进程 GC 执行失败' }
                }
                case 'main-gc': {
                    const gcFn = getMainGc()
                    if (!gcFn) {
                        return { success: false, message: '主进程 GC 不可用' }
                    }
                    gcFn()
                    return { success: true, message: '主进程内存已回收' }
                }
                case 'reload-background': {
                    let count = 0
                    for (const w of BrowserWindow.getAllWindows()) {
                        if (w === window || w.isDestroyed() || w.isVisible()) continue
                        w.webContents.reload()
                        count++
                    }
                    return count > 0
                        ? { success: true, count, message: `已重载 ${count} 个后台窗口` }
                        : { success: true, count: 0, message: '没有可重载的后台窗口' }
                }
                case 'crash-restart': {
                    // 先结束渲染进程强制释放它占用的内存，再重启整个应用
                    app.relaunch()
                    setTimeout(() => {
                        try { window.webContents.forcefullyCrashRenderer() } catch (e) { /* ignore */ }
                        cleanupAndExit(0)
                    }, 300)
                    return { success: true, message: '正在重启应用' }
                }
                default:
                    return { success: false, message: '未知的清理类型' }
            }
        } catch (e) {
            console.error('清理内存失败:', e)
            return { success: false, message: '清理内存失败: ' + (e as Error).message }
        }
    })

    // 渲染进程调用自定义弹窗
    handle('show-custom-dialog', async (event, options) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        const response = await showCustomDialog(window, options);
        return { response };
    });
}
