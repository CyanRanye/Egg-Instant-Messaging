/**
 * IPC 渠道契约
 *
 * 主进程的 ipcMain.handle / ipcMain.on 与 preload 的 ipcRenderer.invoke / send
 * 都从这里取类型：渠道名写错、参数少传、返回值字段读错，在 tsc 阶段就会报错。
 *
 * 约定：
 *   InvokeMap  请求-响应型（ipcRenderer.invoke），args 为元组，result 为返回值
 *   SendMap    单向型（ipcRenderer.send），值为载荷类型
 */
import { ipcMain, type IpcMainEvent, type IpcMainInvokeEvent } from 'electron'
import type {
    Account,
    CleanMemoryTarget,
    ConsoleDenial,
    DialogOptions,
    MouseButton,
    Settings,
    StorageData,
    VkInput,
    WindowControlAction,
} from './domain'

/** 保存账号的入参（渲染端给的展示信息） */
export interface SaveAccountOptions {
    username?: string
    nickname?: string
    avatar?: string
}

export interface SaveAccountResult {
    success: boolean
    error?: string
    account?: Account
    /** 命中同名旧账号并合并时为 true */
    merged?: boolean
}

export interface GetSourcesOptions {
    types?: Array<'screen' | 'window'>
    thumbnailSize?: { width: number; height: number }
}

export interface PrepareDisplayCaptureOptions {
    sourceId?: string
    audio?: boolean
}

export interface StartRecordingOptions {
    audioSource?: string
}

export interface PermissionStatus {
    permissionsGranted: boolean
    screenCaptureGranted: boolean
    audioCaptureGranted: boolean
}

export interface RcScreenSize {
    success: boolean
    width: number
    height: number
    scaleFactor: number
    physicalWidth: number
    physicalHeight: number
    displayId?: string
    bounds?: Electron.Rectangle
    error?: string
}

/** 辅助进程眼中的物理像素信息（排查 DPI / 多屏偏移用） */
export interface PsScreenInfo {
    success?: boolean
    error?: string
    id?: number
    ok?: boolean
    dpiAwareness?: number
    primaryWidth?: number
    primaryHeight?: number
    virtualX?: number
    virtualY?: number
    virtualWidth?: number
    virtualHeight?: number
}

export interface MousePosResult {
    success: boolean
    x?: number
    y?: number
    error?: string
}

export interface DownloadResult {
    success: boolean
    taskId?: string
    filename?: string
    savePath?: string
    totalBytes?: number
    message?: string
    requireConfig?: boolean
}

export interface RecordingSaveResult {
    success: boolean
    filePath?: string
    filename?: string
    totalBytes?: number
    taskId?: string
    message?: string
    requireConfig?: boolean
}

export interface ProcessMetric {
    type: string
    pid: number
    memory: number
    cpu: number
}

export interface SystemInfo {
    cpu: number
    memory: {
        total: number
        used: number
        usagePercent: number
    }
    process: {
        rss: number
        heapUsed: number
        heapTotal: number
    }
    processes: ProcessMetric[]
}

export interface InvokeMap {
    // ---------- 登录与账号 ----------
    'store-login-data': { args: [{ username: string; rememberMe: boolean }]; result: void }
    'get-login-data': { args: []; result: StorageData }
    'store-agreed-terms': { args: [agreed: boolean]; result: void }
    'get-agreed-terms': { args: []; result: string | null }
    'get-accounts': { args: []; result: Account[] }
    'get-current-account': { args: []; result: Account | null }
    'get-default-account': { args: []; result: string }
    'set-default-account': { args: [accountId: string]; result: { success: true; accountId: string } }
    'get-auto-login': { args: []; result: string }
    'cancel-auto-login': { args: []; result: { success: true } }
    'save-account': { args: [options: SaveAccountOptions]; result: SaveAccountResult }
    'remove-account': { args: [accountId: string]; result: { success: true } }
    'launch-account': { args: [accountId: string]; result: { success: boolean; reused?: boolean; error?: string } }
    'launch-console': { args: [accountId: string]; result: { success: boolean; reused?: boolean; error?: string } }
    'enter-console-window': { args: []; result: { success: boolean } }
    'set-window-compact': { args: [compact: boolean]; result: { success: boolean; error?: string } }
    'reveal-window': { args: []; result: { success: boolean } }
    'console-denied': { args: [reason: string]; result: { success: true } }
    'take-console-denial': { args: []; result: ConsoleDenial | null }
    'back-to-selector': { args: []; result: { success: true } }
    'fetch-avatar-base64': { args: [avatarPath: string]; result: string }

    // ---------- 媒体与录屏 ----------
    'get-sources': { args: [options: GetSourcesOptions]; result: Electron.DesktopCapturerSource[] }
    'screen-capture-prepare': { args: [options: PrepareDisplayCaptureOptions]; result: { success: true } }
    'start-recording': { args: [options: StartRecordingOptions]; result: { success: true } }
    'stop-recording': { args: []; result: { success: true } }
    'recording-start': { args: []; result: { success: boolean; sessionId?: string; message?: string } }
    'recording-save': { args: [sessionId: string]; result: RecordingSaveResult }

