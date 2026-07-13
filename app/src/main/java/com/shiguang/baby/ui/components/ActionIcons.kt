package com.shiguang.baby.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.shiguang.baby.R

object ActionIcons {
    @DrawableRes val settings = R.drawable.ic_action_settings
    @DrawableRes val add = R.drawable.ic_action_add
    @DrawableRes val filter = R.drawable.ic_action_filter
    @DrawableRes val calendar = R.drawable.ic_action_calendar
    @DrawableRes val density = R.drawable.ic_action_density
    @DrawableRes val share = R.drawable.ic_action_share
    @DrawableRes val more = R.drawable.ic_action_more
    @DrawableRes val close = R.drawable.ic_action_close
    @DrawableRes val selectAll = R.drawable.ic_action_select_all
    @DrawableRes val delete = R.drawable.ic_action_delete
    @DrawableRes val play = R.drawable.ic_action_play
}

@Composable
fun ActionIcon(
    @DrawableRes iconRes: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier
) {
    Image(
        painter = painterResource(iconRes),
        contentDescription = contentDescription,
        modifier = modifier,
        contentScale = ContentScale.Fit
    )
}
