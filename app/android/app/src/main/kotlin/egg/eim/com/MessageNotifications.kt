package egg.eim.com

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

private const val MESSAGE_CHANNEL_ID = "eim_messages"
private const val SERVICE_CHANNEL_ID = "eim_keepalive"
private const val FOREGROUND_NOTIFICATION_ID = 1001

@Suppress("DEPRECATION")
private fun legacyNotificationBuilder(context: Context): Notification.Builder =
    Notification.Builder(context)

/**
 * 通知桥：Flutter 侧通过 `egg.eim.com/notifications` 调用。
 *
 * - 只做本地通知（NotificationManager）与一个保活前台服务，
 *   不接入 FCM / 个推 / 极光等推送 SDK；
 * - 进程被用户手动杀掉后不会推送，只覆盖「离开 App 但没杀后台」的场景。
 */
object MessageNotifications {
    fun register(flutterEngine: FlutterEngine, activity: Activity) {
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, "egg.eim.com/notifications")
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "startForeground" -> {
                        EimKeepAliveService.start(activity)
                        result.success(null)
                    }
                    "stopForeground" -> {
                        EimKeepAliveService.stop(activity)
                        result.success(null)
                    }
                    "show" -> {
                        val id = call.argument<Int>("id") ?: 2001
                        val title = call.argument<String>("title") ?: "新消息"
                        val body = call.argument<String>("body") ?: ""
                        show(activity, id, title, body)
                        result.success(null)
                    }
                    "cancel" -> {
                        val id = call.argument<Int>("id") ?: 2001
                        val manager =
                            activity.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                        manager?.cancel(id)
                        result.success(null)
                    }
                    else -> result.notImplemented()
                }
            }
    }

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(MESSAGE_CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    MESSAGE_CHANNEL_ID,
                    "新消息提醒",
                    NotificationManager.IMPORTANCE_HIGH
                )
            )
        }
        if (manager.getNotificationChannel(SERVICE_CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    SERVICE_CHANNEL_ID,
                    "消息接收服务",
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
    }

    fun show(context: Context, id: Int, title: String, body: String) {
        val manager =
            context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        ensureChannels(context)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, MESSAGE_CHANNEL_ID)
        } else {
            legacyBuilder(context)
        }
        val notification = builder
            .setContentTitle(title)
            .setContentText(body)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setAutoCancel(true)
            .setContentIntent(openAppIntent(context, id))
            .setPriority(Notification.PRIORITY_HIGH)
            .build()
        try {
            manager.notify(id, notification)
        } catch (_: Exception) {
            // 通知权限被拒绝时不崩溃，消息仍可在应用内看到。
        }
    }

    fun openAppIntent(context: Context, requestCode: Int): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        return PendingIntent.getActivity(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    @Suppress("DEPRECATION")
    private fun legacyBuilder(context: Context): Notification.Builder =
        Notification.Builder(context)
}

/**
 * 保活前台服务：App 退到后台时启动，抬高进程优先级，
 * 让 Dart 侧的 WebSocket 继续收消息。回到前台立即停止。
 */
class EimKeepAliveService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForeground(FOREGROUND_NOTIFICATION_ID, buildNotification())
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return START_STICKY
    }

    private fun buildNotification(): Notification {
        MessageNotifications.ensureChannels(this)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, SERVICE_CHANNEL_ID)
        } else {
            legacyNotificationBuilder(this)
        }
        return builder
            .setContentTitle("EIM 正在运行")
            .setContentText("保持消息接收，离开 App 后仍可收到提醒")
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(MessageNotifications.openAppIntent(this, FOREGROUND_NOTIFICATION_ID))
            .setOngoing(true)
            .build()
    }

    companion object {
        fun start(context: Context) {
            val intent = Intent(context, EimKeepAliveService::class.java)
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            } catch (_: Exception) {
                // Android 12+ 在后台启动前台服务可能被系统拒绝，忽略即可。
            }
        }

        fun stop(context: Context) {
            try {
                context.stopService(Intent(context, EimKeepAliveService::class.java))
            } catch (_: Exception) {
            }
        }
    }
}
