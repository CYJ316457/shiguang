package com.shiguang.baby.data.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimeSource

@Entity(
    tableName = "media_items",
    indices = [
        Index(value = ["uuid"], unique = true),
        Index(value = ["taken_at"]),
        Index(value = ["media_type", "taken_at"]),
        Index(value = ["content_hash"])
    ]
)
data class MediaItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,

    @ColumnInfo(name = "uuid")
    val uuid: String,

    @ColumnInfo(name = "uri")
    val uri: String,

    @ColumnInfo(name = "media_type")
    val mediaType: String,

    @ColumnInfo(name = "taken_at")
    val takenAt: Long,

    @ColumnInfo(name = "created_at")
    val createdAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "updated_at")
    val updatedAt: Long = System.currentTimeMillis(),

    @ColumnInfo(name = "mime_type")
    val mimeType: String,

    @ColumnInfo(name = "file_size")
    val fileSize: Long = 0,

    @ColumnInfo(name = "duration_ms")
    val durationMs: Long? = null,

    @ColumnInfo(name = "thumbnail_uri")
    val thumbnailUri: String? = null,

    @ColumnInfo(name = "baby_id")
    val babyId: Long = 0,

    @ColumnInfo(name = "note")
    val note: String = "",

    @ColumnInfo(name = "time_source")
    val timeSource: String = TimeSource.NOW.name,

    @ColumnInfo(name = "content_hash")
    val contentHash: String? = null,

    @ColumnInfo(name = "remote_fs_id")
    val remoteFsId: String? = null,

    @ColumnInfo(name = "motion_video_offset")
    val motionVideoOffset: Long? = null,

    @ColumnInfo(name = "motion_video_length")
    val motionVideoLength: Long? = null,

    @ColumnInfo(name = "sync_dirty")
    val syncDirty: Boolean = true
) {
    fun toDomain() = com.shiguang.baby.domain.model.MediaItem(
        id = id,
        uuid = uuid,
        uri = uri,
        mediaType = MediaType.valueOf(mediaType),
        takenAt = takenAt,
        createdAt = createdAt,
        updatedAt = updatedAt,
        mimeType = mimeType,
        fileSize = fileSize,
        durationMs = durationMs,
        thumbnailUri = thumbnailUri,
        babyId = babyId,
        note = note,
        timeSource = runCatching { TimeSource.valueOf(timeSource) }.getOrDefault(TimeSource.NOW),
        contentHash = contentHash,
        remoteFsId = remoteFsId,
        motionVideoOffset = motionVideoOffset,
        motionVideoLength = motionVideoLength,
        syncDirty = syncDirty
    )

    companion object {
        fun fromDomain(domain: com.shiguang.baby.domain.model.MediaItem) = MediaItemEntity(
            id = domain.id,
            uuid = domain.uuid,
            uri = domain.uri,
            mediaType = domain.mediaType.name,
            takenAt = domain.takenAt,
            createdAt = domain.createdAt,
            updatedAt = domain.updatedAt,
            mimeType = domain.mimeType,
            fileSize = domain.fileSize,
            durationMs = domain.durationMs,
            thumbnailUri = domain.thumbnailUri,
            babyId = domain.babyId,
            note = domain.note,
            timeSource = domain.timeSource.name,
            contentHash = domain.contentHash,
            remoteFsId = domain.remoteFsId,
            motionVideoOffset = domain.motionVideoOffset,
            motionVideoLength = domain.motionVideoLength,
            syncDirty = domain.syncDirty
        )
    }
}
