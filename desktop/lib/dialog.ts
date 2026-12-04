'use strict'

import { BrowserWindow } from 'electron'
import { on, sendToWebContents } from '../types/ipc'
import { dialogHtml, dialogPreloadScript } from '../paths'
import type { DialogOptions, DialogPayload, DialogRequest, DialogType } from '../types/domain'

// 弹窗窗口单例：每次 new BrowserWindow 都会拉起一个新渲染进程（约 50MB、100ms+），
// 而权限提示、关闭确认这类弹窗会反复出现，复用同一个窗口即可。
// 多个请求排队串行展示，避免之前 ipcMain.once 抢事件导致的串台和监听器泄漏。
let dialogWindow: BrowserWindow | null = null
let dialogReady = false
let pendingPayload: DialogPayload | null = null
let activeRequest: DialogRequest | null = null
let idleTimer: ReturnType<typeof setTimeout> | null = null
const requestQueue: DialogRequest[] = []

function defaultResponse(request: DialogRequest): number {
    return request.buttons.length > 1 ? 1 : 0
}

function scheduleIdleDestroy(): void {
    if (idleTimer) clearTimeout(idleTimer)
    idleTimer = setTimeout(() => {
        idleTimer = null
        if (activeRequest || requestQueue.length) return
        if (dialogWindow && !dialogWindow.isDestroyed()) dialogWindow.destroy()
        dialogWindow = null
        dialogReady = false
    }, 60000)
    if (idleTimer.unref) idleTimer.unref()
}

function ensureDialogWindow(): BrowserWindow {
    if (dialogWindow && !dialogWindow.isDestroyed()) return dialogWindow

    dialogReady = false
    const win = new BrowserWindow({
        width: 420,
        height: 260,
        frame: false,
        resizable: false,
        minimizable: false,
        maximizable: false,
        show: false,
        transparent: false,
        backgroundColor: '#ffffff',
        skipTaskbar: true,
        webPreferences: {
            nodeIntegration: false,
            contextIsolation: true,
            devTools: false,
            preload: dialogPreloadScript()
        }
    })

    win.loadFile(dialogHtml())

    win.webContents.on('did-finish-load', () => {
        dialogReady = true
        if (pendingPayload) {
            const payload = pendingPayload
            pendingPayload = null
            showPayload(payload)
        }
    })

    // Alt+F4 关闭：按「取消」返回结果，窗口留作下次复用
    win.on('close', (event) => {
        if (!activeRequest) return
        event.preventDefault()
        finishActive(defaultResponse(activeRequest))
    })

    win.on('closed', () => {
        dialogWindow = null
        dialogReady = false
        pendingPayload = null
        if (activeRequest) {
            const request = activeRequest
            activeRequest = null
            request.resolve(defaultResponse(request))
            processQueue()
        }
    })

    dialogWindow = win
    return win
}

function showPayload(payload: DialogPayload): void {
    const win = dialogWindow
    if (!win || win.isDestroyed()) return

    win.setSize(payload.width, payload.height)
    const parent = payload.parent && !payload.parent.isDestroyed() ? payload.parent : null
    win.setParentWindow(parent)
    if (parent) {
        const bounds = parent.getBounds()
        win.setPosition(
            Math.round(bounds.x + (bounds.width - payload.width) / 2),
            Math.round(bounds.y + (bounds.height - payload.height) / 2)
        )
    } else {
        win.center()
    }

    sendToWebContents(win.webContents, 'custom-dialog-data', payload.data)
    // 单例窗口隐藏后再次 show 时容易落到主窗口后面，显式提到最前
    win.setAlwaysOnTop(true)
    win.show()
    win.moveTop()
    win.focus()
}

function finishActive(responseIndex: number): void {
    const request = activeRequest
    if (!request) return
    activeRequest = null

    if (dialogWindow && !dialogWindow.isDestroyed()) {
        dialogWindow.setAlwaysOnTop(false)
        dialogWindow.hide()
        dialogWindow.setParentWindow(null)
    }

    request.resolve(responseIndex)
    scheduleIdleDestroy()
    processQueue()
}

function processQueue(): void {
    if (activeRequest || requestQueue.length === 0) return

    if (idleTimer) {
        clearTimeout(idleTimer)
        idleTimer = null
    }

    const request = requestQueue.shift()!
    activeRequest = request

    try {
        ensureDialogWindow()
    } catch (e) {
        // 窗口创建失败（如应用正在退出）：按取消返回，继续处理后面的请求
        activeRequest = null
        request.resolve(defaultResponse(request))
        processQueue()
        return
    }

    const payload: DialogPayload = {
        width: request.width,
        height: request.height,
        parent: request.parent,
        data: request.data
    }
    if (dialogReady) showPayload(payload)
    else pendingPayload = payload
}

// 响应监听只注册一次；sender 校验保证只接受弹窗自己的回包
on('custom-dialog-response', (event, responseIndex) => {
    if (!dialogWindow || dialogWindow.isDestroyed()) return
    if (event.sender !== dialogWindow.webContents) return
    if (!activeRequest) return
    finishActive(typeof responseIndex === 'number' ? responseIndex : defaultResponse(activeRequest))
})

// 自定义弹窗系统
export function showCustomDialog(
    parentWindow: BrowserWindow | null | undefined,
    options: DialogOptions = {}
): Promise<number> {
    const {
        type = 'info',
        title = '',
        message = '',
        detail = '',
        buttons = ['确定']
    } = options

    // 计算弹窗尺寸
    const lineCount = (detail.match(/\n/g) || []).length + 1;
    const detailHeight = Math.min(Math.max(lineCount * 22, 0), 300);
    const dialogWidth = 420;
    const dialogHeight = 130 + detailHeight;

    return new Promise<number>((resolve) => {
        requestQueue.push({
            resolve,
            buttons,
            width: dialogWidth,
            height: dialogHeight,
            parent: parentWindow || null,
            data: { type: type as DialogType, title, message, detail, buttons }
        })
        processQueue()
    })
}
