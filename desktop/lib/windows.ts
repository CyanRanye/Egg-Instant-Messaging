'use strict'

import path from 'node:path'
import { app, BrowserWindow, Menu, Tray, session, screen, shell } from 'electron'
import type { MenuItemConstructorOptions } from 'electron'
import { state } from './state'
import { CLEAR_STORAGES, CONFIG } from './config'
import {
    initStorage, initSettingsStore, readStorage, readAccounts,
    newAccountId, dedupeAccounts, getDefaultAccountId, touchAccount
} from './storage'
import { showCustomDialog } from './dialog'
import { setupSessionPermissions, requestPermissions } from './permissions'
import { getLocalIP } from './network'
import { cleanupAndExit } from './lifecycle'
import { IS_DEV, hardenWebContents } from './security'
import { iconPath, preloadScript, splashHtml } from '../paths'
import { on } from '../types/ipc'
import type { WindowMeta } from '../types/domain'

/** 从 IPC 发送方反查所属窗口的窗口标记 */
export function windowMetaOfSender(sender: Electron.WebContents): WindowMeta | null {
    const window = BrowserWindow.fromWebContents(sender)
    return window && window.eimWindow ? window.eimWindow : null
}

// ------------------------------------------------------------
// preload 心跳看护（按 webContents 区分）
// 之前每个窗口都注册一次 ipcMain.once，任一窗口的心跳都会清掉别的窗口的计时器，
// 加载失败的窗口还会把监听器永久留下。
// ------------------------------------------------------------
const preloadTimers = new Map<number, ReturnType<typeof setTimeout>>()      // webContents.id -> timer
const preloadFailures = new Map<number, number>()    // webContents.id -> 失败次数

function clearPreloadTimer(id: number): void {
    const timer = preloadTimers.get(id)
    if (timer) clearTimeout(timer)
    preloadTimers.delete(id)
    preloadFailures.delete(id)
}

function watchPreloadHeartbeat(win: BrowserWindow): void {
    const id = win.webContents.id

    const arm = (): void => {
        const timer = setTimeout(() => {
            preloadTimers.delete(id)
            if (win.isDestroyed()) return

            const failures = (preloadFailures.get(id) || 0) + 1
            preloadFailures.set(id, failures)
            if (failures >= CONFIG.PRELOAD_MAX_ATTEMPTS) {
                preloadFailures.delete(id)
                cleanupAndExit(666)
                return
            }
            // 注入失败：重载一次，等下一轮心跳
            try { win.webContents.reload() } catch (e) { /* ignore */ }
            arm()
        }, 20000) // 20 秒内没有心跳，认为 preload 注入失败
        preloadTimers.set(id, timer)
    }
    arm()

    win.on('closed', () => clearPreloadTimer(id))
}

// 心跳只清自己窗口的计时器
on('PRELOAD_HEARTBEAT', (event) => {
    clearPreloadTimer(event.sender.id)
})

// 创建启动过渡窗口
function createSplashWindow(): BrowserWindow {
    const splashWindow = new BrowserWindow({
        width: 420,
        height: 380,
        frame: false,
        transparent: false,
        resizable: false,
        alwaysOnTop: true,
        skipTaskbar: true,
        center: true,
        show: false,
        webPreferences: {
            nodeIntegration: false,
            contextIsolation: true,
            devTools: false
        }
    })

    splashWindow.loadFile(splashHtml())
    splashWindow.once('ready-to-show', () => {
        splashWindow.show()
    })

    return splashWindow
}

// 销毁启动过渡窗口（多窗口恢复时可能不存在）
function closeSplashWindow(splash: BrowserWindow | null): void {
    if (splash && !splash.isDestroyed()) splash.destroy()
}

interface CreateWindowOptions {
    type?: 'login' | 'account'
    accountId?: string
    route?: string
    /** 先隐藏，等页面校验通过再显示（「用这个账号进控制台」用） */
    revealOnDemand?: boolean
}

