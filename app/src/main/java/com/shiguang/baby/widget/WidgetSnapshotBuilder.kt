package com.shiguang.baby.widget

import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.usecase.CalculateRelativeTimeUseCase
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

class WidgetSnapshotBuilder(
    private val loadBabyInfo: suspend () -> BabyInfo?,
    private val loadLatestMedia: suspend () -> MediaItem?,
    private val loadRecentMedia: suspend (Int) -> List<MediaItem> = { emptyList() },
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
    suspend fun build(): WidgetSnapshot {
        val now = nowMillis()
        val todayLabel = DATE_FORMATTER.format(
            Instant.ofEpochMilli(now).atZone(ZONE_ID)
        )
        val baby = loadBabyInfo() ?: return WidgetSnapshot.unconfigured(todayLabel)
        val relativeAge = CalculateRelativeTimeUseCase
            .timelineAgeLines(
                CalculateRelativeTimeUseCase.generateRelativeDescription(
                    now,
                    baby.birthDate
                )
            )
            .joinToString(" · ")
        val latest = loadLatestMedia()?.toWidgetLatestMedia()
        val recent = loadRecentMedia(RECENT_MEDIA_LIMIT).map { it.toWidgetLatestMedia() }
        return WidgetSnapshot(
            state = if (latest == null) WidgetState.NO_MEDIA else WidgetState.CONFIGURED,
            babyName = baby.name.ifBlank { "我的宝宝" },
            relativeAge = relativeAge,
            todayLabel = todayLabel,
            avatarUri = baby.avatarUri?.takeIf { it.isNotBlank() },
            latestMedia = latest,
            dayNumber = CalculateRelativeTimeUseCase.calculateDeltaDays(
                now,
                baby.birthDate
            ) + 1,
            recentMedia = recent
        )
    }

    private fun MediaItem.toWidgetLatestMedia(): WidgetLatestMedia =
        WidgetLatestMedia(
            mediaType = mediaType,
            uri = uri,
            thumbnailUri = thumbnailUri,
            takenAt = takenAt
        )

    private companion object {
        const val RECENT_MEDIA_LIMIT = 3
        val ZONE_ID: ZoneId = ZoneId.systemDefault()
        val DATE_FORMATTER: DateTimeFormatter =
            DateTimeFormatter.ofPattern("M月d日", Locale.CHINA)
    }
}
