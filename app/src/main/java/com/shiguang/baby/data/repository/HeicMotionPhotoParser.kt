package com.shiguang.baby.data.repository

import java.io.File

/**
 * HEIC 动态照片解析：在 ISOBMFF 容器里找 video item，由 iloc 取其字节区间。
 * HEIC 自身含 ftyp box，故不能复用 JPEG 的尾部 ftyp 扫描。
 */
internal object HeicMotionPhotoParser {

    /** item_type 中常见视频标识（部分厂商直接用 type 而非 mime）。 */
    private val videoItemTypes = setOf("mp4v", "trak", "vide")

    fun parse(file: File): MotionVideo? {
        val meta = HeicBoxReader.readMeta(file) ?: return null
        val videoItem = meta.items.firstOrNull { info ->
            info.contentType?.startsWith("video/", ignoreCase = true) == true
        } ?: meta.items.firstOrNull { info ->
            info.itemType.lowercase() in videoItemTypes
        } ?: return null

        val extents = meta.itemExtents[videoItem.itemId] ?: return null
        if (extents.isEmpty()) return null
        val first = extents.first()
        val totalLength = extents.sumOf { it.length }
        // 单 extent 用其区间；多 extent 取首段起点 + 合并长度（ExoPlayer 读连续字节，碎片化样本见已知边界）
        return MotionVideo(
            offset = first.offset,
            length = if (totalLength > 0) totalLength else null
        )
    }
}
