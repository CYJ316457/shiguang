package com.shiguang.baby.data.repository

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.domain.model.TimeSource
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.ZoneOffset
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * 媒体文件管理 — 将外部 URI 的内容复制到 App 内部存储，
 * 避免 content URI 临时权限重启后失效的问题。
 */
object MediaFileHelper {

    const val MAX_PHOTO_BYTES = 50L * 1024 * 1024
    const val MAX_VIDEO_BYTES = 500L * 1024 * 1024
    const val MAX_AUDIO_BYTES = 100L * 1024 * 1024

    private val videoExtensions = setOf(
        ".mp4",
        ".m4v",
        ".3gp",
        ".webm",
        ".mov",
        ".mkv",
        ".mpeg",
        ".mpg",
        ".ts",
        ".avi",
        ".flv",
        ".ogv"
    )
    private val audioExtensions = setOf(".m4a", ".mp3", ".wav", ".ogg", ".aac")
    private val imageExtensions = setOf(".jpg", ".jpeg", ".png", ".webp", ".heic", ".heif")
    private val genericMimeTypes = setOf(
        "application/octet-stream",
        "binary/octet-stream",
        "application/binary",
        "application/x-unknown",
        "*/*"
    )

    private val extensionMimeTypes = mapOf(
        "jpg" to "image/jpeg",
        "jpeg" to "image/jpeg",
        "png" to "image/png",
        "webp" to "image/webp",
        "heic" to "image/heic",
        "heif" to "image/heif",
        "mp4" to "video/mp4",
        "m4v" to "video/mp4",
        "3gp" to "video/3gpp",
        "webm" to "video/webm",
        "mov" to "video/quicktime",
        "mkv" to "video/x-matroska",
        "mpeg" to "video/mpeg",
        "mpg" to "video/mpeg",
        "ts" to "video/mp2t",
        "avi" to "video/x-msvideo",
        "flv" to "video/x-flv",
        "ogv" to "video/ogg",
        "m4a" to "audio/mp4",
        "mp3" to "audio/mpeg",
        "wav" to "audio/wav",
        "ogg" to "audio/ogg",
        "aac" to "audio/aac"
    )

    fun createCaptureFile(context: Context, prefix: String, extension: String): File {
        val subDir = when {
            extension in videoExtensions -> "Movies"
            extension in audioExtensions -> "Music"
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

    fun writeJpegThumbnail(context: Context, bitmap: Bitmap): String? = try {
        val file = createCaptureFile(context, "SHIGUANG_THUMB", ".jpg")
        FileOutputStream(file).use { output ->
            if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 85, output)) return null
        }
        toFileProviderUri(context, file).toString()
    } catch (_: Exception) {
        null
    }

