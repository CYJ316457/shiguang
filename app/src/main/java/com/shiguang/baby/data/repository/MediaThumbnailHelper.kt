package com.shiguang.baby.data.repository

import android.content.Context
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.shiguang.baby.domain.model.MediaType
import java.io.InputStream
import java.security.MessageDigest
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class ThumbnailSize(val width: Int, val height: Int)

object ThumbnailDimensions {
    const val MAX_EDGE_PX = 640

    fun scaleToMaxEdge(width: Int, height: Int, maxEdge: Int = MAX_EDGE_PX): ThumbnailSize {
        require(width > 0 && height > 0)
        val scale = min(1f, maxEdge.toFloat() / max(width, height))
        return ThumbnailSize((width * scale).roundToInt(), (height * scale).roundToInt())
    }
}

object ContentHasher {
    fun md5(input: InputStream): String = input.use { stream ->
        val digest = MessageDigest.getInstance("MD5")
        val buffer = ByteArray(8_192)
        while (true) {
            val count = stream.read(buffer)
            if (count <= 0) break
            digest.update(buffer, 0, count)
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }
}

object MediaThumbnailHelper {
    fun create(context: Context, uri: Uri, mediaType: MediaType): String? = runCatching {
        when (mediaType) {
            MediaType.PHOTO -> decodePhoto(context, uri)
            MediaType.VIDEO -> extractVideoFrame(context, uri)
            MediaType.AUDIO -> null
        }?.let { bitmap ->
            try {
                MediaFileHelper.writeJpegThumbnail(context, bitmap)
            } finally {
                bitmap.recycle()
            }
        }
    }.getOrNull()

    fun createVideoFrame(
        context: Context,
        uri: Uri,
        maxEdgePx: Int = ThumbnailDimensions.MAX_EDGE_PX
    ): Bitmap? = runCatching {
        extractVideoFrame(context, uri, maxEdgePx)
    }.getOrNull()

    private fun decodePhoto(context: Context, uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val sample = generateSequence(1) { it * 2 }
            .takeWhile { max(bounds.outWidth / it, bounds.outHeight / it) > ThumbnailDimensions.MAX_EDGE_PX }
            .last()
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) } ?: return null
        return scale(decoded)
    }

    private fun extractVideoFrame(
        context: Context,
        uri: Uri,
        maxEdgePx: Int = ThumbnailDimensions.MAX_EDGE_PX
    ): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            if (Build.VERSION.SDK_INT >= 27) {
                // 直接按目标尺寸取帧，避免原始分辨率帧的峰值内存
                val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()
                val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()
                if (w != null && h != null && w > 0 && h > 0) {
                    val size = ThumbnailDimensions.scaleToMaxEdge(w, h, maxEdgePx)
                    retriever.getScaledFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size.width, size.height)
                } else {
                    retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                        ?.let { scale(it, maxEdgePx) }
                }
            } else {
                retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    ?.let { scale(it, maxEdgePx) }
            }
        } finally {
            retriever.release()
        }
    }

    private fun scale(bitmap: Bitmap, maxEdgePx: Int = ThumbnailDimensions.MAX_EDGE_PX): Bitmap {
        val size = ThumbnailDimensions.scaleToMaxEdge(bitmap.width, bitmap.height, maxEdgePx)
        if (size.width == bitmap.width && size.height == bitmap.height) return bitmap
        return Bitmap.createScaledBitmap(bitmap, size.width, size.height, true).also { bitmap.recycle() }
    }
}
