package com.shiguang.baby.data.baidu

import kotlinx.coroutines.delay
import java.io.IOException
import java.net.UnknownHostException

internal class BaiduDnsResolutionException(
    host: String,
    cause: UnknownHostException
) : IOException("无法解析百度网盘上传地址 $host，请检查网络或 DNS 设置后重试", cause)

internal object BaiduDnsRetry {
    private val retryDelaysMs = longArrayOf(500L, 1500L, 3000L)

    suspend fun <T> execute(
        host: String,
        sleeper: suspend (Long) -> Unit = { delay(it) },
        onRetry: (attempt: Int, maxAttempts: Int, error: UnknownHostException) -> Unit =
            { _, _, _ -> },
        operation: suspend () -> T
    ): T {
        val maxAttempts = retryDelaysMs.size + 1
        for (attempt in 1..maxAttempts) {
            try {
                return operation()
            } catch (error: Exception) {
                val dnsError = error.findUnknownHost() ?: throw error
                if (attempt == maxAttempts) {
                    throw BaiduDnsResolutionException(host, dnsError)
                }
                onRetry(attempt, maxAttempts, dnsError)
                sleeper(retryDelaysMs[attempt - 1])
            }
        }
        error("unreachable")
    }

    private fun Throwable.findUnknownHost(): UnknownHostException? {
        var current: Throwable? = this
        while (current != null) {
            if (current is UnknownHostException) return current
            current = current.cause
        }
        return null
    }
}
