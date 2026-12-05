package com.shiguang.baby.widget

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.net.Uri
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.RemoteViews
import com.shiguang.baby.MainActivity
import com.shiguang.baby.R
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.data.repository.MediaThumbnailHelper
import com.shiguang.baby.domain.model.MediaType
import kotlin.math.max
import kotlin.math.roundToInt

class WidgetRemoteViewsRenderer(private val context: Context) {

    fun render(
        snapshot: WidgetSnapshot,
        variant: WidgetVariant = WidgetVariant.FOUR_BY_TWO
    ): RemoteViews {
        if (variant == WidgetVariant.TWO_BY_TWO_PHOTO) {
            return renderPhotoOnly(snapshot, variant)
        }
        if (variant == WidgetVariant.FOUR_BY_TWO_DAY) {
            return renderDayCard(snapshot, variant)
        }
        if (variant == WidgetVariant.TWO_BY_TWO_POLAROID) {
            return renderPolaroidCard(snapshot, variant)
        }
        val views = RemoteViews(context.packageName, variant.layoutResId)
        views.setTextViewText(R.id.widget_name, snapshot.babyName)
        views.setTextViewText(R.id.widget_age, snapshot.relativeAge)
        views.setTextViewText(
            R.id.widget_unconfigured_text,
            context.getString(R.string.widget_unconfigured)
        )
        views.setOnClickPendingIntent(R.id.widget_root, homePendingIntent())

        renderAvatar(views, snapshot.avatarUri)
        val darkGlass = renderGlass(views, variant)
        applyTextColors(views, darkGlass)
        when (variant) {
            WidgetVariant.FOUR_BY_ONE -> renderCompact(views, snapshot)
            WidgetVariant.TWO_BY_TWO -> renderMediaCard(views, snapshot, showDate = false)
            WidgetVariant.FOUR_BY_TWO -> renderMediaCard(views, snapshot, showDate = true)
            WidgetVariant.TWO_BY_TWO_PHOTO -> Unit
            WidgetVariant.FOUR_BY_TWO_DAY -> Unit
            WidgetVariant.TWO_BY_TWO_POLAROID -> Unit
        }
        if (variant == WidgetVariant.TWO_BY_TWO) {
            // 竖排布局：隐藏媒体后仅剩头部，置中避免顶部悬空
            views.setInt(
                R.id.widget_body,
                "setGravity",
                if (snapshot.state == WidgetState.UNCONFIGURED) Gravity.CENTER else Gravity.TOP
            )
        }
        return views
    }

    private fun renderDayCard(
        snapshot: WidgetSnapshot,
        variant: WidgetVariant
    ): RemoteViews {
        val views = RemoteViews(context.packageName, variant.layoutResId)
        views.setOnClickPendingIntent(R.id.widget_root, homePendingIntent())

        val configured = snapshot.state != WidgetState.UNCONFIGURED
        views.setViewVisibility(
            R.id.widget_day_top,
            if (configured) View.VISIBLE else View.GONE
        )
        views.setViewVisibility(
            R.id.widget_day_bottom,
            if (configured) View.VISIBLE else View.GONE
        )
        views.setViewVisibility(
            R.id.widget_day_star,
            if (configured) View.VISIBLE else View.GONE
        )
        views.setViewVisibility(
            R.id.widget_day_unconfigured_text,
            if (configured) View.GONE else View.VISIBLE
        )
        views.setViewVisibility(
            R.id.widget_day_placeholder_icon,
            if (configured) View.VISIBLE else View.GONE
        )
        views.setViewVisibility(
            R.id.widget_day_empty_text,
            if (configured && snapshot.latestMedia == null) View.VISIBLE else View.GONE
        )

        if (configured) {
            views.setTextViewText(R.id.widget_name, snapshot.babyName)
            views.setTextViewText(R.id.widget_age, snapshot.relativeAge)
            views.setTextViewText(R.id.widget_date, snapshot.todayLabel)
            renderAvatar(views, snapshot.avatarUri)
            renderDayCount(views, snapshot.dayNumber)
        }

        val bitmap = snapshot.latestMedia
            ?.takeIf { snapshot.state == WidgetState.CONFIGURED }
            ?.let(::loadPhotoOnlyBitmap)
        if (bitmap != null) {
            views.setImageViewBitmap(R.id.widget_day_image, bitmap)
            views.setViewVisibility(R.id.widget_day_image, View.VISIBLE)
            views.setViewVisibility(R.id.widget_day_placeholder, View.GONE)
        } else {
            views.setViewVisibility(R.id.widget_day_image, View.GONE)
            views.setViewVisibility(R.id.widget_day_placeholder, View.VISIBLE)
        }
        return views
    }

