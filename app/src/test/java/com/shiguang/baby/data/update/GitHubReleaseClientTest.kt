package com.shiguang.baby.data.update

import com.shiguang.baby.domain.update.UpdateException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONObject
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GitHubReleaseClientTest {
    private val manifestUrl = "https://github.com/CYJ316457/shiguang/releases/latest/download/update.json"
    private val taggedManifestUrl = "https://github.com/CYJ316457/shiguang/releases/download/v1.0.49/update.json"
    private val apkUrl = "https://github.com/CYJ316457/shiguang/releases/download/v1.0.49/shiguang-v1.0.49-release.apk"
    private val hash = "a".repeat(64)
    private var now = 1_800_000_000_000L

    @Test
    fun `API 已限流也能通过公开清单检查更新`() = runBlocking {
        val store = MemoryStore().apply { blocked = now + 3_600_000 }
        val calls = mutableListOf<String>()
        val client = client(store) { request ->
            calls += request.url.toString()
            response(request, 200, manifest().toString())
        }

        val result = client.latest()

        assertEquals(listOf(manifestUrl), calls)
        assertEquals("1.0.49", result.release.versionName)
        assertEquals(50L, result.release.versionCode)
        assertEquals(26, result.release.minSdk)
        assertEquals(apkUrl, result.release.downloadUrl)
        assertEquals(hash, result.release.sha256)
        assertNull(result.release.releaseId)
        assertNull(result.release.assetId)
        assertEquals(now, result.checkedAt)
    }

    @Test
    fun `旧清单缺少说明与日期仍可用`() = runBlocking {
        val result = client { response(it, 200, manifest().toString()) }.latest()
        assertTrue(result.release.notes.isNotBlank())
        assertEquals("", result.release.publishedAt)
    }

    @Test
    fun `清单说明和日期用于展示`() = runBlocking {
        val data = manifest().put("notes", "修复更新检查限流").put("publishedAt", "2026-12-05T12:00:00Z")
        val result = client { response(it, 200, data.toString()) }.latest()
        assertEquals("修复更新检查限流", result.release.notes)
        assertEquals("2026-12-05T12:00:00Z", result.release.publishedAt)
    }

    @Test
    fun `成功结果六十秒内复用且到期重新检查`() = runBlocking {
        var calls = 0
        val client = client { calls++; response(it, 200, manifest().toString()) }
        val first = client.latest()
        now += 59_999
        assertEquals(first, client.latest())
        assertEquals(1, calls)
        now++
        assertEquals(now, client.latest().checkedAt)
        assertEquals(2, calls)
    }

    @Test
    fun `公开清单与 API 的 ETag 缓存独立`() = runBlocking {
        val store = MemoryStore().apply {
            api = ReleaseCache("{}", "api-etag", now - 120_000)
            public = ReleaseCache(manifest().toString(), "manifest-etag", now - 120_000)
        }
        val client = client(store) { request ->
            assertEquals(manifestUrl, request.url.toString())
            assertEquals("manifest-etag", request.header("If-None-Match"))
            response(request, 304)
        }
        assertEquals("1.0.49", client.latest().release.versionName)
        assertEquals(now, store.public?.fetchedAt)
        assertEquals("api-etag", store.api?.etag)
    }

    @Test
    fun `公开清单的 ETag 可跨客户端实例复用`() = runBlocking {
        val store = MemoryStore()
        client(store) { response(it, 200, manifest().toString(), "ETag" to "saved-etag") }.latest()
        now += 60_000
        val result = client(store) {
            assertEquals("saved-etag", it.header("If-None-Match"))
            response(it, 304)
        }.latest()
        assertEquals("1.0.49", result.release.versionName)
        assertEquals(now, result.checkedAt)
    }

    @Test
    fun `没有缓存却返回 304 时明确失败`() = runBlocking {
        assertFailsWith<UpdateException> {
            client { response(it, 304) }.latest()
        }
        Unit
    }

    @Test
    fun `跟随官方重定向时保留清单条件请求`() = runBlocking {
        val store = MemoryStore().apply { public = ReleaseCache(manifest().toString(), "etag", now - 60_000) }
        val urls = mutableListOf<String>()
        val cdnUrl = "https://release-assets.githubusercontent.com/test/update.json"
        val client = client(store) { request ->
            urls += request.url.toString()
            assertEquals("etag", request.header("If-None-Match"))
            when (request.url.toString()) {
                manifestUrl -> response(request, 302, "", "Location" to taggedManifestUrl)
                taggedManifestUrl -> response(request, 302, "", "Location" to cdnUrl)
                cdnUrl -> response(request, 304)
                else -> error("意外请求")
            }
        }
        assertEquals("1.0.49", client.latest().release.versionName)
        assertEquals(listOf(manifestUrl, taggedManifestUrl, cdnUrl), urls)
    }

    @Test
    fun `清单入口不存在时兼容历史正式 Release`() = runBlocking {
        val calls = mutableListOf<String>()
        val client = client { request ->
            calls += request.url.toString()
            if (request.url.toString() == manifestUrl) response(request, 404)
            else response(request, 200, legacyRelease().toString())
        }
        assertEquals("1.0.25", client.latest().release.versionName)
        assertEquals(listOf(manifestUrl, UpdateSource.LATEST_API), calls)
    }

    @Test
    fun `公开清单网络失败时可回退 API`() = runBlocking {
        val client = client { request ->
            if (request.url.toString() == manifestUrl) throw IOException("network")
            response(request, 200, legacyRelease().toString())
        }
        assertEquals("1.0.25", client.latest().release.versionName)
    }

    @Test
    fun `API 回退仍验证新版本的固定附件和清单`() = runBlocking {
        val release = modernRelease()
        val calls = mutableListOf<String>()
        val client = client { request ->
            calls += request.url.toString()
            when (request.url.toString()) {
                manifestUrl -> response(request, 503)
                UpdateSource.LATEST_API -> response(request, 200, release.toString())
                taggedManifestUrl -> response(request, 200, manifest().toString())
                else -> error("意外请求")
            }
        }
        val result = client.latest().release
        assertEquals(470306745L, result.releaseId)
        assertEquals(1234L, result.assetId)
        assertEquals(50L, result.versionCode)
        assertEquals(apkUrl, result.downloadUrl)
        assertEquals(listOf(manifestUrl, UpdateSource.LATEST_API, taggedManifestUrl), calls)
    }

    @Test
    fun `API 回退也不能接受新版本缺少清单或摘要冲突`() = runBlocking {
        val withoutManifest = modernRelease().apply { getJSONArray("assets").remove(1) }
        val mismatchedDigest = modernRelease().apply {
            getJSONArray("assets").getJSONObject(0).put("digest", "sha256:${"b".repeat(64)}")
        }
        for (data in listOf(withoutManifest, mismatchedDigest)) {
            assertFailsWith<UpdateException> {
                client {
                    when (it.url.toString()) {
                        manifestUrl -> response(it, 503)
                        UpdateSource.LATEST_API -> response(it, 200, data.toString())
                        else -> response(it, 200, manifest().toString())
                    }
                }.latest()
            }
        }
    }

    @Test
    fun `取消清单请求时不回退 API`() = runBlocking {
        var calls = 0
        assertFailsWith<CancellationException> {
            client {
                calls++
                throw CancellationException("cancelled")
            }.latest()
        }
        assertEquals(1, calls)
    }

    @Test
    fun `API 的 RetryAfter 退避仍然有效且最长一天`() = runBlocking {
        for ((retryAfter, delay) in listOf("120" to 120_000L, "999999" to 86_400_000L)) {
            val store = MemoryStore()
            assertFailsWith<UpdateException> {
                client(store) {
                    if (it.url.toString() == manifestUrl) response(it, 503)
                    else response(it, 429, "", "Retry-After" to retryAfter)
                }.latest()
            }
            assertEquals(now + delay, store.blocked)
        }
    }

    @Test
    fun `API 回退限流后下一次仍先尝试公开清单`() = runBlocking {
        val store = MemoryStore()
        var publicAvailable = false
        var apiCalls = 0
        val client = client(store) { request ->
            if (request.url.toString() == manifestUrl) {
                response(request, if (publicAvailable) 200 else 503, manifest().toString())
            } else {
                apiCalls++
                response(request, 403, "rate limit exceeded", "X-RateLimit-Remaining" to "0",
                    "X-RateLimit-Reset" to "${(now + 3_600_000) / 1000}")
            }
        }
        assertFailsWith<UpdateException> { client.latest() }
        assertEquals(now + 3_600_000, store.blocked)
        publicAvailable = true
        assertEquals("1.0.49", client.latest().release.versionName)
        assertEquals(1, apiCalls)
    }

    @Test
    fun `清单不可用且 API 仍在等待期时不重复请求 API`() = runBlocking {
        val store = MemoryStore().apply { blocked = now + 60_000 }
        val calls = mutableListOf<String>()
        val client = client(store) {
            calls += it.url.toString()
            response(it, 503)
        }
        assertFailsWith<UpdateException> { client.latest() }
        assertEquals(listOf(manifestUrl), calls)
    }

    @Test
    fun `公开清单请求失败不能将旧缓存显示为本次成功`() = runBlocking {
        val store = MemoryStore().apply {
            public = ReleaseCache(manifest().toString(), "etag", now - 3_600_000)
            blocked = now + 60_000
        }
        assertFailsWith<UpdateException> { client(store) { response(it, 503) }.latest() }
        assertEquals(now - 3_600_000, store.public?.fetchedAt)
    }

    @Test
    fun `无效清单失败关闭且不会回退以掩盖错误`() = runBlocking {
        val invalid = listOf(
            manifest().put("schemaVersion", 2),
            manifest().put("packageName", "other.app"),
            manifest().put("versionName", "../1.0.49"),
            manifest().put("versionName", "v1.0.49"),
            manifest().put("versionCode", 0),
            manifest().put("versionCode", "50"),
            manifest().put("minSdk", 0),
            manifest().put("assetName", "other.apk"),
            manifest().put("size", 0),
            manifest().put("size", 1_073_741_825L),
            manifest().put("sha256", "bad"),
            manifest().apply { remove("versionCode") }
        ).map(JSONObject::toString) + listOf("not json", "[]")

        for (body in invalid) {
            var calls = 0
            assertFailsWith<UpdateException>(body) {
                client { request ->
                    calls++
                    assertEquals(manifestUrl, request.url.toString())
                    response(request, 200, body)
                }.latest()
            }
            assertEquals(1, calls)
        }
    }

    @Test
    fun `公开清单不能指定第三方 APK 下载源`() = runBlocking {
        val body = manifest().put("downloadUrl", "https://evil.example/app.apk")
        val result = client { response(it, 200, body.toString()) }.latest()
        assertEquals(apkUrl, result.release.downloadUrl)
    }

    @Test
    fun `超限清单不接受也不回退`() = runBlocking {
        var calls = 0
        assertFailsWith<UpdateException> {
            client { calls++; response(it, 200, " ".repeat(65_537)) }.latest()
        }
        assertEquals(1, calls)
    }

    @Test
    fun `非法重定向不会请求目标或回退 API`() = runBlocking {
        for (url in listOf("http://github.com/test", "https://evil.example/update.json", "https://github.com:444/test")) {
            var calls = 0
            assertFailsWith<UpdateException> {
                client { calls++; response(it, 302, "", "Location" to url) }.latest()
            }
            assertEquals(1, calls)
        }
    }

    private fun manifest() = JSONObject()
        .put("schemaVersion", 1).put("packageName", "com.shiguang.baby")
        .put("versionName", "1.0.49").put("versionCode", 50).put("minSdk", 26)
        .put("assetName", "shiguang-v1.0.49-release.apk").put("size", 24_454_037)
        .put("sha256", hash)

    private fun legacyRelease() = JSONObject("""
        {"id":455387304,"tag_name":"v1.0.25","draft":false,"prerelease":false,
         "html_url":"https://github.com/CYJ316457/shiguang/releases/tag/v1.0.25",
         "body":"历史版本","assets":[{"id":1234,"state":"uploaded",
         "name":"shiguang-v1.0.25-release.apk","size":100,
         "digest":"sha256:$hash",
         "browser_download_url":"https://github.com/CYJ316457/shiguang/releases/download/v1.0.25/shiguang-v1.0.25-release.apk"}]}
    """.trimIndent())

    private fun modernRelease(): JSONObject = legacyRelease().apply {
        put("id", 470306745).put("tag_name", "v1.0.49")
            .put("html_url", "https://github.com/CYJ316457/shiguang/releases/tag/v1.0.49")
        getJSONArray("assets").apply {
            getJSONObject(0).put("name", "shiguang-v1.0.49-release.apk")
                .put("size", 24_454_037).put("browser_download_url", apkUrl)
            put(JSONObject().put("id", 5678).put("name", "update.json").put("state", "uploaded")
                .put("size", manifest().toString().toByteArray(Charsets.UTF_8).size)
                .put("browser_download_url", taggedManifestUrl))
        }
    }

    private fun client(
        store: MemoryStore = MemoryStore(),
        respond: (Request) -> Response
    ): GitHubReleaseClient {
        val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .addInterceptor { respond(it.request()) }.build()
        return GitHubReleaseClient(store, UpdateHttp(client = http), clock = { now })
    }

    private fun response(request: Request, code: Int, body: String = "", vararg headers: Pair<String, String>): Response =
        Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("test")
            .body(body.toResponseBody()).apply { headers.forEach { (name, value) -> header(name, value) } }.build()

    private class MemoryStore : ReleaseMetadataStore {
        var api: ReleaseCache? = null
        var public: ReleaseCache? = null
        var blocked = 0L
        override fun cache() = api
        override fun saveCache(cache: ReleaseCache) { api = cache }
        override fun manifestCache() = public
        override fun saveManifestCache(cache: ReleaseCache) { public = cache }
        override fun blockedUntil() = blocked
        override fun blockUntil(until: Long) { blocked = until }
    }
}
