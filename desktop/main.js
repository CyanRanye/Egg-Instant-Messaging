const { app, BrowserWindow, ipcMain, shell, Tray, Menu, dialog, desktopCapturer, screen, webContents } = require('electron')
const { session } = require('electron')
const path = require('path')
const os = require('os')
const fs = require('fs')
const https = require('https')
const InputSimulator = require('./input-simulator')
const inputSim = new InputSimulator()

// 动态导入 electron-store
let settingsStore = null
async function initSettingsStore() {
    if (settingsStore) return
    try {
        const Store = await import('electron-store')
        settingsStore = new Store.default({
            name: 'settings',
            defaults: {
                closeBehavior: 'ask',
                alwaysOnTop: false,
                trayNotification: true,
                messagePreview: true,
                hardwareAcceleration: true,
                maxMemory: '0',
                downloadPath: '',
                secretChatAntiCapture: false
            }
        })
    } catch (e) {
        console.error('初始化 settingsStore 失败:', e)
        // 降级使用内存存储
        settingsStore = {
            get: (key) => ({
                closeBehavior: 'ask',
                alwaysOnTop: false,
                trayNotification: true,
                messagePreview: true,
                hardwareAcceleration: true,
                maxMemory: '0',
                downloadPath: '',
                secretChatAntiCapture: false
            })[key],
            set: () => {},
            store: {
                closeBehavior: 'ask',
                alwaysOnTop: false,
                trayNotification: true,
                messagePreview: true,
                hardwareAcceleration: true,
                maxMemory: '0',
                downloadPath: '',
                secretChatAntiCapture: false
            }
        }
    }
}

// 应用已保存的硬件加速和内存设置（需要同步执行，用存储文件手动读取）
function applyEarlySettings() {
    const userDataPath = app.getPath('userData')
    const settingsPath = path.join(userDataPath, 'settings.json')
    try {
        const data = fs.readFileSync(settingsPath, 'utf-8')
        const settings = JSON.parse(data)
        if (settings.hardwareAcceleration === false) {
            app.disableHardwareAcceleration()
        }
        if (settings.maxMemory && settings.maxMemory !== '0') {
            app.commandLine.appendSwitch('js-flags', `--max-old-space-size=${settings.maxMemory}`)
        }
    } catch (e) {
        // 设置文件不存在或读取失败，使用默认值
    }
}

applyEarlySettings()

// https握手
app.commandLine.appendSwitch('ssl-version-min', 'tls1.2') // 强制最低TLS 1.2
app.commandLine.appendSwitch('ssl-version-max', 'tls1.3') // 强制最高TLS 1.3

// 配置常量
const CONFIG = {
    DEBUG_MODE: false,          // 禁用调试模式
    PRELOAD_MAX_ATTEMPTS: 3,    // preload最大重试次数
    SCREEN_CAPTURE: {           // 屏幕捕捉配置
        ENABLED: true,          // 是否启用屏幕捕捉
        TYPES: ['screen', 'window'] // 捕捉类型
    },
    SERVER_CONNECT_TIMEOUT: 30000 // 远程服务器连接超时（毫秒）
}

const AUDIO_CAPTURE = {
    ENABLED: true,  // 是否启用系统音频捕获
    MODE: 'loopback'
}

// 屏幕/窗口/标签采集统一以 display-capture 权限上报
const ALLOWED_PERMISSIONS = [
    'media', 'display-capture', 'geolocation', 'notifications',
    'midiSysex', 'pointerLock', 'fullscreen', 'openExternal'
]

// 渲染进程调用 getDisplayMedia 前通过 IPC 指定的采集源（webContents.id -> { sourceId, audio }）
const pendingDisplaySources = new Map()

/**
 * 统一配置会话权限与屏幕采集源
 * @param {Electron.Session} ses 窗口所在会话
 * @param {string} trustedOrigin 允许申请权限的页面来源
 */
