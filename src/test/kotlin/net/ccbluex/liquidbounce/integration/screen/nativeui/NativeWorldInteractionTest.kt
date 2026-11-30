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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.ccbluex.liquidbounce.render.engine.font.WorldTextClip
import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NativeWorldInteractionTest {

    @Test
    fun `drag keeps the grabbed header point on the crosshair and faces the player`() {
        val eye = Vec3(4.0, 72.0, -3.0)
        val direction = Vec3(0.35, 0.22, -0.91).normalize()
        val distance = 4.25
        val grab = 31f to 22f
        val pose = WorldCardDrag.solve(
            eye, direction, distance, grab.first, grab.second,
            CardLayout.CARD_WIDTH, CardLayout.CARD_HEIGHT, 2.4f, 0f,
        )

        val radians = Math.toRadians(pose.yawDegrees.toDouble())
        val normal = Vec3(cos(radians), 0.0, sin(radians))
        val right = Vec3(0.0, 1.0, 0.0).cross(normal).normalize()
        val unit = 2.4 / CardLayout.CARD_HEIGHT
        val grabbedWorld = pose.centre
            .add(right.scale((grab.first - CardLayout.CARD_WIDTH / 2f) * unit))
            .add(0.0, (CardLayout.CARD_HEIGHT / 2f - grab.second) * unit, 0.0)
        val expected = eye.add(direction.scale(distance))

        assertEquals(expected.x, grabbedWorld.x, 1.0E-5)
        assertEquals(expected.y, grabbedWorld.y, 1.0E-5)
        assertEquals(expected.z, grabbedWorld.z, 1.0E-5)
        assertTrue(normal.dot(eye.subtract(pose.centre)) > 0.0)
    }

    @Test
    fun `border resize is proportional and clamped`() {
        assertEquals(1.4f, resizedCardScale(1f, 100.0, 140.0))
        assertEquals(MIN_CARD_SCALE, resizedCardScale(1f, 100.0, 1.0))
        assertEquals(MAX_CARD_SCALE, resizedCardScale(1f, 100.0, 1000.0))
        assertEquals(1f, resizedCardScale(1f, 0.0, 100.0))
    }

    @Test
    fun `text clip cuts both geometry and atlas coordinates`() {
        val source = floatArrayOf(10f, 20f, 30f, 40f, 0.2f, 0.4f, 0.8f, 0.9f)
        val target = FloatArray(8)
        val clipped = WorldTextClip(15f, 25f, 27f, 36f).clipQuad(source, target)

        assertTrue(clipped)
        assertEquals(listOf(15f, 25f, 27f, 36f), target.take(4))
        assertEquals(0.35f, target[4], 1.0E-5f)
        assertEquals(0.525f, target[5], 1.0E-5f)
        assertEquals(0.71f, target[6], 1.0E-5f)
        assertEquals(0.8f, target[7], 1.0E-5f)
        assertFalse(WorldTextClip(31f, 20f, 40f, 30f).clipQuad(source, target))
    }
}
