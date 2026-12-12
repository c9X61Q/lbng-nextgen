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

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleAutoGapple
import net.minecraft.world.InteractionHand
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.item.Items

class AutoGappleGameTest : SingleplayerGameTest({
    val module = ModuleAutoGapple.INSTANCE
    run("gamemode survival $playerName")
    run("gamerule minecraft:natural_health_regeneration false")

    context.restoring(module) {
        run("clear $playerName")
        run("item replace entity $playerName hotbar.4 with minecraft:golden_apple 1")
        run("item replace entity $playerName weapon.offhand with minecraft:enchanted_golden_apple 1")
        run("damage $playerName 10 minecraft:generic")
        awaitClient("ten health points") { it.player!!.health == 10f }
        client {
            it.player!!.inventory.selectedSlot = 0
            module.health.set(10f)
            module.silent.set(true)
            module.enabled = true
        }
        ticks(12)
        check(client { !it.player!!.isUsingItem && module.eatingProgress() < 0f }) {
            "AutoGapple started eating at the threshold"
        }

        run("damage $playerName 1 minecraft:generic")
        awaitClient("progress while silently eating the ordinary apple", 40) { game ->
            val player = game.player!!
            player.health < 10f && player.useItem.`is`(Items.GOLDEN_APPLE) &&
                module.eatingProgress() > 0f && player.inventory.selectedSlot == 0
        }
        awaitClient("the server to finish the ordinary apple", 60) { game ->
            val player = game.player!!
            player.hasEffect(MobEffects.REGENERATION) && player.inventory.getItem(4).isEmpty
        }
        check(client { it.player!!.offhandItem.`is`(Items.ENCHANTED_GOLDEN_APPLE) }) {
            "AutoGapple consumed the enchanted apple in preference to the ordinary apple"
        }
        client { module.enabled = false }

        run("effect clear $playerName")
        run("effect give $playerName minecraft:instant_health 1 3 true")
        run("clear $playerName")
        run("item replace entity $playerName hotbar.5 with minecraft:enchanted_golden_apple 1")
        awaitClient("full health") { it.player!!.health == 20f }
        run("damage $playerName 11 minecraft:generic")
        awaitClient("nine health points") { it.player!!.health == 9f }
        client {
            it.player!!.inventory.selectedSlot = 2
            module.silent.set(false)
            module.enabled = true
        }
        awaitClient("the enchanted fallback to be selected visibly", 40) { game ->
            val player = game.player!!
            player.usedItemHand == InteractionHand.MAIN_HAND && player.useItem.`is`(Items.ENCHANTED_GOLDEN_APPLE) &&
                module.eatingProgress() > 0f && player.inventory.selectedSlot == 5
        }
        awaitClient("the enchanted apple to finish and the hotbar slot to be restored", 60) { game ->
            val player = game.player!!
            player.hasEffect(MobEffects.FIRE_RESISTANCE) && player.inventory.getItem(5).isEmpty &&
                module.eatingProgress() < 0f && player.inventory.selectedSlot == 2
        }
    }
})
