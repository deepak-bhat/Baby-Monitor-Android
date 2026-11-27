package com.babymonitor.app.parent

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import com.babymonitor.app.baby.BabyStreamer
import java.net.Inet4Address
import java.net.InetAddress

data class BabyDevice(val name: String, val host: String, val port: Int)

/** Finds baby phones on the Wi-Fi via mDNS (NSD). Calls [onChanged] (on a background thread) when the list changes. */
class NsdDiscovery(
    context: Context,
    private val onChanged: (List<BabyDevice>) -> Unit,
) {
    private val tag = "NsdDiscovery"
    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val lock = Any()
    private val found = LinkedHashMap<String, BabyDevice>()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var listener: NsdManager.DiscoveryListener? = null

    fun start() {
        synchronized(lock) {
            if (listener != null) return
        }
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}

            override fun onServiceFound(info: NsdServiceInfo) {
                if (!info.serviceType.contains("_babymon")) return
                synchronized(lock) { queue.addLast(info) }
                resolveNext()
            }

            override fun onServiceLost(info: NsdServiceInfo) {
                synchronized(lock) { found.remove(info.serviceName) }
                publish()
            }

            override fun onDiscoveryStopped(serviceType: String) {}

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                Log.w(tag, "start discovery failed: $errorCode")
                synchronized(lock) { listener = null }
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        }
        synchronized(lock) { listener = l }
        runCatching { nsd.discoverServices(BabyStreamer.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l) }
            .onFailure {
                Log.w(tag, "discoverServices threw", it)
                synchronized(lock) { listener = null }
            }
    }

    fun stop() {
        val l = synchronized(lock) {
            val x = listener
            listener = null
            queue.clear()
            found.clear()
            x
        }
        if (l != null) runCatching { nsd.stopServiceDiscovery(l) }
    }

    /** NSD can only resolve one service at a time, so resolve them one after another. */
    private fun resolveNext() {
        val next = synchronized(lock) {
            if (resolving) null else queue.removeFirstOrNull()?.also { resolving = true }
        } ?: return

        @Suppress("DEPRECATION")
        runCatching {
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                    Log.w(tag, "resolve failed: $errorCode")
                    resolveDone()
                }

                override fun onServiceResolved(info: NsdServiceInfo) {
                    val host = info.host
                    if (host != null) {
                        synchronized(lock) {
                            found[info.serviceName] =
                                BabyDevice(info.serviceName, formatHost(host), info.port)
                        }
                        publish()
                    }
                    resolveDone()
                }
            })
        }.onFailure {
            Log.w(tag, "resolveService threw", it)
            resolveDone()
        }
    }

    private fun resolveDone() {
        synchronized(lock) { resolving = false }
        resolveNext()
    }

    private fun publish() {
        onChanged(synchronized(lock) { found.values.toList() })
    }

    private fun formatHost(h: InetAddress): String {
        val addr = h.hostAddress ?: return ""
        return if (h is Inet4Address) addr else "[" + addr.substringBefore('%') + "]"
    }
}
