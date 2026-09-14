package com.im.eimapp.web

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.net.http.SslError
import android.util.Log
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.im.eimapp.net.SelfSignedTrust

/**
 * WebView 客户端
 *
 * 负责三件事：
 *  1. 放行自签名证书（对应 Electron 的 setCertificateVerifyProc）
 *  2. 授权页面发起的媒体权限请求（语音通话必需）
 *  3. 域名内的导航留在 WebView，域名外的链接交给系统浏览器
 */
class EimWebViewClient(
    private val activity: Activity,
    /** 允许在 WebView 内部导航的主机，用于判断「内链 / 外链」 */
    private val allowedHost: String,
    private val onPageStarted: () -> Unit = {},
    private val onPageFinished: () -> Unit = {},
    private val onPageError: (code: Int, description: String) -> Unit = { _, _ -> }
) : WebViewClient() {

    companion object {
        private const val TAG = "EimWebViewClient"
    }

    /**
     * SSL 错误处理 —— 强制信任自签证书的核心入口。
     * 等价于 Electron 的 callback(0)：直接 proceed() 忽略错误。
     */
    override fun onReceivedSslError(
        view: WebView?,
        handler: SslErrorHandler?,
        error: SslError?
    ) {
        if (handler == null) return
        SelfSignedTrust.handleSslError(handler, error)
    }

    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
        super.onPageStarted(view, url, favicon)
        Log.d(TAG, "开始加载: $url")
        onPageStarted()
    }

    override fun onPageFinished(view: WebView?, url: String?) {
        super.onPageFinished(view, url)
        Log.d(TAG, "加载完成: $url")
        onPageFinished()
    }

    override fun onReceivedError(
        view: WebView?,
        request: WebResourceRequest?,
        error: WebResourceError?
    ) {
        super.onReceivedError(view, request, error)
        // 只关心主文档加载失败，子资源失败不影响整体
        if (request?.isForMainFrame == true) {
            val code = error?.errorCode ?: -1
            val desc = error?.description?.toString() ?: "未知错误"
            Log.e(TAG, "主文档加载失败 code=$code desc=$desc url=${request.url}")
            onPageError(code, desc)
        }
    }

    /**
     * 拦截交互式下载等场景的 SSL 错误（Android 8+ 部分场景走该回调）
     */
    override fun onReceivedHttpError(
        view: WebView?,
        request: WebResourceRequest?,
        errorResponse: WebResourceResponse?
    ) {
        super.onReceivedHttpError(view, request, errorResponse)
        Log.w(TAG, "HTTP 错误 ${errorResponse?.statusCode} url=${request?.url}")
    }

    /**
     * 页面内跳转控制：
     *  - 主页面（allowedHost）内的链接继续留在 WebView
     *  - 外链（如百度地图、帮助文档）交给系统浏览器，避免在壳里迷路
     */
    @SuppressLint("QueryPermissionsNeeded")
    override fun shouldOverrideUrlLoading(
        view: WebView?,
        request: WebResourceRequest?
    ): Boolean {
        val url = request?.url?.toString() ?: return false
        val host = request.url.host ?: return false

        // 同主机：留在 WebView 内
        if (host.equals(allowedHost, ignoreCase = true)) return false

        // 非 http/https 协议（如 tel:、mailto:、自定义 scheme）交给系统处理
        val scheme = request.url.scheme?.lowercase() ?: ""
        if (scheme != "http" && scheme != "https") {
            return try {
                activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                true
            } catch (e: Exception) {
                Log.w(TAG, "无法处理该协议: $url", e)
                true
            }
        }

        // 外部 http/https 链接：用系统浏览器打开
        Log.d(TAG, "外链跳转系统浏览器: $url")
        return try {
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
            true
        } catch (e: Exception) {
            Log.w(TAG, "打开外链失败: $url", e)
            false
        }
    }
}
