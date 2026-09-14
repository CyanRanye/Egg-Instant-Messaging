package com.im.eimapp

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.webkit.CookieManager
import android.webkit.ValueCallback
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.im.eimapp.config.AppConfig
import com.im.eimapp.ui.theme.EimAppTheme
import com.im.eimapp.util.NetworkUtils
import com.im.eimapp.web.EimChromeClient
import com.im.eimapp.web.LifecycleBridge
import com.im.eimapp.web.SpeechBridge
import com.im.eimapp.web.WebViewFactory

/**
 * APP 端主界面
 */
class MainActivity : ComponentActivity() {

    companion object {
        private const val TAG = "MainActivity"
    }

    /** 当前 WebView 实例 */
    private var webView: WebView? = null

    /** 页面地址，onCreate 时解析一次 */
    private var pageUrl: String = ""

    /** 文件选择回调（页面的 <input type="file"> 需要） */
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    /** 待回调的前端权限申请结果（权限管理桥在用），仅允许同时挂一个 */
    private var pendingPermissionsResult: ((Map<String, Boolean>) -> Unit)? = null

    /** 点语音识别时发现 RECORD_AUDIO 未授权，等授权后再启动识别 */
    private var pendingStartSpeech = false

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = filePathCallback ?: return@registerForActivityResult
        callback.onReceiveValue(WebChromeClientShim.extractUris(result.data))
        filePathCallback = null
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        result.forEach { (perm, granted) ->
            Log.d(TAG, "权限 $perm 授权结果: $granted")
        }
        // 通知前端刷新权限状态（EimChromeClient 会重新读取真实状态推给页面）
        pendingPermissionsResult?.invoke(emptyMap())
        pendingPermissionsResult = null

        // 语音识别等权限：授权完成后立即启动原生识别
        if (pendingStartSpeech) {
            pendingStartSpeech = false
            // 用前台 Activity 上下文创建 SpeechRecognizer，部分系统才能正确路由麦克风
            SpeechBridge.start(this, webView)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // 解析页面地址：与 Electron 一致，日志里打印实际加载地址便于排错
        val detectedIp = NetworkUtils.getLocalIpv4()
        pageUrl = AppConfig.buildPageUrl(detectedIp)
        Log.i(TAG, "========================================")
        Log.i(TAG, "运行模式: ${if (AppConfig.isDevelopment()) "开发调试" else "生产"}")
        Log.i(TAG, "本机 IPv4: ${detectedIp ?: "未探测到"}")
        Log.i(TAG, "页面地址: $pageUrl")
        Log.i(TAG, "========================================")

        // 运行时申请媒体权限（语音通话必需）
        requestMediaPermissions()

        setContent {
            EimAppTheme {
                AppShell(
                    pageUrl = pageUrl,
                    onWebViewCreated = { webView = it },
                    onFileChooser = { callback, params ->
                        filePathCallback = callback
                        fileChooserLauncher.launch(
                            WebChromeClientShim.createFileChooserIntent(params)
                        )
                    },
                    onWebViewRef = { webView = it }
                )
            }
        }
    }

    /**
     * 申请录音 / 摄像头权限。
     * getUserMedia 依赖这些权限，缺少会导致语音通话静默失败。
     */
    private fun requestMediaPermissions() {
        val needed = mutableListOf<String>()

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.RECORD_AUDIO
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
            != PackageManager.PERMISSION_GRANTED
        ) {
            needed += Manifest.permission.CAMERA
        }

