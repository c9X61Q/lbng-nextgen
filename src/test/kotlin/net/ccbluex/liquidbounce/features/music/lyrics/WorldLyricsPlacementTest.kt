/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.features.music.lyrics

import net.minecraft.world.phys.Vec3
import kotlin.test.Test
import kotlin.test.assertEquals

class WorldLyricsPlacementTest {
    @Test
    fun `plain lines linger two seconds after the next starts and rewind clears old lines`() {
        val lyrics = LyricTimeline(listOf(LyricLine(1000, "one"), LyricLine(1800, "two")))
        val display = FloatingLyrics()
        var calls = 0
        fun update(time: Long) = display.update(lyrics, time) {
            calls++
            LyricPoint(Vec3(calls.toDouble(), 0.0, 2.0), 2f)
        }.map { it.point.center.x }
        assertEquals(emptyList(), update(999))
        assertEquals(listOf(1.0), update(1000))
        assertEquals(listOf(1.0), update(1600))
        assertEquals(listOf(1.0, 2.0), update(1800))
        assertEquals(listOf(1.0, 2.0), update(3000))
        assertEquals(listOf(1.0, 2.0), update(3799))
        assertEquals(listOf(2.0), update(3800))
        assertEquals(listOf(3.0), update(1300))
        assertEquals(3, calls)
    }

    @Test
    fun `a long line lingers two seconds and brightens twice before it leaves`() {
        val lyrics = YrcParser.parse("[1000,8000](1000,3000,0)歌(4000,1200,0)声")
        val display = FloatingLyrics()
        var calls = 0
        fun cue(position: Long) = display.update(lyrics, position) {
            calls++
            LyricPoint(Vec3.ZERO, 2f)
        }.singleOrNull()
        fun state(position: Long) = cue(position)?.let { it.opacity to it.brightness }

        assertEquals(1f, cue(1000)?.opacity)
        assertEquals(1f, cue(2800)?.opacity)
        assertEquals(1f, cue(2800)?.opacity)
        assertEquals(1f, cue(4500)?.opacity)
        assertEquals(1f, cue(6000)?.opacity)
        assertEquals(1f, cue(7200)?.opacity)
        assertEquals(1f, cue(8000)?.opacity)
        assertEquals(1f, cue(10000)?.opacity)

        assertEquals(1f to 1f, state(10499))
        val firstPulse = checkNotNull(state(10625))
        val middle = checkNotNull(state(10750))
        val secondPulse = checkNotNull(state(10875))
        assertEquals(1f, firstPulse.first)
        assertEquals(1f, middle.first)
        assertEquals(1f, secondPulse.first)
        kotlin.test.assertTrue(firstPulse.second > 1.3f)
        assertEquals(1f, middle.second)
        kotlin.test.assertTrue(secondPulse.second > 1.3f)

        assertEquals(null, cue(11000))
        assertEquals(1, calls)
    }

    @Test
    fun `joining mid line still shows it and overlapping vocals finish independently`() {
        val lyrics = YrcParser.parse("[0,5000](0,5000,0)合唱\n[4000,400](4000,400,0)回应")
        val display = FloatingLyrics()
        fun lines(at: Long) = display.update(lyrics, at) {
            LyricPoint(Vec3.ZERO, 2f)
        }.map { it.line.text }
        assertEquals(listOf("合唱"), lines(3500))
        assertEquals(listOf("合唱", "回应"), lines(4000))
        assertEquals(listOf("合唱", "回应"), lines(5000))
        assertEquals(listOf("合唱", "回应"), lines(6399))
        assertEquals(listOf("合唱"), lines(6400))
        assertEquals(emptyList(), lines(7000))
    }

    @Test
    fun `the placement rejects walls and only accepts a visible point within the camera frustum`() {
        val view = LyricView(Vec3.ZERO, Vec3.Z_AXIS, Vec3.X_AXIS, Vec3.Y_AXIS, 0.75, 1.6)
        val random = kotlin.random.Random(35)
        assertEquals(null, view.pick(6.0, 0, random) { false })
        val positions = List(10) {
            checkNotNull(view.pick(6.0, 0, random) { it.z < 3.0 }).center
        }
        kotlin.test.assertTrue(positions.distinct().size > 1)
        for (point in positions) {
            kotlin.test.assertTrue(point.z in 0.5..3.0)
            kotlin.test.assertTrue(kotlin.math.abs(point.x) < point.z * 0.75 * 1.6)
            kotlin.test.assertTrue(point.y / point.z in -0.22..0.65)
        }
    }

