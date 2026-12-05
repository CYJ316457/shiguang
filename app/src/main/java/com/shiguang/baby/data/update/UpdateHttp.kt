package com.shiguang.baby.data.update

import com.shiguang.baby.domain.update.UpdateException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

/** 禁用自动跳转，逐跳检查下载来源；取消协程时也中止阻塞的 HTTP 读取。 */
internal class UpdateHttp(
    download: Boolean = false,
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(if (download) 15 else 10, TimeUnit.SECONDS)
        .readTimeout(if (download) 60 else 20, TimeUnit.SECONDS)
        .callTimeout(if (download) 0 else 20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .retryOnConnectionFailure(false)
        .build()
) {

    suspend fun <T> request(request: Request, consume: suspend (Response) -> T): T = withContext(Dispatchers.IO) {
        var next = request.newBuilder().header("User-Agent", UpdateSource.userAgent).build()
        var result: T? = null
        var complete = false
        for (hop in 0..5) {
            coroutineContext.ensureActive()
            var redirect: Request? = null
            execute(next) { response ->
                if (response.code in listOf(301, 302, 303, 307, 308)) {
                    val target = response.header("Location")?.let(next.url::resolve)
                    if (hop == 5 || target == null || !UpdateSource.allowedRedirect(target)) {
                        throw UpdateException("下载地址跳转异常，请查看发布页")
                    }
                    // 保留 ETag、响应格式和下载编码约定；不向重定向目标转发凭证。
                    redirect = Request.Builder().url(target).header("User-Agent", UpdateSource.userAgent)
                        .apply {
                            for (name in listOf("Accept", "If-None-Match", "Accept-Encoding")) {
                                next.header(name)?.let { header(name, it) }
                            }
                        }.build()
                } else {
                    result = consume(response)
                    complete = true
                }
            }
            if (complete) break
            next = redirect ?: throw UpdateException("下载地址跳转异常")
        }
        @Suppress("UNCHECKED_CAST")
        result as T
    }

    private suspend fun execute(request: Request, consume: suspend (Response) -> Unit) = coroutineScope {
        val call = client.newCall(request)
        val cancellation = launch(Dispatchers.Unconfined, start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { call.cancel() }
        }
        try {
            call.execute().use { consume(it) }
        } catch (error: IOException) {
            coroutineContext.ensureActive()
            throw error
        } finally {
            cancellation.cancel()
        }
    }
}

internal suspend fun Response.readLimited(limit: Int): String {
    val payload = body ?: throw UpdateException("服务器没有返回发布信息")
    if (payload.contentLength() > limit) throw UpdateException("发布信息超过允许大小")
    return payload.byteStream().use { input ->
        val output = ByteArrayOutputStream()
        val bytes = ByteArray(8192)
        while (true) {
            coroutineContext.ensureActive()
            val count = input.read(bytes)
            if (count < 0) break
            if (output.size() + count > limit) throw UpdateException("发布信息超过允许大小")
            output.write(bytes, 0, count)
        }
        output.toString(Charsets.UTF_8.name())
    }
}

internal fun updateError(error: Exception): String = when (error) {
    is CancellationException -> throw error
    is UpdateException -> error.message ?: "更新失败，请重试"
    is UnknownHostException -> "无法连接 GitHub，请检查网络后重试"
    is SocketTimeoutException -> "连接 GitHub 超时，请稍后重试"
    is IOException -> "网络或文件读写失败，请检查网络及可用空间后重试"
    else -> "更新信息或文件处理失败，请重试或查看发布页"
}
