package com.shiguang.baby.ui.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProgressMotionPolicyTest {
    @Test
    fun `未知总数不能显示为完成`() {
        assertNull(progressFraction(current = 3, total = 0))
        assertNull(progressFraction(current = 0, total = -1))
    }

    @Test
    fun `确定进度限制在有效范围且使用浮点比例`() {
        assertEquals(0.25f, progressFraction(1, 4))
        assertEquals(0f, progressFraction(-1, 4))
        assertEquals(1f, progressFraction(5, 4))
    }

    @Test
    fun `仅同阶段向前变化使用动画`() {
        assertTrue(shouldAnimateProgress(0.2f, 0.7f))
        assertFalse(shouldAnimateProgress(0.7f, 0.2f))
        assertFalse(shouldAnimateProgress(0.2f, 0.2f))
    }

    @Test
    fun `完成时直接到终点不延迟完成反馈`() {
        assertFalse(shouldAnimateProgress(0.2f, 1f))
        assertFalse(shouldAnimateProgress(0.99f, 1f))
    }
}
