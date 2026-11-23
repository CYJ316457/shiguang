package com.shiguang.baby.widget

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import kotlin.math.max

/**
 * 桌面小组件的毛玻璃底图。
 *
 * RemoteViews 没有可用的模糊 API（View 也没有公开的 blur 接口），所以真正的
 * 高斯模糊只能在生成位图时自己算：取系统壁纸 → 缩到极小尺寸 → 多次盒式模糊
 * （近似高斯）→ 放大回卡片尺寸 → 叠半透明蒙层与顶部高光，最后裁成圆角。
 *
 * 壁纸取不到（部分系统/桌面会拒绝读取）时返回 null，调用方回退到静态渐变背景。
 */
class WidgetGlassBackground(private val context: Context) {

    data class Result(val bitmap: Bitmap, val darkGlass: Boolean)

    fun render(
        widthPx: Int,
        heightPx: Int,
        radiusPx: Float,
        preferDark: Boolean
    ): Result? {
        if (widthPx <= 0 || heightPx <= 0) return null
        // 优先用真实壁纸做高斯模糊；Android 13+ 读壁纸需要存储类运行时授权，
        // 小组件进程通常拿不到，此时退回「品牌色柔光 + 半透明」，壁纸照样能透出来。
        val wallpaper = loadWallpaper()?.let { blur(it) }
        val source = wallpaper ?: brandGradient()
        val darkGlass = preferDark || averageLuminance(source) < LIGHT_WALLPAPER_LUMINANCE

        val output = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val bounds = RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
        val path = Path().apply { addRoundRect(bounds, radiusPx, radiusPx, Path.Direction.CW) }

        // 玻璃主体先画在独立图层，再以整体透明度叠到输出上：
        // 真壁纸模糊时可更实，品牌色兜底时更透，桌面背景才透得出来。
        val layer = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
        val layerCanvas = Canvas(layer)
        layerCanvas.save()
        layerCanvas.clipPath(path)
        layerCanvas.drawBitmap(source, null, bounds, SCALED_PAINT)
        layerCanvas.drawColor(if (darkGlass) SCRIM_DARK else SCRIM_LIGHT)
        drawHighlight(layerCanvas, widthPx, heightPx, darkGlass)
        layerCanvas.restore()

        val alpha = if (wallpaper != null) GLASS_ALPHA_WITH_WALLPAPER else GLASS_ALPHA_TINT
        canvas.drawBitmap(layer, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.alpha = alpha })
        layer.recycle()

