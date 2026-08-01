package com.shiguang.baby.data.baidu

import java.io.File
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class BaiduUploadChunksTest {

    @Test
    fun read_keepsChunksBoundedAndPreservesAllBytes() {
        val source = ByteArray(10) { it.toByte() }
        val file = File.createTempFile("baidu-chunks", ".bin")
        try {
            file.writeBytes(source)

            val chunks = BaiduUploadChunks.read(file, chunkSize = 4).toList()

            assertEquals(listOf(4, 4, 2), chunks.map { it.size })
            assertContentEquals(source, chunks.flatMap { it.asIterable() }.toByteArray())
        } finally {
            file.delete()
        }
    }
}