    // ---------- 权限 ----------
    'check-audio-permission': { args: []; result: boolean }
    'get-permission-status': { args: []; result: PermissionStatus }
    'check-permission': { args: [permission: string]; result: boolean }
    'reset-permissions': { args: []; result: { success: true } }
    'request-screen-permission': { args: []; result: { success: boolean; message: string } }
    'request-audio-permission': { args: []; result: { success: boolean; message: string } }
    'request-all-permissions': { args: []; result: { success: boolean; message: string } }

    // ---------- 远程控制 ----------
    'rc-get-screen-size': { args: []; result: RcScreenSize }
    'rc-get-screen-info': { args: []; result: PsScreenInfo | null }
    'rc-get-mouse-pos': { args: []; result: MousePosResult }
    'rc-release-all': { args: []; result: { success: boolean; error?: string } }

    // ---------- 系统 / 窗口 ----------
    'uninstall-app': { args: []; result: { success: boolean; cancelled?: boolean } }
    'get-window-state': { args: []; result: { minimized: boolean; visible: boolean } }
    'set-content-protection': { args: [enabled: boolean]; result: { success: boolean; message?: string } }
    'flash-frame': { args: [flash: boolean]; result: void }
    'show-tray-notification': { args: [data: { title?: string; body?: string }]; result: void }
    'get-settings': { args: []; result: Settings }
    'get-app-version': { args: []; result: string }
    'set-settings': { args: [partial: Partial<Settings>]; result: { success: true; restartNeeded: boolean } }
    'clear-local-data': { args: []; result: { success: boolean } }
    'get-system-info': { args: []; result: SystemInfo }
    'get-cache-size': { args: []; result: { success: boolean; bytes?: number; message?: string } }
    'clean-cache': { args: []; result: { success: boolean; message: string } }
    'clean-memory': { args: [target: CleanMemoryTarget]; result: { success: boolean; message?: string; count?: number } }
    'show-custom-dialog': { args: [options: DialogOptions]; result: { response: number } }

    // ---------- 下载 ----------
    'select-download-path': { args: []; result: { success: boolean; path?: string } }
    'download-file': { args: [data: { url: string; filename: string }]; result: DownloadResult }
    'download-file-by-id': {
        args: [data: { url: string; filename: string; accessToken?: string }]
        result: DownloadResult
    }
    'download-file-from-url': { args: [data: { url: string; filename: string }]; result: DownloadResult }
    'cancel-download': { args: [taskId: string]; result: { success: boolean; message?: string } }
    'open-folder': { args: [filePath: string]; result: { success: boolean; message?: string } }
}

export interface SendMap {
    'window-control': WindowControlAction
    'open-external': string
    'recording-chunk': { sessionId: string; chunk: Uint8Array }
    'recording-abort': string
    'rc-mouse-move': { x: number; y: number }
    'rc-mouse-click': { button?: MouseButton; double?: boolean }
    'rc-mouse-down': { button?: MouseButton }
    'rc-mouse-up': { button?: MouseButton }
    'rc-mouse-scroll': { deltaY?: number; deltaX?: number; deltaMode?: number }
    'rc-key-tap': { key: VkInput; modifier?: VkInput | null }
    'rc-key-down': { key: VkInput }
    'rc-key-up': { key: VkInput }
    'rc-type-text': { text: string }
    PRELOAD_HEARTBEAT: undefined

    // ---------- 以下为「主进程 → 渲染进程」的推送渠道 ----------
    /** 弹窗窗口回包（dialog-preload 发出） */
    'custom-dialog-response': number
    /** 主进程把弹窗数据推给弹窗窗口 */
    'custom-dialog-data': Required<DialogOptions>
    'window-focused': undefined
    'download-started': { taskId: string; filename: string; totalBytes: number; savePath: string }
    'download-progress': {
        taskId: string
        state: string
        receivedBytes: number
        totalBytes: number
        speed: number
    }
    'download-done': { taskId: string; state: string; savePath: string; filename: string; totalBytes: number }
    'console-denied': ConsoleDenial
}

// ============================================================
// 主进程侧
// ============================================================

/** 类型安全的 ipcMain.handle：渠道名与参数/返回值一起校验 */
export function handle<K extends keyof InvokeMap>(
    channel: K,
    listener: (
        event: IpcMainInvokeEvent,
        ...args: InvokeMap[K]['args']
    ) => InvokeMap[K]['result'] | Promise<InvokeMap[K]['result']>,
): void {
    ipcMain.handle(channel, listener as (event: IpcMainInvokeEvent, ...args: unknown[]) => unknown)
}

/** 类型安全的 ipcMain.on：单向消息 */
export function on<K extends keyof SendMap>(
    channel: K,
    listener: (event: IpcMainEvent, payload: SendMap[K]) => void,
): void {
    ipcMain.on(channel, listener as (event: IpcMainEvent, payload: unknown) => void)
}

/** 向窗口发消息；窗口已销毁时返回 false 而不抛异常 */
export function sendToWebContents<K extends keyof SendMap>(
    contents: Electron.WebContents | null | undefined,
    channel: K,
    payload: SendMap[K],
): boolean {
    if (!contents || contents.isDestroyed()) return false
    try {
        contents.send(channel, payload)
        return true
    } catch (e) {
        return false
    }
}
