package com.shiguang.baby.data.p2p

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.supervisorScope
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class P2pConnectionLoopbackTest {

    private fun pipePair(): Pair<P2pConnection, P2pConnection> {
        val aIn = PipedInputStream(1 shl 16)
        val aOut = PipedOutputStream()
        val bIn = PipedInputStream(1 shl 16)
        val bOut = PipedOutputStream()
        aIn.connect(bOut)
        bIn.connect(aOut)
        return P2pConnection(aIn, aOut) to P2pConnection(bIn, bOut)
    }

    @Test
    fun `内存管道双端互发文本`() = runBlocking {
        val (a, b) = pipePair()
        val job = async(Dispatchers.IO) { b.sendText("""{"t":"Hello"}""") }
        assertEquals("""{"t":"Hello"}""", a.receiveText())
        job.await()
    }

    @Test
    fun `sendBinary与receiveFrame配合`() = runBlocking {
        val (a, b) = pipePair()
        val payload = ByteArray(2048) { (it % 7).toByte() }
        val job = async(Dispatchers.IO) { b.sendBinary(payload) }
        val frame = a.receiveFrame()
        assertTrue(frame != null && frame.type == FrameCodec.TYPE_BINARY && frame.payload.contentEquals(payload))
        job.await()
    }

    @Test
    fun `receiveText拒绝二进制帧`() = runBlocking {
        val (a, b) = pipePair()
        val job = async(Dispatchers.IO) { b.sendBinary(ByteArray(10)) }
        assertFailsWith<P2pProtocolException> { a.receiveText() }
        job.await()
    }

    @Test
    fun `对端关闭后receive返回null`() = runBlocking {
        val (a, b) = pipePair()
        b.close()
        Thread.sleep(100)
        assertNull(a.receiveFrame())
    }

    @Test
    fun `文本帧后跟二进制帧顺序接收`() = runBlocking {
        val (a, b) = pipePair()
        val job = async(Dispatchers.IO) {
            b.sendText("first")
            b.sendBinary(ByteArray(32) { 3 })
        }
        assertEquals("first", a.receiveText())
        val frame = a.receiveFrame()
        assertTrue(frame != null && frame.type == FrameCodec.TYPE_BINARY && frame.payload.size == 32)
        job.await()
    }

    @Test
    fun `真实Socket服务端客户端回环`() = runBlocking {
        val server = P2pServer()
        val port = server.start()
        try {
            val serverJob = async(Dispatchers.IO) { server.accept() }
            val clientConn = P2pClient.connect("127.0.0.1", port, 5000)
            val serverConn = serverJob.await()
            val sendJob = async(Dispatchers.IO) { clientConn.sendText("ping") }
            assertEquals("ping", serverConn.receiveText())
            sendJob.await()
            clientConn.close()
            serverConn.close()
        } finally {
            server.stop()
        }
    }

    @Test
    fun `服务端停止后再accept抛IO异常`() = runBlocking {
        val server = P2pServer()
        server.start()
        server.stop()
        // assertFailsWith 会返回 lambda 结果（P2pConnection），显式收尾为 Unit 才能被 JUnit 识别为测试方法
        assertFailsWith<java.io.IOException> { server.accept() }
        Unit
    }

    @Test
    fun `阻塞中的accept被stop打断抛IO异常`() = runBlocking {
        val server = P2pServer()
        server.start()
        try {
            // supervisorScope：async 子协程失败不连坐取消父作用域，异常经 await() 就地断言
            supervisorScope {
                val job = async(Dispatchers.IO) { server.accept() }
                kotlinx.coroutines.delay(200) // 确保 accept 已阻塞
                server.stop()
                assertFailsWith<java.io.IOException> { job.await() }
                Unit
            }
        } finally {
            server.stop()
        }
    }
}
