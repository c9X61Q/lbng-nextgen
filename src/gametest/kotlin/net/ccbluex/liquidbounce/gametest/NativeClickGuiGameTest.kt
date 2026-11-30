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
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.integration.screen.nativeui.ChoiceEntry
import net.ccbluex.liquidbounce.integration.screen.nativeui.ChoicePopup
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.render.FontManager
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import net.minecraft.client.input.CharacterEvent
import java.awt.image.BufferedImage
import javax.imageio.ImageIO

/**
 * The flat ClickGUI.
 *
 * The interface is one row of cards anchored to the left edge: the main card always, then one card per category the
 * player switched on from it. The checks here are the ones a player would notice: it opens on the main card alone, a
 * category switched on becomes its own card, and the row survives a window resize and a GUI scale change without
 * losing its rows.
 *
 * Run with `./gradlew runClientGameTest -PgameTestServerOnly=NativeClickGui`. It needs no world.
 */
class NativeClickGuiGameTest : ClientGameTest({ context: ClientGameTestContext ->
    check(context.fromClient { FontManager.isLoaded }) {
        "The bundled font must be loaded before the ClickGUI draws"
    }

    // Which cards exist is configuration, and the tests that run after this one read it.
    val visibility = context.fromClient { _ ->
        ModuleCategories.entries.associateWith { ModuleClickGui.isCategoryVisible(it.tag) }
    }
    try {
        context.fromClient { client ->
            client.options.guiScale().set(1)
            // A fresh interface opens on the main card alone, so the screenshot has to start from that state even if
            // the profile carries cards from an earlier run.
            ModuleCategories.entries.forEach { ModuleClickGui.setCategoryVisible(it.tag, false) }
        }
        context.input.resizeWindow(1280, 720)
        context.waitTicks(3)

        context.setScreen { NativeClickGuiScreen() }
        context.waitForScreen(NativeClickGuiScreen::class.java)
        context.waitTicks(4)

        val closed = ImageIO.read(context.takeScreenshot("flat-clickgui-main").toFile())
        check(painted(closed) > 4000) { "The interface drew almost nothing (${painted(closed)} px)" }

        check(context.fromClient { (it.gui.screen() as NativeClickGuiScreen).categories().isEmpty() }) {
            "A fresh interface should show the main card alone"
        }
        check(context.fromClient { (it.gui.screen() as NativeClickGuiScreen).mainRowsForTest()[1] > 0f }) {
            "The main card has no rows: " +
                context.fromClient { (it.gui.screen() as NativeClickGuiScreen).mainRowsForTest().toList() }
        }

        // Every row the painter and the hit test walk must fit the geometry the card was laid out with: a count one
        // short puts the last control (the language card) past the bottom rim, where it is neither drawn nor clickable.
        check(context.fromClient {
            val screen = it.gui.screen() as NativeClickGuiScreen
            val rows = screen.mainRowsForTest()
            rows[4] == screen.mainRowCountForTest() * rows[1]
        }) {
            "The interface card's geometry does not cover all its rows: " +
                context.fromClient {
                    val screen = it.gui.screen() as NativeClickGuiScreen
                    "rows=${screen.mainRowCountForTest()} layout=${screen.mainRowsForTest().toList()}"
                }
        }

        // Typing goes into the search field. This is the whole point of the field, so it is checked directly instead
        // of being inferred from a screenshot of the hint text.
        context.fromClient {
            val screen = it.gui.screen() as NativeClickGuiScreen
            screen.charTyped(CharacterEvent('c'.code))
            screen.charTyped(CharacterEvent('o'.code))
        }
        context.waitTicks(2)
        check(context.fromClient { (it.gui.screen() as NativeClickGuiScreen).searchTextForTest() } == "co") {
            "Typing did not reach the search field: query='" +
                context.fromClient { (it.gui.screen() as NativeClickGuiScreen).searchTextForTest() } + "'"
        }
        context.input.pressKey(InputConstants.KEY_BACKSPACE)
        context.input.pressKey(InputConstants.KEY_BACKSPACE)
        context.waitTicks(2)
        check(context.fromClient { (it.gui.screen() as NativeClickGuiScreen).searchTextForTest().isEmpty() }) {
            "Backspace did not clear the search field"
        }

        // Switching a category on from the main card gives it a card of its own, to the right of the main card.
        val tag = ModuleCategories.entries.first().tag
        context.fromClient { ModuleClickGui.setCategoryVisible(tag, true) }
        context.waitTicks(4)
        check(context.fromClient { (it.gui.screen() as NativeClickGuiScreen).categories() } == listOf(tag)) {
            "Switching $tag on did not add its card: " +
                context.fromClient { (it.gui.screen() as NativeClickGuiScreen).categories() }
        }

        val opened = ImageIO.read(context.takeScreenshot("flat-clickgui-one-card").toFile())
        check(changed(closed, opened) > 2000) {
            "Adding a card changed nothing on screen (${changed(closed, opened)} px)"
        }

        // A multi-select setting opens a list over the window. The hit test for it has always existed; this checks the
        // part a player actually sees - that the list is painted, and that closing it restores the frame.
        val withPopup = ImageIO.read(context.takeScreenshot("flat-clickgui-before-popup").toFile())
        context.fromClient { client ->
            val screen = client.gui.screen() as NativeClickGuiScreen
            screen.openChoicePopupForTest(
                ChoicePopup(
                    "Targets",
                    listOf("Players", "Mobs", "Animals").map { label ->
                        ChoiceEntry(label, isSelected = { label == "Players" }, toggle = {})
                    },
                ),
            )
        }
        context.waitTicks(4)
        val popupFrame = ImageIO.read(context.takeScreenshot("flat-clickgui-choice-popup").toFile())
        check(context.fromClient { (it.gui.screen() as NativeClickGuiScreen).choicePopupOpenForTest() }) {
            "The choice list closed by itself"
        }
        check(changed(withPopup, popupFrame) > 5000) {
            "The choice list drew nothing on screen (${changed(withPopup, popupFrame)} px)"
        }

        // Escape closes the list before it closes the window, which is what makes the list non-destructive.
        context.input.pressKey(InputConstants.KEY_ESCAPE)
        context.waitTicks(3)
        check(!context.fromClient { (it.gui.screen() as NativeClickGuiScreen).choicePopupOpenForTest() }) {
            "Escape did not close the choice list"
        }
        check(context.fromClient { it.gui.screen() is NativeClickGuiScreen }) {
            "Escape closed the window along with the list"
        }

        // The row is fitted to the window, not the window to the row: a bigger screen must keep drawing it.
        for ((windowWidth, windowHeight) in listOf(1920 to 1080, 2560 to 1440)) {
            context.input.resizeWindow(windowWidth, windowHeight)
            context.waitTicks(3)
            val frame = ImageIO.read(context.takeScreenshot("flat-clickgui-$windowWidth").toFile())
            check(painted(frame) > 2000) { "At ${windowWidth}x$windowHeight the interface drew almost nothing" }
        }
        context.input.pressKey(InputConstants.KEY_ESCAPE)
        context.waitTicks(3)
        check(!context.fromClient { (it.gui.screen() as NativeClickGuiScreen).choicePopupOpenForTest() }) {
            "Escape did not close the choice list"
        }

        context.input.resizeWindow(1280, 720)
        context.waitTicks(3)

        // A coarser GUI scale must not lose the cards either: the row shrinks to fit the window instead.
        context.fromClient { it.options.guiScale().set(2) }
        context.waitTicks(4)
        val scaled = ImageIO.read(context.takeScreenshot("flat-clickgui-scale-2").toFile())
        check(painted(scaled) > 2000) { "At GUI scale 2 the interface drew almost nothing" }
        check(context.fromClient { (it.gui.screen() as NativeClickGuiScreen).categories() } == listOf(tag)) {
            "A GUI scale change dropped a card: " +
                context.fromClient { (it.gui.screen() as NativeClickGuiScreen).categories() }
        }
    } finally {
        context.fromClient { client ->
            client.options.guiScale().set(1)
            visibility.forEach { (category, visible) -> ModuleClickGui.setCategoryVisible(category.tag, visible) }
        }
    }
})

/** Pixels with a noticeable colour: the cards and the type, against the frosted scene behind them. */
private fun painted(image: BufferedImage): Int {
    var count = 0
    for (y in 0 until image.height) {
        for (x in 0 until image.width) {
            val rgb = image.getRGB(x, y)
            val r = rgb shr 16 and 0xFF
            val g = rgb shr 8 and 0xFF
            val b = rgb and 0xFF
            if (r + g + b > 60) count++
        }
    }
    return count
}

private fun changed(first: BufferedImage, second: BufferedImage): Int {
    var count = 0
    for (y in 0 until minOf(first.height, second.height)) {
        for (x in 0 until minOf(first.width, second.width)) {
            if (first.getRGB(x, y) != second.getRGB(x, y)) count++
        }
    }
    return count
}
