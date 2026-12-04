'use strict'

import { app } from 'electron'
import { state } from './state'
import inputSim from './input'

// 清理资源并退出应用
export function cleanupAndExit(exitCode = 0): void {
    state.isQuitting = true

    // 退出前释放远端注入的按键/鼠标（否则进程退出后会留下按下的 Ctrl、左键等）
    try { inputSim.cleanup() } catch (e) { /* ignore */ }

    // 关闭所有窗口
    state.windows.forEach(window => {
        window.destroy()
    })
    state.windows.clear()

    // 退出应用
    app.exit(exitCode)
}
