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
import net.minecraft.client.CameraType
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

private const val TURN_TICKS = 12
private const val YAW_TOLERANCE = 4f

/**
 * Scaffold Legit-Like, third person: the camera only describes the travel direction, the silent
 * rotation must always oppose the direction the pressed keys actually move the player towards.
 *
 * The player stands on a single block wide bridge with walls on both sides, so both edges stay in
 * reach while the movement keys keep working.
 */
class ScaffoldLegitLikeAimKeysGameTest : SingleplayerGameTest(TestWorld.VOID, {
    context.restoring(ModuleScaffold) {
        val y = origin.y
        // One block wide platform at z = 0 with a wall on each side of the walking direction.
        fill(BlockPos(0, y + 1, 0), BlockPos(6, y + 1, 0), "minecraft:stone")
        fill(BlockPos(-1, y + 2, 1), BlockPos(7, y + 3, 1), "minecraft:stone")
        fill(BlockPos(-1, y + 2, -1), BlockPos(7, y + 3, -1), "minecraft:stone")
        give("minecraft:cobblestone", 64)
        moveTo(Vec3(3.5, y + 2.0, 0.5), yaw = 0f)

        context.onClient {
            Minecraft.getInstance().options.cameraType = CameraType.THIRD_PERSON_BACK
            ModuleScaffold.enabled = true
            ModuleScaffold.technique.setByString("LegitLike")
        }
        ticks(5)

        // W: the keys move the player towards +Z (camera yaw 0), so the edge behind them is -Z.
        input.holdKey(InputConstants.KEY_W)
        val samples = buildList {
            repeat(20) {
                ticks(1)
                add(
                    context.fromClient<Float> {
                        RotationManager.currentRotation?.yaw ?: Float.NaN
                    }
                )
            }
        }
        val forward = context.fromClient(::aimSnapshot)
        input.releaseKey(InputConstants.KEY_W)
        ticks(2)

        val yawDeltas = samples.filter { it.isFinite() }.zipWithNext { a, b -> Mth.wrapDegrees(b - a) }
        val reversals = yawDeltas.zipWithNext { a, b -> a * b < -0.25f }.count { it }
        val settled = samples.takeLast(5).filter { it.isFinite() }

        check(yawDeltas.all { abs(it) <= 31f }) {
            "The aim turned faster than the DPI limit: $yawDeltas"
        }
        check(reversals <= 2) {
            "The aim oscillated instead of converging ($reversals reversals): $yawDeltas"
        }
        check(settled.size >= 2 && abs(Mth.wrapDegrees(settled.last() - settled.first())) < 1f) {
            "The aim never settled on the edge: $settled"
        }

        // S: the keys move the player towards -Z, so the edge behind them is +Z.
        input.holdKey(InputConstants.KEY_S)
        ticks(TURN_TICKS)
        val backward = context.fromClient(::aimSnapshot)
        input.releaseKey(InputConstants.KEY_S)
        ticks(2)

        check(forward.aiming && backward.aiming) {
            "The edge aim was not active while standing on the edge: $forward / $backward"
        }
        check(abs(Mth.wrapDegrees(forward.aim - normalizeYaw(forward.camera + 180f))) <= YAW_TOLERANCE) {
            "W must aim at the edge behind the travel direction: $forward"
        }
        check(abs(Mth.wrapDegrees(backward.aim - normalizeYaw(backward.camera))) <= YAW_TOLERANCE) {
            "S must aim at the edge behind the reversed travel direction: $backward"
        }
        check(abs(Mth.wrapDegrees(backward.aim - forward.aim)) in 177f..183f) {
            "The aim did not follow the pressed keys: forward=$forward, backward=$backward"
        }
        check(abs(Mth.wrapDegrees(forward.camera)) < 0.01f && abs(Mth.wrapDegrees(backward.camera)) < 0.01f) {
            "Silent aiming changed the player's own camera: $forward / $backward"
        }
    }
})

private fun normalizeYaw(yaw: Float) = Mth.wrapDegrees(yaw)

private data class AimSnapshot(val aim: Float, val camera: Float, val aiming: Boolean, val y: Double) {
    override fun toString() = "aim=$aim, camera=$camera, aiming=$aiming, y=$y"
}

private fun aimSnapshot(mc: Minecraft): AimSnapshot {
    val player = checkNotNull(mc.player)
    return AimSnapshot(
        aim = RotationManager.currentRotation?.yaw ?: Float.NaN,
        camera = player.yRot,
        aiming = RotationManager.currentRotation != null,
        y = player.y,
    )
}
