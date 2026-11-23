'use strict'

const { app } = require('electron')
const state = require('./state')
const inputSim = require('./input')

// 清理资源并退出应用
function cleanupAndExit(exitCode = 0) {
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

module.exports = { cleanupAndExit }
