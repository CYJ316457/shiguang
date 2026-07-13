package com.shiguang.baby.ui.home

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.TimelineDensity
import com.shiguang.baby.domain.usecase.CalculateRelativeTimeUseCase
import com.shiguang.baby.ui.theme.OnSurfaceVariant
import com.shiguang.baby.ui.theme.Primary
import com.shiguang.baby.ui.theme.PrimaryContainer

/** 时间轴左栏总宽：左侧圆点槽 + 右侧年龄文案 */
val TimelineRailWidth = 104.dp

/** 圆点槽宽度；竖线穿过其中心 */
val TimelineDotSlotWidth = 20.dp

/**
 * 首页时间轴上的媒体卡片。
 * 顶部：圆点 + 年龄文案；下方内容与年龄文案左对齐。
 */
@Composable
fun TimelineCard(
    mediaItem: MediaItem,
    relativeDescription: String,
    longPressedMediaId: Long?,
    longPressX: Float?,
    longPressY: Float?,
    onLongPress: (id: Long, x: Float, y: Float) -> Unit,
    onDismissMenu: () -> Unit,
    onRequestEdit: (id: Long) -> Unit,
    onRequestDelete: (id: Long) -> Unit,
    onRequestMultiSelect: (id: Long) -> Unit = {},
    onClick: () -> Unit = {},
    density: TimelineDensity = TimelineDensity.STANDARD,
    enableLongPress: Boolean = true,
    selectionMode: Boolean = false,
    isSelected: Boolean = false,
    modifier: Modifier = Modifier
) {
    val appear = remember { Animatable(0f) }
    LaunchedEffect(mediaItem.id) {
        appear.snapTo(0f)
        appear.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 360, easing = FastOutSlowInEasing)
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = appear.value
                translationY = (1f - appear.value) * 18f
            }
            .padding(vertical = density.verticalPaddingDp.dp)
    ) {
        TimelineRailLabel(
            relativeDescription = relativeDescription,
            dotSize = 10.dp,
            compact = density == TimelineDensity.COMPACT,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(6.dp))

        Box(
            modifier = Modifier
                .fillMaxWidth()
                // 给单条媒体卡片的 3dp 投影留出完整的底部绘制空间。
                .padding(start = TimelineDotSlotWidth + 4.dp, bottom = 6.dp)
        ) {
            val localDensity = LocalDensity.current
            var parentHeightPx by remember { mutableStateOf(0f) }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { coords ->
                        parentHeightPx = coords.size.height.toFloat()
                    }
                    .pointerInput(mediaItem.id, enableLongPress, selectionMode) {
                        detectTapGestures(
                            onLongPress = if (enableLongPress) {
                                { offset ->
                                    onLongPress(mediaItem.id, offset.x, offset.y)
                                }
                            } else null,
                            onTap = { onClick() }
                        )
                    }
                    .then(
                        if (selectionMode && isSelected) {
                            Modifier.border(
                                width = 2.dp,
                                color = Primary,
                                shape = RoundedCornerShape(16.dp)
                            )
                        } else {
                            Modifier
                        }
                    )
            ) {
                MediaCard(
                    mediaItem = mediaItem,
                    density = density,
                    showRelativeDescription = false
                )

                if (selectionMode) {
                    SelectionCheckBadge(
                        selected = isSelected,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(10.dp)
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
                        expanded = longPressedMediaId == mediaItem.id,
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
                            onClick = { onRequestEdit(mediaItem.id) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            colors = MenuDefaults.itemColors(),
                            modifier = Modifier.size(width = 112.dp, height = 40.dp)
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    text = "多选",
                                    style = MaterialTheme.typography.bodyMedium.copy(fontSize = 13.sp)
                                )
                            },
                            onClick = { onRequestMultiSelect(mediaItem.id) },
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
                            onClick = { onRequestDelete(mediaItem.id) },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                            colors = MenuDefaults.itemColors(),
                            modifier = Modifier.size(width = 112.dp, height = 40.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * 时间轴左栏：圆点在轴上，相对年龄短标签在圆点右侧。
 * 竖线对齐 [TimelineDotSlotWidth] 中心。
 */
@Composable
fun TimelineRailLabel(
    relativeDescription: String,
    dotSize: Dp = 10.dp,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    val lines = remember(relativeDescription) {
        CalculateRelativeTimeUseCase.timelineAgeLines(relativeDescription)
    }
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(relativeDescription) {
        pulse.snapTo(0.72f)
        pulse.animateTo(
            1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .width(TimelineDotSlotWidth)
                .padding(top = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(dotSize + 8.dp)
                    .scale(pulse.value),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(dotSize + 8.dp)
                        .clip(CircleShape)
                        .background(Primary.copy(alpha = 0.16f))
                )
                // 轻微贴纸质感：主色实心 + 奶油描边 + 柔和外晕
                Box(
                    modifier = Modifier
                        .size(dotSize)
                        .clip(CircleShape)
                        .background(Primary)
                        .border(1.5.dp, PrimaryContainer, CircleShape)
                )
            }
        }
        val label = lines.joinToString("")
        Text(
            text = label,
            style = if (compact) {
                MaterialTheme.typography.labelSmall
            } else {
                MaterialTheme.typography.labelMedium
            },
            color = Primary,
            textAlign = TextAlign.Start,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp, end = 2.dp, top = 2.dp)
        )
    }
}

@Composable
fun SelectionCheckBadge(
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(
                if (selected) Primary else MaterialTheme.colorScheme.surface.copy(alpha = 0.9f)
            )
            .border(
                width = 1.5.dp,
                color = if (selected) Primary else OnSurfaceVariant.copy(alpha = 0.55f),
                shape = CircleShape
            ),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Text(
                text = "✓",
                color = Color.White,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
fun TimelineDot(
    size: Dp = 10.dp,
    modifier: Modifier = Modifier
) {
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(Unit) {
        pulse.snapTo(0.6f)
        pulse.animateTo(
            1f,
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    }
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopStart
    ) {
        Box(
            modifier = Modifier
                .width(TimelineDotSlotWidth)
                .padding(top = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .size(size + 8.dp)
                    .scale(pulse.value),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(size + 8.dp)
                        .clip(CircleShape)
                        .background(Primary.copy(alpha = 0.16f))
                )
                Box(
                    modifier = Modifier
                        .size(size)
                        .clip(CircleShape)
                        .background(Primary)
                        .border(1.5.dp, PrimaryContainer, CircleShape)
                )
            }
        }
    }
}
