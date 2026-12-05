package com.shiguang.baby.ui.components.snow

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class SnowSimulationTest {
    private fun surface(key: String, x: Float, y: Float, w: Float, h: Float, r: Float = 0f) =
        SnowSurface(key).apply { place(x, y, w, h, r, 1f, 1f) }

    private fun frame(sim: SnowSimulation, surfaces: List<SnowSurface>, particles: Int = 0) =
        sim.step(1f / 60, 300f, 400f, surfaces, particles, 6f, 12f)

    private fun depth(s: SnowSurface, index: Int) = s.baseY(index) - s.snowY(index)

    @Test
    fun diagonalSweepLandsOnceOnEarliestSurfaceEvenWhenEndpointMissesIt() {
        val sim = SnowSimulation(seed = 2)
        val upper = surface("upper", 40f, 60f, 80f, 20f)
        val lower = surface("lower", 100f, 100f, 100f, 20f)
        val cards = listOf(lower, upper)
        repeat(2) { frame(sim, cards) }

        assertTrue(sim.landIfHit(0f, 0f, 200f, 160f, 2f, cards, 300f, 400f, 12f))
        assertTrue(upper.hasSnow)
        assertFalse(lower.hasSnow)
        assertTrue((0 until upper.sampleCount).filter { depth(upper, it) > 0f }
            .all { upper.xAt(it) in 55f..90f })
    }

    @Test
    fun radiusTouchesBeforeCenterAndRecycledFlakeCannotLandTwice() {
        val sim = SnowSimulation(seed = 4)
        val card = surface("card", 0f, 80f, 180f, 100f)
        val cards = listOf(card)
        repeat(2) { frame(sim, cards, 4) }
        val flake = sim.flakes.first { it.near }
        flake.x = 80f
        flake.y = 80f - flake.radius - 0.05f
        frame(sim, cards, 4)
        assertTrue(flake.y < 0f)
        assertTrue(card.hasSnow)
        val landed = (0 until card.sampleCount).map { depth(card, it) }
        frame(sim, cards, 4)
        assertEquals(landed, (0 until card.sampleCount).map { depth(card, it) })
    }

    @Test
    fun visibleBottomEdgeReceivesSnowBeforeAnOvershootingFlakeIsRecycled() {
        val sim = SnowSimulation(seed = 4)
        val card = surface("bottom", 0f, 399.9f, 160f, 100f)
        val cards = listOf(card)
        repeat(2) { sim.step(0.016f, 300f, 400f, cards, 1, 0f, 12f, 0.1f, 0.1f) }
        sim.flakes[0].x = 80f
        sim.flakes[0].y = 399.6f
        sim.step(1f / 30, 300f, 400f, cards, 1, 0f, 12f, 0.1f, 0.1f)
        assertTrue(card.hasSnow)
    }

    @Test
    fun roundedEdgeAndResamplingFollowLocalCoordinatesAndScale() {
        val sim = SnowSimulation(seed = 3)
        val s = surface("rounded", 0f, 100f, 100f, 100f, 20f)
        val cards = listOf(s)
        repeat(2) { frame(sim, cards) }
        assertEquals(120f, s.baseY(0), 0.001f)
        assertEquals(100f, s.baseY(s.sampleCount / 2), 0.001f)
        repeat(4) { assertTrue(sim.landIfHit(50f, 60f, 50f, 110f, 2f, cards, 300f, 400f, 12f)) }
        val initial = depth(s, s.sampleCount / 2)
        assertTrue(initial > 0f)
        s.place(5f, 110f, 300f, 200f, 20f, 1.5f, 2f)
        assertEquals(150f, s.baseY(0), 0.001f)
        assertEquals(initial * 2f, depth(s, s.sampleCount / 2), 0.01f)
        frame(sim, cards)
        assertFalse(sim.landIfHit(155f, 60f, 155f, 140f, 2f, cards, 300f, 400f, 12f))
        frame(sim, cards)
        assertTrue(sim.landIfHit(155f, 60f, 155f, 140f, 2f, cards, 300f, 400f, 12f))
    }

    @Test
    fun fiveMinutesOfEnvironmentHonorsOverlapViewportAndStableTaperedLimit() {
        val sim = SnowSimulation(seed = 5)
        val back = surface("back", -40f, 120f, 230f, 60f)
        val front = surface("front", 100f, 100f, 175f, 65f)
        val offscreen = surface("above", 0f, -10f, 200f, 60f)
        val lower = surface("below front", 100f, 250f, 175f, 65f)
        val cards = listOf(back, front, offscreen, lower)
        repeat(60 * 300) { frame(sim, cards) }
        val open = (0 until back.sampleCount).filter { back.xAt(it) in 20f..80f }
        assertTrue(open.all { depth(back, it) in 3f..12f })
        assertTrue(open.map { depth(back, it) }.distinct().size > 1)
        assertTrue((0 until back.sampleCount).filter { back.xAt(it) < 0f || back.xAt(it) >= 100f }
            .all { depth(back, it) == 0f })
        assertFalse(offscreen.hasSnow)
        assertTrue(lower.hasSnow)
        assertEquals(0f, depth(front, 0))
        assertEquals(0f, depth(front, front.sampleCount - 1))
        assertTrue((0 until front.sampleCount).all { depth(front, it) in 0f..12f })
        front.clear()
        assertFalse(front.hasSnow)
    }

    @Test
    fun seedAndPoolSurviveParticleCountChanges() {
        val a = SnowSimulation(seed = 6)
        val b = SnowSimulation(seed = 6)
        repeat(2) {
            frame(a, emptyList(), 200)
            frame(b, emptyList(), 200)
        }
        assertEquals(120, a.flakes.size)
        assertEquals(a.flakes.map { it.x to it.y }, b.flakes.map { it.x to it.y })
        val last = a.flakes.last()
        frame(a, emptyList(), 2)
        assertEquals(2, a.flakes.size)
        frame(a, emptyList(), 120)
        assertSame(last, a.flakes.last())
    }

    @Test
    fun loweringHeightLimitSettlesToTheNewLocalProfileEvenForAShallowCap() {
        val reference = surface("resize", 0f, 100f, 100f, 100f)
        val actual = surface("resize", 0f, 100f, 100f, 100f)
        reference.deposit(50f, 2f, 2f) { _, _ -> true }
        val middle = reference.sampleCount / 2
        val limit = depth(reference, middle)
        actual.deposit(50f, (2f + limit) / 2f, 12f) { _, _ -> true }
        assertTrue(depth(actual, middle) > limit)
        val before = actual.revision
        repeat(60) { actual.beginFrame(2f, 1f / 60) }
        assertEquals(limit, depth(actual, middle), 0.001f)
        assertTrue(actual.revision > before)
    }
}
