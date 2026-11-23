package com.shiguang.baby.ui.settings

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.exifinterface.media.ExifInterface
import com.shiguang.baby.data.repository.MediaFileHelper
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object AvatarCropProcessor {
    const val OUTPUT_SIZE = 512
    private const val MAX_DECODE_EDGE = 2048

    fun loadForCropping(context: Context, sourceUri: Uri): Bitmap? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            decodeWithImageDecoder(context, sourceUri)
        } else {
            decodeWithBitmapFactory(context, sourceUri)
        }
    }.getOrNull()

    fun saveCropped(context: Context, source: Bitmap, region: AvatarCropRegion): String? =
        runCatching {
            if (source.isRecycled) return null
            val maxSide = min(source.width, source.height)
            val side = region.size.roundToInt().coerceIn(1, maxSide)
            val left = region.left.roundToInt().coerceIn(0, source.width - side)
            val top = region.top.roundToInt().coerceIn(0, source.height - side)

            val output = Bitmap.createBitmap(OUTPUT_SIZE, OUTPUT_SIZE, Bitmap.Config.ARGB_8888)
            try {
                val canvas = Canvas(output)
                canvas.drawColor(Color.WHITE)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                canvas.drawBitmap(
                    source,
                    Rect(left, top, left + side, top + side),
                    Rect(0, 0, OUTPUT_SIZE, OUTPUT_SIZE),
                    paint
                )

                val file = MediaFileHelper.createCaptureFile(context, "SHIGUANG_AVATAR", ".jpg")
                val compressed = FileOutputStream(file).use { stream ->
                    if (!output.compress(Bitmap.CompressFormat.JPEG, 92, stream)) {
                        false
                    } else {
                        true
                    }
                }
                if (!compressed) {
                    file.delete()
                    return null
                }
                MediaFileHelper.toFileProviderUri(context, file).toString()
            } finally {
                output.recycle()
            }
        }.getOrNull()

    @RequiresApi(Build.VERSION_CODES.P)
    private fun decodeWithImageDecoder(context: Context, sourceUri: Uri): Bitmap? {
        val source = ImageDecoder.createSource(context.contentResolver, sourceUri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
            val width = info.size.width
            val height = info.size.height
            val longest = max(width, height)
            if (width > 0 && height > 0 && longest > MAX_DECODE_EDGE) {
                val scale = MAX_DECODE_EDGE.toFloat() / longest
                decoder.setTargetSize(
                    max(1, (width * scale).roundToInt()),
                    max(1, (height * scale).roundToInt())
                )
            }
        }
    }

    private fun decodeWithBitmapFactory(context: Context, sourceUri: Uri): Bitmap? {
        val resolver = context.contentResolver
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, bounds)
        } ?: return null
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sampleSize = 1
        while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > MAX_DECODE_EDGE) {
            sampleSize *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val decoded = resolver.openInputStream(sourceUri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null
        return applyExifOrientation(decoded, readExifOrientation(context, sourceUri))
    }

    private fun readExifOrientation(context: Context, sourceUri: Uri): Int = runCatching {
        context.contentResolver.openInputStream(sourceUri)?.use { stream ->
            ExifInterface(stream).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        } ?: ExifInterface.ORIENTATION_NORMAL
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.setRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.setRotate(-90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            .also { rotated ->
                if (rotated !== bitmap) bitmap.recycle()
            }
    }
}
