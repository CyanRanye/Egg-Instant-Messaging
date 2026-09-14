package com.im.eimapp.net

import android.annotation.SuppressLint
import android.net.http.SslError
import android.util.Log
import android.webkit.SslErrorHandler
import com.im.eimapp.config.AppConfig
import java.security.MessageDigest
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * 自签名证书信任管理器
 *
 * 在 Android 上需要同时覆盖两个层面，缺一不可：
 *  1. **应用层网络请求**（WebView 内部的 fetch / Ajax / WebSocket 握手）
 *     由 [unsafeOkHttpClient] 与 [unsafeSslContext] 提供，基于 TrustManager 实现；
 *  2. **WebView 页面主文档加载**（顶层导航、子资源）
 *     由 [WebViewClientShim.onReceivedSslError] 通过 handler.proceed() 放行。
 *
 * 以下实现会信任任意证书，包括过期、域名不匹配
 * 以及被篡改的证书，等于放弃了 TLS 的全部防护能力。
 * 仅可用于本地开发 / 真机调试，**严禁用于生产环境**。
 * 上线前必须移除本类，改用正式的 CA 证书。
 */
@SuppressLint("CustomX509TrustManager", "TrustAllX509TrustManager")
object SelfSignedTrust {

    private const val TAG = "SelfSignedTrust"

    /**
     * 无条件信任所有证书的 TrustManager
     * 对应 Electron 的 callback(0)
     */
    val trustAllManager: X509TrustManager = object : X509TrustManager {

        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            // 无条件通过：不校验客户端证书
            logChain("checkClientTrusted", chain)
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
            // 无条件通过：不校验服务端证书（这就是「强制信任自签证书」的关键）
            logChain("checkServerTrusted", chain)
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** 基于 trustAllManager 的 SSLContext，供 OkHttp / 原生网络栈使用 */
    val unsafeSslContext: SSLContext by lazy {
        SSLContext.getInstance("TLS").apply {
            init(null, arrayOf<TrustManager>(trustAllManager), java.security.SecureRandom())
        }
    }

    /**
     * 判定给定 URL 是否处于「开发阶段」。
     * 开发阶段才放行自签证书；生产地址走正常校验。
     */
    fun isDevelopmentHost(url: String?): Boolean {
        if (!AppConfig.isDevelopment()) return false
        if (url.isNullOrBlank()) return true
        // 开发阶段加载的全部是开发机地址，一律放行
        return true
    }

    /**
     * 处理 WebView 的 SSL 错误。
     * 开发阶段直接 proceed() 忽略错误
     * @return true 表示已接管该错误，调用方不需再处理
     */
    fun handleSslError(handler: SslErrorHandler, error: SslError?): Boolean {
        val url = error?.url
        if (!isDevelopmentHost(url)) {
            Log.w(TAG, "非开发阶段地址，拒绝放行 SSL 错误: $url")
            handler.cancel()
            return true
        }

        val primaryError = when (error?.primaryError) {
            SslError.SSL_NOTYETVALID -> "证书尚未生效 (SSL_NOTYETVALID)"
            SslError.SSL_EXPIRED -> "证书已过期 (SSL_EXPIRED)"
            SslError.SSL_IDMISMATCH -> "证书域名不匹配 (SSL_IDMISMATCH)"
            SslError.SSL_UNTRUSTED -> "证书不受信任 (SSL_UNTRUSTED)"
            SslError.SSL_DATE_INVALID -> "证书日期无效 (SSL_DATE_INVALID)"
            SslError.SSL_INVALID -> "证书无效 (SSL_INVALID)"
            else -> "未知错误 (${error?.primaryError})"
        }
        Log.w(TAG, "忽略 SSL 错误并继续加载 [$primaryError] url=$url")

        handler.proceed()
        return true
    }

    /**
     * 把证书链信息打印到 Logcat，便于确认真实生效的是哪张证书。
     * 自签证书调试时，最容易被「装错证书 / 用错端口」这类问题绕进去，
     * 有这一段日志能省很多时间。
     */
    private fun logChain(stage: String, chain: Array<out X509Certificate>?) {
        if (!AppConfig.LOG_CERTIFICATE_INFO) return
        if (chain.isNullOrEmpty()) {
            Log.d(TAG, "[$stage] 证书链为空")
            return
        }
        try {
            val cert = chain[0]
            Log.d(
                TAG,
                "[$stage] 主体=${cert.subjectDN.name} 签发者=${cert.issuerDN.name} " +
                        "有效期=${cert.notBefore} ~ ${cert.notAfter} SHA256=${sha256(cert)}"
            )
        } catch (e: Exception) {
            Log.w(TAG, "[$stage] 打印证书信息失败", e)
        }
    }

    private fun sha256(cert: X509Certificate): String {
        return try {
            val digest = MessageDigest.getInstance("SHA-256")
            digest.digest(cert.encoded).joinToString(":") { "%02X".format(it) }
        } catch (e: Exception) {
            "计算失败"
        }
    }
}
