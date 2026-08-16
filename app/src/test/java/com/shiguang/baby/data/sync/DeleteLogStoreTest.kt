package com.shiguang.baby.data.sync

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DeleteLogStoreTest {

    private fun newStore(): Pair<DeleteLogStore, File> {
        val dir = Files.createTempDirectory("dlg").toFile()
        val file = File(dir, "delete_log.json")
        return DeleteLogStore(file) to file
    }

    @Test
    fun `record 后 all 返回时间戳`() {
        val (store, _) = newStore()
        store.record(listOf("a", "b"), 1000L)
        assertEquals(mapOf("a" to 1000L, "b" to 1000L), store.all())
    }

    @Test
    fun `持久化到文件且重新加载`() {
        val (store, file) = newStore()
        store.record(listOf("a"), 1000L)
        assertTrue(file.exists(), "写入后文件应存在")
        val reloaded = DeleteLogStore(file)
        assertEquals(mapOf("a" to 1000L), reloaded.all())
    }

    @Test
    fun `clear 移除指定条目并持久化`() {
        val (store, file) = newStore()
        store.record(listOf("a", "b"), 1000L)
        store.clear(listOf("a"))
        assertEquals(mapOf("b" to 1000L), store.all())
        assertEquals(mapOf("b" to 1000L), DeleteLogStore(file).all())
    }

    @Test
    fun `重复 record 覆盖时间戳`() {
        val (store, _) = newStore()
        store.record(listOf("a"), 1000L)
        store.record(listOf("a"), 2000L)
        assertEquals(mapOf("a" to 2000L), store.all())
    }

    @Test
    fun `purgeOlderThan 只清除过期条目并返回数量`() {
        val (store, _) = newStore()
        store.record(listOf("old"), 1000L)
        store.record(listOf("new"), 9000L)
        val purged = store.purgeOlderThan(5000L)
        assertEquals(1, purged)
        assertEquals(mapOf("new" to 9000L), store.all())
    }

    @Test
    fun `损坏文件时 all 返回空且不抛异常`() {
        val dir = Files.createTempDirectory("dlg2").toFile()
        val file = File(dir, "delete_log.json")
        file.writeText("not-json{")
        assertEquals(emptyMap(), DeleteLogStore(file).all())
    }
}
