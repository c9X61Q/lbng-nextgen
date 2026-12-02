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
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguage
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguageChoice
import net.ccbluex.liquidbounce.integration.screen.nativeui.displayNameIsCovered
import net.ccbluex.liquidbounce.integration.screen.nativeui.flattenValueRows
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/**
 * The Chinese interface, drawn by the real painter at a real GUI scale.
 *
 * The unit tests pin the weight of the bundled Han face and the table of names; neither of them proves that a Chinese
 * label actually lands on screen as solid strokes. This test opens the same interface in English and in Chinese and
 * compares the ink of the two frames, because "the Chinese is blurry" is a claim about pixels relative to the Latin
 * type next to it - not about an absolute number.
 */
class NativeChineseUiGameTest : ClientGameTest({ context: ClientGameTestContext ->
    val language = context.fromClient { UILanguage.current }
    val visibility = context.fromClient { _ ->
        ModuleCategories.entries.associateWith { ModuleClickGui.isCategoryVisible(it.tag) }
    }

    // Every setting of every built-in module has to read in Chinese. The registry only exists in a running client, so
    // this is checked here rather than in a unit test; a new setting whose words the table does not know would show
    // up as one English word among Chinese ones.
    val uncovered = context.fromClient { _ ->
        ModuleManager.flatMap { module -> flattenValueRows(module) }
            .map { it.name }
            .distinct()
            .filterNot(::displayNameIsCovered)
            .sorted()
    }
    check(uncovered.isEmpty()) { "These settings have no Chinese label: $uncovered" }

    try {
        context.fromClient { client ->
            client.options.guiScale().set(2)
            ModuleCategories.entries.forEach { ModuleClickGui.setCategoryVisible(it.tag, false) }
        }
        context.input.resizeWindow(1280, 720)
        context.waitTicks(3)

        context.setScreen { NativeClickGuiScreen() }
        context.waitForScreen(NativeClickGuiScreen::class.java)
        context.waitTicks(4)

        val english = ImageIO.read(context.takeScreenshot("chinese-main-card-english").toFile())
        val englishInk = textInk(english)
        check(englishInk.pixels > 200) { "The English main card drew almost no text (${englishInk.pixels} px)" }

        context.fromClient { UILanguage.set(UILanguageChoice.CHINESE) }
        context.waitTicks(4)
        val chinese = ImageIO.read(context.takeScreenshot("chinese-main-card").toFile())
        val chineseInk = textInk(chinese)
        check(chineseInk.pixels > 200) { "The Chinese main card drew almost no text (${chineseInk.pixels} px)" }

        // The point of the Medium Han face: Chinese must be as solid as the Latin type it sits beside. Measured on the
        // shipped frames, a Regular Han face reaches 0.96 of the English stroke cores and the Medium one 1.30, so the
        // bar sits between them.
        check(chineseInk.brightPixels >= englishInk.brightPixels * 1.15) {
            "The Chinese on the main card is lighter than the English next to it " +
                "(Chinese ${chineseInk.brightPixels}, English ${englishInk.brightPixels} solid pixels)"
        }

        val tag = ModuleCategories.entries.first().tag
        context.fromClient {
            val screen = it.gui.screen() as NativeClickGuiScreen
            UILanguage.set(UILanguageChoice.ENGLISH)
            if (screen.panelStatesForTest().firstOrNull { state -> state.first == tag }?.second == false) {
                screen.togglePanelForTest(tag)
            }
        }
        context.waitTicks(5)
        ImageIO.read(context.takeScreenshot("english-module-list").toFile())
        context.fromClient { UILanguage.set(UILanguageChoice.CHINESE) }
        context.waitTicks(4)
        val chineseList = textInk(ImageIO.read(context.takeScreenshot("chinese-module-list").toFile()))
        check(chineseList.pixels > 200) { "The expanded Chinese module list drew almost no text" }
        check(chineseList.brightPixels > 200) {
            "The expanded Chinese module list has no solid glyph strokes"
        }
    } finally {
        context.fromClient { client ->
            client.options.guiScale().set(1)
            UILanguage.set(language)
            visibility.forEach { (category, visible) -> ModuleClickGui.setCategoryVisible(category.tag, visible) }
        }
    }
})

/** Text pixels on a frame, and the near-white pixels among them that are a stroke's solid core. */
private class Ink(val pixels: Int, val brightPixels: Int)

/**
 * Measures the type on [image].
 *
 * A card's glass is a low, even value, so the top of the luminance range is the glyphs. A stroke narrower than a pixel
 * never reaches near-white, so counting those pixels separates a face whose strokes fill their width from one that
 * only greys the edges - which is exactly the washed-out look this measures.
 */
private fun textInk(image: BufferedImage): Ink {
    var pixels = 0
    var bright = 0
    for (y in 0 until image.height) {
        for (x in 0 until image.width) {
            val rgb = image.getRGB(x, y)
            val r = rgb shr 16 and 0xFF
            val g = rgb shr 8 and 0xFF
            val b = rgb and 0xFF
            val luminance = (r * 299 + g * 587 + b * 114) / 1000
            if (luminance < 150) continue
            pixels++
            if (luminance >= 235) bright++
        }
    }
    return Ink(pixels, bright)
}
