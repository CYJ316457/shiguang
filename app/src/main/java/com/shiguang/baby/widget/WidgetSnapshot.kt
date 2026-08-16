package com.shiguang.baby.widget

import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.R

enum class WidgetVariant(val layoutResId: Int) {
    FOUR_BY_ONE(R.layout.widget_growth_compact),
    TWO_BY_TWO(R.layout.widget_growth_square),
    FOUR_BY_TWO(R.layout.widget_growth)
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
    val latestMedia: WidgetLatestMedia?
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