function setupSessionPermissions(ses, trustedOrigin) {
    const isTrustedOrigin = (url) => {
        if (!url) return false
        try {
            return new URL(url).origin === trustedOrigin
        } catch (e) {
            return false
        }
    }

    // 权限请求：仅信任自身页面，且权限在白名单内
    ses.setPermissionRequestHandler((contents, permission, callback, details) => {
        const url = details?.requestingUrl || contents?.getURL() || ''
        callback(isTrustedOrigin(url) && ALLOWED_PERMISSIONS.includes(permission))
    })

    // 同步权限查询：让渲染进程的 navigator.permissions.query 拿到真实授权状态
    ses.setPermissionCheckHandler((contents, permission, requestingOrigin) => {
        return isTrustedOrigin(requestingOrigin) && ALLOWED_PERMISSIONS.includes(permission)
    })

    // getDisplayMedia 的采集源与系统声由主进程决定（Electron 推荐的屏幕采集路径）
    ses.setDisplayMediaRequestHandler(async (request, callback) => {
        const contents = webContents.fromFrame(request.frame)
        const pending = contents ? pendingDisplaySources.get(contents.id) : null
        if (contents) pendingDisplaySources.delete(contents.id)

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
            const streams = { video: source }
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

let PRELOAD_DEATH_COUNTER = 0
const windows = new Set()
let tray = null
let isQuitting = false

// 创建数据存储目录
const userDataPath = app.getPath('userData')
const storagePath = path.join(userDataPath, 'storage.json')

// 初始化存储文件
function initStorage() {
    if (!fs.existsSync(storagePath)) {
        fs.writeFileSync(storagePath, JSON.stringify({}), 'utf-8')
        return
    }
    // 清理已移除的 theme 字段
    try {
        const storage = JSON.parse(fs.readFileSync(storagePath, 'utf-8'))
        if (Object.prototype.hasOwnProperty.call(storage, 'theme')) {
            delete storage.theme
            fs.writeFileSync(storagePath, JSON.stringify(storage), 'utf-8')
        }
    } catch (error) {
        console.error('清理历史主题存储失败:', error)
    }
}

// 读取存储数据
function readStorage() {
    try {
        const data = fs.readFileSync(storagePath, 'utf-8')
        return JSON.parse(data)
    } catch (error) {
        console.error('读取存储文件失败:', error)
        return {}
    }
}

// 写入存储数据
function writeStorage(data) {
    try {
        fs.writeFileSync(storagePath, JSON.stringify(data), 'utf-8')
    } catch (error) {
        console.error('写入存储文件失败:', error)
    }
}

// ============================================================
// 账号表（QQ 式账号管理）
// ------------------------------------------------------------
// accounts.json 只存展示信息（账号 / 昵称 / 头像 base64），不存任何凭据。
// 每个账号用独立 partition：persist:eim-<accountId>，登录 Cookie、
// deviceId、免验证凭证都留在各自分区里，窗口之间数据完全隔离。
// ============================================================
const accountsPath = path.join(userDataPath, 'accounts.json')
/** 页面来源（启动时获取一次，头像下载与窗口加载共用） */
let appLocalIP = ''

function readAccounts() {
    try {
        const data = JSON.parse(fs.readFileSync(accountsPath, 'utf-8'))
        if (data && Array.isArray(data.accounts)) return data
    } catch (e) {
        // 账号表不存在或损坏时按空表处理
    }
    return { accounts: [] }
}

function writeAccounts(data) {
    try {
        fs.writeFileSync(accountsPath, JSON.stringify(data, null, 2), 'utf-8')
    } catch (e) {
        console.error('写入账号表失败:', e)
    }
}

function newAccountId() {
    return `acc_${Date.now().toString(36)}_${Math.random().toString(36).slice(2, 8)}`
}

/**
 * 「启动时自动登录」的唯一账号
 * ------------------------------------------------------------
 * 只认账号表里真实存在的 id，账号被删掉后脏数据自动失效，
 * 不会出现启动时试图打开一个不存在的账号。
 */
function getDefaultAccountId() {
    const data = readAccounts()
    const id = data.defaultAccountId
    if (!id) return ''
    return data.accounts.some(a => a && a.id === id) ? id : ''
}

function setDefaultAccountId(accountId) {
    const data = readAccounts()
    const valid = accountId && data.accounts.some(a => a && a.id === accountId)
    data.defaultAccountId = valid ? accountId : ''
    writeAccounts(data)
    return data.defaultAccountId
}

function upsertAccount(account) {
    if (!account || !account.id) return
    const data = readAccounts()
    const idx = data.accounts.findIndex(a => a && a.id === account.id)
    if (idx >= 0) data.accounts[idx] = { ...data.accounts[idx], ...account }
    else data.accounts.push({ ...account })
    writeAccounts(data)
}

function removeAccount(accountId) {
    if (!accountId) return
    const data = readAccounts()
    const next = data.accounts.filter(a => a && a.id !== accountId)
    if (next.length !== data.accounts.length) {
        // 被删的账号如果正是「启动时自动登录」目标，标记一并清空
        const defaultAccountId = data.defaultAccountId === accountId ? '' : (data.defaultAccountId || '')
        writeAccounts({ accounts: next, defaultAccountId })
    }
}

function normalizeUsername(value) {
    return String(value || '').trim().toLowerCase()
}

/**
 * 同一账号只保留一条
 * ------------------------------------------------------------
 * 手动「添加账号」时如果登录的是已经存在的账号，会带着新分区再存一次，
 * 列表里就会出现两条同名账号。这里按用户名合并，保留最近使用的那次登录
 * （它的分区才是刚登录出凭据的那个），并把「启动时自动登录」指向保留项。
 */
function dedupeAccounts() {
    const data = readAccounts()
    const source = data.accounts.filter(a => a && a.id)
    const seen = new Map()
    const dropped = []
    const kept = []

    // 最近使用优先，保证留下的是最新一次登录
    source.sort((a, b) => (b.lastUsedAt || 0) - (a.lastUsedAt || 0))
    for (const account of source) {
        const key = normalizeUsername(account.username)
        if (!key) {
            kept.push(account)
            continue
        }
        if (seen.has(key)) {
            dropped.push({ id: account.id, keptId: seen.get(key).id })
            continue
        }
        seen.set(key, account)
        kept.push(account)
    }
    if (!dropped.length) return false

    let defaultAccountId = data.defaultAccountId || ''
    const remapped = dropped.find(item => item.id === defaultAccountId)
    if (remapped) defaultAccountId = remapped.keptId
    writeAccounts({ accounts: kept, defaultAccountId })
    return true
}

function touchAccount(accountId) {
    if (!accountId) return
    const data = readAccounts()
    const target = data.accounts.find(a => a && a.id === accountId)
    if (!target) return
    target.lastUsedAt = Date.now()
    writeAccounts(data)
}

/** 从 IPC 发送方反查所属窗口的窗口标记 */
function windowMetaOfSender(sender) {
    const window = BrowserWindow.fromWebContents(sender)
    return window && window.eimWindow ? window.eimWindow : null
}

/**
 * 主进程下载头像并转 base64（前端直接 fetch 会被 CORS 拦）。
 * 只接受相对路径，避免被当作任意 URL 请求（SSRF）。
 */
async function fetchAvatarBase64(avatarPath) {
    if (!avatarPath || typeof avatarPath !== 'string') return ''
    const clean = avatarPath.replace(/^\/+/, '')
    if (!clean || clean.includes('://') || clean.includes('..') || clean.includes('\\')) return ''
    if (!appLocalIP) appLocalIP = await getLocalIP()

    return new Promise((resolve) => {
        const url = `https://${appLocalIP}:8443/uploads/${encodeURI(clean)}`
        const req = https.get(url, { rejectUnauthorized: false, timeout: 10000 }, (res) => {
            if (res.statusCode !== 200) {
                res.resume()
                resolve('')
                return
            }
            const chunks = []
            let size = 0
            res.on('data', (chunk) => {
                size += chunk.length
                if (size > 2 * 1024 * 1024) {
                    req.destroy()
                    resolve('')
                    return
                }
                chunks.push(chunk)
            })
            res.on('end', () => {
                const type = (res.headers['content-type'] || 'image/png').split(';')[0]
                resolve(`data:${type};base64,${Buffer.concat(chunks).toString('base64')}`)
            })
        })
        req.on('error', () => resolve(''))
        req.on('timeout', () => { req.destroy(); resolve('') })
    })
}

// 权限对话框激活标记，防止 window-all-closed 期间退出应用
let isPermissionDialogActive = false

// 清理资源并退出应用
function cleanupAndExit(exitCode = 0) {
    isQuitting = true

    // 退出前释放远端注入的按键/鼠标（否则进程退出后会留下按下的 Ctrl、左键等）
    try { inputSim.cleanup() } catch (e) { /* ignore */ }

    // 关闭所有窗口
    windows.forEach(window => {
        window.destroy()
    })
    windows.clear()

    // 退出应用
    app.exit(exitCode)
}

// 获取本地IP地址（按优先级顺序）
async function getLocalIP() {
    const interfaces = os.networkInterfaces()
    let ipv4 = null

    for (const name of Object.keys(interfaces)) {
        for (const iface of interfaces[name]) {
            if (iface.internal) continue

            if (iface.family === 'IPv4') {
                ipv4 = iface.address
                break
            }
        }
        if (ipv4) break
    }

    if (ipv4) return ipv4

    await showCustomDialog(null, {
        type: 'error',
        title: '网络连接错误',
        message: '请检查网络连接',
        detail: '无法获取有效的网络地址，请确保您的设备已连接到网络。',
        buttons: ['确定']
    })
    cleanupAndExit(1)
    return 'localhost'
}

// 权限请求
async function requestPermissions(mainWindow) {
    const storage = readStorage();

    // 检查是否已经授权过
    if (storage.permissionsGranted) {
        return true;
    }

    isPermissionDialogActive = true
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
        isPermissionDialogActive = false
    }
}

// 添加音频权限检查
ipcMain.handle('check-audio-permission', async (event) => {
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

// 音频权限请求函数
async function requestAudioPermission(window) {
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

// IPC通信处理
function registerIPCHandlers() {
    // preload心跳检测
    ipcMain.on('PRELOAD_HEARTBEAT', () => {
        PRELOAD_DEATH_COUNTER = 0
    })

    // 应用卸载
    ipcMain.handle('uninstall-app', async () => {
        const uninstallerPath = path.join(
            path.dirname(app.getPath('exe')),
            'Uninstall EIM即时通讯平台.exe'
        )
        const window = Array.from(windows)[0]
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

    // 全局屏幕捕捉
    ipcMain.handle('get-sources', async (event, options = {}) => {
        if (!CONFIG.SCREEN_CAPTURE.ENABLED) {
            throw new Error('屏幕捕捉功能已禁用');
        }

        const storage = readStorage();

        // 检查是否已经授权过屏幕捕捉
        if (!storage.screenCaptureGranted) {
            const window = BrowserWindow.fromWebContents(event.sender);
            if (!window) throw new Error('无法找到窗口');

            const granted = await requestScreenPermission(window);
            if (!granted) {
                throw new Error('用户拒绝了屏幕捕捉权限');
            }
            storage.screenCaptureGranted = true;
            writeStorage(storage);
        }

        try {
            const sources = await desktopCapturer.getSources({
                types: options.types || ['screen', 'window'],
                thumbnailSize: options.thumbnailSize || { width: 1600, height: 900 }
            });
            return sources;
        } catch (error) {
            throw new Error(`无法获取屏幕源: ${error.message}`);
        }
    });

    // 渲染进程调用 getDisplayMedia 前指定采集源与是否需要系统声
    // 主进程在 setDisplayMediaRequestHandler 中消费该记录，未指定时回退到主屏
    ipcMain.handle('screen-capture-prepare', (event, options = {}) => {
        pendingDisplaySources.set(event.sender.id, {
            sourceId: options.sourceId || null,
            audio: options.audio === true
        });
        return { success: true };
    });

    ipcMain.handle('confirm-screen-share', async (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return false

        try {
            const response = await showCustomDialog(window, {
                type: 'question',
                title: '屏幕共享请求',
                message: '是否允许此应用捕捉您的屏幕？',
                detail: '选择"允许"将让应用访问您的屏幕内容。',
                buttons: ['允许', '拒绝']
            })
            return response === 0
        } catch (err) {
            return false
        }
    })

    // 处理登录数据存储
    ipcMain.handle('store-login-data', (event, { username, rememberMe }) => {
        const storage = readStorage()
        if (rememberMe) {
            storage.rememberedUsername = username
        } else {
            delete storage.rememberedUsername
        }
        writeStorage(storage)
    })

    // 获取存储的登录数据
    ipcMain.handle('get-login-data', () => {
        return readStorage()
    })

    // 处理协议同意状态存储（登录页《用户协议》《隐私政策》勾选记住）
    ipcMain.handle('store-agreed-terms', (event, agreed) => {
        const storage = readStorage()
        if (agreed) {
            storage.agreedToTerms = '1'
        } else {
            delete storage.agreedToTerms
        }
        writeStorage(storage)
    })

    // 获取存储的协议同意状态
    ipcMain.handle('get-agreed-terms', () => {
        const storage = readStorage()
        return storage.agreedToTerms || null
    })

    // ---- 账号表管理 ----
    ipcMain.handle('get-accounts', () => {
        dedupeAccounts()
        const data = readAccounts()
        return data.accounts.slice().sort((a, b) => (b.lastUsedAt || 0) - (a.lastUsedAt || 0))
    })

    /** 当前窗口对应的账号（自动登录页据此展示头像昵称） */
    ipcMain.handle('get-current-account', (event) => {
        const meta = windowMetaOfSender(event.sender)
        if (!meta || !meta.accountId) return null
        return readAccounts().accounts.find(a => a && a.id === meta.accountId) || null
    })

    /** 启动时自动登录的账号（空字符串表示不自动登录） */
    ipcMain.handle('get-default-account', () => getDefaultAccountId())

    ipcMain.handle('set-default-account', (event, accountId) => {
        return { success: true, accountId: setDefaultAccountId(accountId) }
    })

    /** 启动时自动登录的目标账号：页面据此展示 3 秒倒计时 */
    ipcMain.handle('get-auto-login', (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        const meta = window && window.eimWindow
        return meta ? (meta.autoLoginId || '') : ''
    })

    /** 用户取消自动登录：清掉目标账号，页面刷新或重新聚焦都不会再倒数 */
    ipcMain.handle('cancel-auto-login', (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (window && window.eimWindow) window.eimWindow.autoLoginId = ''
        return { success: true }
    })

    /** 保存账号：把「当前登录窗口」的分区提升为正式账号，登录态原样保留 */
    ipcMain.handle('save-account', (event, options = {}) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        const meta = window && window.eimWindow
        if (!meta || !meta.accountId) return { success: false, error: '无法识别当前窗口' }
        const username = String(options.username || '').trim()
        if (!username) return { success: false, error: '缺少账号' }
        const account = {
            id: meta.accountId,
            username,
            nickname: String(options.nickname || '').slice(0, 64),
            avatar: typeof options.avatar === 'string' ? options.avatar : '',
            lastUsedAt: Date.now()
        }

        // 登录的是已有账号：先清掉旧记录（旧分区随账号一起废弃），只保留本次登录，
        // 否则账号列表会出现两条一模一样的账号
        dedupeAccounts()
        const before = readAccounts()
        const existing = before.accounts.find(a =>
            a && a.id !== meta.accountId && normalizeUsername(a.username) === normalizeUsername(username)
        )
        const keepDefault = !!(existing && before.defaultAccountId === existing.id)
        if (existing) {
            removeAccount(existing.id)
            const oldId = existing.id
            // 旧分区没有窗口在用时顺手清掉，避免残留凭据；有窗口就留着别打扰用户
            const inUse = Array.from(windows).some(win => win.eimWindow && win.eimWindow.accountId === oldId)
            if (!inUse) {
                session.fromPartition(`persist:eim-${oldId}`).clearStorageData({
                    storages: ['localstorage', 'cookies', 'indexdb', 'shadercache', 'websql']
                }).catch(() => {})
            }
        }

        upsertAccount(account)
        // 原来这个账号是启动自动登录目标，登录后继续指向它
        if (keepDefault) setDefaultAccountId(account.id)
        // 该窗口从「临时登录窗口」转为正式账号窗口
        meta.type = 'account'
        return { success: true, account, merged: !!existing }
    })

    /** 移除账号：清账号表 + 关闭其窗口 + 清掉该分区的凭据 */
    ipcMain.handle('remove-account', async (event, accountId) => {
        removeAccount(accountId)
        const remaining = readAccounts().accounts.length

        // 关闭该账号的所有窗口
        for (const win of Array.from(windows)) {
            const meta = win.eimWindow
            if (meta && meta.accountId === accountId && !win.isDestroyed()) {
                windows.delete(win)
                win.destroy()
            }
        }

        // 清掉该分区凭据：下次点同一账号必须重新登录
        try {
            await session.fromPartition(`persist:eim-${accountId}`).clearStorageData({
                storages: ['localstorage', 'cookies', 'indexdb', 'shadercache', 'websql']
            })
        } catch (e) {
            console.error('清除账号分区数据失败:', e)
        }

        // 最后一个账号被移除：桌面登录页原地切到「大 + 号」空态即可，
        // 页面会自己刷新账号表；窗口不存在时才补建，避免留下一个空列表
        if (remaining === 0) {
            const liveDesktop = findDesktopLoginWindow()
            if (liveDesktop) {
                if (liveDesktop.isMinimized()) liveDesktop.restore()
                liveDesktop.show()
                liveDesktop.focus()
            } else {
                await createDesktopLoginWindow()
            }
        }

        return { success: true }
    })

    /** 启动账号：同账号已有窗口则聚焦，否则用该账号分区开自动登录页 */
    ipcMain.handle('launch-account', async (event, accountId) => {
        const account = readAccounts().accounts.find(a => a && a.id === accountId)
        if (!account) return { success: false, error: '账号不存在' }
        for (const win of Array.from(windows)) {
            const meta = win.eimWindow
            // 只复用「正常账号窗口」：控制台窗口（kind=console）虽然同分区，
            // 但页面停在 /admin，直接 show 会既进不去也点不动，必须新开账号窗口
            if (meta && meta.type === 'account' && meta.kind !== 'console' && meta.accountId === accountId && !win.isDestroyed()) {
                if (win.isMinimized()) win.restore()
                win.show()
                win.focus()
                touchAccount(accountId)
                // 选完即关：登录页不与账号窗口并存，避免「返回列表」时又多开一个
                closeDesktopLoginWindows()
                return { success: true, reused: true }
            }
        }
        touchAccount(accountId)
        await createWindow({ type: 'account', accountId, route: '/auto-login' })
        closeDesktopLoginWindows()
        return { success: true, reused: false }
    })

    /**
     * 用指定账号进控制台
     * 先开一个隐藏窗口做「登录态 + 管理员身份」校验：通过后由页面调 reveal-window 显示，
     * 不是管理员则关掉这个窗口，回到账号列表并告诉用户原因
     */
    ipcMain.handle('launch-console', async (event, accountId) => {
        const account = readAccounts().accounts.find(a => a && a.id === accountId)
        if (!account) return { success: false, error: '账号不存在' }

        // 该账号的控制台窗口已经开着，直接聚焦
        for (const win of Array.from(windows)) {
            const meta = win.eimWindow
            if (meta && meta.accountId === accountId && meta.kind === 'console' && !win.isDestroyed()) {
                if (win.isMinimized()) win.restore()
                win.show()
                win.focus()
                // 复用已有控制台时也要关掉账号选择页，否则那边会一直停在「正在验证」
                closeDesktopLoginWindows()
                return { success: true, reused: true }
            }
        }

        touchAccount(accountId)
        const win = await createWindow({
            type: 'account',
            accountId,
            route: '/auto-login?to=admin',
            revealOnDemand: true
        })
        if (!win || win.isDestroyed()) return { success: false, error: '窗口创建失败' }

        win.eimWindow.kind = 'console'
        // 兜底：10 秒还没验完就收掉，避免留下一个看不见的窗口
        win.eimWindow.consoleGuard = setTimeout(() => {
            if (!win.isDestroyed() && !win.isVisible()) denyConsole(win, 'timeout')
        }, 10000)
        return { success: true }
    })

    /** 校验通过：显示隐藏窗口（已经最大化过），并关掉账号选择页 */
    ipcMain.handle('reveal-window', (event) => {
        const win = BrowserWindow.fromWebContents(event.sender)
        if (!win || win.isDestroyed()) return { success: false }
        if (win.eimWindow && win.eimWindow.consoleGuard) {
            clearTimeout(win.eimWindow.consoleGuard)
            win.eimWindow.consoleGuard = null
        }
        if (!win.isMaximized()) win.maximize()
        win.show()
        win.focus()
        closeDesktopLoginWindows()
        return { success: true }
    })

    /**
     * 登录表单「控制台登录」验过管理员后，把当前登录窗口原地转成控制台窗口
     * 只改窗口标记（kind=console）并铺满工作区：
     * 之后从账号列表点同一账号时，launch-account 会排除它另开聊天窗口，
     * 不会把用户塞回这个停在 /admin 的窗口
     */
    ipcMain.handle('enter-console-window', (event) => {
        const win = BrowserWindow.fromWebContents(event.sender)
        if (!win || win.isDestroyed()) return { success: false }
        if (!win.eimWindow) win.eimWindow = { type: 'account', accountId: '' }
        win.eimWindow.kind = 'console'
        if (!win.isMaximized()) win.maximize()
        win.show()
        win.focus()
        return { success: true }
    })

    /** 校验未通过：关掉隐藏窗口，回到账号列表并回传原因 */
    ipcMain.handle('console-denied', (event, reason) => {
        denyConsole(BrowserWindow.fromWebContents(event.sender), reason)
        return { success: true }
    })

    /** 页面刚打开时主动领取「上次控制台校验失败」的原因（事件推送可能早于监听注册） */
    ipcMain.handle('take-console-denial', () => {
        const denial = lastConsoleDenial
        lastConsoleDenial = null
        return denial
    })

    /** 回到桌面登录页：页面全局唯一，已存在则直接复用，再关掉当前窗口 */
    ipcMain.handle('back-to-selector', async (event) => {
        const current = BrowserWindow.fromWebContents(event.sender)
        const currentMeta = current && !current.isDestroyed() ? current.eimWindow : null
        await createDesktopLoginWindow()
        const isDesktopLogin = currentMeta && currentMeta.kind === 'desktop-login'
        if (current && !current.isDestroyed() && !isDesktopLogin) {
            windows.delete(current)
            current.destroy()
        }
        return { success: true }
    })

    ipcMain.handle('fetch-avatar-base64', async (event, avatarPath) => {
        return await fetchAvatarBase64(avatarPath)
    })

    // 视频录制相关IPC处理
    ipcMain.handle('start-recording', async (event, options = {}) => {
        try {
            const window = BrowserWindow.fromWebContents(event.sender);
            if (!window) throw new Error('无法找到窗口');

            // 一次性请求所有需要的权限
            const storage = readStorage();
            let permissionsGranted = true;

            // 屏幕捕捉权限
            if (!storage.screenCaptureGranted) {
                permissionsGranted = await requestScreenPermission(window);
                if (permissionsGranted) {
                    storage.screenCaptureGranted = true;
                    writeStorage(storage);
                }
            }

            // 如果是系统音频，需要额外权限
            if (options.audioSource === 'system' && !storage.audioCaptureGranted) {
                permissionsGranted = await requestAudioPermission(window);
                if (permissionsGranted) {
                    storage.audioCaptureGranted = true;
                    writeStorage(storage);
                }
            }

            if (!permissionsGranted) {
                throw new Error('用户拒绝了必要的权限');
            }

            return { success: true };
        } catch (error) {
            throw new Error(`开始录制失败: ${error.message}`);
        }
    });

    ipcMain.handle('stop-recording', async (event) => {
        return { success: true };
    });

    ipcMain.handle('save-recording', async (event, buffer) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) throw new Error('无法找到窗口');

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        try {
            const filename = `screen-recording-${Date.now()}.webm`;
            const filePath = path.join(downloadPath, filename);

            const dir = path.dirname(filePath);
            if (!fs.existsSync(dir)) {
                fs.mkdirSync(dir, { recursive: true });
            }

            const videoBuffer = Buffer.from(buffer);
            fs.writeFileSync(filePath, videoBuffer);

            const taskId = `rec-${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;

            window.webContents.send('download-done', {
                taskId,
                state: 'completed',
                savePath: filePath,
                filename,
                totalBytes: videoBuffer.length
            });

            return { success: true, filePath, filename, totalBytes: videoBuffer.length, taskId };
        } catch (error) {
            throw new Error(`保存视频失败: ${error.message}`);
        }
    });

    // 获取屏幕尺寸
    ipcMain.handle('rc-get-screen-size', async () => {
        try {
            const primaryDisplay = screen.getPrimaryDisplay();
            const { width, height } = primaryDisplay.size;
            const scaleFactor = primaryDisplay.scaleFactor || 1;
            return {
                success: true,
                width,
                height,
                scaleFactor,
                physicalWidth: Math.round(width * scaleFactor),
                physicalHeight: Math.round(height * scaleFactor),
                displayId: String(primaryDisplay.id),
                bounds: primaryDisplay.bounds
            };
        } catch (err) {
            return { success: false, error: err.message, width: 1920, height: 1080, scaleFactor: 1, physicalWidth: 1920, physicalHeight: 1080 };
        }
    });

    // 高频输入走单向 ipcMain.on：渲染端 ipcRenderer.send，不产生 Promise/IPC 回包开销
    // 模拟鼠标移动
    ipcMain.on('rc-mouse-move', (event, { x, y }) => {
        try { inputSim.mouseMove(x, y); } catch (err) { /* ignore */ }
    });

    // 模拟鼠标点击
    ipcMain.on('rc-mouse-click', (event, { button, double }) => {
        try { inputSim.mouseClick(button || 'left', double || false); } catch (err) { /* ignore */ }
    });

    // 模拟鼠标按下
    ipcMain.on('rc-mouse-down', (event, { button }) => {
        try { inputSim.mouseDown(button || 'left'); } catch (err) { /* ignore */ }
    });

    // 模拟鼠标松开
    ipcMain.on('rc-mouse-up', (event, { button }) => {
        try { inputSim.mouseUp(button || 'left'); } catch (err) { /* ignore */ }
    });

    // 模拟鼠标滚轮（入参是浏览器原生 delta，换算与累加在 inputSim 内部完成）
    ipcMain.on('rc-mouse-scroll', (event, { deltaY, deltaX, deltaMode }) => {
        try { inputSim.mouseScroll(deltaY || 0, deltaX || 0, deltaMode || 0); } catch (err) { /* ignore */ }
    });

    // 释放所有按下的键与鼠标按钮（需要等待结果，保留 invoke）
    ipcMain.handle('rc-release-all', async () => {
        try {
            await inputSim.releaseAll();
            return { success: true };
        } catch (err) {
            return { success: false, error: err.message };
        }
    });

    // 模拟键盘按键
    ipcMain.on('rc-key-tap', (event, { key, modifier }) => {
        try {
            if (modifier) {
                inputSim.keyDown(modifier);
                inputSim.keyTap(key);
                inputSim.keyUp(modifier);
            } else {
                inputSim.keyTap(key);
            }
        } catch (err) { /* ignore */ }
    });

    // 模拟键盘按下
    ipcMain.on('rc-key-down', (event, { key }) => {
        try { inputSim.keyDown(key); } catch (err) { /* ignore */ }
    });

    // 模拟键盘松开
    ipcMain.on('rc-key-up', (event, { key }) => {
        try { inputSim.keyUp(key); } catch (err) { /* ignore */ }
    });

    // 辅助进程眼中的物理像素信息（用于排查 DPI/多屏偏移）
    ipcMain.handle('rc-get-screen-info', async () => {
        try {
            return await inputSim.getScreenInfo();
        } catch (err) {
            return { success: false, error: err.message };
        }
    });

    // 获取鼠标位置
    ipcMain.handle('rc-get-mouse-pos', async () => {
        try {
            const pos = await inputSim.getMousePos();
            return { success: true, x: pos.x, y: pos.y };
        } catch (err) {
            return { success: false, error: err.message };
        }
    });

    // 输入文本
    ipcMain.on('rc-type-text', (event, { text }) => {
        try { inputSim.typeString(text); } catch (err) { /* ignore */ }
    });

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
        if (!tray) return
        if (!settingsStore.get('trayNotification')) return

        const showPreview = settingsStore.get('messagePreview')
        tray.displayBalloon({
            title: title || '新消息',
            content: showPreview ? (body || '您有一条新消息') : '您有一条新消息'
        })
    })

    // 获取所有设置
    ipcMain.handle('get-settings', () => {
        return settingsStore.store
    })

    // 更新设置
    ipcMain.handle('set-settings', (event, partial) => {
        const needsRestartKeys = ['hardwareAcceleration', 'maxMemory']
        let restartNeeded = false

        for (const [key, value] of Object.entries(partial)) {
            const oldValue = settingsStore.get(key)
            settingsStore.set(key, value)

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

    // 选择下载路径
    ipcMain.handle('select-download-path', async (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false }

        const result = await dialog.showOpenDialog(window, {
            title: '选择默认下载路径',
            properties: ['openDirectory', 'createDirectory']
        })

        if (result.canceled || result.filePaths.length === 0) {
            return { success: false }
        }

        return { success: true, path: result.filePaths[0] }
    })

    // 清除本地数据
    ipcMain.handle('clear-local-data', (event) => {
        const window = BrowserWindow.fromWebContents(event.sender)
        if (!window) return { success: false }

        // 清除自定义存储（权限状态等）
        writeStorage({})

        // 清除本窗口分区中的登录态（账号表条目仍保留，下次仍可自动登录）

        // 清除已配置的下载路径
        if (settingsStore) {
            settingsStore.set('downloadPath', '')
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

    // 获取权限状态
    ipcMain.handle('get-permission-status', () => {
        const storage = readStorage()
        return {
            permissionsGranted: storage.permissionsGranted || false,
            screenCaptureGranted: storage.screenCaptureGranted || false,
            audioCaptureGranted: storage.audioCaptureGranted || false
        }
    })

    // 重置权限
    ipcMain.handle('reset-permissions', () => {
        const storage = readStorage()
        delete storage.permissionsGranted
        delete storage.screenCaptureGranted
        delete storage.audioCaptureGranted
        writeStorage(storage)
        return { success: true }
    })

    // 请求屏幕捕捉权限
    ipcMain.handle('request-screen-permission', async (event) => {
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
    ipcMain.handle('request-audio-permission', async (event) => {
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
    ipcMain.handle('request-all-permissions', async (event) => {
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

    // 注意：这里不再注册 process.on('before-exit')（Node 没有该事件，注册了也永远不会触发）。
    // 退出清理统一放在 app.on('before-quit') / cleanupAndExit() 里，见文件末尾。

    // 存储当前下载任务
    const downloadTasks = new Map();

    function getDownloadPath(window) {
        const path = settingsStore.get('downloadPath');
        if (!path) {
            showCustomDialog(window, {
                type: 'warning',
                title: '下载路径未设置',
                message: '请先配置默认下载路径',
                detail: '下载功能需要先设置默认保存位置。\n\n请前往「系统设置 > 文件与存储 > 默认下载路径」配置后再下载文件。',
                buttons: ['我知道了']
            });
            return null;
        }
        return path;
    }

    ipcMain.handle('download-file', async (event, { url, filename }) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        const taskId = `download-${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;

        try {
            const fullPath = path.join(downloadPath, filename);

            // 发起下载
            const session = window.webContents.session;
            session.downloadURL(url);

            // 设置默认保存路径
            session.defaultSession.once('will-download', (ev, item) => {
                item.setSavePath(fullPath);

                // 保存任务引用
                downloadTasks.set(taskId, item);

                // 发送下载开始事件
                window.webContents.send('download-started', {
                    taskId,
                    filename: item.getFilename(),
                    totalBytes: item.getTotalBytes(),
                    savePath: fullPath
                });

                // 监听下载进度
                item.on('updated', (event, state) => {
                    if (state === 'interrupted') {
                        window.webContents.send('download-progress', {
                            taskId,
                            state: 'interrupted',
                            receivedBytes: item.getReceivedBytes(),
                            totalBytes: item.getTotalBytes(),
                            speed: 0
                        });
                    } else if (state === 'progressing') {
                        // 计算下载速度
                        const receivedBytes = item.getReceivedBytes();
                        const totalBytes = item.getTotalBytes();
                        const speed = item.getReceivedBytesPerSecond();

                        window.webContents.send('download-progress', {
                            taskId,
                            state: 'progressing',
                            receivedBytes,
                            totalBytes,
                            speed
                        });
                    }
                });

                // 监听下载完成
                item.on('done', (event, state) => {
                    downloadTasks.delete(taskId);

                    window.webContents.send('download-done', {
                        taskId,
                        state,
                        savePath: item.getSavePath(),
                        filename: item.getFilename(),
                        totalBytes: item.getTotalBytes()
                    });
                });
            });

            return { success: true, taskId };
        } catch (error) {
            console.error('发起下载失败:', error);
            return { success: false, message: error.message };
        }
    });

    // 取消下载
    ipcMain.handle('cancel-download', (event, taskId) => {
        const item = downloadTasks.get(taskId);
        if (item) {
            item.cancel();
            downloadTasks.delete(taskId);
            return { success: true };
        }
        return { success: false, message: '未找到下载任务' };
    });

    // 打开文件所在文件夹
    ipcMain.handle('open-folder', (event, filePath) => {
        try {
            shell.showItemInFolder(filePath);
            return { success: true };
        } catch (error) {
            console.error('打开文件夹失败:', error);
            return { success: false, message: error.message };
        }
    });

    // 通过文件ID下载（携带认证信息，适用于 FileTransfer 组件）
    ipcMain.handle('download-file-by-id', async (event, { url, filename, accessToken }) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        const taskId = `download-${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;

        try {
            const fullPath = path.join(downloadPath, filename);

            // 确保下载目录存在
            const dir = path.dirname(fullPath);
            if (!fs.existsSync(dir)) {
                fs.mkdirSync(dir, { recursive: true });
            }

            // 发送下载开始事件（通知 DownloadManager）
            window.webContents.send('download-started', {
                taskId,
                filename,
                totalBytes: 0,
                savePath: fullPath
            });

            // 使用 Node.js https 模块下载（支持自签名证书）
            const parsedUrl = new URL(url);

            const response = await new Promise((resolve, reject) => {
                const opts = {
                    hostname: parsedUrl.hostname,
                    port: parsedUrl.port,
                    path: parsedUrl.pathname + parsedUrl.search,
                    method: 'GET',
                    headers: { 'Authorization': `Bearer ${accessToken}` },
                    rejectUnauthorized: false
                };

                const req = https.request(opts, (res) => resolve(res));
                req.on('error', (err) => reject(err));
                req.end();
            });

            if (response.statusCode < 200 || response.statusCode >= 300) {
                window.webContents.send('download-done', {
                    taskId,
                    state: 'failed',
                    savePath: fullPath,
                    filename,
                    totalBytes: 0
                });
                return { success: false, message: `服务器返回 ${response.statusCode}` };
            }

            const totalBytes = parseInt(response.headers['content-length'] || '0');
            const writeStream = fs.createWriteStream(fullPath);
            let receivedBytes = 0;
            let lastTime = Date.now();
            let lastBytes = 0;

            await new Promise((resolve, reject) => {
                response.on('data', (chunk) => {
                    writeStream.write(chunk);
                    receivedBytes += chunk.length;

                    const now = Date.now();
                    const elapsed = (now - lastTime) / 1000;
                    let speed = 0;
                    if (elapsed >= 0.5) {
                        speed = Math.round((receivedBytes - lastBytes) / elapsed);
                        lastTime = now;
                        lastBytes = receivedBytes;
                    }

                    window.webContents.send('download-progress', {
                        taskId,
                        state: 'progressing',
                        receivedBytes,
                        totalBytes,
                        speed
                    });
                });

                response.on('end', () => {
                    writeStream.end();
                    resolve();
                });

                response.on('error', (err) => reject(err));
            });

            window.webContents.send('download-done', {
                taskId,
                state: 'completed',
                savePath: fullPath,
                filename,
                totalBytes: receivedBytes
            });

            return { success: true, taskId, filename, savePath: fullPath, totalBytes: receivedBytes };
        } catch (error) {
            console.error('文件下载失败:', error);
            window.webContents.send('download-done', {
                taskId,
                state: 'failed',
                savePath: '',
                filename,
                totalBytes: 0
            });
            return { success: false, message: error.message };
        }
    });

    // 从 URL 下载文件（无需认证）
    ipcMain.handle('download-file-from-url', async (event, { url, filename }) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        if (!window) return { success: false, message: '无法找到窗口' };

        const downloadPath = getDownloadPath(window);
        if (!downloadPath) {
            return { success: false, requireConfig: true, message: '请先配置默认下载路径' };
        }

        const taskId = `download-${Date.now()}-${Math.random().toString(36).substr(2, 9)}`;

        try {
            const fullPath = path.join(downloadPath, filename);

            const dir = path.dirname(fullPath);
            if (!fs.existsSync(dir)) {
                fs.mkdirSync(dir, { recursive: true });
            }

            window.webContents.send('download-started', {
                taskId,
                filename,
                totalBytes: 0,
                savePath: fullPath
            });

            const parsedUrl = new URL(url);

            const response = await new Promise((resolve, reject) => {
                const opts = {
                    hostname: parsedUrl.hostname,
                    port: parsedUrl.port,
                    path: parsedUrl.pathname + parsedUrl.search,
                    method: 'GET',
                    rejectUnauthorized: false
                };

                const req = https.request(opts, (res) => resolve(res));
                req.on('error', (err) => reject(err));
                req.end();
            });

            if (response.statusCode < 200 || response.statusCode >= 300) {
                window.webContents.send('download-done', {
                    taskId,
                    state: 'failed',
                    savePath: fullPath,
                    filename,
                    totalBytes: 0
                });
                return { success: false, message: `服务器返回 ${response.statusCode}` };
            }

            const totalBytes = parseInt(response.headers['content-length'] || '0');
            const writeStream = fs.createWriteStream(fullPath);
            let receivedBytes = 0;
            let lastTime = Date.now();
            let lastBytes = 0;

            await new Promise((resolve, reject) => {
                response.on('data', (chunk) => {
                    writeStream.write(chunk);
                    receivedBytes += chunk.length;

                    const now = Date.now();
                    const elapsed = (now - lastTime) / 1000;
                    let speed = 0;
                    if (elapsed >= 0.5) {
                        speed = Math.round((receivedBytes - lastBytes) / elapsed);
                        lastTime = now;
                        lastBytes = receivedBytes;
                    }

                    window.webContents.send('download-progress', {
                        taskId,
                        state: 'progressing',
                        receivedBytes,
                        totalBytes,
                        speed
                    });
                });

                response.on('end', () => {
                    writeStream.end();
                    resolve();
                });

                response.on('error', (err) => reject(err));
            });

            window.webContents.send('download-done', {
                taskId,
                state: 'completed',
                savePath: fullPath,
                filename,
                totalBytes: receivedBytes
            });

            return { success: true, taskId, filename, savePath: fullPath, totalBytes: receivedBytes };
        } catch (error) {
            console.error('文件下载失败:', error);
            window.webContents.send('download-done', {
                taskId,
                state: 'failed',
                savePath: '',
                filename,
                totalBytes: 0
            });
            return { success: false, message: error.message };
        }
    });

    // 渲染进程调用自定义弹窗
    ipcMain.handle('show-custom-dialog', async (event, options) => {
        const window = BrowserWindow.fromWebContents(event.sender);
        const response = await showCustomDialog(window, options);
        return { response };
    });
}

async function requestScreenPermission(window) {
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


// 自定义弹窗系统
function showCustomDialog(parentWindow, options = {}) {
    return new Promise((resolve) => {
        const {
            type = 'info',
            title = '',
            message = '',
            detail = '',
            buttons = ['确定']
        } = options;

        // 计算弹窗尺寸
        const lineCount = (detail.match(/\n/g) || []).length + 1;
        const detailHeight = Math.min(Math.max(lineCount * 22, 0), 300);
        const dialogWidth = 420;
        const dialogHeight = 130 + detailHeight + (buttons.length > 2 ? 0 : 0);

        const dialogWindow = new BrowserWindow({
            width: dialogWidth,
            height: dialogHeight,
            parent: parentWindow || undefined,
            modal: true,
            frame: false,
            resizable: false,
            show: false,
            transparent: false,
            backgroundColor: '#ffffff',
            skipTaskbar: true,
            webPreferences: {
                nodeIntegration: false,
                contextIsolation: true,
                devTools: false,
                preload: path.join(__dirname, 'dialog-preload.js')
            }
        });

        // 居中于父窗口
        if (parentWindow) {
            const parentBounds = parentWindow.getBounds();
            const x = Math.round(parentBounds.x + (parentBounds.width - dialogWidth) / 2);
            const y = Math.round(parentBounds.y + (parentBounds.height - dialogHeight) / 2);
            dialogWindow.setPosition(x, y);
        } else {
            dialogWindow.center();
        }

        dialogWindow.loadFile(path.join(__dirname, 'dialog.html'));

        // 等待渲染进程就绪
        ipcMain.once('custom-dialog-ready', () => {
            dialogWindow.show();
            dialogWindow.webContents.send('custom-dialog-data', { type, title, message, detail, buttons });
        });

        // 监听用户响应
        ipcMain.once('custom-dialog-response', (event, responseIndex) => {
            resolve(responseIndex);
            dialogWindow.destroy();
        });

        // 窗口被关闭（如Alt+F4）时默认返回取消
        dialogWindow.on('closed', () => {
            resolve(buttons.length > 1 ? 1 : 0); // 多按钮时返回第二个（取消），单按钮返回0
        });
    });
}


// 创建启动过渡窗口
function createSplashWindow() {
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

    splashWindow.loadFile(path.join(__dirname, 'splash.html'))
    splashWindow.once('ready-to-show', () => {
        splashWindow.show()
    })

    return splashWindow
}

// 销毁启动过渡窗口（多窗口恢复时可能不存在）
function closeSplashWindow(splash) {
    if (splash && !splash.isDestroyed()) splash.destroy()
}

// 创建应用窗口
// options: { type: 'login'|'account'|'selector', accountId, route }
//   - login    ：手动登录窗口，新分区，登录后可被保存为正式账号
//   - account  ：账号窗口，用该账号自己的分区（Cookie 隔离）
//   - selector ：账号选择页，独立分区，不持有任何账号凭据
async function createWindow(options = {}) {
    const type = options.type === 'account' ? 'account' : 'login'
    const accountId = options.accountId || newAccountId()
    const route = options.route || (type === 'login' ? '/desktop-login' : '/auto-login')
    // 先隐藏、等页面校验通过再显示（用于「用该账号进控制台」，非管理员不留空窗）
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
    if (!appLocalIP) appLocalIP = await getLocalIP()
    const localIP = appLocalIP

    // 启动过渡窗口只在首个窗口显示
    const splashWindow = windows.size === 0 ? createSplashWindow() : null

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
            devTools: false,
            partition: partition,
            preload: path.join(__dirname, 'preload.js')
        },
        autoHideMenuBar: true,
        icon: path.join(__dirname, 'resources/icon.ico')
    })
    // 窗口标记挂到实例上，IPC 才能按窗口识别账号
    mainWindow.eimWindow = { type, accountId }

    // 主界面一律最大化铺满工作区（不是 F11 那种全屏，标题栏/任务栏都还在）
    mainWindow.maximize()

    // 密聊防截屏：按启动时保存的偏好应用（Windows/macOS 生效；Web 端不做）
    try {
        if (settingsStore.get('secretChatAntiCapture')) {
            mainWindow.setContentProtection(true)
        }
    } catch (e) { /* 平台不支持则忽略 */ }

    // preload注入检测
    const DEATH_TIMER = setTimeout(() => {
        if (PRELOAD_DEATH_COUNTER >= CONFIG.PRELOAD_MAX_ATTEMPTS) {
            cleanupAndExit(666)
        }
        PRELOAD_DEATH_COUNTER++
    }, 20000)// 20秒内未收到心跳，认为preload注入失败

    ipcMain.once('PRELOAD_HEARTBEAT', () => {
        clearTimeout(DEATH_TIMER)
    })

    // 调用远程服务器
    windows.add(mainWindow)
    mainWindow.loadURL(`https://${localIP}:5173${route}`, {
        strictSSL: false,// 允许加载不安全的证书
        allowRunningInsecureContent: true // 允许运行不安全的脚本
    })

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
    if (settingsStore.get('alwaysOnTop')) {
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
    if (!tray) createTray()

    // 窗口关闭处理
    mainWindow.on('close', async (event) => {
        if (!isQuitting) {
            event.preventDefault()

            const closeBehavior = settingsStore.get('closeBehavior')

            if (closeBehavior === 'minimize') {
                mainWindow.hide()
                return
            }

            if (closeBehavior === 'quit') {
                cleanupAndExit()
                return
            }

            // closeBehavior === 'ask'，显示确认弹框
            const isLastWindow = windows.size === 1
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
                    windows.delete(mainWindow)
                    mainWindow.destroy()
                }
            }
        }
    })

    mainWindow.on('closed', () => windows.delete(mainWindow))
    return mainWindow
}

// 桌面登录窗口全局唯一：已存在则直接复用并聚焦
function findDesktopLoginWindow() {
    for (const win of Array.from(windows)) {
        const meta = win.eimWindow
        if (meta && meta.kind === 'desktop-login' && !win.isDestroyed()) return win
    }
    return null
}

// 关闭桌面登录窗口（选中账号 / 进入主界面时调用，保证「选完即关」）
function closeDesktopLoginWindows() {
    for (const win of Array.from(windows)) {
        const meta = win.eimWindow
        if (meta && meta.kind === 'desktop-login' && !win.isDestroyed()) {
            windows.delete(win)
            win.destroy()
        }
    }
}

// 「进入控制台」校验失败：收掉隐藏窗口，把账号选择页交还给用户并告诉他原因
let lastConsoleDenial = null

function denyConsole(win, reason) {
    const accountId = win && !win.isDestroyed() && win.eimWindow ? win.eimWindow.accountId : ''
    try {
        if (win && !win.isDestroyed() && win.eimWindow && win.eimWindow.consoleGuard) {
            clearTimeout(win.eimWindow.consoleGuard)
            win.eimWindow.consoleGuard = null
        }
    } catch (e) { /* ignore */ }

    if (win && !win.isDestroyed()) {
        windows.delete(win)
        win.destroy()
    }

    lastConsoleDenial = { accountId, reason: reason || 'not-admin' }

    const selector = findDesktopLoginWindow()
    if (selector && !selector.isDestroyed()) {
        if (selector.isMinimized()) selector.restore()
        selector.show()
        selector.focus()
        selector.webContents.send('console-denied', lastConsoleDenial)
        lastConsoleDenial = null
    }
    // 没有登录窗时补一个：新页启动后会用 take-console-denial 自己把原因取走
    else {
        createDesktopLoginWindow()
    }
}

// 创建桌面登录窗口：账号列表 + 四种登录模式，Electron 端唯一的登录入口
// options.autoLoginId：启动时自动登录的目标账号，页面据此做 3 秒倒计时
async function createDesktopLoginWindow(options = {}) {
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

    if (!appLocalIP) appLocalIP = await getLocalIP()
    const localIP = appLocalIP

    // 每次都用全新的待定分区：登录成功后这个 id 直接成为账号 id，
    // Cookie 原地保留，既不与其他账号串数据，也不需要跨分区搬移凭据
    const pendingAccountId = newAccountId()

    // 登录窗高度给足注册表单（字段最多的一屏），同时不超过当前屏幕工作区
    const workArea = screen.getPrimaryDisplay().workAreaSize
    const loginHeight = Math.max(640, Math.min(820, workArea.height - 60))

    const splashWindow = windows.size === 0 ? createSplashWindow() : null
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
            devTools: false,
            partition: `persist:eim-${pendingAccountId}`,
            preload: path.join(__dirname, 'preload.js')
        },
        autoHideMenuBar: true,
        icon: path.join(__dirname, 'resources/icon.ico')
    })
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
    })
    selectorWindow.webContents.session.setCertificateVerifyProc((request, callback) => callback(0))

    // 登录成功后页面会原地跳到主界面（路由离开 /desktop-login），这时把窗口拉大铺满工作区。
    // 用最大化而非 F11 全屏：标题栏、任务栏、窗口控制按钮都保持可用
    const expandAfterLogin = (url) => {
        if (!url || url.includes('/desktop-login')) return
        try {
            if (!selectorWindow.isDestroyed() && !selectorWindow.isMaximized()) {
                selectorWindow.maximize()
            }
        } catch (e) { /* 窗口已销毁则忽略 */ }
    }
    selectorWindow.webContents.on('did-navigate-in-page', (_e, url) => expandAfterLogin(url))
    selectorWindow.webContents.on('did-navigate', (_e, url) => expandAfterLogin(url))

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

    windows.add(selectorWindow)
    selectorWindow.on('closed', () => {
        windows.delete(selectorWindow)
        // 本窗口若始终没登录、或登录了但没保存账号，它的待定分区就是垃圾数据，
        // 顺手清掉，避免用户目录里堆积无主的用户数据目录
        const stillSaved = readAccounts().accounts.some(a => a && a.id === pendingAccountId)
        if (!stillSaved) {
            session.fromPartition(`persist:eim-${pendingAccountId}`).clearStorageData({
                storages: ['localstorage', 'cookies', 'indexdb', 'shadercache', 'websql']
            }).catch(() => {})
        }
    })
    if (!tray) createTray()
    return selectorWindow
}

