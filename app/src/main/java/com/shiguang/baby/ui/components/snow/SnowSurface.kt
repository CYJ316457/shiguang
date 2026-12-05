package com.shiguang.baby.ui.components.snow

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/** Geometry is in viewport dp. Snow depths stay in unscaled card-local dp. */
internal class SnowSurface(val key: String) {
    var left = 0f; private set
    var top = 0f; private set
    var width = 0f; private set
    var height = 0f; private set
    var corner = 0f; private set
    var cornerY = 0f; private set
    var revision = 0; private set
    var hasSnow = false; private set
    var stationary = false; private set
    var contactX = 0f; private set
    var environmentBudget = 0f

    private var scaleX = 1f
    private var scaleY = 1f
    private var moved = true
    private var stepX = 0f
    private var deepest = 0f
    private var lastLimit = Float.POSITIVE_INFINITY
    private var checkCapacity = false
    private var depth = FloatArray(0)
    private var base = FloatArray(0)
    private var capacity = FloatArray(0)
    private val phase = (key.hashCode() * 2654435761L ushr 12 and 65535).toFloat() / 65536f * 6.283185f
    val sampleCount get() = depth.size

    fun place(left: Float, top: Float, width: Float, height: Float, corner: Float, scaleX: Float, scaleY: Float) {
        if (width <= 0f || height <= 0f || scaleX <= 0f || scaleY <= 0f) {
            this.width = 0f
            this.height = 0f
            markMoved()
            return
        }
        val localWidth = width / scaleX
        val radius = corner.coerceIn(0f, min(localWidth, height / scaleY) / 2f)
        val rx = radius * scaleX
        val ry = radius * scaleY
        val shapeChanged = this.width != width || this.height != height || this.corner != rx ||
            this.cornerY != ry || this.scaleX != scaleX || this.scaleY != scaleY
        if (shapeChanged || this.left != left || this.top != top) markMoved()
        this.left = left
        this.top = top
        if (!shapeChanged) return
        this.width = width
        this.height = height
        this.corner = rx
        this.cornerY = ry
        this.scaleX = scaleX
        this.scaleY = scaleY

        val count = (localWidth / 5f).roundToInt().coerceIn(15, 95) + 1
        if (count != sampleCount) {
            val old = depth
            depth = FloatArray(count) { i ->
                if (old.isEmpty()) 0f else interpolate(old, i.toFloat() / (count - 1) * old.lastIndex)
            }
            base = FloatArray(count)
            capacity = FloatArray(count)
        }
        stepX = width / (count - 1)
        for (i in depth.indices) {
            val u = i.toFloat() / (count - 1)
            val edge = min(u, 1f - u) * localWidth
            val taper = (edge / max(8f, radius)).coerceIn(0f, 1f)
            base[i] = arcDrop(min(i, count - 1 - i) * stepX)
            capacity[i] = taper * (0.86f + 0.085f * sin(phase + u * 16f) + 0.055f * cos(2f * phase + u * 31f))
        }
        if (hasSnow) {
            checkCapacity = true
            revision++
        }
    }

    fun localDepthAt(index: Int): Float = depth[index]
    fun xAt(index: Int) = left + index * stepX
    fun baseY(index: Int) = top + base[index]
    fun snowY(index: Int) = baseY(index) - depth[index] * scaleY

    fun markMoved() { moved = true }

    fun beginFrame(maxDepth: Float, dt: Float) {
        stationary = !moved && width > 0f && height > 0f
        moved = false
        if (hasSnow && (checkCapacity || lastLimit > maxDepth)) {
            checkCapacity = false
            var highest = 0f
            var changed = false
            for (i in depth.indices) {
                val limit = maxDepth * capacity[i]
                if (depth[i] > limit) {
                    depth[i] = max(limit, depth[i] - max(12f, deepest * 2f) * dt)
                    if (depth[i] > limit) checkCapacity = true
                    changed = true
                }
                highest = max(highest, depth[i])
            }
            deepest = highest
            hasSnow = highest > 0f
            if (changed) revision++
        }
        lastLimit = maxDepth
    }

    fun clear() {
        if (hasSnow) revision++
        depth.fill(0f)
        deepest = 0f
        environmentBudget = 0f
        hasSnow = false
    }

    private fun arcDrop(distance: Float): Float {
        if (distance >= corner || corner == 0f) return 0f
        val dx = 1f - distance / corner
        return cornerY * (1f - sqrt(max(0f, 1f - dx * dx)))
    }

