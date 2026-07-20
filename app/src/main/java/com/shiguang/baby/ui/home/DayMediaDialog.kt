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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.ui.components.ActionIcon
import com.shiguang.baby.ui.components.ActionIcons
import com.shiguang.baby.ui.components.MediaTypeIcon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close

/**
 * 当日全部媒体弹窗：替代原 [DayDetailScreen] 的跳转页。
 *
 * 在主页 [HomeScreen] 中点击「更多」格后弹出，展示当天所有媒体（3 列网格），
 * 保留缩略图点击进预览、长按编辑/删除、删除确认等交互。
 */
@Composable
fun DayMediaDialog(
    dayKey: String,
    mediaItems: List<MediaItem>,
    relativeDescription: String,
    uiState: HomeUiState,
    onDismiss: () -> Unit,
    onOpenPreview: (Long) -> Unit,
    onLongPress: (id: Long, x: Float, y: Float) -> Unit,
    onDismissMenu: () -> Unit,
    onRequestEdit: (id: Long) -> Unit,
    onRequestDelete: (id: Long) -> Unit,
    onEditSave: (MediaItem) -> Unit,
    onEditDismiss: () -> Unit,
    onEditError: (String) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 48.dp)
                .background(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(20.dp)
                )
                .clip(RoundedCornerShape(20.dp))
        ) {
            // 标题栏：相对时间 + 日期/条数 + 关闭按钮
            DayMediaHeader(
                relativeDescription = relativeDescription,
                subtitle = "$dayKey · ${mediaItems.size} 条 · 长按可编辑/删除",
                onClose = onDismiss
            )

            // 内容区：3 列网格，限定最大高度避免无限测量
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
            ) {
                items(
                    items = mediaItems,
                    key = { item -> item.id }
                ) { item ->
                    DayMediaThumb(
                        item = item,
                        longPressedMediaId = uiState.longPressedMediaId,
                        longPressX = uiState.longPressX,
                        longPressY = uiState.longPressY,
                        onLongPress = onLongPress,
                        onDismissMenu = onDismissMenu,
                        onRequestEdit = onRequestEdit,
                        onRequestDelete = onRequestDelete,
                        onClick = { onOpenPreview(item.id) }
                    )
                }
            }
        }

        // 编辑 sheet（与原 DayDetailScreen 一致，挂在弹窗外层）
        val editing = uiState.editingMediaItem
        if (editing != null) {
            EditMediaSheet(
                mediaItem = editing,
                onDismiss = onEditDismiss,
                onSave = onEditSave,
                onError = onEditError
            )
        }
    }
}

@Composable
private fun DayMediaHeader(
    relativeDescription: String,
    subtitle: String,
    onClose: () -> Unit
) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = relativeDescription,
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = onClose) {
            Icon(
                imageVector = Icons.Filled.Close,
                contentDescription = "关闭"
            )
        }
    }
}

@Composable
private fun DayMediaThumb(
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
        DayMediaThumbContent(item = item)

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
private fun BoxScope.DayMediaThumbContent(item: MediaItem) {
    when (item.mediaType) {
        MediaType.PHOTO, MediaType.VIDEO -> {
            AsyncImage(
                model = rememberMediaThumbnailModel(
                    mediaItem = item,
                    displayHeight = 120.dp,
                    widthMultiplier = 1f
                ),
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