// 应用启动：设了「启动时自动登录」时，先亮出账号选择页做 3 秒倒计时，
// 让用户有机会取消这次自动登录；没设置就直接打开账号选择页
async function bootstrapWindows() {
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
function createTray() {
    tray = new Tray(path.join(__dirname, 'resources/icon.ico'));
    const contextMenu = Menu.buildFromTemplate([
        { label: '打开主窗口', click: () => {
            const win = Array.from(windows)[0]
            if (win) { if (win.isMinimized()) win.restore(); win.show(); win.focus() }
            else bootstrapWindows()
        } },
        { label: '切换 / 添加账号', click: () => createDesktopLoginWindow() },
        { type: 'separator' },
        {
            label: '卸载应用',
            click: async () => {
                const response = await showCustomDialog(Array.from(windows)[0], {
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
    ])

    tray.setToolTip('EIM即时通讯平台')
    tray.setContextMenu(contextMenu)
    tray.on('double-click', () => {
        const win = Array.from(windows)[0]
        if (win) { if (win.isMinimized()) win.restore(); win.show(); win.focus() }
        else bootstrapWindows()
    })

    // 点击托盘气泡通知时恢复窗口
    tray.on('balloon-click', () => {
        const win = Array.from(windows)[0]
        if (win) {
            if (!win.isVisible()) win.show()
            if (win.isMinimized()) win.restore()
            win.focus()
        }
    })
}

// 应用启动
app.whenReady().then(() => {
    // 添加进程未捕获异常处理
    process.on('uncaughtException', (error) => {
        console.error('未捕获异常:', error)
        cleanupAndExit(1)
    })

    // 添加进程未处理拒绝处理
    process.on('unhandledRejection', (reason, promise) => {
        console.error('未处理的拒绝:', promise, '原因:', reason)
        cleanupAndExit(1)
    })

    registerIPCHandlers()
    bootstrapWindows()

    // second-instance 会带上 argv，不要把它当参数传给窗口创建函数；已有窗口时只聚焦
    app.on('second-instance', () => {
        const win = Array.from(windows)[0]
        if (win && !win.isDestroyed()) {
            if (win.isMinimized()) win.restore()
            win.show()
            win.focus()
        } else {
            bootstrapWindows()
        }
    })
    app.on('activate', () => windows.size === 0 && bootstrapWindows())
    app.on('before-quit', () => {
        isQuitting = true
        // 正常退出：让 PowerShell 先执行 release_all，再关闭 stdin（进程读到 EOF 后还会兜底释放一次）
        try { inputSim.cleanup() } catch (e) { /* ignore */ }
    })
})

app.on('window-all-closed', () => {
    if (process.platform !== 'darwin' && !isPermissionDialogActive) {
        cleanupAndExit()
    }
})

if (!app.requestSingleInstanceLock()) {
    cleanupAndExit()
}