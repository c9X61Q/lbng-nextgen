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

import net.ccbluex.gametest.harness.ClientGameTest
import net.ccbluex.liquidbounce.config.types.group.ToggleableValueGroup
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.integration.screen.nativeui.flattenValueRows

/**
 * The settings list a player actually sees must stay short: features that are switched off fold their settings away,
 * and Scaffold's tuning numbers live in one folded group instead of flooding the card.
 */
class ScaffoldSettingsLayoutGameTest : ClientGameTest({ context ->
    fun rows(): List<String> = context.fromClient { flattenValueRows(ModuleScaffold).map { it.name } }

    fun setGroupEnabled(name: String, enabled: Boolean) = context.fromClient {
        (ModuleScaffold.settings[name] as? ToggleableValueGroup)?.enabled = enabled
    }

    val folded = rows()
    // Dumped for visibility: the assertion below is what matters.

    check("Technique" in folded) { "The technique selector must stay visible: $folded" }
    check("Delay" !in folded) { "Scaffold's tuning numbers must start folded in Advanced: $folded" }
    check("SameY" !in folded) { "Scaffold's tuning numbers must start folded in Advanced: $folded" }

    // A disabled feature shows its switch but none of its settings.
    setGroupEnabled("Blink", false)
    val blinkFolded = rows()
    check("Blink" in blinkFolded) { "A folded feature must still show its switch: $blinkFolded" }
    check("Time" !in blinkFolded) { "A folded feature leaked its settings: $blinkFolded" }

    // Turning the group on reveals its children.
    setGroupEnabled("Blink", true)
    val blinkOpen = rows()
    check("Time" in blinkOpen) { "Blink's settings did not appear when enabled: $blinkOpen" }

    // Advanced is folded by default and reveals the numbers when switched on.
    setGroupEnabled("Advanced", true)
    val advancedOpen = rows()
    check("Delay" in advancedOpen) { "Advanced did not reveal its numbers: $advancedOpen" }
    check("SameY" in advancedOpen) { "Advanced did not reveal its numbers: $advancedOpen" }

    // Guard against the list growing back into a wall: the folded card is what the player opens first.
    check(folded.size <= 60) { "Scaffold's folded settings list grew too long (${folded.size}): $folded" }
})
