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

import net.ccbluex.liquidbounce.utils.block.canStandOn
import net.minecraft.core.BlockPos
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks

/**
 * Answers [LandingSpots]' questions against a real level.
 *
 * A block counts as ground when it has a solid top face a player would stand on, has room for a player above it, is
 * not liquid, and is not something that would hurt on arrival. The hazard list is short on purpose: it covers the
 * blocks a rescue landing would survive touching but not standing on - lava, fire, magma, a cactus, a berry bush,
 * powder snow and a lit campfire - which is exactly the set that would turn a rescue into a second death.
 */
internal class LevelLandingProbe(private val level: Level) : LandingProbe {

    override fun standableY(x: Int, z: Int, fromY: Int, floorY: Int): Int? {
        for (y in fromY downTo floorY) {
            val pos = BlockPos(x, y, z)
            if (isLandingBlock(pos) && hasHeadroom(pos)) return y
        }
        return null
    }

    override fun isPlatform(x: Int, y: Int, z: Int): Boolean {
        for (dx in -1..1) {
            for (dz in -1..1) {
                if (!isGround(BlockPos(x + dx, y, z + dz))) return false
            }
        }
        return true
    }

    /** Whether a player could stand on [pos]: solid, walkable on top, and not one of the blocks that hurt. */
    private fun isLandingBlock(pos: BlockPos): Boolean = isGround(pos) && pos.canStandOn()

    private fun isGround(pos: BlockPos): Boolean {
        val state = level.getBlockState(pos)
        if (state.isAir) return false
        if (!state.fluidState.isEmpty) return false
        if (state.block in NO_STANDING) return false
        return !state.getCollisionShape(level, pos).isEmpty
    }

    /** Room for the two blocks a player occupies, so the pearl does not drop the player inside a wall. */
    private fun hasHeadroom(pos: BlockPos): Boolean = (1..2).all { offset ->
        val above = pos.above(offset)
        level.getBlockState(above).getCollisionShape(level, above).isEmpty
    }

    private companion object {

        /** Blocks a player can stand on only by burning, breaking or sinking. */
        val NO_STANDING: Set<Block> = setOf(
            Blocks.LAVA,
            Blocks.FIRE,
            Blocks.SOUL_FIRE,
            Blocks.MAGMA_BLOCK,
            Blocks.CACTUS,
            Blocks.SWEET_BERRY_BUSH,
            Blocks.POWDER_SNOW,
            Blocks.CAMPFIRE,
            Blocks.SOUL_CAMPFIRE,
        )
    }
}
