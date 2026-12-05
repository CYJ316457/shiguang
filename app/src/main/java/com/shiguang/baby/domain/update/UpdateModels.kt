package com.shiguang.baby.domain.update

data class InstalledAppVersion(val name: String, val code: Long)

data class UpdateRelease(
    val releaseId: Long,
    val tag: String,
    val versionName: String,
    val versionCode: Long?,
    val minSdk: Int?,
    val notes: String,
    val publishedAt: String,
    val pageUrl: String,
    val assetId: Long,
    val assetName: String,
    val downloadUrl: String,
    val size: Long,
    val sha256: String
) {
    val fileName: String get() = "$releaseId-$assetId.apk"
}

enum class UpdatePhase {
    RESTORING, IDLE, CHECKING, UP_TO_DATE, LOCAL_AHEAD, AVAILABLE, INCOMPATIBLE,
    DOWNLOADING, VERIFYING, READY, FAILED
}

enum class UpdateRetry { CHECK, DOWNLOAD, RESTORE }

data class AppUpdateState(
    val phase: UpdatePhase = UpdatePhase.RESTORING,
    val release: UpdateRelease? = null,
    val downloadedBytes: Long = 0,
    val message: String? = null,
    val checkedAt: Long? = null,
    val retry: UpdateRetry = UpdateRetry.CHECK
) {
    val busy: Boolean get() = phase in setOf(
        UpdatePhase.RESTORING, UpdatePhase.CHECKING, UpdatePhase.DOWNLOADING, UpdatePhase.VERIFYING
    )
}

/** 只承载可直接显示的中文说明，底层异常消息不直接暴露给用户。 */
class UpdateException(message: String) : Exception(message)
