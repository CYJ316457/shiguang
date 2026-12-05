package com.shiguang.baby.ui.components.snow

import kotlin.test.Test
import kotlin.test.assertNotSame
import kotlin.test.assertSame

class SnowCacheTest {
    @Test
    fun `复用同一个卡片保留积雪且旧登记注销不会移除新登记`() {
        val cache = SnowSurfaceCache(2)
        val old = Any()
        val replacement = Any()
        val surface = cache.acquire("day", old)
        assertSame(surface, cache.acquire("day", replacement))
        cache.release("day", old)
        repeat(3) { val key = it.toString(); cache.acquire(key, old); cache.release(key, old) }
        assertSame(surface, cache.acquire("day", replacement))
    }

    @Test
    fun `离屏缓存按最近使用顺序淘汰`() {
        val cache = SnowSurfaceCache(2)
        val owner = Any()
        fun visit(key: String) = cache.acquire(key, owner).also { cache.release(key, owner) }
        val a = visit("a")
        val b = visit("b")
        assertSame(a, visit("a"))
        visit("c")
        assertSame(a, visit("a"))
        assertNotSame(b, visit("b"))
    }
}
