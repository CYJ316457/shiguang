package com.shiguang.baby.domain.model

data class MediaItem(
    val id: Long = 0,
    val uuid: String = "",
    val uri: String,
    val mediaType: MediaType,
    val takenAt: Long,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val mimeType: String,
    val fileSize: Long = 0,
    val durationMs: Long? = null,
    val thumbnailUri: String? = null,
    val babyId: Long = 0,
    val note: String = "",
    val timeSource: TimeSource = TimeSource.NOW,
    val contentHash: String? = null,
    val remoteFsId: String? = null,
    val motionVideoOffset: Long? = null,
    val motionVideoLength: Long? = null,
    val syncDirty: Boolean = true
)
