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
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguage
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguageChoice
import net.ccbluex.liquidbounce.render.FontManager
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.input.CharacterEvent
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO

class NativeClickGuiGameTest : ClientGameTest({ context: ClientGameTestContext ->
    check(context.fromClient { FontManager.isLoaded }) {
        "The bundled font must be loaded before the ClickGUI draws"
    }
    val language = context.fromClient { UILanguage.current }
    val worldSpace = context.fromClient { ModuleClickGui.nativeWorldSpace }
    try {
        context.fromClient { client ->
            client.options.guiScale().set(1)
            ModuleClickGui.nativeWorldSpace = false
            UILanguage.set(UILanguageChoice.ENGLISH)
        }
        context.input.resizeWindow(1280, 720)
        context.waitTicks(3)
        context.setScreen { SimpleClickGuiScreen() }
        context.waitForScreen(SimpleClickGuiScreen::class.java)
        context.waitTicks(5)

        val initial = ImageIO.read(context.takeScreenshot("simple-clickgui-main").toFile())
        ImageIO.write(initial, "png", File("../../reports/clickgui/original-main.png").apply { parentFile.mkdirs() })
        check(originalClickGuiAccentPixels(initial) > 500) {
            "The original ClickGUI accent borders did not reach the frame"
        }
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).visibleModulesForTest().isNotEmpty()
        }) { "The module registry is empty" }
        check(context.fromClient {
            (it.gui.screen() as SimpleClickGuiScreen).panelDrawOrderForTest() == listOf("main")
        }) { "Opening ClickGUI must show only Main until the player selects category cards" }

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
        val settings = ImageIO.read(context.takeScreenshot("simple-clickgui-settings").toFile())
        ImageIO.write(
            settings, "png", File("../../reports/clickgui/original-settings.png").apply { parentFile.mkdirs() },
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
            check(originalClickGuiAccentPixels(frame) > 100) {
                "At ${windowWidth}x$windowHeight the original panel accents did not reach the frame"
            }
        }

        context.fromClient { it.options.guiScale().set(2) }
        context.waitTicks(4)
        val scaled = ImageIO.read(context.takeScreenshot("simple-clickgui-scale-2").toFile())
        check(originalClickGuiAccentPixels(scaled) > 100) {
            "At GUI scale 2 the original panel accents did not reach the frame"
        }
        context.input.pressKey(InputConstants.KEY_ESCAPE)
        context.waitTicks(2)
    } finally {
        context.fromClient { client ->
            client.options.guiScale().set(1)
            ModuleClickGui.nativeWorldSpace = worldSpace
            UILanguage.set(language)
        }
    }
})

private fun originalClickGuiAccentPixels(image: BufferedImage): Int {
    var count = 0
    for (y in 0 until image.height) {
        for (x in 0 until image.width) {
            val rgb = image.getRGB(x, y)
            val r = rgb shr 16 and 0xFF
            val g = rgb shr 8 and 0xFF
            val b = rgb and 0xFF
            if (r in 0x40..0x4C && g in 0x71..0x7D && b >= 0xF8) count++
        }
    }
    return count
}
