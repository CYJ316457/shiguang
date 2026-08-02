package com.shiguang.baby.domain.sync

enum class SyncIndicatorMotion {
    ROTATE,
    BREATHE
}

data class HomeSyncIndicator(
    val label: String,
    val motion: SyncIndicatorMotion
)

sealed class HomeSyncDialog {
    data class Success(val message: String) : HomeSyncDialog()
    data class Failure(val message: String) : HomeSyncDialog()
}

fun SyncProgress.toHomeSyncIndicator(): HomeSyncIndicator? = when (this) {
    SyncProgress.LoggingIn -> HomeSyncIndicator("登录中", SyncIndicatorMotion.BREATHE)
    SyncProgress.Comparing -> HomeSyncIndicator("正在比对", SyncIndicatorMotion.BREATHE)
    is SyncProgress.Uploading -> HomeSyncIndicator("上传 $current/$total", SyncIndicatorMotion.ROTATE)
    is SyncProgress.Downloading -> HomeSyncIndicator("下载 $current/$total", SyncIndicatorMotion.ROTATE)
    SyncProgress.WritingMeta -> HomeSyncIndicator("正在保存", SyncIndicatorMotion.BREATHE)
    SyncProgress.Idle, is SyncProgress.Completed, is SyncProgress.Failed -> null
}

fun SyncResultEvent.toHomeSyncDialog(): HomeSyncDialog = when (this) {
    is SyncResultEvent.Completed -> HomeSyncDialog.Success(message)
    is SyncResultEvent.Failed -> HomeSyncDialog.Failure(message)
}
