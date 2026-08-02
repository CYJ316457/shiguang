package com.shiguang.baby.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.shiguang.baby.domain.sync.HomeSyncIndicator
import com.shiguang.baby.domain.sync.SyncIndicatorMotion

@Composable
fun SyncStatusAction(
    status: HomeSyncIndicator,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "sync-status")
    val ringRotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(
                durationMillis = if (status.motion == SyncIndicatorMotion.ROTATE) 1600 else 2200,
                easing = LinearEasing
            ),
            repeatMode = RepeatMode.Restart
        ),
        label = "sync-rotation"
    )
    val scale by transition.animateFloat(
        initialValue = 1f,
        targetValue = if (status.motion == SyncIndicatorMotion.BREATHE) 1.045f else 1.015f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (status.motion == SyncIndicatorMotion.BREATHE) 950 else 1200),
            repeatMode = RepeatMode.Reverse
        ),
        label = "sync-breathe"
    )

    TextButton(
        onClick = onClick,
        modifier = modifier
            .heightIn(min = 44.dp)
            .semantics(mergeDescendants = true) {
                contentDescription = "同步状态：${status.label}"
                role = Role.Button
            },
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SyncStatusSticker(
                ringRotation = ringRotation,
                scale = scale,
                modifier = Modifier.size(32.dp)
            )
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp)
            )
        }
    }
}

@Composable
private fun SyncStatusSticker(
    ringRotation: Float,
    scale: Float,
    modifier: Modifier = Modifier
) {
    Canvas(
        modifier = modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    ) {
        val unit = size.minDimension / 32f
        withTransform({ scale(unit, unit, pivot = Offset.Zero) }) {
            // 仅让外圈同步箭头旋转，云朵保持稳定，避免整枚贴纸旋转造成眩晕感。
            rotate(degrees = ringRotation, pivot = Offset(16f, 16f)) {
                val arrowStroke = Stroke(width = 2.25f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                val arrowBounds = Size(21f, 21f)
                drawArc(
                    color = Color(0xFFFF8294),
                    startAngle = 196f,
                    sweepAngle = 122f,
                    useCenter = false,
                    topLeft = Offset(5.5f, 5.5f),
                    size = arrowBounds,
                    style = arrowStroke
                )
                drawPath(
                    path = Path().apply {
                        moveTo(26.9f, 10.5f)
                        lineTo(28.0f, 14.1f)
                        lineTo(24.4f, 13.0f)
                    },
                    color = Color(0xFFFF8294),
                    style = arrowStroke
                )
                drawArc(
                    color = Color(0xFFFFA6B2),
                    startAngle = 16f,
                    sweepAngle = 122f,
                    useCenter = false,
                    topLeft = Offset(5.5f, 5.5f),
                    size = arrowBounds,
                    style = arrowStroke
                )
                drawPath(
                    path = Path().apply {
                        moveTo(5.4f, 21.1f)
                        lineTo(4.2f, 17.5f)
                        lineTo(7.9f, 18.7f)
                    },
                    color = Color(0xFFFFA6B2),
                    style = arrowStroke
                )
            }

            val cloud = Path().apply {
                moveTo(7.5f, 22.3f)
                cubicTo(3.7f, 22.3f, 3.3f, 17.0f, 7.6f, 16.0f)
                cubicTo(7.4f, 11.2f, 13.8f, 9.2f, 16.5f, 12.9f)
                cubicTo(19.9f, 9.1f, 25.7f, 11.5f, 25.1f, 16.4f)
                cubicTo(29.4f, 17.5f, 28.7f, 22.6f, 24.1f, 22.6f)
                lineTo(7.5f, 22.3f)
                close()
            }
            val cloudStroke = Stroke(width = 2.1f, cap = StrokeCap.Round, join = StrokeJoin.Round)
            drawPath(path = cloud, color = Color(0xFFBFE8FA))
            drawPath(path = cloud, color = Color(0xFF78BCD5), style = cloudStroke)

            drawPath(
                path = Path().apply {
                    moveTo(25.1f, 3.3f)
                    lineTo(25.9f, 5.2f)
                    lineTo(27.8f, 6.0f)
                    lineTo(25.9f, 6.8f)
                    lineTo(25.1f, 8.7f)
                    lineTo(24.3f, 6.8f)
                    lineTo(22.4f, 6.0f)
                    lineTo(24.3f, 5.2f)
                    close()
                },
                color = Color(0xFFF9D96A)
            )
        }
    }
}
