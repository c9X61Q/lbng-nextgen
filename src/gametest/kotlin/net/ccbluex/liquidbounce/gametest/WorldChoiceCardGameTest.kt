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
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenPress`
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenRelease`
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold
import net.ccbluex.liquidbounce.integration.screen.nativeui.CardLayout
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeWorldClickGuiGameTestHook
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeWorldClickGuiSession
import net.ccbluex.liquidbounce.integration.screen.nativeui.choiceOptions
import net.ccbluex.liquidbounce.integration.screen.nativeui.flattenValueRows
import net.ccbluex.liquidbounce.integration.screen.nativeui.formatValueShort
import net.ccbluex.liquidbounce.integration.screen.nativeui.selectedChoice
import net.ccbluex.liquidbounce.integration.screen.nativeui.settingsTagOf

/**
 * A choice setting shows the option that is active and, in world mode, opens a list card of its options; picking one
 * applies it and closes the card.
 */
class WorldChoiceCardGameTest : SingleplayerGameTest({
    val y = origin.y
    run("gamemode creative $playerName")
    run("tp $playerName 0.5 $y 0.5 0 0")
    client { it.options.guiScale().set(2) }
    ticks(10)

    val technique = ModuleScaffold.settings["Technique"] ?: error("Scaffold has no Technique setting")

    // The label must name the active option, not report the number of options as if it were a multi-select.
    check(formatValueShort(technique) == "Normal") {
        "The technique label reads '${formatValueShort(technique)}' instead of the active mode"
    }
    val options = choiceOptions(technique)
    check(options.contains("LegitLike")) { "The option list is wrong: $options" }
    check(selectedChoice(technique) == "Normal") { "The selected option is wrong: ${selectedChoice(technique)}" }

    client { ModuleClickGui.nativeWorldSpace = true }
    client { ModuleClickGui.enabled = true }
    ticks(4)

    fun session(): NativeWorldClickGuiSession =
        NativeWorldClickGuiGameTestHook.sessionOf(client { it.gui.screen() as NativeClickGuiScreen })
            ?: throw AssertionError("The world session is missing")

    // Open Scaffold's settings card directly; the world layout owns where it lands.
    val settingsTag = settingsTagOf(ModuleScaffold)
    client { (it.gui.screen() as NativeClickGuiScreen).setCategoryVisible(settingsTag, true) }
    ticks(2)

    // Press the Technique row: a choice card must appear beside the settings card.
    val rows = client { flattenValueRows(ModuleScaffold) }
    val techniqueIndex = rows.indexOfFirst { it === technique }
    check(techniqueIndex >= 0) { "Technique is not among the settings rows" }
    val techniqueY = CardLayout.VIEWPORT_TOP + techniqueIndex * CardLayout.SETTING_ROW_HEIGHT +
        CardLayout.SETTING_ROW_HEIGHT / 2f

    client { session().aimOverride = settingsTag to (30f to techniqueY) }
    ticks(2)
    client {
        val s = it.gui.screen() as NativeClickGuiScreen
        it.mouseHandler.`liquidbounce$simulateScreenPress`(
            s.width / 2.0, s.height / 2.0, InputConstants.MOUSE_BUTTON_LEFT,
        )
    }
    ticks(2)
    client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
    ticks(2)

    val choiceTag = client { session().cards.keys.firstOrNull { it.startsWith("choice:") } }
    check(choiceTag != null) {
        "Pressing a choice setting did not open a choice card: ${client { session().cards.keys }}"
    }

    // Pick LegitLike from the list; the value changes and the card closes.
    val optionIndex = options.indexOf("LegitLike")
    val optionY = CardLayout.VIEWPORT_TOP + optionIndex * CardLayout.SETTING_ROW_HEIGHT +
        CardLayout.SETTING_ROW_HEIGHT / 2f
    client { session().aimOverride = choiceTag!! to (30f to optionY) }
    ticks(2)
    client {
        val s = it.gui.screen() as NativeClickGuiScreen
        it.mouseHandler.`liquidbounce$simulateScreenPress`(
            s.width / 2.0, s.height / 2.0, InputConstants.MOUSE_BUTTON_LEFT,
        )
    }
    ticks(2)
    client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
    ticks(2)

    check(selectedChoice(technique) == "LegitLike") {
        "Picking an option did not apply it: ${selectedChoice(technique)}"
    }
    check(client { !session().cards.containsKey(choiceTag) }) {
        "The choice card stayed open after a pick"
    }
})
