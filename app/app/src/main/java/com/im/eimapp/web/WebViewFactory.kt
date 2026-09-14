package com.im.eimapp.web

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.Build
import android.util.Log
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.im.eimapp.config.AppConfig
import com.im.eimapp.net.SelfSignedTrust

/**
 * WebView 配置与创建
 *
 * 集中管理 WebView 的全部设置项，避免散落在 Activity 里。
 * 每一项都对应 Electron 端 webPreferences 的某个能力。
 */
object WebViewFactory {

    private const val TAG = "WebViewFactory"

    /**
     * 创建并配置 WebView
     */
    @SuppressLint("SetJavaScriptEnabled")
    fun create(context: Context): WebView {
        val webView = WebView(context)

        webView.apply {
            // ---- 基础渲染 ----
            setBackgroundColor(android.graphics.Color.WHITE)
            isScrollbarFadingEnabled = true
            overScrollMode = View.OVER_SCROLL_NEVER

            settings.apply {
                // ---- JavaScript（Vue3 必需）----
                javaScriptEnabled = true
                domStorageEnabled = true                       // localStorage / sessionStorage

                // ---- 状态兼容 ----
                setSupportZoom(false)
                builtInZoomControls = false
                displayZoomControls = false
                loadWithOverviewMode = true
                useWideViewPort = true

                // ---- 现代 Web 标准支持 ----
                // 允许 http 页面加载 https 资源（避免混合内容被拦截）
                mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                // 允许跨域请求（前端 API 请求需要）
                allowFileAccess = true
                allowContentAccess = true
                javaScriptCanOpenWindowsAutomatically = true

                // ---- 媒体播放（语音通话关键项）----
                // 不要求用户手势即可播放音频，否则 WebRTC 远端音频会被静默阻断
                mediaPlaybackRequiresUserGesture = false

                // ---- 缓存策略 ----
                cacheMode = WebSettings.LOAD_DEFAULT

                // ---- 编码 ----
                defaultTextEncodingName = "UTF-8"

                // ---- 移动端标识（供前端识别 APP 端）----
                userAgentString = buildUserAgent(userAgentString)
            }

            // ---- Cookie 支持（refreshToken 依赖，登录态持久化的关键）----
            // 后端 refreshToken 走 HttpOnly Cookie，WebView 必须开启 Cookie，
            // 否则冷启动后无法静默换取 accessToken，用户每次都要重新登录。
            //
            // 注意：WebView 的 Cookie 是「内存 + SQLite 两层」结构，
            // 写入内存后不会立即落盘。如果进程在落盘前被杀（安卓低内存回收、
            // 用户上滑清理、开发者热重载），Cookie 就丢了 → 下次冷启动必然掉登录态。
            // 这里开启「跨会话保留」并立即 flush 一次，尽量减少这个窗口。
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(webView, true)
                // 立即落盘：缩短「Cookie 只在内存里」的危险窗口
                flush()
            }

            // ---- 多窗口：让 target=_blank 在当前 WebView 打开 ----
            settings.setSupportMultipleWindows(false)
            webChromeClient = object : WebChromeClient() {
                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: android.os.Message?
                ): Boolean {
                    // 简单策略：不支持弹窗，由 WebViewClient 接管导航
                    return false
                }
            }

            // ---- 调试开关 ----
            if (AppConfig.ENABLE_WEBVIEW_DEBUG && AppConfig.isDevelopment()) {
                WebView.setWebContentsDebuggingEnabled(true)
                Log.d(TAG, "WebView 远程调试已开启，可在 chrome://inspect 中查看")
            }
        }

        return webView
    }

    /**
     * 在 UserAgent 中追加标记，便于前端识别「当前运行在 APP 端」，
     * 从而跳过 Electron 专属逻辑、启用移动端布局。
     * 与 Electron 端通过 window.electronAPI 判断的做法保持一致。
     */
    private fun buildUserAgent(original: String?): String {
        val base = original ?: ""
        val mark = "EimApp/1.0 (Android)"
        return if (base.contains(mark)) base else "$base $mark"
    }

    /**
     * 为 WebView 装配客户端。
     *
     * @param allowedHost 视为「内链」的主机名，其余外链交给系统浏览器
     */
    fun attachClient(
        webView: WebView,
        activity: android.app.Activity,
        allowedHost: String,
        onPageStarted: () -> Unit = {},
        onPageFinished: () -> Unit = {},
        onPageError: (Int, String) -> Unit = { _, _ -> }
    ) {
        webView.webViewClient = EimWebViewClient(
            activity = activity,
            allowedHost = allowedHost,
            onPageStarted = onPageStarted,
            onPageFinished = onPageFinished,
            onPageError = onPageError
        )
    }

    /**
     * 清理 WebView，避免内存泄漏
     */
    fun destroy(webView: WebView?) {
        webView?.apply {
            stopLoading()
            loadUrl("about:blank")
            clearHistory()
            removeAllViews()
            destroy()
        }
    }
}
