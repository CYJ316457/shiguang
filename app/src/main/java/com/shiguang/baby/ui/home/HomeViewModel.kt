package com.shiguang.baby.ui.home

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.shiguang.baby.ShiGuangApp
import com.shiguang.baby.data.repository.BabyRepository
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MediaImportDeduplicator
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
import com.shiguang.baby.domain.sync.SyncResultEvent
import com.shiguang.baby.domain.sync.toHomeSyncDialog
import com.shiguang.baby.domain.sync.toHomeSyncIndicator
import com.shiguang.baby.ui.upload.CapturedMedia
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque
import java.util.UUID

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
    val animateTimelinePlacement: Boolean = false,
    val placementResetEpoch: Long = 0,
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

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class HomeViewModel(
    private val babyRepository: BabyRepository,
    private val mediaRepository: MediaRepository,
    private val appContext: Context,
    private val syncCoordinator: SyncCoordinator,
    private val p2pResultEvents: Flow<SyncResultEvent> = emptyFlow()
) : ViewModel() {

    private val prefs by lazy {
        appContext.getSharedPreferences("shiguang_ui", Context.MODE_PRIVATE)
    }

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val filterFlow = MutableStateFlow(MediaTypeFilter.ALL)
    private val timelineBuilder = HomeTimelineBuilder()
    private val syncDialogQueue = ArrayDeque<HomeSyncDialog>()
    private class PendingPlacement(
        val request: TimelinePlacementRequest,
        val startedAt: Long = SystemClock.uptimeMillis()
    )
    private var pendingPlacement: PendingPlacement? = null

    private data class HomeContentSnapshot(
        val babyInfo: BabyInfo?,
        val allMediaCount: Int,
        val filter: MediaTypeFilter,
        val timeline: HomeTimelineSnapshot?,
        val mediaItems: List<MediaItem>,
        val placement: PendingPlacement?,
        val placementDecision: TimelinePlacementDecision
    )

    private val refreshMutex = Mutex()
    private val importMutex = Mutex()
    val messageEvent: Channel<String> = Channel(Channel.BUFFERED)
    val refreshErrorEvent: Channel<String> get() = messageEvent

    init {
        val saved = TimelineDensity.fromKey(prefs.getString("timeline_density", null))
        _uiState.value = _uiState.value.copy(
            density = saved,
            densityScale = saved.toScale()
        )

        viewModelScope.launch {
            var previousContent: HomeContentSnapshot? = null
            combine(
                babyRepository.getBabyInfo(),
                mediaRepository.getHomeMediaItems(),
                filterFlow
            ) { babyInfo, mediaItems, filter ->
                Triple(babyInfo, mediaItems, filter)
            }.mapLatest { (babyInfo, mediaItems, filter) ->
                val previous = previousContent
                val placement = pendingPlacement
                withContext(Dispatchers.Default) {
                    HomeContentSnapshot(
                        babyInfo = babyInfo,
                        allMediaCount = mediaItems.size,
                        filter = filter,
                        timeline = babyInfo?.let { info ->
                            timelineBuilder.build(
                                mediaItems.filter { item -> filter.matches(item.mediaType) },
                                info
                            )
                        },
                        mediaItems = mediaItems,
                        placement = placement,
                        placementDecision = if (previous?.babyInfo == babyInfo && previous?.filter == filter) {
                            decideTimelinePlacement(previous?.mediaItems, mediaItems, placement?.request)
                        } else TimelinePlacementDecision.SKIP
                    )
                }
            }.collect { snapshot ->
                val matchesRequest = snapshot.placement != null && snapshot.placement === pendingPlacement
                val animatePlacement = matchesRequest && snapshot.placementDecision == TimelinePlacementDecision.ANIMATE &&
                    SystemClock.uptimeMillis() - requireNotNull(snapshot.placement).startedAt <= 2_000L &&
                    _uiState.value.mediaTypeFilter == snapshot.filter
                if (matchesRequest && snapshot.placementDecision != TimelinePlacementDecision.WAIT) {
                    pendingPlacement = null
                }
                _uiState.update { current ->
                    if (snapshot.babyInfo == null) {
                        current.copy(
                            isLoading = false,
                            needsOnboarding = true,
                            babyInfo = null,
                            timelineItems = emptyList(),
                            animateTimelinePlacement = false,
                            placementResetEpoch = current.placementResetEpoch + 1,
                            hasMedia = false,
                            monthIndex = emptyList(),
                            mediaTypeFilter = snapshot.filter
                        )
                    } else {
                        current.copy(
                            babyInfo = snapshot.babyInfo,
                            timelineItems = requireNotNull(snapshot.timeline).timelineItems,
                            animateTimelinePlacement = animatePlacement && !current.isLoading && !current.isPinching,
                            placementResetEpoch = current.placementResetEpoch + if (animatePlacement) 0 else 1,
                            isLoading = false,
                            needsOnboarding = false,
                            hasMedia = snapshot.allMediaCount > 0,
                            mediaTypeFilter = snapshot.filter,
                            monthIndex = requireNotNull(snapshot.timeline).monthIndex
                        )
                    }
                }
                previousContent = snapshot
            }
        }

        viewModelScope.launch {
            syncCoordinator.progress.collect { progress ->
                _uiState.update { it.copy(syncIndicator = progress.toHomeSyncIndicator()) }
            }
        }

        viewModelScope.launch {
            syncCoordinator.resultEvents.collect { event ->
                handleResultEvent(event)
            }
        }

        // 面对面同步结果同样进首页弹窗队列（与百度通道共用同一展示逻辑）
        viewModelScope.launch {
            p2pResultEvents.collect { event ->
                handleResultEvent(event)
            }
        }
    }

    private fun handleResultEvent(event: SyncResultEvent) {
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

    /**
     * 下拉刷新指示器。时间轴数据由 Room Flow 自动推送（仓库增删改均触发 onDataChanged），
     * 此处刻意不做数据操作，仅维持最短 450ms 指示时长避免闪烁；未来若数据源改为被动拉取，
     * 应在此触发真实刷新。
     */
    fun refresh() {
        viewModelScope.launch {
            if (!refreshMutex.tryLock()) return@launch
            _uiState.update { it.copy(isRefreshing = true) }
            val startedAt = System.currentTimeMillis()
            try {
                val elapsed = System.currentTimeMillis() - startedAt
                if (elapsed < 450) {
                    delay(450 - elapsed)
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                _uiState.update { it.copy(isRefreshing = false) }
                refreshMutex.unlock()
            }
        }
    }

    fun setMediaTypeFilter(filter: MediaTypeFilter) {
        cancelPlacement()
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
        cancelPlacement()
        _uiState.update {
            it.copy(
                scrollToIndex = entry.listIndex,
                showMonthIndex = false
            )
        }
    }

    fun consumeSyncDialog() {
        _uiState.update { it.copy(syncDialog = syncDialogQueue.pollFirst()) }
    }

    fun consumeScrollToIndex() {
        _uiState.update { it.copy(scrollToIndex = null) }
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
            withPlacement(TimelinePlacementRequest(removedIds = ids.toSet())) {
                mediaRepository.deleteByIds(ids)
            }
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
                messageEvent.trySend("请先完善宝宝信息")
                return@launch
            }
            if (captured.takenAt > System.currentTimeMillis() + 60_000) {
                messageEvent.trySend("拍摄时间不能是未来时间")
                return@launch
            }
            insertCaptured(captured, babyInfo.id)
            hideUploadSheet()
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

                var failed = 0
                var duplicates = 0
                var failureMessage: String? = null
                val preparedMedia = mutableListOf<CapturedMedia>()
                val preparedHashes = mutableListOf<String?>()
                val deduplicator = MediaImportDeduplicator()

                limited.forEachIndexed { index, uri ->
                    if (index == 0) {
                        _uiState.update { it.copy(importCurrent = 1, importTotal = limited.size) }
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
                            val media = prepared.media
                            val hash = withContext(Dispatchers.IO) {
                                mediaRepository.computeContentHash(media.uri)
                            }
                            val decision = deduplicator.decide(hash) { h ->
                                mediaRepository.findByContentHash(h) != null
                            }
                            if (decision == MediaImportDeduplicator.Decision.SKIP_DUPLICATE) {
                                duplicates++
                                MediaFileHelper.deleteInternalUri(appContext, media.uri)
                                MediaFileHelper.deleteInternalUri(appContext, media.thumbnailUri)
                            } else {
                                preparedMedia += media
                                preparedHashes += hash
                            }
                        }
                        is MediaImportHelper.PrepareResult.Failure -> {
                            failed++
                            if (failureMessage == null) failureMessage = prepared.message
                        }
                    }
                    _uiState.update {
                        it.copy(importCurrent = index + 1, importTotal = limited.size)
                    }
                }

                val success = if (preparedMedia.isEmpty()) 0 else try {
                    val newItems = preparedMedia.mapIndexed { index, captured ->
                        MediaItem(
                            uuid = UUID.randomUUID().toString(),
                            uri = captured.uri,
                            mediaType = captured.mediaType,
                            takenAt = captured.takenAt,
                            mimeType = captured.mimeType,
                            fileSize = captured.fileSize,
                            durationMs = captured.durationMs,
                            thumbnailUri = captured.thumbnailUri,
                            babyId = babyInfo.id,
                            timeSource = captured.timeSource,
                            motionVideoOffset = captured.motionVideoOffset,
                            motionVideoLength = captured.motionVideoLength,
                            contentHash = preparedHashes[index]
                        )
                    }
                    withPlacement(TimelinePlacementRequest(addedUuids = newItems.map { it.uuid }.toSet())) {
                        mediaRepository.insertAll(newItems)
                    }
                    preparedMedia.size
                } catch (_: Exception) {
                    preparedMedia.forEach { media ->
                        MediaFileHelper.deleteInternalUri(appContext, media.uri)
                        MediaFileHelper.deleteInternalUri(appContext, media.thumbnailUri)
                    }
                    failed += preparedMedia.size
                    0
                }

                val total = limited.size
                val summary = when {
                    success == 0 && duplicates > 0 && failed == 0 -> "内容已存在，无需重复导入"
                    success == 0 -> failureMessage ?: "导入失败，请重试"
                    failed == 0 && duplicates == 0 -> "已导入 $success 项"
                    else -> buildString {
                        append("已导入 $success/$total")
                        if (duplicates > 0) append("，$duplicates 项重复已跳过")
                        if (failed > 0) append("，$failed 项失败")
                    }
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

    /**
     * 单条捕获（拍照/录像/录音）的准备阶段：在 viewModelScope + Dispatchers.IO 执行，
     * 存活于组合之外；与批量导入共用 importMutex 互斥。结果经 onPrepared 回调
     * （主线程）交还调用方 UI。
     */
    fun prepareCapture(
        sourceUri: Uri,
        defaultMime: String = "image/jpeg",
        defaultTakenAt: Long = System.currentTimeMillis(),
        alreadyInternal: Boolean = false,
        durationOverrideMs: Long? = null,
        onPrepared: (MediaImportHelper.PrepareResult) -> Unit
    ) {
        viewModelScope.launch {
            if (!importMutex.tryLock()) {
                messageEvent.trySend("正在导入，请稍候")
                return@launch
            }
            try {
                val prepared = withContext(Dispatchers.IO) {
                    MediaImportHelper.prepareFromUri(
                        context = appContext,
                        sourceUri = sourceUri,
                        defaultMime = defaultMime,
                        defaultTakenAt = defaultTakenAt,
                        alreadyInternal = alreadyInternal,
                        durationOverrideMs = durationOverrideMs
                    )
                }
                onPrepared(prepared)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onPrepared(MediaImportHelper.PrepareResult.Failure(e.message ?: "导入失败，请重试"))
            } finally {
                importMutex.unlock()
            }
        }
    }

    private suspend fun insertCaptured(captured: CapturedMedia, babyId: Long) {
        val hash = withContext(Dispatchers.IO) {
            mediaRepository.computeContentHash(captured.uri)
        }
        if (hash != null && mediaRepository.findByContentHash(hash) != null) {
            MediaFileHelper.deleteInternalUri(appContext, captured.uri)
            MediaFileHelper.deleteInternalUri(appContext, captured.thumbnailUri)
            messageEvent.trySend("该内容已存在，无需重复导入")
            return
        }
        val mediaItem = MediaItem(
            uuid = UUID.randomUUID().toString(),
            uri = captured.uri,
            mediaType = captured.mediaType,
            takenAt = captured.takenAt,
            mimeType = captured.mimeType,
            fileSize = captured.fileSize,
            durationMs = captured.durationMs,
            thumbnailUri = captured.thumbnailUri,
            babyId = babyId,
            timeSource = captured.timeSource,
            motionVideoOffset = captured.motionVideoOffset,
            motionVideoLength = captured.motionVideoLength,
            contentHash = hash
        )
        withPlacement(TimelinePlacementRequest(addedUuids = setOf(mediaItem.uuid))) {
            mediaRepository.insert(mediaItem)
        }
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
        viewModelScope.launch {
            val mediaItem = mediaRepository.getById(id) ?: return@launch
            _uiState.update {
                it.copy(longPressedMediaId = null, editingMediaItem = mediaItem)
            }
        }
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
            withPlacement(TimelinePlacementRequest(removedIds = setOf(id))) {
                mediaRepository.deleteById(id)
            }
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

    fun commitDensity(density: TimelineDensity) {
        if (_uiState.value.density == density) return
        persistDensity(density)
        messageEvent.trySend("已切换到「${density.label}」")
    }

    fun onPinchZoom(zoom: Float) {
        cancelPlacement()
        val scale = (_uiState.value.densityScale * zoom).coerceIn(0.4f, 2.0f)
        _uiState.value = _uiState.value.copy(
            densityScale = scale,
            density = TimelineDensity.fromScale(scale),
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
        cancelPlacement()
        prefs.edit().putString("timeline_density", density.key).apply()
        _uiState.value = _uiState.value.copy(
            density = density,
            densityScale = density.toScale()
        )
    }

    private fun cancelPlacement() {
        pendingPlacement = null
        _uiState.update { it.copy(animateTimelinePlacement = false, placementResetEpoch = it.placementResetEpoch + 1) }
    }

    /** 先登记再写入：Room 可能在 repository 的挂起调用返回前推送新快照。 */
    private suspend fun <T> withPlacement(request: TimelinePlacementRequest, write: suspend () -> T): T {
        val pending = if (request.isSmallChange) PendingPlacement(request) else null
        pendingPlacement = pending
        _uiState.update { it.copy(animateTimelinePlacement = false) }
        return try {
            write()
        } catch (failure: Throwable) {
            if (pendingPlacement === pending) pendingPlacement = null
            throw failure
        }
    }

    class Factory : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            val app = ShiGuangApp.instance
            return HomeViewModel(
                app.babyRepository,
                app.mediaRepository,
                app.applicationContext,
                app.syncCoordinator,
                app.p2pSyncEngine.resultEvents
            ) as T
        }
    }
}
