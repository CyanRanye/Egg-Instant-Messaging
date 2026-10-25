/**
 * 应用生命周期桥
 * ------------------------------------------------------------
 * 解决的问题：
 *   Android WebView 切到后台后，页面里的 setInterval/setTimeout
 *   会被系统冻结（省电策略），切回前台也不会自动补上中间那段。
 *
 *   本项目的心跳是 30 秒一次、服务端 Redis TTL 只有 150 秒。
 *   也就是说：APP 息屏或切后台超过 2.5 分钟再回来，
 *   user:online:{用户名} 这个键已经过期消失，
 *   紧接着 validateDevice 会返回 false，
 *   用户就看到「你的账号在其他设备登录」——但其实根本没有。
 *
 * 方案：
 *   原生层在 onResume 时通过 evaluateJavascript 通知页面，
 *   页面立即补一次心跳，并重置所有后台定时器。
 *   JS 侧用 visibilitychange 兜底（部分机型 WebView 会触发）。
 *
 * 约定：
 *   原生调用 window.__EIM_NATIVE__.notifyForeground()
 *   原生调用 window.__EIM_NATIVE__.notifyBackground()
 */

import { isAndroidApp } from './env.js'

/** 前台恢复回调集合 */
const foregroundHandlers = new Set()

/** 后台切换回调集合 */
const backgroundHandlers = new Set()

let bridgeInstalled = false
let lastForegroundAt = 0

/* ============================================================
 * 权限管理桥（APP 端）
 * ------------------------------------------------------------
 * Electron 端的权限管理依赖系统 API；APP 端则需要请求真实的
 * 安卓运行时权限。前端经 prompt 桥与原生单向约定如下：
 *   query  : prompt('EIM_PERM:q:KEY1,KEY2,...') → 原生回填当前授权状态 JSON
 *   request: prompt('EIM_PERM:r:KEY1,KEY2,...') → 原生拉起系统授权弹窗
 * 授权结果由原生 initJsPrompt 后经
 *   window.__EIM_NATIVE__.onPermissionsResult(statusJson) 推回。
 * ============================================================ */

const PREFIX_QUERY = 'EIM_PERM:q:'
const PREFIX_REQUEST = 'EIM_PERM:r:'

/** 逻辑权限键（与安卓侧 PermissionRegistry.allKeys() 对齐） */
export const PERMISSION_KEYS = {
    MICROPHONE: 'MICROPHONE',
    CAMERA: 'CAMERA',
    STORAGE: 'STORAGE',
    LOCATION: 'LOCATION',
    NOTIFICATION: 'NOTIFICATION',
}

/** 权限状态变更监听集合 */
const permissionHandlers = new Set()

/* ============================================================
 * 原生语音识别结果（听写）转发
 * ------------------------------------------------------------
 * APP 端由原生 SpeechRecognizer 驱动识别，结果经
 *   window.__EIM_NATIVE__.onSpeechPartial/Final/Error 推回。
 * 这里统一收拢后转发给订阅方，前端语音输入模块用 speech.js 订阅。
 * ============================================================ */

/** 语音识别结果监听集合：payload = { type: 'partial'|'final'|'error', text?|code? } */
const speechHandlers = new Set()

/**
 * 订阅原生语音识别事件
 * @param {(payload: { type: string, text?: string, code?: string }) => void} handler
 * @returns {Function} 取消订阅函数
 */
export function onSpeechResult(handler) {
    speechHandlers.add(handler)
    return () => speechHandlers.delete(handler)
}

function emitSpeech(payload) {
    speechHandlers.forEach((fn) => {
        try {
            fn(payload)
        } catch (e) {
            console.error('[Lifecycle] 语音识别回调执行失败:', e)
        }
    })
}

/**
 * 监听权限状态变更（原生推送或本地查询后触发）
 * @param {(status: Record<string, boolean>) => void} handler
 * @returns {Function} 取消监听函数
 */
export function onPermissionsChange(handler) {
    permissionHandlers.add(handler)
    return () => permissionHandlers.delete(handler)
}

