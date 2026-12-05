package com.shiguang.baby.ui.home

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimeSource
import com.shiguang.baby.domain.model.TimelineDensity
import com.shiguang.baby.ui.components.ActionIcon
import com.shiguang.baby.ui.components.ActionIcons
import com.shiguang.baby.ui.components.MediaIcon
import com.shiguang.baby.ui.components.MediaTypeIcon
import com.shiguang.baby.ui.components.mediaIconRes
import com.shiguang.baby.ui.components.snow.snowSurface
import com.shiguang.baby.ui.theme.AudioColor
import com.shiguang.baby.ui.theme.PhotoColor
import com.shiguang.baby.ui.theme.VideoColor

@Composable
fun MediaCard(
    mediaItem: MediaItem,
    relativeDescription: String = "",
    density: TimelineDensity = TimelineDensity.STANDARD,
    showRelativeDescription: Boolean = true,
    modifier: Modifier = Modifier
) {
    val typeColor = when (mediaItem.mediaType) {
        MediaType.PHOTO -> PhotoColor
        MediaType.VIDEO -> VideoColor
        MediaType.AUDIO -> AudioColor
    }
    val typeIconRes = mediaIconRes(mediaItem.mediaType)
    val typeDescription = when (mediaItem.mediaType) {
        MediaType.PHOTO -> "照片"
        MediaType.VIDEO -> "视频"
        MediaType.AUDIO -> "音频"
    }
    val photoH = density.photoHeightDp.dp
    val audioH = density.audioHeightDp.dp
    val dateText = formatDate(mediaItem.takenAt)
    val durationText = mediaItem.durationMs
        ?.takeIf { it > 0 }
        ?.let { formatDuration(it) }

    Card(
        modifier = modifier
            .fillMaxWidth()
            .snowSurface("media_${mediaItem.uuid}", cornerRadius = 16.dp),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f)
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column {
            if (density.showThumbnail) {
                if (mediaItem.mediaType == MediaType.PHOTO || mediaItem.mediaType == MediaType.VIDEO) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(photoH)
                            .clip(RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp))
                    ) {
                        AsyncImage(
                            model = rememberMediaThumbnailModel(
                                mediaItem = mediaItem,
                                displayHeight = photoH
                            ),
                            contentDescription = null,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(photoH),
                            contentScale = ContentScale.Crop
                        )
                        // 底部渐变，托住日期 / 时长
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(48.dp)
                                .background(
                                    Brush.verticalGradient(
                                        listOf(
                                            Color.Transparent,
                                            Color.Black.copy(alpha = 0.38f)
                                        )
                                    )
                                )
                        )
                        // 右上：类型图标
                        TypeIconBadge(
                            iconRes = typeIconRes,
                            contentDescription = typeDescription,
                            color = typeColor,
                            compact = density == TimelineDensity.COMPACT,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                        )
                        // 左上：动态照片角标
                        if (mediaItem.mediaType == MediaType.PHOTO &&
                            mediaItem.motionVideoOffset != null
                        ) {
                            LivePhotoBadge(
                                compact = density == TimelineDensity.COMPACT,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(8.dp)
                            )
                        }
                        // 左下：拍摄日期
                        DateChip(
                            text = dateText,
                            onDark = true,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp)
                        )
                        // 右下：视频时长
                        if (mediaItem.mediaType == MediaType.VIDEO && durationText != null) {
                            DurationChip(
                                text = durationText,
                                onDark = true,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                            )
                        }
                        // 视频中心播放钮（手绘贴纸）
                        if (mediaItem.mediaType == MediaType.VIDEO) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.Center)
                                    .size(if (density == TimelineDensity.COMPACT) 34.dp else 50.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                ActionIcon(
                                    iconRes = ActionIcons.play,
                                    contentDescription = "播放视频",
                                    modifier = Modifier.size(
                                        if (density == TimelineDensity.COMPACT) 34.dp else 48.dp
                                    )
                                )
                            }
                        }
                    }
                } else {
                    // 音频：同样把日期/类型叠在预览区
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(audioH)
                            .background(
                                Brush.horizontalGradient(
                                    listOf(
                                        AudioColor.copy(alpha = 0.16f),
                                        MaterialTheme.colorScheme.surfaceVariant
                                    )
                                )
                            )
                    ) {
                        MediaTypeIcon(
                            mediaType = MediaType.AUDIO,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .size(if (density == TimelineDensity.COMPACT) 40.dp else 64.dp),
                            contentDescription = "音频"
                        )
                        TypeIconBadge(
                            iconRes = typeIconRes,
                            contentDescription = typeDescription,
                            color = typeColor,
                            compact = density == TimelineDensity.COMPACT,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(8.dp)
                        )
                        DateChip(
                            text = dateText,
                            onDark = false,
                            modifier = Modifier
                                .align(Alignment.BottomStart)
                                .padding(10.dp)
                        )
                        if (durationText != null) {
                            DurationChip(
                                text = durationText,
                                onDark = false,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(10.dp)
                            )
                        }
                    }
                }
            }

            val hasFooter = showRelativeDescription ||
                !density.showThumbnail ||
                mediaItem.timeSource == TimeSource.FILE ||
                mediaItem.note.isNotBlank()

            if (hasFooter) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            horizontal = 14.dp,
                            vertical = if (density == TimelineDensity.COMPACT) 8.dp else 11.dp
                        )
                ) {
                    if (showRelativeDescription && relativeDescription.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = relativeDescription,
                                style = if (density == TimelineDensity.COMPACT)
                                    MaterialTheme.typography.titleSmall
                                else MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (!density.showThumbnail) {
                                Spacer(modifier = Modifier.size(6.dp))
                                TypeIconBadge(
                                    iconRes = typeIconRes,
                                    contentDescription = typeDescription,
                                    color = typeColor,
                                    compact = true
                                )
                            }
                        }
                    } else if (!density.showThumbnail) {
                        TypeIconBadge(
                            iconRes = typeIconRes,
                            contentDescription = typeDescription,
                            color = typeColor,
                            compact = true
                        )
                    }

                    if (!density.showThumbnail) {
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = dateText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (mediaItem.timeSource == TimeSource.FILE) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "时间取自文件属性",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (mediaItem.note.isNotBlank()) {
                        if (showRelativeDescription || !density.showThumbnail || mediaItem.timeSource == TimeSource.FILE) {
                            Spacer(modifier = Modifier.height(6.dp))
                        }
                        Text(
                            text = mediaItem.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = density.noteMaxLines,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * 预览图左下角日期胶囊。
 * onDark=true 用于照片/视频底部暗渐变；false 用于浅色音频区。
 */
@Composable
private fun DateChip(
    text: String,
    onDark: Boolean,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        color = if (onDark) Color.White else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(
                if (onDark) Color.Black.copy(alpha = 0.42f)
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.88f)
            )
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun DurationChip(
    text: String,
    onDark: Boolean,
    modifier: Modifier = Modifier
) {
    Text(
        text = text,
        color = if (onDark) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
        style = MaterialTheme.typography.labelSmall,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(
                if (onDark) Color.Black.copy(alpha = 0.42f)
                else MaterialTheme.colorScheme.surface.copy(alpha = 0.82f)
            )
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

@Composable
private fun LivePhotoBadge(
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    Text(
        text = "实况",
        color = Color.White,
        style = if (compact) MaterialTheme.typography.labelSmall
                else MaterialTheme.typography.labelMedium,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(PhotoColor.copy(alpha = 0.92f))
            .padding(horizontal = 8.dp, vertical = 3.dp)
    )
}

@Composable
private fun TypeIconBadge(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    color: Color,
    compact: Boolean,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .size(if (compact) 24.dp else 28.dp)
            .clip(CircleShape)
            .background(color.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center
    ) {
        MediaIcon(
            iconRes = iconRes,
            modifier = Modifier.size(if (compact) 15.dp else 18.dp),
            contentDescription = contentDescription
        )
    }
}

private fun formatDate(timestamp: Long): String {
    val cal = java.util.Calendar.getInstance().apply { timeInMillis = timestamp }
    return String.format(
        "%04d-%02d-%02d",
        cal.get(java.util.Calendar.YEAR),
        cal.get(java.util.Calendar.MONTH) + 1,
        cal.get(java.util.Calendar.DAY_OF_MONTH)
    )
}

private fun formatDuration(durationMs: Long): String {
    val totalSec = durationMs / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return if (min > 0) String.format("%d:%02d", min, sec) else String.format("0:%02d", sec)
}
