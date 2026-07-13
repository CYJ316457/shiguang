package com.shiguang.baby.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.shiguang.baby.R
import com.shiguang.baby.domain.model.MediaType

@DrawableRes
fun mediaIconRes(mediaType: MediaType): Int = when (mediaType) {
    MediaType.PHOTO -> R.drawable.ic_media_photo
    MediaType.VIDEO -> R.drawable.ic_media_video
    MediaType.AUDIO -> R.drawable.ic_media_audio
}

@Composable
fun MediaTypeIcon(
    mediaType: MediaType,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    Image(
        painter = painterResource(mediaIconRes(mediaType)),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}

@Composable
fun MediaIcon(
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
    contentDescription: String? = null
) {
    Image(
        painter = painterResource(iconRes),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}
