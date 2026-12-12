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

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleVoidRescue
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.minecraft.world.level.block.Blocks
import kotlin.math.abs

/**
 * The void rescue on a real level: a player dropped beside a floating island comes back alive, on it.
 *
 * The level is shaped so the two outcomes cannot be confused. The island hangs in the air with nothing under it for a
 * hundred blocks, so a rescue that does nothing ends the test at the terrain floor far below - the y checked at the
 * end, and whether a pearl left the hand, are what tell the two apart.
 *
 * The pearl is given by command, not by writing the client inventory: the throw is executed by the real server,
 * which has an inventory of its own, and a pearl that only exists on the client side is a pearl nobody can throw.
 */
class VoidPearlGameTest : SingleplayerGameTest(voidRescue)

class VoidPearlServerGameTest : ServerGameTest(voidRescue)

private val voidRescue: GameTestScope.() -> Unit = {
    val islandTop = origin.y + 60
    val dropY = islandTop + 40

    run("time set noon")
    run("weather clear")
    run("gamemode survival $playerName")
    run("fill -2 ${islandTop - 1} -2 2 ${islandTop - 1} 2 stone")
    run("item replace entity $playerName hotbar.0 with minecraft:ender_pearl 16")
    // Stand on it first, so the rescue knows which platform the player left.
    run("tp $playerName 0.5 $islandTop 0.5 0 0")
    ticks(10)

    if (anticheats.isEmpty()) {
        context.restoring(ModuleVoidRescue.INSTANCE) {
            run("tp $playerName 0.5 $islandTop 0.5 0 0")
            ticks(8)
            run("tp $playerName 7.5 $dropY 0.5 37 -21")
            client {
                ModuleVoidRescue.INSTANCE.enabled = true
                it.gameMode!!.setLocalMode(GameType.SPECTATOR)
            }
            awaitClient("the player to be falling with a refused pearl use", 40) { !it.player!!.onGround() }
            ticks(6)
            check(client { !ModuleVoidRescue.INSTANCE.thrownForTest() }) {
                "A refused pearl use was recorded as a completed rescue"
            }
            client { it.gameMode!!.setLocalMode(GameType.SURVIVAL) }
            awaitClient("the pearl use to be accepted and the throw to retry", 200) { it.player!!.onGround() }
            client { ModuleVoidRescue.INSTANCE.enabled = false }
            check(abs(client { it.player!!.y } - islandTop) < 2.0) {
                "A refused pearl use was recorded as a completed rescue and was never retried"
            }
        }
    }

    context.restoring(ModuleVoidRescue.INSTANCE) {
        run("tp $playerName 0.5 $islandTop 0.5 0 0")
        ticks(8)
        run("clear $playerName")
        run("item replace entity $playerName hotbar.0 with minecraft:stone 64")
        run("item replace entity $playerName hotbar.1 with minecraft:ender_pearl 16")
        run("tp $playerName 3.5 ${islandTop + 1} 0.5 37 -21")
        client { ModuleVoidRescue.INSTANCE.enabled = true }
        awaitClient("the player to be falling beside the platform", 40) { !it.player!!.onGround() }
        awaitClient("the block rescue to place a landing block", 200) { it.player!!.onGround() }
        client { ModuleVoidRescue.INSTANCE.enabled = false }
        check(client { it.player!!.y >= islandTop - 2.0 }) {
            "The block rescue did not catch the player beside the island"
        }
        check(client {
            it.level!!.getBlockState(it.player!!.blockPosition().below()).block == Blocks.STONE
        }) { "The player did not land on a block placed by VoidRescue" }
        check(client { it.player!!.inventory.countItem(Items.ENDER_PEARL) == 16 }) {
            "The higher-priority block rescue consumed a pearl"
        }
    }

    context.restoring(ModuleVoidRescue.INSTANCE) {
        run("tp $playerName 0.5 $islandTop 0.5 0 0")
        ticks(8)
        run("clear $playerName")
        client {
            ModuleVoidRescue.INSTANCE.blockRescue.set(false)
            ModuleVoidRescue.INSTANCE.pearlRescue.set(false)
            ModuleVoidRescue.INSTANCE.freezeRescue.set(true)
        }
        run("tp $playerName 7.5 $dropY 0.5 37 -21")
        client { ModuleVoidRescue.INSTANCE.enabled = true }
        awaitClient("the last-resort freeze", 40) { ModuleFreeze.running }
        check(client { ModuleFreeze.enabled }) { "Freeze was not used when both other methods were unavailable" }
        client { ModuleVoidRescue.INSTANCE.enabled = false }
        check(client { !ModuleFreeze.enabled }) { "VoidRescue left Freeze running after being disabled" }
    }

    context.restoring(ModuleVoidRescue.INSTANCE) {
        // The module has to be in the manager at all: an object that nothing registers exists as a class and
        // never as a feature, which is exactly how these three shipped once - compiled, tested, and absent.
        check(client { ModuleManager.any { it === ModuleVoidRescue.INSTANCE } }) {
            "ModuleVoidRescue is not registered in ModuleManager, so it can never be enabled"
        }
        run("tp $playerName 0.5 $islandTop 0.5 0 0")
        client { ModuleVoidRescue.INSTANCE.enabled = true }
        ticks(8)
        run("clear $playerName")
        run("item replace entity $playerName hotbar.0 with minecraft:ender_pearl 16")
        ticks(2)
        val pearlsBefore = client { it.player!!.inventory.getItem(0).count }
        check(pearlsBefore >= 16) { "The pearl did not reach the player: $pearlsBefore" }

        // Off the island: five blocks east of its edge, forty above it, with open air all the way down.
        run("tp $playerName 7.5 $dropY 0.5 37 -21")
        client { ModuleVoidRescue.INSTANCE.enabled = true }

        // The teleport lands the next tick and `onGround` still reads the old value until then; waiting for the air
        // first is what keeps the landing check below from passing on the pose the player was in before the drop.
        awaitClient("the player to be in the air", 40) { !it.player!!.onGround() }
        val viewBefore = client { it.player!!.yRot to it.player!!.xRot }
        awaitClient("the silent rescue aim", 40) { RotationManager.currentRotation != null }
        val aim = client { RotationManager.currentRotation }
        check(aim != null && aim.directionAngleTo(Rotation(viewBefore.first, viewBefore.second)) > 20f) {
            "The test did not produce an aim different from the camera"
        }
        check(client { RotationManager.activeRotationTarget?.movementCorrection == MovementCorrection.SILENT }) {
            "VoidPearl is not using silent movement correction"
        }
        check(client { it.player!!.yRot == viewBefore.first && it.player!!.xRot == viewBefore.second }) {
            "VoidPearl moved the camera while acquiring its silent aim"
        }

        awaitClient("the rescue to put the player down", 200) { it.player!!.onGround() }
        client { ModuleVoidRescue.INSTANCE.enabled = false }
        ticks(2)
        check(client { it.player!!.yRot == viewBefore.first && it.player!!.xRot == viewBefore.second }) {
            "VoidPearl moved the camera during the throw or rotation reset"
        }

        val landedY = client { it.player!!.y }
        check(abs(landedY - islandTop) < 2.0) {
            "The rescue did not put the player on the island: landed at y=$landedY, island top is $islandTop"
        }
        check(client { it.player!!.health > 0f }) { "The player did not survive the rescue" }

        // A pearl left the hand: the stack the player started with is one shorter. Without this the landing above
        // would also pass for a player who simply fell onto something.
        val pearlsAfter = client { it.player!!.inventory.getItem(0).count }
        check(pearlsAfter < pearlsBefore) {
            "No pearl was used ($pearlsBefore -> $pearlsAfter), so the player did not get there by pearl"
        }

        // ---- a pearl kept in the offhand counts ----
        // The module used to search only the nine hotbar slots, so a player who carries the rescue pearl off-hand got
        // no rescue at all. The pearl is taken out of the hotbar and put in the offhand here, and the same fall has to
        // be caught again.
        run("tp $playerName 0.5 $islandTop 0.5 0 0")
        client { ModuleVoidRescue.INSTANCE.enabled = true }
        ticks(8)
        run("clear $playerName")
        run("item replace entity $playerName weapon.offhand with minecraft:ender_pearl 8")
        ticks(4)

        run("tp $playerName 7.5 $dropY 0.5 0 0")
        client { ModuleVoidRescue.INSTANCE.enabled = true }
        awaitClient("the player to be in the air again", 40) { !it.player!!.onGround() }
        awaitClient("the offhand rescue to put the player down", 200) { it.player!!.onGround() }
        client { ModuleVoidRescue.INSTANCE.enabled = false }

        val offhandLandedY = client { it.player!!.y }
        check(abs(offhandLandedY - islandTop) < 2.0) {
            "A pearl in the offhand did not rescue the player: landed at y=$offhandLandedY, island top is $islandTop"
        }
        check(client { it.player!!.health > 0f }) { "The player did not survive the offhand rescue" }

        // ---- a short hop is not a fall ----
        // The threshold is the drop below the player, so walking off a single block must not spend a pearl.
        run("tp $playerName 0.5 $islandTop 0.5 0 0")
        ticks(6)
        run("item replace entity $playerName hotbar.0 with minecraft:ender_pearl 4")
        run("tp $playerName 2.5 ${islandTop + 2} 0.5 0 0")
        ticks(3)
        val hopBefore = client { it.player!!.inventory.getItem(0).count }
        client { ModuleVoidRescue.INSTANCE.enabled = true }
        awaitClient("the short hop to land", 60) { it.player!!.onGround() }
        client { ModuleVoidRescue.INSTANCE.enabled = false }
        val hopAfter = client { it.player!!.inventory.getItem(0).count }
        check(hopAfter == hopBefore) {
            "A two-block hop spent a pearl ($hopBefore -> $hopAfter); the threshold is the drop below the player"
        }

        // ---- the hard case: falling in open air with the nearest land far away ----
        // This is the scenario that was reported as "it takes seconds and then fails". The platform is out of the way
        // and the only land is the natural terrain far below and away, so the search has to look at candidates which
        // can be reached from nowhere near the player.
        run("tp $playerName 0.5 $islandTop 0.5 0 0")
        ticks(8)
        run("item replace entity $playerName hotbar.0 with minecraft:ender_pearl 8")
        ticks(3)
        run("tp $playerName 60.5 ${dropY + 40} 60.5 0 0")
        client { ModuleVoidRescue.INSTANCE.enabled = true }
        awaitClient("the player to be in the air far away", 40) { !it.player!!.onGround() }
        awaitClient("the far rescue to put the player down", 300) { it.player!!.onGround() }
        client { ModuleVoidRescue.INSTANCE.enabled = false }
        val farY = client { it.player!!.y }
        check(client { it.player!!.health > 0f }) { "The player died on the far fall (landed at y=$farY)" }
    }
}
