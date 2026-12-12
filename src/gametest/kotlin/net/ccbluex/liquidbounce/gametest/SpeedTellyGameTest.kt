/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.gametest

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.KeyboardKeyEvent
import net.ccbluex.liquidbounce.features.module.modules.world.ModuleSpeedTelly
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.minecraft.client.KeyMapping
import net.minecraft.client.Options
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.level.block.Blocks
import kotlin.math.abs

class SpeedTellyGameTest : SingleplayerGameTest({
    val module = ModuleSpeedTelly.INSTANCE
    val bridgeY = origin.y + 35
    val cameraPitch = -12f
    run("gamemode survival $playerName")
    run("time set noon")

    fun toggle() = client {
        val code = InputConstants.KEY_B
        val key = InputConstants.Type.KEYBOARD.getOrCreate(code)
        for (action in listOf(InputConstants.PRESS, InputConstants.RELEASE)) {
            EventManager.callEvent(KeyboardKeyEvent(key, code, code, action, 0))
        }
    }

    context.restoring(module) {
        for ((index, shape) in listOf("level", "raised", "lowered", "bump", "strafe").withIndex()) {
            val x = index * 4
            val cameraYaw = if (shape == "strafe") 90f else 0f
            val moveKey: (Options) -> KeyMapping =
                if (shape == "strafe") ({ it.keyLeft }) else ({ it.keyUp })
            run("fill $x $bridgeY 0 $x $bridgeY 3 minecraft:stone")
            if (shape == "lowered") {
                run("fill $x ${bridgeY - 1} 4 $x ${bridgeY - 1} 7 minecraft:stone")
            }
            run("item replace entity $playerName hotbar.2 with minecraft:stone 64")
            run("tp $playerName ${x + 0.5} ${bridgeY + 1} 0.5 $cameraYaw $cameraPitch")
            awaitClient("the player standing on the runway") {
                it.player!!.onGround() && it.player!!.blockPosition() == BlockPos(x, bridgeY + 1, 0)
            }
            ticks(10)

            client {
                it.player!!.inventory.setSelectedSlot(0)
                module.variationChance.set(if (shape == "level") 0 else 100)
                module.raisedSteps.set(shape == "raised")
                module.loweredSteps.set(shape == "lowered")
                module.bumps.set(shape == "bump")
            }
            toggle()
            check(client { module.running }) { "Pressing and releasing the toggle did not start Speed Telly" }
            val start = client { it.player!!.position() }
            ticks(5)
            val stopped = client { it.player!!.position() }
            check(stopped.distanceToSqr(start) < 0.001 && client { it.player!!.onGround() }) {
                "The $shape route moved or jumped with no player input: $start -> $stopped"
            }
            input.holdKey(moveKey)
            if (shape == "raised") input.holdKey { it.keySprint }

            var jumpedManually = false
            var releaseJump = false
            var jumps = 0
            var sawSilentAim = false
            var wasGrounded = true
            var complete = false
            val trace = ArrayList<String>()
            for (tick in 1..150) {
                ticks(1)
                if (releaseJump) {
                    input.releaseKey { it.keyJump }
                    releaseJump = false
                }
                val (grounded, position, velocityY) = client {
                    val player = it.player!!
                    Triple(player.onGround(), player.position(), player.deltaMovement.y)
                }
                check(client {
                    val player = it.player!!
                    abs(Mth.wrapDegrees(player.yRot - cameraYaw)) < 0.01f && abs(player.xRot - cameraPitch) < 0.01f
                }) { "Speed Telly moved the player's camera on the $shape route" }
                sawSilentAim = sawSilentAim || client {
                    // All routes travel south (yaw 0), even when the player looks west and strafes.
                    abs(Mth.wrapDegrees(RotationManager.actualServerRotation.yaw)) > 100f
                }
                if (wasGrounded && !grounded && velocityY > 0.0) {
                    check(jumpedManually) { "Speed Telly jumped without a jump key press" }
                    jumps++
                }
                wasGrounded = grounded
                if (shape == "raised" && !jumpedManually && grounded && position.z >= 3.26) {
                    input.holdKey { it.keyJump }
                    jumpedManually = true
                    releaseJump = true
                }
                if (tick % 4 == 0) trace += "$tick: z=${position.z}, y=${position.y}, grounded=$grounded"
                val upper = client { game ->
                    (4..14).any {
                        game.level!!.getBlockState(BlockPos(x, bridgeY + 1, it)).block == Blocks.STONE
                    }
                }
                complete = grounded && when (shape) {
                    "level", "strafe" -> jumps == 0 && position.z >= 9.0 && abs(position.y - bridgeY - 1.0) < 0.1
                    "raised" -> upper && position.y >= bridgeY + 1.95
                    "lowered" -> position.z in 4.0..7.9 && abs(position.y - bridgeY) < 0.1
                    else -> upper && position.z >= 6.0 && abs(position.y - bridgeY - 1.0) < 0.1
                }
                if (complete) break
            }
            check(complete) { "Did not complete the $shape route, jumps=$jumps, trace=$trace" }
            if (shape != "lowered") {
                check(sawSilentAim) { "No backward placement rotation was sent on the $shape route" }
                check(client { SilentHotbar.clientsideSlot == 0 && it.player!!.inventory.getItem(2).count < 64 }) {
                    "The $shape route did not build from the unselected hotbar slot"
                }
            }

            input.releaseKey(moveKey)
            if (shape == "raised") input.releaseKey { it.keySprint }
            val blocksAtStop = client { it.player!!.inventory.getItem(2).count }
            ticks(4)
            check(client { module.enabled && it.player!!.inventory.getItem(2).count == blocksAtStop }) {
                "Bridging continued without movement input"
            }
            toggle()
            check(!client { module.enabled }) { "The toggle did not stop Speed Telly" }
        }
    }
})