        if (needed.isNotEmpty()) {
            Log.d(TAG, "申请运行时权限: $needed")
            permissionLauncher.launch(needed.toTypedArray())
        }
    }

    /**
     * 前端「权限管理」侧栏触发的真实安卓运行时权限申请。
     *
     * 由 EimChromeClient.onJsPrompt 桥转发到这里：只申请尚未授权的权限，
     * 完成后回调 onResult 触发前端刷新（EimChromeClient 会重新读取真实状态推给页面）。
     *
     * @param manifests 需要申请的真实 Manifest 权限
     * @param onResult 申请流程结束后的回调（入参仅为占位，前端以重新读取状态为准）
     */
    fun requestNativePermissions(manifests: Array<String>, onResult: (Map<String, Boolean>) -> Unit) {
        val needed = manifests.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }

        if (needed.isEmpty()) {
            Log.d(TAG, "所有权限均已授权: ${manifests.toList()}")
            onResult(emptyMap())
            return
        }

        Log.d(TAG, "前端请求申请权限: $needed")
        pendingPermissionsResult = onResult
        permissionLauncher.launch(needed.toTypedArray())
    }

    /**
     * 前端「语音转文字 / 听写」触发的原生语音识别启动。
     *
     * 由 EimChromeClient.onJsPrompt（EIM_SPEECH:start）转发到这里。
     * 先确保 RECORD_AUDIO 已授权（没有就先弹系统授权，授权完成后由
     * permissionLauncher 回调自动启动），随后直接驱动系统 SpeechRecognizer，
     * 识别结果经 SpeechBridge 推回前端。
     */
    fun startSpeech() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
            != PackageManager.PERMISSION_GRANTED
        ) {
            Log.d(TAG, "语音识别需要 RECORD_AUDIO，先申请授权")
            pendingStartSpeech = true
            permissionLauncher.launch(arrayOf(Manifest.permission.RECORD_AUDIO))
            return
        }
        // 用前台 Activity 上下文创建 SpeechRecognizer，部分系统才能正确路由麦克风
        SpeechBridge.start(this, webView)
    }

    /** 前端松开语音按钮时调用的原生语音识别停止 */
    fun stopSpeech() {
        SpeechBridge.stop()
    }

    /**
     * 返回键处理
     *
     * 策略：先问前端能不能消费（关抽屉 / 从聊天屏退回列表屏），
     * 前端说不行就说明已经停在应用根层，直接退到后台（保留进程，
     * 桌面可见，下次进入直接回到主界面），不返回登录页。
     *
     * 说明：以往走 wv.goBack() 会沿 WebView 的 SPA 历史一路回退，
     * 结果就是「在主页按返回竟回到登录页」。而本 SPA 的层级切换
     * 全由前端内部状态管理、已能正确消费返回键，因此这里无需
     * 再回退网页历史，root 态直接后台化应用即可。
     *
     * 前端是异步回答的（evaluateJavascript 回调），而 BackHandler
     * 要求同步返回是否拦截，所以这里固定「拦截」，拿到前端结果后
     * 再决定要不要手动执行后台化。
     */
    fun handleBackPressed() {
        val wv = webView

        if (wv == null) {
            moveTaskToBack(true)
            return
        }

        LifecycleBridge.requestBack(wv) { consumed ->
            if (consumed) {
                Log.d(TAG, "返回键已被页面消费")
                return@requestBack
            }

            // 页面处理不了，说明已到应用根层：退到后台（保留后台），不返回登录页
            Log.d(TAG, "返回键：应用根层，退到后台")
            moveTaskToBack(true)
        }
    }

    /** 供 Compose 内部查询网页历史状态 */
    fun canGoBack(): Boolean = webView?.canGoBack() == true

    /**
     * 返回键统一交给 Compose 的 BackHandler 处理，
     * 这里仅保留兜底逻辑（Compose 未接管时）。
     */
    @Deprecated("由 Compose BackHandler 接管")
    override fun onBackPressed() {
        handleBackPressed()
    }

    /**
     * 回到前台：通知页面补发心跳。
     *
     * WebView 在后台期间定时器被系统冻结，前端心跳会停摆。
     * 服务端在线键 TTL 只有 150 秒，超时即判定离线，
     * 恢复后设备校验会返回 false 并误报「账号在其他设备登录」。
     * 因此这里必须主动通知页面立即补一次心跳。
     */
    override fun onResume() {
        super.onResume()
        Log.d(TAG, "onResume：通知页面回到前台")
        LifecycleBridge.notifyForeground(webView)
    }

    /**
     * 进入后台：通知页面暂停轮询，并把 Cookie 落盘。
     *
     * Cookie 落盘是关键：WebView 的 Cookie 先写内存、再异步写 SQLite。
     * 进入后台后进程随时可能被系统回收，必须在这里强制 flush，
     * 否则 refreshToken 可能丢失，下次冷启动就会掉登录态。
     */
    override fun onPause() {
        Log.d(TAG, "onPause：通知页面进入后台并落盘 Cookie")
        LifecycleBridge.notifyBackground(webView)
        CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onDestroy() {
        WebViewFactory.destroy(webView)
        webView = null
        super.onDestroy()
    }
}

