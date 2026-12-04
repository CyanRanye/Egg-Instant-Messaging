'use strict'

import { webContents, desktopCapturer, BrowserWindow } from 'electron'
import { state } from './state'
import { ALLOWED_PERMISSIONS } from './config'
import { showCustomDialog } from './dialog'
import { readStorage, writeStorage } from './storage'
import { handle } from '../types/ipc'

/**
 * 统一配置会话权限与屏幕采集源
 * @param ses 窗口所在会话
 * @param trustedOrigin 允许申请权限的页面来源
 */
export function setupSessionPermissions(ses: Electron.Session, trustedOrigin: string): void {
    const isTrustedOrigin = (url: string | undefined): boolean => {
        if (!url) return false
        try {
            return new URL(url).origin === trustedOrigin
        } catch (e) {
            return false
        }
    }

    // 权限请求：仅信任自身页面，且权限在白名单内
    ses.setPermissionRequestHandler((contents, permission, callback, details) => {
        const detailsUrl = (details as { requestingUrl?: string } | undefined)?.requestingUrl
        const url = detailsUrl || contents?.getURL() || ''
        callback(isTrustedOrigin(url) && ALLOWED_PERMISSIONS.includes(permission))
    })

    // 同步权限查询：让渲染进程的 navigator.permissions.query 拿到真实授权状态
    ses.setPermissionCheckHandler((contents, permission, requestingOrigin) => {
        return isTrustedOrigin(requestingOrigin) && ALLOWED_PERMISSIONS.includes(permission)
    })

    // getDisplayMedia 的采集源与系统声由主进程决定（Electron 推荐的屏幕采集路径）
    ses.setDisplayMediaRequestHandler(async (request, callback) => {
        const contents = webContents.fromFrame(request.frame!)
        const pending = contents ? state.pendingDisplaySources.get(contents.id) : null
        if (contents) state.pendingDisplaySources.delete(contents.id)

        try {
            const sources = await desktopCapturer.getSources({
                types: ['screen', 'window'],
                thumbnailSize: { width: 0, height: 0 }
            })
            if (!sources.length) {
                callback({})
                return
            }

            const source = (pending?.sourceId && sources.find(s => s.id === pending.sourceId)) || sources[0]
            const streams: Electron.Streams = { video: source }
            // 'loopback' 仅在 Windows 生效：由主进程回环捕获系统声
            if (pending?.audio && process.platform === 'win32') {
                streams.audio = 'loopback'
            }
            callback(streams)
        } catch (err) {
            console.error('选择屏幕采集源失败:', err)
            callback({})
        }
    })
}

// 权限请求
export async function requestPermissions(mainWindow: BrowserWindow | null): Promise<boolean> {
    const storage = readStorage();

    // 检查是否已经授权过
    if (storage.permissionsGranted) {
        return true;
    }

    state.isPermissionDialogActive = true
    try {
        const response = await showCustomDialog(mainWindow, {
            type: 'question',
            title: '权限请求',
            message: 'EIM即时通讯平台需要以下权限',
            detail: '• 屏幕共享权限\n• 系统音频和麦克风访问\n• 地理位置\n\n拒绝权限将导致应用无法正常运行。',
            buttons: ['授予所有权限', '拒绝并退出']
        })

        if (response !== 0) {
            await showCustomDialog(mainWindow, {
                type: 'info',
                title: '权限被拒绝',
                message: '应用需要这些权限才能正常运行',
                detail: '您可以在系统设置中重新启用权限后再次启动应用。',
                buttons: ['确定']
            })
            return false;
        }

        // 存储权限状态
        storage.permissionsGranted = true;
        writeStorage(storage);
        return true;
    } catch (err) {
        console.error('权限请求出错:', err);
        return false;
    } finally {
        state.isPermissionDialogActive = false
    }
}

// 音频权限请求函数
export async function requestAudioPermission(window: BrowserWindow | null): Promise<boolean> {
    try {
        const response = await showCustomDialog(window, {
            type: 'question',
            title: '音频捕获请求',
            message: '是否允许此应用捕获系统音频？',
            detail: '选择"允许"将让应用录制系统声音。',
            buttons: ['允许', '拒绝']
        });
        return response === 0;
    } catch (err) {
        return false;
    }
}

