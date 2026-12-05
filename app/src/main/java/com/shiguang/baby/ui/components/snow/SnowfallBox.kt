package com.shiguang.baby.ui.components.snow

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.shiguang.baby.ui.theme.DarkSnowCap
import com.shiguang.baby.ui.theme.DarkSnowCapEdge
import com.shiguang.baby.ui.theme.DarkSnowParticle
import com.shiguang.baby.ui.theme.SnowCap
import com.shiguang.baby.ui.theme.SnowCapEdge
import com.shiguang.baby.ui.theme.SnowParticle
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

data class SnowfallConfig(
    val intensity: Float = 1f,
    val windDpPerSecond: Float = 6f,
    val maxDepth: Dp = 12.dp,
    val minRadius: Dp = 1.dp,
    val maxRadius: Dp = 3.dp,
    val particleColor: Color = Color.Unspecified,
    val capColor: Color = Color.Unspecified,
    val edgeColor: Color = Color.Unspecified
) {
    init {
        require(intensity.isFinite() && intensity >= 0 && windDpPerSecond.isFinite())
        require(maxDepth.value.isFinite() && maxDepth >= 0.dp)
        require(minRadius.value.isFinite() && maxRadius.value.isFinite() && minRadius > 0.dp && maxRadius >= minRadius)
    }
}

/** 一个容器独占一个 state。暂停保留雪帽，清雪后仍可继续飘雪。 */
class SnowfallState internal constructor() {
    var paused by mutableStateOf(false)
        private set
    fun pause() { paused = true }
    fun resume() { paused = false }
    fun clearSnow() {
        cache.clearSnow()
        nodes.forEach { it.refreshCap() }
    }

    internal val renderer = SnowRenderer()
    internal val simulation = SnowSimulation()
    internal val cache = SnowSurfaceCache()
    internal val nodes = ArrayList<SnowSurfaceNode>()
    // 与登记顺序分开：后者用于 Lazy 列表的新旧节点交接。
    private val drawOrder = ArrayList<SnowSurfaceNode>()
    internal var orderChanged = true
    private val visible = ArrayList<SnowSurface>()
    internal var frame by mutableIntStateOf(0)
        private set

    internal fun step(root: LayoutCoordinates, density: Float, dt: Float, config: SnowfallConfig) {
        val width = root.size.width / density
        val height = root.size.height / density
        if (width <= 0f || height <= 0f) return
        visible.clear()
        if (orderChanged) {
            drawOrder.clear()
            drawOrder.addAll(nodes)
            drawOrder.sortBy { it.layer }
            orderChanged = false
        }
        for (i in drawOrder.indices) {
            val node = drawOrder[i]
            val surface = node.surface
            if (surface == null) {
                node.checkDuplicate()
                continue
            }
            val child = node.coordinates ?: continue
            if (!child.isAttached || child.size.width <= 0 || child.size.height <= 0) continue
            val origin = root.localPositionOf(child, Offset.Zero)
            val end = root.localPositionOf(child, Offset(child.size.width.toFloat(), child.size.height.toFloat()))
            if (end.x <= origin.x || end.y <= origin.y || end.x < 0 || origin.x >= root.size.width ||
                end.y < 0 || origin.y - config.maxDepth.value * density > root.size.height) {
                surface.markMoved()
                continue
            }
            val w = end.x - origin.x
            val h = end.y - origin.y
            surface.place(origin.x / density, origin.y / density, w / density, h / density,
                node.cornerRadius.value, w / child.size.width, h / child.size.height)
            visible.add(surface)
        }
        val count = (72f * (width / 360f) * (height / 800f) * config.intensity).coerceIn(0f, 120f).roundToInt()
        simulation.step(dt, width, height, visible, count, config.windDpPerSecond, config.maxDepth.value,
            config.minRadius.value, config.maxRadius.value)
        for (i in nodes.indices) nodes[i].refreshCap()
        frame++
    }
}

@Composable
fun rememberSnowfallState(): SnowfallState = remember { SnowfallState() }

internal data class SnowStyle(val state: SnowfallState, val cap: Color, val edge: Color)
internal val LocalSnowStyle = staticCompositionLocalOf<SnowStyle?> { null }

/** 自由落雪位于内容后方，标记 snowSurface 的子组件在自己的顶边绘制已落下的雪。 */
@Composable
fun SnowfallBox(
    modifier: Modifier = Modifier,
    state: SnowfallState = rememberSnowfallState(),
    enabled: Boolean = true,
    config: SnowfallConfig = SnowfallConfig(),
    content: @Composable BoxScope.() -> Unit
) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val particle = config.particleColor.orTheme(dark, SnowParticle, DarkSnowParticle)
    val style = if (enabled) SnowStyle(state, config.capColor.orTheme(dark, SnowCap, DarkSnowCap),
        config.edgeColor.orTheme(dark, SnowCapEdge, DarkSnowCapEdge)) else null
    val owner = LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    val currentConfig by rememberUpdatedState(config)
    val viewport = remember { arrayOfNulls<LayoutCoordinates>(1) }
    var viewportVisible by remember { mutableStateOf(false) }
    var showParticles by remember(state) { mutableStateOf(false) }

    LaunchedEffect(state, enabled, owner, density) {
        if (!enabled) return@LaunchedEffect
        val motion = coroutineContext[MotionDurationScale]
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            snapshotFlow { viewportVisible && (motion?.scaleFactor ?: 1f) > 0f && !state.paused && currentConfig.intensity > 0f }
                .collectLatest { running ->
                    if (!running) return@collectLatest
                    showParticles = true
                    try {
                        var previous = 0L
                        var deadline = 0L
                        while (isActive) withFrameNanos { now ->
                            if (now < deadline) return@withFrameNanos
                            val delta = if (previous == 0L) 0f else ((now - previous) / 1e9f).coerceIn(0f, 1f / 30f)
                            previous = now
                            val interval = 1_000_000_000L / 60
                            deadline = if (now - deadline >= interval) now + interval else deadline + interval
                            viewport[0]?.takeIf { it.isAttached }?.let { state.step(it, density, delta, currentConfig) }
                        }
                    } finally {
                        showParticles = false
                    }
                }
        }
    }
    CompositionLocalProvider(LocalSnowStyle provides style) {
        Box(modifier.clipToBounds().onGloballyPositioned {
            viewport[0] = it
            viewportVisible = !it.boundsInWindow().isEmpty
        }) {
            if (enabled && showParticles) Canvas(Modifier.matchParentSize()) {
                state.frame // 仅让背景画布观察帧变化。
                with(state.renderer) { drawFlakes(state.simulation.flakes, particle) }
            }
            content()
        }
    }
}

private fun Color.orTheme(dark: Boolean, light: Color, night: Color) =
    if (this == Color.Unspecified) (if (dark) night else light) else this