function emitPermissions(status) {
    permissionHandlers.forEach((fn) => {
        try {
            fn(status)
        } catch (e) {
            console.error('[Lifecycle] 权限状态回调执行失败:', e)
        }
    })
}

/**
 * 查询一组逻辑权限的当前授权状态
 * @param {string[]} keys 逻辑权限键，缺省为全部
 * @returns {Promise<Record<string, boolean>>}
 */
export function queryPermissions(keys = Object.values(PERMISSION_KEYS)) {
    if (!isAndroidApp()) {
        // 非 APP 端不请求原生，按已授权处理
        const status = {}
        keys.forEach((k) => (status[k] = true))
        return Promise.resolve(status)
    }
    return new Promise((resolve) => {
        const msg = PREFIX_QUERY + keys.join(',')
        const status = prompt(msg) || ''
        let parsed = {}
        try {
            parsed = JSON.parse(status)
        } catch (e) {
            console.error('[Lifecycle] 权限状态解析失败:', msg, e)
        }
        resolve(parsed)
        emitPermissions(parsed)
    })
}

/**
 * 申请一组逻辑权限的真实安卓原生授权
 * @param {string[]} keys 逻辑权限键
 * @returns {Promise<void>} 授权流程结束后各权限的最新状态会经 onPermissionsChange 推送
 */
export function requestPermissions(keys) {
    if (!isAndroidApp()) return Promise.resolve()
    return new Promise((resolve) => {
        prompt(PREFIX_REQUEST + keys.join(','))
        resolve()
    })
}

/**
 * 上一次进入前台的时间戳（毫秒）
 * @returns {number}
 */
export function getLastForegroundAt() {
    return lastForegroundAt
}

/**
 * 距离上次前台恢复过去了多久（毫秒）
 * @returns {number}
 */
export function getBackgroundDuration() {
    if (!lastForegroundAt) return 0
    return Date.now() - lastForegroundAt
}

/**
 * 注册「回到前台」回调
 * @param {Function} handler
 * @returns {Function} 取消注册函数
 */
export function onForeground(handler) {
    foregroundHandlers.add(handler)
    return () => foregroundHandlers.delete(handler)
}

/**
 * 注册「进入后台」回调
 * @param {Function} handler
 * @returns {Function} 取消注册函数
 */
export function onBackground(handler) {
    backgroundHandlers.add(handler)
    return () => backgroundHandlers.delete(handler)
}

function emitForeground(source) {
    lastForegroundAt = Date.now()
    console.log('[Lifecycle] 回到前台，来源:', source)
    foregroundHandlers.forEach((fn) => {
        try {
            fn()
        } catch (e) {
            console.error('[Lifecycle] 前台回调执行失败:', e)
        }
    })
}

function emitBackground(source) {
    lastForegroundAt = 0
    console.log('[Lifecycle] 进入后台，来源:', source)
    backgroundHandlers.forEach((fn) => {
        try {
            fn()
        } catch (e) {
            console.error('[Lifecycle] 后台回调执行失败:', e)
        }
    })
}

/* ============================================================
 * 物理返回键拦截
 * ------------------------------------------------------------
 * Android WebView 里按返回键默认走网页历史（canGoBack → goBack）。
 * 但 APP 端主界面是单页应用，历史栈里往往没有可回退的记录，
 * 结果就是「在聊天里按返回直接退出 App」——这是移动端最反直觉的体验。
 *
 * 方案：原生返回键先问前端「你能不能处理」，
 * 前端能处理（比如从聊天屏退回列表屏）就吃掉这次事件，
 * 处理不了再交还原生走历史回退 / 退出。
 * ============================================================ */

/** 返回键处理器集合（后注册的先执行，语义类似栈） */
const backHandlers = new Set()

/**
 * 注册一个返回键处理器
 *
 * @param {Function} handler 返回 true 表示已消费该次返回，不再继续传递
 * @returns {Function} 取消注册函数
 */
export function onBackKey(handler) {
    backHandlers.add(handler)
    return () => backHandlers.delete(handler)
}

/**
 * 处理一次返回请求（由原生调用或 popstate 触发）
 *
 * 按「后进先出」顺序询问各处理器，任一返回 true 即认为已消费。
 *
 * @returns {boolean} 是否被前端消费
 */
