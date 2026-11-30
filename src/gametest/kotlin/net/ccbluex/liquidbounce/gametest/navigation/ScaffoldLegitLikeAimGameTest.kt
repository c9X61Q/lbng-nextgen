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
import net.minecraft.util.Mth
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

class ScaffoldLegitLikeAimGameTest : SingleplayerGameTest(TestWorld.VOID, {
    context.restoring(ModuleScaffold) {
        val y = origin.y
        fill(BlockPos(0, y + 1, -2), BlockPos(6, y + 1, 2), "minecraft:stone")
        give("minecraft:cobblestone", 64)
        moveTo(Vec3(3.5, y + 2.0, -2.0), yaw = 0f)

        context.onClient {
            Minecraft.getInstance().options.cameraType = CameraType.THIRD_PERSON_BACK
            ModuleScaffold.enabled = true
            ModuleScaffold.technique.setByString("LegitLike")
        }
        ticks(30)

        val result = context.fromClient { mc ->
            val player = checkNotNull(mc.player)
            val hit = traceFromPlayer(RotationManager.serverRotation)
            val local = if (hit.type == HitResult.Type.BLOCK) {
                hit.location.subtract(Vec3.atLowerCornerOf(hit.blockPos))
            } else {
                null
            }
            val boundaryAxes = local?.let { point ->
                listOf(point.x, point.y, point.z).count { axis ->
                    minOf(abs(axis), abs(axis - 1.0)) < 0.002
                }
            } ?: 0
            Triple(hit.type, boundaryAxes, player.yRot)
        }

        check(result.first == HitResult.Type.BLOCK && result.second >= 2) {
            "Third-person aim did not lock onto a real block edge: $result"
        }
        check(result.third == 0f) {
            "The player's own camera yaw was changed by silent aiming: ${result.third}"
        }

        val aimYaw = context.fromClient { RotationManager.serverRotation.yaw }
        check(abs(Mth.wrapDegrees(aimYaw - result.third - 180f)) < 0.01f) {
            "Third-person aim must oppose the camera/movement direction: camera=${result.third}, aim=$aimYaw"
        }
    }
})
