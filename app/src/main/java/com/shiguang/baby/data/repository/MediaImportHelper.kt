package com.shiguang.baby.data.repository

import android.content.Context
import android.net.Uri
import com.shiguang.baby.domain.model.MediaType
import com.shiguang.baby.ui.upload.CapturedMedia

/**
 * 统一把 URI 变成可入库的 [CapturedMedia]：
 * 校验大小 → 复制到内部存储（如需）→ 解析拍摄时间/时长 → 识别动态照片内嵌视频。
 */
object MediaImportHelper {

    const val MAX_BATCH_ITEMS = 50

    sealed class PrepareResult {
        data class Success(val media: CapturedMedia) : PrepareResult()
        data class Failure(val message: String) : PrepareResult()
    }

    fun prepareFromUri(
        context: Context,
        sourceUri: Uri,
        defaultMime: String = "image/jpeg",
        defaultTakenAt: Long = System.currentTimeMillis(),
        alreadyInternal: Boolean = false,
        durationOverrideMs: Long? = null
    ): PrepareResult {
        val displayName = MediaFileHelper.getDisplayName(context, sourceUri)
        val mimeType = MediaFileHelper.resolveMimeType(
            reportedMime = MediaFileHelper.getMimeType(context, sourceUri),
            displayName = displayName,
            defaultMime = defaultMime
        )
        val mediaType = MediaFileHelper.mediaTypeFromMime(mimeType)
        val extension = MediaFileHelper.getExtension(mimeType, displayName)
        val fileSize = MediaFileHelper.getFileSize(context, sourceUri)

        val max = MediaFileHelper.maxBytesFor(mediaType)
        if (fileSize > max) {
            return PrepareResult.Failure(
                "文件过大，请选择不超过 ${MediaFileHelper.maxBytesLabel(mediaType)} 的文件"
            )
        }

        val finalUri = if (alreadyInternal) {
            sourceUri
        } else {
            MediaFileHelper.copyToInternalStorage(context, sourceUri, extension)
        }
        if (finalUri == null) {
            return PrepareResult.Failure("保存媒体失败，请重试")
        }

        val taken = MediaFileHelper.resolveTakenAt(context, sourceUri, defaultTakenAt)
        if (taken.takenAt > System.currentTimeMillis() + 60_000) {
            if (!alreadyInternal) {
                MediaFileHelper.deleteInternalUri(context, finalUri.toString())
            }
            return PrepareResult.Failure("拍摄时间不能是未来时间")
        }

        val durationMs = durationOverrideMs
            ?: MediaFileHelper.resolveDurationMs(context, sourceUri, mediaType)

        // 动态照片：解析内嵌短视频的字节区间（仅照片；JPEG/HEIC 由 MotionPhotoParser 内部分派）
        val motion = if (mediaType == MediaType.PHOTO) {
            MediaFileHelper.resolveFile(context, finalUri)?.let { file ->
                runCatching { MotionPhotoParser.parse(file, mimeType) }.getOrNull()
            }
        } else null

        return PrepareResult.Success(
            CapturedMedia(
                uri = finalUri.toString(),
                mediaType = mediaType,
                takenAt = taken.takenAt,
                mimeType = mimeType,
                fileSize = if (fileSize > 0) fileSize else MediaFileHelper.getFileSize(context, finalUri),
                durationMs = durationMs,
                timeSource = taken.timeSource,
                thumbnailUri = MediaThumbnailHelper.create(context, finalUri, mediaType),
                motionVideoOffset = motion?.offset,
                motionVideoLength = motion?.length
            )
        )
    }
}
