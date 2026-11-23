'use strict'

const path = require('path')
const fs = require('fs')
const { app } = require('electron')

/**
 * 应用已保存的硬件加速和内存设置
 * 需要同步执行（在窗口创建之前），用存储文件手动读取
 */
function applyEarlySettings() {
    const settingsPath = path.join(app.getPath('userData'), 'settings.json')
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

// https 握手：强制 TLS 1.2 ~ 1.3
app.commandLine.appendSwitch('ssl-version-min', 'tls1.2')
app.commandLine.appendSwitch('ssl-version-max', 'tls1.3')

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

// 清理孤立分区时，最近 N 分钟内动过的目录不动（防止误删正在登录中的分区）
const ORPHAN_SKIP_RECENT_MS = 5 * 60 * 1000

const userDataPath = app.getPath('userData')
const storagePath = path.join(userDataPath, 'storage.json')
const accountsPath = path.join(userDataPath, 'accounts.json')

module.exports = {
    CONFIG,
    AUDIO_CAPTURE,
    ALLOWED_PERMISSIONS,
    ORPHAN_SKIP_RECENT_MS,
    userDataPath,
    storagePath,
    accountsPath
}
