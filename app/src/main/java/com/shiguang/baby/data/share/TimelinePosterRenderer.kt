package com.shiguang.baby.data.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Log
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.usecase.CalculateRelativeTimeUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min

object TimelinePosterRenderer {

    private const val CANVAS_WIDTH = 1080
    private const val MAX_ITEMS = 20
    private const val MAX_HEIGHT = 20000
    private const val SIDE = 48
    private const val CARD_GAP = 28
    private const val THUMB_MAX_H = 520

    data class PosterInput(
        val babyName: String,
        val birthDate: Long,
        val mediaItems: List<MediaItem>
    )

    suspend fun renderToCache(context: Context, input: PosterInput): File = withContext(Dispatchers.Default) {
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault())
        val items = input.mediaItems
            .filter { it.mediaType == MediaType.PHOTO || it.mediaType == MediaType.VIDEO }
            .take(MAX_ITEMS)

        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1C1B1F")
            textSize = 64f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subtitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6B7280")
            textSize = 36f
        }
        val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1C1B1F")
            textSize = 40f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val metaPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#6B7280")
            textSize = 32f
        }
        val notePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#4B5563")
            textSize = 30f
        }
        val cardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        }
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#FF7C8C")
        }
        val pageBg = Color.parseColor("#F8F9FA")

        // 预解码照片与视频首帧，音频不参与长图。
        val thumbs = items.map { item ->
            val bitmap = when (item.mediaType) {
                MediaType.PHOTO -> decodeSampled(context, item.uri, 1000)
                MediaType.VIDEO -> if (MediaFileHelper.isVideoSource(context, item.uri)) {
                    decodeVideoFrame(context, item.uri, 1000) ?: decodeSampled(context, item.uri, 1000)
                } else {
                    decodeSampled(context, item.uri, 1000)
                }
                MediaType.AUDIO -> null
            }
            if (bitmap == null) {
                Log.w("TimelinePoster", "媒体预览解码失败 id=${item.id}, type=${item.mediaType}")
            }
            bitmap
        }

        // Measure height
        var height = 0
        height += 80 // top
        height += 72 // title
        height += 48 // subtitle
        height += 40
        height += 120 // birth card
        height += 32

        val contentWidth = CANVAS_WIDTH - SIDE * 2
        items.forEachIndexed { index, item ->
            height += CARD_GAP
            var cardH = 36 // padding top
            val thumb = thumbs[index]
            if (thumb != null) {
                val tw = contentWidth - 48
                val th = (thumb.height.toFloat() / thumb.width * tw).toInt().coerceAtMost(THUMB_MAX_H)
                cardH += th + 20
            }
            val delta = CalculateRelativeTimeUseCase.calculateDeltaDays(item.takenAt, input.birthDate)
            val rel = CalculateRelativeTimeUseCase.generateRelativeDescription(item.takenAt, input.birthDate)
            cardH += textHeight(rel, bodyPaint, contentWidth - 48) + 12
            val meta = "${dateFmt.format(Date(item.takenAt))} · ${typeLabel(item.mediaType)}"
            cardH += textHeight(meta, metaPaint, contentWidth - 48) + 8
            if (item.note.isNotBlank()) {
                cardH += textHeight(item.note, notePaint, contentWidth - 48, maxLines = 2) + 8
            }
            cardH += 28
            height += cardH
            if (height > MAX_HEIGHT) return@forEachIndexed
        }

        height += 80 // footer
        height += 60
        height = height.coerceAtMost(MAX_HEIGHT)

        val bitmap = Bitmap.createBitmap(CANVAS_WIDTH, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(pageBg)

        var y = 80f
        // Cover header
        canvas.drawRoundRect(RectF(0f, 0f, CANVAS_WIDTH.toFloat(), 200f), 0f, 0f, accent)
        titlePaint.color = Color.WHITE
        canvas.drawText("拾光 · ${input.babyName}", SIDE.toFloat(), 110f, titlePaint)
        subtitlePaint.color = Color.WHITE
        canvas.drawText("成长时间轴", SIDE.toFloat(), 160f, subtitlePaint)
        y = 230f

        // Birth card
        val birthRect = RectF(SIDE.toFloat(), y, (CANVAS_WIDTH - SIDE).toFloat(), y + 110f)
        canvas.drawRoundRect(birthRect, 24f, 24f, cardBg)
        bodyPaint.color = Color.parseColor("#1C1B1F")
        canvas.drawText("出生日 ${dateFmt.format(Date(input.birthDate))}", SIDE + 28f, y + 68f, bodyPaint)
        y += 140f

        items.forEachIndexed { index, item ->
            val thumb = thumbs[index]
            if (y > MAX_HEIGHT - 200) {
                thumb?.recycle()
                return@forEachIndexed
            }

            val startY = y
            var cursor = y + 28f
            var thumbH = 0
            if (thumb != null) {
                val tw = contentWidth - 48
                thumbH = (thumb.height.toFloat() / thumb.width * tw).toInt().coerceAtMost(THUMB_MAX_H)
            }

            val delta = CalculateRelativeTimeUseCase.calculateDeltaDays(item.takenAt, input.birthDate)
            val rel = CalculateRelativeTimeUseCase.generateRelativeDescription(item.takenAt, input.birthDate)
            val meta = "${dateFmt.format(Date(item.takenAt))} · ${typeLabel(item.mediaType)}"
            val relH = textHeight(rel, bodyPaint, contentWidth - 48)
            val metaH = textHeight(meta, metaPaint, contentWidth - 48)
            val noteH = if (item.note.isNotBlank()) textHeight(item.note, notePaint, contentWidth - 48, 2) else 0

            val cardH = 28f + (if (thumb != null) thumbH + 20f else 0f) +
                relH + 12f + metaH + 8f + (if (noteH > 0) noteH + 8f else 0f) + 28f

            val rect = RectF(SIDE.toFloat(), startY, (CANVAS_WIDTH - SIDE).toFloat(), startY + cardH)
            canvas.drawRoundRect(rect, 24f, 24f, cardBg)

            if (thumb != null) {
                val dest = RectF(
                    SIDE + 24f,
                    cursor,
                    (CANVAS_WIDTH - SIDE - 24).toFloat(),
                    cursor + thumbH
                )
                canvas.drawBitmap(thumb, null, dest, null)
                cursor += thumbH + 20f
            }

            drawText(canvas, rel, SIDE + 28f, cursor, bodyPaint, contentWidth - 48)
            cursor += relH + 12f
            drawText(canvas, meta, SIDE + 28f, cursor, metaPaint, contentWidth - 48)
            cursor += metaH + 8f
            if (item.note.isNotBlank()) {
                drawText(canvas, item.note, SIDE + 28f, cursor, notePaint, contentWidth - 48, 2)
            }

            y = startY + cardH + CARD_GAP
            thumb?.recycle()
        }

        subtitlePaint.color = Color.parseColor("#9CA3AF")
        canvas.drawText("记录每一个闪光瞬间 · 拾光", SIDE.toFloat(), (height - 40).toFloat(), subtitlePaint)

        val dir = File(context.cacheDir, "share").apply { mkdirs() }
        val out = File(dir, "shiguang_poster_${System.currentTimeMillis()}.png")
        try {
            writePosterFile(out) { stream ->
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 92, stream)) { "长图编码失败" }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun typeLabel(type: MediaType): String = when (type) {
        MediaType.PHOTO -> "照片"
        MediaType.VIDEO -> "视频"
        MediaType.AUDIO -> "音频"
    }

    private fun textHeight(text: String, paint: TextPaint, width: Int, maxLines: Int = 10): Int {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()
        return layout.height
    }

    private fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        paint: TextPaint,
        width: Int,
        maxLines: Int = 10
    ) {
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setMaxLines(maxLines)
            .setEllipsize(android.text.TextUtils.TruncateAt.END)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
    }

    private fun decodeSampled(context: Context, uriString: String, reqWidth: Int): Bitmap? {
        return try {
            val uri = MediaFileHelper.readableUri(context, uriString)
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, bounds)
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
            val sample = calculateInSampleSize(bounds.outWidth, reqWidth)
            val opts = BitmapFactory.Options().apply { inSampleSize = sample }
            resolver.openInputStream(uri)?.use { input ->
                BitmapFactory.decodeStream(input, null, opts)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun decodeVideoFrame(context: Context, uriString: String, reqWidth: Int): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            val uri = MediaFileHelper.readableUri(context, uriString)
            retriever.setDataSource(context, uri)
            val frame = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                retriever.getScaledFrameAtTime(
                    0L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                    reqWidth,
                    reqWidth
                )
            } else {
                retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            }
            frame?.let { bitmap ->
                if (bitmap.width <= reqWidth) bitmap else {
                    val targetHeight = (bitmap.height.toFloat() / bitmap.width * reqWidth)
                        .toInt()
                        .coerceAtLeast(1)
                    Bitmap.createScaledBitmap(bitmap, reqWidth, targetHeight, true).also {
                        bitmap.recycle()
                    }
                }
            }
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    private fun calculateInSampleSize(width: Int, reqWidth: Int): Int {
        var inSampleSize = 1
        if (width > reqWidth && reqWidth > 0) {
            var half = width / 2
            while (half / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return min(inSampleSize, 16)
    }
}
