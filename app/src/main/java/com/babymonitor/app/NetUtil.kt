package com.babymonitor.app

import java.net.Inet4Address
import java.net.NetworkInterface

object NetUtil {
    /** The phone's Wi-Fi (private) IPv4 address, e.g. 192.168.1.23, or null if not found. */
    fun localIpv4(): String? = runCatching {
        NetworkInterface.getNetworkInterfaces()
            ?.toList()
            .orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .firstOrNull { it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()
}
