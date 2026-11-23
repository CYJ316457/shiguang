package com.shiguang.baby.domain.sync

data class RemoteDeletePlan(
    val toDeleteRemote: List<SyncMediaEntry> = emptyList(),
    val toClearLog: List<String> = emptyList()
)

/** 决策删除日志条目在百度远端的处理：仍在远端 → 删远端；否则（含本地已恢复）→ 清日志。 */
object DeleteLogPlanner {
    @Suppress("UNUSED_PARAMETER")
    fun plan(
        deleteLog: Map<String, Long>,
        remoteMedia: Map<String, SyncMediaEntry>,
        localMedia: Map<String, SyncMediaEntry>
    ): RemoteDeletePlan {
        val toDelete = mutableListOf<SyncMediaEntry>()
        val toClear = mutableListOf<String>()
        for (uuid in deleteLog.keys) {
            val remote = remoteMedia[uuid]
            if (remote != null) {
                toDelete += remote
            } else {
                toClear += uuid
            }
        }
        return RemoteDeletePlan(toDelete, toClear)
    }

    /**
     * 墓碑过期清理：只清「删除意图已在所有已知副本上落地」的条目。
     *
     * 原实现按固定 TTL 无条件清理，两端超过 TTL 未同步时墓碑先消失，
     * 另一台仍持有该媒体的设备下次同步会把它当作本地新增重新上传（已删照片复活）。
     *
     * 现在的规则：过期条目只有在 [remotePresent] 明确为 false（远端已无该条目，
     * 即删除已生效）时才可清理；远端未知或仍存在时保留，继续重试删除。
     * 本地重新出现同 uuid（恢复语义）同样视为意图被覆盖，允许清理。
     */
    fun planExpired(
        deleteLog: Map<String, Long>,
        cutoff: Long,
        remotePresent: (uuid: String) -> Boolean?,
        localUuids: Set<String>
    ): List<String> {
        return deleteLog.asSequence()
            .filter { (_, deletedAt) -> deletedAt < cutoff }
            .map { (uuid, _) -> uuid }
            .filter { uuid -> uuid in localUuids || remotePresent(uuid) == false }
            .toList()
    }
}
