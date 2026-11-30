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
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.raytracing.traceFromPlayer
import net.minecraft.client.CameraType
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.util.Mth
import net.minecraft.world.entity.Pose
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

class ScaffoldLegitLikeDiagonalGameTest : SingleplayerGameTest(TestWorld.VOID, {
    context.restoring(ModuleScaffold) {
        val y = origin.y
        fill(BlockPos(0, y + 1, 0), BlockPos(6, y + 1, 0), "minecraft:stone")
        give("minecraft:cobblestone", 64)
        moveTo(Vec3(3.5, y + 2.0, 0.5), yaw = 0f)

        context.onClient {
            Minecraft.getInstance().options.cameraType = CameraType.THIRD_PERSON_BACK
            ModuleScaffold.enabled = true
            ModuleScaffold.technique.setByString("LegitLike")
        }
        ticks(20)

        input.holdKey(InputConstants.KEY_W)
        input.holdKey(InputConstants.KEY_A)
        ticks(74)
        val state = context.fromClient { mc ->
            val player = checkNotNull(mc.player)
            DiagonalState(
                player.y,
                player.isShiftKeyDown || player.pose == Pose.CROUCHING || player.isSteppingCarefully,
                player.position(),
            )
        }
        val aim = context.fromClient(::diagonalAimSnapshot)
        input.releaseKey(InputConstants.KEY_W)
        input.releaseKey(InputConstants.KEY_A)
        ticks(2)

        check(state.sneaking) {
            "Third-person diagonal movement did not force sneaking at the edge: $state"
        }
        check(state.y >= y + 1.5) {
            "Third-person diagonal movement fell straight off the bridge: $state"
        }
        check(aim.hit.type == HitResult.Type.BLOCK && aim.boundaryAxes >= 2) {
            "Diagonal aim did not lock onto the single open block corner: $aim"
        }
        check(abs(Mth.wrapDegrees(aim.yaw - 135f)) <= 4f) {
            "W+A must aim opposite to its -45 degree travel direction: $aim"
        }
    }
})

private data class DiagonalAimSnapshot(
    val hit: BlockHitResult,
    val boundaryAxes: Int,
    val yaw: Float,
)

private data class DiagonalState(val y: Double, val sneaking: Boolean, val position: Vec3)

@Suppress("UNUSED_PARAMETER")
private fun diagonalAimSnapshot(mc: Minecraft): DiagonalAimSnapshot {
    val hit = traceFromPlayer(RotationManager.serverRotation) as? BlockHitResult
        ?: BlockHitResult.miss(Vec3.ZERO, Direction.UP, BlockPos.ZERO)
    val local = if (hit.type == HitResult.Type.BLOCK) {
        hit.location.subtract(Vec3.atLowerCornerOf(hit.blockPos))
    } else {
        Vec3.ZERO
    }
    val boundaryAxes = listOf(local.x, local.y, local.z).count { axis ->
        minOf(abs(axis), abs(axis - 1.0)) < 0.002
    }
    return DiagonalAimSnapshot(hit, boundaryAxes, RotationManager.serverRotation.yaw)
}
