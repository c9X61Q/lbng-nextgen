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
package net.ccbluex.liquidbounce.utils.world

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The landing search behind the pearl rescue, checked on a synthetic world.
 *
 * Two properties matter in use and neither shows up as a crash: the search has to find the *nearest* land rather than
 * whichever column the loop happened to reach first, and it has to be able to demand a platform, because a pearl that
 * lands on a lone block rolls off and the rescue is worse than useless.
 */
class LandingSpotsTest {

    /** A world made of the columns listed, with an optional set of columns marked as platform. */
    private class FakeProbe(
        private val ground: Map<Pair<Int, Int>, Int>,
        private val platforms: Set<Pair<Int, Int>> = emptySet(),
    ) : LandingProbe {
        override fun standableY(x: Int, z: Int, fromY: Int, floorY: Int): Int? {
            val y = ground[x to z] ?: return null
            return if (y in floorY..fromY) y else null
        }

        override fun isPlatform(x: Int, y: Int, z: Int): Boolean = (x to z) in platforms
    }

    @Test
    fun `the column under the player wins over anything around it`() {
        val probe = FakeProbe(mapOf((0 to 0) to 60, (0 to 3) to 60, (2 to 0) to 60))
        val spot = LandingSpots.nearest(0.5, 0.5, radius = 4, fromY = 70, floorY = 0, requirePlatform = false, probe)
        assertEquals(0 to 60, spot!!.x to spot.y)
    }

    @Test
    fun `the nearest ring wins even when a farther ring holds a closer cell`() {
        // The cell in ring 1 is further away in true distance than one in ring 2 could be, but ring 1 has to win: the
        // search promises the nearest land, and rings are the metric it promises it in.
        val probe = FakeProbe(mapOf((0 to 1) to 60, (2 to 2) to 60))
        val spot = LandingSpots.nearest(0.5, 0.5, radius = 4, fromY = 70, floorY = 0, requirePlatform = false, probe)
        assertEquals(0 to 1, spot!!.x to spot.z)
    }

    @Test
    fun `a platform is required when asked for`() {
        val lone = mapOf((0 to 0) to 60, (3 to 0) to 61)
        // 3,0 is solid ground but no platform; 0,0 is neither.
        val probe = FakeProbe(lone, platforms = setOf(3 to 0))
        val spot = LandingSpots.nearest(0.5, 0.5, radius = 5, fromY = 70, floorY = 0, requirePlatform = true, probe)
        assertEquals(3 to 0, spot!!.x to spot.z)
    }

    @Test
    fun `a lone block is refused when a platform is required`() {
        val probe = FakeProbe(mapOf((0 to 0) to 60))
        assertNull(
            LandingSpots.nearest(0.5, 0.5, radius = 5, fromY = 70, floorY = 0, requirePlatform = true, probe),
        )
        // The same world answers at once without the requirement, which is what makes the check above meaningful.
        assertEquals(
            0,
            LandingSpots.nearest(0.5, 0.5, radius = 5, fromY = 70, floorY = 0, requirePlatform = false, probe)?.x,
        )
    }

    @Test
    fun `nothing is returned outside the radius`() {
        val probe = FakeProbe(mapOf((0 to 9) to 60))
        assertNull(LandingSpots.nearest(0.5, 0.5, radius = 4, fromY = 70, floorY = 0, requirePlatform = false, probe))
    }

    @Test
    fun `a floor above the scan window is not land`() {
        // The ground is at y=90 but the search only looks down to 70, so from 60 there is nothing to land on.
        val probe = FakeProbe(mapOf((0 to 0) to 90))
        assertNull(LandingSpots.nearest(0.5, 0.5, radius = 2, fromY = 60, floorY = 0, requirePlatform = false, probe))
    }

    @Test
    fun `candidates are ordered by ring and then by true distance`() {
        val probe = FakeProbe(
            mapOf(
                (0 to 0) to 60,
                (1 to 0) to 60, (0 to 1) to 60, (1 to 1) to 60,
                (2 to 0) to 60,
            ),
        )
        val order = LandingSpots
            .candidates(0.5, 0.5, radius = 2, fromY = 70, floorY = 0, requirePlatform = false, probe = probe)
            .map { it.x to it.z }
            .toList()

        assertEquals(0 to 0, order.first(), "the centre column has to come first")
        // Ring 1 is sorted by true distance: the diagonal corner is further than the two edges.
        assertEquals(setOf(1 to 0, 0 to 1), order.subList(1, 3).toSet())
        assertEquals(1 to 1, order[3])
        assertEquals(2 to 0, order.last())
        assertEquals(order.size, order.distinct().size, "a column was offered twice")
    }

    @Test
    fun `the search only looks at the columns it needs`() {
        // The lazy sequence has to stop being computed once the caller stops taking: the probe counts its calls, and a
        // caller that takes one candidate must not walk the whole disc.
        var lookups = 0
        val probe = object : LandingProbe {
            override fun standableY(x: Int, z: Int, fromY: Int, floorY: Int): Int? {
                lookups++
                return if (x == 0 && z == 0) 60 else null
            }

            override fun isPlatform(x: Int, y: Int, z: Int): Boolean = true
        }
        val first = LandingSpots
            .candidates(0.5, 0.5, radius = 12, fromY = 70, floorY = 0, requirePlatform = false, probe = probe)
            .first()
        assertEquals(0, first.x)
        // A 12-ring disc is 625 columns; taking the first candidate must cost a handful.
        assertTrue(lookups < 20, "taking one candidate cost $lookups lookups")
    }
}
