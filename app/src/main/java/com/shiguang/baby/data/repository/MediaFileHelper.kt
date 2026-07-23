package com.shiguang.baby.data.repository

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimeSource
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 媒体文件管理 — 将外部 URI 的内容复制到 App 内部存储，
 * 避免 content URI 临时权限重启后失效的问题。
 */
object MediaFileHelper {

    const val MAX_PHOTO_BYTES = 20L * 1024 * 1024
    const val MAX_VIDEO_BYTES = 500L * 1024 * 1024
    const val MAX_AUDIO_BYTES = 100L * 1024 * 1024

    fun createCaptureFile(context: Context, prefix: String, extension: String): File {
        val subDir = when {
            extension in listOf(".mp4", ".3gp", ".webm") -> "Movies"
            extension in listOf(".m4a", ".mp3", ".wav", ".ogg") -> "Music"
            else -> "Pictures"
        }
        val dir = File(context.filesDir, subDir)
        if (!dir.exists()) dir.mkdirs()
        val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
        return File(dir, "${prefix}_${timeStamp}_${System.nanoTime()}$extension")
    }

    fun toFileProviderUri(context: Context, file: File): Uri {
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    /**
     * 将 URI 指向的媒体文件复制到 App 内部存储。
     * 失败返回 null（不再静默回退外部 URI）。
     */
    fun copyToInternalStorage(context: Context, sourceUri: Uri, extension: String = ".jpg"): Uri? {
        return try {
            val subDir = when {
                extension in listOf(".mp4", ".3gp", ".webm") -> "Movies"
                extension in listOf(".m4a", ".mp3", ".wav", ".ogg") -> "Music"
                else -> "Pictures"
            }
            val dir = File(context.filesDir, subDir)
            if (!dir.exists()) dir.mkdirs()

            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            val targetFile = File(dir, "SHIGUANG_${timeStamp}_${System.nanoTime()}$extension")

            val copied = context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
                true
            } ?: false

            if (copied && targetFile.exists() && targetFile.length() > 0) {
                toFileProviderUri(context, targetFile)
            } else {
                if (targetFile.exists()) targetFile.delete()
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun getExtension(mimeType: String): String {
        return when {
            mimeType.startsWith("image/jpeg") || mimeType == "image/jpg" -> ".jpg"
            mimeType.startsWith("image/png") -> ".png"
            mimeType.startsWith("image/webp") -> ".webp"
            mimeType.startsWith("video/mp4") -> ".mp4"
            mimeType.startsWith("video/3gp") -> ".3gp"
            mimeType.startsWith("video/webm") -> ".webm"
            mimeType.startsWith("audio/mp4") || mimeType.startsWith("audio/m4a") -> ".m4a"
            mimeType.startsWith("audio/mpeg") -> ".mp3"
            mimeType.startsWith("audio/wav") -> ".wav"
            mimeType.startsWith("audio/ogg") -> ".ogg"
            mimeType.startsWith("audio/aac") -> ".m4a"
            else -> ".jpg"
        }
    }

    fun getMimeType(context: Context, uri: Uri): String {
        return context.contentResolver.getType(uri) ?: "image/jpeg"
    }

    fun getFileSize(context: Context, uri: Uri): Long {
        val cursor = context.contentResolver.query(uri, null, null, null, null)
        val size = cursor?.use {
            if (it.moveToFirst()) {
                val idx = it.getColumnIndex(OpenableColumns.SIZE)
                if (idx >= 0) it.getLong(idx) else 0L
            } else 0L
        } ?: 0L
        if (size > 0) return size
        return resolveFile(context, uri)?.length() ?: 0L
    }

    fun maxBytesFor(mediaType: MediaType): Long = when (mediaType) {
        MediaType.PHOTO -> MAX_PHOTO_BYTES
        MediaType.VIDEO -> MAX_VIDEO_BYTES
        MediaType.AUDIO -> MAX_AUDIO_BYTES
    }

    fun mediaTypeFromMime(mimeType: String): MediaType = when {
        mimeType.startsWith("video") -> MediaType.VIDEO
        mimeType.startsWith("audio") -> MediaType.AUDIO
        else -> MediaType.PHOTO
    }

    data class TakenAtResult(val takenAt: Long, val timeSource: TimeSource)

    fun resolveTakenAt(
        context: Context,
        sourceUri: Uri,
        defaultTakenAt: Long = System.currentTimeMillis()
    ): TakenAtResult {
        try {
            context.contentResolver.query(sourceUri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val dateTakenIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_TAKEN)
                    if (dateTakenIdx >= 0) {
                        val v = c.getLong(dateTakenIdx)
                        if (v > 0) return TakenAtResult(v, TimeSource.EXIF)
                    }
                    val dateModifiedIdx = c.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                    if (dateModifiedIdx >= 0) {
                        val v = c.getLong(dateModifiedIdx)
                        if (v > 0) {
                            val ms = if (v < 10_000_000_000L) v * 1000 else v
                            return TakenAtResult(ms, TimeSource.FILE)
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }

        val file = resolveFile(context, sourceUri)
        if (file != null && file.exists() && file.lastModified() > 0) {
            return TakenAtResult(file.lastModified(), TimeSource.FILE)
        }
        return TakenAtResult(defaultTakenAt, TimeSource.NOW)
    }

    fun resolveDurationMs(context: Context, sourceUri: Uri, mediaType: MediaType): Long? {
        if (mediaType != MediaType.VIDEO && mediaType != MediaType.AUDIO) return null
        try {
            context.contentResolver.query(sourceUri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val durIdx = c.getColumnIndex(MediaStore.MediaColumns.DURATION)
                    if (durIdx >= 0) {
                        val v = c.getLong(durIdx)
                        if (v > 0) return v
                    }
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    fun deleteInternalUri(context: Context, uriString: String?) {
        if (uriString.isNullOrBlank()) return
        try {
            val uri = Uri.parse(uriString)
            val file = resolveFile(context, uri) ?: return
            val root = context.filesDir.absolutePath
            val cacheRoot = context.cacheDir.absolutePath
            val path = file.absolutePath
            if ((path.startsWith(root) || path.startsWith(cacheRoot)) && file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {
        }
    }

    /**
     * 删除拍照/录像/录音产生的内部文件。
     * 仅允许删除 filesDir 或 cacheDir 下的文件，避免误删外部 URI。
     */
    fun deleteCaptureUri(context: Context, uri: Uri?) {
        if (uri == null) return
        deleteInternalUri(context, uri.toString())
    }

    fun deleteCaptureUriString(context: Context, uriString: String?) {
        deleteInternalUri(context, uriString)
    }

    /**
     * 兼容早期测试数据写入的 /files/Pictures/... URI，统一回到当前 FileProvider 映射。
     */
    fun readableUri(context: Context, uriString: String): Uri {
        val uri = Uri.parse(uriString)
        if (uri.scheme != "content" || uri.authority != "${context.packageName}.fileprovider") {
            return uri
        }
        val path = uri.path?.trimStart('/') ?: return uri
        val relative = when {
            path.startsWith("files/Pictures/") -> path.removePrefix("files/")
            path.startsWith("files/Movies/") -> path.removePrefix("files/")
            path.startsWith("files/Music/") -> path.removePrefix("files/")
            else -> null
        } ?: return uri
        val file = File(context.filesDir, relative)
        return if (file.exists()) toFileProviderUri(context, file) else uri
    }

    fun isVideoSource(context: Context, uriString: String): Boolean {
        val uri = readableUri(context, uriString)
        val fileExtension = resolveFile(context, uri)
            ?.extension
            ?.lowercase(Locale.ROOT)
        if (fileExtension in listOf("mp4", "3gp", "webm", "mkv", "mov")) return true
        return context.contentResolver.getType(uri)?.startsWith("video/") == true
    }

    fun resolveFile(context: Context, uri: Uri): File? {
        return try {
            when (uri.scheme) {
                "file" -> uri.path?.let { File(it) }
                "content" -> {
                    val path = uri.path ?: return null
                    val segments = path.trimStart('/').split('/', limit = 2)
                    if (segments.size < 2) return null
                    val name = segments[0]
                    val relative = segments[1]
                    when (name) {
                        "pictures" -> File(context.filesDir, "Pictures/$relative")
                        "movies" -> File(context.filesDir, "Movies/$relative")
                        "music" -> File(context.filesDir, "Music/$relative")
                        // share = current FileProvider name; cache kept for legacy URIs
                        "share" -> File(context.cacheDir, "share/$relative")
                        "cache" -> File(context.cacheDir, relative)
                        else -> null
                    }
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }
}
