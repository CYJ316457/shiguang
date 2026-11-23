package com.shiguang.baby.ui.settings

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import com.shiguang.baby.R

/**
 * 可爱手绘风格宝宝头像预选（Agnes 生成，内置 drawable）。
 */
object AvatarPresets {
    val drawableIds: List<Int> = listOf(
        R.drawable.avatar_preset_01,
        R.drawable.avatar_preset_02,
        R.drawable.avatar_preset_03,
        R.drawable.avatar_preset_04,
        R.drawable.avatar_preset_05,
        R.drawable.avatar_preset_06,
        R.drawable.avatar_preset_07,
        R.drawable.avatar_preset_08,
        R.drawable.avatar_preset_09,
        R.drawable.avatar_preset_10
    )

    fun toResourceUri(context: Context, resId: Int): String {
        return Uri.Builder()
            .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
            .authority(context.packageName)
            .appendPath(context.resources.getResourceTypeName(resId))
            .appendPath(context.resources.getResourceEntryName(resId))
            .build()
            .toString()
    }

    fun matchesPreset(uri: String?, resId: Int, context: Context): Boolean {
        if (uri.isNullOrBlank()) return false
        val preset = toResourceUri(context, resId)
        if (uri == preset) return true
        // 兼容 android.resource://pkg/id 形式
        val idForm = "android.resource://${context.packageName}/$resId"
        return uri == idForm || uri.endsWith("/${context.resources.getResourceEntryName(resId)}")
    }

    fun isPreset(uri: String?, context: Context): Boolean {
        if (uri.isNullOrBlank()) return false
        return drawableIds.any { matchesPreset(uri, it, context) }
    }
}