    private fun renderDayCount(views: RemoteViews, dayNumber: Int?) {
        val day = dayNumber ?: 1
        val suffix = context.getString(R.string.widget_day_suffix)
        if (day >= 1) {
            views.setTextViewText(
                R.id.widget_day_eyebrow,
                context.getString(R.string.widget_day_arrived)
            )
            views.setViewVisibility(R.id.widget_day_prefix, View.VISIBLE)
            views.setTextViewText(R.id.widget_day_number, day.toString())
            views.setTextViewText(R.id.widget_day_suffix, suffix)
            views.setTextViewText(
                R.id.widget_day_note,
                context.getString(R.string.widget_day_note_arrived)
            )
        } else {
            // 预产期还没到：改成「距离见面还有 N 天」，避免出现第 0 天/负数天。
            views.setTextViewText(
                R.id.widget_day_eyebrow,
                context.getString(R.string.widget_day_waiting)
            )
            views.setViewVisibility(R.id.widget_day_prefix, View.GONE)
            views.setTextViewText(R.id.widget_day_number, (1 - day).toString())
            views.setTextViewText(R.id.widget_day_suffix, suffix)
            views.setTextViewText(
                R.id.widget_day_note,
                context.getString(R.string.widget_day_note_waiting)
            )
        }
    }

    private fun renderPhotoOnly(snapshot: WidgetSnapshot, variant: WidgetVariant): RemoteViews {
        val views = RemoteViews(context.packageName, variant.layoutResId)
        views.setOnClickPendingIntent(R.id.widget_root, homePendingIntent())
        val bitmap = snapshot.latestMedia
            ?.takeIf { snapshot.state == WidgetState.CONFIGURED }
            ?.let(::loadPhotoOnlyBitmap)
        if (bitmap != null) {
            views.setImageViewBitmap(R.id.widget_photo_image, bitmap)
            views.setViewVisibility(R.id.widget_photo_image, View.VISIBLE)
            views.setViewVisibility(R.id.widget_photo_placeholder, View.GONE)
        } else {
            views.setViewVisibility(R.id.widget_photo_image, View.GONE)
            views.setViewVisibility(R.id.widget_photo_placeholder, View.VISIBLE)
        }
        return views
    }

    private fun renderPolaroidCard(snapshot: WidgetSnapshot, variant: WidgetVariant): RemoteViews {
        val views = RemoteViews(context.packageName, variant.layoutResId)
        views.setOnClickPendingIntent(R.id.widget_root, homePendingIntent())

        val configured = snapshot.state != WidgetState.UNCONFIGURED
        if (configured) {
            views.setTextViewText(R.id.widget_name, snapshot.babyName)
            views.setTextViewText(R.id.widget_age, snapshot.relativeAge)
            renderAvatar(views, snapshot.avatarUri)
        }

        views.setViewVisibility(
            R.id.widget_unconfigured_text,
            if (configured) View.GONE else View.VISIBLE
        )

        if (!configured) return views

        // 最近几张照片/视频首帧轮流淡入淡出；位图压到 224px，多页合计不超 RemoteViews 事务上限
        val slides = snapshot.recentMedia
            .ifEmpty { listOfNotNull(snapshot.latestMedia) }
            .take(POLAROID_MAX_SLIDES)
            .mapNotNull { media -> loadPhotoOnlyBitmap(media, POLAROID_MAX_PX) }
        if (slides.isEmpty()) return views

        views.removeAllViews(R.id.widget_polaroid_flipper)
        slides.forEach { bitmap ->
            val itemViews = RemoteViews(context.packageName, R.layout.widget_polaroid_item)
            itemViews.setImageViewBitmap(R.id.widget_polaroid_slide_image, bitmap)
            views.addView(R.id.widget_polaroid_flipper, itemViews)
        }
        return views
    }

