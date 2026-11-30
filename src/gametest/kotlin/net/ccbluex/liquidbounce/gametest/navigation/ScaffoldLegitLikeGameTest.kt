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
package net.ccbluex.liquidbounce.gametest.navigation

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.gametest.harness.TestWorld
import net.ccbluex.gametest.harness.action.fill
import net.ccbluex.gametest.harness.action.give
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.gametest.fromClient
import net.ccbluex.liquidbounce.gametest.onClient
import net.ccbluex.liquidbounce.gametest.restoring
import net.minecraft.core.BlockPos
import net.minecraft.world.entity.Pose
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3

private const val EDGE_WALK_TICKS = 60

/**
 * Scaffold Legit-Like technique: the module must never place blocks itself and must force the
 * player to sneak when walking towards a bridge edge.
 */
class ScaffoldLegitLikeGameTest : SingleplayerGameTest(TestWorld.VOID, {
    context.restoring(ModuleScaffold) {
        val y = origin.y
        // An elevated platform with a clear edge at x=0; nothing else is standable at this height.
        // The player looks towards +X and walks backwards (S) towards the edge.
        fill(BlockPos(0, y + 1, -2), BlockPos(6, y + 1, 2), "minecraft:stone")
        give("minecraft:cobblestone", 64)

        moveTo(Vec3(4.5, y + 2.0, 0.5), yaw = -90f)

        context.onClient {
            ModuleScaffold.enabled = true
            ModuleScaffold.technique.setByString("LegitLike")
        }

        // 1) No automatic placement: walk towards the edge and verify no block appears beyond it
        //    (the check area covers the strip at platform height next to the -X edge)
        input.holdKey(InputConstants.KEY_S)
        repeat(EDGE_WALK_TICKS) {
            ticks(1)
        }
        input.releaseKey(InputConstants.KEY_S)
        ticks(2)

        val placedByModule = context.fromClient { mc ->
            val level = checkNotNull(mc.level)
            var count = 0
            for (x in -4..0) {
                for (z in -2..2) {
                    if (level.getBlockState(BlockPos(x, y + 1, z)).`is`(Blocks.COBBLESTONE)) {
                        count++
                    }
                }
            }
            count
        }

        check(placedByModule == 0) {
            "LegitLike placed $placedByModule blocks automatically; placement must stay manual"
        }

        val playerState = context.fromClient { mc ->
            val player = checkNotNull(mc.player)
            Pair(player.blockPosition().x, player.blockPosition().y)
        }
        check(playerState.second == y + 2) {
            "The player fell off the edge (at $playerState); forced sneaking failed"
        }

        // 2) Edge keeping: while walking towards the edge within the keep distance the technique
        //    must force sneaking (asserted while the input is still held).
        input.holdKey(InputConstants.KEY_S)
        ticks(20)

        val sneaking = context.fromClient { mc ->
            val player = checkNotNull(mc.player)
            player.isShiftKeyDown || player.pose == Pose.CROUCHING || player.isSteppingCarefully
        }
        input.releaseKey(InputConstants.KEY_S)
        ticks(1)

        check(sneaking) {
            "The technique did not force sneaking when walking towards the edge"
        }
    }
})
