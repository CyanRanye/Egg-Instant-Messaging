'use strict'

const os = require('os')
const path = require('path')
const { app, ipcMain, BrowserWindow, shell, dialog } = require('electron')
const state = require('./state')
const { showCustomDialog } = require('./dialog')
const { writeStorage } = require('./storage')
const { createDesktopLoginWindow } = require('./windows')
const { cleanupAndExit } = require('./lifecycle')

// 系统 / 窗口 / 设置类 IPC
function registerSystemIPCHandlers() {
    // preload心跳检测
    ipcMain.on('PRELOAD_HEARTBEAT', () => {
        state.PRELOAD_DEATH_COUNTER = 0
    })

    // 应用卸载
    ipcMain.handle('uninstall-app', async () => {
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
    ipcMain.on('window-control', (event, action) => {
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

    // 打开外部链接
    ipcMain.on('open-external', (event, url) => {
        shell.openExternal(url)
    })

    // 窗口状态查询 - 用于消息弹窗联动
    ipcMain.handle('get-window-state', (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { minimized: false, visible: false }
        return {
            minimized: window.isMinimized(),
            visible: window.isVisible()
        }
    })

    // 任务栏图标闪烁控制 - 用于消息通知
    ipcMain.handle('flash-frame', (event, flash) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return
        // 窗口隐藏到托盘时无任务栏按钮，无法闪烁
        if (flash && !window.isVisible()) return
        window.flashFrame(flash)
    })

    // 托盘气泡通知 - 窗口隐藏到托盘时使用
    ipcMain.handle('show-tray-notification', (event, { title, body }) => {
        if (!state.tray) return
        if (!state.settingsStore.get('trayNotification')) return

        const showPreview = state.settingsStore.get('messagePreview')
        state.tray.displayBalloon({
            title: title || '新消息',
            content: showPreview ? (body || '您有一条新消息') : '您有一条新消息'
        })
    })

    // 获取所有设置
    ipcMain.handle('get-settings', () => {
        return state.settingsStore.store
    })

    // 更新设置
    ipcMain.handle('set-settings', (event, partial) => {
        const needsRestartKeys = ['hardwareAcceleration', 'maxMemory']
        let restartNeeded = false

        for (const [key, value] of Object.entries(partial)) {
            const oldValue = state.settingsStore.get(key)
            state.settingsStore.set(key, value)

            if (needsRestartKeys.includes(key) && oldValue !== value) {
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

        // 密聊防截屏：实时应用到所有窗口（Windows/macOS 生效）
        if (partial.secretChatAntiCapture !== undefined) {
            for (const w of BrowserWindow.getAllWindows()) {
                try { w.setContentProtection(!!partial.secretChatAntiCapture) } catch (e) { /* 平台不支持则忽略 */ }
            }
        }

        return { success: true, restartNeeded }
    })

    // 清除本地数据
    ipcMain.handle('clear-local-data', (event) => {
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
            storages: ['localstorage', 'cookies', 'indexdb', 'shadercache', 'websql']
        })

        return { success: true }
    })

    // 获取系统资源信息（CPU、内存等）
    ipcMain.handle('get-system-info', async () => {
        const getCpuSample = () => {
            const cpus = os.cpus()
            let idle = 0, total = 0
            for (const cpu of cpus) {
                for (const type in cpu.times) {
                    total += cpu.times[type]
                }
                idle += cpu.times.idle
            }
            return { idle, total }
        }

        const sample1 = getCpuSample()
        await new Promise(resolve => setTimeout(resolve, 100))
        const sample2 = getCpuSample()

        const idleDiff = sample2.idle - sample1.idle
        const totalDiff = sample2.total - sample1.total
        const cpuPercent = totalDiff > 0 ? Math.round((1 - idleDiff / totalDiff) * 100) : 0

        const totalMem = os.totalmem()
        const freeMem = os.freemem()
        const memUsage = process.memoryUsage()

        return {
            cpu: cpuPercent,
            memory: {
                total: totalMem,
                used: totalMem - freeMem,
                usagePercent: Math.round(((totalMem - freeMem) / totalMem) * 100)
            },
            process: {
                rss: memUsage.rss,
                heapUsed: memUsage.heapUsed,
                heapTotal: memUsage.heapTotal
            }
        }
    })

    // 清理桌面端非核心缓存（不影响登录状态、设置、权限等）
    ipcMain.handle('clean-memory', async (event) => {
        try {
            const window = BrowserWindow.fromWebContents(event.sender)
            if (!window) return { success: false, message: '无法获取窗口实例' }

            const ses = window.webContents.session

            // 清理 HTTP 缓存（图片、文件请求等浏览器缓存）
            await ses.clearCache()

            // 清理 Cache Storage 和 Shader Cache（不影响 localStorage/cookies/indexedDB）
            await ses.clearStorageData({
                storages: ['cachestorage', 'shadercache']
            })

            // 清理 Code Cache（V8 代码缓存）
            window.webContents.clearHistory()

            // 注销 Service Workers
            try {
                const registrations = await ses.getAllServiceWorkerRegistrations()
                for (const reg of registrations) {
                    await ses.unregisterServiceWorker(reg.scope)
                }
            } catch (e) {
                // Service Worker 清理失败不影响整体结果
            }

            return { success: true, message: '缓存清理完成，已释放磁盘缓存和 Code Cache' }
        } catch (e) {
            console.error('清理缓存失败:', e)
            return { success: false, message: '缓存清理失败: ' + e.message }
        }
    })

    // 渲染进程调用自定义弹窗
    ipcMain.handle('show-custom-dialog', async (event, options) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        const response = await showCustomDialog(window, options);
        return { response };
    });
}

module.exports = { registerSystemIPCHandlers }
