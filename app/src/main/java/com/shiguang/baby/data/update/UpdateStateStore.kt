package com.shiguang.baby.data.update

import android.content.Context
import android.util.AtomicFile
import com.shiguang.baby.domain.update.UpdateException
import com.shiguang.baby.domain.update.UpdatePolicy
import com.shiguang.baby.domain.update.UpdateRelease
import org.json.JSONObject
import java.io.File

internal data class StoredUpdate(val release: UpdateRelease, val ready: Boolean, val savedAt: Long)

internal class UpdateStateStore(context: Context) : ReleaseMetadataStore {
    val directory = File(context.filesDir, "updates")
    private val stateDirectory = File(context.filesDir, "update-state")

    fun file(release: UpdateRelease): File = File(directory, release.fileName)
    fun partial(release: UpdateRelease): File = File(directory, "${release.fileName}.part")

    override fun cache(): ReleaseCache? = read("release.json")?.let {
        ReleaseCache(it.requiredText("json", 1024 * 1024), it.optString("etag").takeIf(String::isNotBlank), it.requiredLong("fetchedAt"))
    }

    override fun saveCache(cache: ReleaseCache) = write("release.json", JSONObject()
        .put("json", cache.json).put("etag", cache.etag).put("fetchedAt", cache.fetchedAt))

    override fun manifestCache(): ReleaseCache? = read("manifest.json")?.let {
        ReleaseCache(it.requiredText("json", 65536), it.optString("etag").takeIf(String::isNotBlank), it.requiredLong("fetchedAt"))
    }

    override fun saveManifestCache(cache: ReleaseCache) = write("manifest.json", JSONObject()
        .put("json", cache.json).put("etag", cache.etag).put("fetchedAt", cache.fetchedAt))

    override fun blockedUntil(): Long = read("rate-limit.json")?.optLong("until", 0L) ?: 0L
    override fun blockUntil(until: Long) = write("rate-limit.json", JSONObject().put("until", until))

    fun readTask(): StoredUpdate? = runCatching {
        read("task.json")?.let {
            StoredUpdate(decodeRelease(it.getJSONObject("release")), it.getBoolean("ready"), it.requiredLong("savedAt"))
        }
    }.getOrNull()

    fun saveTask(release: UpdateRelease, ready: Boolean, savedAt: Long = System.currentTimeMillis()) = write(
        "task.json", JSONObject().put("release", encodeRelease(release)).put("ready", ready).put("savedAt", savedAt)
    )

    fun clearTask() = AtomicFile(File(stateDirectory, "task.json")).delete()

    /** 只清理本功能生成的文件，绝不遍历媒体目录。 */
    fun cleanFiles(keep: String? = null) {
        directory.listFiles()?.filter {
            it.isFile && it.name != keep && updateFilePattern.matches(it.name)
        }?.forEach { it.delete() }
    }

    private fun read(name: String): JSONObject? {
        val atomic = AtomicFile(File(stateDirectory, name))
        return try {
            atomic.openRead().use { input ->
                val bytes = input.readBytesLimited(2 * 1024 * 1024)
                JSONObject(bytes.toString(Charsets.UTF_8))
            }
        } catch (_: Exception) { null }
    }

    private fun write(name: String, json: JSONObject) {
        if (!stateDirectory.isDirectory && !stateDirectory.mkdirs()) throw UpdateException("无法保存更新记录，请检查可用空间")
        val atomic = AtomicFile(File(stateDirectory, name))
        val output = atomic.startWrite()
        try {
            output.write(json.toString().toByteArray(Charsets.UTF_8))
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
    }
}

internal val updateFilePattern = Regex("^(?:[0-9]+-[0-9]+|[a-f0-9]{64})\\.apk(?:\\.part)?$")

internal fun encodeRelease(release: UpdateRelease): JSONObject = JSONObject().apply {
    put("releaseId", release.releaseId); put("tag", release.tag); put("versionName", release.versionName)
    put("versionCode", release.versionCode); put("minSdk", release.minSdk); put("notes", release.notes)
    put("publishedAt", release.publishedAt); put("pageUrl", release.pageUrl); put("assetId", release.assetId)
    put("assetName", release.assetName); put("downloadUrl", release.downloadUrl); put("size", release.size)
    put("sha256", release.sha256)
}

internal fun decodeRelease(json: JSONObject): UpdateRelease {
    val tag = json.requiredText("tag", 100)
    val version = UpdatePolicy.normalizedVersion(tag)
    val name = json.requiredText("assetName", 200)
    if (name != "shiguang-v$version-release.apk" || json.requiredText("versionName", 100) != version) {
        throw UpdateException("更新记录不完整，请重新检查更新")
    }
    val releaseId = if (json.has("releaseId")) json.requiredLong("releaseId") else null
    val assetId = if (json.has("assetId")) json.requiredLong("assetId") else null
    if ((releaseId == null) != (assetId == null)) throw UpdateException("更新记录不完整，请重新检查更新")
    return UpdateRelease(
        releaseId = releaseId, tag = tag, versionName = version,
        versionCode = if (json.has("versionCode")) json.requiredLong("versionCode") else null,
        minSdk = if (json.has("minSdk")) json.requiredLong("minSdk", 10000).toInt() else null,
        notes = json.optString("notes").take(16000), publishedAt = json.optString("publishedAt").take(100),
        pageUrl = UpdateSource.pageUrl(json.requiredText("pageUrl", 2048), tag),
        assetId = assetId, assetName = name,
        downloadUrl = UpdateSource.assetUrl(json.requiredText("downloadUrl", 2048), tag, name),
        size = json.requiredLong("size", UpdatePolicy.MAX_APK_BYTES),
        sha256 = UpdatePolicy.sha256(json.requiredText("sha256", 64))
    )
}

internal fun JSONObject.requiredText(key: String, max: Int): String {
    val value = opt(key) as? String
    if (value.isNullOrBlank() || value.length > max) throw UpdateException("发布信息中的 $key 不正确")
    return value
}

internal fun JSONObject.requiredLong(key: String, max: Long = Long.MAX_VALUE): Long {
    val value = opt(key)
    val number = if (value is Number) value.toString().toLongOrNull() else null
    if (number == null || number <= 0 || number > max) throw UpdateException("发布信息中的 $key 不正确")
    return number
}

private fun java.io.InputStream.readBytesLimited(max: Int): ByteArray {
    val output = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer)
        if (count < 0) return output.toByteArray()
        if (output.size() + count > max) throw UpdateException("更新记录过大，请重新检查更新")
        output.write(buffer, 0, count)
    }
}
