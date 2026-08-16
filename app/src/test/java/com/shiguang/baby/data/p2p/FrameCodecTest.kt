package com.shiguang.baby.data.p2p

import java.io.ByteArrayInputStream
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FrameCodecTest {

    @Test
    fun `文本帧往返`() {
        val bytes = FrameCodec.encode(FrameCodec.TYPE_TEXT, "你好拾光".toByteArray(Charsets.UTF_8))
        val frame = FrameCodec.decode(ByteArrayInputStream(bytes))
        assertTrue(frame != null && frame.type == FrameCodec.TYPE_TEXT)
        assertTrue(String(frame!!.payload, Charsets.UTF_8) == "你好拾光")
    }

    @Test
    fun `二进制帧往返`() {
        val payload = ByteArray(1000) { (it % 251).toByte() }
        val frame = FrameCodec.decode(ByteArrayInputStream(FrameCodec.encode(FrameCodec.TYPE_BINARY, payload)))
        assertTrue(frame != null && frame.payload.contentEquals(payload))
    }

    @Test
    fun `空payload往返`() {
        val frame = FrameCodec.decode(ByteArrayInputStream(FrameCodec.encode(FrameCodec.TYPE_TEXT, ByteArray(0))))
        assertTrue(frame != null && frame.payload.isEmpty())
    }

    @Test
    fun `超长帧抛协议异常`() {
        val fakeLen = intToBytes(FrameCodec.MAX_PAYLOAD_BYTES + 1)
        val stream = ByteArrayInputStream(fakeLen + byteArrayOf(FrameCodec.TYPE_TEXT.toByte()))
        assertFailsWith<P2pProtocolException> { FrameCodec.decode(stream) }
    }

    @Test
    fun `负长度帧抛协议异常`() {
        val stream = ByteArrayInputStream(intToBytes(Int.MIN_VALUE) + byteArrayOf(FrameCodec.TYPE_TEXT.toByte()))
        assertFailsWith<P2pProtocolException> { FrameCodec.decode(stream) }
    }

    @Test
    fun `两帧顺序解码互不干扰`() {
        val a = FrameCodec.encode(FrameCodec.TYPE_TEXT, "first".toByteArray())
        val b = FrameCodec.encode(FrameCodec.TYPE_BINARY, ByteArray(64) { 9 })
        val stream = ByteArrayInputStream(a + b)
        val f1 = FrameCodec.decode(stream)!!
        val f2 = FrameCodec.decode(stream)!!
        assertTrue(f1.type == FrameCodec.TYPE_TEXT && String(f1.payload) == "first")
        assertTrue(f2.type == FrameCodec.TYPE_BINARY && f2.payload.size == 64)
    }

    @Test
    fun `帧头部分断流抛IOException`() {
        val bytes = FrameCodec.encode(FrameCodec.TYPE_TEXT, "hello".toByteArray())
        val partial = ByteArrayInputStream(bytes.copyOfRange(0, 3))
        assertFailsWith<IOException> { FrameCodec.decode(partial) }
    }

    @Test
    fun `encode超长payload抛参数异常`() {
        assertFailsWith<IllegalArgumentException> {
            FrameCodec.encode(FrameCodec.TYPE_TEXT, ByteArray(FrameCodec.MAX_PAYLOAD_BYTES + 1))
        }
    }

    @Test
    fun `流关闭返回null`() {
        assertNull(FrameCodec.decode(ByteArrayInputStream(ByteArray(0))))
    }

    @Test
    fun `帧中途断流抛异常`() {
        val bytes = FrameCodec.encode(FrameCodec.TYPE_BINARY, ByteArray(500) { 7 })
        val truncated = ByteArrayInputStream(bytes.copyOfRange(0, bytes.size - 100))
        assertFailsWith<IOException> { FrameCodec.decode(truncated) }
    }

    private fun intToBytes(v: Int) = byteArrayOf(
        ((v ushr 24) and 0xFF).toByte(),
        ((v ushr 16) and 0xFF).toByte(),
        ((v ushr 8) and 0xFF).toByte(),
        (v and 0xFF).toByte()
    )
}
