package com.shiguang.baby.data.p2p

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TrustedDeviceStoreTest {

    private fun newStore(): Pair<FileTrustedDeviceStore, File> {
        val dir = Files.createTempDirectory("trusted").toFile()
        val file = File(dir, "trusted_devices.json")
        return FileTrustedDeviceStore(file) to file
    }

    @Test
    fun `信任后可按设备 ID 查询并跨实例持久化`() {
        val (store, file) = newStore()
        assertTrue(store.trust("ABC123", "Pixel 8", now = 100L))
        assertTrue(store.isTrusted("abc123"))
        assertEquals("Pixel 8", FileTrustedDeviceStore(file).find("ABC123")?.displayName)
    }

    @Test
    fun `无效设备 ID 拒绝写入与匹配`() {
        val (store, _) = newStore()
        assertFalse(store.trust("", "x"))
        assertFalse(store.trust("unknown", "x"))
        assertFalse(store.trust("a".repeat(129), "x"))
        assertFalse(store.isTrusted("unknown"))
        assertFalse(store.touch("unknown", "x"))
        assertNull(store.find(""))
    }

    @Test
    fun `重复信任保留 trustedAt 并更新 lastSeenAt`() {
        val (store, _) = newStore()
        store.trust("abc", "旧名字", now = 100L)
        store.trust("abc", "新名字", now = 200L)
        val device = store.find("abc")!!
        assertEquals(100L, device.trustedAt)
        assertEquals(200L, device.lastSeenAt)
        assertEquals("新名字", device.displayName)
    }

    @Test
    fun `touch 只更新已存在设备`() {
        val (store, _) = newStore()
        assertFalse(store.touch("missing", "x", now = 10L))
        store.trust("abc", "旧名字", now = 100L)
        assertTrue(store.touch("abc", "新名字", now = 300L))
        val device = store.find("abc")!!
        assertEquals(100L, device.trustedAt)
        assertEquals(300L, device.lastSeenAt)
        assertEquals("新名字", device.displayName)
    }

    @Test
    fun `remove 删除条目并持久化，不存在视为成功`() {
        val (store, file) = newStore()
        store.trust("abc", "Pixel", now = 100L)
        assertTrue(store.remove("abc"))
        assertFalse(store.isTrusted("abc"))
        assertTrue(FileTrustedDeviceStore(file).all().isEmpty())
        assertTrue(store.remove("abc"))
    }

    @Test
    fun `损坏 JSON 返回空列表且不崩溃`() {
        val dir = Files.createTempDirectory("trusted-bad").toFile()
        val file = File(dir, "trusted_devices.json")
        file.writeText("not-json{")
        val errors = mutableListOf<Throwable>()
        val store = FileTrustedDeviceStore(file) { errors += it }
        assertTrue(store.all().isEmpty())
        assertFalse(store.isTrusted("abc"))
        assertTrue(errors.isNotEmpty())
    }

    @Test
    fun `按 lastSeenAt 倒序且同一时间按设备 ID 升序`() {
        val (store, _) = newStore()
        store.trust("b", "B", now = 200L)
        store.trust("a", "A", now = 200L)
        store.trust("c", "C", now = 300L)
        assertEquals(listOf("c", "a", "b"), store.all().map { it.deviceId })
    }

    @Test
    fun `空白名称规范为未知设备并截断超长名称`() {
        val (store, _) = newStore()
        store.trust("abc", "   ", now = 1L)
        assertEquals("未知设备", store.find("abc")?.displayName)
        store.trust("def", "x".repeat(80), now = 1L)
        assertEquals(64, store.find("def")?.displayName?.length)
    }

    @Test
    fun `文件内重复设备 ID 以最后一条有效记录为准`() {
        val dir = Files.createTempDirectory("trusted-dup").toFile()
        val file = File(dir, "trusted_devices.json")
        file.writeText(
            """
            {"devices":[
              {"deviceId":"abc","displayName":"旧","trustedAt":1,"lastSeenAt":2},
              {"deviceId":"ABC","displayName":"新","trustedAt":3,"lastSeenAt":4}
            ]}
            """.trimIndent()
        )
        val store = FileTrustedDeviceStore(file)
        assertEquals(1, store.all().size)
        assertEquals("新", store.find("abc")?.displayName)
    }
}
