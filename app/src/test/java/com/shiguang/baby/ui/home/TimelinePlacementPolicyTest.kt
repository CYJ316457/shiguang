package com.shiguang.baby.ui.home

import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import kotlin.test.Test
import kotlin.test.assertEquals

class TimelinePlacementPolicyTest {
    private val first = media(1)
    private val second = media(2)
    private val third = media(3)

    @Test
    fun `明确本地新增与删除允许补位`() {
        assertEquals(TimelinePlacementDecision.ANIMATE, decideTimelinePlacement(
            listOf(first), listOf(second, first), TimelinePlacementRequest(addedUuids = setOf(second.uuid))
        ))
        assertEquals(TimelinePlacementDecision.ANIMATE, decideTimelinePlacement(
            listOf(second, first), listOf(first), TimelinePlacementRequest(removedIds = setOf(second.id))
        ))
    }

    @Test
    fun `首次加载和无本地请求的同步不播放`() {
        val request = TimelinePlacementRequest(addedUuids = setOf(first.uuid))
        assertEquals(TimelinePlacementDecision.SKIP, decideTimelinePlacement(null, listOf(first), request))
        assertEquals(TimelinePlacementDecision.SKIP, decideTimelinePlacement(emptyList(), listOf(first), null))
    }

    @Test
    fun `无变化快照等待本地写入且不提前消费`() {
        assertEquals(TimelinePlacementDecision.WAIT, decideTimelinePlacement(
            listOf(first), listOf(first.copy()), TimelinePlacementRequest(removedIds = setOf(first.id))
        ))
    }

    @Test
    fun `同时混入其他增删会消费请求但不播放`() {
        assertEquals(TimelinePlacementDecision.SKIP, decideTimelinePlacement(
            listOf(first), listOf(third, second, first), TimelinePlacementRequest(addedUuids = setOf(second.uuid))
        ))
        assertEquals(TimelinePlacementDecision.SKIP, decideTimelinePlacement(
            listOf(first, second), emptyList(), TimelinePlacementRequest(removedIds = setOf(first.id))
        ))
    }

    @Test
    fun `幸存媒体的日期备注或顺序改变不播放`() {
        val request = TimelinePlacementRequest(removedIds = setOf(third.id))
        for (survivors in listOf(
            listOf(first.copy(takenAt = first.takenAt + 1), second),
            listOf(first.copy(note = "修改备注"), second),
            listOf(second, first)
        )) {
            assertEquals(TimelinePlacementDecision.SKIP, decideTimelinePlacement(listOf(third, first, second), survivors, request))
        }
    }

    @Test
    fun `五项播放六项直接落位空请求不播放`() {
        val rows = (1L..6L).map(::media)
        assertEquals(TimelinePlacementDecision.ANIMATE, decideTimelinePlacement(
            emptyList(), rows.take(5), TimelinePlacementRequest(addedUuids = rows.take(5).map { it.uuid }.toSet())
        ))
        assertEquals(TimelinePlacementDecision.SKIP, decideTimelinePlacement(
            emptyList(), rows, TimelinePlacementRequest(addedUuids = rows.map { it.uuid }.toSet())
        ))
        assertEquals(TimelinePlacementDecision.SKIP, decideTimelinePlacement(emptyList(), rows, TimelinePlacementRequest()))
    }

    @Test
    fun `同一天合并和拆分由实际媒体变化判断`() {
        val sameDay = second.copy(takenAt = first.takenAt)
        assertEquals(TimelinePlacementDecision.ANIMATE, decideTimelinePlacement(
            listOf(first), listOf(sameDay, first), TimelinePlacementRequest(addedUuids = setOf(sameDay.uuid))
        ))
        assertEquals(TimelinePlacementDecision.ANIMATE, decideTimelinePlacement(
            listOf(sameDay, first), listOf(first), TimelinePlacementRequest(removedIds = setOf(sameDay.id))
        ))
    }

    @Test
    fun `五千条列表小范围删除仍能匹配`() {
        val rows = (1L..5000L).map(::media)
        assertEquals(TimelinePlacementDecision.ANIMATE, decideTimelinePlacement(
            rows, rows.filterNot { it.id == 2500L }, TimelinePlacementRequest(removedIds = setOf(2500L))
        ))
    }

    private fun media(id: Long) = MediaItem(
        id = id, uuid = "uuid-$id", uri = "content://test/$id", mediaType = MediaType.PHOTO,
        takenAt = id * 86400000L, createdAt = 0, updatedAt = 0, mimeType = "image/jpeg"
    )
}