    private fun loadPhotoOnlyBitmap(
        media: WidgetLatestMedia,
        maxPx: Int = PHOTO_ONLY_MAX_PX
    ): Bitmap? {
        val thumbnail = media.thumbnailUri
            ?.takeIf { it.isNotBlank() }
            ?.let { loadUriBitmap(it, maxPx) }
        if (thumbnail != null) return thumbnail
        return when (media.mediaType) {
            MediaType.PHOTO -> loadUriBitmap(media.uri, maxPx)
            MediaType.VIDEO -> extractVideoFrame(media.uri, maxPx)
            MediaType.AUDIO -> null
        }
    }

    private fun extractVideoFrame(uriString: String, maxPx: Int = PHOTO_ONLY_MAX_PX): Bitmap? {
        return try {
            val uri = MediaFileHelper.readableUri(context, uriString)
            MediaThumbnailHelper.createVideoFrame(context, uri, maxPx)
        } catch (error: Exception) {
            Log.w(TAG, "读取小组件视频首帧失败", error)
            null
        }
    }

    /**
     * 玻璃底色决定文字配色：深色玻璃配浅色字。不能只看系统深色模式——
     * 浅色主题下遇到深色壁纸时，玻璃会变深，深色文字就读不清了。
     */
    private fun applyTextColors(views: RemoteViews, darkGlass: Boolean) {
        val palette = if (darkGlass) DARK_TEXT_COLORS else LIGHT_TEXT_COLORS
        views.setTextColor(R.id.widget_name, palette.primary)
        views.setTextColor(R.id.widget_age, palette.secondary)
        views.setTextColor(R.id.widget_date, palette.tertiary)
        views.setTextColor(R.id.widget_unconfigured_text, palette.hint)
        views.setTextColor(R.id.widget_media_empty_text, palette.empty)
    }

    /**
     * 用壁纸高斯模糊位图充当卡片底；读不到壁纸时退回品牌色模糊渐变。
     * 返回是否使用了深色玻璃，供文字配色决定深浅。
     */
    private fun renderGlass(views: RemoteViews, variant: WidgetVariant): Boolean {
        val (widthDp, heightDp) = variant.sizeDp
        val result = runCatching {
            WidgetGlassBackground(context).render(
                widthPx = dpToPx(widthDp),
                heightPx = dpToPx(heightDp),
                radiusPx = dpToPx(WIDGET_CORNER_DP).toFloat(),
                preferDark = isSystemDark()
            )
        }.getOrNull()
        if (result == null) {
            views.setViewVisibility(R.id.widget_glass, View.GONE)
            return isSystemDark()
        }
        views.setImageViewBitmap(R.id.widget_glass, result.bitmap)
        views.setViewVisibility(R.id.widget_glass, View.VISIBLE)
        return result.darkGlass
    }

    private fun isSystemDark(): Boolean {
        val mode = context.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK
        return mode == android.content.res.Configuration.UI_MODE_NIGHT_YES
    }

    private fun renderCompact(views: RemoteViews, snapshot: WidgetSnapshot) {
        val configured = snapshot.state != WidgetState.UNCONFIGURED
        views.setViewVisibility(R.id.widget_age, if (configured) View.VISIBLE else View.GONE)
        views.setViewVisibility(
            R.id.widget_unconfigured_text,
            if (configured) View.GONE else View.VISIBLE
        )
    }

