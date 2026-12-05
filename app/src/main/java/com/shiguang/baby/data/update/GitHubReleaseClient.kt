package com.shiguang.baby.data.update

import com.shiguang.baby.domain.update.UpdateException
import com.shiguang.baby.domain.update.UpdatePolicy
import com.shiguang.baby.domain.update.UpdateRelease
import okhttp3.Request
import okhttp3.Response
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal data class CheckedRelease(val release: UpdateRelease, val checkedAt: Long)

internal class GitHubReleaseClient(
    private val store: ReleaseMetadataStore,
    private val http: UpdateHttp = UpdateHttp(),
    private val clock: () -> Long = System::currentTimeMillis
) {
    private var last: CheckedRelease? = null

    suspend fun latest(): CheckedRelease {
        val now = clock()
        last?.takeIf { now - it.checkedAt in 0..59_999 }?.let { return it }
        // 公开 Release 附件不依赖 REST API 配额，旧的 API 退避不能阻止这一请求。
        val manifest = fetchLatestManifest(now)
        if (manifest != null) {
            val release = parseManifest(manifest.json)
            store.saveManifestCache(manifest)
            return CheckedRelease(release, now).also { last = it }
        }
        return latestFromApi(now).also { last = it }
    }

    private suspend fun fetchLatestManifest(now: Long): ReleaseCache? {
        val cached = runCatching { store.manifestCache() }.getOrNull()
        val request = Request.Builder().url(UpdateSource.LATEST_MANIFEST)
            .header("Accept", "application/json")
            .apply { cached?.etag?.let { header("If-None-Match", it) } }.build()
        return try {
            http.request(request) { response ->
                when (response.code) {
                    304 -> cached?.copy(fetchedAt = now) ?: throw UpdateException("更新清单缓存失效，请重新检查")
                    200 -> ReleaseCache(response.readLimited(65536), response.header("ETag"), now)
                    else -> null // 入口不可用时才允许 API 兼容回退；无效的 200 清单不能回退。
                }
            }
        } catch (_: IOException) { null }
    }

    private fun parseManifest(text: String): UpdateRelease = try {
        val json = JSONObject(text)
        if (json.requiredLong("schemaVersion") != 1L) throw UpdateException("当前版本不支持此更新清单，请查看发布页")
        if (json.requiredText("packageName", 200) != "com.shiguang.baby") throw UpdateException("更新清单不属于拾光")
        val version = json.requiredText("versionName", 100)
        if (UpdatePolicy.normalizedVersion(version) != version) throw UpdateException("更新清单的版本格式不正确")
        val tag = "v$version"
        val assetName = "shiguang-v$version-release.apk"
        if (json.requiredText("assetName", 200) != assetName) throw UpdateException("发布清单的 APK 名称不正确")
        UpdateRelease(
            releaseId = null, tag = tag, versionName = version,
            versionCode = json.requiredLong("versionCode"), minSdk = json.requiredLong("minSdk", 10000).toInt(),
            notes = (json.opt("notes") as? String).orEmpty().take(16000)
                .ifBlank { "请前往发布页查看本版本的更新说明。" },
            publishedAt = (json.opt("publishedAt") as? String).orEmpty().take(100),
            pageUrl = UpdateSource.pageUrl("${UpdateSource.RELEASES_PAGE}/tag/$tag", tag),
            assetId = null, assetName = assetName,
            downloadUrl = UpdateSource.assetUrl("${UpdateSource.RELEASES_PAGE}/download/$tag/$assetName", tag, assetName),
            size = json.requiredLong("size", UpdatePolicy.MAX_APK_BYTES),
            sha256 = UpdatePolicy.sha256(json.requiredText("sha256", 64))
        )
    } catch (_: JSONException) { throw UpdateException("更新清单格式不正确，请查看发布页") }

    private suspend fun latestFromApi(now: Long): CheckedRelease {
        if (store.blockedUntil() > now) {
            throw UpdateException("更新清单暂时无法访问，GitHub API 仍在限流等待期，请稍后重试或查看发布页")
        }
        val cached = runCatching { store.cache() }.getOrNull()
        val request = Request.Builder().url(UpdateSource.LATEST_API)
            .header("Accept", "application/vnd.github+json")
            .header("X-GitHub-Api-Version", UpdateSource.API_VERSION)
            .apply { cached?.etag?.let { header("If-None-Match", it) } }.build()
        val cache = http.request(request) { response ->
            when (response.code) {
                304 -> cached?.copy(fetchedAt = now) ?: throw UpdateException("更新缓存失效，请重新检查")
                200 -> ReleaseCache(response.readLimited(1024 * 1024), response.header("ETag"), now)
                else -> fail(response, api = true)
            }
        }
        val release = parseRelease(JSONObject(cache.json))
        store.saveCache(cache)
        return CheckedRelease(release, now)
    }

    private suspend fun parseRelease(json: JSONObject): UpdateRelease {
        if (json.opt("draft") != false || json.opt("prerelease") != false) {
            throw UpdateException("暂未找到可用的正式版本")
        }
        val releaseId = json.requiredLong("id")
        val tag = json.requiredText("tag_name", 100)
        val version = UpdatePolicy.normalizedVersion(tag)
        val page = UpdateSource.pageUrl(json.requiredText("html_url", 2048), tag)
        val array = json.getJSONArray("assets")
        if (array.length() > 1000) throw UpdateException("发布附件过多，无法确定更新包")
        val assets = (0 until array.length()).map { array.getJSONObject(it) }
        val manifests = assets.filter { it.optString("name") == "update.json" }
        if (manifests.size > 1) throw UpdateException("发布清单不唯一，请查看发布页")
        // 只有已核实的历史发布允许没有清单，新发布遗漏清单必须显式报错。
        if (manifests.isEmpty() && !(releaseId == 455387304L && tag == "v1.0.25")) {
            throw UpdateException("新版本缺少 update.json 更新清单，请查看发布页")
        }
        val manifest = manifests.singleOrNull()?.let {
            requireUploaded(it)
            val size = it.requiredLong("size", 65536)
            val text = fetchAsset(it, tag, 65536)
            if (text.toByteArray(Charsets.UTF_8).size.toLong() != size) throw UpdateException("更新清单下载不完整")
            JSONObject(text).also { data ->
                if (data.requiredLong("schemaVersion") != 1L) throw UpdateException("当前版本不支持此更新清单，请查看发布页")
                if (data.requiredText("packageName", 200) != "com.shiguang.baby" ||
                    data.requiredText("versionName", 100) != version
                ) throw UpdateException("发布清单的应用或版本不一致")
            }
        }
        val expectedName = "shiguang-v$version-release.apk"
        if (manifest != null && manifest.requiredText("assetName", 200) != expectedName) {
            throw UpdateException("发布清单的 APK 名称不正确")
        }
        val apks = assets.filter { it.optString("name").endsWith(".apk", ignoreCase = true) }
        val apk = apks.singleOrNull()?.takeIf { it.optString("name") == expectedName }
            ?: throw UpdateException("未找到唯一的正式 APK，请查看发布页")
        requireUploaded(apk)
        val size = apk.requiredLong("size", UpdatePolicy.MAX_APK_BYTES)
        if (manifest != null && manifest.requiredLong("size", UpdatePolicy.MAX_APK_BYTES) != size) {
            throw UpdateException("清单与 APK 大小不一致")
        }
        val digest = apk.opt("digest").takeIf { it != null && it != JSONObject.NULL }?.let {
            if (it !is String || !it.startsWith("sha256:")) throw UpdateException("发布附件的摘要格式不支持")
            UpdatePolicy.sha256(it.removePrefix("sha256:"))
        }
        val hash = manifest?.let { UpdatePolicy.sha256(it.requiredText("sha256", 64)) } ?: digest ?: run {
            val checksum = assets.singleOrNull { it.optString("name") == "$expectedName.sha256" }
                ?: throw UpdateException("发布包缺少完整性校验信息，请查看发布页")
            requireUploaded(checksum)
            checksum.requiredLong("size", 4096)
            val line = fetchAsset(checksum, tag, 4096).trim()
            val match = Regex("^([a-fA-F0-9]{64})[ \\t]+\\*?${Regex.escape(expectedName)}$").matchEntire(line)
                ?: throw UpdateException("APK 校验文件格式不正确")
            UpdatePolicy.sha256(match.groupValues[1])
        }
        if (digest != null && digest != hash) throw UpdateException("清单与 GitHub 文件摘要不一致")
        return UpdateRelease(
            releaseId, tag, version,
            manifest?.requiredLong("versionCode"), manifest?.requiredLong("minSdk", 10000)?.toInt(),
            (json.opt("body") as? String).orEmpty().take(16000),
            json.optString("published_at").take(100), page, apk.requiredLong("id"), expectedName,
            UpdateSource.assetUrl(apk.requiredText("browser_download_url", 2048), tag, expectedName), size, hash
        )
    }

    private suspend fun fetchAsset(asset: JSONObject, tag: String, limit: Int): String {
        val url = UpdateSource.assetUrl(asset.requiredText("browser_download_url", 2048), tag, asset.requiredText("name", 200))
        return http.request(Request.Builder().url(url).build()) {
            if (it.code != 200) fail(it)
            it.readLimited(limit)
        }
    }

    private fun requireUploaded(asset: JSONObject) {
        if (asset.optString("state") != "uploaded") throw UpdateException("发布附件尚未就绪，请稍后重试")
    }

    private suspend fun fail(response: Response, api: Boolean = false): Nothing {
        if (response.code == 403 || response.code == 429) {
            val body = response.readLimited(65536)
            val rateLimited = response.code == 429 || response.header("Retry-After") != null ||
                response.header("X-RateLimit-Remaining") == "0" || body.contains("rate limit", ignoreCase = true)
            if (rateLimited) {
                val now = clock()
                val retryAfter = response.header("Retry-After")?.let { value ->
                    value.toLongOrNull()?.coerceIn(0, 86400)?.let { now + it * 1000 }
                        ?: runCatching { ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() }.getOrNull()
                }
                val reset = response.header("X-RateLimit-Reset")?.toLongOrNull()?.takeIf { it in 1..Long.MAX_VALUE / 1000 }?.times(1000)
                if (api) store.blockUntil(maxOf(now + 60_000, retryAfter ?: 0, reset ?: 0).coerceAtMost(now + 86_400_000))
                throw UpdateException("GitHub 请求过于频繁，请稍后重试或查看发布页")
            }
            throw UpdateException("GitHub 暂不允许访问此发布资源，请查看发布页")
        }
        throw UpdateException(when (response.code) {
            404 -> "未找到可访问的正式版本，请查看发布页"
            else -> "GitHub 服务暂时不可用（${response.code}），请稍后重试"
        })
    }
}
