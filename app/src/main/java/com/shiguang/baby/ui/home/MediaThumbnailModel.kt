package com.shiguang.baby.ui.home

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import coil.size.Precision
import coil.size.Scale
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType

/**
 * 返回媒体预览模型。视频统一取首帧，照片沿用原图/已有缩略图。
 * [sizePx] 限制解码尺寸，避免列表滚动时按原图分辨率解码导致卡顿。
 */
fun mediaThumbnailModel(
    context: Context,
    mediaItem: MediaItem,
    sizePx: Int = 720
): ImageRequest {
    val source = MediaFileHelper.readableUri(
        context,
        mediaItem.thumbnailUri ?: mediaItem.uri
    )
    val builder = ImageRequest.Builder(context)
        .data(source)
        .size(sizePx)
        .scale(Scale.FILL)
        .precision(Precision.INEXACT)
        .crossfade(false)
        // 缓存键必须含数据源标识：换媒体后 id 不变而 uri 变，仅以 id 作键会命中旧缓存
        .memoryCacheKey("${mediaItem.id}_${source}_$sizePx")
        .diskCacheKey("${mediaItem.id}_${source}_$sizePx")

    return if (
        mediaItem.mediaType == MediaType.VIDEO &&
        MediaFileHelper.isVideoSource(context, source.toString())
    ) {
        builder.videoFrameMillis(0).build()
    } else {
        builder.build()
    }
}

/** Compose 侧按显示高度换算解码边长，并 remember 避免重组时重建请求。 */
@Composable
fun rememberMediaThumbnailModel(
    mediaItem: MediaItem,
    displayHeight: Dp,
    widthMultiplier: Float = 1.6f
): ImageRequest {
    val context = LocalContext.current
    val density = LocalDensity.current
    val sizePx = with(density) {
        (displayHeight.toPx() * widthMultiplier)
            .toInt()
            .coerceIn(160, 1080)
    }
    return remember(mediaItem.id, mediaItem.uri, mediaItem.thumbnailUri, mediaItem.mediaType, sizePx) {
        mediaThumbnailModel(context, mediaItem, sizePx)
    }
}
