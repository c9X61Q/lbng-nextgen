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

import kotlin.ranges.IntRange
import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.MovementInputEvent
import net.ccbluex.gametest.harness.ServerGameTest
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleAutoTotem
import net.ccbluex.liquidbounce.features.module.modules.player.offhand.ModuleOffhand
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput
import net.minecraft.world.item.Items

class AutoTotemGameTest : SingleplayerGameTest(autoTotem)

class AutoTotemServerGameTest : ServerGameTest(autoTotem)

private val autoTotem: GameTestScope.() -> Unit = {
    run("gamemode survival $playerName")
    run("clear $playerName")
    client { ModuleOffhand.enabled = false }

    context.restoring(ModuleAutoTotem.INSTANCE) {
        run("give $playerName minecraft:totem_of_undying 1")
        run("item replace entity $playerName weapon.offhand with minecraft:stone 1")
        ticks(3)
        check(client { it.player!!.inventory.getItem(0).`is`(Items.TOTEM_OF_UNDYING) }) {
            "The test server did not put the totem in hotbar slot zero: " +
                client { m ->
                    "actual=${m.player!!.inventory.getItem(0)} " +
                        "count=${m.player!!.inventory.countItem(Items.TOTEM_OF_UNDYING)}"
                }
        }
        client {
            ModuleAutoTotem.INSTANCE.openInventory.set(false)
            ModuleAutoTotem.INSTANCE.inventoryOnly.set(false)
            ModuleAutoTotem.INSTANCE.randomSlot.set(false)
            ModuleAutoTotem.INSTANCE.extraRandomization.set(false)
            ModuleAutoTotem.INSTANCE.delay.set(IntRange(0, 0))
            ModuleAutoTotem.INSTANCE.enabled = true
        }

        awaitClient("the totem to be swapped into the offhand on the real server", 60) {
            it.player!!.offhandItem.`is`(Items.TOTEM_OF_UNDYING)
        }
        check(client { it.player!!.offhandItem.count == 1 }) {
            "The offhand did not receive the complete totem stack: " +
                client { m -> m.player!!.offhandItem.toString() }
        }
        check(client { it.player!!.inventory.getItem(0).`is`(Items.STONE) }) {
            "The previous offhand item was not returned by the container swap"
        }
        client { ModuleAutoTotem.INSTANCE.enabled = false }
        ticks(3)
    }

    context.restoring(ModuleAutoTotem.INSTANCE) {
        run("clear $playerName")
        run("give $playerName minecraft:totem_of_undying 1")
        run("item replace entity $playerName weapon.offhand with minecraft:stone 1")
        ticks(3)
        client {
            ModuleAutoTotem.INSTANCE.openInventory.set(true)
            ModuleAutoTotem.INSTANCE.closeInventory.set(true)
            ModuleAutoTotem.INSTANCE.delay.set(IntRange(0, 0))
            ModuleAutoTotem.INSTANCE.enabled = true
        }
        awaitClient("the inventory-assisted totem swap", 80) {
            it.player!!.offhandItem.`is`(Items.TOTEM_OF_UNDYING)
        }
        awaitClient("the inventory to close after equipping", 60) { it.gui.screen() == null }
        check(client { it.player!!.offhandItem.`is`(Items.TOTEM_OF_UNDYING) }) {
            "Closing the inventory reverted the equipped totem"
        }
        client { ModuleAutoTotem.INSTANCE.enabled = false }
        ticks(3)
    }

    context.restoring(ModuleAutoTotem.INSTANCE) {
        run("clear $playerName")
        run("give $playerName minecraft:totem_of_undying 1")
        run("item replace entity $playerName weapon.offhand with minecraft:stone 1")
        ticks(3)
        client {
            ModuleAutoTotem.INSTANCE.openInventory.set(true)
            ModuleAutoTotem.INSTANCE.silentOpen.set(true)
            ModuleAutoTotem.INSTANCE.silentMoveDelay.set(IntRange(200, 200))
            ModuleAutoTotem.INSTANCE.delay.set(IntRange(0, 0))
            ModuleAutoTotem.INSTANCE.enabled = true
        }
        check(client { it.gui.screen() == null }) { "SilentOpen displayed the inventory screen" }
        awaitClient("silent movement, jump and sneak suppression", 20) {
            val event = MovementInputEvent(DirectionalInput.FORWARDS, jump = true, sneak = true)
            EventManager.callEvent(event)
            !event.directionalInput.isMoving && !event.jump && !event.sneak
        }

        awaitClient("the silent totem swap", 80) {
            it.player!!.offhandItem.`is`(Items.TOTEM_OF_UNDYING)
        }
        check(client { it.gui.screen() == null }) { "SilentOpen left a visible inventory screen behind" }
        client { ModuleAutoTotem.INSTANCE.enabled = false }
        ticks(3)
    }
}
