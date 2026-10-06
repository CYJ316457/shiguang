package com.shiguang.baby.domain.sync

import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimeSource

const val SYNC_FORMAT_VERSION = 1
const val REMOTE_ROOT = "/apps/拾光"
const val REMOTE_LATEST = "$REMOTE_ROOT/latest"
const val REMOTE_FILES = "$REMOTE_LATEST/files"

data class SyncManifest(
    val formatVersion: Int = SYNC_FORMAT_VERSION,
    val exportedAt: Long,
    val deviceId: String,
    val mediaCount: Int,
    val contentHash: String? = null,
    val appVersion: String = "1.0"
)

data class SyncBaby(
    val uuid: String,
    val name: String,
    val birthDate: Long,
    val avatarFile: String? = null,
    val createdAt: Long,
    val updatedAt: Long
)

data class SyncMediaEntry(
    val uuid: String,
    val mediaType: String,
    val takenAt: Long,
    val createdAt: Long,
    val updatedAt: Long,
    val mimeType: String,
    val fileSize: Long,
    val durationMs: Long? = null,
    val note: String = "",
    val timeSource: String = TimeSource.NOW.name,
    val file: String,
    val contentHash: String? = null,
    val motionVideoOffset: Long? = null,
    val motionVideoLength: Long? = null
) {
    fun mediaTypeEnum(): MediaType =
        runCatching { MediaType.valueOf(mediaType) }.getOrDefault(MediaType.PHOTO)

    fun timeSourceEnum(): TimeSource =
        runCatching { TimeSource.valueOf(timeSource) }.getOrDefault(TimeSource.NOW)
}

data class SyncMediaIndex(
    val formatVersion: Int = SYNC_FORMAT_VERSION,
    val items: List<SyncMediaEntry> = emptyList()
)

data class LocalSyncSnapshot(
    val baby: SyncBaby?,
    val media: Map<String, SyncMediaEntry>,
    val localUriByUuid: Map<String, String>
)

data class RemoteSyncSnapshot(
    val manifest: SyncManifest?,
    val baby: SyncBaby?,
    val media: Map<String, SyncMediaEntry>
)

enum class ConflictKind {
    MEDIA_CONTENT,
    BABY_BIRTH_DATE
}

data class SyncConflict(
    val kind: ConflictKind,
    val uuid: String,
    val title: String,
    val localSummary: String,
    val remoteSummary: String,
    val localMedia: SyncMediaEntry? = null,
    val remoteMedia: SyncMediaEntry? = null,
    val localBaby: SyncBaby? = null,
    val remoteBaby: SyncBaby? = null
)

data class MergePlan(
    val toUpload: List<SyncMediaEntry> = emptyList(),
    val toDownload: List<SyncMediaEntry> = emptyList(),
    val metaLocalWins: List<SyncMediaEntry> = emptyList(),
    val metaRemoteWins: List<SyncMediaEntry> = emptyList(),
    val babyToUpload: SyncBaby? = null,
    val babyToApplyRemote: SyncBaby? = null,
    val conflicts: List<SyncConflict> = emptyList()
)

sealed class SyncProgress {
    data object Idle : SyncProgress()
    data object LoggingIn : SyncProgress()
    data object Comparing : SyncProgress()
    data class Uploading(val current: Int, val total: Int, val label: String = "") : SyncProgress()
    data class Downloading(val current: Int, val total: Int, val label: String = "") : SyncProgress()
    data object WritingMeta : SyncProgress()
    data class Completed(
        val uploaded: Int,
        val downloaded: Int,
        val conflictCount: Int,
        val message: String
    ) : SyncProgress()
    data class Failed(val message: String) : SyncProgress()
}

sealed class SyncResultEvent {
    data class Completed(val message: String) : SyncResultEvent()
    data class Failed(val message: String) : SyncResultEvent()
}

class NeedLoginException : Exception("需要先登录百度网盘")
