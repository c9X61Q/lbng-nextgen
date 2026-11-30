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

import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.ModuleKillAura
import net.ccbluex.liquidbounce.features.module.modules.combat.killaura.features.KillAuraFightBot
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.LivingEntity

private const val ATTACK_TIMEOUT_TICKS = 160

class KillAuraGameTest : SingleplayerGameTest({
    context.restoring(ModuleKillAura) {
        val y = origin.y
        run("difficulty easy")
        run("gamemode creative $playerName")
        run("kill @e[type=minecraft:husk]")
        run("summon husk 0.5 $y 3.0 {NoAI:1b,Silent:1b,PersistenceRequired:1b}")
        run("tp $playerName 0.5 $y 0.5 0 0")
        ticks(20)

        client {
            KillAuraFightBot.enabled = false
            ModuleKillAura.enabled = true
        }

        var acquiredTarget = false
        var health = 20f
        for (tick in 1..ATTACK_TIMEOUT_TICKS) {
            ticks(1)
            health = client { client ->
                val husk = checkNotNull(client.level).entitiesForRendering()
                    .first { it.type == EntityTypes.HUSK } as LivingEntity
                acquiredTarget = acquiredTarget || ModuleKillAura.targetTracker.target === husk
                husk.health
            }
            if (health < 20f) {
                break
            }
        }

        check(acquiredTarget) { "KillAura was enabled and running but never acquired the husk" }
        check(health < 20f) {
            "KillAura acquired the husk but never damaged it; enabled=${ModuleKillAura.enabled}, " +
                "running=${ModuleKillAura.running}, health=$health"
        }
    }
})
