package com.shiguang.baby.ui.settings

import kotlin.test.Test
import kotlin.test.assertEquals

class AvatarCropGeometryTest {

    @Test
    fun `baseScale 保证短边铺满裁剪框`() {
        assertEquals(0.5f, AvatarCropGeometry.baseScale(1000, 2000, 500f))
        assertEquals(0.5f, AvatarCropGeometry.baseScale(2000, 1000, 500f))
        assertEquals(2f, AvatarCropGeometry.baseScale(500, 1000, 1000f))
    }

    @Test
    fun `竖图默认居中选择最长的正方形区域`() {
        val region = AvatarCropGeometry.cropRegion(
            imageWidth = 1000,
            imageHeight = 2000,
            viewportSize = 500f,
            transform = AvatarCropTransform()
        )
        assertRegion(0f, 500f, 1000f, region)
    }

    @Test
    fun `横图默认居中选择最长的正方形区域`() {
        val region = AvatarCropGeometry.cropRegion(
            imageWidth = 2000,
            imageHeight = 1000,
            viewportSize = 500f,
            transform = AvatarCropTransform()
        )
        assertRegion(500f, 0f, 1000f, region)
    }

    @Test
    fun `拖动不会把图片边缘拖进裁剪框`() {
        val right = AvatarCropGeometry.transform(
            imageWidth = 2000,
            imageHeight = 1000,
            viewportSize = 500f,
            current = AvatarCropTransform(),
            zoomChange = 1f,
            panX = 1000f,
            panY = 1000f,
            centroidX = 250f,
            centroidY = 250f
        )
        assertEquals(250f, right.offsetX)
        assertEquals(0f, right.offsetY)
        assertRegion(
            0f,
            0f,
            1000f,
            AvatarCropGeometry.cropRegion(2000, 1000, 500f, right)
        )

        val left = AvatarCropGeometry.transform(
            imageWidth = 2000,
            imageHeight = 1000,
            viewportSize = 500f,
            current = AvatarCropTransform(),
            zoomChange = 1f,
            panX = -1000f,
            panY = -1000f,
            centroidX = 250f,
            centroidY = 250f
        )
        assertEquals(-250f, left.offsetX)
        assertEquals(0f, left.offsetY)
        assertRegion(
            1000f,
            0f,
            1000f,
            AvatarCropGeometry.cropRegion(2000, 1000, 500f, left)
        )
    }

    @Test
    fun `放大后裁剪区域随中心收缩`() {
        val zoomed = AvatarCropGeometry.zoomTo(
            imageWidth = 2000,
            imageHeight = 1000,
            viewportSize = 500f,
            current = AvatarCropTransform(),
            targetZoom = 2f
        )
        assertEquals(2f, zoomed.zoom)
        assertEquals(0f, zoomed.offsetX)
        assertEquals(0f, zoomed.offsetY)
        assertRegion(
            750f,
            250f,
            500f,
            AvatarCropGeometry.cropRegion(2000, 1000, 500f, zoomed)
        )
    }

    @Test
    fun `双指缩放围绕手势中心保持内容位置`() {
        val zoomed = AvatarCropGeometry.transform(
            imageWidth = 2000,
            imageHeight = 1000,
            viewportSize = 500f,
            current = AvatarCropTransform(),
            zoomChange = 2f,
            panX = 0f,
            panY = 0f,
            centroidX = 250f,
            centroidY = 250f
        )
        assertEquals(2f, zoomed.zoom)
        assertEquals(0f, zoomed.offsetX)
        assertEquals(0f, zoomed.offsetY)
    }

    @Test
    fun `缩放范围被限制在一倍到五倍`() {
        assertEquals(1f, AvatarCropGeometry.clampZoom(0.2f))
        assertEquals(5f, AvatarCropGeometry.clampZoom(9f))
    }

    @Test
    fun `正方形图片在最小缩放时无法拖动`() {
        val transform = AvatarCropGeometry.transform(
            imageWidth = 1000,
            imageHeight = 1000,
            viewportSize = 500f,
            current = AvatarCropTransform(),
            zoomChange = 1f,
            panX = 200f,
            panY = -200f,
            centroidX = 250f,
            centroidY = 250f
        )
        assertEquals(0f, transform.offsetX)
        assertEquals(0f, transform.offsetY)
    }

    private fun assertRegion(
        expectedLeft: Float,
        expectedTop: Float,
        expectedSize: Float,
        actual: AvatarCropRegion
    ) {
        assertEquals(expectedLeft, actual.left, 0.001f)
        assertEquals(expectedTop, actual.top, 0.001f)
        assertEquals(expectedSize, actual.size, 0.001f)
    }
}
