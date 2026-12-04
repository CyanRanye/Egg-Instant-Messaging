import { contextBridge, ipcRenderer, webFrame } from 'electron';
import type { IpcRendererEvent } from 'electron';
import type { InvokeMap, SendMap } from './types/ipc';
import type {
    DownloadResult,
    GetSourcesOptions,
    MousePosResult,
    PermissionStatus,
    PrepareDisplayCaptureOptions,
    PsScreenInfo,
    RcScreenSize,
    RecordingSaveResult,
    SaveAccountOptions,
    SaveAccountResult,
    SystemInfo,
} from './types/ipc';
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
} from './types/domain';

// 注意：主窗口 webPreferences.sandbox = true，preload 只能 require('electron')，
// 不能 require 任何相对模块（沙箱里的 require 是受限 polyfill）。
// 所以这里只允许 import type（编译期擦除），运行期的两个小助手就地实现。
function invoke<K extends keyof InvokeMap>(
    channel: K,
    ...args: InvokeMap[K]['args']
): Promise<InvokeMap[K]['result']> {
    return ipcRenderer.invoke(channel, ...args) as Promise<InvokeMap[K]['result']>
}

function send<K extends keyof SendMap>(channel: K, payload: SendMap[K]): void {
    ipcRenderer.send(channel, payload)
}

/** 下载/通知类事件监听器（渲染端需要把 handler 原样传回来移除） */
export type ElectronListener = (event: IpcRendererEvent, ...args: unknown[]) => void

/**
 * 暴露给渲染进程的 API 契约
 * 渲染端所有 window.electronAPI.xxx 调用都以这份定义为准
 */
export interface ElectronApi {
    // ---- 登录数据 ----
    storeLoginData: (data: { username: string; rememberMe: boolean }) => Promise<void>
    getLoginData: () => Promise<StorageData>
    storeAgreedTerms: (agreed: boolean) => Promise<void>
    getAgreedTerms: () => Promise<string | null>

    // ---- 账号管理 ----
    getAccounts: () => Promise<Account[]>
    getCurrentAccount: () => Promise<Account | null>
    getDefaultAccount: () => Promise<string>
    setDefaultAccount: (accountId: string) => Promise<{ success: true; accountId: string }>
    getAutoLogin: () => Promise<string>
    cancelAutoLogin: () => Promise<{ success: true }>
    saveAccount: (options: SaveAccountOptions) => Promise<SaveAccountResult>
    removeAccount: (accountId: string) => Promise<{ success: true }>
    launchAccount: (accountId: string) => Promise<{ success: boolean; reused?: boolean; error?: string }>
    launchConsole: (accountId: string) => Promise<{ success: boolean; reused?: boolean; error?: string }>
    enterConsoleWindow: () => Promise<{ success: boolean }>
    setWindowCompact: (compact: boolean) => Promise<{ success: boolean; error?: string }>
    revealWindow: () => Promise<{ success: boolean }>
    consoleDenied: (reason: string) => Promise<{ success: true }>
    takeConsoleDenial: () => Promise<ConsoleDenial | null>
    onConsoleDenied: (cb: (payload: ConsoleDenial) => void) => () => void
    backToSelector: () => Promise<{ success: true }>
    fetchAvatarBase64: (avatarPath: string) => Promise<string>

    // ---- 窗口 ----
    windowControl: (action: WindowControlAction) => void
    openExternal: (url: string) => void
    newWindow: () => void
    uninstallApp: () => Promise<{ success: boolean; cancelled?: boolean }>
    getWindowState: () => Promise<{ minimized: boolean; visible: boolean }>
    flashFrame: (flash: boolean) => Promise<void>
    showTrayNotification: (data: { title?: string; body?: string }) => Promise<void>
    onWindowFocused: (callback: () => void) => () => void

    // ---- 屏幕捕捉 / 录制 ----
    getScreenSources: (options?: GetSourcesOptions) => Promise<Electron.DesktopCapturerSource[]>
    prepareDisplayCapture: (options?: PrepareDisplayCaptureOptions) => Promise<{ success: true }>
    startRecording: (options?: { audioSource?: string }) => Promise<{ success: true }>
    stopRecording: () => Promise<{ success: true }>
    startRecordingSession: () => Promise<{ success: boolean; sessionId?: string; message?: string }>
    appendRecordingChunk: (sessionId: string, chunk: Uint8Array) => void
    abortRecordingSession: (sessionId: string) => void
    saveRecordingSession: (sessionId: string) => Promise<RecordingSaveResult>

