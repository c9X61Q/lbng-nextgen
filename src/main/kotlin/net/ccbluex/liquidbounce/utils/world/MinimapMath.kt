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

import kotlin.math.abs
import kotlin.math.floor
import net.minecraft.world.level.material.MapColor

/**
 * How the minimap turns the world into pixels, independent of the game.
 *
 * Two things live here because both are easy to get subtly wrong and neither needs a client to check: which column
 * of the world a pixel looks at, and how a column's height becomes a shade. Getting the first wrong shears the map;
 * getting the second wrong flattens it until a cliff and a lawn look the same.
 */
internal object MinimapMath {

    /**
     * The world column a pixel of a [size]-pixel map looks at, for the map centred on ([centreX], [centreZ]).
     *
     * The map is north-up: +x is east and +z is south, so pixel row 0 is the northern edge and row [size] - 1 the
     * southern one. [blocksPerPixel] is how much ground one pixel covers; at 1 the map is one block per pixel.
     *
     * Pixel [size] / 2 is the column the map is centred on, and the offset is floored rather than truncated: truncation
     * rounds *towards zero*, so the two pixels either side of a boundary would land on the same block while the rest of
     * the row moved on - a one-pixel seam straight down the middle of the map.
     */
    fun columnOf(
        pixelX: Int,
        pixelZ: Int,
        size: Int,
        centreX: Double,
        centreZ: Double,
        blocksPerPixel: Double,
    ): Pair<Int, Int> {
        val half = size / 2.0
        val worldX = centreX + (pixelX - half) * blocksPerPixel
        val worldZ = centreZ + (pixelZ - half) * blocksPerPixel
        return floor(worldX).toInt() to floor(worldZ).toInt()
    }

    /**
     * The pixel which displays ([columnX], [columnZ]), the inverse of [columnOf].
     *
     * Used to outline the selected block. The pixel is based on the column's centre rather than its integer corner so
     * the outline does not drift to one side of the cell as the player moves.
     */
    fun pixelOf(
        columnX: Int,
        columnZ: Int,
        size: Int,
        centreX: Double,
        centreZ: Double,
        blocksPerPixel: Double,
    ): Pair<Int, Int> {
        val half = size / 2.0
        val x = (columnX + 0.5 - centreX) / blocksPerPixel + half
        val z = (columnZ + 0.5 - centreZ) / blocksPerPixel + half
        return floor(x).toInt() to floor(z).toInt()
    }

    /**
     * The vanilla map's relief for a column, from how it sits against its neighbours.
     *
     * This is the algorithm a paper map in the game uses, and it is the reason a map reads as carved rather than as a
     * gradient: the shade comes from the *difference* to the columns around it, so a plateau is flat and only its edges
     * catch light. Shading by absolute height instead - which is what this did first - turns every hill into a smooth
     * ramp and makes the whole picture look like a photograph rather than a map.
     *
     * @param difference the column's height minus the average of the four columns around it, in blocks.
     */
    fun brightness(difference: Double): MapColor.Brightness = when {
        difference >= HIGH_STEP -> MapColor.Brightness.HIGH
        difference <= -HIGH_STEP -> MapColor.Brightness.LOW
        difference >= LOW_STEP -> MapColor.Brightness.NORMAL
        difference <= -LOW_STEP -> MapColor.Brightness.LOW
        else -> MapColor.Brightness.NORMAL
    }

    /**
     * The difference a column makes against its neighbours, averaged over the four sides.
     *
     * Diagonals are deliberately not consulted: the game's own map looks at four sides only, and including them
     * doubles the work for a change no one can see.
     */
    fun relief(heights: IntArray, x: Int, z: Int, size: Int): Double {
        val here = heights[x + z * size]
        var total = 0.0
        var neighbours = 0
        if (x > 0) {
            total += here - heights[x - 1 + z * size]
            neighbours++
        }
        if (x < size - 1) {
            total += here - heights[x + 1 + z * size]
            neighbours++
        }
        if (z > 0) {
            total += here - heights[x + (z - 1) * size]
            neighbours++
        }
        if (z < size - 1) {
            total += here - heights[x + (z + 1) * size]
            neighbours++
        }
        return if (neighbours == 0) 0.0 else total / neighbours
    }

    /**
     * The zoom to draw this frame, eased towards [target] so a scroll changes the map smoothly.
     *
     * A minimap that jumps between scales on every wheel notch is unreadable while it moves, and the wheel arrives in
     * discrete steps; easing is what turns those steps into a zoom the eye can follow. The step is per *frame*, so a
     * slow machine still reaches the target in the same wall-clock time rather than crawling.
     */
    fun easeZoom(current: Float, target: Float, deltaSeconds: Float): Float {
        if (current == target) return target
        val t = (deltaSeconds * EASE_PER_SECOND).coerceIn(0f, 1f)
        val next = current + (target - current) * t
        return if (abs(next - target) < ZOOM_EPSILON) target else next
    }

    /** The lowest and highest column in a sampled map, which is what the shading is scaled against. */
    fun bounds(heights: IntArray): Pair<Int, Int> {
        var lowest = Int.MAX_VALUE
        var highest = Int.MIN_VALUE
        for (height in heights) {
            if (height < lowest) lowest = height
            if (height > highest) highest = height
        }
        return if (lowest == Int.MAX_VALUE) 0 to 0 else lowest to highest
    }

    /** Blocks of height difference that swing a column all the way to high or low. */
    private const val HIGH_STEP = 0.6

    /** A gentler step, kept so a slight slope still reads as slightly lit. */
    private const val LOW_STEP = 0.25

    private const val EASE_PER_SECOND = 12f
    private const val ZOOM_EPSILON = 0.01f
}
