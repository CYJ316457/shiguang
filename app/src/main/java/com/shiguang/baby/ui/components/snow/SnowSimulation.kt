package com.shiguang.baby.ui.components.snow

import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

internal class Snowflake(val near: Boolean) {
    var x = 0f
    var y = 0f
    var radius = 0f
    var alpha = 0f
    var sizeFraction = 0f
    var fallSpeed = 0f
    var phase = 0f
    var swaySpeed = 0f
}

internal class SnowSimulation(seed: Int = Random.nextInt()) {
    private val random = Random(seed)
    private val pool = Array(120) { Snowflake(near = it % 3 != 2) }
    private var active = 0
    val flakes: List<Snowflake> = object : AbstractList<Snowflake>() {
        override val size get() = active
        override fun get(index: Int): Snowflake {
            if (index !in 0 until active) throw IndexOutOfBoundsException(index.toString())
            return pool[index]
        }
    }

    fun step(
        seconds: Float,
        width: Float,
        height: Float,
        surfaces: List<SnowSurface>,
        particleCount: Int,
        wind: Float,
        maxDepth: Float,
        minRadius: Float = 1f,
        maxRadius: Float = 3f,
    ) {
        if (width <= 0f || height <= 0f) return
        val dt = seconds.coerceIn(0f, 1f / 30)
        val limit = max(0f, maxDepth)
        val count = particleCount.coerceIn(0, pool.size)
        val small = max(0f, minRadius)
        val large = max(small, maxRadius)
        for (i in active until count) spawn(pool[i], width, height, small, large, initial = true)
        active = count
        for (i in surfaces.indices) surfaces[i].beginFrame(limit, dt)
        if (dt == 0f) return

        for (i in 0 until active) {
            val f = pool[i]
            f.radius = small + (large - small) * f.sizeFraction
            f.phase = (f.phase + dt * f.swaySpeed) % 6.283185f
            val nextX = f.x + (wind + 8f * sin(f.phase)) * dt
            val nextY = f.y + f.fallSpeed * dt
            val landed = f.near && landIfHit(f.x, f.y, nextX, nextY, f.radius, surfaces, width, height, limit)
            if (landed || nextY - f.radius > height) {
                spawn(f, width, height, small, large, initial = false)
            } else {
                f.y = nextY
                f.x = when {
                    nextX < -f.radius || nextX > width + f.radius -> {
                        val span = width + 2f * f.radius
                        ((nextX + f.radius) % span + span) % span - f.radius
                    }
                    else -> nextX
                }
            }
        }

        for (i in surfaces.indices) {
            val s = surfaces[i]
            if (!s.stationary || limit == 0f || s.top > height || s.top + s.cornerY < 0f || s.left >= width || s.left + s.width <= 0f) continue
            // One smooth deposit covers roughly two samples. At full exposure this adds ~0.1dp/s.
            s.environmentBudget += dt * s.sampleCount * 0.1f / 1.6f
            if (s.environmentBudget < 1f) continue
            s.environmentBudget -= 1f
            val x = s.left + random.nextFloat() * s.width
            if (!exposed(surfaces, i, x, s.baseYAt(x), width, height)) continue
            s.deposit(x, 0.8f, limit) { sx, sy -> exposed(surfaces, i, sx, sy, width, height) }
        }
    }

    fun landIfHit(
        fromX: Float, fromY: Float, toX: Float, toY: Float, radius: Float,
        surfaces: List<SnowSurface>, width: Float, height: Float, maxDepth: Float,
    ): Boolean {
        var first = Float.POSITIVE_INFINITY
        var target = -1
        // Reverse paint order breaks ties when two contours coincide.
        for (i in surfaces.lastIndex downTo 0) {
            val s = surfaces[i]
            val time = s.firstContact(fromX, fromY, toX - fromX, toY - fromY, radius) { x, y ->
                exposed(surfaces, i, x, y, width, height)
            }
            if (time < first) {
                first = time
                target = i
            }
        }
        if (target < 0) return false
        val s = surfaces[target]
        s.deposit(s.contactX, 0.55f + 0.35f * radius, maxDepth) { x, y -> exposed(surfaces, target, x, y, width, height) }
        return true
    }

    private fun exposed(surfaces: List<SnowSurface>, index: Int, x: Float, y: Float, width: Float, height: Float): Boolean {
        if (x < 0f || x > width || y < 0f || y > height) return false
        for (i in index + 1 until surfaces.size) if (surfaces[i].covers(x, y)) return false
        return true
    }

    private fun spawn(f: Snowflake, width: Float, height: Float, minRadius: Float, maxRadius: Float, initial: Boolean) {
        val size = random.nextFloat()
        f.sizeFraction = if (f.near) 0.22f + 0.78f * size * size else 0.3f * size
        f.radius = minRadius + (maxRadius - minRadius) * f.sizeFraction
        f.x = random.nextFloat() * width
        f.y = if (initial) random.nextFloat() * height else -f.radius - random.nextFloat() * 8f
        f.alpha = if (f.near) 0.62f + size * 0.33f else 0.25f + size * 0.16f
        f.fallSpeed = if (f.near) 28f + 20f * size else 18f + 10f * size
        f.phase = random.nextFloat() * 6.283185f
        f.swaySpeed = 0.7f + random.nextFloat() * 0.7f
    }
}
