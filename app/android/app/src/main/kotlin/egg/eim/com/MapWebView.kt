package egg.eim.com

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import io.flutter.plugin.common.BinaryMessenger
import io.flutter.plugin.common.MethodChannel
import io.flutter.plugin.common.StandardMessageCodec
import io.flutter.plugin.platform.PlatformView
import io.flutter.plugin.platform.PlatformViewFactory
import org.json.JSONObject

/** 创建嵌入 Flutter 的原生 WebView。 */
class MapWebViewFactory(private val messenger: BinaryMessenger) :
    PlatformViewFactory(StandardMessageCodec.INSTANCE) {

    override fun create(context: Context, viewId: Int, args: Any?): PlatformView {
        val params = args as? Map<*, *> ?: emptyMap<Any, Any>()
        return MapWebView(context, viewId, messenger, params)
    }
}

/**
 * 百度 H5 地图容器：加载 HTML、暴露 JS 桥，并提供 updateMarkers / setCenter 指令。
 *
 * 不引入 webview_flutter 等插件，直接使用平台视图，避免额外的 Gradle 依赖。
 */
@SuppressLint("SetJavaScriptEnabled", "AddJavascriptInterface")
class MapWebView(
    context: Context,
    viewId: Int,
    messenger: BinaryMessenger,
    params: Map<*, *>
) : PlatformView {

    private val webView = WebView(context)
    private val channel = MethodChannel(messenger, "eim/map_webview_$viewId")

    @Volatile
    private var mapReady = false

    init {
        webView.setBackgroundColor(Color.parseColor("#EFF5FF"))
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.loadWithOverviewMode = true
        webView.settings.useWideViewPort = true
        webView.settings.setSupportZoom(false)
        webView.webViewClient = WebViewClient()
        webView.addJavascriptInterface(Bridge(), "EimBridge")

        channel.setMethodCallHandler { call, result ->
            when (call.method) {
                "updateMarkers" -> {
                    val json = call.arguments as? String ?: "[]"
                    evaluate("setMarkers(${JSONObject.quote(json)})")
                    result.success(null)
                }
                "setCenter" -> {
                    val latitude = call.argument<Double>("latitude")
                    val longitude = call.argument<Double>("longitude")
                    val zoom = call.argument<Int>("zoom") ?: 15
                    if (latitude != null && longitude != null) {
                        evaluate("centerMap($longitude, $latitude, $zoom)")
                    }
                    result.success(null)
                }
                else -> result.notImplemented()
            }
        }

        val html = params["html"] as? String
        val baseUrl = params["baseUrl"] as? String ?: "https://localhost/"
        if (html != null) {
            webView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null)
        }
    }

    private fun evaluate(script: String) {
        webView.post { webView.evaluateJavascript(script, null) }
    }

    override fun getView(): View = webView

    override fun dispose() {
        channel.setMethodCallHandler(null)
        webView.removeJavascriptInterface("EimBridge")
        webView.loadUrl("about:blank")
        webView.destroy()
    }

    /** JS 回调到 Flutter；WebView 的 JS 桥线程不是主线程，统一切回主线程。 */
    inner class Bridge {
        @JavascriptInterface
        fun onMapReady() {
            mapReady = true
            webView.post { channel.invokeMethod("onMapReady", null) }
        }

        @JavascriptInterface
        fun onMarkerTap(username: String?) {
            webView.post { channel.invokeMethod("onMarkerTap", username ?: "") }
        }

        @JavascriptInterface
        fun onMapError(message: String?) {
            webView.post { channel.invokeMethod("onMapError", message ?: "地图加载失败") }
        }
    }
}
