package com.shiguang.baby.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import com.shiguang.baby.ui.theme.ShiGuangMotion

/** 数字独立过渡，常见的 0～999 项选择不会推动前后文字。 */
@Composable
fun SelectionCount(count: Int, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    val measurer = rememberTextMeasurer()
    val digits = count.toString().length.coerceAtLeast(3)
    val digitStyle = style.copy(fontFeatureSettings = "tnum")
    // 不假定“8”最宽：品牌字体的“0”更宽。固定槽宽避免位数不变时文字晃动。
    val widthPx = ('0'..'9').maxOf { digit ->
        measurer.measure(digit.toString().repeat(digits), style = digitStyle).size.width
    }
    val slotWidth = with(LocalDensity.current) { widthPx.toDp() }
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = "已选 $count 项" },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("已选 ", style = style, color = color, maxLines = 1, softWrap = false)
        AnimatedContent(
            targetState = count,
            transitionSpec = {
                val direction = if (targetState >= initialState) 1 else -1
                (fadeIn(tween(ShiGuangMotion.CountMillis)) +
                    slideInVertically(tween(ShiGuangMotion.CountMillis)) { direction * it / 3 })
                    .togetherWith(
                        fadeOut(tween(ShiGuangMotion.CountMillis)) +
                            slideOutVertically(tween(ShiGuangMotion.CountMillis)) { -direction * it / 3 }
                    )
            },
            contentAlignment = Alignment.Center,
            label = "selection-count"
        ) { value ->
            Text(
                text = value.toString(), style = digitStyle, color = color,
                modifier = Modifier.width(slotWidth),
                textAlign = TextAlign.Center, maxLines = 1, softWrap = false
            )
        }
        Text(" 项", style = style, color = color, maxLines = 1, softWrap = false)
    }
}
