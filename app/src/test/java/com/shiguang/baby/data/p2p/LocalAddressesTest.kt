package com.shiguang.baby.data.p2p

import kotlin.test.Test
import kotlin.test.assertTrue

class LocalAddressesTest {
    @Test
    fun `返回的本机IPv4格式合法`() {
        val addrs = LocalAddresses.get()
        for (a in addrs) {
            val parts = a.split(".")
            assertTrue(parts.size == 4 && parts.all { it.toInt() in 0..255 }, "非法地址: $a")
            assertTrue(!a.startsWith("127."), "不应包含回环: $a")
        }
    }

    @Test
    fun `设备名格式正确`() {
        val name = DeviceNames.generate("Pixel 9 Pro")
        assertTrue(name.startsWith("拾光·"))
        assertTrue(name.contains("Pixel 9 Pro"))
    }

    @Test
    fun `设备名超长截断`() {
        val name = DeviceNames.generate("A Very Very Very Long Device Model Name Exceeding Limit")
        assertTrue(name.length <= 23) // "拾光·" 3 字符 + 20
    }
}
