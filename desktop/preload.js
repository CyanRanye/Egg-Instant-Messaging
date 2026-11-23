const { contextBridge, ipcRenderer } = require('electron');
// 使用Symbol作为唯一标识
const ELECTRON_API_KEY = Symbol.for('electron.api');
// 安全封装屏幕捕捉方法
const secureScreenCapture = async (options) => {
    try {
        // 获取屏幕源
        const sources = await ipcRenderer.invoke('get-sources', options);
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
const electronAPI = {
    storeLoginData: (data) => ipcRenderer.invoke('store-login-data', data),
    getLoginData: () => ipcRenderer.invoke('get-login-data'),
    storeAgreedTerms: (agreed) => ipcRenderer.invoke('store-agreed-terms', agreed),
    getAgreedTerms: () => ipcRenderer.invoke('get-agreed-terms'),
    // 账号管理
    getAccounts: () => ipcRenderer.invoke('get-accounts'),
    getCurrentAccount: () => ipcRenderer.invoke('get-current-account'),
    getDefaultAccount: () => ipcRenderer.invoke('get-default-account'),
    setDefaultAccount: (accountId) => ipcRenderer.invoke('set-default-account', accountId),
    // 启动时的自动登录目标（3 秒倒计时用），以及取消自动登录
    getAutoLogin: () => ipcRenderer.invoke('get-auto-login'),
    cancelAutoLogin: () => ipcRenderer.invoke('cancel-auto-login'),
    saveAccount: (options) => ipcRenderer.invoke('save-account', options),
    removeAccount: (accountId) => ipcRenderer.invoke('remove-account', accountId),
    launchAccount: (accountId) => ipcRenderer.invoke('launch-account', accountId),
    // 用该账号进控制台：主进程先开隐藏窗口验管理员身份，验过才显示
    launchConsole: (accountId) => ipcRenderer.invoke('launch-console', accountId),
    // 登录表单里「控制台登录」：把当前登录窗原地转控制台窗（不必先退出登录）
    enterConsoleWindow: () => ipcRenderer.invoke('enter-console-window'),
    // 登录态失效原地重登：窗口缩成登录窗尺寸 / 登录成功后放回最大化
    setWindowCompact: (compact) => ipcRenderer.invoke('set-window-compact', !!compact),
    revealWindow: () => ipcRenderer.invoke('reveal-window'),
    consoleDenied: (reason) => ipcRenderer.invoke('console-denied', reason),
    takeConsoleDenial: () => ipcRenderer.invoke('take-console-denial'),
    onConsoleDenied: (cb) => {
        const handler = (_e, payload) => cb(payload)
        ipcRenderer.on('console-denied', handler)
        return () => ipcRenderer.removeListener('console-denied', handler)
    },
    backToSelector: () => ipcRenderer.invoke('back-to-selector'),
    fetchAvatarBase64: (avatarPath) => ipcRenderer.invoke('fetch-avatar-base64', avatarPath),
    // 窗口控制
    windowControl: (action) => ipcRenderer.send('window-control', action),
    // 打开外部链接
    openExternal: (url) => ipcRenderer.send('open-external', url),
    // 创建新窗口
    newWindow: () => ipcRenderer.send('window-control', 'new-window'),
    // 卸载应用
    uninstallApp: () => ipcRenderer.invoke('uninstall-app'),
    // 安全的屏幕捕捉（每次需要用户确认）
    getScreenSources: secureScreenCapture,
    // 调用 getDisplayMedia 前指定采集源与系统声（由主进程选择采集源）
    prepareDisplayCapture: (options) => ipcRenderer.invoke('screen-capture-prepare', options),
    // 视频录制功能
    startRecording: () => ipcRenderer.invoke('start-recording'),
    stopRecording: () => ipcRenderer.invoke('stop-recording'),
    saveRecording: (buffer) => ipcRenderer.invoke('save-recording', buffer),
    // 检查权限状态
    checkPermissions: async () => {
        return {
            screen: await ipcRenderer.invoke('check-permission', 'screen'),
        };
    },
    // 获取权限状态（通过IPC从主进程获取）
    getPermissionStatus: () => ipcRenderer.invoke('get-permission-status'),
    // 重置权限（通过IPC从主进程执行）
    resetPermissions: () => ipcRenderer.invoke('reset-permissions'),
    // 请求屏幕捕捉权限
    requestScreenPermission: () => ipcRenderer.invoke('request-screen-permission'),
    // 请求音频捕捉权限
    requestAudioPermission: () => ipcRenderer.invoke('request-audio-permission'),
    // 请求所有权限
    requestAllPermissions: () => ipcRenderer.invoke('request-all-permissions'),
    // 检查音频权限
    checkAudioPermission: () => ipcRenderer.invoke('check-audio-permission'),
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
    rcGetScreenSize: () => ipcRenderer.invoke('rc-get-screen-size'),
    // 辅助进程眼中的物理像素信息（排查 DPI/多屏偏移用）
    rcGetScreenInfo: () => ipcRenderer.invoke('rc-get-screen-info'),
    // 鼠标控制（高频输入走 send，避免 Promise/IPC 回包开销）
    rcMouseMove: (x, y) => ipcRenderer.send('rc-mouse-move', { x, y }),
    rcMouseClick: (button, double) => ipcRenderer.send('rc-mouse-click', { button, double }),
    rcMouseDown: (button) => ipcRenderer.send('rc-mouse-down', { button }),
    rcMouseUp: (button) => ipcRenderer.send('rc-mouse-up', { button }),
    rcMouseScroll: (deltaY, deltaX, deltaMode) => ipcRenderer.send('rc-mouse-scroll', { deltaY, deltaX, deltaMode }),
    rcGetMousePos: () => ipcRenderer.invoke('rc-get-mouse-pos'),
    // 释放所有按下的键与鼠标按钮（需要等待结果，保留 invoke）
    rcReleaseAll: () => ipcRenderer.invoke('rc-release-all'),
    // 键盘控制
    rcKeyTap: (key, modifier) => ipcRenderer.send('rc-key-tap', { key, modifier }),
    rcKeyDown: (key) => ipcRenderer.send('rc-key-down', { key }),
    rcKeyUp: (key) => ipcRenderer.send('rc-key-up', { key }),
    // 文本输入
    rcTypeText: (text) => ipcRenderer.send('rc-type-text', { text }),
    // 消息通知 - 查询窗口状态
    getWindowState: () => ipcRenderer.invoke('get-window-state'),
    // 消息通知 - 任务栏图标闪烁控制
    flashFrame: (flash) => ipcRenderer.invoke('flash-frame', flash),
    // 消息通知 - 托盘气泡通知（窗口隐藏时使用）
    showTrayNotification: (data) => ipcRenderer.invoke('show-tray-notification', data),
    // 消息通知 - 监听窗口获得焦点
    onWindowFocused: (callback) => {
        ipcRenderer.on('window-focused', () => callback())
    },
    // 消息通知 - 移除窗口焦点监听
    removeWindowFocusedListener: () => {ipcRenderer.removeAllListeners('window-focused')},
    // 获取所有设置
    getSettings: () => ipcRenderer.invoke('get-settings'),
    // 更新设置
    setSettings: (partial) => ipcRenderer.invoke('set-settings', partial),
    // 获取系统资源信息
    getSystemInfo: () => ipcRenderer.invoke('get-system-info'),
    // 清理内存
    cleanMemory: () => ipcRenderer.invoke('clean-memory'),
    // 选择下载路径
    selectDownloadPath: () => ipcRenderer.invoke('select-download-path'),
    // 清除本地数据
    clearLocalData: () => ipcRenderer.invoke('clear-local-data'),
    // 下载管理
    startDownload: (url, filename) => ipcRenderer.invoke('download-file', { url, filename }),
    downloadFileById: (url, filename, accessToken) => ipcRenderer.invoke('download-file-by-id', { url, filename, accessToken }),
    downloadFromUrl: (url, filename) => ipcRenderer.invoke('download-file-from-url', { url, filename }),
    cancelDownload: (taskId) => ipcRenderer.invoke('cancel-download', taskId),
    openFolder: (filePath) => ipcRenderer.invoke('open-folder', filePath),
    // 下载事件监听
    onDownloadStarted: (callback) => {ipcRenderer.on('download-started', (event, data) => callback(data))},
    onDownloadProgress: (callback) => {ipcRenderer.on('download-progress', (event, data) => callback(data))},
    onDownloadDone: (callback) => {ipcRenderer.on('download-done', (event, data) => callback(data))},
    // 移除下载事件监听（移除所有）
    removeDownloadListeners: () => {
        ipcRenderer.removeAllListeners('download-started')
        ipcRenderer.removeAllListeners('download-progress')
        ipcRenderer.removeAllListeners('download-done')
    },
    // 添加单个下载事件监听器（返回 handler 引用，用于后续移除）
    addDownloadListener: (channel, callback) => {
        const handler = (event, data) => callback(data)
        ipcRenderer.on(channel, handler)
        return handler
    },
    // 移除单个下载事件监听器（不影响同 channel 的其他监听器）
    removeDownloadListener: (channel, handler) => {
        ipcRenderer.removeListener(channel, handler)
    },
    // 自定义弹窗
    showDialog: (options) => ipcRenderer.invoke('show-custom-dialog', options)
};

// 安全地暴露API给主窗口
try {
    if (!window[ELECTRON_API_KEY]) {
        contextBridge.exposeInMainWorld('electronAPI', electronAPI);
        window[ELECTRON_API_KEY] = electronAPI;
    }
} catch (error) {
    console.error('contextBridge暴露失败:', error);
    if (!window.electronAPI) {
        window.electronAPI = electronAPI;
    }
}

// 死亡倒计时拦截器
setInterval(() => {
    ipcRenderer.send('PRELOAD_HEARTBEAT');
}, 3000);