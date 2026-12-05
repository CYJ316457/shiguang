package com.shiguang.baby.ui.components.snow

import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.shiguang.baby.BuildConfig

/** 在实际卡片边界、圆角裁切之前添加。key 应唯一；表面重叠时 layer 越大越靠前，需与实际绘制顺序一致。 */
@Composable
fun Modifier.snowSurface(key: String, cornerRadius: Dp = 0.dp, layer: Int = 0): Modifier {
    val style = LocalSnowStyle.current ?: return this
    require(cornerRadius.value.isFinite() && cornerRadius >= 0.dp)
    return this then SnowSurfaceElement(style, key, cornerRadius, layer)
}

private data class SnowSurfaceElement(val style: SnowStyle, val key: String, val radius: Dp, val layer: Int) :
    ModifierNodeElement<SnowSurfaceNode>() {
    override fun create() = SnowSurfaceNode(style, key, radius, layer)
    override fun update(node: SnowSurfaceNode) = node.update(style, key, radius, layer)
    override fun InspectorInfo.inspectableProperties() {
        name = "snowSurface"
        properties["key"] = key
        properties["cornerRadius"] = radius
        properties["layer"] = layer
    }
}

internal class SnowSurfaceNode(
    private var style: SnowStyle,
    private var key: String,
    var cornerRadius: Dp,
    var layer: Int
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    var coordinates: LayoutCoordinates? = null
        private set
    var surface: SnowSurface? = null
        private set
    private var revision = -1
    private var conflictFrames = 0

    override fun onAttach() = register()
    override fun onDetach() {
        unregister()
        coordinates = null
    }
    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        this.coordinates = coordinates
    }

    fun update(newStyle: SnowStyle, newKey: String, radius: Dp, newLayer: Int) {
        val rebind = newStyle.state !== style.state || key != newKey
        if (isAttached && rebind) unregister()
        key = newKey
        style = newStyle
        cornerRadius = radius
        if (layer != newLayer) style.state.orderChanged = true
        layer = newLayer
        if (isAttached && rebind) register()
    }

    private fun register() {
        val state = style.state
        // 新节点可能先于旧节点卸载。保留旧节点登记，避免把同一份雪画两遍。
        state.nodes.lastOrNull { it.key == key }?.let {
            it.surface = null
            it.conflictFrames = 0
            it.invalidateDraw()
        }
        state.nodes.add(this)
        state.orderChanged = true
        takeOwnership()
    }

    private fun takeOwnership() {
        surface = style.state.cache.acquire(key, this)
        revision = -1
        conflictFrames = 0
        invalidateDraw()
    }

    fun checkDuplicate() {
        if (conflictFrames >= 2) return
        val owner = style.state.nodes.lastOrNull { it.key == key } ?: return
        fun visible(n: SnowSurfaceNode) = n.coordinates?.let { it.isAttached && !it.boundsInWindow().isEmpty } == true
        conflictFrames = if (visible(this) && visible(owner)) conflictFrames + 1 else 0
        if (conflictFrames == 2) {
            val message = "同一 SnowfallBox 中有两个可见组件使用 snowSurface key=$key"
            if (BuildConfig.DEBUG) error(message) else Log.w("SnowfallBox", message)
        }
    }

    private fun unregister() {
        val state = style.state
        state.nodes.remove(this)
        state.orderChanged = true
        if (surface != null) {
            state.cache.release(key, this)
            state.nodes.lastOrNull { it.key == key }?.takeOwnership()
        }
        surface = null
        if (isAttached) invalidateDraw()
    }

    fun refreshCap() {
        val next = surface?.revision ?: return
        if (revision != next) {
            revision = next
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        val cap = surface ?: return
        if (cap.hasSnow) with(style.state.renderer) { drawCap(cap, cornerRadius, style.cap, style.edge) }
    }
}
