/**
 * EIM 桌面端主进程入口
 *
 *   config.ts          启动配置、常量、路径
 *   state.ts           跨模块共享状态
 *   storage.ts         本地存储与账号表
 *   dialog.ts          自定义弹窗
 *   network.ts         本机 IP / 头像下载
 *   permissions.ts     会话权限与授权 IPC
 *   lifecycle.ts       退出清理
 *   windows.ts         窗口、托盘、启动流程
 *   media.ts           屏幕捕捉 IPC
 *   downloads.ts       下载与录制 IPC
 *   remote-control.ts  远程控制（rc-*）IPC
 *   ipc-accounts.ts    账号 / 登录 / 控制台 IPC
 *   ipc-system.ts      系统 / 窗口 / 设置 IPC
 *
 */

import { app } from 'electron'

/**
 * 给桌面客户端打一个可识别的 UA 标记。
 * 版本号取 app.getVersion()（读的就是 package.json 的 version），
 * 编译产物移到 dist-electron 后不必再去算 package.json 的相对路径。
 */
try {
    app.userAgentFallback = `${app.userAgentFallback} EIMPC/${app.getVersion()}`
} catch (e) {
    console.error('设置客户端 UA 标记失败:', e)
}

// 加载配置模块时会同步应用硬件加速 / 内存设置与 TLS 开关
import './lib/config'

import { state } from './lib/state'
import inputSim from './lib/input'
import { pruneOrphanPartitions } from './lib/storage'
import { cleanupAndExit } from './lib/lifecycle'
import { bootstrapWindows, findPrimaryWindow } from './lib/windows'
import { registerPermissionIPCHandlers } from './lib/permissions'
import { registerMediaIPCHandlers } from './lib/media'
import { registerDownloadIPCHandlers } from './lib/downloads'
import { registerRemoteControlIPCHandlers } from './lib/remote-control'
import { registerAccountIPCHandlers } from './lib/ipc-accounts'
import { registerSystemIPCHandlers } from './lib/ipc-system'
import { applyAppSecurity } from './lib/security'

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