/**
 * 应用外壳：WebView 容器 + 进度条 + 首次加载遮罩 + 错误重试界面
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun AppShell(
    pageUrl: String,
    onWebViewCreated: (WebView) -> Unit,
    onFileChooser: (
        ValueCallback<Array<Uri>>,
        android.webkit.WebChromeClient.FileChooserParams
    ) -> Unit,
    onWebViewRef: (WebView) -> Unit
) {
    val context = LocalContext.current
    val activity = context as MainActivity

    var loadingProgress by remember { mutableIntStateOf(0) }
    var isPageLoading by remember { mutableStateOf(true) }
    var hasError by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }
    var retryCount by remember { mutableIntStateOf(0) }

    /** 持有 WebView 引用，供返回键与重试按钮使用 */
    val webViewRef = remember { mutableStateOf<WebView?>(null) }

    // 解析主机名，用于区分内链 / 外链
    val allowedHost = remember(pageUrl) {
        runCatching { Uri.parse(pageUrl).host ?: "" }.getOrDefault("")
    }

    // 返回键：先问前端（抽屉 / 聊天屏），再回退历史，最后关闭 Activity
    // 固定 enabled=true 拦截事件；真正的分支由 handleBackPressed 内部决定
    BackHandler(enabled = true) {
        activity.handleBackPressed()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                WebViewFactory.create(ctx).also { wv ->
                    WebViewFactory.attachClient(
                        webView = wv,
                        activity = activity,
                        allowedHost = allowedHost,
                        onPageStarted = {
                            isPageLoading = true
                            hasError = false
                            loadingProgress = 0
                        },
                        onPageFinished = {
                            isPageLoading = false
                        },
                        onPageError = { code, desc ->
                            isPageLoading = false
                            if (retryCount < AppConfig.MAX_RETRY_COUNT) {
                                retryCount++
                                Log.w("AppShell", "加载失败(code=$code)，第 $retryCount 次自动重试")
                                wv.postDelayed({ wv.reload() }, 1200L)
                            } else {
                                hasError = true
                                errorText = "错误码 $code\n$desc"
                            }
                        }
                    )

                    wv.webChromeClient = EimChromeClient(
                        context = ctx.applicationContext,
                        onProgress = { loadingProgress = it },
                        onFileChooser = onFileChooser,
                        onRequestPermissions = { manifests, onResult ->
                            activity.requestNativePermissions(manifests, onResult)
                        },
                        onStartSpeech = { activity.startSpeech() },
                        onStopSpeech = { activity.stopSpeech() }
                    )

                    webViewRef.value = wv
                    onWebViewRef(wv)
                    onWebViewCreated(wv)

                    Log.i("AppShell", "加载页面: $pageUrl")
                    wv.loadUrl(pageUrl)
                }
            }
        )

        // ---- 顶部加载进度条 ----
        AnimatedVisibility(
            visible = isPageLoading,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            if (loadingProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadingProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .systemBarsPadding()
                )
            }
        }

        // ---- 首次加载遮罩（尚未拿到进度时）----
        if (isPageLoading && loadingProgress == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text(
                        text = "正在连接服务器…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Color(0xFF5F5E5A)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = pageUrl,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF888780),
                        textAlign = TextAlign.Center
                    )
                }
            }
        }

        // ---- 错误页面 ----
        if (hasError) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.White),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = "无法连接服务器",
                        style = MaterialTheme.typography.titleMedium,
                        color = Color(0xFF2C2C2A)
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = errorText,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF5F5E5A),
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = {
                        hasError = false
                        retryCount = 0
                        webViewRef.value?.reload()
                    }) {
                        Text("重新加载")
                    }
                }
            }
        }
    }
}
