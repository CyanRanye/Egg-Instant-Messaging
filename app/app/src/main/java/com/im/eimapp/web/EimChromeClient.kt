package com.im.eimapp.web

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.util.Log
import android.webkit.ConsoleMessage
import android.webkit.JsPromptResult
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import com.im.eimapp.config.AppConfig
import org.json.JSONObject

/**
 * WebView 的 Chrome 客户端
 *
 * 处理进度、控制台日志、文件选择等「页面级」事件。
 */
class EimChromeClient(
    /** 用于查询 app 是否已持有某安卓运行时权限（WebView 音视频/语音权限判定基准） */
    private val context: Context,
    private val onProgress: (Int) -> Unit = {},
    private val onFileChooser: (
        ValueCallback<Array<Uri>>,
        WebChromeClient.FileChooserParams
    ) -> Unit = { _, _ -> },
    /**
     * 前端经 prompt 桥申请真实安卓运行时权限时的回调。
     *
     * @param manifestPermissions 需要申请的真实 Manifest 权限数组
     * @param onResult 申请结束后的回调，入参为 (manifest -> granted) 结果映射
     */
    private val onRequestPermissions: ((Array<String>, (Map<String, Boolean>) -> Unit) -> Unit)? = null,
    /**
     * 前端经 prompt 桥请求启动/停止原生语音识别（听写）的回调。
     * 走原生 SpeechRecognizer，而非不可靠的 webkitSpeechRecognition。
     */
    private val onStartSpeech: (() -> Unit)? = null,
    private val onStopSpeech: (() -> Unit)? = null,
) : WebChromeClient() {

    companion object {
        private const val TAG = "EimChromeClient"

        /** prompt 桥前缀：前端用 prompt() 调用原生，避免注入全局 Java 对象 */
        @SuppressLint("HardwareIds")
        private const val BRIDGE_PREFIX = "EIM_PERM:"

        /** 前端请求查询当前权限状态：参数为逗号分隔的逻辑权限键 */
        private const val QUERY_PREFIX = BRIDGE_PREFIX + "q:"

        /** 前端请求申请授权：参数为逗号分隔的逻辑权限键 */
        private const val REQUEST_PREFIX = BRIDGE_PREFIX + "r:"

        /** 原生语音识别（听写）桥：begin = 启动，end = 停止 */
        private const val SPEECH_PREFIX = "EIM_SPEECH:"
        private const val SPEECH_START = SPEECH_PREFIX + "start"
        private const val SPEECH_STOP = SPEECH_PREFIX + "stop"
    }

    override fun onProgressChanged(view: WebView?, newProgress: Int) {
        super.onProgressChanged(view, newProgress)
        onProgress(newProgress)
    }

    /**
     * 前端经 prompt() 反调原生的通道。
     *
     * 现状：安卓壳刻意不用 addJavascriptInterface 注入 Java 对象，
     * 前后台/返回键都走「原生 → 前端」单向。但「权限管理」侧栏
     * 需要在前端点击时真实申请安卓运行时权限，属于「前端 → 原生」。
     *
     * 因此这里复用 WebChromeClient.onJsPrompt 作为唯一的前端→原生通道：
     *   查询权限状态：prompt('EIM_PERM:q:KEY,...')
     *   申请授权：    prompt('EIM_PERM:r:KEY,...')
     * 只在消息带前缀时处理，其余全部回退给系统默认，安全面可控。
     */
    override fun onJsPrompt(
        view: WebView?,
        url: String?,
        message: String?,
        defaultValue: String?,
        result: JsPromptResult
    ): Boolean {
        val msg = message ?: return super.onJsPrompt(view, url, message, defaultValue, result)
        if (!msg.startsWith(BRIDGE_PREFIX) && !msg.startsWith(SPEECH_PREFIX)) {
            return super.onJsPrompt(view, url, message, defaultValue, result)
        }

        val ctx = view?.context ?: run {
            // 拿不到上下文时直接关掉弹窗请求，避免阻塞页面
            result.cancel()
            return true
        }

        when {
            msg.startsWith(QUERY_PREFIX) -> {
                val status = PermissionRegistry.buildStatusMap { manifest ->
                    granted(ctx, manifest)
                }
                val json = JSONObject(status as Map<*, *>).toString()
                Log.d(TAG, "权限状态查询: $json")
                result.confirm(json)
                return true
            }

            msg.startsWith(REQUEST_PREFIX) -> {
                val keys = msg.removePrefix(REQUEST_PREFIX)
                    .split(",")
                    .map { it.trim() }
                    .filter { it.isNotEmpty() }
                val toRequest = keys
                    .flatMap { PermissionRegistry.manifestsFor(it) }
                    .filter { !granted(ctx, it) }
                    .distinct()
                    .toTypedArray()

                if (onRequestPermissions == null) {
                    Log.w(TAG, "未配置权限申请回调，忽略请求: $keys")
                    result.confirm("")
                    return true
                }
                if (toRequest.isEmpty()) {
                    // 都已授权，直接把当前状态回给前端
                    result.confirm("")
                    pushStatusToFront(view, ctx)
                    return true
                }
                Log.d(TAG, "前端申请权限: ${toRequest.toList()} (来自逻辑键: $keys)")
                result.confirm("")
                onRequestPermissions(toRequest) { _ ->
                    // 申请完成后把最新状态推回前端
                    pushStatusToFront(view, ctx)
                }
                return true
            }

            msg == SPEECH_START -> {
                if (onStartSpeech != null) onStartSpeech()
                result.confirm("")
                return true
            }

            msg == SPEECH_STOP -> {
                if (onStopSpeech != null) onStopSpeech()
                result.confirm("")
                return true
            }
        }
        return super.onJsPrompt(view, url, message, defaultValue, result)
    }

    private fun granted(ctx: Context, manifest: String): Boolean {
        return ctx.checkSelfPermission(manifest) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * 申请结束后，把最新权限状态通过 __EIM_NATIVE__.onPermissionsResult 推回前端。
     */
    private fun pushStatusToFront(view: WebView?, ctx: Context) {
        val status = PermissionRegistry.buildStatusMap { manifest -> granted(ctx, manifest) }
        LifecycleBridge.notifyPermissionsResult(view, JSONObject(status).toString())
    }

    /**
     * 页面发起的媒体权限请求（语音识别 SpeechRecognition / getUserMedia）。
     *
     * 判定基准与「安卓真实权限」绑定，而非「开发/生产」开关：
     *   - 只授予那些 app 已持有对应安卓运行时权限的资源；
     *     （如 RECORD_AUDIO → RESOURCE_AUDIO_CAPTURE、CAMERA → RESOURCE_VIDEO_CAPTURE）
     *   - 其余资源直接拒绝。
     *
     * 这样当安卓设置里已授予麦克风权限（私聊/群聊语音转文字、语音通话），
     * WebView 的语音识别也会被放行；如果安卓权限没给，此处同样拒绝，
     * 让前端走权限申请流程。
     *
     * 对应 Electron 的 setPermissionRequestHandler。
     */
    override fun onPermissionRequest(request: PermissionRequest?) {
        val req = request ?: return
        val origin = req.origin?.toString() ?: ""
        val resources = req.resources?.toList() ?: emptyList()
        Log.d(TAG, "页面请求权限: $resources 来源=$origin")

        val granted = resources.filter { permissionHeld(it) }
        if (granted.isEmpty()) {
            Log.w(TAG, "请求的资源没有对应已授权的安卓权限，拒绝: $resources")
            req.deny()
            return
        }
        req.grant(granted.toTypedArray())
        Log.d(TAG, "已授予权限: $granted")
    }

    /** WebView 请求的资源 → 对应的安卓运行时权限；已授权才放行 */
    private fun permissionHeld(resource: String): Boolean {
        val manifest = when (resource) {
            PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
            PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
            else -> return false
        }
        return context.checkSelfPermission(manifest) == PackageManager.PERMISSION_GRANTED
    }

    /**
     * 页面里的 <input type="file"> 触发时回调。
     * 前端「修改头像 / 发送图片 / 上传文件」等功能依赖此回调。
     */
    override fun onShowFileChooser(
        webView: WebView?,
        filePathCallback: ValueCallback<Array<Uri>>?,
        fileChooserParams: FileChooserParams?
    ): Boolean {
        if (filePathCallback == null || fileChooserParams == null) return false
        onFileChooser(filePathCallback, fileChooserParams)
        return true
    }

    /**
     * 把前端 console 日志转发到 Logcat，方便在 Android Studio 里
     * 直接看到 Vue 端的报错（开发阶段非常有用）。
     */
    override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
        val msg = consoleMessage ?: return super.onConsoleMessage(consoleMessage)
        if (!AppConfig.isDevelopment()) return super.onConsoleMessage(consoleMessage)

        val text = "[Web] ${msg.message()} (${msg.sourceId()}:${msg.lineNumber()})"
        when (msg.messageLevel()) {
            ConsoleMessage.MessageLevel.ERROR -> Log.e(TAG, text)
            ConsoleMessage.MessageLevel.WARNING -> Log.w(TAG, text)
            else -> Log.d(TAG, text)
        }
        return true
    }

    /**
     * 页面 title 变化（可用于后续做原生标题栏联动）
     */
    override fun onReceivedTitle(view: WebView?, title: String?) {
        super.onReceivedTitle(view, title)
        Log.d(TAG, "页面标题: $title")
    }
}
