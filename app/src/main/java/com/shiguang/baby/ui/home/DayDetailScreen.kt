package com.shiguang.baby.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.usecase.CalculateRelativeTimeUseCase
import com.shiguang.baby.ui.components.MediaTypeIcon
import com.shiguang.baby.ui.theme.Primary
import kotlinx.coroutines.flow.receiveAsFlow
import com.shiguang.baby.ui.components.ActionIcon
import com.shiguang.baby.ui.components.ActionIcons

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DayDetailScreen(
    dayKey: String,
    onBack: () -> Unit,
    onOpenPreview: (Long) -> Unit,
    viewModel: HomeViewModel = viewModel(factory = HomeViewModel.Factory())
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val mediaItems: List<MediaItem> = remember(uiState.timelineItems, dayKey) {
        viewModel.mediaForDay(dayKey)
    }
    val relative = remember(mediaItems, uiState.babyInfo) {
        val first = mediaItems.firstOrNull()
        val birth = uiState.babyInfo?.birthDate
        if (first != null && birth != null) {
            CalculateRelativeTimeUseCase.generateRelativeDescription(first.takenAt, birth)
        } else {
            dayKey
        }
    }

    LaunchedEffect(Unit) {
        viewModel.messageEvent.receiveAsFlow().collect { message ->
            snackbarHostState.showSnackbar(message)
        }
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

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(relative, style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = "$dayKey · ${mediaItems.size} 条 · 长按可编辑/删除",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回"
                        )
                    }
                }
            )
        },
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState)
        }
    ) { paddingValues ->
        DayDetailBody(
            paddingValues = paddingValues,
            mediaItems = mediaItems,
            uiState = uiState,
            viewModel = viewModel,
            onOpenPreview = onOpenPreview
        )
    }
}

@Composable
private fun DayDetailBody(
    paddingValues: PaddingValues,
    mediaItems: List<MediaItem>,
    uiState: HomeUiState,
    viewModel: HomeViewModel,
    onOpenPreview: (Long) -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues)
    ) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(
                items = mediaItems,
                key = { item -> item.id },
                contentType = { "day_detail_media" }
            ) { item ->
                DayDetailThumb(
                    item = item,
                    longPressedMediaId = uiState.longPressedMediaId,
                    longPressX = uiState.longPressX,
                    longPressY = uiState.longPressY,
                    onLongPress = viewModel::onLongPressMedia,
                    onDismissMenu = viewModel::dismissMenu,
                    onRequestEdit = viewModel::requestEdit,
                    onRequestDelete = viewModel::requestDelete,
                    onClick = { onOpenPreview(item.id) }
                )
            }
        }

        val editing = uiState.editingMediaItem
        if (editing != null) {
            EditMediaSheet(
                mediaItem = editing,
                onDismiss = { viewModel.dismissEdit() },
                onSave = { updated -> viewModel.saveEditedMedia(updated) },
                onError = { viewModel.showMessage(it) }
            )
        }
    }
}

@Composable
private fun DayDetailThumb(
    item: MediaItem,
    longPressedMediaId: Long?,
    longPressX: Float?,
    longPressY: Float?,
    onLongPress: (id: Long, x: Float, y: Float) -> Unit,
    onDismissMenu: () -> Unit,
    onRequestEdit: (id: Long) -> Unit,
    onRequestDelete: (id: Long) -> Unit,
    onClick: () -> Unit
) {
    val localDensity = LocalDensity.current
    var parentHeightPx by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onGloballyPositioned { coords ->
                parentHeightPx = coords.size.height.toFloat()
            }
            .pointerInput(item.id) {
                detectTapGestures(
                    onLongPress = { offset ->
                        onLongPress(item.id, offset.x, offset.y)
                    },
                    onTap = { onClick() }
                )
            }
    ) {
        DayDetailThumbContent(item = item)

        val menuOffset = with(localDensity) {
            DpOffset(
                x = (longPressX ?: 0f).toDp(),
                y = ((longPressY ?: 0f) - parentHeightPx).toDp()
            )
        }
        DropdownMenu(
            expanded = longPressedMediaId == item.id,
            onDismissRequest = onDismissMenu,
            offset = menuOffset,
            modifier = Modifier.widthIn(min = 96.dp, max = 112.dp)
        ) {
            DropdownMenuItem(
                text = {
                    Text(
                        text = "编辑",
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)
                    )
                },
                onClick = { onRequestEdit(item.id) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                colors = MenuDefaults.itemColors(),
                modifier = Modifier.size(width = 112.dp, height = 40.dp)
            )
            DropdownMenuItem(
                text = {
                    Text(
                        text = "删除",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)
                    )
                },
                onClick = { onRequestDelete(item.id) },
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                colors = MenuDefaults.itemColors(),
                modifier = Modifier.size(width = 112.dp, height = 40.dp)
            )
        }
    }
}

@Composable
private fun BoxScope.DayDetailThumbContent(item: MediaItem) {
    when (item.mediaType) {
        MediaType.PHOTO, MediaType.VIDEO -> {
            AsyncImage(
                model = rememberMediaThumbnailModel(item),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
            if (item.mediaType == MediaType.VIDEO) {
                Box(
                    modifier = Modifier.align(Alignment.Center),
                    contentAlignment = Alignment.Center
                ) {
                    ActionIcon(
                        iconRes = ActionIcons.play,
                        contentDescription = "播放视频",
                        modifier = Modifier.size(36.dp)
                    )
                }
            }
        }
        MediaType.AUDIO -> {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                MediaTypeIcon(
                    mediaType = MediaType.AUDIO,
                    modifier = Modifier.size(44.dp),
                    contentDescription = "音频"
                )
            }
        }
    }
}
