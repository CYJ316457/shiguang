package com.shiguang.baby.ui.share

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PreparedPosterTest {
    @Test
    fun `生成结果同时包含对应文件和已解码预览`() = runBlocking {
        val file = Files.createTempFile("poster-test", ".png").toFile()
        try {
            val result = preparePoster(create = { file }, decode = { "decoded:${it.name}" })
            assertSame(file, result.file)
            assertEquals("decoded:${file.name}", result.preview)
            assertTrue(file.exists())
        } finally {
            file.delete()
        }
    }

    @Test
    fun `解码失败清理候选文件并保留已有结果文件`() = runBlocking {
        val oldFile = Files.createTempFile("poster-old", ".png").toFile()
        val candidate = Files.createTempFile("poster-new", ".png").toFile()
        try {
            assertFailsWith<IllegalStateException> {
                preparePoster(create = { candidate }, decode = { error("解码失败") })
            }
            assertFalse(candidate.exists())
            assertTrue(oldFile.exists())
        } finally {
            oldFile.delete()
            candidate.delete()
        }
    }

    @Test
    fun `渲染期间取消会清理稍后生成的文件而不解码`() = runBlocking {
        val file = Files.createTempFile("poster-cancel", ".png").toFile()
        val started = CompletableDeferred<Unit>()
        val finishRendering = CompletableDeferred<Unit>()
        var decoded = false
        val job = launch {
            preparePoster(
                create = {
                    started.complete(Unit)
                    finishRendering.await()
                    file
                },
                decode = { decoded = true }
            )
        }
        try {
            started.await()
            job.cancel()
            finishRendering.complete(Unit)
            job.join()
            assertFalse(decoded)
            assertFalse(file.exists())
        } finally {
            finishRendering.complete(Unit)
            job.cancelAndJoin()
            file.delete()
        }
    }
}
