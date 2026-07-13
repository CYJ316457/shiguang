package com.shiguang.baby.ui.components

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.shiguang.baby.R
import com.shiguang.baby.ui.theme.OnSurfaceVariant
import com.shiguang.baby.ui.theme.Primary

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShiGuangTopBar(
    onSettingsClick: () -> Unit,
    onAddClick: () -> Unit,
    babyName: String? = null,
    surfaceAlpha: Float = 0f,
    densityLabel: String? = null,
    onDensityClick: (() -> Unit)? = null,
    onShareClick: (() -> Unit)? = null,
    onFilterClick: (() -> Unit)? = null,
    onMonthIndexClick: (() -> Unit)? = null,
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

    Box(modifier = modifier) {
        TopAppBar(
            title = {
                if (selectionMode) {
                    Text(
                        text = "已选 $selectedCount 项",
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
            },
            navigationIcon = {
                if (selectionMode) {
                    IconButton(onClick = { onExitSelection?.invoke() }) {
                        ActionIcon(
                            iconRes = ActionIcons.close,
                            contentDescription = "退出多选",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                } else {
                    IconButton(onClick = onSettingsClick) {
                        ActionIcon(
                            iconRes = ActionIcons.settings,
                            contentDescription = "设置",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            },
            actions = {
                if (selectionMode) {
                    if (onSelectAll != null) {
                        IconButton(onClick = onSelectAll) {
                            ActionIcon(
                                iconRes = ActionIcons.selectAll,
                                contentDescription = "全选",
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    if (onDeleteSelected != null) {
                        TextButton(
                            onClick = onDeleteSelected,
                            enabled = selectedCount > 0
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
                                    OnSurfaceVariant
                                }
                            )
                        }
                    }
                } else {
                    IconButton(onClick = { overflowExpanded = true }) {
                        ActionIcon(
                            iconRes = ActionIcons.more,
                            contentDescription = "更多操作",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = overflowExpanded,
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
                    IconButton(onClick = onAddClick) {
                        ActionIcon(
                            iconRes = ActionIcons.add,
                            contentDescription = "添加",
                            modifier = Modifier.size(30.dp)
                        )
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

        if (!selectionMode && !babyName.isNullOrBlank()) {
            Text(
                text = babyName,
                style = MaterialTheme.typography.bodySmall,
                color = OnSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 2.dp)
            )
        }
    }
}
