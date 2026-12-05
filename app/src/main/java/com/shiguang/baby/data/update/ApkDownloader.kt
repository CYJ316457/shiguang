package com.shiguang.baby.data.update

import com.shiguang.baby.domain.update.UpdateException
import com.shiguang.baby.domain.update.UpdateRelease
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

internal class ApkDownloader {
    private val http = UpdateHttp(download = true)

    suspend fun download(release: UpdateRelease, file: File, progress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val directory = file.parentFile ?: throw UpdateException("更新目录不可用")
        if (!directory.isDirectory && !directory.mkdirs()) throw UpdateException("无法创建更新目录")
        if (directory.usableSpace < release.size + 16L * 1024 * 1024) throw UpdateException("可用空间不足，请清理空间后重试")
        val url = UpdateSource.assetUrl(release.downloadUrl, release.tag, release.assetName)
        try {
            http.request(Request.Builder().url(url).header("Accept-Encoding", "identity").build()) { response ->
                if (response.code != 200) throw UpdateException("下载失败（${response.code}），请重新检查更新")
                val body = response.body ?: throw UpdateException("安装包响应为空")
                if (body.contentLength() >= 0 && body.contentLength() != release.size) {
                    throw UpdateException("安装包大小与发布信息不一致，请重新检查更新")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var received = 0L
                var lastProgress = 0L
                body.byteStream().use { input ->
                    FileOutputStream(file).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val count = input.read(buffer)
                            if (count < 0) break
                            received += count
                            if (received > release.size) throw UpdateException("安装包超过预期大小，已停止下载")
                            output.write(buffer, 0, count)
                            digest.update(buffer, 0, count)
                            val now = System.nanoTime()
                            if (now - lastProgress >= 200_000_000L) {
                                progress(received)
                                lastProgress = now
                            }
                        }
                        output.fd.sync()
                    }
                }
                coroutineContext.ensureActive()
                if (received != release.size) throw UpdateException("安装包下载不完整，请重新下载")
                if (digest.digest().hex() != release.sha256) throw UpdateException("安装包校验失败，请重新下载")
                progress(received)
            }
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }
}

internal fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }
