package com.shiguang.baby.ui.home

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MediaImportHelper
import com.shiguang.baby.data.repository.MediaRepository
import com.shiguang.baby.data.sync.SyncCoordinator
import com.shiguang.baby.domain.model.BabyInfo
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimeSource
import com.shiguang.baby.domain.model.TimelineDensity
import com.shiguang.baby.domain.model.TimelineDensity.Companion.toScale
import com.shiguang.baby.domain.model.TimelineItem
import com.shiguang.baby.domain.sync.HomeSyncDialog
import com.shiguang.baby.domain.sync.HomeSyncIndicator
import com.shiguang.baby.domain.sync.toHomeSyncDialog
import com.shiguang.baby.domain.sync.toHomeSyncIndicator
import com.shiguang.baby.domain.usecase.CalculateRelativeTimeUseCase
import com.shiguang.baby.ui.upload.CapturedMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque

enum class MediaTypeFilter(val label: String) {
    ALL("全部"),
    PHOTO("照片"),
    VIDEO("视频"),
    AUDIO("音频");

    fun matches(type: MediaType): Boolean = when (this) {
        ALL -> true
        PHOTO -> type == MediaType.PHOTO
        VIDEO -> type == MediaType.VIDEO
        AUDIO -> type == MediaType.AUDIO
    }
}

data class MonthIndexEntry(
    val key: String,
    val label: String,
    val count: Int,
    val listIndex: Int
)

data class HomeUiState(
    val babyInfo: BabyInfo? = null,
    val timelineItems: List<TimelineItem> = emptyList(),
    val isLoading: Boolean = true,
    val showUploadSheet: Boolean = false,
    val needsOnboarding: Boolean = false,
    val longPressedMediaId: Long? = null,
    val longPressX: Float? = null,
    val longPressY: Float? = null,
    val pendingDeleteMediaId: Long? = null,
    val editingMediaItem: MediaItem? = null,
    val isRefreshing: Boolean = false,
    val hasMedia: Boolean = false,
    val density: TimelineDensity = TimelineDensity.STANDARD,
    val densityScale: Float = 1f,
    val isPinching: Boolean = false,
    val isImporting: Boolean = false,
    val importCurrent: Int = 0,
    val importTotal: Int = 0,
    val mediaTypeFilter: MediaTypeFilter = MediaTypeFilter.ALL,
    val showFilterBar: Boolean = false,
    val showMonthIndex: Boolean = false,
    val monthIndex: List<MonthIndexEntry> = emptyList(),
    val selectionMode: Boolean = false,
    val selectedIds: Set<Long> = emptySet(),
    val pendingBatchDelete: Boolean = false,
    val scrollToIndex: Int? = null,
    val syncIndicator: HomeSyncIndicator? = null,
    val syncDialog: HomeSyncDialog? = null
)

