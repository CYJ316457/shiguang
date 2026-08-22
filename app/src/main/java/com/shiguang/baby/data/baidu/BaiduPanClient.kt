package com.shiguang.baby.data.baidu

import android.util.Log
import com.shiguang.baby.domain.sync.REMOTE_FILES
import com.shiguang.baby.domain.sync.REMOTE_LATEST
import com.shiguang.baby.domain.sync.REMOTE_ROOT
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

class BaiduPanClient(
    private val auth: BaiduAuthRepository,
    private val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()
) {
    suspend fun ensureAppFolders() = withContext(Dispatchers.IO) {
        ensureDir(REMOTE_ROOT)
        ensureDir(REMOTE_LATEST)
        ensureDir(REMOTE_FILES)
    }

    private suspend fun ensureDir(path: String) {
        val token = auth.getValidAccessToken()
        val url = "https://pan.baidu.com/rest/2.0/xpan/file?method=create&access_token=$token"
        val body = ("path=" + enc(path) + "&isdir=1&rtype=1")
            .toRequestBody("application/x-www-form-urlencoded".toMediaType())
        val req = Request.Builder().url(url).post(body).build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            val errno = runCatching { JSONObject(text).optInt("errno", -1) }.getOrDefault(-1)
            // -8 = 文件或目录已存在，视为幂等成功
            if (!resp.isSuccessful || (errno != 0 && errno != -8)) {
                throw IOException("创建网盘目录失败($path): HTTP ${resp.code} errno=$errno")
            }
        }
    }

    data class RemoteFile(
        val fsId: Long,
        val path: String,
        val serverFilename: String,
        val size: Long,
        val isDir: Boolean,
        val md5: String?
    )

    suspend fun listDir(dir: String): List<RemoteFile> = withContext(Dispatchers.IO) {
        val token = auth.getValidAccessToken()
        val url = "https://pan.baidu.com/rest/2.0/xpan/file?method=list" +
            "&access_token=$token&dir=" + enc(dir) + "&order=name&start=0&limit=1000&web=web"
        val req = Request.Builder().url(url).get().build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@withContext emptyList()
            val o = JSONObject(text)
            if (o.optInt("errno", 0) != 0) return@withContext emptyList()
            val arr = o.optJSONArray("list") ?: return@withContext emptyList()
            val out = mutableListOf<RemoteFile>()
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                out += RemoteFile(
                    fsId = e.optLong("fs_id"),
                    path = e.optString("path"),
                    serverFilename = e.optString("server_filename"),
                    size = e.optLong("size"),
                    isDir = e.optInt("isdir") == 1,
                    md5 = e.optString("md5", null).takeIf { !it.isNullOrBlank() }
                )
            }
            out
        }
    }

    /** 删除远端文件（网盘绝对路径）。远端已不存在的条目视为成功（幂等）。 */
    suspend fun deleteFiles(remotePaths: List<String>): Boolean = withContext(Dispatchers.IO) {
        if (remotePaths.isEmpty()) return@withContext true
        val token = auth.getValidAccessToken()
        val url = "https://pan.baidu.com/rest/2.0/xpan/file?method=filemanager&opera=delete&access_token=$token"
        val body = ("filelist=" + enc(JSONArray(remotePaths).toString()) + "&async=0")
            .toRequestBody("application/x-www-form-urlencoded".toMediaType())
        val req = Request.Builder().url(url).post(body).build()
        http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@withContext false
            runCatching {
                val errno = JSONObject(text).optInt("errno", -1)
                if (errno != 0 && errno != 12 && errno != -9) {
                    Log.w(TAG, "delete errno=$errno paths=$remotePaths")
                }
                errno == 0 || errno == 12 || errno == -9
            }.getOrDefault(false)
        }
    }

    suspend fun downloadText(remotePath: String): String? = withContext(Dispatchers.IO) {
        val tmp = File.createTempFile("sg_dl_", ".json")
        try {
            val ok = downloadToFile(remotePath, tmp)
            if (!ok || !tmp.exists() || tmp.length() == 0L) null else tmp.readText(Charsets.UTF_8)
        } finally {
            tmp.delete()
        }
    }

    suspend fun downloadToFile(remotePath: String, dest: File): Boolean = withContext(Dispatchers.IO) {
        val token = auth.getValidAccessToken()
        val parent = remotePath.substringBeforeLast('/')
        val name = remotePath.substringAfterLast('/')
        val files = listDir(parent)
        val target = files.firstOrNull { it.serverFilename == name || it.path == remotePath }
            ?: return@withContext false
        val fsids = "[" + target.fsId + "]"
        val metaUrl = "https://pan.baidu.com/rest/2.0/xpan/multimedia?method=filemetas" +
            "&access_token=$token&fsids=$fsids&dlink=1"
        val req = Request.Builder().url(metaUrl).get()
            .header("User-Agent", "pan.baidu.com")
            .build()
        val dlink = http.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) return@withContext false
            val o = JSONObject(text)
            val list = o.optJSONArray("list") ?: return@withContext false
            if (list.length() == 0) return@withContext false
            list.getJSONObject(0).optString("dlink")
        }
        if (dlink.isNullOrBlank()) return@withContext false
        val dl = if (dlink.contains("access_token=")) dlink else dlink + "&access_token=" + token
        val dlReq = Request.Builder().url(dl).get()
            .header("User-Agent", "pan.baidu.com")
            .build()
        http.newCall(dlReq).execute().use { resp ->
            if (!resp.isSuccessful) return@withContext false
            dest.parentFile?.mkdirs()
            resp.body?.byteStream()?.use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            } ?: return@withContext false
            // dlink 出错时可能 HTTP 200 + JSON 错误体；用目录元数据 size 校验内容完整性
            val ok = dest.exists() && dest.length() > 0 &&
                (target.size <= 0L || dest.length() == target.size)
            if (!ok) dest.delete()
            ok
        }
    }

    suspend fun uploadText(remotePath: String, content: String): Boolean = withContext(Dispatchers.IO) {
        val tmp = File.createTempFile("sg_up_", ".json")
        try {
            tmp.writeText(content, Charsets.UTF_8)
            uploadFile(remotePath, tmp)
        } finally {
            tmp.delete()
        }
    }

    suspend fun uploadFile(remotePath: String, file: File): Boolean = withContext(Dispatchers.IO) {
        if (!file.exists() || file.length() <= 0) return@withContext false
        val token = auth.getValidAccessToken()
        val size = file.length()
        val blockSize = 4 * 1024 * 1024
        val blockList = BaiduUploadChunks.read(file, blockSize)
            .map(::md5Hex)
            .toList()
        if (blockList.isEmpty()) return@withContext false

        val preUrl = "https://pan.baidu.com/rest/2.0/xpan/file?method=precreate&access_token=$token"
        val blockJson = blockList.joinToString(prefix = "[\"", separator = "\",\"", postfix = "\"]")
        val preBody = ("path=" + enc(remotePath) + "&size=$size&isdir=0&autoinit=1&rtype=3" +
            "&block_list=$blockJson")
            .toRequestBody("application/x-www-form-urlencoded".toMediaType())
        val preReq = Request.Builder().url(preUrl).post(preBody).build()
        val pair = http.newCall(preReq).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) throw Exception("precreate 失败 HTTP ${resp.code}")
            val o = JSONObject(text)
            val errno = o.optInt("errno", -1)
            if (errno != 0 && errno != -8) {
                throw Exception("precreate errno=$errno " + o.optString("show_msg"))
            }
            o.optString("uploadid") to o.optInt("return_type", 0)
        }
        val uploadId = pair.first
        val returnType = pair.second
        if (returnType == 2) return@withContext true
        if (uploadId.isBlank()) throw Exception("precreate 无 uploadid")

        var uploadedParts = 0
        for (bytes in BaiduUploadChunks.read(file, blockSize)) {
            if (uploadedParts >= blockList.size || md5Hex(bytes) != blockList[uploadedParts]) {
                throw Exception("文件在上传过程中已变化")
            }
            val upUrl = "https://d.pcs.baidu.com/rest/2.0/pcs/superfile2?method=upload" +
                "&access_token=$token&type=tmpfile&path=" + enc(remotePath) +
                "&uploadid=" + enc(uploadId) + "&partseq=$uploadedParts"
            val partBody = MultipartBody.Builder().setType(MultipartBody.FORM)
                .addFormDataPart(
                    "file",
                    "blob",
                    bytes.toRequestBody("application/octet-stream".toMediaType())
                )
                .build()
            val upReq = Request.Builder().url(upUrl).post(partBody).build()
            val response = try {
                BaiduDnsRetry.execute(
                    host = upReq.url.host,
                    onRetry = { attempt, maxAttempts, error ->
                        Log.w(
                            TAG,
                            "百度分片上传域名解析失败，准备重试：part=$uploadedParts " +
                                "attempt=$attempt/$maxAttempts host=${upReq.url.host}",
                            error
                        )
                    }
                ) {
                    http.newCall(upReq).execute()
                }
            } catch (error: BaiduDnsResolutionException) {
                Log.e(
                    TAG,
                    "百度分片上传域名解析持续失败：part=$uploadedParts host=${upReq.url.host}",
                    error
                )
                throw error
            }
            response.use { resp ->
                if (!resp.isSuccessful) throw Exception("分片上传失败 HTTP ${resp.code}")
            }
            uploadedParts++
        }
        if (uploadedParts != blockList.size) {
            throw Exception("文件在上传过程中已变化")
        }

        val createUrl = "https://pan.baidu.com/rest/2.0/xpan/file?method=create&access_token=$token"
        val createBody = ("path=" + enc(remotePath) + "&size=$size&isdir=0&rtype=3" +
            "&uploadid=" + enc(uploadId) + "&block_list=$blockJson")
            .toRequestBody("application/x-www-form-urlencoded".toMediaType())
        val createReq = Request.Builder().url(createUrl).post(createBody).build()
        http.newCall(createReq).execute().use { resp ->
            if (!resp.isSuccessful) throw Exception("create 失败 HTTP ${resp.code}")
            val o = JSONObject(resp.body?.string().orEmpty())
            val errno = o.optInt("errno", -1)
            if (errno != 0 && errno != -8) {
                throw Exception("create errno=$errno " + o.optString("show_msg"))
            }
            true
        }
    }

    private fun enc(s: String): String = java.net.URLEncoder.encode(s, "UTF-8")

    private fun md5Hex(bytes: ByteArray): String {
        val d = MessageDigest.getInstance("MD5")
        d.update(bytes)
        return d.digest().joinToString("") { "%02x".format(it) }
    }

    private companion object {
        const val TAG = "BaiduPanClient"
    }
}
