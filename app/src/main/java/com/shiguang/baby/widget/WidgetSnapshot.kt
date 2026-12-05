package com.shiguang.baby.widget

import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.R

enum class WidgetVariant(
    val layoutResId: Int,
    val sizeDp: Pair<Int, Int>,
    val visualMediaOnly: Boolean = false
) {
    FOUR_BY_ONE(R.layout.widget_growth_compact, 300 to 82),
    TWO_BY_TWO(R.layout.widget_growth_square, 143 to 188),
    FOUR_BY_TWO(R.layout.widget_growth, 300 to 208),
    TWO_BY_TWO_PHOTO(
        R.layout.widget_growth_photo_square,
        143 to 188,
        visualMediaOnly = true
    ),
    FOUR_BY_TWO_DAY(
        R.layout.widget_growth_day,
        300 to 208,
        visualMediaOnly = true
    ),
    TWO_BY_TWO_POLAROID(
        R.layout.widget_growth_polaroid,
        143 to 188,
        visualMediaOnly = true
    )
}

enum class WidgetState {
    CONFIGURED,
    NO_MEDIA,
    UNCONFIGURED
}

data class WidgetLatestMedia(
    val mediaType: MediaType,
    val uri: String,
    val thumbnailUri: String?,
    val takenAt: Long
)

data class WidgetSnapshot(
    val state: WidgetState,
    val babyName: String,
    val relativeAge: String,
    val todayLabel: String,
    val avatarUri: String?,
    val latestMedia: WidgetLatestMedia?,
    /** 出生日算第 1 天；出生前为 0 或负数。 */
    val dayNumber: Int? = null,
    /** 拍立得卡轮播用：最近若干条视觉媒体，最新在前。 */
    val recentMedia: List<WidgetLatestMedia> = emptyList()
) {
    companion object {
        fun unconfigured(todayLabel: String): WidgetSnapshot = WidgetSnapshot(
            state = WidgetState.UNCONFIGURED,
            babyName = "拾光",
            relativeAge = "",
            todayLabel = todayLabel,
            avatarUri = null,
            latestMedia = null
        )
    }
}
