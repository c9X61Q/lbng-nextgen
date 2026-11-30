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
package net.ccbluex.liquidbounce.gametest

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.MouseButtonEvent
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.player.ModulePearlTeleport
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMinimap
import net.ccbluex.liquidbounce.additions.setPosition
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.minecraft.core.BlockPos
import net.minecraft.world.level.block.Blocks
import kotlin.math.abs

/**
 * Pearl teleport's aim, on a real level: a platform in front takes a pearl, a wall face does not.
 *
 * The two cases are the ones a player chooses between when the path turns red. Without the second check a "reachable"
 * answer would also be given for the face of a wall, and the throw would drop the player down the side of it - the
 * failure the whole top-face rule exists to prevent.
 *
 * The platform floats high above the terrain on purpose: a test that builds at ground level cannot tell its own blocks
 * from the ones the level already had, and the first run of this test proved it by landing on natural stone instead of
 * the platform it had just placed.
 */
class PearlTeleportGameTest : SingleplayerGameTest({
    val surface = origin.y + 40

    run("time set noon")
    run("weather clear")
    run("gamemode survival $playerName")
    // The platform starts under the player: a slab that only begins eight blocks ahead leaves nothing to stand on, and
    // the first run of this test spent twenty ticks falling past its own target instead of aiming at it.
    run("fill -3 ${surface - 1} 0 3 ${surface - 1} 12 stone")
    run("fill -3 $surface 14 3 ${surface + 3} 14 stone")
    run("tp $playerName 0.5 $surface 0.5 0 0")
    client { it.options.guiScale().set(2) }
    ticks(20)

    context.restoring(ModulePearlTeleport) {
        // The module has to be in the manager at all: an object that nothing registers exists as a class and
        // never as a feature, which is exactly how these three shipped once - compiled, tested, and absent.
        check(client { ModuleManager.any { it === ModulePearlTeleport } }) {
            "ModulePearlTeleport is not registered in ModuleManager, so it can never be enabled"
        }
        // The geometry has to be what this test thinks it is: the block in front is the slab that was placed, not
        // whatever the level happened to have there.
        val platform = BlockPos(0, surface - 1, 9)
        val wallTop = BlockPos(0, surface + 3, 14)
        check(client { it.level!!.getBlockState(platform).block === Blocks.STONE }) {
            "The platform was not placed where the test expects it"
        }
        check(client { it.level!!.getBlockState(wallTop).block === Blocks.STONE }) {
            "The wall was not placed where the test expects it"
        }

        client { ModulePearlTeleport.enabled = true }
        ticks(5)

        val rotation = client { ModulePearlTeleport.rotationForTest(platform.x, platform.y, platform.z) }
        check(rotation != null) { "The platform eight blocks ahead was refused" }
        // Aimed forward and slightly down, not backwards and not lobbed straight up.
        check(abs(rotation!!.yaw) < 45f) { "The shot pointed away from the target: yaw ${rotation.yaw}" }
        check(rotation.pitch > 0f) { "The shot pointed up at a target below it: pitch ${rotation.pitch}" }
        check(rotation.pitch < 60f) { "The shot was a lob instead of a throw: pitch ${rotation.pitch}" }

        // The block inside the wall: its top face is covered by the wall block above it, so no pearl can arrive on it.
        // The sweep has to notice, because the alternative is a shot that stops against the wall and drops the player
        // down its side.
        check(client { !ModulePearlTeleport.reachesForTest(0, surface + 1, 14) }) {
            "A pearl was aimed at a wall; it would have dropped the player down the side"
        }
        // Open air has no landing at all.
        check(client { !ModulePearlTeleport.reachesForTest(0, surface + 1, 5) }) {
            "A shot was accepted for a patch of open air"
        }

        // ---- a left click on the enlarged minimap selects the column and throws ----
        // This replaces the old crosshair aiming: the player chooses a column on the map, so the same point is tested
        // from the map rectangle through to the queued pearl target.
        run("item replace entity $playerName hotbar.0 with minecraft:ender_pearl 4")
        ticks(3)
        val beforePearls = client { it.player!!.inventory.getItem(0).count }
        client {
            it.player!!.yRot = 135f
            it.player!!.xRot = -25f
            ModuleMinimap.enabled = true
        }
        ticks(8)
        client { ModuleMinimap.setExpandedForTest(true) }
        ticks(3)

        val cursor = client { ModuleMinimap.cursorForBlockForTest(platform) }
        check(cursor != null) { "The platform is not on the enlarged map" }
        client { it.mouseHandler.setPosition(cursor!!.first, cursor.second) }
        ticks(2)
        val mapped = client { ModuleMinimap.blockAtCursor() }
        check(mapped == platform) { "The map cursor resolved to $mapped instead of $platform" }

        client {
            EventManager.callEvent(
                MouseButtonEvent(InputConstants.Type.MOUSE.getOrCreate(InputConstants.MOUSE_BUTTON_LEFT),
                    InputConstants.MOUSE_BUTTON_LEFT, InputConstants.PRESS, 0),
            )
        }
        check(client {
            ModulePearlTeleport.pendingForTest() == platform ||
                it.player!!.inventory.getItem(0).count < beforePearls
        }) {
            "The map click neither queued nor threw a pearl for the selected block"
        }
        awaitClient("the silent minimap aim", 40) { RotationManager.currentRotation != null }
        check(client { RotationManager.activeRotationTarget?.movementCorrection == MovementCorrection.SILENT }) {
            "PearlTeleport is not using silent movement correction"
        }
        check(client { it.player!!.yRot == 135f && it.player!!.xRot == -25f }) {
            "PearlTeleport moved the camera while acquiring its silent aim"
        }
        awaitClient("the selected pearl to be thrown", 80) {
            it.player!!.inventory.getItem(0).count < beforePearls
        }

        client { ModuleMinimap.setExpandedForTest(false) }
        ticks(2)
        check(client { it.player!!.yRot == 135f && it.player!!.xRot == -25f }) {
            "PearlTeleport moved the camera during the throw or rotation reset"
        }
        check(client { it.mouseHandler.isMouseGrabbed }) {
            "Closing the enlarged map did not recapture the mouse"
        }

        client { ModulePearlTeleport.enabled = false }
    }
})
