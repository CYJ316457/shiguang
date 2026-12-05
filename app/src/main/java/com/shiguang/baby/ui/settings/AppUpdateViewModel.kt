package com.shiguang.baby.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.data.p2p.P2pProgress
import com.shiguang.baby.data.update.UpdateCoordinator
import com.shiguang.baby.domain.sync.SyncProgress

class AppUpdateViewModel(
    private val app: ShiGuangApp
) : ViewModel() {
    val coordinator: UpdateCoordinator = app.updateCoordinator
    val state = coordinator.state

    /** 读取最新业务状态；不缓存一份容易滞后的“正在同步”标志。 */
    fun installationBlockedReason(importing: Boolean): String? {
        if (importing) return "正在导入媒体，请完成后再安装更新"
        val sync = app.syncCoordinator.progress.value
        if (sync !is SyncProgress.Idle && sync !is SyncProgress.Completed && sync !is SyncProgress.Failed) {
            return "正在同步，请完成后再安装更新"
        }
        val p2p = app.p2pSyncEngine.progress.value
        if (p2p !is P2pProgress.Idle && p2p !is P2pProgress.Done && p2p !is P2pProgress.Failed) {
            return "正在面对面同步，请完成后再安装更新"
        }
        return null
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AppUpdateViewModel(ShiGuangApp.instance) as T
    }
}
