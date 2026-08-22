package com.shiguang.baby.data.p2p

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.callbackFlow
import java.net.Inet4Address
import java.net.NetworkInterface

/** 本机局域网 IPv4 地址，仅私有网段（RFC1918：10/8、172.16/12、192.168/16），蜂窝/公网地址不返回。
 *  热点场景：热点端与客户端分到的均是私有段地址，覆盖。用于页面展示手动连接地址。 */
object LocalAddresses {
    fun get(): List<String> {
        val preferred = mutableListOf<String>()
        val others = mutableListOf<String>()
        runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return emptyList()
            for (ni in interfaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val name = ni.name.lowercase()
                // VPN(tun/tap/ppp) 与蜂窝(rmnet)虚拟接口排后：展示给对方的地址应优先真实局域网网卡
                val deprioritize = name.startsWith("tun") || name.startsWith("tap") ||
                    name.startsWith("ppp") || name.startsWith("rmnet")
                for (addr in ni.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && addr.isSiteLocalAddress) {
                        addr.hostAddress?.let {
                            if (deprioritize) others += it else preferred += it
                        }
                    }
                }
            }
        }
        return (preferred + others).distinct()
    }
}

/** NSD 服务名工具：展示名生成 + 设备 id 后缀编解码。
 *  说明：deviceId 走服务名后缀而非 TXT 记录——公开的 TXT 读取接口
 *  NsdServiceInfo.getAttributes() 需 API 33+（getAttribute(String) 非公开 API），
 *  而服务名读写自 API 16 起全版本可用；id 入名还天然保证实例名唯一，避免 mDNS 自动改名。 */
object DeviceNames {
    /** "拾光·" + 型号前 20 字符（总计 <= 23 字符，符合 mDNS 服务名长度限制）。 */
    fun generate(model: String): String = "拾光·" + model.trim().take(20)

    /** 设备 id 取前 8 位 hex 并统一小写，用于入名与比较。 */
    fun shortId(deviceId: String): String = deviceId.take(8).lowercase()

    /** 注册用服务名 = 展示名 + "#" + 设备 id 前 8 位。 */
    fun toServiceName(displayName: String, deviceId: String): String =
        displayName + "#" + shortId(deviceId)

    /** 解析服务名 → (展示名, 设备 id 前缀)；无 "#" 后缀（老版本/其他服务）返回 null。 */
    fun parseServiceName(serviceName: String): Pair<String, String>? {
        val idx = serviceName.lastIndexOf('#')
        if (idx <= 0 || idx == serviceName.length - 1) return null
        return serviceName.substring(0, idx) to serviceName.substring(idx + 1)
    }
}

data class P2pDevice(
    /** 展示名（已去掉 #id 后缀）。 */
    val displayName: String,
    val host: String,
    val port: Int,
    /** 对端设备 id 前 8 位，T13 可展示。 */
    val deviceId: String
)

/** NsdManager 封装：注册自己 + 发现对方。NSD 依赖 Android 运行时，JVM 不可测（编译 + 模拟器实测兜底）。 */
class NsdDiscoverer(private val context: Context) {

    private val nsdManager: NsdManager? by lazy {
        context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    }

    private var registrationListener: NsdManager.RegistrationListener? = null

    /** 注册失败原因（null=无）。UI 收集呈现，否则用户无从排查"扫不到我"。 */
    val registrationError = MutableStateFlow<String?>(null)
    private var discoveryListener: NsdManager.DiscoveryListener? = null

    /** 返回是否成功发起注册（NSD 不可用时 false）。deviceId 编码进服务名后缀（#id8），
     *  供对端发现时过滤"自己"。 */
    fun startRegister(serviceName: String, port: Int, deviceId: String): Boolean {
        val manager = nsdManager ?: return false
        val info = NsdServiceInfo().apply {
            this.serviceName = DeviceNames.toServiceName(serviceName, deviceId)
            this.serviceType = SERVICE_TYPE
            this.port = port
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(serviceInfo: NsdServiceInfo) {}
            override fun onRegistrationFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                registrationError.value = "本机服务注册失败(code=$errorCode)，对方设备可能发现不了本机"
            }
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
        registrationError.value = null
        val listener = registrationListener ?: return
        registrationListener = null
        runCatching { nsdManager?.unregisterService(listener) }
    }

    /** 发现并解析对端设备；解析完成的设备累积去重后发射（掉线由 onServiceLost 移除）。
     *  myDeviceId 用于过滤自身设备（TXT 记录中 deviceId 相同即自己，跳过）。 */
    fun discover(myDeviceId: String): Flow<List<P2pDevice>> = callbackFlow {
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
                // 已解析过的服务不再重复 resolve。
                if (found.containsKey(serviceInfo.serviceName)) return
                // Android 限制：同一时刻只允许一个 resolveService 进行中，并发调用会直接失败。
                // 本 App 场景为两台手机互发现（对端至多 1 个服务），实际不会并发；
                // 若极端情况下并发失败，onResolveFailed 静默丢弃，等对端 mDNS 重新宣告
                // 触发新一轮 found 事件时重试兜底。
                val resolveListener = object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {}
                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val (displayName, deviceId) = DeviceNames.parseServiceName(info.serviceName)
                            ?: return // 无 #id 后缀（老版本/其他服务）不认
                        if (deviceId == DeviceNames.shortId(myDeviceId)) return // 自己，跳过
                        val host = info.host?.hostAddress ?: return
                        found[info.serviceName] = P2pDevice(displayName, host, info.port, deviceId)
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
            runCatching { manager.stopServiceDiscovery(listener) }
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
