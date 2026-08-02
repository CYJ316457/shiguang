package com.shiguang.baby.data.baidu

import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs

class BaiduDnsRetryTest {

    @Test
    fun execute_retriesUnknownHostUntilOperationSucceeds() = runBlocking {
        var attempts = 0
        val waits = mutableListOf<Long>()

        val result = BaiduDnsRetry.execute(
            host = "d.pcs.baidu.com",
            sleeper = { waits += it }
        ) {
            attempts++
            if (attempts < 3) throw UnknownHostException("dns failed")
            "ok"
        }

        assertEquals("ok", result)
        assertEquals(3, attempts)
        assertEquals(listOf(500L, 1500L), waits)
    }

    @Test
    fun execute_throwsChineseExceptionAfterAllRetriesFail() = runBlocking {
        var attempts = 0
        val waits = mutableListOf<Long>()

        val error = assertFailsWith<BaiduDnsResolutionException> {
            BaiduDnsRetry.execute(
                host = "d.pcs.baidu.com",
                sleeper = { waits += it }
            ) {
                attempts++
                throw UnknownHostException("dns failed")
            }
        }

        assertEquals(4, attempts)
        assertEquals(listOf(500L, 1500L, 3000L), waits)
        assertEquals(
            "无法解析百度网盘上传地址 d.pcs.baidu.com，请检查网络或 DNS 设置后重试",
            error.message
        )
        assertIs<UnknownHostException>(error.cause)
    }

    @Test
    fun execute_doesNotRetryOtherIoErrors() = runBlocking {
        var attempts = 0
        val waits = mutableListOf<Long>()

        assertFailsWith<IOException> {
            BaiduDnsRetry.execute(
                host = "d.pcs.baidu.com",
                sleeper = { waits += it }
            ) {
                attempts++
                throw IOException("socket closed")
            }
        }

        assertEquals(1, attempts)
        assertEquals(emptyList(), waits)
    }
}