export function handleBackRequest() {
    const handlers = Array.from(backHandlers).reverse()
    for (const fn of handlers) {
        try {
            if (fn() === true) return true
        } catch (e) {
            console.error('[Lifecycle] 返回键处理器执行失败:', e)
        }
    }
    return false
}

/**
 * 安装生命周期桥
 *
 * 幂等：重复调用只会生效一次。
 * 在 main.js 里调用一次即可。
 */
export function installLifecycleBridge() {
    if (bridgeInstalled) return
    if (typeof window === 'undefined') return
    bridgeInstalled = true

    // ---- 1. 原生通道（APP 端主力）----
    // 原生通过 evaluateJavascript 调用这里的函数，
    // 比 @JavascriptInterface 更简单，且不引入对象注入的安全面。
    window.__EIM_NATIVE__ = {
        notifyForeground() {
            emitForeground('native')
        },
        notifyBackground() {
            emitBackground('native')
        },
        /**
         * 原生返回键入口
         *
         * 返回值语义：true = 前端已消费，原生不要再处理；
         *            false = 前端处理不了，原生走历史回退或退出。
         * 注意：WebView.evaluateJavascript 的返回值是 JSON 编码的，
         * 原生侧需要按 "true"/"false" 字符串判断。
         */
        onBackPressed() {
            return handleBackRequest()
        },
        /**
         * 供原生查询当前环境，便于日志对齐
         */
        ping() {
            return { platform: isAndroidApp() ? 'app' : 'web', ts: Date.now() }
        },
        /**
         * 原生权限授权流程结束后的状态推送
         * @param {string} statusJson JSON 字符串，形如 {"MICROPHONE":true,...}
         */
        onPermissionsResult(statusJson) {
            // 原生 pushStatusToFront 直接拼了对象字面量
            // window.__EIM_NATIVE__.onPermissionsResult({"MICROPHONE":true})
            //，因此这里要兼容「对象」与「JSON 字符串」两种形态。
            let status = {}
            try {
                if (typeof statusJson === 'string') {
                    status = JSON.parse(statusJson)
                } else if (statusJson && typeof statusJson === 'object') {
                    status = statusJson
                }
            } catch (e) {
                console.error('[Lifecycle] 权限结果解析失败:', statusJson, e)
            }
            emitPermissions(status)
        },
        /**
         * 原生语音识别临时（interim）结果
         * @param {string} text
         */
        onSpeechPartial(text) {
            emitSpeech({ type: 'partial', text })
        },
        /**
         * 原生语音识别完整一句话
         * @param {string} text
         */
        onSpeechFinal(text) {
            emitSpeech({ type: 'final', text })
        },
        /**
         * 原生语音识别错误
         * @param {string} code not-allowed / no-speech / busy / network / not-available
         */
        onSpeechError(code) {
            emitSpeech({ type: 'error', code })
        },
    }

    // ---- 2. visibilitychange 兜底 ----
    // 同一个 handler 兼容 document 与把 document 传到 window 上的两种接线方式
    let lastVisibilityState = document.visibilityState
    const handleVisibility = () => {
        const state = document.visibilityState
        // document 和 window 各注册了一次，同一事件会触发两次；
        // 用状态去重，避免前台回调（心跳、弹窗 WS 重连）被执行两遍
        if (state === lastVisibilityState) return
        lastVisibilityState = state
        if (state === 'visible') {
            emitForeground('visibility')
        } else {
            emitBackground('visibility')
        }
    }

    document.addEventListener('visibilitychange', handleVisibility)

    // ---- 3. pageshow / focus 兜底 ----
    // WebView 从「被回收后恢复」时可能只触发这些事件
    window.addEventListener('pageshow', (e) => {
        if (e.persisted) emitForeground('pageshow-bfcache')
    })

    // window 上同时也监听 visibilitychange（部分 WebView 的差异行为）
    window.addEventListener('visibilitychange', handleVisibility)

    lastForegroundAt = Date.now()
    console.log('[Lifecycle] 生命周期桥已安装，运行环境:', isAndroidApp() ? 'APP' : 'Web/Electron')
}
