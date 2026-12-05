package com.shiguang.baby.domain.model

/**
 * 时间轴展示项 — 单条媒体 / 同日网格 / 出生标记
 */
sealed class TimelineItem {
    val stableKey: String
        get() = when (this) {
            is Media -> "day_$dayKey"
            is DayGroup -> "day_$dayKey"
            is BirthMarker -> "birth_marker"
        }

    /** 单日仅 1 条时，保留完整大卡片 */
    data class Media(
        val mediaItem: MediaItem,
        val relativeDescription: String,
        val deltaDays: Int,
        val dayKey: String
    ) : TimelineItem()

    /**
     * 同一自然日多条媒体：网格展示。
     * UI 最多 2 行 × 4 列 = 8 格；超过 8 条时最后一格为「查看更多」。
     */
    data class DayGroup(
        val dayKey: String,              // yyyy-MM-dd
        val dayStartMillis: Long,        // 当天 00:00，用于排序/详情
        val relativeDescription: String,
        val deltaDays: Int,
        val mediaItems: List<MediaItem>  // takenAt 降序
    ) : TimelineItem()

    /** 出生标记 🎂 */
    data class BirthMarker(
        val birthDate: Long,
        val babyName: String
    ) : TimelineItem()
}
