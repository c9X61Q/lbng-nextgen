/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.utils.aiming

import kotlin.math.abs
import kotlin.math.sqrt
import kotlin.math.tan
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The ray a cursor casts, checked without a client.
 *
 * Every assertion here is about a sign, because that is the only way this goes wrong: the first version of the cursor
 * picker derived the camera rotation by hand, assumed pitch grows upwards as a textbook rotation does, and sent the ray
 * at the sky while the player was looking at the ground. A ray that points the wrong way does not throw and does not
 * look broken in code review - it just never hits the block the player is pointing at.
 */
class CursorRayTest {

    private val fov = 70.0
    private val aspect = 16.0 / 9.0

    @Test
    fun `the middle of the screen looks where the camera looks`() {
        val straightAhead = cursorRay(0.0, 0.0, aspect, fov, yRot = 0f, xRot = 0f)
        // Yaw 0 is south, +z, in this game.
        assertEquals(1.0, straightAhead.z, 0.001)
        assertEquals(0.0, straightAhead.x, 0.001)
        assertEquals(0.0, straightAhead.y, 0.001)
    }

    @Test
    fun `looking down sends the ray down, not up`() {
        // This is the exact failure the first version had: the camera pitched down 55 degrees produced a ray whose y
        // was *positive*, so it went into the sky and hit nothing.
        val down = cursorRay(0.0, 0.0, aspect, fov, yRot = 0f, xRot = 55f)
        assertTrue(down.y < -0.5, "a camera pitched 55 degrees down cast a ray at y=${down.y}")

        val up = cursorRay(0.0, 0.0, aspect, fov, yRot = 0f, xRot = -55f)
        assertTrue(up.y > 0.5, "a camera pitched 55 degrees up cast a ray at y=${up.y}")
    }

    @Test
    fun `the top of the screen is above the middle, and the right edge is to the right`() {
        val middle = cursorRay(0.0, 0.0, aspect, fov, yRot = 0f, xRot = 0f)
        val top = cursorRay(0.0, 1.0, aspect, fov, yRot = 0f, xRot = 0f)
        assertTrue(top.y > middle.y, "the top of the screen must aim above the centre")

        // Looking south (+z) with the world's up as +y, screen-right is world -x.
        val right = cursorRay(1.0, 0.0, aspect, fov, yRot = 0f, xRot = 0f)
        assertTrue(right.x < middle.x, "the right edge of the screen aimed at world +x while facing south")
        assertTrue(abs(right.x) > abs(middle.x), "the right edge did not move off the centre")
    }

    @Test
    fun `turning left moves the ray left with the camera`() {
        // Yaw grows to the left in this game, so the same screen point has to end up on the other side of +z.
        val facingSouth = cursorRay(0.0, 0.0, aspect, fov, yRot = 0f, xRot = 0f)
        val facingEast = cursorRay(0.0, 0.0, aspect, fov, yRot = -90f, xRot = 0f)
        assertTrue(facingEast.x > facingSouth.x, "turning a quarter to the east did not turn the ray east")
        assertEquals(1.0, facingEast.x, 0.001, "a quarter turn east should look straight along +x")
    }

    @Test
    fun `the field of view widens the edge of the screen`() {
        val narrow = cursorRay(1.0, 0.0, aspect, 30.0, 0f, 0f)
        val wide = cursorRay(1.0, 0.0, aspect, 110.0, 0f, 0f)
        // A wider field means the edge of the screen is further round from the centre.
        assertTrue(abs(wide.x) > abs(narrow.x), "a wider field did not push the edge further out")
    }

    @Test
    fun `the ray is a unit vector whatever the input`() {
        for (x in listOf(-1.0, -0.4, 0.0, 0.7, 1.0)) {
            for (y in listOf(-1.0, 0.0, 0.9)) {
                for (yaw in listOf(0f, 45f, -135f, 179f)) {
                    for (pitch in listOf(-90f, 0f, 60f)) {
                        val ray = cursorRay(x, y, aspect, fov, yaw, pitch)
                        assertEquals(1.0, ray.length(), 0.0001, "ray at ($x, $y, $yaw, $pitch) is not normalised")
                    }
                }
            }
        }
    }

    @Test
    fun `a degenerate up axis does not produce a NaN ray`() {
        // Looking straight down makes cross(up) vanish, which is the classic way a look-vector basis turns into NaN.
        val down = cursorRay(0.0, 0.0, aspect, fov, yRot = 0f, xRot = 90f)
        assertTrue(down.x.isFinite() && down.y.isFinite() && down.z.isFinite(), "straight down gave a non-finite ray")
        assertTrue(down.y < 0.0, "straight down must still aim down: $down")
    }

    @Test
    fun `the horizontal field is round rather than stretched`() {
        // The edge of the screen sits at `tan(fov/2) * aspect` off the axis before normalisation, so its *direction*
        // after normalisation is that over the hypotenuse. A viewport twice as wide has to put the edge twice as far
        // out in tangent space, which is what "round field" means.
        val tanHalf = tan(Math.toRadians(fov / 2.0))
        val wide = cursorRay(1.0, 0.0, 2.0, fov, 0f, 0f)
        val square = cursorRay(1.0, 0.0, 1.0, fov, 0f, 0f)

        val wideOffset = tanHalf * 2.0
        val expectedWide = wideOffset / sqrt(1.0 + wideOffset * wideOffset)
        assertEquals(expectedWide, abs(wide.x), 1e-9, "the horizontal edge is not at the aspect-scaled angle")
        assertTrue(abs(square.x) < abs(wide.x), "the square viewport should have a narrower horizontal field")
    }
}