// 创建应用窗口
// options: { type: 'login'|'account'|'selector', accountId, route }
//   - login    ：手动登录窗口，新分区，登录后可被保存为正式账号
//   - account  ：账号窗口，用该账号自己的分区（Cookie 隔离）
//   - selector ：账号选择页，独立分区，不持有任何账号凭据
export async function createWindow(options: CreateWindowOptions = {}): Promise<BrowserWindow | undefined> {
    const type: 'login' | 'account' = options.type === 'account' ? 'account' : 'login'
    const accountId = options.accountId || newAccountId()
    const route = options.route || (type === 'login' ? '/desktop-login' : '/auto-login')
    // 先隐藏、等页面校验通过再显示（用于「用这个账号进控制台」，非管理员不留空窗）
    const revealOnDemand = !!options.revealOnDemand

    // 初始化存储
    initStorage()

    // 初始化设置存储（异步）
    await initSettingsStore()

    // 权限请求放在启动画面之前，避免被 alwaysOnTop 的启动画面遮挡
    const storage = readStorage()
    if (!storage.permissionsGranted) {
        const granted = await requestPermissions(null)
        if (!granted) {
            cleanupAndExit(1)
            return
        }
    }

    // 获取本地 IP（内含网络检测逻辑），缓存复用
    if (!state.appLocalIP) state.appLocalIP = await getLocalIP()
    const localIP = state.appLocalIP

    // 启动过渡窗口只在首个窗口显示
    const splashWindow = state.windows.size === 0 ? createSplashWindow() : null

    // 主界面窗口不再记忆尺寸：统一按屏幕工作区铺满（最大化，仍保留标题栏与任务栏）
    const workArea = screen.getPrimaryDisplay().workAreaSize
    const windowBounds = {
        width: Math.min(1600, workArea.width),
        height: Math.min(900, workArea.height)
    }

    // 每个账号独立分区：窗口之间 Cookie / localStorage 完全隔离
    const partition = `persist:eim-${accountId}`
    const mainWindow = new BrowserWindow({
        ...windowBounds,
        show: false,
        webPreferences: {
            nodeIntegration: false,
            contextIsolation: true,
            webSecurity: true,
            sandbox: true,
            webviewTag: false,
            nodeIntegrationInSubFrames: false,
            allowRunningInsecureContent: false,
            spellcheck: false,
            enableWebSQL: false,
            experimentalFeatures: false,
            // 生产模式彻底禁用开发者工具；开发模式保留，由 F12 控制
            devTools: IS_DEV,
            partition: partition,
            preload: preloadScript()
        },
        autoHideMenuBar: true,
        icon: iconPath()
    })
    // 窗口标记挂到实例上，IPC 才能按窗口识别账号
    mainWindow.eimWindow = { type, accountId }
    hardenWebContents(mainWindow.webContents, `https://${localIP}:5173`)

    // 主界面一律最大化铺满工作区（不是 F11 那种全屏，标题栏/任务栏都还在）
    mainWindow.maximize()

    // 密聊防截屏不再对所有窗口常驻开启（会影响 GPU 合成），
    // 由密聊页面挂载/卸载时通过 set-content-protection 动态开关

    // preload 注入检测：按窗口独立计时
    watchPreloadHeartbeat(mainWindow)

    // 调用远程服务器
    state.windows.add(mainWindow)
    mainWindow.loadURL(`https://${localIP}:5173${route}`, {
        // strictSSL / allowRunningInsecureContent 不是 loadURL 的官方参数（原实现一直传、
        // Electron 会忽略），保留以便和原代码逐行对应；证书策略由下面的 setCertificateVerifyProc 负责
        strictSSL: false,// 允许加载不安全的证书
        allowRunningInsecureContent: true // 允许运行不安全的脚本
    } as unknown as Electron.LoadURLOptions)

    // 证书验证
    mainWindow.webContents.session.setCertificateVerifyProc((request, callback) => {
        callback(0)
    })

    // 权限与屏幕采集源（display-capture / getDisplayMedia）
    setupSessionPermissions(mainWindow.webContents.session, `https://${localIP}:5173`)

    // 远程服务器连接超时处理
    let serverConnected = false
    const connectTimer = setTimeout(() => {
        if (!serverConnected) {
            serverConnected = true
            closeSplashWindow(splashWindow)
            showCustomDialog(null, {
                type: 'error',
                title: '连接失败',
                message: '无法连接服务器',
                detail: '连接远程服务器超时，请检查网络连接后重新启动应用。',
                buttons: ['确定']
            }).then(() => {
                cleanupAndExit(1)
            })
        }
    }, CONFIG.SERVER_CONNECT_TIMEOUT)

    // 页面加载失败处理
    mainWindow.webContents.on('did-fail-load', (_event, _errorCode, _errorDescription, _validatedURL, isMainFrame) => {
        if (isMainFrame && !serverConnected) {
            serverConnected = true
            clearTimeout(connectTimer)
            closeSplashWindow(splashWindow)
            showCustomDialog(null, {
                type: 'error',
                title: '连接失败',
                message: '无法连接服务器',
                detail: '无法连接到远程服务器，请检查网络连接后重新启动应用。',
                buttons: ['确定']
            }).then(() => {
                cleanupAndExit(1)
            })
        }
    })

    // 页面加载成功后关闭过渡窗口并显示主窗口
    mainWindow.once('ready-to-show', () => {
        if (serverConnected) return
        serverConnected = true
        clearTimeout(connectTimer)
        closeSplashWindow(splashWindow)
        // 显示前再确认一次最大化，避免个别平台在隐藏状态下忽略 maximize()
        if (!mainWindow.isMaximized()) mainWindow.maximize()
        // 需要先验权限的窗口（如「用这个账号进控制台」）保持隐藏，验完再由页面调 reveal-window
        if (!revealOnDemand) {
            mainWindow.show()
            mainWindow.focus()
        }
    })

    // 应用置顶设置
    if (state.settingsStore!.get('alwaysOnTop')) {
        mainWindow.setAlwaysOnTop(true)
    }

    // 窗口获得焦点时自动停止闪烁并通知渲染进程
    mainWindow.on('focus', () => {
        mainWindow.flashFrame(false)
        try {
            mainWindow.webContents.send('window-focused')
        } catch (e) {
            // 窗口可能已销毁
        }
    })

    // 创建系统托盘
    if (!state.tray) createTray()

    // 窗口关闭处理
    mainWindow.on('close', async (event) => {
        if (!state.isQuitting) {
            event.preventDefault()

            const closeBehavior = state.settingsStore!.get('closeBehavior')

            if (closeBehavior === 'minimize') {
                mainWindow.hide()
                return
            }

            if (closeBehavior === 'quit') {
                cleanupAndExit()
                return
            }

            // closeBehavior === 'ask'，显示确认弹框
            const isLastWindow = state.windows.size === 1
            const response = await showCustomDialog(mainWindow, {
                type: 'question',
                title: '关闭确认',
                message: '您想要如何操作？',
                detail: isLastWindow ? '这是最后一个窗口，关闭将退出应用。' : '选择"最小化到托盘"将隐藏窗口。',
                buttons: ['最小化到托盘', isLastWindow ? '退出应用' : '关闭窗口', '取消']
            })

            if (response === 0) {
                mainWindow.hide()
            } else if (response === 1) {
                if (isLastWindow) {
                    cleanupAndExit()
                } else {
                    state.windows.delete(mainWindow)
                    mainWindow.destroy()
                }
            }
        }
    })

    mainWindow.on('closed', () => state.windows.delete(mainWindow))
    return mainWindow
}

