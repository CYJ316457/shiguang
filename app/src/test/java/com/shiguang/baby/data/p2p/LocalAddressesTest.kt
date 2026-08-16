package com.shiguang.baby.data.p2p

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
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

    @Test
    fun `服务名编码解析往返`() {
        val sn = DeviceNames.toServiceName("拾光·Pixel 9 Pro", "550e8400-e29b-41d4-a716-446655440000")
        val (display, deviceId) = DeviceNames.parseServiceName(sn)!!
        assertEquals("拾光·Pixel 9 Pro", display)
        assertEquals("550e8400", deviceId)
    }

    @Test
    fun `服务名后缀大小写归一`() {
        val sn = DeviceNames.toServiceName("拾光·A", "550E8400-e29b-41d4")
        assertEquals("550e8400", DeviceNames.parseServiceName(sn)!!.second)
    }

    @Test
    fun `无后缀服务名解析为null`() {
        assertNull(DeviceNames.parseServiceName("拾光·Pixel 9 Pro"))
        assertNull(DeviceNames.parseServiceName("SomeOtherService"))
        assertNull(DeviceNames.parseServiceName("拾光·A#")) // 空后缀视为无效
        assertNull(DeviceNames.parseServiceName("#only-suffix")) // 空展示名视为无效
    }
}
