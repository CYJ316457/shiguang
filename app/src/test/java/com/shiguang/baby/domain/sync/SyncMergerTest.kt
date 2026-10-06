package com.shiguang.baby.domain.sync

import com.shiguang.baby.domain.sync.ConflictKind
import java.util.Calendar
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncMergerTest {

    @Test
    fun babyBirthDate_sameCalendarDayWithDifferentTimeOfDay_isNotAConflict() {
        val local = snapshot(baby = baby(birthDate = millis(2024, Calendar.JANUARY, 15, 9, 23)))
        val remote = RemoteSyncSnapshot(
            manifest = null,
            baby = baby(birthDate = millis(2024, Calendar.JANUARY, 15, 21, 5)),
            media = emptyMap()
        )

        val plan = SyncMerger.merge(local, remote)

        assertTrue(plan.conflicts.none { it.kind == ConflictKind.BABY_BIRTH_DATE })
    }

    @Test
    fun babyBirthDate_differentCalendarDay_isAConflict() {
        val local = snapshot(baby = baby(birthDate = millis(2024, Calendar.JANUARY, 15, 9, 23)))
        val remote = RemoteSyncSnapshot(
            manifest = null,
            baby = baby(birthDate = millis(2024, Calendar.JANUARY, 16, 9, 23)),
            media = emptyMap()
        )

        val plan = SyncMerger.merge(local, remote)

        assertTrue(plan.conflicts.any { it.kind == ConflictKind.BABY_BIRTH_DATE })
    }

    @Test
    fun metadataPublication_isBlockedWhenMediaContentConflictIsUnresolved() {
        val local = snapshot(media = mediaEntry(contentHash = "local-hash"))
        val remote = RemoteSyncSnapshot(
            manifest = null,
            baby = null,
            media = mapOf("media-1" to mediaEntry(contentHash = "remote-hash"))
        )

        val plan = SyncMerger.merge(local, remote)

        assertFalse(SyncMerger.canPublishMetadata(plan))
    }

    @Test
    fun metadataPublication_isAllowedWhenNoConflictExists() {
        val plan = SyncMerger.merge(
            snapshot(media = mediaEntry("same-hash")),
            RemoteSyncSnapshot(manifest = null, baby = null, media = emptyMap())
        )

        assertTrue(SyncMerger.canPublishMetadata(plan))
    }

    private fun snapshot(media: SyncMediaEntry) = LocalSyncSnapshot(
        baby = null,
        media = mapOf(media.uuid to media),
        localUriByUuid = emptyMap()
    )

    private fun snapshot(baby: SyncBaby) = LocalSyncSnapshot(
        baby = baby,
        media = emptyMap(),
        localUriByUuid = emptyMap()
    )

    private fun baby(birthDate: Long) = SyncBaby(
        uuid = "baby-1",
        name = "小光",
        birthDate = birthDate,
        createdAt = 1_000L,
        updatedAt = 1_000L
    )

    private fun millis(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance().apply {
            set(year, month, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    private fun mediaEntry(contentHash: String) = SyncMediaEntry(
        uuid = "media-1",
        mediaType = "PHOTO",
        takenAt = 1_000L,
        createdAt = 1_000L,
        updatedAt = 1_000L,
        mimeType = "image/jpeg",
        fileSize = 1L,
        file = "media-1.jpg",
        contentHash = contentHash
    )
}
