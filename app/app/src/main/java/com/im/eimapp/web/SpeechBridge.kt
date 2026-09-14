package com.im.eimapp.web

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import android.webkit.WebView

/**
 * 原生语音识别桥（听写 / 语音转文字）
 *
 * 为什么不用 WebView 自带的 webkitSpeechRecognition：
 *   安卓 WebView 虽然暴露了 SpeechRecognition 构造函数，但它的识别
 *   依赖系统 SpeechRecognizer 服务，行为极不可靠——哪怕安卓已授予麦克风
 *   权限，也经常报 not-allowed / 识别不出来。与其在 WebView 层反复踩坑，
 *   不如原生直接驱动 SpeechRecognizer，再用 evaluateJavascript 把识别
 *   结果推回前端，与权限管理桥共用同一套「原生↔前端」通道。
 *
 * 前端约定（经 prompt 桥触发，见 EimChromeClient）：
 *   prompt('EIM_SPEECH:start')  → 启动识别（前端松开按钮后调 stop）
 *   prompt('EIM_SPEECH:stop')   → 停止识别
 * 识别结果经 __EIM_NATIVE__ 推回：
 *   onSpeechPartial(text)  interim 文本
 *   onSpeechFinal(text)    完整一句话
 *   onSpeechError(code)    错误码：not-allowed / no-speech / busy / network / not-available
 */
object SpeechBridge {

    private const val TAG = "SpeechBridge"

    /** 与前端 lifecycle.js 约定的全局入口 */
    private const val JS_NAMESPACE = "__EIM_NATIVE__"

    private val uiHandler = Handler(Looper.getMainLooper())

    private var speechRecognizer: SpeechRecognizer? = null

    /** 是否仍处于「按住说话」的识别状态 */
    private var listening = false

    /** 当前识别所用的上下文（用于一句话结束后静默重启） */
    private var activeContext: Context? = null

    private var activeWebView: WebView? = null

    /**
     * 启动识别。需保证 RECORD_AUDIO 已授权（由 MainActivity 处理）。
     */
    fun start(context: Context, webView: WebView?) {
        uiHandler.post {
            if (listening) return@post
            // 先记录 WebView，保证下面的错误也能推回前端
            activeWebView = webView
            if (!SpeechRecognizer.isRecognitionAvailable(context)) {
                Log.w(TAG, "系统语音识别服务不可用")
                push(Method.SPEECH_ERROR, "not-available")
                return@post
            }
            listening = true
            activeContext = context
            beginSession()
            Log.d(TAG, "开始语音识别")
        }
    }

    /**
     * 停止识别（前端松开按钮时调用）。
     */
    fun stop() {
        uiHandler.post { stopInternal() }
    }

    /* ============================================================
     * 内部实现
     * ============================================================ */

    private fun beginSession() {
        val context = activeContext ?: return
        val recognizer = SpeechRecognizer.createSpeechRecognizer(context)
        speechRecognizer = recognizer
        recognizer.setRecognitionListener(listener())
        runCatching { recognizer.startListening(buildIntent()) }
            .onFailure { e ->
                Log.e(TAG, "启动语音识别失败", e)
                push(Method.SPEECH_ERROR, if (e is SecurityException) "not-allowed" else "not-available")
                shutdown()
            }
    }

    /** 一句话说完（onResults/onEnd）后静默重启，保持连续识别；直到 stop() 才真正停止 */
    private fun quietlyRestart() {
        if (!listening) return
        speechRecognizer?.destroy()
        speechRecognizer = null
        beginSession()
    }

    private fun stopInternal() {
        listening = false
        activeContext = null
        activeWebView = null
        val recognizer = speechRecognizer
        speechRecognizer = null
        runCatching { recognizer?.destroy() }
    }

    /** 启动失败后的轻量清理（保留 active* 以便前端基于 onSpeechError 自行收尾） */
    private fun shutdown() {
        speechRecognizer = null
    }

    /** 每个识别会话共用同一套回调（识别服务由 Android 负责唤起） */
    private fun listener() = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            val code = when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "not-allowed"
                SpeechRecognizer.ERROR_NO_MATCH -> "no-speech"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT -> "busy"
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT,
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_SERVER -> "network"
                else -> "not-available"
            }
            Log.w(TAG, "语音识别错误 error=$error -> $code")
            push(Method.SPEECH_ERROR, code)
            stopInternal()
        }

        override fun onResults(results: Bundle?) {
            bestText(results)?.let { text -> push(Method.SPEECH_FINAL, text) }
            // 分段结束：静默重启，保持「按住说话」的连续识别；直到 stop() 才真正停止
            if (listening) quietlyRestart()
        }

        override fun onPartialResults(partialResults: Bundle?) {
            bestText(partialResults)?.let { text -> push(Method.SPEECH_PARTIAL, text) }
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    private fun buildIntent(): Intent =
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
        }

    private fun bestText(bundle: Bundle?): String? {
        val matches = bundle?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION) ?: return null
        return matches.firstOrNull { !it.isNullOrBlank() }
    }

    private fun push(method: Method, arg: String) {
        val webView = activeWebView ?: return
        uiHandler.post {
            val script = "window." + JS_NAMESPACE + "." + method.jsName + "(" + quotedArg(arg) + ")"
            webView.evaluateJavascript(script, null)
        }
    }

    /**
     * 把字符串转成 JS 字符串字面量（含转义）。
     *
     * 注意：不能依赖 JSONObject.getString —— 它返回的是未加引号的原始值，
     * 引号只在 toString() 时才出现。这里手动构造转义后的引号字面量。
     */
    private fun quotedArg(value: String): String {
        val escaped = value
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\n", "\\n")
            .replace("\r", "\\r")
            .replace("\t", "\\t")
        return "\"" + escaped + "\""
    }

    private enum class Method(val jsName: String) {
        SPEECH_PARTIAL("onSpeechPartial"),
        SPEECH_FINAL("onSpeechFinal"),
        SPEECH_ERROR("onSpeechError"),
    }
}