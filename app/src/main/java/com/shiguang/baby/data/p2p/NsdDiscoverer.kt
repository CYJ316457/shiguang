package com.shiguang.baby.data.p2p

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import java.net.Inet4Address
import java.net.NetworkInterface

/** 本机局域网 IPv4 地址（回环除外），用于页面展示手动连接地址。 */
object LocalAddresses {
    fun get(): List<String> {
        val out = mutableListOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return out
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        addr.hostAddress?.let { out += it }
                    }
                }
            }
        }
        return out.distinct()
    }
}

/** NSD 服务名 = 设备展示名。 */
object DeviceNames {
    /** "拾光·" + 型号前 20 字符（总计 <= 23 字符，符合 mDNS 服务名长度限制）。 */
    fun generate(model: String): String = "拾光·" + model.trim().take(20)
}

data class P2pDevice(
    val serviceName: String,
    val host: String,
    val port: Int
)

/** NsdManager 封装：注册自己 + 发现对方。NSD 依赖 Android 运行时，JVM 不可测（编译 + 模拟器实测兜底）。 */
class NsdDiscoverer(private val context: Context) {

    private val nsdManager: NsdManager? by lazy {
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }

    private var registrationListener: NsdManager.RegistrationListener? = null
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    /** 返回是否成功发起注册（NSD 不可用时 false）。 */
    fun startRegister(serviceName: String, port: Int): Boolean {
        val manager = nsdManager ?: return false
        val info = NsdServiceInfo().apply {
            this.serviceName = serviceName
            this.serviceType = SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onUnregistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {}
            override fun onServiceUnregistered(serviceInfo: NsdServiceInfo) {}
        }
        registrationListener = listener
        return try {
            manager.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener)
            true
        } catch (_: Exception) {
            registrationListener = null
            false
        }
    }

    fun stopRegister() {
        val listener = registrationListener ?: return
        registrationListener = null
        runCatching { nsdManager?.unregisterService(listener) }
    }

    /** 发现并解析对端设备；解析完成的设备累积去重后发射（掉线由 onServiceLost 移除）。 */
    fun discover(): Flow<List<P2pDevice>> = callbackFlow {
        val manager = nsdManager
        if (manager == null) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val found = linkedMapOf<String, P2pDevice>()
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(serviceType: String) {}
            override fun onDiscoveryStopped(serviceType: String) {}
            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                trySend(emptyList())
            }
            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                // Android 限制：同一时刻只允许一个 resolveService 进行中，并发调用会直接失败。
                // 本 App 场景为两台手机互发现（对端至多 1 个服务），实际不会并发；
                // 若极端情况下并发失败，onResolveFailed 静默丢弃，等对端 mDNS 重新宣告
                // 触发新一轮 found 事件时重试兜底。
                val resolveListener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val host = info.host?.hostAddress ?: return
                        found[info.serviceName] = P2pDevice(info.serviceName, host, info.port)
                        trySend(found.values.toList())
                    }
                }
                runCatching { manager.resolveService(serviceInfo, resolveListener) }
            }
            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                found.remove(serviceInfo.serviceName)
                trySend(found.values.toList())
            }
        }
        discoveryListener = listener
        try {
            manager.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (_: Exception) {
            trySend(emptyList())
        }
        awaitClose {
            runCatching { discoveryListener?.let { manager.stopServiceDiscovery(it) } }
            discoveryListener = null
        }
    }

    fun stopDiscover() {
        val listener = discoveryListener ?: return
        discoveryListener = null
        runCatching { nsdManager?.stopServiceDiscovery(listener) }
    }

    companion object {
        const val SERVICE_TYPE = "_shiguang._tcp."
    }
}