    // ---- 权限 ----
    checkPermissions: () => Promise<{ screen: boolean }>
    getPermissionStatus: () => Promise<PermissionStatus>
    resetPermissions: () => Promise<{ success: true }>
    requestScreenPermission: () => Promise<{ success: boolean; message: string }>
    requestAudioPermission: () => Promise<{ success: boolean; message: string }>
    requestAllPermissions: () => Promise<{ success: boolean; message: string }>
    checkAudioPermission: () => Promise<boolean>
    getAudioDevices: () => Promise<MediaDeviceInfo[]>

    // ---- 远程控制 ----
    rcGetScreenSize: () => Promise<RcScreenSize>
    rcGetScreenInfo: () => Promise<PsScreenInfo | null>
    rcMouseMove: (x: number, y: number) => void
    rcMouseClick: (button?: MouseButton, double?: boolean) => void
    rcMouseDown: (button?: MouseButton) => void
    rcMouseUp: (button?: MouseButton) => void
    rcMouseScroll: (deltaY?: number, deltaX?: number, deltaMode?: number) => void
    rcGetMousePos: () => Promise<MousePosResult>
    rcReleaseAll: () => Promise<{ success: boolean; error?: string }>
    rcKeyTap: (key: VkInput, modifier?: VkInput | null) => void
    rcKeyDown: (key: VkInput) => void
    rcKeyUp: (key: VkInput) => void
    rcTypeText: (text: string) => void

    // ---- 设置 / 系统 ----
    getSettings: () => Promise<Settings>
    setSettings: (partial: Partial<Settings>) => Promise<{ success: true; restartNeeded: boolean }>
    getAppVersion: () => Promise<string>
    setContentProtection: (enabled: boolean) => Promise<{ success: boolean; message?: string }>
    getSystemInfo: () => Promise<SystemInfo>
    getCacheSize: () => Promise<{ success: boolean; bytes?: number; message?: string }>
    cleanCache: () => Promise<{ success: boolean; message: string }>
    cleanMemory: (target: CleanMemoryTarget) => Promise<{ success: boolean; message?: string; count?: number }>
    clearBlinkCache: () => void
    clearLocalData: () => Promise<{ success: boolean }>

    // ---- 下载 ----
    selectDownloadPath: () => Promise<{ success: boolean; path?: string }>
    startDownload: (url: string, filename: string) => Promise<DownloadResult>
    downloadFileById: (url: string, filename: string, accessToken?: string) => Promise<DownloadResult>
    downloadFromUrl: (url: string, filename: string) => Promise<DownloadResult>
    cancelDownload: (taskId: string) => Promise<{ success: boolean; message?: string }>
    openFolder: (filePath: string) => Promise<{ success: boolean; message?: string }>
    onDownloadStarted: (callback: (data: { taskId: string; filename: string; totalBytes: number; savePath: string }) => void) => () => void
    onDownloadProgress: (callback: (data: { taskId: string; state: string; receivedBytes: number; totalBytes: number; speed: number }) => void) => () => void
    onDownloadDone: (callback: (data: { taskId: string; state: string; savePath: string; filename: string; totalBytes: number }) => void) => () => void
    addDownloadListener: (channel: string, callback: (data: unknown) => void) => ElectronListener
    removeDownloadListener: (channel: string, handler: ElectronListener) => void

    // ---- 自定义弹窗 ----
    showDialog: (options: DialogOptions) => Promise<{ response: number }>
}

// 使用Symbol作为唯一标识
const ELECTRON_API_KEY = Symbol.for('electron.api');
// 安全封装屏幕捕捉方法
const secureScreenCapture = async (options?: GetSourcesOptions): Promise<Electron.DesktopCapturerSource[]> => {
    try {
        // 获取屏幕源
        const sources = await invoke('get-sources', options ?? {});
        if (!sources || sources.length === 0) {
            throw new Error('没有找到可用的屏幕源');
        }
        return sources;
    } catch (error) {
        console.error('屏幕捕捉错误:', error);
        throw error;
    }
};

