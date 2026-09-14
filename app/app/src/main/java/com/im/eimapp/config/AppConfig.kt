package com.im.eimapp.config

/**
 * APP 端全局配置
 * 架构说明：APP 端采用「URL 套壳」模式 —— 原生层只作为 WebView 容器，
 * 加载远端 Vue3 页面，业务逻辑全部由前端承载
 */
object AppConfig {

    // ============================================================
    // 远端页面地址
    // ============================================================

    /**
     * 运行时自动探测本机 IPv4 地址，拼接页面地址
     * 手机上，「本机 IPv4」是手机自身的局域网地址，并不是页面服务器地址。
     * 因此真机调试时应当把地址指向「开发机」
     *
     * 两种用法：
     *  显式指定开发机 IP：直接填 DEV_SERVER_HOST
     *  留空则回退到自动探测
     */
    const val DEV_SERVER_HOST: String = "192.168.0.105"        // 例如 "192.168.1.100"，留空表示自动探测
    /** 开发阶段：Vite 前端开发服务器端口 */
    const val DEV_SERVER_PORT: Int = 5173
    /** 开发阶段：是否使用 HTTPS（Vite 开发服务器默认开启 https） */
    const val DEV_USE_HTTPS: Boolean = true
    /** 开发阶段：登录页路径 */
    const val DEV_ENTRY_PATH: String = "/app/login"

    /**
     * 【生产阶段】固定域名方式
     *
     * 部署上线后，页面由 Nginx 托管，直接使用固定域名接入。
     * 使用时把 [USE_PRODUCTION] 置为 true 即可切换到该地址。
     */
    const val PROD_HOST: String = "im.example.com"
    const val PROD_PORT: Int = 0                  // 0 表示使用协议默认端口
    const val PROD_USE_HTTPS: Boolean = true
    const val PROD_ENTRY_PATH: String = "/app/login"

    /**
     * 开关：true = 使用生产域名；false = 使用开发阶段地址
     */
    const val USE_PRODUCTION: Boolean = false

    // ============================================================
    // 运行时行为
    // ============================================================

    /** 加载超时（毫秒）：超时后展示错误页并允许重试 */
    const val LOAD_TIMEOUT_MS: Long = 30_000L

    /** 页面加载失败时的最大自动重试次数 */
    const val MAX_RETRY_COUNT: Int = 2

    /** 是否开启 WebView 远程调试（chrome://inspect），仅开发阶段开启 */
    const val ENABLE_WEBVIEW_DEBUG: Boolean = true

    /** 是否把证书链信息打印到 Logcat，便于排查自签证书问题 */
    const val LOG_CERTIFICATE_INFO: Boolean = true

    // ============================================================
    // 页面地址解析
    // ============================================================

    /**
     * 构造最终加载的页面地址。
     * @param detectedIp 自动探测到的 IPv4 地址（可为 null）
     * @return 完整的页面 URL，形如 https://192.168.1.100:5173/login
     */
    fun buildPageUrl(detectedIp: String?): String {
        val host: String
        val port: Int
        val useHttps: Boolean
        val path: String

        if (USE_PRODUCTION) {
            host = PROD_HOST
            port = PROD_PORT
            useHttps = PROD_USE_HTTPS
            path = PROD_ENTRY_PATH
        } else {
            // 优先使用显式配置的开发机 IP，其次回退到自动探测结果
            host = DEV_SERVER_HOST.ifBlank { detectedIp ?: "localhost" }
            port = DEV_SERVER_PORT
            useHttps = DEV_USE_HTTPS
            path = DEV_ENTRY_PATH
        }

        val scheme = if (useHttps) "https" else "http"
        val portPart = if (port > 0) ":$port" else ""
        return "$scheme://$host$portPart$path"
    }

    /**
     * 该地址是否属于「开发阶段」的调试地址。
     * 用于决定是否放宽证书校验、是否开启调试开关等。
     */
    fun isDevelopment(): Boolean = !USE_PRODUCTION
}
