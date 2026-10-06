package com.shiguang.baby.data.database.entity

import androidx.room.ColumnInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimeSource

/** 首页列表需要的轻量媒体投影，避免同步字段参与每次时间轴重建。 */
data class HomeMediaItemRow(
    @ColumnInfo(name = "id") val id: Long,
    @ColumnInfo(name = "uuid") val uuid: String,
    @ColumnInfo(name = "uri") val uri: String,
    @ColumnInfo(name = "media_type") val mediaType: String,
    @ColumnInfo(name = "taken_at") val takenAt: Long,
    @ColumnInfo(name = "mime_type") val mimeType: String,
    @ColumnInfo(name = "file_size") val fileSize: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long?,
    @ColumnInfo(name = "thumbnail_uri") val thumbnailUri: String?,
    @ColumnInfo(name = "baby_id") val babyId: Long,
    @ColumnInfo(name = "note") val note: String,
    @ColumnInfo(name = "time_source") val timeSource: String,
    @ColumnInfo(name = "motion_video_offset") val motionVideoOffset: Long? = null,
    @ColumnInfo(name = "motion_video_length") val motionVideoLength: Long? = null
) {
    fun toDomain(): MediaItem = MediaItem(
        id = id,
        uuid = uuid,
        uri = uri,
        mediaType = MediaType.valueOf(mediaType),
        takenAt = takenAt,
        createdAt = 0L,
        updatedAt = 0L,
        mimeType = mimeType,
        fileSize = fileSize,
        durationMs = durationMs,
        thumbnailUri = thumbnailUri,
        babyId = babyId,
        note = note,
        timeSource = runCatching { TimeSource.valueOf(timeSource) }.getOrDefault(TimeSource.NOW),
        contentHash = null,
        remoteFsId = null,
        motionVideoOffset = motionVideoOffset,
        motionVideoLength = motionVideoLength,
        syncDirty = false
    )
}
