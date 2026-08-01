package com.shiguang.baby.data.baidu

import java.io.File

internal object BaiduUploadChunks {

    fun read(file: File, chunkSize: Int): Sequence<ByteArray> {
        require(chunkSize > 0) { "chunkSize must be positive" }
        return sequence {
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(chunkSize)
                while (true) {
                    var bytesRead = 0
                    while (bytesRead < buffer.size) {
                        val count = input.read(buffer, bytesRead, buffer.size - bytesRead)
                        if (count <= 0) break
                        bytesRead += count
                    }
                    if (bytesRead == 0) break
                    yield(buffer.copyOf(bytesRead))
                    if (bytesRead < buffer.size) break
                }
            }
        }
    }
}
