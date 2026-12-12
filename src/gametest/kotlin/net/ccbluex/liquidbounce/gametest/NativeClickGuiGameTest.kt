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
import net.ccbluex.gametest.harness.ClientGameTest
import net.ccbluex.liquidbounce.additions.setPosition
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenDrag`
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenPress`
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenRelease`
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguage
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguageChoice
import net.ccbluex.liquidbounce.render.FontManager
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.input.CharacterEvent
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

class NativeClickGuiGameTest : ClientGameTest({ context: ClientGameTestContext ->
    check(context.fromClient { FontManager.isLoaded }) {
        "The bundled font must be loaded before the ClickGUI draws"
    }
    val language = context.fromClient { UILanguage.current }
    val worldSpace = context.fromClient { ModuleClickGui.nativeWorldSpace }
    val hudScale = context.fromClient { ModuleHud.scale }
    val restoreWorkspace = context.fromClient {
        val categories = ModuleClickGui.categoryVisibility.keys.associateWith(ModuleClickGui::isCategoryVisible)
        val combatExpanded = ModuleClickGui.isPanelExpanded("Combat")
        val (combatX, combatY) = ModuleClickGui.cardOffset("Combat")
        val modules = listOf("CrystalAura2", "KillAura", "HUD").associateWith(ModuleClickGui::isModuleExpanded)
        val restore: () -> Unit = {
            categories.forEach { (tag, visible) -> ModuleClickGui.setCategoryVisible(tag, visible) }
            ModuleClickGui.setPanelExpanded("Combat", combatExpanded)
            ModuleClickGui.setCardOffset("Combat", combatX, combatY)
            modules.forEach { (name, expanded) -> ModuleClickGui.setModuleExpanded(name, expanded) }
        }
        restore
    }
    try {
        context.fromClient { client ->
            client.options.guiScale().set(1)
            ModuleClickGui.nativeWorldSpace = false
            ModuleClickGui.categoryVisibility.keys.forEach { ModuleClickGui.setCategoryVisible(it, false) }
            ModuleClickGui.setCardOffset("Combat", 0f, 0f)
            UILanguage.set(UILanguageChoice.ENGLISH)
        }
        context.input.resizeWindow(1280, 720)
        context.waitTicks(3)
        context.setScreen { SimpleClickGuiScreen() }
        context.waitForScreen(SimpleClickGuiScreen::class.java)
        context.waitTicks(5)

        val initial = ImageIO.read(context.takeScreenshot("simple-clickgui-main").toFile())
        ImageIO.write(initial, "png", File("../../reports/clickgui/amber-main.png").apply { parentFile.mkdirs() })
        check(amberClickGuiAccentPixels(initial) > 110) {
            "The amber ClickGUI search and controls did not reach the frame"
        }
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).visibleModulesForTest().isNotEmpty()
        }) { "The module registry is empty" }
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).panelDrawOrderForTest() == listOf("main")
        }) { "Opening ClickGUI must show only Main until the player selects category cards" }

        context.fromClient {
            ModuleClickGui.setCategoryVisible("Combat", true)
            val screen = it.gui.screen() as SimpleClickGuiScreen
            if (screen.panelStatesForTest().first { state -> state.first == "Combat" }.second) {
                screen.togglePanelForTest("Combat")
            }
        }
        context.waitTicks(2)
        context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            val (left, top) = checkNotNull(screen.panelPositionForTest("Combat"))
            val scale = screen.uiScaleForTest().toDouble()
            val x = (left + 100f) * scale
            val y = (top + 20f) * scale
            it.mouseHandler.`liquidbounce$simulateScreenPress`(x.toDouble(), y.toDouble(),
                InputConstants.MOUSE_BUTTON_RIGHT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        context.waitTicks(2)
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).panelStatesForTest()
                .first { state -> state.first == "Combat" }.second
        }) { "Right-clicking a panel header did not expand it" }

        val workspace = ImageIO.read(context.takeScreenshot("amber-clickgui-workspace").toFile())
        ImageIO.write(workspace, "png", File("../../reports/clickgui/amber-workspace.png"))

        context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            val (left, top) = checkNotNull(screen.panelPositionForTest("Combat"))
            val scale = screen.uiScaleForTest().toDouble()
            val x = (left + 100f) * scale
            val y = (top + 20f) * scale
            it.mouseHandler.`liquidbounce$simulateScreenPress`(x.toDouble(), y.toDouble(),
                InputConstants.MOUSE_BUTTON_LEFT)
            it.mouseHandler.setPosition(x = (left - 162f) * scale, y = y.toDouble())
            it.mouseHandler.`liquidbounce$simulateScreenDrag`(-262.0 * scale, 0.0)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        context.waitTicks(2)
        check(context.fromClient {
            val position = (it.gui.screen() as SimpleClickGuiScreen).panelPositionForTest("Combat")
            position != null && position.first == 20f
        }) { "Left-dragging a panel header did not move it" }

        context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            val (left, top) = checkNotNull(screen.panelPositionForTest("Combat"))
            val scale = screen.uiScaleForTest().toDouble()
            it.mouseHandler.`liquidbounce$simulateScreenPress`((left + 100.0f) * scale, (top + 20.0f) * scale,
                InputConstants.MOUSE_BUTTON_LEFT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        context.waitTicks(2)
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).panelDrawOrderForTest().lastOrNull() == "Combat"
        }) { "The most recently clicked collapsed panel did not come to the front" }

        context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            val (left, top) = checkNotNull(screen.panelPositionForTest("Combat"))
            val scale = screen.uiScaleForTest().toDouble()
            it.mouseHandler.`liquidbounce$simulateScreenPress`((left + 100.0f) * scale, (top + 20.0f) * scale,
                InputConstants.MOUSE_BUTTON_RIGHT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        context.waitTicks(2)
        context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            screen.charTyped(CharacterEvent('c'.code))
            screen.charTyped(CharacterEvent('r'.code))
            screen.charTyped(CharacterEvent('y'.code))
        }
        context.waitTicks(3)
        val searched = context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).visibleModulesForTest()
        }
        check(searched.any { it.contains("Crystal", ignoreCase = true) }) {
            "Global search did not find CrystalAura2: $searched"
        }
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).textInputRunningForTest()
        }) { "The native text-input channel is not active" }

        repeat(3) { context.input.pressKey(InputConstants.KEY_BACKSPACE) }
        context.waitTicks(3)
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).searchTextForTest().isEmpty()
        }) { "Backspace did not clear search" }

        context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            screen.openSettingsForTest("CrystalAura2")
            screen.openSettingsForTest("KillAura")
        }
        context.waitTicks(4)
        check(context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            screen.selectedModuleForTest() == "KillAura" &&
                screen.expandedModulesForTest().containsAll(listOf("CrystalAura2", "KillAura"))
        }) { "Original ClickGUI must allow multiple inline setting groups to stay expanded" }
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).panelDrawOrderForTest().lastOrNull() == "Combat"
        }) { "Collapsed panels must never paint over expanded module settings" }
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).settingNamesForTest("KillAura")
                .containsAll(listOf("Bind", "Hidden"))
        }) { "Expanded modules must retain the original Bind and Hidden editors" }

        context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            screen.openSettingsForTest("HUD")
        }
        context.waitTicks(4)
        check(context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            "HUD" in screen.visibleModulesForTest() && screen.settingNamesForTest("HUD")
                .containsAll(listOf("Arraylist", "Notifications", "Keybinds", "Scale"))
        }) { "ClickGUI must expose the HUD panes and their scale even while HUD is hidden from the arraylist" }
        context.fromClient {
            val screen = it.gui.screen() as SimpleClickGuiScreen
            val rect = checkNotNull(screen.settingRectForTest("HUD", "Scale"))
            val x = (rect[0] + (rect[2] - rect[0]) * 0.75f) * rect[4]
            val y = (rect[1] + rect[3]) * 0.5f * rect[4]
            it.mouseHandler.`liquidbounce$simulateScreenPress`(x.toDouble(), y.toDouble(),
                InputConstants.MOUSE_BUTTON_LEFT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        context.waitTicks(2)
        check(context.fromClient { abs(ModuleHud.scale - 1.35f) < 0.01f }) {
            "Clicking the HUD scale slider in ClickGUI did not update the HUD scale"
        }
        ImageIO.read(context.takeScreenshot("simple-clickgui-hud-settings").toFile())

        val settings = ImageIO.read(context.takeScreenshot("simple-clickgui-settings").toFile())
        ImageIO.write(
            settings, "png", File("../../reports/clickgui/amber-settings.png").apply { parentFile.mkdirs() },
        )

        context.fromClient { it.gui.setScreen(null) }
        context.setScreen { SimpleClickGuiScreen() }
        context.waitTicks(3)
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).expandedModulesForTest()
                .containsAll(listOf("CrystalAura2", "KillAura"))
        }) { "Reopening ClickGUI lost the original per-module expansion state" }

        UILanguage.set(UILanguageChoice.CHINESE)
        context.waitTicks(3)
        ImageIO.read(context.takeScreenshot("simple-clickgui-chinese").toFile())
        UILanguage.set(UILanguageChoice.ENGLISH)

        for ((windowWidth, windowHeight) in listOf(854 to 480, 1920 to 1080)) {
            context.input.resizeWindow(windowWidth, windowHeight)
            context.waitTicks(3)
            val frame = ImageIO.read(context.takeScreenshot("simple-clickgui-$windowWidth").toFile())
            check(amberClickGuiAccentPixels(frame) > 40) {
                "At ${windowWidth}x$windowHeight the amber panel accents did not reach the frame"
            }
        }

        context.fromClient { it.options.guiScale().set(2) }
        context.waitTicks(4)
        val scaled = ImageIO.read(context.takeScreenshot("simple-clickgui-scale-2").toFile())
        check(amberClickGuiAccentPixels(scaled) > 40) {
            "At GUI scale 2 the amber panel accents did not reach the frame"
        }
        context.input.pressKey(InputConstants.KEY_ESCAPE)
        context.waitTicks(2)
    } finally {
        context.fromClient { client ->
            if (client.gui.screen() is SimpleClickGuiScreen) client.gui.setScreen(null)
            restoreWorkspace()
            ModuleHud.settings.getValue("Scale").setByString(hudScale.toString())
            client.options.guiScale().set(1)
            ModuleClickGui.nativeWorldSpace = worldSpace
            UILanguage.set(language)
        }
    }
})

private fun amberClickGuiAccentPixels(image: BufferedImage): Int {
    var count = 0
    for (y in 0 until image.height) {
        for (x in 0 until image.width) {
            val rgb = image.getRGB(x, y)
            val r = rgb shr 16 and 0xFF
            val g = rgb shr 8 and 0xFF
            val b = rgb and 0xFF
            val amber = r in 0xEE..0xF8 && g in 0xBD..0xCB && b in 0x72..0x83
            val amberOutline = r in 0x70..0x99 && g in 0x5A..0x7C && b in 0x3A..0x54 &&
                r - g >= 0x10 && g - b >= 0x1D
            if (amber || amberOutline) count++
        }
    }
    return count
}