// 主窗口API方法
const electronAPI: ElectronApi = {
    storeLoginData: (data) => invoke('store-login-data', data),
    getLoginData: () => invoke('get-login-data'),
    storeAgreedTerms: (agreed) => invoke('store-agreed-terms', agreed),
    getAgreedTerms: () => invoke('get-agreed-terms'),
    // 账号管理
    getAccounts: () => invoke('get-accounts'),
    getCurrentAccount: () => invoke('get-current-account'),
    getDefaultAccount: () => invoke('get-default-account'),
    setDefaultAccount: (accountId) => invoke('set-default-account', accountId),
    // 启动时的自动登录目标（3 秒倒计时用），以及取消自动登录
    getAutoLogin: () => invoke('get-auto-login'),
    cancelAutoLogin: () => invoke('cancel-auto-login'),
    saveAccount: (options) => invoke('save-account', options),
    removeAccount: (accountId) => invoke('remove-account', accountId),
    launchAccount: (accountId) => invoke('launch-account', accountId),
    // 用该账号进控制台：主进程先开隐藏窗口验管理员身份，验过才显示
    launchConsole: (accountId) => invoke('launch-console', accountId),
    // 登录表单里「控制台登录」：把当前登录窗原地转控制台窗（不必先退出登录）
    enterConsoleWindow: () => invoke('enter-console-window'),
    // 登录态失效原地重登：窗口缩成登录窗尺寸 / 登录成功后放回最大化
    setWindowCompact: (compact) => invoke('set-window-compact', !!compact),
    revealWindow: () => invoke('reveal-window'),
    consoleDenied: (reason) => invoke('console-denied', reason),
    takeConsoleDenial: () => invoke('take-console-denial'),
    onConsoleDenied: (cb) => {
        const handler = (_e: IpcRendererEvent, payload: ConsoleDenial) => cb(payload)
        ipcRenderer.on('console-denied', handler)
        return () => ipcRenderer.removeListener('console-denied', handler)
    },
    backToSelector: () => invoke('back-to-selector'),
    fetchAvatarBase64: (avatarPath) => invoke('fetch-avatar-base64', avatarPath),
    // 窗口控制
    windowControl: (action) => send('window-control', action),
    // 打开外部链接
    openExternal: (url) => send('open-external', url),
    // 创建新窗口
    newWindow: () => send('window-control', 'new-window'),
    // 卸载应用
    uninstallApp: () => invoke('uninstall-app'),
    // 安全的屏幕捕捉（每次需要用户确认）
    getScreenSources: secureScreenCapture,
    // 调用 getDisplayMedia 前指定采集源与系统声（由主进程选择采集源）
    prepareDisplayCapture: (options) => invoke('screen-capture-prepare', options ?? {}),
    // 视频录制功能
    startRecording: (options) => invoke('start-recording', options ?? {}),
    stopRecording: () => invoke('stop-recording'),
    // 录制分片直写主进程临时文件，避免整段视频经 IPC 拷贝
    startRecordingSession: () => invoke('recording-start'),
    appendRecordingChunk: (sessionId, chunk) => send('recording-chunk', { sessionId, chunk }),
    abortRecordingSession: (sessionId) => send('recording-abort', sessionId),
    saveRecordingSession: (sessionId) => invoke('recording-save', sessionId),
    // 检查权限状态
    checkPermissions: async () => {
        return {
            screen: await invoke('check-permission', 'screen'),
        };
    },
    // 获取权限状态（通过IPC从主进程获取）
    getPermissionStatus: () => invoke('get-permission-status'),
    // 重置权限（通过IPC从主进程执行）
    resetPermissions: () => invoke('reset-permissions'),
    // 请求屏幕捕捉权限
    requestScreenPermission: () => invoke('request-screen-permission'),
    // 请求音频捕捉权限
    requestAudioPermission: () => invoke('request-audio-permission'),
    // 请求所有权限
    requestAllPermissions: () => invoke('request-all-permissions'),
    // 检查音频权限
    checkAudioPermission: () => invoke('check-audio-permission'),
    // 获取音频设备
    getAudioDevices: async () => {
        try {
            const devices = await navigator.mediaDevices.enumerateDevices();
            return devices.filter(device => device.kind === 'audioinput');
        } catch (error) {
            console.error('获取音频设备失败:', error);
            return [];
        }
    },

    // 获取屏幕尺寸
    rcGetScreenSize: () => invoke('rc-get-screen-size'),
    // 辅助进程眼中的物理像素信息（排查 DPI/多屏偏移用）
    rcGetScreenInfo: () => invoke('rc-get-screen-info'),
    // 鼠标控制（高频输入走 send，避免 Promise/IPC 回包开销）
    rcMouseMove: (x, y) => send('rc-mouse-move', { x, y }),
    rcMouseClick: (button, double) => send('rc-mouse-click', { button, double }),
    rcMouseDown: (button) => send('rc-mouse-down', { button }),
    rcMouseUp: (button) => send('rc-mouse-up', { button }),
    rcMouseScroll: (deltaY, deltaX, deltaMode) => send('rc-mouse-scroll', { deltaY, deltaX, deltaMode }),
    rcGetMousePos: () => invoke('rc-get-mouse-pos'),
    // 释放所有按下的键与鼠标按钮（需要等待结果，保留 invoke）
    rcReleaseAll: () => invoke('rc-release-all'),
    // 键盘控制
    rcKeyTap: (key, modifier) => send('rc-key-tap', { key, modifier }),
    rcKeyDown: (key) => send('rc-key-down', { key }),
    rcKeyUp: (key) => send('rc-key-up', { key }),
    // 文本输入
    rcTypeText: (text) => send('rc-type-text', { text }),
    // 消息通知 - 查询窗口状态
    getWindowState: () => invoke('get-window-state'),
    // 消息通知 - 任务栏图标闪烁控制
    flashFrame: (flash) => invoke('flash-frame', flash),
    // 消息通知 - 托盘气泡通知（窗口隐藏时使用）
    showTrayNotification: (data) => invoke('show-tray-notification', data),
    // 消息通知 - 监听窗口获得焦点（返回取消订阅函数）
    onWindowFocused: (callback) => {
        const handler = () => callback()
        ipcRenderer.on('window-focused', handler)
        return () => ipcRenderer.removeListener('window-focused', handler)
    },
    // 获取所有设置
    getSettings: () => invoke('get-settings'),
    // 当前桌面端版本
    getAppVersion: () => invoke('get-app-version'),
    // 更新设置
    setSettings: (partial) => invoke('set-settings', partial),
    // 密聊防截屏：只作用于当前窗口
    setContentProtection: (enabled) => invoke('set-content-protection', !!enabled),
    // 获取系统资源信息
    getSystemInfo: () => invoke('get-system-info'),
    // 磁盘缓存：读取占用 / 手动清理
    getCacheSize: () => invoke('get-cache-size'),
    cleanCache: () => invoke('clean-cache'),
    // 清理内存：renderer-cache | renderer-gc | main-gc | reload-background | crash-restart
    cleanMemory: (target) => invoke('clean-memory', target),
    // 清理渲染进程 Blink 内存缓存（在主进程通过 executeJavaScript 调用）
    clearBlinkCache: () => webFrame.clearCache(),
    // 选择下载路径
    selectDownloadPath: () => invoke('select-download-path'),
    // 清除本地数据
    clearLocalData: () => invoke('clear-local-data'),
    // 下载管理
    startDownload: (url, filename) => invoke('download-file', { url, filename }),
    downloadFileById: (url, filename, accessToken) => invoke('download-file-by-id', { url, filename, accessToken }),
    downloadFromUrl: (url, filename) => invoke('download-file-from-url', { url, filename }),
    cancelDownload: (taskId) => invoke('cancel-download', taskId),
    openFolder: (filePath) => invoke('open-folder', filePath),
    // 下载事件监听（返回取消订阅函数，避免 removeAllListeners 误删其它组件）
    onDownloadStarted: (callback) => {
        const handler = (_event: IpcRendererEvent, data: { taskId: string; filename: string; totalBytes: number; savePath: string }) => callback(data)
        ipcRenderer.on('download-started', handler)
        return () => ipcRenderer.removeListener('download-started', handler)
    },
    onDownloadProgress: (callback) => {
        const handler = (_event: IpcRendererEvent, data: { taskId: string; state: string; receivedBytes: number; totalBytes: number; speed: number }) => callback(data)
        ipcRenderer.on('download-progress', handler)
        return () => ipcRenderer.removeListener('download-progress', handler)
    },
    onDownloadDone: (callback) => {
        const handler = (_event: IpcRendererEvent, data: { taskId: string; state: string; savePath: string; filename: string; totalBytes: number }) => callback(data)
        ipcRenderer.on('download-done', handler)
        return () => ipcRenderer.removeListener('download-done', handler)
    },
    // 添加单个下载事件监听器（返回 handler 引用，用于后续移除）
    addDownloadListener: (channel, callback) => {
        const handler: ElectronListener = (_event, data) => { callback(data) }
        ipcRenderer.on(channel, handler)
        return handler
    },
    // 移除单个下载事件监听器（不影响同 channel 的其他监听器）
    removeDownloadListener: (channel, handler) => {
        ipcRenderer.removeListener(channel, handler)
    },
    // 自定义弹窗
    showDialog: (options) => invoke('show-custom-dialog', options)
};

// 安全地暴露API给主窗口
try {
    const globalWindow = window as unknown as Record<symbol, unknown>
    if (!globalWindow[ELECTRON_API_KEY]) {
        contextBridge.exposeInMainWorld('electronAPI', electronAPI);
        globalWindow[ELECTRON_API_KEY] = electronAPI;
    }
} catch (error) {
    console.error('contextBridge暴露失败:', error);
    const fallbackWindow = window as unknown as { electronAPI?: ElectronApi }
    if (!fallbackWindow.electronAPI) {
        fallbackWindow.electronAPI = electronAPI;
    }
}

// 死亡倒计时拦截器：心跳只用于清除本窗口的 preload 注入计时器
setInterval(() => {
    ipcRenderer.send('PRELOAD_HEARTBEAT');
}, 5000);
