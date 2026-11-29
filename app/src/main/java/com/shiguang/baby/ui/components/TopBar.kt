package com.shiguang.baby.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.shiguang.baby.R
import com.shiguang.baby.domain.sync.HomeSyncIndicator
import com.shiguang.baby.ui.theme.Primary
import com.shiguang.baby.ui.theme.ShiGuangMotion

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiGuangTopBar(
    onSettingsClick: () -> Unit,
    onAddClick: () -> Unit,
    surfaceAlpha: Float = 0f,
    densityLabel: String? = null,
    onDensityClick: (() -> Unit)? = null,
    onShareClick: (() -> Unit)? = null,
    onFilterClick: (() -> Unit)? = null,
    onMonthIndexClick: (() -> Unit)? = null,
    syncIndicator: HomeSyncIndicator? = null,
    onSyncClick: (() -> Unit)? = null,
    selectionMode: Boolean = false,
    selectedCount: Int = 0,
    onExitSelection: (() -> Unit)? = null,
    onSelectAll: (() -> Unit)? = null,
    onDeleteSelected: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val bg = MaterialTheme.colorScheme.surface.copy(alpha = surfaceAlpha.coerceIn(0f, 1f))
    val outline = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f * surfaceAlpha.coerceIn(0f, 1f))
    var overflowExpanded by remember { mutableStateOf(false) }
    val titleOffset = with(LocalDensity.current) { 6.dp.roundToPx() }
    LaunchedEffect(selectionMode) {
        overflowExpanded = false
    }

    Box(modifier = modifier) {
        TopAppBar(
            title = {
                AnimatedContent(
                    targetState = selectionMode,
                    transitionSpec = {
                        (fadeIn(tween(ShiGuangMotion.SelectionMillis)) +
                            slideInVertically(tween(ShiGuangMotion.SelectionMillis)) { titleOffset })
                            .togetherWith(
                                fadeOut(tween(ShiGuangMotion.SelectionMillis)) +
                                    slideOutVertically(tween(ShiGuangMotion.SelectionMillis)) { -titleOffset }
                            )
                    },
                    label = "topbar-title"
                ) { selecting ->
                    if (selecting) {
                        SelectionCount(
                            count = selectedCount,
                            style = MaterialTheme.typography.titleLarge,
                            color = Primary
                        )
                    } else {
                        Image(
                            painter = painterResource(R.drawable.ic_app_logo),
                            contentDescription = "拾光",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .width(72.dp)
                                .height(32.dp)
                        )
                    }
                }
            },
            navigationIcon = {
                AnimatedContent(
                    targetState = selectionMode,
                    transitionSpec = {
                        fadeIn(tween(ShiGuangMotion.SelectionMillis)) togetherWith
                            fadeOut(tween(ShiGuangMotion.SelectionMillis))
                    },
                    label = "topbar-navigation"
                ) { selecting ->
                    if (selecting) {
                        PressFeedbackIconButton(
                            iconRes = ActionIcons.close,
                            contentDescription = "退出多选",
                            enabled = selectionMode,
                            onClick = { if (selectionMode) onExitSelection?.invoke() }
                        )
                    } else {
                        PressFeedbackIconButton(
                            iconRes = ActionIcons.settings,
                            contentDescription = "设置",
                            enabled = !selectionMode,
                            onClick = { if (!selectionMode) onSettingsClick() }
                        )
                    }
                }
            },
            actions = {
                // 同步反馈独立于多选切换，避免创建两套循环动画。
                syncIndicator?.let { indicator ->
                    onSyncClick?.let { callback ->
                        SyncStatusAction(status = indicator, onClick = callback)
                    }
                }
                AnimatedContent(
                    targetState = selectionMode,
                    transitionSpec = {
                        fadeIn(tween(ShiGuangMotion.SelectionMillis)) togetherWith
                            fadeOut(tween(ShiGuangMotion.SelectionMillis))
                    },
                    label = "topbar-actions"
                ) { selecting ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (selecting) {
                            if (onSelectAll != null) {
                                PressFeedbackIconButton(
                                    iconRes = ActionIcons.selectAll,
                                    contentDescription = "全选",
                                    enabled = selectionMode,
                                    onClick = { if (selectionMode) onSelectAll() }
                                )
                            }
                            if (onDeleteSelected != null) {
                                TextButton(
                                    onClick = { if (selectionMode) onDeleteSelected() },
                                    enabled = selectionMode && selectedCount > 0
                                ) {
                                    ActionIcon(
                                        iconRes = ActionIcons.delete,
                                        contentDescription = null,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Text(
                                        text = if (selectedCount > 0) "删除($selectedCount)" else "删除",
                                        color = if (selectedCount > 0) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        } else {
                            PressFeedbackIconButton(
                                iconRes = ActionIcons.more,
                                contentDescription = "更多操作",
                                enabled = !selectionMode,
                                onClick = { if (!selectionMode) overflowExpanded = true }
                            )
                            DropdownMenu(
                                expanded = overflowExpanded && !selectionMode,
                                onDismissRequest = { overflowExpanded = false }
                            ) {
                                if (onFilterClick != null) {
                                    DropdownMenuItem(
                                        text = { Text("筛选") },
                                        leadingIcon = {
                                            ActionIcon(
                                                iconRes = ActionIcons.filter,
                                                contentDescription = null,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onFilterClick()
                                        }
                                    )
                                }
                                if (onMonthIndexClick != null) {
                                    DropdownMenuItem(
                                        text = { Text("跳转到月份") },
                                        leadingIcon = {
                                            ActionIcon(
                                                iconRes = ActionIcons.calendar,
                                                contentDescription = null,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onMonthIndexClick()
                                        }
                                    )
                                }
                                if (onDensityClick != null) {
                                    DropdownMenuItem(
                                        text = { Text("显示密度：${densityLabel ?: "标准"}") },
                                        leadingIcon = {
                                            ActionIcon(
                                                iconRes = ActionIcons.density,
                                                contentDescription = null,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onDensityClick()
                                        }
                                    )
                                }
                                if (onShareClick != null) {
                                    DropdownMenuItem(
                                        text = { Text("生成成长长图") },
                                        leadingIcon = {
                                            ActionIcon(
                                                iconRes = ActionIcons.share,
                                                contentDescription = null,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        },
                                        onClick = {
                                            overflowExpanded = false
                                            onShareClick()
                                        }
                                    )
                                }
                            }
                            PressFeedbackIconButton(
                                iconRes = ActionIcons.add,
                                contentDescription = "添加",
                                enabled = !selectionMode,
                                iconSize = 30.dp,
                                onClick = { if (!selectionMode) onAddClick() }
                            )
                        }
                    }
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color.Transparent
            ),
            modifier = Modifier.drawBehind {
                drawRect(bg)
                if (surfaceAlpha > 0.05f) {
                    drawLine(
                        color = outline,
                        start = Offset(0f, size.height),
                        end = Offset(size.width, size.height),
                        strokeWidth = 1f
                    )
                }
            }
        )
    }
}
