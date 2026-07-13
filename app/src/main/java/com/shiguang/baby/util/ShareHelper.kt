package com.shiguang.baby.util

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

object ShareHelper {

    fun shareUri(context: Context, uri: Uri, mimeType: String, title: String = "分享") {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType.ifBlank { "*/*" }
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, title))
    }

    fun shareUriString(context: Context, uriString: String, mimeType: String, title: String = "分享") {
        shareUri(context, Uri.parse(uriString), mimeType, title)
    }

    fun shareCacheFile(context: Context, file: File, mimeType: String = "image/png", title: String = "分享") {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        shareUri(context, uri, mimeType, title)
    }
}
