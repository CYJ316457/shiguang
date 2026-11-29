package com.shiguang.baby.ui.components

/** 总数未知时不提供百分比，交由 UI 显示不定进度。 */
internal fun progressFraction(current: Int, total: Int): Float? =
    if (total <= 0) null else (current.toFloat() / total).coerceIn(0f, 1f)

/** 回退代表任务重置，完成代表真实终点，两者都应立即显示。 */
internal fun shouldAnimateProgress(previousTarget: Float, target: Float): Boolean =
    target > previousTarget && target < 1f
