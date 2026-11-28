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
import net.minecraft.world.phys.Vec3

class ScaffoldLegitLikeForwardGameTest : SingleplayerGameTest(TestWorld.VOID, {
    context.restoring(ModuleScaffold) {
        val y = origin.y
        fill(BlockPos(0, y + 1, -2), BlockPos(6, y + 1, 2), "minecraft:stone")
        give("minecraft:cobblestone", 64)
        moveTo(Vec3(2.5, y + 2.0, 0.5), yaw = 90f)

        context.onClient {
            ModuleScaffold.enabled = true
            ModuleScaffold.technique.setByString("LegitLike")
        }

        input.holdKey(InputConstants.KEY_W)
        ticks(40)

        val state = context.fromClient { mc ->
            val player = checkNotNull(mc.player)
            Triple(player.position(), player.yRot, player.isShiftKeyDown)
        }
        input.releaseKey(InputConstants.KEY_W)

        check(state.first.x < 0.0 && state.first.y < y + 1.5) {
            "Forward movement was still protected at the edge: $state"
        }
        check(!state.third) {
            "LegitLike forced sneaking while movement and view pointed in the same direction"
        }
    }
})
