package egg.eim.com

import android.Manifest
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel

class MainActivity : FlutterActivity() {
    private val channelName = "egg.eim.com/location"

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, channelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "getCurrentLocation" -> getCurrentLocation(result)
                    else -> result.notImplemented()
                }
            }
        flutterEngine.platformViewsController.registry.registerViewFactory(
            "eim/map_webview",
            MapWebViewFactory(flutterEngine.dartExecutor.binaryMessenger)
        )
        UpdateDownloader.register(flutterEngine, this)
        AppInfoChannel.register(flutterEngine, this)
        MessageNotifications.register(flutterEngine, this)
    }

    private fun hasLocationPermission(): Boolean {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
        return fine || coarse
    }

    /**
     * 取一次当前位置：优先返回系统缓存位置，没有缓存时请求单次更新。
     * 权限由 Dart 侧的 permission_handler 负责申请，这里只做最终校验。
     */
    private fun getCurrentLocation(result: MethodChannel.Result) {
        if (!hasLocationPermission()) {
            result.error("NO_PERMISSION", "Location permission not granted", null)
            return
        }
        val manager = getSystemService(LOCATION_SERVICE) as? LocationManager
        if (manager == null) {
            result.error("NO_SERVICE", "Location service unavailable", null)
            return
        }

        val gpsEnabled = manager.isProviderEnabled(LocationManager.GPS_PROVIDER)
        val networkEnabled = manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        if (!gpsEnabled && !networkEnabled) {
            result.error("DISABLED", "Location service disabled", null)
            return
        }

        // 先用系统缓存，通常可以立即返回，避免等待卫星定位。
        val lastKnown = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).mapNotNull { provider ->
            try {
                manager.getLastKnownLocation(provider)
            } catch (_: SecurityException) {
                null
            } catch (_: Exception) {
                null
            }
        }.maxByOrNull { it.time }
        if (lastKnown != null) {
            result.success(
                mapOf("latitude" to lastKnown.latitude, "longitude" to lastKnown.longitude)
            )
            return
        }

        val provider = if (networkEnabled) {
            LocationManager.NETWORK_PROVIDER
        } else {
            LocationManager.GPS_PROVIDER
        }
        val handler = Handler(Looper.getMainLooper())
        var finished = false

        val listener = object : LocationListener {
            override fun onLocationChanged(location: Location) {
                if (finished) return
                finished = true
                manager.removeUpdates(this)
                result.success(
                    mapOf("latitude" to location.latitude, "longitude" to location.longitude)
                )
            }

            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}

            override fun onProviderEnabled(provider: String) {}

            override fun onProviderDisabled(provider: String) {}
        }

        try {
            manager.requestSingleUpdate(provider, listener, Looper.getMainLooper())
            handler.postDelayed({
                if (finished) return@postDelayed
                finished = true
                manager.removeUpdates(listener)
                result.error("TIMEOUT", "Location request timed out", null)
            }, 8000)
        } catch (e: SecurityException) {
            result.error("NO_PERMISSION", e.message, null)
        } catch (e: Exception) {
            result.error("FAILED", e.message, null)
        }
    }
}
