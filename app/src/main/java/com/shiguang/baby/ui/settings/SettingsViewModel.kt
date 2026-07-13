package com.shiguang.baby.ui.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.domain.model.BabyInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class SettingsUiState(
    val name: String = "我的宝宝",
    val birthDate: Long = System.currentTimeMillis(),
    val avatarUri: String? = null,
    val isSaved: Boolean = false,
    val showConfirmDialog: Boolean = false,
    val saveCompleted: Boolean = false,
    val isFirstSetup: Boolean = true
)

class SettingsViewModel(
    private val babyRepository: BabyRepository
) : ViewModel() {

    private val defaultAvatarUri: String =
        AvatarPresets.toResourceUri(ShiGuangApp.instance, AvatarPresets.drawableIds.first())

    private val _uiState = MutableStateFlow(SettingsUiState(avatarUri = defaultAvatarUri))
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val babyInfo = babyRepository.getBabyInfoOnce()
            if (babyInfo != null) {
                _uiState.value = SettingsUiState(
                    name = babyInfo.name,
                    birthDate = babyInfo.birthDate,
                    // 历史数据若未设置头像，默认使用第一张预选
                    avatarUri = babyInfo.avatarUri?.takeIf { it.isNotBlank() } ?: defaultAvatarUri,
                    isSaved = true,
                    isFirstSetup = false
                )
            } else {
                _uiState.value = SettingsUiState(avatarUri = defaultAvatarUri)
            }
        }
    }

    fun updateName(name: String) {
        _uiState.value = _uiState.value.copy(name = name, saveCompleted = false)
    }

    fun updateBirthDate(date: Long) {
        _uiState.value = _uiState.value.copy(birthDate = date, saveCompleted = false)
    }

    fun updateAvatarUri(uri: String?) {
        _uiState.value = _uiState.value.copy(avatarUri = uri, saveCompleted = false)
    }

    fun showConfirmDialog() {
        _uiState.value = _uiState.value.copy(showConfirmDialog = true)
    }

    fun dismissConfirmDialog() {
        _uiState.value = _uiState.value.copy(showConfirmDialog = false)
    }

    fun consumeSaveCompleted() {
        _uiState.value = _uiState.value.copy(saveCompleted = false)
    }

    fun save() {
        viewModelScope.launch {
            val state = _uiState.value
            val existing = babyRepository.getBabyInfoOnce()
            val avatarUri = state.avatarUri?.takeIf { it.isNotBlank() }
                ?: existing?.avatarUri?.takeIf { it.isNotBlank() }
                ?: defaultAvatarUri
            babyRepository.saveBabyInfo(
                BabyInfo(
                    id = existing?.id ?: 0,
                    name = state.name.ifBlank { "我的宝宝" },
                    birthDate = state.birthDate,
                    avatarUri = avatarUri,
                    createdAt = existing?.createdAt ?: System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis()
                )
            )
            _uiState.value = state.copy(
                isSaved = true,
                showConfirmDialog = false,
                saveCompleted = true,
                isFirstSetup = false,
                name = state.name.ifBlank { "我的宝宝" },
                avatarUri = avatarUri
            )
        }
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SettingsViewModel(ShiGuangApp.instance.babyRepository) as T
        }
    }
}