    fun covers(x: Float, y: Float): Boolean {
        if (width <= 0f || x < left || x > left + width || y < top - deepest * scaleY || y > top + height) return false
        val edge = min(x - left, left + width - x)
        val drop = arcDrop(edge)
        if (y > top + height - drop) return false
        if (hasSnow) return y >= surfaceYAt(x)
        return y >= top + drop
    }

    fun baseYAt(x: Float) = top + interpolate(base, (x - left) / stepX)
    fun surfaceYAt(x: Float) = baseYAt(x) - interpolate(depth, (x - left) / stepX) * scaleY

    private fun interpolate(values: FloatArray, index: Float): Float {
        val p = index.coerceIn(0f, values.lastIndex.toFloat())
        val i = p.toInt()
        return values[i] + (values[min(i + 1, values.lastIndex)] - values[i]) * (p - i)
    }

    /** Local deposition and one bounded relaxation pass. Occluded neighbours receive no snow. */
    inline fun deposit(x: Float, amount: Float, maxDepth: Float, visible: (Float, Float) -> Boolean) {
        val center = (x - left) / stepX
        val start = max(0, ceil(center - 2f).toInt())
        val end = min(depth.lastIndex, floor(center + 2f).toInt())
        var changed = false
        for (i in start..end) {
            if (!visible(xAt(i), baseY(i))) continue
            val weight = (1f + cos((i - center) * 1.5707963f)) * 0.5f
            val limit = maxDepth * capacity[i]
            if (depth[i] >= limit) continue
            val next = min(limit, depth[i] + amount * weight)
            if (next > depth[i]) {
                depth[i] = next
                deepest = max(deepest, next)
                changed = true
            }
        }
        if (!changed) return
        val slopeLimit = max(0.8f, 0.6f * stepX / scaleX)
        for (i in start until end) {
            val difference = depth[i] - depth[i + 1]
            if (abs(difference) <= slopeLimit || !visible(xAt(i), baseY(i)) || !visible(xAt(i + 1), baseY(i + 1))) continue
            val high = if (difference > 0f) i else i + 1
            val low = if (difference > 0f) i + 1 else i
            val transfer = (abs(difference) - slopeLimit) / 2f
            depth[high] -= transfer
            depth[low] = max(depth[low], min(maxDepth * capacity[low], depth[low] + transfer))
        }
        hasSnow = true
        revision++
    }

    /** Earliest intersection of a swept circle with the upward-facing sides and tips of the polyline. */
    inline fun firstContact(x: Float, y: Float, dx: Float, dy: Float, r: Float, visible: (Float, Float) -> Boolean): Float {
        var first = Float.POSITIVE_INFINITY
        if (!stationary || max(y, y + dy) + r < top - deepest * scaleY || min(y, y + dy) - r > top + cornerY) return first
        val minX = min(x, x + dx) - r
        val maxX = max(x, x + dx) + r
        if (maxX < left || minX > left + width) return first
        val start = ((minX - left) / stepX).toInt().coerceIn(0, sampleCount - 2)
        val end = ((maxX - left) / stepX).toInt().coerceIn(start, sampleCount - 2)
        val speed2 = dx * dx + dy * dy
        if (speed2 == 0f) return first
        for (i in start..end + 1) {
            val ax = xAt(i)
            val ay = snowY(i)
            val ox = x - ax
            val oy = y - ay
            if (i <= end) {
                val sy = snowY(i + 1) - ay
                val length = sqrt(stepX * stepX + sy * sy)
                val nx = sy / length
                val ny = -stepX / length
                val speed = dx * nx + dy * ny
                if (speed < 0f) {
                    val time = (r - ox * nx - oy * ny) / speed
                    if (time in 0f..1f && time < first) {
                        val hitX = x + dx * time - nx * r
                        if (hitX >= ax && hitX <= ax + stepX && visible(hitX, baseYAt(hitX))) {
                            contactX = hitX
                            first = time
                        }
                    }
                }
            }
            val dot = ox * dx + oy * dy
            if (dot >= 0f) continue
            val discriminant = dot * dot - speed2 * (ox * ox + oy * oy - r * r)
            if (discriminant < 0f) continue
            val time = (-dot - sqrt(discriminant)) / speed2
            if (time in 0f..1f && time < first && oy + time * dy <= 0f && visible(ax, baseY(i))) {
                contactX = ax
                first = time
            }
        }
        return first
    }
}
