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
import android.view.View
import android.widget.RemoteViews
import com.shiguang.baby.MainActivity
import com.shiguang.baby.R
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.domain.model.MediaType
import kotlin.math.max
import kotlin.math.roundToInt

class WidgetRemoteViewsRenderer(private val context: Context) {

    fun render(
        snapshot: WidgetSnapshot,
        variant: WidgetVariant = WidgetVariant.FOUR_BY_TWO
    ): RemoteViews {
        val views = RemoteViews(context.packageName, variant.layoutResId)
        views.setTextViewText(R.id.widget_name, snapshot.babyName)
        views.setTextViewText(R.id.widget_age, snapshot.relativeAge)
        views.setTextViewText(
            R.id.widget_unconfigured_text,
            context.getString(R.string.widget_unconfigured)
        )
        views.setOnClickPendingIntent(R.id.widget_root, homePendingIntent())

        renderAvatar(views, snapshot.avatarUri)
        when (variant) {
            WidgetVariant.FOUR_BY_ONE -> renderCompact(views, snapshot)
            WidgetVariant.TWO_BY_TWO -> renderMediaCard(views, snapshot, showDate = false)
            WidgetVariant.FOUR_BY_TWO -> renderMediaCard(views, snapshot, showDate = true)
        }
        return views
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
        return decode(options)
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

    private companion object {
        const val TAG = "GrowthWidget"
        const val AVATAR_SIZE_DP = 64
        const val MEDIA_MAX_PX = 256
        val PAINT = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    }
}
