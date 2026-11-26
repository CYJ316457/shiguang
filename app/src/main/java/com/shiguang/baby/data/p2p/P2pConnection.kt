package com.shiguang.baby.data.p2p

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * 单条 TCP 连接上的帧收发。发送线程安全（写锁），接收由会话脚本单线程驱动。
 *
 * 注意：阻塞读无法被协程取消打断——取消/超时必须调用 [close] 关闭流来解除阻塞；
 * send/receive 为阻塞函数，须在 Dispatchers.IO 上驱动。
 */
class P2pConnection(
    private val input: InputStream,
    private val output: OutputStream,
    /** 原始 socket，用于动态调整读超时；管道构造（测试）传 null。 */
    private val socket: Socket? = null,
    private val onClosed: () -> Unit = {}
) {
    private val writeLock = Any()
    @Volatile private var closed = false

    fun sendText(json: String) = send(FrameCodec.TYPE_TEXT, json.toByteArray(StandardCharsets.UTF_8))

    fun sendBinary(bytes: ByteArray) = send(FrameCodec.TYPE_BINARY, bytes)

    private fun send(type: Int, payload: ByteArray) {
        val encoded = FrameCodec.encode(type, payload)
        synchronized(writeLock) {
            output.write(encoded)
            output.flush()
        }
    }

    /** 读一帧；流正常关闭返回 null。 */
    fun receiveFrame(): Frame? = FrameCodec.decode(input)

    /** 读一帧并要求是文本帧，返回其 JSON 字符串；二进制帧抛协议异常。 */
    fun receiveText(): String? {
        val frame = receiveFrame() ?: return null
        if (frame.type != FrameCodec.TYPE_TEXT) {
            throw P2pProtocolException("期望文本帧，收到类型 ${frame.type}")
        }
        return String(frame.payload, StandardCharsets.UTF_8)
    }

    /** 配对通过后调短读超时：正常帧间隔远小于此值；超时视为对端失联，解除无限阻塞。 */
    fun setReadTimeout(ms: Int) {
        runCatching { socket?.soTimeout = ms }
    }

    companion object {
        /** 被连接方读取 Hello 的超时：新版发起方建连后立即发送，10 秒足够。 */
        const val HELLO_TIMEOUT_MS = 10_000
        /** 握手/配对阶段读超时：覆盖用户输入配对码的等待窗口。 */
        const val HANDSHAKE_TIMEOUT_MS = 180_000
        /** 会话阶段帧间读超时。 */
        const val TRANSFER_TIMEOUT_MS = 30_000
    }

    fun close() {
        if (closed) return
        closed = true
        runCatching { input.close() }
        runCatching { output.close() }
        runCatching { onClosed() }
    }
}

/** TCP 服务端。默认端口 17520 起，被占用则 +1 递增尝试（方便 adb forward 固定转发）。 */
class P2pServer {
    private var serverSocket: ServerSocket? = null

    /** 返回实际监听端口；全部候选端口被占用时抛 IOException；未 stop 重复 start 抛 IllegalStateException。 */
    fun start(preferredPort: Int = DEFAULT_PORT): Int {
        check(serverSocket == null) { "P2pServer 已启动，请先 stop()" }
        var port = preferredPort
        var lastError: IOException? = null
        for (i in 0 until 20) {
            try {
                serverSocket = ServerSocket(port)
                return port
            } catch (e: IOException) {
                lastError = e
                port++
            }
        }
        throw lastError ?: IOException("无法监听端口")
    }

    suspend fun accept(): P2pConnection = withContext(Dispatchers.IO) {
        val socket = serverSocket?.accept() ?: throw IOException("服务端未启动")
        socket.tcpNoDelay = true
        socket.soTimeout = P2pConnection.HANDSHAKE_TIMEOUT_MS
        P2pConnection(socket.getInputStream(), socket.getOutputStream(), socket) { runCatching { socket.close() } }
    }

    fun stop() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    companion object {
        const val DEFAULT_PORT = 17520
    }
}

object P2pClient {
    suspend fun connect(host: String, port: Int, timeoutMs: Int = 10_000): P2pConnection =
        withContext(Dispatchers.IO) {
            val socket = Socket()
            socket.tcpNoDelay = true
            try {
                socket.connect(InetSocketAddress(host, port), timeoutMs)
            } catch (e: Exception) {
                runCatching { socket.close() }
                throw e
            }
            socket.soTimeout = P2pConnection.HANDSHAKE_TIMEOUT_MS
            P2pConnection(socket.getInputStream(), socket.getOutputStream(), socket) { runCatching { socket.close() } }
        }
}
