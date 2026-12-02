'use strict'

/**
 * EIM 桌面端主进程入口
 *
 *   config.js          启动配置、常量、路径
 *   state.js           跨模块共享状态
 *   storage.js         本地存储与账号表
 *   dialog.js          自定义弹窗
 *   network.js         本机 IP / 头像下载
 *   permissions.js     会话权限与授权 IPC
 *   lifecycle.js       退出清理
 *   windows.js         窗口、托盘、启动流程
 *   media.js           屏幕捕捉 IPC
 *   downloads.js       下载与录制 IPC
 *   remote-control.js  远程控制（rc-*）IPC
 *   ipc-accounts.js    账号 / 登录 / 控制台 IPC
 *   ipc-system.js      系统 / 窗口 / 设置 IPC
 *
 */

const { app } = require('electron')

/**
 * 给桌面客户端打一个可识别的 UA 标记。
 *
 * 服务端做登录设备描述时，UA 里只有 Windows + Chrome 的话，异地登录提醒会
 * 写成「Windows · Chrome」，和普通网页登录完全分不清。Electron 自身虽然会带
 * Electron/<ver>，但不少中间层会把它裁掉，这里显式补一个 EIMPC/<ver>。
 * 后端 summarizeDevice() 优先匹配该标记并展示为「EIM PC 客户端」。
 */
try {
    const pkg = require('./package.json')
    app.userAgentFallback = `${app.userAgentFallback} EIMPC/${pkg.version}`
} catch (e) {
    console.error('设置客户端 UA 标记失败:', e)
}

// 加载配置模块时会同步应用硬件加速 / 内存设置与 TLS 开关
require('./lib/config')

const state = require('./lib/state')
const inputSim = require('./lib/input')
const { pruneOrphanPartitions } = require('./lib/storage')
const { cleanupAndExit } = require('./lib/lifecycle')
const { bootstrapWindows, findPrimaryWindow } = require('./lib/windows')
const { registerPermissionIPCHandlers } = require('./lib/permissions')
const { registerMediaIPCHandlers } = require('./lib/media')
const { registerDownloadIPCHandlers } = require('./lib/downloads')
const { registerRemoteControlIPCHandlers } = require('./lib/remote-control')
const { registerAccountIPCHandlers } = require('./lib/ipc-accounts')
const { registerSystemIPCHandlers } = require('./lib/ipc-system')
const { applyAppSecurity } = require('./lib/security')

app.whenReady().then(() => {
    // 生产模式去掉默认应用菜单（含开发者工具 / 重新加载等加速键）
    applyAppSecurity()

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

    registerPermissionIPCHandlers()
    registerMediaIPCHandlers()
    registerDownloadIPCHandlers()
    registerRemoteControlIPCHandlers()
    registerAccountIPCHandlers()
    registerSystemIPCHandlers()
    bootstrapWindows()

    // 启动后再清理孤立分区：不拖慢窗口创建，此时在用分区已登记在窗口标记里
    setTimeout(() => pruneOrphanPartitions(), 5000)

    // second-instance 会带上 argv，不要把它当参数传给窗口创建函数；已有窗口时只聚焦
    app.on('second-instance', () => {
        const win = findPrimaryWindow()
        if (win && !win.isDestroyed()) {
            if (win.isMinimized()) win.restore()
            win.show()
            win.focus()
        } else {
            bootstrapWindows()
        }
    })
    app.on('activate', () => state.windows.size === 0 && bootstrapWindows())
    app.on('before-quit', () => {
        state.isQuitting = true
        // 正常退出：让 PowerShell 先执行 release_all，再关闭 stdin（进程读到 EOF 后还会兜底释放一次）
        try { inputSim.cleanup() } catch (e) { /* ignore */ }
    })
})

app.on('window-all-closed', () => {
    if (process.platform !== 'darwin' && !state.isPermissionDialogActive) {
        cleanupAndExit()
    }
})

if (!app.requestSingleInstanceLock()) {
    cleanupAndExit()
}
