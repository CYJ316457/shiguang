package com.shiguang.baby.ui.home

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.snap
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import com.shiguang.baby.ui.theme.ShiGuangMotion
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroidSize
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import com.shiguang.baby.ui.components.MotionProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.util.fastAny
import androidx.compose.ui.util.fastForEach
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import com.shiguang.baby.domain.model.TimelineItem
import com.shiguang.baby.domain.sync.HomeSyncDialog
import com.shiguang.baby.ui.components.ShiGuangTopBar
import com.shiguang.baby.ui.components.snow.SnowfallBox
import com.shiguang.baby.ui.theme.Primary
import com.shiguang.baby.ui.upload.UploadActionSheet
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.receiveAsFlow
import kotlin.math.abs
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.shiguang.baby.R

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(
    onNavigateToSettings: () -> Unit,
    onOpenPreview: (Long) -> Unit,
    onOpenShareTimeline: () -> Unit = {},
    onOpenBaiduSync: () -> Unit = {},
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory())
) {
    val uiState by viewModel.uiState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    val placementBlocked = listState.isScrollInProgress || uiState.isPinching || uiState.scrollToIndex != null
    // snap 不能取消 Foundation 1.7 的在途动画。禁播时真正卸载节点，跨两个帧边界后再恢复位置追踪。
    var placementTracking by remember(uiState.placementResetEpoch, placementBlocked) { mutableStateOf(false) }
    LaunchedEffect(uiState.placementResetEpoch, placementBlocked) {
        if (!placementBlocked) {
            withFrameNanos { }
            withFrameNanos { }
            placementTracking = true
        }
    }

    // 当日媒体弹窗：点击「更多」格时记录 dayKey，非 null 时弹出
    var dayDialogKey by rememberSaveable { mutableStateOf<String?>(null) }

    val surfaceAlpha by remember {
        derivedStateOf {
            val idx = listState.firstVisibleItemIndex
            val offset = listState.firstVisibleItemScrollOffset
            when {
                idx > 0 -> 0.94f
                offset <= 0 -> 0f
                else -> (offset / 120f).coerceIn(0f, 0.94f)
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messageEvent.receiveAsFlow().collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    // 用 updated state，避免闭包读到旧 isPinching
    val isPinching by rememberUpdatedState(uiState.isPinching)
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .distinctUntilChanged()
            .collect { scrolling ->
                if (!scrolling && isPinching) {
                    viewModel.commitDensityFromScale()
                }
            }
    }

    LaunchedEffect(uiState.scrollToIndex) {
        val index = uiState.scrollToIndex ?: return@LaunchedEffect
        val maxIndex = (uiState.timelineItems.size - 1).coerceAtLeast(0)
        val target = index.coerceIn(0, maxIndex)
        if (uiState.timelineItems.isNotEmpty()) {
            listState.animateScrollToItem(target)
        }
        viewModel.consumeScrollToIndex()
    }

    when (val syncDialog = uiState.syncDialog) {
        is HomeSyncDialog.Success -> {
            AlertDialog(
                onDismissRequest = viewModel::consumeSyncDialog,
                title = { Text("同步完成") },
                text = { Text(syncDialog.message) },
                confirmButton = {
                    TextButton(onClick = viewModel::consumeSyncDialog) {
                        Text("知道了")
                    }
                }
            )
        }

        is HomeSyncDialog.Failure -> {
            AlertDialog(
                onDismissRequest = viewModel::consumeSyncDialog,
                title = { Text("同步失败") },
                text = { Text(syncDialog.message) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            viewModel.consumeSyncDialog()
                            onOpenBaiduSync()
                        }
                    ) {
                        Text("查看同步")
                    }
                },
                dismissButton = {
                    TextButton(onClick = viewModel::consumeSyncDialog) {
                        Text("知道了")
                    }
                }
            )
        }

        null -> Unit
    }

    if (uiState.pendingDeleteMediaId != null) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelDelete() },
            title = { Text("确认删除") },
            text = { Text("删除后无法恢复，确定要删除这条记录吗？") },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmDelete() }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelDelete() }) {
                    Text("取消")
                }
            }
        )
    }

    if (uiState.pendingBatchDelete) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelBatchDelete() },
            title = { Text("确认批量删除") },
            text = {
                Text("将删除已选 ${uiState.selectedIds.size} 项，删除后无法恢复。")
            },
            confirmButton = {
                TextButton(onClick = { viewModel.confirmBatchDelete() }) {
                    Text("删除", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelBatchDelete() }) {
                    Text("取消")
                }
            }
        )
    }

    if (uiState.isImporting) {
        Dialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false
            )
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(16.dp)
                    )
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "正在导入 ${uiState.importCurrent}/${uiState.importTotal}…",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(12.dp))
                MotionProgressIndicator(
                    current = uiState.importCurrent,
                    total = uiState.importTotal,
                    modifier = Modifier.fillMaxWidth(),
                    color = Primary,
                    trackColor = Primary.copy(alpha = 0.15f)
                )
            }
        }
    }

    Scaffold(
        topBar = {
            ShiGuangTopBar(
                surfaceAlpha = surfaceAlpha,
                densityLabel = uiState.density.label,
                onDensityClick = if (uiState.selectionMode) null else {
                    { viewModel.cycleDensity() }
                },
                onShareClick = if (uiState.selectionMode) null else onOpenShareTimeline,
                onFilterClick = if (uiState.selectionMode) null else {
                    { viewModel.toggleFilterBar() }
                },
                onMonthIndexClick = if (uiState.selectionMode) null else {
                    { viewModel.showMonthIndex() }
                },
                syncIndicator = uiState.syncIndicator,
                onSyncClick = onOpenBaiduSync,
                selectionMode = uiState.selectionMode,
                selectedCount = uiState.selectedIds.size,
                onExitSelection = { viewModel.exitSelectionMode() },
                onSelectAll = { viewModel.selectAllVisible() },
                onDeleteSelected = { viewModel.requestBatchDelete() },
                onSettingsClick = onNavigateToSettings,
                onAddClick = { viewModel.showUploadSheet() }
            )
        },
        bottomBar = {
            AnimatedVisibility(
                visible = uiState.selectionMode,
                enter = fadeIn(tween(ShiGuangMotion.BottomBarEnterMillis)) +
                    slideInVertically(tween(ShiGuangMotion.BottomBarEnterMillis)) { it } +
                    expandVertically(tween(ShiGuangMotion.BottomBarEnterMillis), expandFrom = Alignment.Bottom),
                exit = fadeOut(tween(ShiGuangMotion.BottomBarExitMillis)) +
                    slideOutVertically(tween(ShiGuangMotion.BottomBarExitMillis)) { it } +
                    shrinkVertically(tween(ShiGuangMotion.BottomBarExitMillis), shrinkTowards = Alignment.Bottom)
            ) {
                SelectionBottomBar(
                    selectedCount = uiState.selectedIds.size,
                    enabled = uiState.selectionMode,
                    onCancel = { viewModel.exitSelectionMode() },
                    onDelete = { viewModel.requestBatchDelete() }
                )
            }
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
    ) { paddingValues ->
        Box(modifier = Modifier.fillMaxSize().padding(paddingValues)) {
            when {
                uiState.isLoading -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Primary)
                    }
                }
                uiState.needsOnboarding -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Primary)
                    }
                }
                else -> {
                    Column(modifier = Modifier.fillMaxSize()) {
                        MediaTypeFilterBar(
                            visible = uiState.showFilterBar && !uiState.selectionMode,
                            selected = uiState.mediaTypeFilter,
                            onSelect = { viewModel.setMediaTypeFilter(it) }
                        )
                        PullToRefreshBox(
                            isRefreshing = uiState.isRefreshing,
                            onRefresh = { viewModel.refresh() },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            SnowfallBox(modifier = Modifier.fillMaxSize()) {
                                Canvas(Modifier.fillMaxSize()) {
                                    // 对齐圆点槽中心（TimelineDotSlotWidth / 2 + 列表 start padding）
                                    val x = (TimelineDotSlotWidth / 2).toPx() + 8.dp.toPx()
                                    drawLine(
                                        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                                            colors = listOf(
                                                Primary.copy(alpha = 0.05f),
                                                Primary.copy(alpha = 0.42f),
                                                Primary.copy(alpha = 0.42f),
                                                Primary.copy(alpha = 0.08f)
                                            )
                                        ),
                                        start = Offset(x, 0f),
                                        end = Offset(x, size.height),
                                        strokeWidth = 2.5.dp.toPx()
                                    )
                                }
                                LazyColumn(
                                    state = listState,
                                    contentPadding = PaddingValues(
                                        start = 8.dp,
                                        end = 14.dp,
                                        top = 8.dp,
                                        bottom = if (uiState.selectionMode) 16.dp else 32.dp
                                    ),
                                    // 仅双指时消费缩放，单指下拉/滚动交给 PullToRefresh + LazyColumn
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .pointerInput(Unit) {
                                            awaitEachGesture {
                                                awaitFirstDown(requireUnconsumed = false)
                                                var zoom = 1f
                                                var pastTouchSlop = false
                                                val touchSlop = viewConfiguration.touchSlop
                                                do {
                                                    val event = awaitPointerEvent()
                                                    val canceled = event.changes.fastAny { it.isConsumed }
                                                    if (!canceled) {
                                                        val zoomChange = event.calculateZoom()
                                                        if (!pastTouchSlop) {
                                                            zoom *= zoomChange
                                                            val centroidSize =
                                                                event.calculateCentroidSize(useCurrent = false)
                                                            val zoomMotion = abs(1 - zoom) * centroidSize
                                                            if (zoomMotion > touchSlop &&
                                                                event.changes.size >= 2
                                                            ) {
                                                                pastTouchSlop = true
                                                            }
                                                        }
                                                        if (pastTouchSlop &&
                                                            zoomChange != 1f &&
                                                            event.changes.size >= 2
                                                        ) {
                                                            viewModel.onPinchZoom(zoomChange)
                                                            event.changes.fastForEach {
                                                                if (it.positionChanged()) it.consume()
                                                            }
                                                        }
                                                    }
                                                } while (event.changes.fastAny { it.pressed })

                                                if (pastTouchSlop) {
                                                    viewModel.commitDensityFromScale()
                                                }
                                            }
                                        }
                                ) {
                                    items(
                                        items = uiState.timelineItems,
                                        key = { item -> item.stableKey },
                                        // contentType 帮助 LazyColumn 复用同类型 slot，减少滚动时 measure/composition 开销
                                        contentType = { item ->
                                            when (item) {
                                                is TimelineItem.Media -> "media"
                                                is TimelineItem.DayGroup -> "day"
                                                is TimelineItem.BirthMarker -> "birth"
                                            }
                                        }
                                    ) { item ->
                                        val placement = if (!placementTracking || placementBlocked) Modifier else Modifier.animateItem(
                                            fadeInSpec = null,
                                            placementSpec = if (uiState.animateTimelinePlacement &&
                                                !listState.isScrollInProgress && !uiState.isPinching &&
                                                uiState.scrollToIndex == null
                                            ) tween<IntOffset>(ShiGuangMotion.TimelinePlacementMillis) else snap<IntOffset>(),
                                            fadeOutSpec = null
                                        )
                                        when (item) {
                                            is TimelineItem.Media -> {
                                                TimelineCard(
                                                    modifier = placement,
                                                    mediaItem = item.mediaItem,
                                                    relativeDescription = item.relativeDescription,
                                                    longPressedMediaId = uiState.longPressedMediaId,
                                                    longPressX = uiState.longPressX,
                                                    longPressY = uiState.longPressY,
                                                    onLongPress = viewModel::onLongPressMedia,
                                                    onDismissMenu = viewModel::dismissMenu,
                                                    onRequestEdit = viewModel::requestEdit,
                                                    onRequestDelete = viewModel::requestDelete,
                                                    onRequestMultiSelect = { id -> viewModel.enterSelectionMode(id) },
                                                    onClick = {
                                                        if (uiState.selectionMode) {
                                                            viewModel.toggleSelect(item.mediaItem.id)
                                                        } else {
                                                            onOpenPreview(item.mediaItem.id)
                                                        }
                                                    },
                                                    density = uiState.density,
                                                    enableLongPress = !uiState.isPinching,
                                                    selectionMode = uiState.selectionMode,
                                                    isSelected = uiState.selectedIds.contains(item.mediaItem.id)
                                                )
                                            }
                                            is TimelineItem.DayGroup -> {
                                                DayGroupCard(
                                                    modifier = placement,
                                                    group = item,
                                                    longPressedMediaId = uiState.longPressedMediaId,
                                                    longPressX = uiState.longPressX,
                                                    longPressY = uiState.longPressY,
                                                    onLongPress = viewModel::onLongPressMedia,
                                                    onDismissMenu = viewModel::dismissMenu,
                                                    onRequestEdit = viewModel::requestEdit,
                                                    onRequestDelete = viewModel::requestDelete,
                                                    onRequestMultiSelect = { id -> viewModel.enterSelectionMode(id) },
                                                    onClickMedia = { id ->
                                                        if (uiState.selectionMode) {
                                                            viewModel.toggleSelect(id)
                                                        } else {
                                                            onOpenPreview(id)
                                                        }
                                                    },
                                                    onClickMore = {
                                                        if (!uiState.selectionMode) {
                                                            dayDialogKey = item.dayKey
                                                        }
                                                    },
                                                    density = uiState.density,
                                                    enableLongPress = !uiState.isPinching,
                                                    selectionMode = uiState.selectionMode,
                                                    selectedIds = uiState.selectedIds
                                                )
                                            }
                                            is TimelineItem.BirthMarker -> {
                                                Column(placement) {
                                                    Column(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(vertical = uiState.density.verticalPaddingDp.dp)
                                                    ) {
                                                        TimelineRailLabel(
                                                            relativeDescription = "出生日",
                                                            dotSize = 14.dp,
                                                            compact = uiState.density == com.shiguang.baby.domain.model.TimelineDensity.COMPACT,
                                                            modifier = Modifier.fillMaxWidth()
                                                        )
                                                        Spacer(modifier = Modifier.height(6.dp))
                                                        Box(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(start = TimelineDotSlotWidth + 4.dp)
                                                        ) {
                                                            BirthMarker(item.birthDate, item.babyName)
                                                        }
                                                    }
                                                    if (!uiState.hasMedia) {
                                                        Spacer(modifier = Modifier.height(20.dp))
                                                        Column(
                                                            modifier = Modifier
                                                                .fillMaxWidth()
                                                                .padding(horizontal = 24.dp),
                                                            horizontalAlignment = Alignment.CenterHorizontally
                                                        ) {
                                                            Image(
                                                                painter = painterResource(R.drawable.ic_illust_empty_home),
                                                                contentDescription = null,
                                                                contentScale = ContentScale.Fit,
                                                                modifier = Modifier.size(180.dp)
                                                            )
                                                            Spacer(modifier = Modifier.height(12.dp))
                                                            Text(
                                                                text = "还没有记录哦",
                                                                style = MaterialTheme.typography.titleSmall,
                                                                color = MaterialTheme.colorScheme.onSurface
                                                            )
                                                            Spacer(modifier = Modifier.height(6.dp))
                                                            Text(
                                                                text = "点右上角添加，留下宝宝的第一个瞬间",
                                                                style = MaterialTheme.typography.bodyMedium,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                textAlign = TextAlign.Center
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            UploadActionSheet(
                show = uiState.showUploadSheet && !uiState.selectionMode,
                onDismiss = { viewModel.hideUploadSheet() },
                onMediaCaptured = { viewModel.addCapturedMedia(it) },
                onBatchUrisPicked = { uris -> viewModel.importBatch(uris) },
                onPrepareMedia = viewModel::prepareCapture,
                onError = { viewModel.showMessage(it) }
            )
            uiState.editingMediaItem?.let { editingItem ->
                EditMediaSheet(
                    mediaItem = editingItem,
                    onDismiss = { viewModel.dismissEdit() },
                    onSave = { updated -> viewModel.saveEditedMedia(updated) },
                    onError = { viewModel.showMessage(it) }
                )
            }
        }
    }

    MonthIndexSheet(
        show = uiState.showMonthIndex && !uiState.selectionMode,
        entries = uiState.monthIndex,
        onDismiss = { viewModel.hideMonthIndex() },
        onJump = { viewModel.jumpToMonth(it) }
    )

    // 当日媒体弹窗：展示当天全部媒体
    dayDialogKey?.let { dayKey ->
        val dayMediaItems = remember(uiState.timelineItems, dayKey) {
            viewModel.mediaForDay(dayKey)
        }
        val relative = remember(dayMediaItems, uiState.babyInfo) {
            val first = dayMediaItems.firstOrNull()
            val birth = uiState.babyInfo?.birthDate
            if (first != null && birth != null) {
                com.shiguang.baby.domain.usecase.CalculateRelativeTimeUseCase
                    .generateRelativeDescription(first.takenAt, birth)
            } else {
                dayKey
            }
        }
        DayMediaDialog(
            dayKey = dayKey,
            mediaItems = dayMediaItems,
            relativeDescription = relative,
            uiState = uiState,
            onDismiss = { dayDialogKey = null },
            onOpenPreview = onOpenPreview,
            onLongPress = viewModel::onLongPressMedia,
            onDismissMenu = viewModel::dismissMenu,
            onRequestEdit = viewModel::requestEdit,
            onRequestDelete = viewModel::requestDelete,
            onEditSave = { viewModel.saveEditedMedia(it) },
            onEditDismiss = { viewModel.dismissEdit() },
            onEditError = { viewModel.showMessage(it) }
        )
    }
}
