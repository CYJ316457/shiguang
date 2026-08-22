package com.shiguang.baby.data.sync

import org.json.JSONObject
import java.io.File

/** 删除日志：uuid -> deletedAtMillis。两条同步通道（局域网、百度网盘）共用。
 *  每个文件只应创建一个实例（实例级锁）。 */
class DeleteLogStore(
    private val storeFile: File,
    /** 写盘失败回调（保持 JVM 纯净，不用 android.util.Log）。 */
    private val onError: (Throwable) -> Unit = {}
) {

    fun all(): Map<String, Long> = synchronized(this) {
        if (!storeFile.exists()) return emptyMap()
        return runCatching { DeleteLogCodec.decode(storeFile.readText()) }
            .getOrDefault(emptyMap())
    }

    fun record(uuids: Collection<String>, deletedAt: Long = System.currentTimeMillis()) {
        if (uuids.isEmpty()) return
        mutate { it.putAll(uuids.associateWith { deletedAt }) }
    }

    fun clear(uuids: Collection<String>) {
        if (uuids.isEmpty()) return
        mutate { m -> m.keys.removeAll(uuids.toSet()) }
    }

    /** 清除 deletedAt 早于 cutoff 的条目，返回清除数量。TTL 兜底。 */
    fun purgeOlderThan(cutoff: Long): Int {
        var purged = 0
        mutate { m ->
            val expired = m.filterValues { it < cutoff }.keys
            purged = expired.size
            m.keys.removeAll(expired)
        }
        return purged
    }

    private fun mutate(block: (MutableMap<String, Long>) -> Unit) {
        synchronized(this) {
            val map = all().toMutableMap()
            block(map)
            storeFile.parentFile?.mkdirs()
            runCatching {
                val tmp = File(storeFile.parentFile, storeFile.name + ".tmp")
                tmp.writeText(DeleteLogCodec.encode(map))
                if (!tmp.renameTo(storeFile)) {
                    tmp.delete()
                    storeFile.writeText(DeleteLogCodec.encode(map))
                }
            }.onFailure(onError)
        }
    }
}

/** JSON 编解码独立成 object，供 P2p 协议直接复用同一格式。 */
object DeleteLogCodec {
    fun encode(map: Map<String, Long>): String {
        val o = JSONObject()
        for ((k, v) in map) o.put(k, v)
        return o.toString()
    }

    fun decode(json: String): Map<String, Long> {
        val o = JSONObject(json)
        val out = mutableMapOf<String, Long>()
        for (key in o.keys()) out[key] = o.optLong(key)
        return out
    }
}
