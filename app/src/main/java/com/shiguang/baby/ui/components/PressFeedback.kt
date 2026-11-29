package com.shiguang.baby.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shiguang.baby.ui.theme.ShiGuangMotion

/** 仅缩放绘制内容；调用方保留点击、长按和取消手势的控制权。 */
@Composable
fun Modifier.pressFeedback(pressed: Boolean, pressedScale: Float): Modifier {
    val scale = animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = tween(
            if (pressed) ShiGuangMotion.PressInMillis else ShiGuangMotion.PressOutMillis
        ),
        label = "press-scale"
    )
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

@Composable
fun PressFeedbackIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    iconSize: Dp = 28.dp
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    IconButton(onClick = onClick, enabled = enabled, interactionSource = interactionSource) {
        ActionIcon(
            iconRes = iconRes,
            contentDescription = contentDescription,
            modifier = Modifier.size(iconSize)
                .pressFeedback(pressed && enabled, ShiGuangMotion.IconPressedScale)
        )
    }
}
