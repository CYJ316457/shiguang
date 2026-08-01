package com.shiguang.baby.domain.sync

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncMergerTest {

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