    @Test
    fun `even the ends of long lines leave space for side HUDs and the crosshair`() {
        val view = LyricView(Vec3.ZERO, Vec3.Z_AXIS, Vec3.X_AXIS, Vec3.Y_AXIS, 0.7, 16.0 / 9.0)
        val random = kotlin.random.Random(17)
        repeat(100) {
            val point = checkNotNull(view.pick(6.0, 0, random) { true }).center
            val farEdge = kotlin.math.abs(point.x) + 0.4 * point.z
            kotlin.test.assertTrue(farEdge <= 0.66 * point.z * 0.7 * 16.0 / 9.0)
            kotlin.test.assertTrue(kotlin.math.abs(point.y) >= 0.16 * point.z * 0.7)
        }
    }

    @Test
    fun `a nearby wall can still leave room for a readable line`() {
        val view = LyricView(Vec3.ZERO, Vec3.Z_AXIS, Vec3.X_AXIS, Vec3.Y_AXIS, 0.75, 1.6)
        val point = checkNotNull(view.pick(16.0, 0, kotlin.random.Random(8)) { it.z < 0.9 })
        kotlin.test.assertTrue(point.center.z in 0.35..0.9)
    }

    @Test
    fun `world lyric width is limited even for long translations up close`() {
        val scale = lyricWorldScale(0.025f, 3.5f, 180f, 9500f)
        kotlin.test.assertTrue(scale * 9500f <= 3.5f * 0.81f)
        kotlin.test.assertTrue(lyricWorldScale(0.025f, 3.5f, 180f, 500f) * 180f < 0.32f)
    }

    @Test
    fun `small window respects user scale and clamps offsets to visible area`() {
        val regular = screenLyricBounds(640f, 360f, ScreenLyricsDock.BOTTOM)
        kotlin.test.assertTrue(regular.right - regular.x < 240f)
        val small = screenLyricBounds(640f, 360f, ScreenLyricsDock.BOTTOM, 0.5f, 0f, 0f)
        kotlin.test.assertTrue(small.scale < regular.scale)
        for (dock in ScreenLyricsDock.entries) {
            val moved = screenLyricBounds(320f, 240f, dock, 1.5f, -1f, 1f)
            kotlin.test.assertTrue(moved.x >= 0 && moved.right <= 320f && moved.y >= 0 && moved.bottom <= 240f)
        }
    }

    @Test
    fun `follow mode places lyrics in front of the player eyes`() {
        val position = WorldLyricsPlacement.resolve(
            followPlayer = true,
            eyePosition = Vec3(10.0, 65.0, -4.0),
            lookDirection = Vec3(0.0, 0.0, -1.0),
            fixedPosition = Vec3.ZERO,
            distance = 6.0,
            verticalOffset = 0.5,
        )

        assertEquals(Vec3(10.0, 65.5, -10.0), position)
    }

    @Test
    fun `the front third person view anchors lyrics along the reversed camera direction`() {
        val actualCamera = Vec3(0.0, 65.0, 4.0)
        val position = WorldLyricsPlacement.resolve(
            followPlayer = true,
            eyePosition = actualCamera,
            lookDirection = Vec3(0.0, 0.0, -1.0),
            fixedPosition = Vec3.ZERO,
            distance = 6.0,
            verticalOffset = 0.5,
        )
        assertEquals(Vec3(0.0, 65.5, -2.0), position)
    }

    @Test
    fun `fixed mode never moves the world anchor with the camera`() {
        val fixed = Vec3(120.5, 72.0, -30.5)
        val position = WorldLyricsPlacement.resolve(
            followPlayer = false,
            eyePosition = Vec3.ZERO,
            lookDirection = Vec3.X_AXIS,
            fixedPosition = fixed,
            distance = 6.0,
            verticalOffset = 2.0,
        )

        assertEquals(fixed, position)
    }
}
