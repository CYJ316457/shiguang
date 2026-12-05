package com.shiguang.baby.data.update

internal data class ReleaseCache(val json: String, val etag: String?, val fetchedAt: Long)

/** 两类元数据独立缓存；现有限流记录仅约束 REST API。 */
internal interface ReleaseMetadataStore {
    fun cache(): ReleaseCache?
    fun saveCache(cache: ReleaseCache)
    fun manifestCache(): ReleaseCache?
    fun saveManifestCache(cache: ReleaseCache)
    fun blockedUntil(): Long
    fun blockUntil(until: Long)
}
