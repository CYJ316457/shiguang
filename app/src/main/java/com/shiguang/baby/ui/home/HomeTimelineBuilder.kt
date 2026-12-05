package com.shiguang.baby.ui.home

import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.TimelineItem
import com.shiguang.baby.domain.usecase.CalculateRelativeTimeUseCase
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

data class HomeTimelineSnapshot(
    val timelineItems: List<TimelineItem>,
    val monthIndex: List<MonthIndexEntry>
)

/**
 * 首页时间轴的不可变展示快照。
 *
 * [mediaItems] 必须由数据库按 `taken_at DESC, id DESC` 提供；构建过程只进行一次线性扫描，
 * 不在 UI 层重复排序每个自然日的媒体。
 */
class HomeTimelineBuilder(private val zoneId: ZoneId = ZoneId.systemDefault()) {

    fun build(mediaItems: List<MediaItem>, babyInfo: BabyInfo): HomeTimelineSnapshot {
        val dayFormatter = DateTimeFormatter.ISO_LOCAL_DATE
        val buckets = LinkedHashMap<LocalDate, MutableList<MediaItem>>()

        mediaItems.forEach { item ->
            val day = Instant.ofEpochMilli(item.takenAt).atZone(zoneId).toLocalDate()
            buckets.getOrPut(day) { mutableListOf() }.add(item)
        }

        val timelineItems = ArrayList<TimelineItem>(buckets.size + 1)
        var birthMarkerIndex = -1
        buckets.forEach { (day, items) ->
            val anchor = items.first()
            val deltaDays = ChronoUnit.DAYS.between(
                Instant.ofEpochMilli(babyInfo.birthDate).atZone(zoneId).toLocalDate(),
                day
            ).toInt()
            val relativeDescription = CalculateRelativeTimeUseCase.generateRelativeDescription(
                anchor.takenAt,
                babyInfo.birthDate
            )
            val timelineItem = if (items.size == 1) {
                TimelineItem.Media(
                    mediaItem = anchor,
                    relativeDescription = relativeDescription,
                    deltaDays = deltaDays,
                    dayKey = day.format(dayFormatter)
                )
            } else {
                TimelineItem.DayGroup(
                    dayKey = day.format(dayFormatter),
                    dayStartMillis = day.atStartOfDay(zoneId).toInstant().toEpochMilli(),
                    relativeDescription = relativeDescription,
                    deltaDays = deltaDays,
                    mediaItems = items.toList()
                )
            }
            timelineItems += timelineItem
            if (deltaDays >= 0) birthMarkerIndex = timelineItems.size
        }

        timelineItems.add(
            if (birthMarkerIndex == -1) timelineItems.size else birthMarkerIndex,
            TimelineItem.BirthMarker(
                birthDate = babyInfo.birthDate,
                babyName = babyInfo.name
            )
        )

        return HomeTimelineSnapshot(
            timelineItems = timelineItems,
            monthIndex = buildMonthIndex(timelineItems)
        )
    }

    private fun buildMonthIndex(timelineItems: List<TimelineItem>): List<MonthIndexEntry> {
        data class Accumulator(val count: Int, val firstIndex: Int)

        val months = LinkedHashMap<YearMonth, Accumulator>()
        timelineItems.forEachIndexed { index, item ->
            val (millis, count) = when (item) {
                is TimelineItem.Media -> item.mediaItem.takenAt to 1
                is TimelineItem.DayGroup -> item.dayStartMillis to item.mediaItems.size
                is TimelineItem.BirthMarker -> return@forEachIndexed
            }
            val month = YearMonth.from(Instant.ofEpochMilli(millis).atZone(zoneId))
            val current = months[month]
            months[month] = if (current == null) {
                Accumulator(count = count, firstIndex = index)
            } else {
                current.copy(count = current.count + count)
            }
        }

        return months.map { (month, accumulator) ->
            MonthIndexEntry(
                key = "%04d-%02d".format(month.year, month.monthValue),
                label = "${month.year}年${month.monthValue}月",
                count = accumulator.count,
                listIndex = accumulator.firstIndex
            )
        }
    }
}
