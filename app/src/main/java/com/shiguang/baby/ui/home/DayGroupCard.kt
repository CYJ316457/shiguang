package com.shiguang.baby.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimelineDensity
import com.shiguang.baby.domain.model.TimelineItem
import com.shiguang.baby.ui.components.ActionIcon
import com.shiguang.baby.ui.components.ActionIcons
import com.shiguang.baby.ui.components.MediaTypeIcon
import com.shiguang.baby.ui.theme.Primary
import com.shiguang.baby.ui.theme.ShiGuangMotion
import com.shiguang.baby.ui.components.pressFeedback
import com.shiguang.baby.ui.components.snow.snowSurface

private const val GRID_COLUMNS = 4
private const val GRID_MAX_CELLS = 8

@Composable
fun DayGroupCard(
    group: TimelineItem.DayGroup,
    longPressedMediaId: Long?,
    longPressX: Float?,
    longPressY: Float?,
    onLongPress: (id: Long, x: Float, y: Float) -> Unit,
    onDismissMenu: () -> Unit,
    onRequestEdit: (id: Long) -> Unit,
    onRequestDelete: (id: Long) -> Unit,
    onRequestMultiSelect: (id: Long) -> Unit = {},
    onClickMedia: (id: Long) -> Unit,
    onClickMore: () -> Unit,
    density: TimelineDensity = TimelineDensity.STANDARD,
    enableLongPress: Boolean = true,
    selectionMode: Boolean = false,
    selectedIds: Set<Long> = emptySet(),
    modifier: Modifier = Modifier
) {
    val total = group.mediaItems.size
    val showMore = total > GRID_MAX_CELLS
    // 超过 8 条：前 7 个 + 「更多」；否则全显示
    val visibleCount = if (showMore) GRID_MAX_CELLS - 1 else total
    val visibleItems = group.mediaItems.take(visibleCount)
    val moreCount = total - visibleCount

    // 不做进场动画：LazyColumn 回收复用时动画会反复触发，滚动时明显卡顿
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = density.verticalPaddingDp.dp)
    ) {
        TimelineRailLabel(
            relativeDescription = group.relativeDescription,
            dotSize = 10.dp,
            compact = density == TimelineDensity.COMPACT,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(TimelineSnowClearance))

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = TimelineDotSlotWidth + 4.dp)
                .snowSurface("group_${group.dayKey}", cornerRadius = 16.dp),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)
            ),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.5.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                Text(
                    text = "${group.dayKey} · 共 ${total} 条",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "长按可编辑",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))


                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val cells = buildList {
                        addAll(visibleItems.map { GridCell.Media(it) })
                        if (showMore) add(GridCell.More(moreCount))
                    }
                    cells.chunked(GRID_COLUMNS).forEach { rowCells ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            rowCells.forEach { cell ->
                                Box(modifier = Modifier.weight(1f)) {
                                    when (cell) {
                                        is GridCell.Media -> MediaThumb(
                                            item = cell.item,
                                            longPressedMediaId = longPressedMediaId,
                                            longPressX = longPressX,
                                            longPressY = longPressY,
                                            onLongPress = onLongPress,
                                            onDismissMenu = onDismissMenu,
                                            onRequestEdit = onRequestEdit,
                                            onRequestDelete = onRequestDelete,
                                            onRequestMultiSelect = onRequestMultiSelect,
                                            onClick = { onClickMedia(cell.item.id) },
                                            enableLongPress = enableLongPress,
                                            selectionMode = selectionMode,
                                            isSelected = selectedIds.contains(cell.item.id)
                                        )
                                        is GridCell.More -> MoreThumb(
                                            moreCount = cell.count,
                                            onClick = onClickMore
                                        )
                                    }
                                }
                            }
                            // 补齐空位，保持列对齐
                            repeat(GRID_COLUMNS - rowCells.size) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
    }
}

private sealed class GridCell {
    data class Media(val item: MediaItem) : GridCell()
    data class More(val count: Int) : GridCell()
}

@Composable
private fun MediaThumb(
    item: MediaItem,
    longPressedMediaId: Long?,
    longPressX: Float?,
    longPressY: Float?,
    onLongPress: (id: Long, x: Float, y: Float) -> Unit,
    onDismissMenu: () -> Unit,
    onRequestEdit: (id: Long) -> Unit,
    onRequestDelete: (id: Long) -> Unit,
    onRequestMultiSelect: (id: Long) -> Unit,
    onClick: () -> Unit,
    enableLongPress: Boolean,
    selectionMode: Boolean,
    isSelected: Boolean
) {
    val localDensity = LocalDensity.current
    var parentHeightPx by remember { mutableStateOf(0f) }
    var pressed by remember(item.id) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .onGloballyPositioned { parentHeightPx = it.size.height.toFloat() }
            .pointerInput(item.id, enableLongPress, selectionMode) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        try { tryAwaitRelease() } finally { pressed = false }
                    },
                    onLongPress = if (enableLongPress) {
                        { offset ->
                            pressed = false
                            onLongPress(item.id, offset.x, offset.y)
                        }
                    } else null,
                    onTap = { onClick() }
                )
            }
    ) {
        Box(
            Modifier.fillMaxSize()
                .pressFeedback(pressed && enableLongPress, ShiGuangMotion.MediaPressedScale)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            when (item.mediaType) {
                MediaType.PHOTO, MediaType.VIDEO -> {
                    // 宫格缩略图边长约 1/4 屏宽，限制解码尺寸即可
                    AsyncImage(
                        model = rememberMediaThumbnailModel(
                            mediaItem = item,
                            displayHeight = 96.dp,
                            widthMultiplier = 1f
                        ),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    if (item.mediaType == MediaType.VIDEO) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(22.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            ActionIcon(
                                iconRes = ActionIcons.play,
                                contentDescription = "播放视频",
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                }
                MediaType.AUDIO -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        MediaTypeIcon(
                            mediaType = MediaType.AUDIO,
                            modifier = Modifier.size(32.dp),
                            contentDescription = "音频"
                        )
                    }
                }
            }

            SelectionBadge(
                visible = selectionMode,
                selected = isSelected,
                modifier = Modifier.align(Alignment.TopStart).padding(4.dp)
            )
        }

        if (!selectionMode) {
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
                        Text("编辑", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp))
                    },
                    onClick = { onRequestEdit(item.id) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = MenuDefaults.itemColors(),
                    modifier = Modifier.size(width = 112.dp, height = 40.dp)
                )
                DropdownMenuItem(
                    text = {
                        Text("多选", style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp))
                    },
                    onClick = { onRequestMultiSelect(item.id) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    colors = MenuDefaults.itemColors(),
                    modifier = Modifier.size(width = 112.dp, height = 40.dp)
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            "删除",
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
}

@Composable
private fun MoreThumb(
    moreCount: Int,
    onClick: () -> Unit
) {
    var pressed by remember(moreCount) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .pointerInput(moreCount) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        try { tryAwaitRelease() } finally { pressed = false }
                    },
                    onTap = { onClick() }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.fillMaxSize()
                .pressFeedback(pressed, ShiGuangMotion.MediaPressedScale)
                .clip(RoundedCornerShape(8.dp))
                .background(Primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "更多",
                    style = MaterialTheme.typography.labelMedium,
                    color = Primary
                )
                Text(
                    text = "+$moreCount",
                    style = MaterialTheme.typography.titleSmall,
                    color = Primary
                )
            }
        }
    }
}
