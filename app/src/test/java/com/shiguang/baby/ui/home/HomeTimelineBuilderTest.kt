package com.shiguang.baby.ui.home

import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimelineItem
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

class HomeTimelineBuilderTest {
    @Test
    fun `同一本地自然日单张分组与拆回单张保持列表键`() {
        val builder = HomeTimelineBuilder(ZoneId.of("Asia/Shanghai"))
        val first = media(1, "2024-01-16T23:30:00Z")
        val second = media(2, "2024-01-17T01:00:00Z")
        val baby = baby("2024-01-15T12:00:00Z")
        val single = builder.build(listOf(first), baby).timelineItems.first()
        val grouped = builder.build(listOf(second, first), baby).timelineItems.first()
        val remaining = builder.build(listOf(second), baby).timelineItems.first()
        assertEquals("day_2024-01-17", single.stableKey)
        assertEquals(single.stableKey, grouped.stableKey)
        assertEquals(grouped.stableKey, remaining.stableKey)
    }

    @Test
    fun `不同自然日及出生标记列表键唯一`() {
        val rows = HomeTimelineBuilder(ZoneId.of("UTC")).build(
            listOf(media(2, "2024-01-17T01:00:00Z"), media(1, "2024-01-16T23:30:00Z")),
            baby("2024-01-17T00:00:00Z")
        ).timelineItems
        assertEquals(rows.size, rows.map { it.stableKey }.toSet().size)
        assertEquals("birth_marker", rows.filterIsInstance<TimelineItem.BirthMarker>().single().stableKey)
    }

    @Test
    fun build_groupsAlreadyDescendingRowsAndPlacesBirthMarker() {
        val snapshot = HomeTimelineBuilder(ZoneId.of("UTC")).build(
            listOf(media(3, "2024-01-17T12:00:00Z"), media(2, "2024-01-17T09:00:00Z"), media(1, "2024-01-14T12:00:00Z")),
            baby("2024-01-15T12:00:00Z")
        )

        assertEquals(listOf(3L, 2L), (snapshot.timelineItems[0] as TimelineItem.DayGroup).mediaItems.map { it.id })
        assertIs<TimelineItem.BirthMarker>(snapshot.timelineItems[1])
        assertEquals(1L, (snapshot.timelineItems[2] as TimelineItem.Media).mediaItem.id)
    }

    @Test
    fun build_preservesAllFiveThousandRowsAndDescendingMonthIndex() {
        val snapshot = HomeTimelineBuilder(ZoneId.of("UTC")).build(sortedFiveThousandRows(), baby("2024-01-15T12:00:00Z"))
        val mediaCount = snapshot.timelineItems.sumOf { item ->
            when (item) {
                is TimelineItem.Media -> 1
                is TimelineItem.DayGroup -> item.mediaItems.size
                is TimelineItem.BirthMarker -> 0
            }
        }
        assertEquals(5_000, mediaCount)
        assertEquals(snapshot.monthIndex.sortedByDescending { it.key }.map { it.key }, snapshot.monthIndex.map { it.key })
    }

    @Test
    fun build_doesNotResortRowsAlreadyOrderedByDao() {
        val rows = listOf(media(3, "2024-02-01T13:00:00Z"), media(2, "2024-02-01T12:00:00Z"), media(1, "2024-02-01T11:00:00Z"))
        val group = HomeTimelineBuilder(ZoneId.of("UTC")).build(rows, baby("2024-01-15T12:00:00Z"))
            .timelineItems
            .filterIsInstance<TimelineItem.DayGroup>()
            .single()
        assertEquals(listOf(3L, 2L, 1L), group.mediaItems.map { it.id })
    }

    @Test
    fun build_placesBirthMarkerAtEndWhenAllRowsBeforeBirth() {
        val snapshot = HomeTimelineBuilder(ZoneId.of("UTC")).build(
            listOf(media(2, "2024-01-14T12:00:00Z"), media(1, "2024-01-13T12:00:00Z")),
            baby("2024-01-15T12:00:00Z")
        )
        assertIs<TimelineItem.BirthMarker>(snapshot.timelineItems.last())
        assertEquals(2L, (snapshot.timelineItems.first() as TimelineItem.Media).mediaItem.id)
    }

    private fun baby(birthDate: String) = BabyInfo(name = "小光", birthDate = instant(birthDate))

    private fun media(id: Long, takenAt: String) = MediaItem(
        id = id,
        uri = "content://media/$id",
        mediaType = MediaType.PHOTO,
        takenAt = instant(takenAt),
        mimeType = "image/jpeg"
    )

    private fun sortedFiveThousandRows(): List<MediaItem> = (0 until 5_000).map { offset ->
        MediaItem(
            id = (5_000 - offset).toLong(),
            uri = "content://media/$offset",
            mediaType = MediaType.PHOTO,
            takenAt = Instant.parse("2025-12-31T23:59:59Z").toEpochMilli() - offset * 86_400_000L,
            mimeType = "image/jpeg"
        )
    }

    private fun instant(value: String): Long = Instant.parse(value).toEpochMilli()
}
