package com.shiguang.baby.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import com.shiguang.baby.ui.theme.ShiGuangMotion

@Composable
fun MotionProgressIndicator(
    current: Int,
    total: Int,
    modifier: Modifier = Modifier,
    stageKey: Any? = Unit,
    color: Color = MaterialTheme.colorScheme.primary,
    trackColor: Color = MaterialTheme.colorScheme.secondaryContainer
) {
    val target = progressFraction(current, total)
    if (target == null) {
        LinearProgressIndicator(modifier = modifier, color = color, trackColor = trackColor)
        return
    }
    key(stageKey, total) {
        val displayed = remember { Animatable(target) }
        var previousTarget by remember { mutableFloatStateOf(target) }
        LaunchedEffect(target) {
            val animate = shouldAnimateProgress(previousTarget, target)
            previousTarget = target
            if (animate) displayed.animateTo(target, tween(ShiGuangMotion.ProgressMillis))
            else displayed.snapTo(target)
        }
        LinearProgressIndicator(
            progress = { displayed.value },
            modifier = modifier,
            color = color,
            trackColor = trackColor
        )
    }
}

/** 阶段改变时移除旧内容，只有新阶段淡入；旧按钮不会停留在退出层中。 */
@Composable
fun MotionStage(
    stageKey: Any?,
    modifier: Modifier = Modifier,
    durationMillis: Int = ShiGuangMotion.StageMillis,
    content: @Composable ColumnScope.() -> Unit
) {
    key(stageKey) {
        val alpha = remember { Animatable(0f) }
        LaunchedEffect(Unit) { alpha.animateTo(1f, tween(durationMillis)) }
        Column(modifier.graphicsLayer { this.alpha = alpha.value }, content = content)
    }
}

@Composable
fun CompletionFeedback(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium
) {
    val reveal = remember { Animatable(0f) }
    LaunchedEffect(Unit) { reveal.animateTo(1f, tween(ShiGuangMotion.StageMillis)) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Default.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp).graphicsLayer {
                alpha = reveal.value
                scaleX = 0.85f + 0.15f * reveal.value
                scaleY = scaleX
            }
        )
        Spacer(Modifier.size(8.dp))
        Text(text, style = style, color = MaterialTheme.colorScheme.primary)
    }
}