    private fun renderMediaCard(
        views: RemoteViews,
        snapshot: WidgetSnapshot,
        showDate: Boolean
    ) {
        if (showDate) {
            views.setTextViewText(R.id.widget_date, snapshot.todayLabel)
            views.setViewVisibility(R.id.widget_date, View.VISIBLE)
        }
        views.setTextViewText(
            R.id.widget_media_empty_text,
            context.getString(R.string.widget_no_media)
        )
        views.setImageViewResource(R.id.widget_media_image, R.drawable.ic_media_photo)
        when (snapshot.state) {
            WidgetState.CONFIGURED -> {
                views.setViewVisibility(R.id.widget_age, View.VISIBLE)
                views.setViewVisibility(R.id.widget_unconfigured_text, View.GONE)
                views.setViewVisibility(R.id.widget_media_container, View.VISIBLE)
                views.setViewVisibility(R.id.widget_media_image, View.VISIBLE)
                views.setViewVisibility(R.id.widget_media_empty_text, View.GONE)
                renderLatestMedia(views, snapshot.latestMedia)
            }

            WidgetState.NO_MEDIA -> {
                views.setViewVisibility(R.id.widget_age, View.VISIBLE)
                views.setViewVisibility(R.id.widget_unconfigured_text, View.GONE)
                views.setViewVisibility(R.id.widget_media_container, View.VISIBLE)
                views.setViewVisibility(R.id.widget_media_image, View.GONE)
                views.setViewVisibility(R.id.widget_media_empty_text, View.VISIBLE)
            }

            WidgetState.UNCONFIGURED -> {
                views.setViewVisibility(R.id.widget_age, View.GONE)
                views.setViewVisibility(R.id.widget_unconfigured_text, View.VISIBLE)
                views.setViewVisibility(R.id.widget_media_container, View.GONE)
                views.setViewVisibility(R.id.widget_media_image, View.GONE)
                views.setViewVisibility(R.id.widget_media_empty_text, View.GONE)
                if (showDate) views.setViewVisibility(R.id.widget_date, View.GONE)
            }
        }
    }

    private fun renderAvatar(views: RemoteViews, avatarUri: String?) {
        val bitmap = loadAvatar(avatarUri) ?: loadResourceBitmap(R.drawable.avatar_preset_01, AVATAR_SIZE_DP)
        if (bitmap == null) {
            views.setImageViewResource(R.id.widget_avatar, R.drawable.avatar_preset_01)
            return
        }
        views.setImageViewBitmap(
            R.id.widget_avatar,
            circularCrop(bitmap, dpToPx(AVATAR_SIZE_DP))
        )
    }

    private fun loadAvatar(value: String?): Bitmap? {
        if (value.isNullOrBlank()) return null
        val uri = runCatching { Uri.parse(value) }.getOrNull() ?: return null
        return try {
            when {
                uri.scheme == ContentResolver.SCHEME_ANDROID_RESOURCE &&
                    uri.authority == context.packageName -> {
                    resourceIdFromUri(uri)
                        ?.let { loadResourceBitmap(it, AVATAR_SIZE_DP) }
                }

                else -> loadUriBitmap(value, dpToPx(AVATAR_SIZE_DP))
            }
        } catch (error: Exception) {
            Log.w(TAG, "读取小组件头像失败", error)
            null
        }
    }

    private fun resourceIdFromUri(uri: Uri): Int? {
        val segments = uri.pathSegments
        val id = when {
            segments.size == 2 -> context.resources.getIdentifier(
                segments[1],
                segments[0],
                context.packageName
            )

            segments.size == 1 -> segments[0].toIntOrNull() ?: 0
            else -> 0
        }
        return id.takeIf { it != 0 }
    }

    private fun renderLatestMedia(views: RemoteViews, media: WidgetLatestMedia?) {
        when (media?.mediaType) {
            MediaType.PHOTO -> {
                val bitmap = media.thumbnailUri
                    ?.takeIf { it.isNotBlank() }
                    ?.let { loadUriBitmap(it, MEDIA_MAX_PX) }
                    ?: loadUriBitmap(media.uri, MEDIA_MAX_PX)
                if (bitmap != null) {
                    views.setImageViewBitmap(R.id.widget_media_image, bitmap)
                } else {
                    views.setImageViewResource(R.id.widget_media_image, R.drawable.ic_media_photo)
                }
            }

            MediaType.VIDEO -> {
                views.setImageViewResource(R.id.widget_media_image, R.drawable.ic_media_video)
            }

            MediaType.AUDIO -> {
                views.setImageViewResource(R.id.widget_media_image, R.drawable.ic_media_audio)
            }

            null -> views.setImageViewResource(R.id.widget_media_image, R.drawable.ic_media_photo)
        }
    }