// 桌面登录窗口全局唯一：已存在则直接复用并聚焦
export function findDesktopLoginWindow(): BrowserWindow | null {
    for (const win of Array.from(state.windows)) {
        const meta = win.eimWindow
        if (meta && meta.kind === 'desktop-login' && !win.isDestroyed()) return win
    }
    return null
}

// 找真正的聊天主窗口：账号窗口、不是控制台、不是登录页
// 多开（切换/添加账号）之后 windows 里会有好几种窗口，托盘「打开主窗口」不能随便取第一个
export function findPrimaryWindow(): BrowserWindow | null {
    const alive = Array.from(state.windows).filter(w => w && !w.isDestroyed())
    return alive.find(w => w.eimWindow && w.eimWindow.type === 'account' && w.eimWindow.kind !== 'console')
        || alive.find(w => w.eimWindow && w.eimWindow.kind !== 'desktop-login')
        || alive[0]
        || null
}

// 关闭桌面登录窗口（选中账号 / 进入主界面时调用，保证「选完即关」）
export function closeDesktopLoginWindows(): void {
    for (const win of Array.from(state.windows)) {
        const meta = win.eimWindow
        if (meta && meta.kind === 'desktop-login' && !win.isDestroyed()) {
            state.windows.delete(win)
            win.destroy()
        }
    }
}

