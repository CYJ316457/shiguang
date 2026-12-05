package com.shiguang.baby.data.update

import com.shiguang.baby.BuildConfig
import com.shiguang.baby.domain.update.UpdateException
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object UpdateSource {
    private const val OWNER = "CYJ316457"
    private const val REPOSITORY = "shiguang"
    private const val PATH = "/$OWNER/$REPOSITORY/releases"
    const val RELEASES_PAGE = "https://github.com$PATH"
    const val LATEST_MANIFEST = "$RELEASES_PAGE/latest/download/update.json"
    const val LATEST_API = "https://api.github.com/repos/$OWNER/$REPOSITORY/releases/latest"
    const val API_VERSION = "2026-03-10"
    val userAgent: String get() = "ShiGuang/${BuildConfig.VERSION_NAME}"

    fun assetUrl(value: String, tag: String, name: String): String {
        val url = secureUrl(value)
        if (url.host != "github.com" || url.pathSegments != listOf(
                OWNER, REPOSITORY, "releases", "download", tag, name
            ) || url.query != null
        ) throw UpdateException("安装包地址不属于拾光发布仓库")
        return url.toString()
    }

    fun pageUrl(value: String, tag: String): String {
        val url = secureUrl(value)
        if (url.host != "github.com" || url.pathSegments != listOf(
                OWNER, REPOSITORY, "releases", "tag", tag
            ) || url.query != null
        ) throw UpdateException("发布页面地址不正确")
        return url.toString()
    }

    fun allowedRedirect(url: HttpUrl): Boolean = url.isHttps && url.port == 443 &&
        url.username.isEmpty() && url.password.isEmpty() && url.fragment == null &&
        url.host in setOf("github.com", "release-assets.githubusercontent.com", "objects.githubusercontent.com")

    private fun secureUrl(value: String): HttpUrl {
        val url = value.toHttpUrlOrNull() ?: throw UpdateException("发布地址格式不正确")
        if (!url.isHttps || url.port != 443 || url.username.isNotEmpty() ||
            url.password.isNotEmpty() || url.fragment != null
        ) throw UpdateException("发布地址必须使用安全连接")
        return url
    }
}
