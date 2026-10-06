package com.shiguang.baby.data.sync

import android.content.Context
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MediaRepository
import com.shiguang.baby.domain.sync.LocalSyncSnapshot
import com.shiguang.baby.domain.sync.SyncBaby
import com.shiguang.baby.domain.sync.SyncMediaEntry

/** 构建本地同步快照；两条同步通道（百度网盘、局域网）共用。逻辑原提取自 SyncCoordinator。 */
class LocalSnapshotBuilder(
    private val context: Context,
    private val mediaRepository: MediaRepository,
    private val babyRepository: BabyRepository
) {
    suspend fun build(): LocalSyncSnapshot {
        val baby = babyRepository.getBabyInfoOnce()
        val mediaItems = mediaRepository.getAllMediaItemsOnce()
        val mediaMap = linkedMapOf<String, SyncMediaEntry>()
        val uriMap = linkedMapOf<String, String>()
        for (item in mediaItems) {
            if (item.uuid.isBlank()) continue
            val readableUri = MediaFileHelper.readableUri(context, item.uri)
            val displayName = MediaFileHelper.getDisplayName(context, readableUri)
            val ext = MediaFileHelper.getExtension(item.mimeType, displayName)
            val fileName = item.uuid + ext
            mediaMap[item.uuid] = SyncMediaEntry(
                uuid = item.uuid,
                mediaType = item.mediaType.name,
                takenAt = item.takenAt,
                createdAt = item.createdAt,
                updatedAt = item.updatedAt,
                mimeType = item.mimeType,
                fileSize = item.fileSize,
                durationMs = item.durationMs,
                note = item.note,
                timeSource = item.timeSource.name,
                file = fileName,
                contentHash = item.contentHash,
                motionVideoOffset = item.motionVideoOffset,
                motionVideoLength = item.motionVideoLength
            )
            uriMap[item.uuid] = item.uri
        }
        val syncBaby = baby?.let {
            SyncBaby(
                uuid = it.uuid.ifBlank { java.util.UUID.randomUUID().toString() },
                name = it.name,
                birthDate = it.birthDate,
                avatarFile = null,
                createdAt = it.createdAt,
                updatedAt = it.updatedAt
            )
        }
        return LocalSyncSnapshot(syncBaby, mediaMap, uriMap)
    }
}
