/**
 * 语音识别（听写 / 语音转文字）统一入口
 * ------------------------------------------------------------
 * 端差异：
 *   - 桌面（Electron / 浏览器）：用 Web Speech API（webkitSpeechRecognition）。
 *   - APP（安卓）：安卓 WebView 的 webkitSpeechRecognition 并不可靠——
 *     即使安卓已授予麦克风权限也常报 not-allowed / 识别不出来。
 *     因此 APP 端改走原生 SpeechRecognizer，经 prompt 桥启动/停止，
 *     结果由 lifecycle.js 的 __EIM_NATIVE__.onSpeech* 转发回来。
 *
 * 统一的事件协议（给调用方的回调入参）：
 *   { type: 'partial', text }  临时结果（用于实时上屏）
 *   { type: 'final',   text }  完整一句话（应追加到正文）
 *   { type: 'error',   code }  错误：not-allowed / no-speech / busy /
 *                              network / not-available
 */

import { isAndroidApp } from './env.js'
import { onSpeechResult } from './lifecycle.js'

/** prompt 桥前缀（与 EimChromeClient 约定一致） */
const SPEECH_START = 'EIM_SPEECH:start'
const SPEECH_STOP = 'EIM_SPEECH:stop'

/** 当前进行中的识别回调（同一时刻仅一路语音输入） */
let current = null
/** 一次连续识别期间是否仍在录音（用于 Web Speech API 的自动续听） */
let recording = false
/** web 端当前识别实例 */
let webRecognition = null
/** 订阅原生识别结果的兜底通路是否已接通（APP 端，幂等） */
let androidSubscribed = false

/** 错误码 → 用户可读文案 */
const ERROR_MESSAGES = {
    'not-allowed': '请允许使用麦克风权限',
    'no-speech': '未检测到语音输入',
    busy: '语音识别服务忙，请稍后再试',
    network: '网络异常，识别失败',
    'not-available': '当前设备不支持语音识别',
}

/**
 * 当前环境是否支持语音识别
 * @returns {boolean}
 */
export function isSpeechSupported() {
    if (isAndroidApp()) return true
    return typeof window !== 'undefined' && !!(window.SpeechRecognition || window.webkitSpeechRecognition)
}

/**
 * 启动一次语音识别（持续识别，直到调用 stopSpeech 停止）
 * @param {(ev: { type: string, text?: string, code?: string }) => void} cb
 */
export function startSpeech(cb) {
    current = cb

    if (isAndroidApp()) {
        ensureAndroidSubscription()
        recording = true
        prompt(SPEECH_START)
        return
    }

    if (!isSpeechSupported()) {
        fireError('not-available')
        return
    }
    recording = true
    startWebRecognition()
}

/**
 * 停止当前语音识别，并清空回调
 */
export function stopSpeech() {
    recording = false
    current = null
    if (isAndroidApp()) {
        prompt(SPEECH_STOP)
        return
    }
    const r = webRecognition
    webRecognition = null
    if (r) {
        try {
            r.stop()
        } catch (e) {
            /* ignore */
        }
    }
}

/** 错误码 → 文案（供调用方展示） */
export function speechErrorMessage(code) {
    return ERROR_MESSAGES[code] || '语音识别失败，请重试'
}

/* ============================================================
 * Web / Electron：Web Speech API
 * ============================================================ */

function startWebRecognition() {
    const SR = window.SpeechRecognition || window.webkitSpeechRecognition
    const r = new SR()
    webRecognition = r
    r.lang = 'zh-CN'
    r.continuous = true
    r.interimResults = true
    r.onresult = (event) => {
        let interim = ''
        let final = ''
        for (let i = event.resultIndex; i < event.results.length; i++) {
            const t = event.results[i][0].transcript
            if (event.results[i].isFinal) final += t
            else interim += t
        }
        if (final) emit({ type: 'final', text: final })
        if (interim) emit({ type: 'partial', text: interim })
    }
    r.onerror = (event) => {
        const code = event && event.error ? event.error : 'not-available'
        emit({ type: 'error', code })
    }
    r.onend = () => {
        // 连续模式：只要还在录音就自动续听，直到 stopSpeech
        if (recording && current) startWebRecognition()
    }
    try {
        r.start()
    } catch (e) {
        fireError('not-available')
    }
}

/** 只发给当前回调，且不动识别状态（供“不支持”这类前置失败用） */
function fireError(code) {
    recording = false
    const cb = current
    current = null
    cb && cb({ type: 'error', code })
}

function emit(payload) {
    if (current) current(payload)
}

/* ============================================================
 * APP：原生 SpeechRecognizer 结果回传
 * ============================================================ */

function ensureAndroidSubscription() {
    if (androidSubscribed) return
    androidSubscribed = true
    onSpeechResult((ev) => {
        if (!current) return
        if (ev.type === 'error') emit({ type: 'error', code: ev.code })
        else if (ev.type === 'final') emit({ type: 'final', text: ev.text })
        else if (ev.type === 'partial') emit({ type: 'partial', text: ev.text })
    })
}