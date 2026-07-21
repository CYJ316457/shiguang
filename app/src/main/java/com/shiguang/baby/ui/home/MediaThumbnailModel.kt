package com.shiguang.baby.ui.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.size.Precision
import coil.request.videoFrameMillis
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType

/**
 * 返回带有固定解码尺寸和稳定缓存键的媒体预览请求。
 */
fun mediaThumbnailModel(context: Context, mediaItem: MediaItem): Any {
    val source = MediaFileHelper.readableUri(
        context,
        mediaItem.thumbnailUri ?: mediaItem.uri
    )
    return ImageRequest.Builder(context)
        .data(source)
        .size(640, 640)
        .precision(Precision.INEXACT)
        .memoryCacheKey("media-thumbnail:${source}")
        .diskCacheKey("media-thumbnail:${source}")
        .memoryCachePolicy(CachePolicy.ENABLED)
        .diskCachePolicy(CachePolicy.ENABLED)
        .apply {
            if (
        mediaItem.mediaType == MediaType.VIDEO &&
                mediaItem.thumbnailUri == null &&
        MediaFileHelper.isVideoSource(context, source.toString())
    ) {
                videoFrameMillis(0)
            }
        }
        .build()
}
@Composable
fun rememberMediaThumbnailModel(mediaItem: MediaItem): Any {
    val context = LocalContext.current
    return remember(context, mediaItem.uri, mediaItem.thumbnailUri, mediaItem.mediaType) {
        mediaThumbnailModel(context, mediaItem)
    }
}
