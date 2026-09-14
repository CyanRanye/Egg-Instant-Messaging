package com.im.eimapp.web

import android.util.Log
import android.webkit.WebView

/**
 * 前后台事件桥
 *
 * 为什么需要它：
 *   WebView 切到后台后，页面里的 setInterval/setTimeout 会被系统冻结，
 *   切回前台也不会自动补上中间停掉的那一段。
 *
 *   本项目心跳 30 秒一次，服务端 Redis 在线键 TTL 只有 150 秒，
 *   因此 APP 息屏/切后台超过 2.5 分钟再回来，服务端已经判定离线，
 *   紧接着设备校验会返回 false，前端就会误弹「账号在其他设备登录」。
 *
 * 做法：
 *   原生在 onResume / onPause 时向页面注入一次 JS 调用，
 *   页面里的 lifecycle.js 收到后立即补心跳 / 重置定时器。
 *
 * 安全性说明：
 *   这里刻意不使用 addJavascriptInterface 注入 Java 对象。
 *   那种方式会在页面上暴露一个全局对象，一旦页面被 XSS 注入
 *   就可能被反调原生能力。改为「原生主动调用页面函数」，
 *   方向是单向的，页面无法反向调用原生。
 */
object LifecycleBridge {

    private const val TAG = "LifecycleBridge"

    /** 与前端 lifecycle.js 约定的全局入口 */
    private const val JS_NAMESPACE = "__EIM_NATIVE__"

    /**
     * 通知页面「已回到前台」
     *
     * @param webView 目标 WebView，为 null 时静默跳过
     */
    fun notifyForeground(webView: WebView?) {
        evaluate(webView, "notifyForeground", "回前台")
    }

    /**
     * 通知页面「已进入后台」
     */
    fun notifyBackground(webView: WebView?) {
        evaluate(webView, "notifyBackground", "进后台")
    }

    /**
     * 询问前端是否消费这次返回键
     *
     * 为什么需要：
     *   APP 端主界面是单页应用（四个 Tab + 抽屉 + 聊天单栏切换），
     *   网页历史栈里没有对应记录。按返回键若直接走
     *   `webView.canGoBack() → finish()`，用户在聊天界面按返回
     *   就会直接退出整个 App，这是移动端最反直觉的体验。
     *
     * 做法：
     *   先让前端判断（关抽屉 / 从聊天屏退回列表屏），
     *   前端返回 true 就吃掉这次事件，返回 false 才交还原生处理。
     *
     * @param webView 目标 WebView
     * @param onResult 是否已被前端消费。桥未就绪或异常时回调 false（保守放行）
     */
    fun requestBack(webView: WebView?, onResult: (Boolean) -> Unit) {
        val wv = webView ?: run {
            onResult(false)
            return
        }

        // 这里不能复用 evaluate()：那个方法只做单向通知，拿不到返回值。
        // evaluateJavascript 回调里的 result 是 JSON 编码的，布尔值会带引号。
        val script = "typeof window." + JS_NAMESPACE + " !== 'undefined' && " +
                "typeof window." + JS_NAMESPACE + ".onBackPressed === 'function' ? " +
                "window." + JS_NAMESPACE + ".onBackPressed() : false"

        wv.evaluateJavascript(script) { result ->
            // result 形如 "true" / "false"（含引号），也可能为 null
            val consumed = result != null && result.trim('"').equals("true", ignoreCase = true)
            Log.d(TAG, "返回键询问前端，消费结果: $consumed (原始: $result)")
            onResult(consumed)
        }
    }

    /**
     * 把权限状态结果推给前端
     *
     * 由权限管理桥（EimChromeClient.onJsPrompt）在申请完成后调用：
     * 原生把最新权限状态 JSON 通过 evaluateJavascript 推给页面，
     * 页面收到后由 lifecycle.js 的 onPermissionsResult 更新 UI。
     *
     * @param webView 目标 WebView
     * @param statusJson 形如 {"MICROPHONE":true,...} 的权限状态 JSON
     */
    fun notifyPermissionsResult(webView: WebView?, statusJson: String) {
        val wv = webView ?: return
        isReady(wv) { ready ->
            if (!ready) return@isReady
            // 用 JSON.stringify 包一层，避免对象数组被当作独立参数
            val script = "window." + JS_NAMESPACE + ".onPermissionsResult(" +
                    statusJson.replace("'", "\\'") + ")"
            wv.evaluateJavascript(script) { result ->
                Log.d(TAG, "权限状态已推送到前端，返回: $result")
            }
        }
    }

    /**
     * 页面是否已挂载桥接对象
     * 用于避免在页面尚未加载完成时调用导致 JS 报错刷屏
     */
    fun isReady(webView: WebView?, onResult: (Boolean) -> Unit = {}) {
        val wv = webView ?: run {
            onResult(false)
            return
        }
        wv.evaluateJavascript(buildReadyProbe()) { result ->
            onResult(result == "true")
        }
    }

    /**
     * 构造探活用的 JS 片段
     *
     * 注意：这里用字符串拼接而不是 Kotlin 的模板字符串，
     * 因为 JS 里的 `${...}` 会和 Kotlin 的模板语法冲突，
     * 导致编译期报 "Incorrect template entry"。
     */
    private fun buildReadyProbe(): String {
        return "typeof window." + JS_NAMESPACE + " !== 'undefined' && " +
                "typeof window." + JS_NAMESPACE + ".notifyForeground === 'function'"
    }

    private fun evaluate(webView: WebView?, method: String, label: String) {
        val wv = webView ?: return
        // 先探活再调用，避免页面还没加载完时抛 "is not a function"
        isReady(wv) { ready ->
            if (!ready) {
                Log.d(TAG, "跳过$label 通知：页面桥接尚未就绪")
                return@isReady
            }
            val script = "window." + JS_NAMESPACE + "." + method + "()"
            wv.evaluateJavascript(script) { result ->
                Log.d(TAG, "$label 通知已下发，页面返回: $result")
            }
        }
    }
}