// 「进入控制台」校验失败：收掉隐藏窗口，把账号选择页交还给用户并告诉他原因
export function denyConsole(win: BrowserWindow | null | undefined, reason: string): void {
    const accountId = win && !win.isDestroyed() && win.eimWindow ? win.eimWindow.accountId : ''
    try {
        if (win && !win.isDestroyed() && win.eimWindow && win.eimWindow.consoleGuard) {
            clearTimeout(win.eimWindow.consoleGuard)
            win.eimWindow.consoleGuard = null
        }
    } catch (e) { /* ignore */ }

    if (win && !win.isDestroyed()) {
        state.windows.delete(win)
        win.destroy()
    }

    state.lastConsoleDenial = { accountId, reason: reason || 'not-admin' }

    const selector = findDesktopLoginWindow()
    if (selector && !selector.isDestroyed()) {
        if (selector.isMinimized()) selector.restore()
        selector.show()
        selector.focus()
        selector.webContents.send('console-denied', state.lastConsoleDenial)
        state.lastConsoleDenial = null
    }
    // 没有登录窗时补一个：新页启动后会用 take-console-denial 自己把原因取走
    else {
        createDesktopLoginWindow()
    }
}

interface DesktopLoginWindowOptions {
    /** 启动时自动登录的目标账号，页面据此做 3 秒倒计时 */
    autoLoginId?: string
}

