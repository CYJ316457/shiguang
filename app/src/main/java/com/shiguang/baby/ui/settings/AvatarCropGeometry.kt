package com.shiguang.baby.ui.settings

import kotlin.math.max
import kotlin.math.min

data class AvatarCropTransform(
    val zoom: Float = 1f,
    val offsetX: Float = 0f,
    val offsetY: Float = 0f
)

data class AvatarCropOffset(val x: Float, val y: Float)

data class AvatarCropRegion(
    val left: Float,
    val top: Float,
    val size: Float
)

object AvatarCropGeometry {
    const val MIN_ZOOM = 1f
    const val MAX_ZOOM = 5f

    fun baseScale(imageWidth: Int, imageHeight: Int, viewportSize: Float): Float {
        if (imageWidth <= 0 || imageHeight <= 0 || viewportSize <= 0f) return 1f
        return max(viewportSize / imageWidth, viewportSize / imageHeight)
    }

    fun clampZoom(zoom: Float): Float = zoom.coerceIn(MIN_ZOOM, MAX_ZOOM)

    fun clampOffset(
        offsetX: Float,
        offsetY: Float,
        imageWidth: Int,
        imageHeight: Int,
        viewportSize: Float,
        zoom: Float
    ): AvatarCropOffset {
        val safeZoom = clampZoom(zoom)
        val scale = baseScale(imageWidth, imageHeight, viewportSize) * safeZoom
        val maxX = max(0f, (imageWidth * scale - viewportSize) / 2f)
        val maxY = max(0f, (imageHeight * scale - viewportSize) / 2f)
        return AvatarCropOffset(
            x = if (maxX == 0f) 0f else offsetX.coerceIn(-maxX, maxX),
            y = if (maxY == 0f) 0f else offsetY.coerceIn(-maxY, maxY)
        )
    }

    fun transform(
        imageWidth: Int,
        imageHeight: Int,
        viewportSize: Float,
        current: AvatarCropTransform,
        zoomChange: Float,
        panX: Float,
        panY: Float,
        centroidX: Float,
        centroidY: Float
    ): AvatarCropTransform {
        val currentZoom = clampZoom(current.zoom)
        val newZoom = clampZoom(currentZoom * zoomChange)
        val factor = newZoom / currentZoom
        val centerX = centroidX - viewportSize / 2f
        val centerY = centroidY - viewportSize / 2f
        val newOffsetX = centerX - (centerX - current.offsetX) * factor + panX
        val newOffsetY = centerY - (centerY - current.offsetY) * factor + panY
        val clamped = clampOffset(
            offsetX = newOffsetX,
            offsetY = newOffsetY,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            viewportSize = viewportSize,
            zoom = newZoom
        )
        return AvatarCropTransform(newZoom, clamped.x, clamped.y)
    }

    fun zoomTo(
        imageWidth: Int,
        imageHeight: Int,
        viewportSize: Float,
        current: AvatarCropTransform,
        targetZoom: Float
    ): AvatarCropTransform {
        val currentZoom = clampZoom(current.zoom)
        val newZoom = clampZoom(targetZoom)
        val factor = newZoom / currentZoom
        val clamped = clampOffset(
            offsetX = current.offsetX * factor,
            offsetY = current.offsetY * factor,
            imageWidth = imageWidth,
            imageHeight = imageHeight,
            viewportSize = viewportSize,
            zoom = newZoom
        )
        return AvatarCropTransform(newZoom, clamped.x, clamped.y)
    }

    fun cropRegion(
        imageWidth: Int,
        imageHeight: Int,
        viewportSize: Float,
        transform: AvatarCropTransform
    ): AvatarCropRegion {
        val zoom = clampZoom(transform.zoom)
        val scale = baseScale(imageWidth, imageHeight, viewportSize) * zoom
        if (imageWidth <= 0 || imageHeight <= 0 || viewportSize <= 0f || scale <= 0f) {
            return AvatarCropRegion(0f, 0f, 1f)
        }
        val displayedWidth = imageWidth * scale
        val displayedHeight = imageHeight * scale
        val displayedLeft = (viewportSize - displayedWidth) / 2f + transform.offsetX
        val displayedTop = (viewportSize - displayedHeight) / 2f + transform.offsetY
        val side = min(viewportSize / scale, min(imageWidth, imageHeight).toFloat())
        val maxLeft = max(0f, imageWidth - side)
        val maxTop = max(0f, imageHeight - side)
        return AvatarCropRegion(
            left = (-displayedLeft / scale).coerceIn(0f, maxLeft),
            top = (-displayedTop / scale).coerceIn(0f, maxTop),
            size = side
        )
    }
}
