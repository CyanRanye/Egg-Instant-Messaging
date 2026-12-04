'use strict'

import fs from 'node:fs'
import path from 'node:path'
import { app } from 'electron'

/**
 * 应用已保存的硬件加速和内存设置
 * 需要同步执行（在窗口创建之前），用存储文件手动读取
 */
function applyEarlySettings(): void {
    const settingsPath = path.join(app.getPath('userData'), 'settings.json')
    try {
        const data = fs.readFileSync(settingsPath, 'utf-8')
        const settings = JSON.parse(data) as { hardwareAcceleration?: boolean; maxMemory?: string }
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

export const CONFIG = {
    PRELOAD_MAX_ATTEMPTS: 3,    // preload最大重试次数
    SCREEN_CAPTURE: {           // 屏幕捕捉配置
        ENABLED: true           // 是否启用屏幕捕捉
    },
    SERVER_CONNECT_TIMEOUT: 30000 // 远程服务器连接超时（毫秒）
}

// 屏幕/窗口/标签采集统一以 display-capture 权限上报
export const ALLOWED_PERMISSIONS: string[] = [
    'media', 'display-capture', 'geolocation', 'notifications',
    'midiSysex', 'pointerLock', 'fullscreen', 'openExternal'
]

// 清理孤立分区时，最近 N 分钟内动过的目录不动（防止误删正在登录中的分区）
export const ORPHAN_SKIP_RECENT_MS = 5 * 60 * 1000

export const userDataPath = app.getPath('userData')
export const storagePath = path.join(userDataPath, 'storage.json')
export const accountsPath = path.join(userDataPath, 'accounts.json')

/**
 * 清理分区登录态时要清的存储类型
 *
 * 'websql' 已从 Electron 45 的类型定义里移除（WebSQL 被移除），但原实现一直带着它、
 * 运行时被忽略；这里保留原始取值以保持行为不变，只对类型做断言。
 */
export const CLEAR_STORAGES = [
    'localstorage', 'cookies', 'indexdb', 'shadercache', 'websql'
] as unknown as Electron.ClearStorageDataOptions['storages']
