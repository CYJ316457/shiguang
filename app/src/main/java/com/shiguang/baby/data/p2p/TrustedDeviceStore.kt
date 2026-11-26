package com.shiguang.baby.data.p2p

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

data class TrustedDevice(
    val deviceId: String,
    val displayName: String,
    val trustedAt: Long,
    val lastSeenAt: Long
)

/** 局域网信任设备白名单。信任只免配对码，不代替每次同步的人工确认。 */
interface TrustedDeviceStore {
    fun all(): List<TrustedDevice>
    fun find(deviceId: String): TrustedDevice?
    fun isTrusted(deviceId: String): Boolean
    fun trust(deviceId: String, displayName: String, now: Long = System.currentTimeMillis()): Boolean
    fun touch(deviceId: String, displayName: String, now: Long = System.currentTimeMillis()): Boolean
    fun remove(deviceId: String): Boolean
}

/**
 * 以 `filesDir/sync/trusted_devices.json` 持久化。
 * 设备 ID 复用 ANDROID_ID，仅作便利性白名单，不具备抗伪造能力。
 */
class FileTrustedDeviceStore(
    private val storeFile: File,
    private val onError: (Throwable) -> Unit = {}
) : TrustedDeviceStore {

    override fun all(): List<TrustedDevice> = synchronized(this) {
        readDevices()
            .values
            .sortedWith(compareByDescending<TrustedDevice> { it.lastSeenAt }.thenBy { it.deviceId })
    }

    override fun find(deviceId: String): TrustedDevice? = synchronized(this) {
        val normalized = normalizeId(deviceId)
        if (!isValidNormalizedId(normalized)) return null
        readDevices()[normalized]
    }

    override fun isTrusted(deviceId: String): Boolean = find(deviceId) != null

    override fun trust(deviceId: String, displayName: String, now: Long): Boolean = synchronized(this) {
        val normalized = normalizeId(deviceId)
        if (!isValidNormalizedId(normalized)) return false
        val devices = readDevices().toMutableMap()
        val existing = devices[normalized]
        devices[normalized] = TrustedDevice(
            deviceId = normalized,
            displayName = normalizeName(displayName),
            trustedAt = existing?.trustedAt ?: now,
            lastSeenAt = now
        )
        writeDevices(devices.values.toList())
    }

    override fun touch(deviceId: String, displayName: String, now: Long): Boolean = synchronized(this) {
        val normalized = normalizeId(deviceId)
        if (!isValidNormalizedId(normalized)) return false
        val devices = readDevices().toMutableMap()
        val existing = devices[normalized] ?: return false
        devices[normalized] = existing.copy(
            displayName = normalizeName(displayName),
            lastSeenAt = now
        )
        writeDevices(devices.values.toList())
    }

    override fun remove(deviceId: String): Boolean = synchronized(this) {
        val normalized = normalizeId(deviceId)
        if (!isValidNormalizedId(normalized)) return false
        val devices = readDevices().toMutableMap()
        if (devices.remove(normalized) == null) return true
        writeDevices(devices.values.toList())
    }

    private fun readDevices(): Map<String, TrustedDevice> {
        if (!storeFile.exists()) return emptyMap()
        val decoded = runCatching { TrustedDeviceCodec.decode(storeFile.readText()) }
            .onFailure(onError)
            .getOrElse { return emptyMap() }
        // 同一 ID 重复出现时按最后一条有效记录为准
        val out = LinkedHashMap<String, TrustedDevice>()
        for (device in decoded) {
            val normalized = normalizeId(device.deviceId)
            if (!isValidNormalizedId(normalized)) continue
            out[normalized] = device.copy(
                deviceId = normalized,
                displayName = normalizeName(device.displayName)
            )
        }
        return out
    }

    private fun writeDevices(devices: Collection<TrustedDevice>): Boolean = runCatching {
        storeFile.parentFile?.mkdirs()
        val json = TrustedDeviceCodec.encode(devices)
        val tmp = File(storeFile.parentFile, storeFile.name + ".tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(storeFile)) {
            tmp.delete()
            storeFile.writeText(json)
        }
    }.onFailure(onError).isSuccess

    companion object {
        const val MAX_DEVICE_ID_LENGTH = 128
        const val MAX_DISPLAY_NAME_LENGTH = 64

        fun normalizeId(raw: String): String = raw.trim().lowercase(Locale.ROOT)

        fun isValidDeviceId(raw: String): Boolean = isValidNormalizedId(normalizeId(raw))

        private fun isValidNormalizedId(id: String): Boolean =
            id.isNotEmpty() && id != "unknown" && id.length <= MAX_DEVICE_ID_LENGTH

        fun normalizeName(raw: String): String =
            raw.trim().take(MAX_DISPLAY_NAME_LENGTH).ifBlank { "未知设备" }
    }
}

object TrustedDeviceCodec {
    fun encode(devices: Collection<TrustedDevice>): String {
        val arr = JSONArray()
        for (device in devices) {
            arr.put(
                JSONObject().apply {
                    put("deviceId", device.deviceId)
                    put("displayName", device.displayName)
                    put("trustedAt", device.trustedAt)
                    put("lastSeenAt", device.lastSeenAt)
                }
            )
        }
        return JSONObject().put("devices", arr).toString()
    }

    /** 文件损坏、字段类型异常由调用方统一按空列表处理。 */
    fun decode(json: String): List<TrustedDevice> {
        val root = JSONObject(json)
        val arr = root.optJSONArray("devices") ?: return emptyList()
        val out = mutableListOf<TrustedDevice>()
        for (index in 0 until arr.length()) {
            val item = arr.optJSONObject(index) ?: continue
            val deviceId = item.optString("deviceId")
            if (deviceId.isBlank()) continue
            out += TrustedDevice(
                deviceId = deviceId,
                displayName = item.optString("displayName"),
                trustedAt = item.optLong("trustedAt", 0L),
                lastSeenAt = item.optLong("lastSeenAt", 0L)
            )
        }
        return out
    }
}
