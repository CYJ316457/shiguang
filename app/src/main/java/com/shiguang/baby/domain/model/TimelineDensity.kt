package com.shiguang.baby.domain.model

enum class TimelineDensity(
    val key: String,
    val label: String,
    val photoHeightDp: Int,
    val audioHeightDp: Int,
    val verticalPaddingDp: Int,
    val noteMaxLines: Int,
    val showThumbnail: Boolean
) {
    COMPACT(
        key = "compact",
        label = "紧凑",
        photoHeightDp = 96,
        audioHeightDp = 72,
        verticalPaddingDp = 4,
        noteMaxLines = 1,
        showThumbnail = true
    ),
    STANDARD(
        key = "standard",
        label = "标准",
        photoHeightDp = 210,
        audioHeightDp = 112,
        verticalPaddingDp = 6,
        noteMaxLines = 2,
        showThumbnail = true
    ),
    EXPANDED(
        key = "expanded",
        label = "大图",
        photoHeightDp = 280,
        audioHeightDp = 132,
        verticalPaddingDp = 10,
        noteMaxLines = 3,
        showThumbnail = true
    );

    fun next(): TimelineDensity = when (this) {
        COMPACT -> STANDARD
        STANDARD -> EXPANDED
        EXPANDED -> COMPACT
    }

    companion object {
        fun fromKey(key: String?): TimelineDensity =
            entries.firstOrNull { it.key == key } ?: STANDARD

        /** scale: 0f..2f roughly maps compact→expanded */
        fun fromScale(scale: Float): TimelineDensity = when {
            scale < 0.75f -> COMPACT
            scale < 1.4f -> STANDARD
            else -> EXPANDED
        }

        fun TimelineDensity.toScale(): Float = when (this) {
            COMPACT -> 0.5f
            STANDARD -> 1.0f
            EXPANDED -> 1.7f
        }
    }
}