// 创建桌面登录窗口：账号列表 + 四种登录模式，Electron 端唯一的登录入口
// options.autoLoginId：启动时自动登录的目标账号，页面据此做 3 秒倒计时
export async function createDesktopLoginWindow(options: DesktopLoginWindowOptions = {}): Promise<BrowserWindow> {
    // 全局唯一：避免重复点击托盘或「返回列表」时多开一个
    const existing = findDesktopLoginWindow()
    if (existing) {
        if (existing.isMinimized()) existing.restore()
        existing.show()
        existing.focus()
        return existing
    }

    initStorage()
    await initSettingsStore()

    if (!state.appLocalIP) state.appLocalIP = await getLocalIP()
    const localIP = state.appLocalIP

    // 每次都用全新的待定分区：登录成功后这个 id 直接成为账号 id，
    // Cookie 原地保留，既不与其他账号串数据，也不需要跨分区搬移凭据
    const pendingAccountId = newAccountId()

    // 登录窗高度给足注册表单（字段最多的一屏），同时不超过当前屏幕工作区
    const workArea = screen.getPrimaryDisplay().workAreaSize
    const loginHeight = Math.max(640, Math.min(820, workArea.height - 60))

    const splashWindow = state.windows.size === 0 ? createSplashWindow() : null
    const selectorWindow = new BrowserWindow({
        width: 460,
        height: loginHeight,
        minWidth: 420,
        minHeight: 600,
        show: false,
        center: true,
        resizable: true,
        webPreferences: {
            nodeIntegration: false,
            contextIsolation: true,
            webSecurity: true,
            sandbox: true,
            webviewTag: false,
            nodeIntegrationInSubFrames: false,
            allowRunningInsecureContent: false,
            spellcheck: false,
            enableWebSQL: false,
            experimentalFeatures: false,
            // 与主窗口一致：生产禁用开发者工具，开发模式仅 F12 可开
            devTools: IS_DEV,
            partition: `persist:eim-${pendingAccountId}`,
            preload: preloadScript()
        },
        autoHideMenuBar: true,
        icon: iconPath()
    })
    hardenWebContents(selectorWindow.webContents, `https://${localIP}:5173`)
    watchPreloadHeartbeat(selectorWindow)
    // type 必须是 login，save-account 才能把本窗口提升为正式账号；kind 仅用于窗口识别
    selectorWindow.eimWindow = {
        type: 'login',
        accountId: pendingAccountId,
        kind: 'desktop-login',
        autoLoginId: options.autoLoginId || ''
    }

    selectorWindow.loadURL(`https://${localIP}:5173/desktop-login`, {
        strictSSL: false,
        allowRunningInsecureContent: true
    } as unknown as Electron.LoadURLOptions)
    selectorWindow.webContents.session.setCertificateVerifyProc((request, callback) => callback(0))

    // 登录成功后页面会原地跳到主界面（路由离开 /desktop-login），这时把窗口拉大铺满工作区。
    // 用最大化而非 F11 全屏：标题栏、任务栏、窗口控制按钮都保持可用。
    //
    // 只展开一次：Vue Router 用 history 模式，之后每次前端路由切换都会触发
    // did-navigate-in-page；如果监听器一直挂着，用户最小化窗口后随便点个页面
    // 就会被重新 maximize()，表现为「最小化没反应、窗口被强制撑满」。
    // 这个窗口登录后就作为正式主窗口使用，尺寸/状态交给用户和常规窗口逻辑。
    let expandedAfterLogin = false
    const expandAfterLogin = (url: string): void => {
        if (expandedAfterLogin || !url) return
        try {
            const pathname = new URL(url).pathname
            if (pathname === '/desktop-login') return
        } catch (e) {
            // 非完整 URL 时退回到字符串判断
            if (url.includes('/desktop-login')) return
        }
        try {
            if (!selectorWindow.isDestroyed() && !selectorWindow.isMinimized() && !selectorWindow.isMaximized()) {
                selectorWindow.maximize()
            }
        } catch (e) { /* 窗口已销毁则忽略 */ }
        // 无论这次是否真的 maximize（可能已被别处展开），都结束监听
        expandedAfterLogin = true
        selectorWindow.webContents.off('did-navigate-in-page', onNavigateInPage)
        selectorWindow.webContents.off('did-navigate', onNavigate)
    }
    function onNavigateInPage(_e: Electron.Event, url: string): void { expandAfterLogin(url) }
    function onNavigate(_e: Electron.Event, url: string): void { expandAfterLogin(url) }
    selectorWindow.webContents.on('did-navigate-in-page', onNavigateInPage)
    selectorWindow.webContents.on('did-navigate', onNavigate)

    let serverConnected = false
    const connectTimer = setTimeout(() => {
        if (!serverConnected) {
            serverConnected = true
            closeSplashWindow(splashWindow)
            showCustomDialog(null, {
                type: 'error', title: '连接失败', message: '无法连接服务器',
                detail: '连接远程服务器超时，请检查网络连接后重新启动应用。', buttons: ['确定']
            }).then(() => cleanupAndExit(1))
        }
    }, CONFIG.SERVER_CONNECT_TIMEOUT)

    selectorWindow.webContents.on('did-fail-load', (_e, _code, _desc, _url, isMainFrame) => {
        if (isMainFrame && !serverConnected) {
            serverConnected = true
            clearTimeout(connectTimer)
            closeSplashWindow(splashWindow)
            showCustomDialog(null, {
                type: 'error', title: '连接失败', message: '无法连接服务器',
                detail: '无法连接到远程服务器，请检查网络连接后重新启动应用。', buttons: ['确定']
            }).then(() => cleanupAndExit(1))
        }
    })

    selectorWindow.once('ready-to-show', () => {
        if (serverConnected) return
        serverConnected = true
        clearTimeout(connectTimer)
        closeSplashWindow(splashWindow)
        selectorWindow.show()
        selectorWindow.focus()
    })

    selectorWindow.on('focus', () => {
        selectorWindow.flashFrame(false)
    })

    state.windows.add(selectorWindow)
    selectorWindow.on('closed', () => {
        state.windows.delete(selectorWindow)
        // 本窗口若始终没登录、或登录了但没保存账号，它的待定分区就是垃圾数据，
        // 顺手清掉，避免用户目录里堆积无主的用户数据目录
        const stillSaved = readAccounts().accounts.some(a => a && a.id === pendingAccountId)
        if (!stillSaved) {
            session.fromPartition(`persist:eim-${pendingAccountId}`).clearStorageData({
                storages: CLEAR_STORAGES
            }).catch(() => {})
        }
    })
    if (!state.tray) createTray()
    return selectorWindow
}

