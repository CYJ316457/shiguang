package com.shiguang.baby.domain.sync

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class SyncHomePresentationTest {

    @Test
    fun `上传进度映射为旋转指示器`() {
        assertEquals(
            HomeSyncIndicator("上传 2/5", SyncIndicatorMotion.ROTATE),
            SyncProgress.Uploading(current = 2, total = 5).toHomeSyncIndicator()
        )
    }

    @Test
    fun `比对进度映射为呼吸指示器`() {
        assertEquals(
            HomeSyncIndicator("正在比对", SyncIndicatorMotion.BREATHE),
            SyncProgress.Comparing.toHomeSyncIndicator()
        )
    }

    @Test
    fun `空闲完成和失败进度隐藏指示器`() {
        assertNull(SyncProgress.Idle.toHomeSyncIndicator())
        assertNull(
            SyncProgress.Completed(
                uploaded = 1,
                downloaded = 2,
                conflictCount = 0,
                message = "同步完成"
            ).toHomeSyncIndicator()
        )
        assertNull(SyncProgress.Failed("同步失败").toHomeSyncIndicator())
    }

    @Test
    fun `成功和失败事件映射为对应弹窗`() {
        assertEquals(
            HomeSyncDialog.Success("同步完成"),
            SyncResultEvent.Completed("同步完成").toHomeSyncDialog()
        )
        assertEquals(
            HomeSyncDialog.Failure("同步失败"),
            SyncResultEvent.Failed("同步失败").toHomeSyncDialog()
        )
    }

    @Test
    fun `登录下载和保存进度使用固定文案与动效`() {
        assertEquals(
            HomeSyncIndicator("登录中", SyncIndicatorMotion.BREATHE),
            SyncProgress.LoggingIn.toHomeSyncIndicator()
        )
        assertEquals(
            HomeSyncIndicator("下载 3/7", SyncIndicatorMotion.ROTATE),
            SyncProgress.Downloading(current = 3, total = 7).toHomeSyncIndicator()
        )
        assertEquals(
            HomeSyncIndicator("正在保存", SyncIndicatorMotion.BREATHE),
            SyncProgress.WritingMeta.toHomeSyncIndicator()
        )
    }
}