class HomeViewModel(
    private val babyRepository: BabyRepository,
    private val mediaRepository: MediaRepository,
    private val appContext: Context,
    private val syncCoordinator: SyncCoordinator
) : ViewModel() {

    private val prefs by lazy {
        appContext.getSharedPreferences("shiguang_ui", Context.MODE_PRIVATE)
    }

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val rawMediaItems = MutableStateFlow<List<MediaItem>>(emptyList())
    private val filterFlow = MutableStateFlow(MediaTypeFilter.ALL)
    private val syncDialogQueue = ArrayDeque<HomeSyncDialog>()

    private val refreshMutex = Mutex()
    private val importMutex = Mutex()
    val messageEvent: Channel<String> = Channel(Channel.BUFFERED)
    val refreshErrorEvent: Channel<String> get() = messageEvent

    init {
        val saved = TimelineDensity.fromKey(prefs.getString("timeline_density", null))
        _uiState.value = _uiState.value.copy(density = saved, densityScale = saved.toScale())

        viewModelScope.launch {
            mediaRepository.getAllMediaItems().collect { items ->
                rawMediaItems.value = items
            }
        }

        viewModelScope.launch {
            combine(
                babyRepository.getBabyInfo(),
                rawMediaItems,
                filterFlow
            ) { babyInfo, mediaItems, filter ->
                Triple(babyInfo, mediaItems, filter)
            }.collect { (babyInfo, mediaItems, filter) ->
                if (babyInfo == null) {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            needsOnboarding = true,
                            babyInfo = null,
                            timelineItems = emptyList(),
                            hasMedia = false,
                            monthIndex = emptyList()
                        )
                    }
                    return@collect
                }

                val filtered = mediaItems.filter { filter.matches(it.mediaType) }
                val timelineItems = buildTimeline(filtered, babyInfo)
                val monthIndex = buildMonthIndex(timelineItems)
                _uiState.update {
                    it.copy(
                        babyInfo = babyInfo,
                        timelineItems = timelineItems,
                        isLoading = false,
                        needsOnboarding = false,
                        hasMedia = mediaItems.isNotEmpty(),
                        mediaTypeFilter = filter,
                        monthIndex = monthIndex
                    )
                }
            }
        }

        viewModelScope.launch {
            syncCoordinator.progress.collect { progress ->
                _uiState.update { it.copy(syncIndicator = progress.toHomeSyncIndicator()) }
            }
        }

        viewModelScope.launch {
            syncCoordinator.resultEvents.collect { event ->
                val dialog = event.toHomeSyncDialog()
                _uiState.update { state ->
                    if (state.syncDialog == null) {
                        state.copy(syncDialog = dialog)
                    } else {
                        syncDialogQueue.addLast(dialog)
                        state
                    }
                }
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            if (!refreshMutex.tryLock()) return@launch
            _uiState.update { it.copy(isRefreshing = true) }
            val startedAt = System.currentTimeMillis()
            try {
                withTimeout(8_000) {
                    val babyInfo = babyRepository.getBabyInfoOnce()
                    if (babyInfo == null) {
                        _uiState.update {
                            it.copy(needsOnboarding = true, isLoading = false)
                        }
                        return@withTimeout
                    }
                    val mediaItems = mediaRepository.getAllMediaItemsOnce()
                    rawMediaItems.value = mediaItems
                    val filter = filterFlow.value
                    val filtered = mediaItems.filter { filter.matches(it.mediaType) }
                    val timelineItems = buildTimeline(filtered, babyInfo)
                    _uiState.update {
                        it.copy(
                            babyInfo = babyInfo,
                            timelineItems = timelineItems,
                            needsOnboarding = false,
                            hasMedia = mediaItems.isNotEmpty(),
                            monthIndex = buildMonthIndex(timelineItems)
                        )
                    }
                }
                val elapsed = System.currentTimeMillis() - startedAt
                if (elapsed < 450) {
                    delay(450 - elapsed)
                }
            } catch (e: TimeoutCancellationException) {
                messageEvent.trySend("刷新超时，请稍后重试")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                messageEvent.trySend("刷新失败，请稍后重试")
            } finally {
                _uiState.update { it.copy(isRefreshing = false) }
                refreshMutex.unlock()
            }
        }
    }

    private fun buildTimeline(
        mediaItems: List<MediaItem>,
        babyInfo: BabyInfo
    ): List<TimelineItem> {
        val zone = ZoneId.systemDefault()
        val dayFmt = DateTimeFormatter.ISO_LOCAL_DATE

        data class DayBucket(
            val dayKey: String,
            val dayStart: Long,
            val deltaDays: Int,
            val description: String,
            val items: List<MediaItem>
        )

        val buckets = mediaItems.groupBy { item ->
            Instant.ofEpochMilli(item.takenAt).atZone(zone).toLocalDate()
        }.map { (day, items) ->
            val sorted = items.sortedByDescending { it.takenAt }
            val anchor = sorted.first()
            DayBucket(
                dayKey = day.format(dayFmt),
                dayStart = day.atStartOfDay(zone).toInstant().toEpochMilli(),
                deltaDays = CalculateRelativeTimeUseCase.calculateDeltaDays(
                    anchor.takenAt, babyInfo.birthDate
                ),
                description = CalculateRelativeTimeUseCase.generateRelativeDescription(
                    anchor.takenAt, babyInfo.birthDate
                ),
                items = sorted
            )
        }.sortedWith(
            compareByDescending<DayBucket> { it.deltaDays }
                .thenByDescending { it.dayStart }
        )

        val dayItems: List<TimelineItem> = buckets.map { b ->
            if (b.items.size == 1) {
                TimelineItem.Media(
                    mediaItem = b.items.first(),
                    relativeDescription = b.description,
                    deltaDays = b.deltaDays
                )
            } else {
                TimelineItem.DayGroup(
                    dayKey = b.dayKey,
                    dayStartMillis = b.dayStart,
                    relativeDescription = b.description,
                    deltaDays = b.deltaDays,
                    mediaItems = b.items
                )
            }
        }

        val birthMarker = TimelineItem.BirthMarker(
            birthDate = babyInfo.birthDate,
            babyName = babyInfo.name
        )
        val insertIndex = dayItems.indexOfLast {
            when (it) {
                is TimelineItem.Media -> it.deltaDays >= 0
                is TimelineItem.DayGroup -> it.deltaDays >= 0
                is TimelineItem.BirthMarker -> false
            }
        } + 1
        val result = dayItems.toMutableList()
        result.add(insertIndex.coerceIn(0, result.size), birthMarker)
        return result
    }

    private fun buildMonthIndex(timelineItems: List<TimelineItem>): List<MonthIndexEntry> {
        val zone = ZoneId.systemDefault()
        data class Acc(val count: Int, val firstIndex: Int)
        val map = linkedMapOf<YearMonth, Acc>()
        timelineItems.forEachIndexed { index, item ->
            val (millis, itemCount) = when (item) {
                is TimelineItem.Media -> item.mediaItem.takenAt to 1
                is TimelineItem.DayGroup -> item.dayStartMillis to item.mediaItems.size
                is TimelineItem.BirthMarker -> return@forEachIndexed
            }
            val ym = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate().let {
                YearMonth.of(it.year, it.month)
            }
            val existing = map[ym]
            if (existing == null) {
                map[ym] = Acc(count = itemCount, firstIndex = index)
            } else {
                map[ym] = existing.copy(count = existing.count + itemCount)
            }
        }
        return map.entries
            .sortedByDescending { it.key }
            .map { (ym, acc) ->
                MonthIndexEntry(
                    key = "%04d-%02d".format(ym.year, ym.monthValue),
                    label = "${ym.year}年${ym.monthValue}月",
                    count = acc.count,
                    listIndex = acc.firstIndex
                )
            }
    }

    fun setMediaTypeFilter(filter: MediaTypeFilter) {
        filterFlow.value = filter
        // 筛选变化后清掉不可见选择，避免误删
        _uiState.update {
            it.copy(
                mediaTypeFilter = filter,
                selectedIds = if (it.selectionMode) emptySet() else it.selectedIds
            )
        }
    }

    fun toggleFilterBar() {
        _uiState.update { it.copy(showFilterBar = !it.showFilterBar) }
    }

    fun showMonthIndex() {
        _uiState.update { it.copy(showMonthIndex = true) }
    }

    fun hideMonthIndex() {
        _uiState.update { it.copy(showMonthIndex = false) }
    }

    fun jumpToMonth(entry: MonthIndexEntry) {
        _uiState.update {
            it.copy(
                scrollToIndex = entry.listIndex,
                showMonthIndex = false
            )
        }
    }

    fun consumeScrollToIndex() {
        _uiState.update { it.copy(scrollToIndex = null) }
    }

    fun consumeSyncDialog() {
        _uiState.update { it.copy(syncDialog = syncDialogQueue.pollFirst()) }
    }

    fun enterSelectionMode(initialId: Long? = null) {
        _uiState.update {
            it.copy(
                selectionMode = true,
                selectedIds = if (initialId != null) setOf(initialId) else emptySet(),
                longPressedMediaId = null
            )
        }
    }

    fun exitSelectionMode() {
        _uiState.update {
            it.copy(
                selectionMode = false,
                selectedIds = emptySet(),
                pendingBatchDelete = false
            )
        }
    }

    fun toggleSelect(id: Long) {
        _uiState.update { state ->
            val next = state.selectedIds.toMutableSet()
            if (!next.add(id)) next.remove(id)
            state.copy(selectedIds = next)
        }
    }

    fun selectAllVisible() {
        val ids = collectVisibleMediaIds(_uiState.value.timelineItems)
        _uiState.update { it.copy(selectedIds = ids) }
    }

    fun clearSelection() {
        _uiState.update { it.copy(selectedIds = emptySet()) }
    }

    fun requestBatchDelete() {
        if (_uiState.value.selectedIds.isEmpty()) return
        _uiState.update { it.copy(pendingBatchDelete = true) }
    }

    fun cancelBatchDelete() {
        _uiState.update { it.copy(pendingBatchDelete = false) }
    }

    fun confirmBatchDelete() {
        val ids = _uiState.value.selectedIds.toList()
        if (ids.isEmpty()) {
            _uiState.update { it.copy(pendingBatchDelete = false) }
            return
        }
        viewModelScope.launch {
            mediaRepository.deleteByIds(ids)
            _uiState.update {
                it.copy(
                    pendingBatchDelete = false,
                    selectionMode = false,
                    selectedIds = emptySet()
                )
            }
            messageEvent.trySend("已删除 ${ids.size} 项")
        }
    }

    private fun collectVisibleMediaIds(items: List<TimelineItem>): Set<Long> {
        val ids = mutableSetOf<Long>()
        items.forEach { item ->
            when (item) {
                is TimelineItem.Media -> ids.add(item.mediaItem.id)
                is TimelineItem.DayGroup -> item.mediaItems.forEach { ids.add(it.id) }
                is TimelineItem.BirthMarker -> Unit
            }
        }
        return ids
    }

    fun showUploadSheet() {
        if (_uiState.value.isImporting) {
            messageEvent.trySend("正在导入，请稍候")
            return
        }
        _uiState.value = _uiState.value.copy(showUploadSheet = true)
    }

    fun hideUploadSheet() {
        _uiState.value = _uiState.value.copy(showUploadSheet = false)
    }

    fun addCapturedMedia(captured: CapturedMedia) {
        viewModelScope.launch {
            val babyInfo = babyRepository.getBabyInfoOnce()
            if (babyInfo == null) {
                MediaFileHelper.deleteCaptureUriString(appContext, captured.uri)
                messageEvent.trySend("请先完善宝宝信息")
                return@launch
            }
            if (captured.takenAt > System.currentTimeMillis() + 60_000) {
                MediaFileHelper.deleteCaptureUriString(appContext, captured.uri)
                messageEvent.trySend("拍摄时间不能是未来时间")
                return@launch
            }
            try {
                insertCaptured(captured, babyInfo.id)
                hideUploadSheet()
                messageEvent.trySend(
                    when (captured.mediaType) {
                        MediaType.PHOTO -> "照片已添加"
                        MediaType.VIDEO -> "视频已添加"
                        MediaType.AUDIO -> "音频已添加"
                    }
                )
            } catch (_: Exception) {
                MediaFileHelper.deleteCaptureUriString(appContext, captured.uri)
                messageEvent.trySend("保存失败，请重试")
            }
        }
    }

    fun importBatch(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            if (!importMutex.tryLock()) {
                messageEvent.trySend("正在导入，请稍候")
                return@launch
            }
            try {
                val babyInfo = babyRepository.getBabyInfoOnce()
                if (babyInfo == null) {
                    messageEvent.trySend("请先完善宝宝信息")
                    return@launch
                }

                val limited = uris.take(MediaImportHelper.MAX_BATCH_ITEMS)
                if (uris.size > limited.size) {
                    messageEvent.trySend(
                        "一次最多导入 ${MediaImportHelper.MAX_BATCH_ITEMS} 项，已截取前 ${MediaImportHelper.MAX_BATCH_ITEMS} 项"
                    )
                }

                hideUploadSheet()
                _uiState.update {
                    it.copy(
                        isImporting = true,
                        importCurrent = 0,
                        importTotal = limited.size
                    )
                }

                var success = 0
                var failed = 0

                limited.forEachIndexed { index, uri ->
                    _uiState.update {
                        it.copy(importCurrent = index + 1, importTotal = limited.size)
                    }
                    val prepared = withContext(Dispatchers.IO) {
                        MediaImportHelper.prepareFromUri(
                            context = appContext,
                            sourceUri = uri,
                            defaultMime = "image/jpeg",
                            alreadyInternal = false
                        )
                    }
                    when (prepared) {
                        is MediaImportHelper.PrepareResult.Success -> {
                            try {
                                insertCaptured(prepared.media, babyInfo.id)
                                success++
                            } catch (_: Exception) {
                                MediaFileHelper.deleteInternalUri(appContext, prepared.media.uri)
                                failed++
                            }
                        }
                        is MediaImportHelper.PrepareResult.Failure -> failed++
                    }
                }

                val total = limited.size
                val summary = when {
                    success == 0 -> "导入失败，请重试"
                    failed == 0 -> "已导入 $success 项"
                    else -> "已导入 $success/$total，$failed 项失败"
                }
                messageEvent.trySend(summary)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                messageEvent.trySend("导入失败，请重试")
            } finally {
                _uiState.update {
                    it.copy(isImporting = false, importCurrent = 0, importTotal = 0)
                }
                importMutex.unlock()
            }
        }
    }

    private suspend fun insertCaptured(captured: CapturedMedia, babyId: Long) {
        val mediaItem = MediaItem(
            uri = captured.uri,
            mediaType = captured.mediaType,
            takenAt = captured.takenAt,
            mimeType = captured.mimeType,
            fileSize = captured.fileSize,
            durationMs = captured.durationMs,
            babyId = babyId,
            timeSource = captured.timeSource
        )
        mediaRepository.insert(mediaItem)
    }

    fun showMessage(message: String) {
        messageEvent.trySend(message)
    }

    fun onLongPressMedia(id: Long, x: Float, y: Float) {
        if (_uiState.value.selectionMode) {
            toggleSelect(id)
            return
        }
        _uiState.value = _uiState.value.copy(
            longPressedMediaId = id,
            longPressX = x,
            longPressY = y
        )
    }

    fun dismissMenu() {
        _uiState.value = _uiState.value.copy(longPressedMediaId = null)
    }

    fun requestDelete(id: Long) {
        _uiState.value = _uiState.value.copy(
            longPressedMediaId = null,
            pendingDeleteMediaId = id
        )
    }

    fun requestEdit(id: Long) {
        val mediaItem = findMediaInTimeline(id) ?: return
        _uiState.value = _uiState.value.copy(
            longPressedMediaId = null,
            editingMediaItem = mediaItem
        )
    }

    fun findMediaInTimeline(id: Long): MediaItem? {
        uiState.value.timelineItems.forEach { item ->
            when (item) {
                is TimelineItem.Media -> if (item.mediaItem.id == id) return item.mediaItem
                is TimelineItem.DayGroup -> item.mediaItems.firstOrNull { it.id == id }?.let { return it }
                is TimelineItem.BirthMarker -> Unit
            }
        }
        return null
    }

    fun mediaForDay(dayKey: String): List<MediaItem> {
        val group = uiState.value.timelineItems
            .filterIsInstance<TimelineItem.DayGroup>()
            .firstOrNull { it.dayKey == dayKey }
        if (group != null) return group.mediaItems
        return uiState.value.timelineItems
            .filterIsInstance<TimelineItem.Media>()
            .map { it.mediaItem }
            .filter {
                val zone = ZoneId.systemDefault()
                val key = Instant.ofEpochMilli(it.takenAt).atZone(zone).toLocalDate()
                    .format(DateTimeFormatter.ISO_LOCAL_DATE)
                key == dayKey
            }
    }

    fun dismissEdit() {
        _uiState.value = _uiState.value.copy(editingMediaItem = null)
    }

    fun saveEditedMedia(updated: MediaItem) {
        viewModelScope.launch {
            if (updated.takenAt > System.currentTimeMillis() + 60_000) {
                messageEvent.trySend("拍摄时间不能是未来时间")
                return@launch
            }
            val original = _uiState.value.editingMediaItem
            val withSource = if (original != null && original.takenAt != updated.takenAt) {
                updated.copy(timeSource = TimeSource.MANUAL)
            } else {
                updated
            }
            mediaRepository.update(withSource)
            _uiState.value = _uiState.value.copy(editingMediaItem = null)
        }
    }

    fun confirmDelete() {
        val id = _uiState.value.pendingDeleteMediaId ?: return
        viewModelScope.launch {
            mediaRepository.deleteById(id)
            _uiState.value = _uiState.value.copy(pendingDeleteMediaId = null)
        }
    }

    fun cancelDelete() {
        _uiState.value = _uiState.value.copy(pendingDeleteMediaId = null)
    }

    fun cycleDensity() {
        val next = _uiState.value.density.next()
        persistDensity(next)
        messageEvent.trySend("已切换到「${next.label}」")
    }

    fun onPinchZoom(zoom: Float) {
        val scale = (_uiState.value.densityScale * zoom).coerceIn(0.4f, 2.0f)
        val density = TimelineDensity.fromScale(scale)
        _uiState.value = _uiState.value.copy(
            densityScale = scale,
            density = density,
            isPinching = true
        )
    }

    fun commitDensityFromScale() {
        if (!_uiState.value.isPinching) return
        val density = TimelineDensity.fromScale(_uiState.value.densityScale)
        persistDensity(density)
        _uiState.value = _uiState.value.copy(isPinching = false)
        messageEvent.trySend("已切换到「${density.label}」")
    }

    private fun persistDensity(density: TimelineDensity) {
        prefs.edit().putString("timeline_density", density.key).apply()
        _uiState.value = _uiState.value.copy(
            density = density,
            densityScale = density.toScale()
        )
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val app = ShiGuangApp.instance
            return HomeViewModel(
                app.babyRepository,
                app.mediaRepository,
                app.applicationContext,
                app.syncCoordinator
            ) as T
        }
    }
}