// 屏幕捕捉权限请求
export async function requestScreenPermission(window: BrowserWindow | null): Promise<boolean> {
    try {
        const response = await showCustomDialog(window, {
            type: 'question',
            title: '屏幕共享请求',
            message: '是否允许此应用捕捉您的屏幕？',
            detail: '选择"允许"将让应用访问您的屏幕内容。',
            buttons: ['允许', '拒绝']
        });
        return response === 0;
    } catch (err) {
        return false;
    }
}

// 权限相关 IPC
export function registerPermissionIPCHandlers(): void {
    // 添加音频权限检查
    handle('check-audio-permission', async (event) => {
        const storage = readStorage();
        if (!storage.audioCaptureGranted) {
            const window = BrowserWindow.fromWebContents(event.sender);
            if (!window) return false;

            const granted = await requestAudioPermission(window);
            if (granted) {
                storage.audioCaptureGranted = true;
                writeStorage(storage);
            }
            return granted;
        }
        return true;
    });

    // 获取权限状态
    handle('get-permission-status', () => {
        const storage = readStorage()
        return {
            permissionsGranted: storage.permissionsGranted || false,
            screenCaptureGranted: storage.screenCaptureGranted || false,
            audioCaptureGranted: storage.audioCaptureGranted || false
        }
    })

    // 单项权限查询：preload 的 checkPermissions() 会传 'screen' 等类型，返回布尔值
    // 数据源与 get-permission-status 一致，只是按类型收敛为单项结果
    handle('check-permission', (event, permission) => {
        const storage = readStorage()
        switch (permission) {
            case 'screen':
            case 'screenCapture':
                return !!storage.screenCaptureGranted
            case 'audio':
            case 'audioCapture':
                return !!storage.audioCaptureGranted
            case 'all':
            case 'permissions':
                return !!storage.permissionsGranted
            default:
                return !!storage.permissionsGranted
        }
    })

    // 重置权限
    handle('reset-permissions', () => {
        const storage = readStorage()
        delete storage.permissionsGranted
        delete storage.screenCaptureGranted
        delete storage.audioCaptureGranted
        writeStorage(storage)
        return { success: true }
    })

    // 请求屏幕捕捉权限
    handle('request-screen-permission', async (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false, message: '无法找到窗口' }

        const granted = await requestScreenPermission(window)
        if (granted) {
            const storage = readStorage()
            storage.screenCaptureGranted = true
            writeStorage(storage)
            return { success: true, message: '屏幕捕捉权限已授权' }
        }
        return { success: false, message: '用户拒绝了屏幕捕捉权限' }
    })

    // 请求音频捕捉权限
    handle('request-audio-permission', async (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false, message: '无法找到窗口' }

        const granted = await requestAudioPermission(window)
        if (granted) {
            const storage = readStorage()
            storage.audioCaptureGranted = true
            writeStorage(storage)
            return { success: true, message: '音频捕捉权限已授权' }
        }
        return { success: false, message: '用户拒绝了音频捕捉权限' }
    })

    // 请求总权限
    handle('request-all-permissions', async (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false, message: '无法找到窗口' }

        try {
            const response = await showCustomDialog(window, {
                type: 'question',
                title: '权限请求',
                message: 'EIM即时通讯平台需要以下权限',
                detail: '• 屏幕共享权限\n• 系统音频和麦克风访问\n• 地理位置\n\n这些权限用于屏幕共享、录屏和语音通话功能。',
                buttons: ['授予所有权限', '取消']
            })

            if (response !== 0) {
                return { success: false, message: '用户取消了权限请求' }
            }

            const storage = readStorage()
            storage.permissionsGranted = true
            storage.screenCaptureGranted = true
            storage.audioCaptureGranted = true
            writeStorage(storage)
            return { success: true, message: '所有权限已授权' }
        } catch (err) {
            console.error('权限请求出错:', err)
            return { success: false, message: '权限请求出错' }
        }
    })
}