        drawBorder(canvas, bounds, radiusPx, darkGlass)
        return Result(output, darkGlass)
    }

    /** 无壁纸权限时的底色：品牌粉到暖白的柔和对角渐变，再模糊成玻璃质感。 */
    private fun brandGradient(): Bitmap {
        val size = SAMPLE_WIDTH
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, size.toFloat(), size.toFloat(),
                intArrayOf(BRAND_TOP_LEFT, BRAND_MID, BRAND_BOTTOM_RIGHT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), paint)
        return boxBlur(bitmap, BLUR_RADIUS)
    }

    private fun loadWallpaper(): Bitmap? = try {
        val drawable = WallpaperManager.getInstance(context).drawable
        if (drawable == null) {
            null
        } else {
            val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: SAMPLE_WIDTH
            val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: SAMPLE_WIDTH
            val bitmap = Bitmap.createBitmap(SAMPLE_WIDTH, SAMPLE_WIDTH, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawBitmap(
                drawableToBitmap(drawable, width, height),
                null,
                RectF(0f, 0f, SAMPLE_WIDTH.toFloat(), SAMPLE_WIDTH.toFloat()),
                SCALED_PAINT
            )
            bitmap
        }
    } catch (error: Exception) {
        // 部分系统/桌面不允许读取壁纸，交给调用方回退
        Log.w(TAG, "读取壁纸失败，小组件回退静态背景", error)
        null
    }

    private fun drawableToBitmap(
        drawable: android.graphics.drawable.Drawable,
        width: Int,
        height: Int
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(
            minOf(width, SAMPLE_WIDTH * 4).coerceAtLeast(1),
            minOf(height, SAMPLE_WIDTH * 4).coerceAtLeast(1),
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, canvas.width, canvas.height)
        drawable.draw(canvas)
        return bitmap
    }

    /** 缩小 + 多次盒式模糊，得到近似高斯的柔和底色。 */
    private fun blur(source: Bitmap): Bitmap {
        var current = Bitmap.createScaledBitmap(source, SAMPLE_WIDTH, SAMPLE_WIDTH, true)
        repeat(BLUR_PASSES) {
            current = boxBlur(current, BLUR_RADIUS)
        }
        return current
    }

    private fun boxBlur(source: Bitmap, radius: Int): Bitmap {
        val width = source.width
        val height = source.height
        val pixels = IntArray(width * height)
        source.getPixels(pixels, 0, width, 0, 0, width, height)
        val output = IntArray(pixels.size)

        // 水平
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var r = 0
                var g = 0
                var b = 0
                var count = 0
                for (dx in -radius..radius) {
                    val sx = (x + dx).coerceIn(0, width - 1)
                    val color = pixels[row + sx]
                    r += Color.red(color)
                    g += Color.green(color)
                    b += Color.blue(color)
                    count++
                }
                output[row + x] = Color.rgb(r / count, g / count, b / count)
            }
        }

        // 垂直
        val vertical = IntArray(pixels.size)
        for (x in 0 until width) {
            for (y in 0 until height) {
                var r = 0
                var g = 0
                var b = 0
                var count = 0
                for (dy in -radius..radius) {
                    val sy = (y + dy).coerceIn(0, height - 1)
                    val color = output[sy * width + x]
                    r += Color.red(color)
                    g += Color.green(color)
                    b += Color.blue(color)
                    count++
                }
                vertical[y * width + x] = Color.rgb(r / count, g / count, b / count)
            }
        }

        return Bitmap.createBitmap(vertical, width, height, Bitmap.Config.ARGB_8888)
    }

    private fun averageLuminance(bitmap: Bitmap): Float {
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        var total = 0f
        for (color in pixels) {
            total += (0.2126f * Color.red(color) + 0.7152f * Color.green(color) +
                0.0722f * Color.blue(color)) / 255f
        }
        return if (pixels.isEmpty()) 0.5f else total / pixels.size
    }

    private fun drawHighlight(canvas: Canvas, width: Int, height: Int, darkGlass: Boolean) {
        val peak = if (darkGlass) DARK_HIGHLIGHT_PEAK else LIGHT_HIGHLIGHT_PEAK
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, height * HIGHLIGHT_RATIO,
                intArrayOf(peak, Color.TRANSPARENT),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, width.toFloat(), height * HIGHLIGHT_RATIO, paint)
    }

    private fun drawBorder(canvas: Canvas, bounds: RectF, radiusPx: Float, darkGlass: Boolean) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = max(1f, radiusPx * 0.045f)
            color = if (darkGlass) BORDER_DARK else BORDER_LIGHT
        }
        val inset = paint.strokeWidth / 2f
        val inner = RectF(
            bounds.left + inset,
            bounds.top + inset,
            bounds.right - inset,
            bounds.bottom - inset
        )
        canvas.drawRoundRect(inner, radiusPx, radiusPx, paint)
    }

    private companion object {
        const val TAG = "GrowthWidget"
        const val SAMPLE_WIDTH = 40
        const val BLUR_PASSES = 3
        const val BLUR_RADIUS = 3
        const val HIGHLIGHT_RATIO = 0.42f
        const val LIGHT_WALLPAPER_LUMINANCE = 0.55f

        const val SCRIM_LIGHT = 0x99FFFFFF.toInt()
        const val SCRIM_DARK = 0xB3121014.toInt()
        const val LIGHT_HIGHLIGHT_PEAK = 0x40FFFFFF
        const val DARK_HIGHLIGHT_PEAK = 0x26FFFFFF
        const val BORDER_LIGHT = 0x99FFFFFF.toInt()
        const val BORDER_DARK = 0x40FFFFFF

        // 无壁纸权限时的品牌色底（与首页/图标同一套粉色）
        const val BRAND_TOP_LEFT = 0xFFFFE3E7.toInt()
        const val BRAND_MID = 0xFFFFF3F0.toInt()
        const val BRAND_BOTTOM_RIGHT = 0xFFFFC9D2.toInt()

        // 玻璃整体透明度：真壁纸模糊底可以更实，品牌色兜底需要更透才能透出桌面
        const val GLASS_ALPHA_WITH_WALLPAPER = 232
        const val GLASS_ALPHA_TINT = 190

        val SCALED_PAINT = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
}
