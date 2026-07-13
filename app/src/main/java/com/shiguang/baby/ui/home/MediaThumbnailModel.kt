package com.shiguang.baby.ui.home

import android.content.Context
import android.net.Uri
import coil.request.ImageRequest
import coil.request.videoFrameMillis
import com.shiguang.baby.data.repository.MediaFileHelper
import com.shiguang.baby.domain.model.MediaItem
import com.shiguang.baby.domain.model.MediaType

/**
 * 返回媒体预览模型。视频统一取首帧，照片沿用原图/已有缩略图。
 */
fun mediaThumbnailModel(context: Context, mediaItem: MediaItem): Any {
    val source = MediaFileHelper.readableUri(
        context,
        mediaItem.thumbnailUri ?: mediaItem.uri
    )
    return if (
        mediaItem.mediaType == MediaType.VIDEO &&
        MediaFileHelper.isVideoSource(context, source.toString())
    ) {
        ImageRequest.Builder(context)
            .data(source)
            .videoFrameMillis(0)
            .build()
    } else {
        source
    }
}
