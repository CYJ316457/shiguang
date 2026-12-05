package com.shiguang.baby.ui.components.snow

/** 离屏上限只计入已卸载卡片，旧节点的注销不能移除新节点的雪层。 */
internal class SnowSurfaceCache(private val limit: Int = 128) {
    private class Entry(val owner: Any, val surface: SnowSurface)
    private val mounted = mutableMapOf<String, Entry>()
    private val retired = LinkedHashMap<String, SnowSurface>()

    fun acquire(key: String, owner: Any): SnowSurface {
        val surface = mounted[key]?.surface ?: retired.remove(key) ?: SnowSurface(key)
        surface.markMoved()
        mounted[key] = Entry(owner, surface)
        return surface
    }

    fun release(key: String, owner: Any) {
        val entry = mounted[key] ?: return
        if (entry.owner !== owner) return
        mounted.remove(key)
        retired[key] = entry.surface
        if (retired.size > limit) retired.remove(retired.keys.first())
    }

    fun clearSnow() {
        mounted.values.forEach { it.surface.clear() }
        retired.clear()
    }
}
