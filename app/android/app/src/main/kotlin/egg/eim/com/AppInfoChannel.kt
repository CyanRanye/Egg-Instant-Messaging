package egg.eim.com

import android.content.Context
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * APP 版本信息：读取 PackageManager 的 versionName。
 *
 * Flutter 构建会把 pubspec.yaml 的 version 写入 versionName，
 * 因此这里返回的就是 pubspec.yaml 中的版本号。
 */
object AppInfoChannel {
    private const val CHANNEL = "egg.eim.com/app_info"

    fun register(engine: FlutterEngine, context: Context) {
        MethodChannel(engine.dartExecutor.binaryMessenger, CHANNEL)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "getVersion" -> {
                        try {
                            val info = context.packageManager.getPackageInfo(
                                context.packageName,
                                0
                            )
                            result.success(info.versionName ?: "")
                        } catch (e: Exception) {
                            result.error("VERSION_FAILED", e.message, null)
                        }
                    }
                    else -> result.notImplemented()
                }
            }
    }
}
