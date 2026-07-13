package com.shiguang.baby.ui.sync

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.data.baidu.BaiduAuthRepository
import com.shiguang.baby.data.sync.SyncCoordinator
import com.shiguang.baby.domain.sync.SyncConflict
import com.shiguang.baby.domain.sync.SyncProgress
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class BaiduSyncUiState(
    val isLoggedIn: Boolean = false,
    val displayName: String? = null,
    val hasCredentials: Boolean = false,
    val lastSyncText: String = "尚未同步",
    val progress: SyncProgress = SyncProgress.Idle,
    val conflicts: List<SyncConflict> = emptyList(),
    val message: String? = null,
    val isBusy: Boolean = false
)

class BaiduSyncViewModel(
    app: Application,
    private val auth: BaiduAuthRepository,
    private val coordinator: SyncCoordinator
) : AndroidViewModel(app) {

    private val _uiState = MutableStateFlow(
        BaiduSyncUiState(
            isLoggedIn = auth.isLoggedIn.value,
            displayName = auth.displayName.value,
            hasCredentials = auth.hasCredentials(),
            lastSyncText = formatLastSync(coordinator.lastSyncAt())
        )
    )
    val uiState: StateFlow<BaiduSyncUiState> = _uiState.asStateFlow()

    private var syncJob: Job? = null

    init {
        viewModelScope.launch {
            auth.isLoggedIn.collect { logged ->
                _uiState.update { it.copy(isLoggedIn = logged) }
            }
        }
        viewModelScope.launch {
            auth.displayName.collect { name ->
                _uiState.update { it.copy(displayName = name) }
            }
        }
        viewModelScope.launch {
            coordinator.progress.collect { p ->
                _uiState.update {
                    it.copy(
                        progress = p,
                        isBusy = p is SyncProgress.Comparing ||
                            p is SyncProgress.Uploading ||
                            p is SyncProgress.Downloading ||
                            p is SyncProgress.WritingMeta ||
                            p is SyncProgress.LoggingIn,
                        message = when (p) {
                            is SyncProgress.Completed -> p.message
                            is SyncProgress.Failed -> p.message
                            else -> it.message
                        },
                        lastSyncText = if (p is SyncProgress.Completed) {
                            formatLastSync(coordinator.lastSyncAt())
                        } else it.lastSyncText
                    )
                }
            }
        }
        viewModelScope.launch {
            coordinator.conflicts.collect { list ->
                _uiState.update { it.copy(conflicts = list) }
            }
        }
        viewModelScope.launch {
            auth.authEvents.collect { event ->
                when (event) {
                    is BaiduAuthRepository.AuthEvent.CodeReceived -> {
                        _uiState.update { it.copy(isBusy = true, message = "正在完成登录…") }
                        val result = auth.exchangeCode(event.code)
                        result.onSuccess {
                            _uiState.update {
                                it.copy(
                                    isBusy = false,
                                    isLoggedIn = true,
                                    displayName = auth.displayName.value,
                                    message = "登录成功"
                                )
                            }
                        }.onFailure { e ->
                            _uiState.update {
                                it.copy(isBusy = false, message = e.message ?: "登录失败")
                            }
                        }
                    }
                    is BaiduAuthRepository.AuthEvent.Error -> {
                        _uiState.update { it.copy(message = event.message) }
                    }
                }
            }
        }
    }

    fun login() {
        if (!auth.hasCredentials()) {
            _uiState.update {
                it.copy(message = "请先在 local.properties 配置 BAIDU_APP_KEY / BAIDU_SECRET_KEY")
            }
            return
        }
        auth.openLogin(getApplication())
    }

    fun logout() {
        auth.logout()
        _uiState.update {
            it.copy(isLoggedIn = false, displayName = null, message = "已退出百度账号")
        }
    }

    fun startSync() {
        if (syncJob?.isActive == true) return
        syncJob = viewModelScope.launch {
            coordinator.sync()
        }
    }

    fun keepLocal(conflict: SyncConflict) {
        viewModelScope.launch {
            runCatching { coordinator.resolveConflictKeepLocal(conflict) }
                .onFailure { e -> _uiState.update { it.copy(message = e.message) } }
        }
    }

    fun keepRemote(conflict: SyncConflict) {
        viewModelScope.launch {
            runCatching { coordinator.resolveConflictKeepRemote(conflict) }
                .onFailure { e -> _uiState.update { it.copy(message = e.message) } }
        }
    }

    fun consumeMessage() {
        _uiState.update { it.copy(message = null) }
    }

    private fun formatLastSync(ms: Long): String {
        if (ms <= 0) return "尚未同步"
        val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return "上次同步：" + fmt.format(Date(ms))
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val app = ShiGuangApp.instance
            return BaiduSyncViewModel(app, app.baiduAuthRepository, app.syncCoordinator) as T
        }
    }
}
