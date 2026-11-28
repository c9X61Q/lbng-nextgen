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
package net.ccbluex.liquidbounce.features.module.modules.world.scaffold.techniques

import net.ccbluex.liquidbounce.utils.block.outlineShape
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.block.SupportType
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * Picks the single block edge a Legit-Like bridge is built from.
 *
 * Only one edge is ever returned. Multiple candidates made the silent rotation jump between two
 * sides on consecutive ticks, which looked like the player was shaking their head.
 */
internal object ScaffoldEdgeTarget {

    private const val INSET = 0.05
    private const val SUPPORT_OFFSET = 0.55

    private data class Openness(val x: Boolean, val z: Boolean, val diagonal: Boolean)

    /**
     * @param direction the placement direction, i.e. opposite of where the player travels
     * @param diagonal whether the pressed keys move the player diagonally
     * @param jumping while a jump assist is active every edge counts as open
     */
    @Suppress("LongParameterList")
    fun pick(
        world: BlockGetter,
        support: BlockPos,
        direction: Vec3,
        playerPosition: Vec3,
        diagonal: Boolean,
        jumping: Boolean,
    ): Vec3? {
        val shape = support.outlineShape
        if (shape.isEmpty) {
            return null
        }

        val box = shape.bounds().move(support)
        val xSign = if (direction.x >= 0.0) 1 else -1
        val zSign = if (direction.z >= 0.0) 1 else -1
        val openness = Openness(
            x = isOpen(world, support, xSign, 0, jumping),
            z = isOpen(world, support, 0, zSign, jumping),
            diagonal = isOpen(world, support, xSign, zSign, jumping),
        )

        return choose(box, direction, playerPosition, xSign, zSign, diagonal, openness)
    }

    /** A neighbour is open when nothing standable continues the bridge next to it. */
    private fun isOpen(world: BlockGetter, support: BlockPos, dx: Int, dz: Int, jumping: Boolean): Boolean {
        if (jumping) {
            return true
        }

        val neighbour = support.offset(dx, 0, dz)
        return !world.getBlockState(neighbour).isFaceSturdy(world, neighbour, Direction.UP, SupportType.CENTER)
    }

    @Suppress("LongParameterList")
    private fun choose(
        box: AABB,
        direction: Vec3,
        playerPosition: Vec3,
        xSign: Int,
        zSign: Int,
        diagonal: Boolean,
        openness: Openness,
    ): Vec3? {
        val xEdge = if (xSign > 0) box.maxX else box.minX
        val zEdge = if (zSign > 0) box.maxZ else box.minZ

        if (diagonal && openness.diagonal && (openness.x || openness.z)) {
            return Vec3(xEdge, box.maxY, zEdge)
        }

        return if (abs(direction.x) >= abs(direction.z)) {
            if (!openness.x) {
                return null
            }
            Vec3(xEdge, box.maxY, playerPosition.z.coerceIn(box.minZ + INSET, box.maxZ - INSET))
        } else {
            if (!openness.z) {
                return null
            }
            Vec3(playerPosition.x.coerceIn(box.minX + INSET, box.maxX - INSET), box.maxY, zEdge)
        }
    }

    /** Offsets the search position towards the placement direction to find the block to bridge from. */
    fun supportSearchPosition(playerPosition: Vec3, direction: Vec3): Vec3 =
        playerPosition.subtract(direction.scale(SUPPORT_OFFSET))

}