    private fun loadResourceBitmap(resourceId: Int, targetSizeDp: Int): Bitmap? {
        return try {
            val targetPx = dpToPx(targetSizeDp)
            decodeSampled(targetPx) { options ->
                BitmapFactory.decodeResource(context.resources, resourceId, options)
            }
        } catch (error: Exception) {
            Log.w(TAG, "读取小组件头像资源失败", error)
            null
        }
    }

    private fun loadUriBitmap(value: String, maxSizePx: Int): Bitmap? {
        return try {
            val uri = MediaFileHelper.readableUri(context, value)
            val file = MediaFileHelper.resolveFile(context, uri)
            if (file?.exists() == true) {
                decodeSampled(maxSizePx) { options ->
                    BitmapFactory.decodeFile(file.absolutePath, options)
                }
            } else {
                decodeSampled(maxSizePx) { options ->
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        BitmapFactory.decodeStream(input, null, options)
                    }
                }
            }
        } catch (error: Exception) {
            Log.w(TAG, "读取小组件媒体失败", error)
            null
        }
    }

    private fun decodeSampled(
        maxSizePx: Int,
        decode: (BitmapFactory.Options) -> Bitmap?
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        decode(bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight, maxSizePx)
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bitmap = decode(options) ?: return null
        return scaleDownToFit(bitmap, maxSizePx)
    }

    private fun scaleDownToFit(bitmap: Bitmap, maxSizePx: Int): Bitmap {
        val longestEdge = max(bitmap.width, bitmap.height)
        if (longestEdge <= maxSizePx) return bitmap
        val ratio = maxSizePx.toFloat() / longestEdge
        val width = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val height = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, width, height, true).also {
            if (it !== bitmap) bitmap.recycle()
        }
    }

    private fun sampleSize(width: Int, height: Int, maxSizePx: Int): Int {
        var sample = 1
        var sampledWidth = width
        var sampledHeight = height
        while (sampledWidth > maxSizePx * 2 || sampledHeight > maxSizePx * 2) {
            sample *= 2
            sampledWidth /= 2
            sampledHeight /= 2
        }
        return sample
    }

    private fun circularCrop(source: Bitmap, size: Int): Bitmap {
        val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val scale = max(size.toFloat() / source.width, size.toFloat() / source.height)
        val width = source.width * scale
        val height = source.height * scale
        val destination = RectF(
            (size - width) / 2f,
            (size - height) / 2f,
            (size + width) / 2f,
            (size + height) / 2f
        )
        val path = Path().apply { addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW) }
        canvas.save()
        canvas.clipPath(path)
        canvas.drawBitmap(source, null, destination, PAINT)
        canvas.restore()
        return output
    }

    private fun homePendingIntent(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun dpToPx(dp: Int): Int =
        (dp * context.resources.displayMetrics.density).roundToInt()

    private data class TextPalette(
        val primary: Int,
        val secondary: Int,
        val tertiary: Int,
        val hint: Int,
        val empty: Int
    )

    private companion object {
        const val TAG = "GrowthWidget"
        const val AVATAR_SIZE_DP = 64
        const val MEDIA_MAX_PX = 256
        const val PHOTO_ONLY_MAX_PX = 448
        const val POLAROID_MAX_PX = 224
        const val POLAROID_MAX_SLIDES = 3
        const val WIDGET_CORNER_DP = 24

        val LIGHT_TEXT_COLORS = TextPalette(
            primary = 0xFF2B2527.toInt(),
            secondary = 0xFF4F4548.toInt(),
            tertiary = 0xFF8E7C81.toInt(),
            hint = 0xFF9B656D.toInt(),
            empty = 0xFFA95764.toInt()
        )
        val DARK_TEXT_COLORS = TextPalette(
            primary = 0xFFF7F1F3.toInt(),
            secondary = 0xFFDCD1D5.toInt(),
            tertiary = 0xFFB3A5AB.toInt(),
            hint = 0xFFF0B0BA.toInt(),
            empty = 0xFFF2B9C2.toInt()
        )
        val PAINT = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
}
