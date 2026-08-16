package com.shiguang.baby.data.p2p

import java.io.IOException
import java.io.InputStream

/** 注意 payload 为引用语义（data class 含 ByteArray，equals/hashCode 按引用比较）。 */
data class Frame(val type: Int, val payload: ByteArray)

class P2pProtocolException(message: String) : Exception(message)

/** 帧格式：4 字节 payload 长度（大端）+ 1 字节类型 + payload。 */
object FrameCodec {
    const val TYPE_TEXT = 1
    const val TYPE_BINARY = 2
    const val MAX_PAYLOAD_BYTES = 4 shl 20 // 4MB；由 HelloAck 携带全量媒体索引的需求决定（约 1 万条媒体）；二进制块 ≤512KB 由发送方保证

    fun encode(type: Int, payload: ByteArray): ByteArray {
        require(type in 0..255) { "帧类型非法: $type" }
        require(payload.size <= MAX_PAYLOAD_BYTES) { "payload 超长: ${payload.size}" }
        val out = ByteArray(5 + payload.size)
        out[0] = ((payload.size ushr 24) and 0xFF).toByte()
        out[1] = ((payload.size ushr 16) and 0xFF).toByte()
        out[2] = ((payload.size ushr 8) and 0xFF).toByte()
        out[3] = (payload.size and 0xFF).toByte()
        out[4] = (type and 0xFF).toByte()
        System.arraycopy(payload, 0, out, 5, payload.size)
        return out
    }

    /** 正常关闭（读到 0 字节）返回 null；中途断流（含帧头部分读取）抛 IOException；超长抛 P2pProtocolException。 */
    fun decode(input: InputStream): Frame? {
        val header = ByteArray(5)
        val headerRead = readFully(input, header)
        if (headerRead == 0) return null
        if (headerRead < header.size) {
            throw IOException("帧头中断：仅读到 $headerRead/5 字节")
        }
        val size = ((header[0].toInt() and 0xFF) shl 24) or
            ((header[1].toInt() and 0xFF) shl 16) or
            ((header[2].toInt() and 0xFF) shl 8) or
            (header[3].toInt() and 0xFF)
        if (size < 0 || size > MAX_PAYLOAD_BYTES) {
            throw P2pProtocolException("帧长度非法: $size")
        }
        val payload = ByteArray(size)
        if (size > 0 && readFully(input, payload) < size) {
            throw IOException("帧中断：声明 $size 字节但流提前结束")
        }
        return Frame(header[4].toInt() and 0xFF, payload)
    }

    /** 循环读满 buf，返回实际读到的字节数（0 表示流已干净关闭）。 */
    private fun readFully(input: InputStream, buf: ByteArray): Int {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n <= 0) return off
            off += n
        }
        return off
    }
}
