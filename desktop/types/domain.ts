/**
 * 桌面端领域模型
 *
 * 这些形状原本散落在各模块的隐式约定里（storage.json / accounts.json /
 * settings.json 的字段、窗口标记、弹窗参数），集中定义后主进程与 preload
 * 共用同一份定义。
 */

/** userData/storage.json 的结构（缺失字段一律按默认值处理） */
export interface StorageData {
    rememberedUsername?: string
    /** '1' 表示已同意用户协议，删掉字段表示未同意 */
    agreedToTerms?: string
    permissionsGranted?: boolean
    screenCaptureGranted?: boolean
    audioCaptureGranted?: boolean
    /** 已废弃字段，启动时会清理 */
    theme?: unknown
}

/** 账号表条目：只存展示信息，不存任何凭据 */
export interface Account {
    id: string
    username: string
    nickname?: string
    /** 头像 base64 data URL */
    avatar?: string
    lastUsedAt?: number
}

/** userData/accounts.json 的结构 */
export interface AccountsFile {
    accounts: Account[]
    defaultAccountId?: string
}

/** settings.json 的结构（electron-store 的 defaults 就是这份） */
export interface Settings {
    closeBehavior: 'ask' | 'minimize' | 'quit'
    alwaysOnTop: boolean
    trayNotification: boolean
    messagePreview: boolean
    hardwareAcceleration: boolean
    /** '0' 表示不限制 */
    maxMemory: string
    downloadPath: string
    secretChatAntiCapture: boolean
}

/**
 * settingsStore 的最小接口
 * 真实实现是 electron-store，初始化失败时用内存对象兜底，
 * 两者都满足这个接口，调用方不必关心是哪一种。
 */
export interface SettingsStore {
    get<K extends keyof Settings>(key: K): Settings[K]
    set<K extends keyof Settings>(key: K, value: Settings[K]): void
    readonly store: Settings
}

/** 窗口标记：挂在 BrowserWindow.eimWindow 上，IPC 靠它识别窗口归属 */
export interface WindowMeta {
    /** login=可被提升为正式账号的登录窗；account=正式账号窗 */
    type: 'login' | 'account'
    accountId: string
    /**
     * 窗口细分用途（仅用于识别，不参与鉴权）
     * desktop-login：账号选择/登录页；console：控制台；main：已登录的主界面
     */
    kind?: 'desktop-login' | 'console' | 'main'
    /** 启动时自动登录的目标账号，页面据此倒计时 */
    autoLoginId?: string
    /** 「进入控制台」的校验超时兜底定时器 */
    consoleGuard?: ReturnType<typeof setTimeout> | null
    /** 登录窗正在使用的待定分区 */
    pendingAccountId?: string
}

/** 「进入控制台」校验失败的原因，交给账号选择页展示 */
export interface ConsoleDenial {
    accountId: string
    reason: string
}

/** 自定义弹窗参数 */
export type DialogType = 'info' | 'warning' | 'error' | 'question'

export interface DialogOptions {
    type?: DialogType
    title?: string
    message?: string
    detail?: string
    buttons?: string[]
}

/** 发给弹窗窗口的完整载荷 */
export interface DialogPayload {
    width: number
    height: number
    parent: Electron.BrowserWindow | null
    data: Required<DialogOptions>
}

/** 排队中的弹窗请求 */
export interface DialogRequest extends DialogPayload {
    /** 与 data.buttons 同源，弹窗被强制关闭时按数量决定默认返回值 */
    buttons: string[]
    resolve: (responseIndex: number) => void
}

/** getDisplayMedia 的采集源记录：webContents.id -> 记录 */
export interface PendingDisplaySource {
    sourceId: string | null
    audio: boolean
}

/** 鼠标按键，与 PowerShell 侧的字符串一致 */
export type MouseButton = 'left' | 'right' | 'middle'

/** 键盘入参：数字即物理 VK 码，字符串走 VK_MAP 名称 */
export type VkInput = number | string

/** 窗口控制动作 */
export type WindowControlAction = 'minimize' | 'maximize' | 'close' | 'hide' | 'new-window'

/** 清理内存的方式 */
export type CleanMemoryTarget =
    | 'renderer-cache'
    | 'renderer-gc'
    | 'main-gc'
    | 'reload-background'
    | 'crash-restart'
