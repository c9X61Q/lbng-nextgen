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

import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3
import kotlin.math.max

/**
 * A block whose top face a player can be dropped onto.
 *
 * The pearl has to arrive on the top face, not on a side: the point to aim at is the middle of that face, and the
 * block below it is what the search found standable.
 */
internal data class LandingSpot(val x: Int, val y: Int, val z: Int) {

    /** Where the pearl should arrive, in the middle of the top face. */
    val aim: Vec3 get() = Vec3(x + 0.5, y + 1.0, z + 0.5)

    val pos: BlockPos get() = BlockPos(x, y, z)
}

/**
 * The world, reduced to the two questions a landing search asks.
 *
 * Keeping the search behind this interface is what lets it be checked without a running client, and what keeps the
 * hot path free of shape lookups the caller has already done.
 */
internal interface LandingProbe {

    /**
     * The y of the highest standable block at (x, z) between [fromY] and [floorY], or `null` when the column has none.
     */
    fun standableY(x: Int, z: Int, fromY: Int, floorY: Int): Int?

    /** Whether (x, y, z) is ground with all eight neighbours ground too - a platform, not a ledge or a lone block. */
    fun isPlatform(x: Int, y: Int, z: Int): Boolean
}

/**
 * Where a thrown pearl may be aimed.
 *
 * The search walks outward in square rings and stops at the first ring that offers a candidate, so the result is the
 * nearest one in the Chebyshev metric - which is what "the closest land" means here, and which keeps the cost to the
 * columns actually looked at instead of the whole disc. Within that ring the candidate nearest in true distance wins.
 *
 * A column is only asked about once per search: [LandingProbe.standableY] does the expensive work, and the platform
 * check - nine lookups - only runs for columns that already passed it.
 */
internal object LandingSpots {

    /**
     * The nearest standable ground to ([centreX], [centreZ]).
     *
     * @param requirePlatform whether the spot must sit on a solid 3x3 platform rather than being a lone block or the
     * edge of a cliff. The rescue's first choice needs that, because a pearl that lands on an edge bounces off.
     */
    fun nearest(
        centreX: Double,
        centreZ: Double,
        radius: Int,
        fromY: Int,
        floorY: Int,
        requirePlatform: Boolean,
        probe: LandingProbe,
    ): LandingSpot? = candidates(centreX, centreZ, radius, fromY, floorY, requirePlatform, probe).firstOrNull()

    /**
     * Every candidate near ([centreX], [centreZ]), nearest ring first.
     *
     * The caller usually needs more than one: the closest land can be unreachable behind a wall while the next one
     * over is not, and the pearl is only thrown once the flight has been checked. Rings are produced lazily, so a
     * caller that stops after a few candidates never pays for the rest of the disc.
     */
    fun candidates(
        centreX: Double,
        centreZ: Double,
        radius: Int,
        fromY: Int,
        floorY: Int,
        requirePlatform: Boolean,
        probe: LandingProbe,
    ): Sequence<LandingSpot> = sequence {
        val floor = minOf(floorY, fromY)
        for (ring in 0..max(0, radius)) {
            yieldAll(ringCandidates(centreX, centreZ, ring, fromY, floor, requirePlatform, probe))
        }
    }

    /** The candidates of one ring, the true-distance nearest first. */
    private fun ringCandidates(
        centreX: Double,
        centreZ: Double,
        ring: Int,
        fromY: Int,
        floorY: Int,
        requirePlatform: Boolean,
        probe: LandingProbe,
    ): List<LandingSpot> {
        val found = ArrayList<Pair<Double, LandingSpot>>()
        forEachRingCell(centreX, centreZ, ring) { x, z, distanceSq ->
            val y = probe.standableY(x, z, fromY, floorY) ?: return@forEachRingCell
            if (requirePlatform && !probe.isPlatform(x, y, z)) return@forEachRingCell
            found += distanceSq to LandingSpot(x, y, z)
        }
        return found.sortedBy { it.first }.map { it.second }
    }

    /**
     * Calls [action] for every cell of the square [ring] around ([centreX], [centreZ]).
     *
     * Ring 0 is the centre column alone and every later ring is the perimeter of the square, so the cells across all
     * rings are the disc exactly once. [action] receives the squared true distance, which is what the caller ranks by.
     */
    private inline fun forEachRingCell(
        centreX: Double,
        centreZ: Double,
        ring: Int,
        action: (x: Int, z: Int, distanceSq: Double) -> Unit,
    ) {
        val originX = centreX.toInt()
        val originZ = centreZ.toInt()
        if (ring == 0) {
            val distance = centreDistanceSq(centreX, centreZ, originX, originZ)
            action(originX, originZ, distance)
            return
        }

        // The top and bottom edges run the whole width; the left and right edges skip the corners they share.
        for (offset in -ring..ring) {
            val nearX = originX + offset
            action(nearX, originZ - ring, centreDistanceSq(centreX, centreZ, nearX, originZ - ring))
            action(nearX, originZ + ring, centreDistanceSq(centreX, centreZ, nearX, originZ + ring))
        }
        for (offset in (-ring + 1)..(ring - 1)) {
            val nearZ = originZ + offset
            action(originX - ring, nearZ, centreDistanceSq(centreX, centreZ, originX - ring, nearZ))
            action(originX + ring, nearZ, centreDistanceSq(centreX, centreZ, originX + ring, nearZ))
        }
    }

    /** Squared distance from the centre point to the middle of the cell, which is what ranks two cells in a ring. */
    private fun centreDistanceSq(centreX: Double, centreZ: Double, x: Int, z: Int): Double {
        val dx = x + 0.5 - centreX
        val dz = z + 0.5 - centreZ
        return dx * dx + dz * dz
    }
}