    /**
     * 将 URI 指向的媒体文件复制到 App 内部存储。
     * 失败返回 null（不再静默回退外部 URI）。
     */
    fun copyToInternalStorage(context: Context, sourceUri: Uri, extension: String = ".jpg"): Uri? {
        return try {
            val subDir = when {
                extension in videoExtensions -> "Movies"
                extension in audioExtensions -> "Music"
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

    fun getExtension(mimeType: String, displayName: String? = null): String {
        val normalizedMime = mimeType.substringBefore(';').trim().lowercase(Locale.ROOT)
        val originalExtension = displayName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase(Locale.ROOT)
            ?.takeIf { it.isNotBlank() }
            ?.let { ".$it" }
        return when {
            normalizedMime == "image/jpeg" || normalizedMime == "image/jpg" -> ".jpg"
            normalizedMime == "image/png" -> ".png"
            normalizedMime == "image/webp" -> ".webp"
            normalizedMime == "image/heic" -> ".heic"
            normalizedMime == "image/heif" -> ".heif"
            normalizedMime == "video/mp4" -> originalExtension?.takeIf { it == ".m4v" } ?: ".mp4"
            normalizedMime == "video/3gp" || normalizedMime == "video/3gpp" -> ".3gp"
            normalizedMime == "video/webm" -> ".webm"
            normalizedMime == "video/quicktime" -> ".mov"
            normalizedMime == "video/x-matroska" || normalizedMime == "video/matroska" -> ".mkv"
            normalizedMime == "video/mpeg" -> originalExtension?.takeIf { it == ".mpg" } ?: ".mpeg"
            normalizedMime == "video/mp2t" -> ".ts"
            normalizedMime == "video/x-msvideo" || normalizedMime == "video/avi" -> ".avi"
            normalizedMime == "video/x-flv" -> ".flv"
            normalizedMime == "video/ogg" -> ".ogv"
            normalizedMime == "audio/mp4" || normalizedMime == "audio/m4a" -> ".m4a"
            normalizedMime == "audio/mpeg" -> ".mp3"
            normalizedMime == "audio/wav" || normalizedMime == "audio/x-wav" -> ".wav"
            normalizedMime == "audio/ogg" -> ".ogg"
            normalizedMime == "audio/aac" -> ".aac"
            normalizedMime.startsWith("video/") ->
                originalExtension?.takeIf { it in videoExtensions } ?: ".mp4"
            normalizedMime.startsWith("audio/") ->
                originalExtension?.takeIf { it in audioExtensions } ?: ".m4a"
            normalizedMime.startsWith("image/") ->
                originalExtension?.takeIf { it in imageExtensions } ?: ".jpg"
            else -> ".jpg"
        }
    }

    fun getMimeType(context: Context, uri: Uri): String {
        return context.contentResolver.getType(uri).orEmpty()
    }

    fun getDisplayName(context: Context, uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (index >= 0) cursor.getString(index) else null
            } ?: uri.lastPathSegment
        } catch (_: Exception) {
            uri.lastPathSegment
        }
    }

    fun resolveMimeType(
        reportedMime: String?,
        displayName: String?,
        defaultMime: String
    ): String {
        val normalizedReported = reportedMime
            ?.substringBefore(';')
            ?.trim()
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        if (normalizedReported.isNotBlank() && normalizedReported !in genericMimeTypes) {
            return normalizedReported
        }

        val extension = displayName
            ?.substringAfterLast('.', missingDelimiterValue = "")
            ?.lowercase(Locale.ROOT)
            .orEmpty()
        return extensionMimeTypes[extension]
            ?: defaultMime.substringBefore(';').trim().lowercase(Locale.ROOT)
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

    fun maxBytesLabel(mediaType: MediaType): String = when (mediaType) {
        MediaType.PHOTO -> "50MB"
        MediaType.VIDEO -> "500MB"
        MediaType.AUDIO -> "100MB"
    }

    fun mediaTypeFromMime(mimeType: String): MediaType = when {
        mimeType.startsWith("video") -> MediaType.VIDEO
        mimeType.startsWith("audio") -> MediaType.AUDIO
        else -> MediaType.PHOTO
    }

    data class TakenAtResult(val takenAt: Long, val timeSource: TimeSource)

    private const val TAG = "MediaFileHelper"

    /**
     * 解析媒体拍摄时间，按可靠性递降：
     * 1) 直接读媒体内容本身（图片 EXIF DateTimeOriginal / 视音频 MediaMetadataRetriever DATE）
     *    —— 不依赖 picker provider 是否提供列，对 Photo Picker 返回的 URI 同样有效。
     * 2) MediaStore.DATE_TAKEN（仅对返回 MediaStore URI 的旧选择器有效）
     * 3) MediaStore.DATE_MODIFIED / 文件 lastModified
     * 4) 兜底为当前时间（记日志，便于定位“上传时间当拍摄时间”这类问题）
     */
    fun resolveTakenAt(
        context: Context,
        sourceUri: Uri,
        defaultTakenAt: Long = System.currentTimeMillis()
    ): TakenAtResult {
        val mime = context.contentResolver.getType(sourceUri).orEmpty()
            .substringBefore(';').trim().lowercase(Locale.ROOT)

        // 1) 直接从媒体内容本身解析拍摄时间
        //    合理性检查：某些厂商动态照片的 EXIF OFFSET_TIME 异常，可能解析出未来时间。
        //    此时跳过 EXIF 来源，继续尝试 MediaStore / 文件时间，避免阻断导入。
        val fromContent = resolveTakenFromContent(context, sourceUri, mime)
        if (fromContent != null && fromContent > 0 &&
            fromContent <= System.currentTimeMillis() + 60_000
        ) {
            return TakenAtResult(fromContent, TimeSource.EXIF)
        }
        if (fromContent != null && fromContent > 0) {
            Log.w(TAG, "EXIF/media time is in future ($fromContent), falling through to other sources")
        }

        // 2) MediaStore 列（对返回 MediaStore URI 的旧选择器有效）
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
        } catch (e: Exception) {
            Log.w(TAG, "MediaStore query failed for $sourceUri", e)
        }

        // 3) 文件修改时间（仅对本应用 fileprovider/file URI 有效）
        val file = resolveFile(context, sourceUri)
        if (file != null && file.exists() && file.lastModified() > 0) {
            return TakenAtResult(file.lastModified(), TimeSource.FILE)
        }

        // 4) 兜底：当前时间
        Log.w(TAG, "No taken time available for $sourceUri, falling back to NOW")
        return TakenAtResult(defaultTakenAt, TimeSource.NOW)
    }

    private fun resolveTakenFromContent(context: Context, uri: Uri, mime: String): Long? {
        return when {
            mime.startsWith("image/") -> readImageTakenAt(context, uri)
            mime.startsWith("video/") || mime.startsWith("audio/") -> readMediaTakenAt(context, uri)
            else -> readImageTakenAt(context, uri)
        }
    }

    /**
     * 图片：读 EXIF DateTimeOriginal（退到 DateTime），兼容时区偏移。
     * 不依赖 provider 提供的列，对 Photo Picker / DocumentsContract URI 同样有效。
     */
    private fun readImageTakenAt(context: Context, uri: Uri): Long? {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    ?: return null
                val tzRaw = exif.getAttribute(ExifInterface.TAG_OFFSET_TIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_OFFSET_TIME)
                parseExifDateTime(raw, tzRaw)
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * EXIF 时间解析。OFFSET_TIME 形如 "+08:00" / "-05:00" / "+0800"，
     * 注意 [TimeZone.getTimeZone] 只认时区 ID，传 "+08:00" 会静默返回 GMT（偏移 0），
     * 导致东八区下午拍摄的时间被算成次日。必须先经 [ZoneOffset] 转成偏移时区。
     */
    internal fun parseExifDateTime(raw: String, offsetRaw: String?): Long? {
        return try {
            val sdf = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.ROOT)
            val offset = offsetRaw?.trim()?.takeIf { it.isNotEmpty() }
            if (offset != null) {
                runCatching { sdf.timeZone = TimeZone.getTimeZone(ZoneOffset.of(offset)) }
            }
            sdf.parse(raw)?.time
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 视频/音频：MediaMetadataRetriever.METADATA_KEY_DATE，格式 yyyyMMddTHHmmss(.SSS)Z（UTC）。
     */
    private fun readMediaTakenAt(context: Context, uri: Uri): Long? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            val raw = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                ?: return null
            parseMediaDate(raw)
        } catch (_: Exception) {
            null
        } finally {
            try { retriever.release() } catch (_: Exception) {}
        }
    }

    private fun parseMediaDate(raw: String): Long? {
        val patterns = listOf(
            "yyyyMMdd'T'HHmmss.SSS'Z'",
            "yyyyMMdd'T'HHmmss'Z'"
        )
        for (pattern in patterns) {
            try {
                val sdf = SimpleDateFormat(pattern, Locale.ROOT)
                sdf.timeZone = TimeZone.getTimeZone("UTC")
                sdf.parse(raw)?.let { return it.time }
            } catch (_: Exception) {}
        }
        return null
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
