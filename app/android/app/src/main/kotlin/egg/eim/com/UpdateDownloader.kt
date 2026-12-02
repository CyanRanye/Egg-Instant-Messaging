package egg.eim.com

import android.Manifest
import android.app.DownloadManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

/**
 * APP 热更新安装包下载：使用 Android 原生 DownloadManager。
 *
 * Dart 侧通过 enqueue / query / cancel 三个方法驱动，并轮询进度展示进度条。
 */
object UpdateDownloader {
    private const val CHANNEL = "egg.eim.com/update_download"

    fun register(engine: FlutterEngine, context: Context) {
        val channel = MethodChannel(engine.dartExecutor.binaryMessenger, CHANNEL)
        channel.setMethodCallHandler { call, result ->
            when (call.method) {
                "enqueue" -> {
                    try {
                        val url = call.argument<String>("url")
                        val fileName = sanitize(call.argument<String>("fileName") ?: "eim-update.apk")
                        if (url.isNullOrBlank()) {
                            result.error("INVALID_URL", "下载地址为空", null)
                            return@setMethodCallHandler
                        }
                        // Android 9 及以下写公共 Downloads 目录需要存储权限
                        if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P &&
                            context.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
                            PackageManager.PERMISSION_GRANTED
                        ) {
                            result.error("NO_PERMISSION", "请先授予存储权限后再下载", null)
                            return@setMethodCallHandler
                        }
                        val request = DownloadManager.Request(Uri.parse(url))
                            .setTitle(fileName)
                            .setDescription("正在下载 EIM 安装包")
                            .setMimeType("application/vnd.android.package-archive")
                            .setNotificationVisibility(
                                DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                            )
                            .setDestinationInExternalPublicDir(
                                Environment.DIRECTORY_DOWNLOADS,
                                fileName
                            )
                            .setAllowedOverMetered(true)
                            .setAllowedOverRoaming(false)
                        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                        result.success(manager.enqueue(request))
                    } catch (e: Exception) {
                        result.error("ENQUEUE_FAILED", e.message, null)
                    }
                }
                "query" -> {
                    try {
                        val id = call.argument<Number>("id")?.toLong()
                        if (id == null) {
                            result.error("INVALID_ID", "下载任务不存在", null)
                            return@setMethodCallHandler
                        }
                        result.success(query(context, id))
                    } catch (e: Exception) {
                        result.error("QUERY_FAILED", e.message, null)
                    }
                }
                "cancel" -> {
                    try {
                        val id = call.argument<Number>("id")?.toLong()
                        if (id != null) {
                            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                            manager.remove(id)
                        }
                        result.success(true)
                    } catch (e: Exception) {
                        result.error("CANCEL_FAILED", e.message, null)
                    }
                }
                else -> result.notImplemented()
            }
        }
    }

    private fun query(context: Context, id: Long): Map<String, Any>? {
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        manager.query(DownloadManager.Query().setFilterById(id)).use { cursor ->
            if (!cursor.moveToFirst()) return null
            val status = cursor.getInt(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)
            )
            val received = cursor.getLong(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
            )
            val total = cursor.getLong(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
            )
            val reason = cursor.getInt(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON)
            )
            val localUri = cursor.getString(
                cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_LOCAL_URI)
            )
            val state = when (status) {
                DownloadManager.STATUS_PENDING -> "pending"
                DownloadManager.STATUS_RUNNING -> "running"
                DownloadManager.STATUS_SUCCESSFUL -> "successful"
                DownloadManager.STATUS_PAUSED -> "paused"
                DownloadManager.STATUS_FAILED -> "failed"
                else -> "unknown"
            }
            return mapOf(
                "state" to state,
                "received" to received,
                "total" to total,
                "reason" to reason,
                "localUri" to (localUri ?: "")
            )
        }
    }

    private fun sanitize(name: String): String {
        return name.replace('/', '_').replace('\\', '_').trim().ifEmpty { "eim-update.apk" }
    }
}