// 应用启动：设了「启动时自动登录」时，先亮出账号选择页做 3 秒倒计时，
// 让用户有机会取消这次自动登录；没设置就直接打开账号选择页
export async function bootstrapWindows(): Promise<void> {
    // 启动先把历史遗留的同名账号合并掉，避免列表里出现两条同账号
    dedupeAccounts()
    const defaultId = getDefaultAccountId()
    if (defaultId) {
        touchAccount(defaultId)
        await createDesktopLoginWindow({ autoLoginId: defaultId })
        return
    }
    await createDesktopLoginWindow()
}

// 创建系统托盘
export function createTray(): void {
    const tray = new Tray(iconPath())
    state.tray = tray
    const contextMenu = Menu.buildFromTemplate([
        { label: '打开主窗口', click: () => {
            const win = findPrimaryWindow()
            if (win) { if (win.isMinimized()) win.restore(); win.show(); win.focus() }
            else bootstrapWindows()
        } },
        { label: '切换 / 添加账号', click: () => { createDesktopLoginWindow() } },
        { type: 'separator' },
        {
            label: '卸载应用',
            click: async () => {
                const response = await showCustomDialog(Array.from(state.windows)[0], {
                    type: 'question',
                    title: '确认卸载',
                    message: '确定要卸载 EIM即时通讯平台 吗？',
                    detail: '这将从您的计算机中移除该应用程序及其所有组件。',
                    buttons: ['确定卸载', '取消']
                })
                if (response === 0) {
                    shell.openPath(path.join(path.dirname(app.getPath('exe')), 'Uninstall EIM即时通讯平台.exe'))
                    cleanupAndExit()
                }
            }
        },
        { type: 'separator' },
        { label: '退出', click: () => cleanupAndExit() }
    ] as MenuItemConstructorOptions[])

    tray.setToolTip('EIM即时通讯平台')
    tray.setContextMenu(contextMenu)
    tray.on('double-click', () => {
        const win = findPrimaryWindow()
        if (win) { if (win.isMinimized()) win.restore(); win.show(); win.focus() }
        else bootstrapWindows()
    })

    // 点击托盘气泡通知时恢复窗口
    tray.on('balloon-click', () => {
        const win = findPrimaryWindow()
        if (win) {
            if (!win.isVisible()) win.show()
            if (win.isMinimized()) win.restore()
            win.focus()
        }
    })
}
