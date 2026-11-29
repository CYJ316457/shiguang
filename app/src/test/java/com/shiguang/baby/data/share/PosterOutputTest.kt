package com.shiguang.baby.data.share

import java.io.IOException
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertSame

class PosterOutputTest {
    @Test
    fun `写入成功返回完整文件`() {
        val file = Files.createTempFile("poster-output", ".png").toFile()
        try {
            val bytes = byteArrayOf(1, 2, 3)
            val result = writePosterFile(file) { it.write(bytes) }
            assertSame(file, result)
            assertContentEquals(bytes, result.readBytes())
        } finally {
            file.delete()
        }
    }

    @Test
    fun `写入部分内容后失败会删除半成品并保留原异常`() {
        val file = Files.createTempFile("poster-partial", ".png").toFile()
        val failure = IOException("模拟空间不足")
        try {
            val thrown = assertFailsWith<IOException> {
                writePosterFile(file) {
                    it.write(byteArrayOf(1, 2, 3))
                    throw failure
                }
            }
            assertSame(failure, thrown)
            assertFalse(file.exists())
        } finally {
            file.delete()
        }
    }
}
