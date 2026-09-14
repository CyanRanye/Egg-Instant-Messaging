package com.im.eimapp.web

import android.Manifest
import android.os.Build

/**
 * 权限注册表
 *
 * 负责把前端「逻辑权限键」映射到「真实的安卓 Manifest 权限」，
 * 并计算每条逻辑权限的整体授权状态。
 *
 * 为什么需要这层映射：
 *   - 前端不想关心安卓版本差异（如 API 33 之前的存储权限叫
 *     READ_EXTERNAL_STORAGE，33 之后拆成了多个 READ_MEDIA_*）。
 *   - 一条逻辑权限（如「存储」）可能对应多个 Manifest 权限，
 *     整体状态 = 其中每个都被授予。
 *
 * 前端逻辑键：
 *   MICROPHONE  麦克风
 *   CAMERA      相机
 *   STORAGE     照片 / 视频 / 音频（存储）
 *   LOCATION    位置定位
 *   NOTIFICATION 通知
 */
object PermissionRegistry {

    const val KEY_MICROPHONE = "MICROPHONE"
    const val KEY_CAMERA = "CAMERA"
    const val KEY_STORAGE = "STORAGE"
    const val KEY_LOCATION = "LOCATION"
    const val KEY_NOTIFICATION = "NOTIFICATION"

    /** 前端「权限管理」页展示的全部逻辑权限，顺序即侧栏展示顺序 */
    fun allKeys(): List<String> = listOf(
        KEY_MICROPHONE,
        KEY_CAMERA,
        KEY_STORAGE,
        KEY_LOCATION,
        KEY_NOTIFICATION,
    )

    /**
     * 一条逻辑权限对应的 Manifest 权限。
     * 会随 Build.VERSION.SDK_INT 分版本返回。
     * 返回空列表表示当前系统无需（或不支持）申请该权限。
     */
    fun manifestsFor(key: String): List<String> {
        val sdk = Build.VERSION.SDK_INT
        return when (key) {
            KEY_MICROPHONE -> listOf(Manifest.permission.RECORD_AUDIO)
            KEY_CAMERA -> listOf(Manifest.permission.CAMERA)
            KEY_STORAGE ->
                if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                    listOf(
                        Manifest.permission.READ_MEDIA_IMAGES,
                        Manifest.permission.READ_MEDIA_VIDEO,
                        Manifest.permission.READ_MEDIA_AUDIO,
                    )
                } else {
                    listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                }
            KEY_LOCATION -> listOf(
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
            )
            KEY_NOTIFICATION ->
                if (sdk >= Build.VERSION_CODES.TIRAMISU) {
                    listOf(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    emptyList()
                }
            else -> emptyList()
        }
    }

    /**
     * 计算所有逻辑权限的授权状态。
     *
     * @param isGranted 判断某个 Manifest 权限是否已授予（如 checkSelfPermission）
     * @return 每条逻辑键的授权结果。当前系统无需申请的键（如旧版的通知）会返回 true。
     */
    fun buildStatusMap(isGranted: (String) -> Boolean): Map<String, Boolean> {
        return allKeys().associate { key ->
            val manifests = manifestsFor(key)
            // 逻辑权限「已授权」= 全部对应 Manifest 都已授予；
            // 无需申请的（空列表）视为已满足直接放行。
            val granted = manifests.isEmpty() || manifests.all { isGranted(it) }
            key to granted
        }
    }
}