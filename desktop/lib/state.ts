'use strict'

import type { BrowserWindow, DownloadItem, Tray } from 'electron'
import type { ConsoleDenial, PendingDisplaySource, SettingsStore } from '../types/domain'

/**
 * 主进程共享状态
 *
 * 原 main.js 里这些变量散落在模块顶层，拆分后集中到这里。
 * 注意：对象 / Map / Set 直接共享引用；原始值必须通过 state.xxx 读写，
 * 不要解构后重新赋值，否则各模块看到的会是不同副本。
 */
export interface AppState {
    /** 窗口与托盘 */
    windows: Set<BrowserWindow>
    tray: Tray | null

    /** 退出控制 */
    isQuitting: boolean
    isPermissionDialogActive: boolean

    /** 设置存储（initSettingsStore 异步初始化，未初始化前为 null） */
    settingsStore: SettingsStore | null

    /** 本机 IP（启动时获取一次，头像下载与窗口加载共用） */
    appLocalIP: string

    /** getDisplayMedia 的采集源：webContents.id -> { sourceId, audio } */
    pendingDisplaySources: Map<number, PendingDisplaySource>

    /** 「进入控制台」校验失败原因 */
    lastConsoleDenial: ConsoleDenial | null

    /** 下载任务：taskId -> DownloadItem */
    downloadTasks: Map<string, DownloadItem>
}

export const state: AppState = {
    // 窗口与托盘
    windows: new Set<BrowserWindow>(),
    tray: null,

    // 退出控制
    isQuitting: false,
    isPermissionDialogActive: false,

    // 设置存储（initSettingsStore 异步初始化）
    settingsStore: null,

    // 本机 IP（启动时获取一次，头像下载与窗口加载共用）
    appLocalIP: '',

    // getDisplayMedia 的采集源：webContents.id -> { sourceId, audio }
    pendingDisplaySources: new Map<number, PendingDisplaySource>(),

    // 「进入控制台」校验失败原因
    lastConsoleDenial: null,

    // 下载任务：taskId -> DownloadItem
    downloadTasks: new Map<string, DownloadItem>(),
}
