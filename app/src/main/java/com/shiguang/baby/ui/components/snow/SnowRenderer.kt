package com.shiguang.baby.ui.components.snow

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import kotlin.math.sqrt

internal class SnowRenderer {
    private val capPath = Path()
    private val edgePath = Path()
    private var xs = FloatArray(0)
    private var tops = FloatArray(0)
    private var bottoms = FloatArray(0)
    private var edgeTops = FloatArray(0)

    fun DrawScope.drawFlakes(flakes: List<Snowflake>, color: Color) {
        for (index in flakes.indices) {
            val flake = flakes[index]
            val radius = flake.radius * density
            val x = flake.x * density
            val y = flake.y * density
            if (radius <= 0f || flake.alpha <= 0f || x + radius < 0f || y + radius < 0f ||
                x - radius > size.width || y - radius > size.height
            ) continue

            val alpha = flake.alpha * if (flake.near) 1f else 0.75f
            if (flake.near && flake.radius >= 2f && index % 5 == 0) {
                val stroke = radius * 0.36f
                val dx = radius * 0.866f
                val dy = radius * 0.5f
                drawLine(color, Offset(x, y - radius), Offset(x, y + radius), stroke, StrokeCap.Round, alpha = alpha)
                drawLine(color, Offset(x - dx, y - dy), Offset(x + dx, y + dy), stroke, StrokeCap.Round, alpha = alpha)
                drawLine(color, Offset(x - dx, y + dy), Offset(x + dx, y - dy), stroke, StrokeCap.Round, alpha = alpha)
            } else {
                drawCircle(color, radius, Offset(x, y), alpha = alpha)
            }
        }
    }

    fun DrawScope.drawCap(surface: SnowSurface, cornerRadius: Dp, fill: Color, edge: Color) {
        val count = surface.sampleCount
        if (!surface.hasSnow || count < 2 || size.minDimension <= 0f) return
        val radiusPx = cornerRadius.toPx().coerceIn(0f, size.minDimension * 0.5f)

        if (xs.size < count) {
            xs = FloatArray(count)
            tops = FloatArray(count)
            bottoms = FloatArray(count)
            edgeTops = FloatArray(count)
        }
        for (i in 0 until count) {
            // The card may have been resized since the last simulation frame.
            val x = i.toFloat() / (count - 1) * size.width
            val distanceToEdge = minOf(x, size.width - x)
            val basePx = if (distanceToEdge < radiusPx) {
                val dx = radiusPx - distanceToEdge
                radiusPx - sqrt((radiusPx * radiusPx - dx * dx).coerceAtLeast(0f))
            } else 0f
            val depthPx = surface.localDepthAt(i) * density
            val lipPx = minOf(2f * density, depthPx * 0.35f)
            xs[i] = x
            tops[i] = basePx - depthPx
            bottoms[i] = basePx + lipPx
            edgeTops[i] = bottoms[i] - minOf(0.65f * density, lipPx)
        }

        capPath.rewind()
        edgePath.rewind()
        var start = -1
        for (i in 0 until count) {
            // Split at dry or invalid gaps. The dry sample adjacent to a mound tapers its tip.
            val next = i + 1
            val snowySpan = next < count && validSample(i) && validSample(next) && xs[next] > xs[i] &&
                (bottoms[i] > tops[i] || bottoms[next] > tops[next])
            if (snowySpan && start < 0) start = i
            if (!snowySpan && start >= 0) {
                capPath.addBand(start, i, tops)
                edgePath.addBand(start, i, edgeTops)
                start = -1
            }
        }
        drawPath(capPath, fill)
        drawPath(edgePath, edge)
    }

    private fun validSample(i: Int) = xs[i].isFinite() && tops[i].isFinite() && bottoms[i].isFinite()

    private fun Path.addBand(start: Int, end: Int, upper: FloatArray) {
        moveTo(xs[start], upper[start])
        traceCurve(start, end, upper, 1)
        lineTo(xs[end], bottoms[end])
        traceCurve(end, start, bottoms, -1)
        close()
    }

    // Using the same midpoint curves on both contours keeps the lip inside the snow cap.
    private fun Path.traceCurve(start: Int, end: Int, ys: FloatArray, step: Int) {
        var i = start + step
        lineTo((xs[start] + xs[i]) * 0.5f, (ys[start] + ys[i]) * 0.5f)
        while (i != end) {
            val next = i + step
            quadraticTo(xs[i], ys[i], (xs[i] + xs[next]) * 0.5f, (ys[i] + ys[next]) * 0.5f)
            i = next
        }
        lineTo(xs[end], ys[end])
    }
}
