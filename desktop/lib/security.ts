'use strict'

import { app, Menu, shell } from 'electron'

/**
 * 运行模式（纯代码判断，不依赖 env 文件）
 *   electron .      → 未打包，开发模式
 *   安装包内运行     → 已打包，生产模式
 * 需要强制某一模式时直接改这个常量即可。
 */
export const IS_DEV = !app.isPackaged

// 允许交给系统默认程序打开的协议
const EXTERNAL_PROTOCOLS = ['http:', 'https:', 'mailto:']

/**
 * 生产模式去掉默认应用菜单
 * 默认菜单自带「切换开发者工具 / 重新加载」等加速键，且 Alt 会露出菜单栏
 */
export function applyAppSecurity(): void {
    if (!IS_DEV) {
        Menu.setApplicationMenu(null)
    }
}

/**
 * 用系统默认程序（浏览器 / 邮件客户端）打开外链
 * 只放行 http(s) 与 mailto，其余协议一律丢弃，避免被页面唤起任意本地程序
 */
export function openExternalUrl(url: string): boolean {
    if (typeof url !== 'string' || !url) return false
    let parsed: URL
    try {
        parsed = new URL(url)
    } catch (e) {
        return false
    }
    if (!EXTERNAL_PROTOCOLS.includes(parsed.protocol)) return false
    shell.openExternal(url).catch(() => {})
    return true
}

interface InputLike {
    key?: string
    control?: boolean
    meta?: boolean
    shift?: boolean
    alt?: boolean
}

function isDevToolsShortcut(input: InputLike): boolean {
    const key = String(input.key || '').toLowerCase()
    if (key === 'f12') return true
    // Windows/Linux: Ctrl+Shift+I/J/C；macOS: Cmd+Alt+I
    if ((input.control || input.meta) && input.shift && ['i', 'j', 'c'].includes(key)) return true
    if (input.meta && input.alt && key === 'i') return true
    return false
}

/**
 * 单个窗口的通用加固
 *  - 任何 window.open / target=_blank 都不允许创建新的 Electron 窗口；
 *    外链改为系统默认浏览器打开（图片 / 视频在应用内预览，不经过这里）
 *  - 页面主动跳转到外部地址时同样拦下并交给系统浏览器
 *  - 生产模式：拦截 F12 / Ctrl+Shift+I 等开发者工具快捷键
 *  - 开发模式：仅允许 F12 打开/关闭控制台查看日志
 *
 * @param contents 目标渲染进程
 * @param trustedOrigin 应用自身来源，例如 https://127.0.0.1:5173
 */
export function hardenWebContents(contents: Electron.WebContents, trustedOrigin: string): void {
    const isTrusted = (url: string | undefined): boolean => {
        if (!url) return false
        try {
            return new URL(url).origin === trustedOrigin
        } catch (e) {
            return false
        }
    }

    contents.setWindowOpenHandler(({ url }) => {
        // 应用内部地址不新开窗口也不外跳，直接忽略；外部地址交给系统浏览器
        if (!isTrusted(url)) openExternalUrl(url)
        return { action: 'deny' }
    })

    // 只拦主框架导航：iframe 内（如 8443 服务页）的正常跳转不受影响
    contents.on('will-navigate', (event, url) => {
        if (isTrusted(url)) return
        event.preventDefault()
        openExternalUrl(url)
    })

    contents.on('before-input-event', (event, input) => {
        if (input.type !== 'keyDown') return
        if (!isDevToolsShortcut(input)) return

        event.preventDefault()

        if (IS_DEV && String(input.key || '').toLowerCase() === 'f12') {
            if (contents.isDevToolsOpened()) contents.closeDevTools()
            else contents.openDevTools({ mode: 'detach' })
        }
    })
}
