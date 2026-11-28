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

import net.minecraft.world.level.material.MapColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The minimap's mapping from the world to pixels.
 *
 * Both halves have a failure that looks like nothing at all: a sheared column mapping draws a plausible map that is
 * wrong by half a pixel per row, and a shade that ignores height draws a flat green square that is technically a map.
 */
class MinimapMathTest {

    @Test
    fun `the middle pixel looks at the column under the player`() {
        // A block spans its integer coordinate upwards, so the centre of block 100 is x = 100.5 and the centre of
        // block -41 is z = -40.5. The middle of the map has to report exactly the blocks the player stands in.
        val centred = MinimapMath.columnOf(32, 32, size = 64, centreX = 100.5, centreZ = -40.5, blocksPerPixel = 1.0)
        assertEquals(100 to -41, centred)

        val positive = MinimapMath.columnOf(32, 32, size = 64, centreX = 0.5, centreZ = 0.5, blocksPerPixel = 1.0)
        assertEquals(0 to 0, positive)
    }

    @Test
    fun `the map is north-up and east-right`() {
        val centre = MinimapMath.columnOf(32, 32, 64, 0.5, 0.5, 1.0)
        val east = MinimapMath.columnOf(40, 32, 64, 0.5, 0.5, 1.0)
        val south = MinimapMath.columnOf(32, 40, 64, 0.5, 0.5, 1.0)

        assertTrue(east.first > centre.first, "+x must be to the right of the centre")
        assertEquals(centre.second, east.second, "moving right must not change the row")

        assertTrue(south.second > centre.second, "+z must be below the centre")
        assertEquals(centre.first, south.first, "moving down must not change the column")
    }

    @Test
    fun `zoom out makes every pixel cover more ground`() {
        val near = MinimapMath.columnOf(33, 32, 64, 0.5, 0.5, 1.0)
        val far = MinimapMath.columnOf(33, 32, 64, 0.5, 0.5, 8.0)
        assertEquals(1, near.first - 0, "one pixel at 1x is one block")
        assertEquals(8, far.first, "one pixel at 8x is eight blocks")
    }

    @Test
    fun `the columns of a row are evenly spaced without a seam`() {
        // Two neighbouring pixels must cover neighbouring blocks: a mapping that used `size` instead of `size / 2.0`
        // as the centre shears the map by half a pixel per row, which is invisible until the map is scrolled.
        val columns = (0 until 8).map { MinimapMath.columnOf(it, 4, 8, 0.5, 0.5, 1.0).first }
        // With an even size the centre sits on a pixel boundary, so the map runs from -4 to 3 around it; what matters
        // is that every step is exactly one block and no two neighbours share one.
        assertEquals(listOf(-4, -3, -2, -1, 0, 1, 2, 3), columns)
    }

    @Test
    fun `a rise lights a column and a drop darkens it`() {
        // The map shades by the difference to the neighbours, so standing above them is lit and standing below them is
        // dark. This is what makes a hillside read as relief instead of as one smooth ramp.
        assertEquals(MapColor.Brightness.HIGH, MinimapMath.brightness(1.0))
        assertEquals(MapColor.Brightness.LOW, MinimapMath.brightness(-1.0))
        assertEquals(MapColor.Brightness.NORMAL, MinimapMath.brightness(0.0))
    }

    @Test
    fun `a flat map has no relief`() {
        val flat = IntArray(9) { 64 }
        assertEquals(0.0, MinimapMath.relief(flat, 1, 1, 3))
        assertEquals(MapColor.Brightness.NORMAL, MinimapMath.brightness(MinimapMath.relief(flat, 1, 1, 3)))
    }

    @Test
    fun `relief is the average against the four sides, not the diagonals`() {
        // Centre at 70, two neighbours at 60, two at 70: the average difference is (10 + 10 + 0 + 0) / 4 = 5.
        // A corner sits ten blocks below the only two neighbours it has, so it averages -5, not -10: the divisor is
        // the number of sides that exist, not a fixed four.
        val heights = intArrayOf(60, 60, 60, 70, 70, 70, 70, 70, 70)
        assertEquals(-5.0, MinimapMath.relief(heights, 0, 0, 3), "a corner looks at two sides only")

        // Level with all four sides, but below its four diagonal corners. If the diagonals counted, this would be
        // shaded; the game's map only looks at the sides, and so does this.
        val cross = intArrayOf(60, 70, 60, 70, 70, 70, 60, 70, 60)
        assertEquals(0.0, MinimapMath.relief(cross, 1, 1, 3), "the diagonals must not be consulted")

        val peak = intArrayOf(60, 60, 60, 60, 70, 60, 60, 60, 60)
        assertEquals(10.0, MinimapMath.relief(peak, 1, 1, 3), "a lone peak is ten blocks above every side")
        assertEquals(MapColor.Brightness.HIGH, MinimapMath.brightness(MinimapMath.relief(peak, 1, 1, 3)))
    }

    @Test
    fun `a column and its pixel round trip at the centre`() {
        // Centre block 100 / -41 has centres 100.5 / -40.5. The inverse map must put it on the centre pixel, not the
        // next one; a marker which drifts by one block is exactly what this catches.
        val centre = MinimapMath.pixelOf(100, -41, size = 64, centreX = 100.5, centreZ = -40.5, blocksPerPixel = 1.0)
        assertEquals(32 to 32, centre)
        val back = MinimapMath.columnOf(centre.first, centre.second, 64, 100.5, -40.5, 1.0)
        assertEquals(100 to -41, back)
    }

    @Test
    fun `the selected column follows the zoom instead of staying on the clicked pixel`() {
        val target = MinimapMath.pixelOf(105, 0, 64, 0.5, 0.5, 1.0)
        val zoomed = MinimapMath.pixelOf(105, 0, 64, 0.5, 0.5, 2.0)
        assertTrue(target.first > zoomed.first, "zooming out must move the marker towards the centre")
        assertEquals(target.second, zoomed.second, "the marker moved to another row without a world z change")
    }

    @Test
    fun `zoom eases instead of jumping, and arrives`() {
        var current = 1f
        val frames = generateSequence {
            current = MinimapMath.easeZoom(current, 4f, 1f / 60f)
            current
        }
        val reached = frames.take(240).last()
        assertEquals(4f, reached, "the zoom never arrived at its target")

        val firstStep = MinimapMath.easeZoom(1f, 4f, 1f / 60f)
        assertTrue(firstStep in 1f..2f, "the first frame jumped most of the way: $firstStep")
    }

    @Test
    fun `an empty sample reports no relief rather than the sentinels`() {
        assertEquals(0 to 0, MinimapMath.bounds(IntArray(0)))
    }

    @Test
    fun `bounds find the extremes of a sample`() {
        assertEquals(12 to 90, MinimapMath.bounds(intArrayOf(12, 40, 90, 33)))
    }
}
