package com.shiguang.baby.data.repository

/**
 * 导入去重决策：同一批内用内存集合拦截，跨批次查数据库。
 * 纯 Kotlin 实现，不依赖 Android/Room，便于单元测试。
 */
class MediaImportDeduplicator {

    enum class Decision { IMPORT, SKIP_DUPLICATE }

    private val seenHashes = mutableSetOf<String>()

    /**
     * @param contentHash 文件内容 MD5；为 null（读取失败）时不参与去重，直接 IMPORT
     * @param existsInDb 查询库内是否已存在该 hash 的记录
     */
    suspend fun decide(
        contentHash: String?,
        existsInDb: suspend (String) -> Boolean
    ): Decision {
        if (contentHash.isNullOrBlank()) return Decision.IMPORT
        if (!seenHashes.add(contentHash)) return Decision.SKIP_DUPLICATE
        if (existsInDb(contentHash)) return Decision.SKIP_DUPLICATE
        return Decision.IMPORT
    }
}
