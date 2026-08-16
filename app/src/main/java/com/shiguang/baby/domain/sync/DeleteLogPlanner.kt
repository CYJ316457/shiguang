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
}
