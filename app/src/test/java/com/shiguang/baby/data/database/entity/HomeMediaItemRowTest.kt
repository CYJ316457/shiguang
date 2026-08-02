package com.shiguang.baby.data.database.entity

import com.shiguang.baby.domain.model.TimeSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HomeMediaItemRowTest {
    @Test
    fun toDomain_keepsOnlyFieldsNeededByHomeRendering() {
        val item = HomeMediaItemRow(
            id = 8,
            uuid = "u",
            uri = "content://media",
            mediaType = "VIDEO",
            takenAt = 10L,
            mimeType = "video/mp4",
            fileSize = 20L,
            durationMs = 30L,
            thumbnailUri = "content://thumb",
            babyId = 1L,
            note = "first step",
            timeSource = "MANUAL"
        ).toDomain()

        assertEquals("content://thumb", item.thumbnailUri)
        assertEquals(TimeSource.MANUAL, item.timeSource)
        assertNull(item.contentHash)
        assertNull(item.remoteFsId)
    }
}
