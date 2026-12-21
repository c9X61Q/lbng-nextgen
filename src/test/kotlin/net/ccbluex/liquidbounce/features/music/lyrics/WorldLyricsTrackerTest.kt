/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.music.lyrics

import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WorldLyricsTrackerTest {
    private val tracker = WorldLyricsTracker(Random(17))
    private val song = LyricTimeline(listOf(LyricLine(0, "first"), LyricLine(4000, "second")))
    private fun view(eye: Vec3 = Vec3.ZERO, sign: Double = 1.0) =
        LyricView(eye, Vec3.Z_AXIS.scale(sign), Vec3.X_AXIS.scale(sign), Vec3.Y_AXIS, 0.7, 1.6)

    private fun frame(ms: Long, camera: LyricView = view(), position: Long = ms,
                      settings: LyricTracking = LyricTracking(), visible: (Vec3) -> Boolean = { true }) =
        tracker.update(song, position, null, camera, settings, ms * 1_000_000, visible = visible)

    @Test
    fun `small movements preserve parallax but turning around recovers the same active line`() {
        val first = frame(0).single()
        val original = first.point.center
        assertEquals(original, frame(50, view(Vec3(0.05, 0.0, 0.0))).single().point.center)
        val turned = frame(100, view(sign = -1.0)).single()
        assertSame(first, turned)
        assertTrue(turned.point.center.z < 0.0)
        assertEquals(4000L, turned.endAt)
    }

    @Test
    fun `fast diagonal ascent and forward travel keep the whole line in view even during paused playback`() {
        for (i in 0..100) {
            val eye = Vec3(i * 0.22, i * 0.35, i * 0.6)
            val point = frame(i * 16L, view(eye), position = 50).single().point
            val delta = point.center.subtract(eye)
            assertTrue(delta.z in 3.0..10.0)
            assertTrue(abs(delta.x) + point.distance * 0.4 < delta.z * 1.12)
            assertTrue(abs(delta.y) < delta.z * 0.7)
        }
    }

    @Test
    fun `after singing only the next line follows and the old anchor expires on audio time`() {
        val first = frame(3999).single().point
        val both = frame(4010, view(sign = -1.0))
        assertEquals(first, both.first().point)
        assertTrue(both.last().point.center.z < 0.0)
        assertTrue(frame(5625).first().brightness > 1.3f)
        assertTrue(frame(5625).last().point.center.z > 0.0)
        assertEquals(listOf(1), frame(6000).map { it.index })
    }

    @Test
    fun `persistent occlusion moves an existing anchor inside the wall without changing the cue`() {
        val original = frame(0).single()
        assertTrue(original.point.center.z > 3.0)
        repeat(10) { frame(50L + it * 50) { p -> p.z < 2.0 } }
        assertSame(original, frame(550) { it.z < 2.0 }.single())
        assertTrue(original.point.center.z in 0.1..2.0)
    }

    @Test
    fun `fixed mode leaves the lyric behind even after a half turn`() {
        val fixed = LyricTracking(placement = LyricPlacement.FIXED)
        val original = frame(0, settings = fixed).single().point
        assertEquals(original, frame(50, view(sign = -1.0), settings = fixed).single().point)
    }

    @Test
    fun `a blocked HUD fallback does not send an otherwise readable line jumping every check`() {
        fun crowded(ms: Long) = tracker.update(song, ms, null, view(), LyricTracking(), ms * 1_000_000,
            overlapsHud = { _, _, _, _ -> true }, visible = { true }).single().point.center
        val initial = crowded(0)
        for (i in 1..10) assertEquals(initial, crowded(i * 100L))
    }

    @Test
    fun `a sustained turn keeps the line off the crosshair and stops moving when the camera stops`() {
        fun turning(angle: Double) = LyricView(Vec3.ZERO, Vec3(sin(angle), 0.0, cos(angle)),
            Vec3(cos(angle), 0.0, -sin(angle)), Vec3.Y_AXIS, 0.7, 1.6)
        for (i in 0..120) {
            val camera = turning(i * 0.08)
            val point = frame(i * 16L, camera).single().point
            val offset = point.center
            val depth = offset.dot(camera.forward)
            assertTrue(abs(offset.dot(camera.right)) + point.distance * 0.4 < 1.12 * depth)
            assertTrue(abs(offset.y) > 0.09 * depth)
        }
        val stopped = turning(120 * 0.08)
        val held = frame(1940, stopped).single().point
        assertEquals(held, frame(2200, stopped).single().point)
    }

    @Test
    fun `short custom linger still brightens twice and never before the line ends`() {
        val short = LyricTracking(lingerMillis = 400)
        fun brightness(ms: Long) = frame(ms, settings = short).first().brightness
        assertEquals(1f, brightness(3990))
        assertTrue(brightness(4100) > 1.3f)
        assertEquals(1f, brightness(4200))
        assertTrue(brightness(4300) > 1.3f)
        assertEquals(listOf(1), frame(4400, settings = short).map { it.index })
    }
}
