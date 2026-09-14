package com.im.eimapp.util

import android.util.Log
import java.net.Inet4Address
import java.net.NetworkInterface

/**
 * 网络地址工具
 */
object NetworkUtils {

    private const val TAG = "NetworkUtils"

    /**
     * 获取本机局域网 IPv4 地址
     * @return 形如 192.168.1.100，取不到时返回 null
     */
    fun getLocalIpv4(): String? {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (nif in interfaces) {
                // 跳过未启用 / 回环 / 虚拟网卡
                if (!nif.isUp || nif.isLoopback || nif.isVirtual) continue

                for (addr in nif.inetAddresses) {
                    if (addr.isLoopbackAddress) continue
                    if (addr is Inet4Address && !addr.isLinkLocalAddress) {
                        val ip = addr.hostAddress
                        if (!ip.isNullOrBlank()) {
                            Log.d(TAG, "探测到局域网 IPv4: $ip (${nif.name})")
                            return ip
                        }
                    }
                }
            }
            Log.w(TAG, "未探测到可用的局域网 IPv4 地址")
            null
        } catch (e: Exception) {
            Log.e(TAG, "探测本机 IPv4 地址失败", e)
            null
        }
    }
}
