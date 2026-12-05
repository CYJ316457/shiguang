package com.shiguang.baby.data.update

import com.shiguang.baby.domain.update.UpdateException
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class UpdateHttpTest {
    @Test
    fun `官方跨域跳转保留条件请求和下载编码且不转发凭证`() = runBlocking {
        var calls = 0
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            calls++
            if (calls == 2) {
                assertEquals("release-assets.githubusercontent.com", request.url.host)
                assertEquals("etag", request.header("If-None-Match"))
                assertEquals("application/json", request.header("Accept"))
                assertEquals("identity", request.header("Accept-Encoding"))
                assertNull(request.header("Authorization"))
                assertNull(request.header("Cookie"))
            }
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                .code(if (calls == 1) 302 else 200).message("test")
                .header("Location", "https://release-assets.githubusercontent.com/test/update.json")
                .body("ok".toResponseBody()).build()
        }.build()
        val request = Request.Builder().url(UpdateSource.LATEST_MANIFEST)
            .header("If-None-Match", "etag").header("Accept", "application/json")
            .header("Accept-Encoding", "identity").header("Authorization", "test-credential")
            .header("Cookie", "test-cookie").build()
        assertEquals("ok", UpdateHttp(client = transport).request(request) { it.readLimited(100) })
        assertEquals(2, calls)
    }

    @Test
    fun `循环重定向在固定跳数内停止`() = runBlocking {
        var calls = 0
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            calls++
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(302).message("test")
                .header("Location", UpdateSource.LATEST_MANIFEST).body("".toResponseBody()).build()
        }.build()
        assertFailsWith<UpdateException> {
            UpdateHttp(client = transport).request(Request.Builder().url(UpdateSource.LATEST_MANIFEST).build()) {
                it.readLimited(100)
            }
        }
        assertEquals(6, calls)
    }
}
