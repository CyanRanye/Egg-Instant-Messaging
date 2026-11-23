'use strict'

const { ipcMain, BrowserWindow, session, screen } = require('electron')
const state = require('./state')
const {
    readStorage, writeStorage,
    readAccounts, writeAccounts, dedupeAccounts, upsertAccount, removeAccount,
    normalizeUsername, getDefaultAccountId, setDefaultAccountId, touchAccount
} = require('./storage')
const { fetchAvatarBase64 } = require('./network')
const {
    windowMetaOfSender, createWindow, createDesktopLoginWindow,
    closeDesktopLoginWindows, denyConsole, findDesktopLoginWindow
} = require('./windows')

// 账号 / 登录 / 控制台相关 IPC
function registerAccountIPCHandlers() {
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
            const inUse = Array.from(state.windows).some(win => win.eimWindow && win.eimWindow.accountId === oldId)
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
        // 这扇窗此后就是主界面，必须摘掉 desktop-login 标记：
        // 否则托盘「切换 / 添加账号」会把它当成账号选择页，只 show() 不新开窗口（点了像没反应）
        if (meta.kind === 'desktop-login') meta.kind = 'main'
        return { success: true, account, merged: !!existing }
    })

    /** 移除账号：清账号表 + 关闭其窗口 + 清掉该分区的凭据 */
    ipcMain.handle('remove-account', async (event, accountId) => {
        removeAccount(accountId)
        const remaining = readAccounts().accounts.length

        // 关闭该账号的所有窗口
        for (const win of Array.from(state.windows)) {
            const meta = win.eimWindow
            if (meta && meta.accountId === accountId && !win.isDestroyed()) {
                state.windows.delete(win)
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
        for (const win of Array.from(state.windows)) {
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
        for (const win of Array.from(state.windows)) {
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

    /**
     * 登录态失效后的原地重登窗
     */
    ipcMain.handle('set-window-compact', (event, compact) => {
        const win = BrowserWindow.fromWebContents(event.sender)
        if (!win || win.isDestroyed()) return { success: false }
        try {
            if (compact) {
                if (win.isFullScreen()) win.setFullScreen(false)
                if (win.isMaximized()) win.unmaximize()
                const workArea = screen.getPrimaryDisplay().workAreaSize
                const loginHeight = Math.max(640, Math.min(820, workArea.height - 60))
                win.setSize(460, loginHeight)
                win.center()
            } else if (!win.isMaximized()) {
                win.maximize()
            }
        } catch (e) {
            console.error('调整窗口尺寸失败:', e)
            return { success: false, error: String(e) }
        }
        return { success: true }
    })

    /** 校验未通过：关掉隐藏窗口，回到账号列表并回传原因 */
    ipcMain.handle('console-denied', (event, reason) => {
        denyConsole(BrowserWindow.fromWebContents(event.sender), reason)
        return { success: true }
    })

    /** 页面刚打开时主动领取「上次控制台校验失败」的原因（事件推送可能早于监听注册） */
    ipcMain.handle('take-console-denial', () => {
        const denial = state.lastConsoleDenial
        state.lastConsoleDenial = null
        return denial
    })

    /** 回到桌面登录页：页面全局唯一，已存在则直接复用，再关掉当前窗口 */
    ipcMain.handle('back-to-selector', async (event) => {
        const current = BrowserWindow.fromWebContents(event.sender)
        const currentMeta = current && !current.isDestroyed() ? current.eimWindow : null
        await createDesktopLoginWindow()
        const isDesktopLogin = currentMeta && currentMeta.kind === 'desktop-login'
        if (current && !current.isDestroyed() && !isDesktopLogin) {
            state.windows.delete(current)
            current.destroy()
        }
        return { success: true }
    })

    ipcMain.handle('fetch-avatar-base64', async (event, avatarPath) => {
        return await fetchAvatarBase64(avatarPath)
    })
}

module.exports = { registerAccountIPCHandlers }
