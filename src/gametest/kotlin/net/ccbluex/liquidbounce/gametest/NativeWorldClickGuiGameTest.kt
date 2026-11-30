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
import net.ccbluex.liquidbounce.additions.`liquidbounce$isMouseGrabbed`
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenDrag`
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenPress`
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenRelease`
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleTracers
import net.ccbluex.liquidbounce.integration.screen.nativeui.CardLayout
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeWorldClickGuiGameTestHook
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeWorldClickGuiSession
import net.ccbluex.liquidbounce.integration.screen.nativeui.SEARCH_CARD
import net.ccbluex.liquidbounce.utils.input.InputBind
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.abs
/**
 * The world ClickGUI hangs a ring of cards in the scene and then lets go of the player.
 *
 * What this pins down, in order: the cards reach the world frame, the player can still walk and look while they are
 * open, the cards stay where they were placed when the player walks away (that is the whole point of world mode),
 * the crosshair reaches them as a pointer, a click toggles a module and a header long-press drags a card along its arc.
 */
class NativeWorldClickGuiGameTest : SingleplayerGameTest({
    val y = origin.y
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    // A flat floor and a wall behind it, so the cards are readable in the screenshots and against a known backdrop.
    // The cards hang about z = 3.7 (the placement distance in front of a player at z = 0.5); the wall starts at z = 10
    // so there is open floor between them where the player can stand and look at a card's back.
    run("fill -12 ${y - 1} -10 12 ${y - 1} 16 stone")
    run("fill -12 ${y} 10 12 ${y + 10} 16 stone")
    run("tp $playerName 0.5 $y 0.5 0 0")
    client { it.options.guiScale().set(2) }
    ticks(20)

    val hud = client { it.gui.hud }
    val hidHud = !hud.isHidden
    if (hidHud) hud.toggle()
    val oldTracersBind = client { ModuleTracers.bind }
    try {
        val plain = ImageIO.read(context.takeScreenshot("native-world-clickgui-off").toFile())

        client {
            ModuleClickGui.nativeWorldSpace = true
            it.gui.setScreen(NativeClickGuiScreen())
        }
        ticks(15)

        val world = ImageIO.read(context.takeScreenshot("native-world-clickgui-world").toFile())
        check(differentPixels(plain, world) > 1_000) { "The world-space ClickGUI did not reach the world frame" }

        fun session(): NativeWorldClickGuiSession =
            NativeWorldClickGuiGameTestHook.sessionOf(client { it.gui.screen() as NativeClickGuiScreen })
                ?: throw AssertionError("The world session is missing")

        // World mode starts as just the interface card, even though the flat layout has visible categories.
        check(client { session().cards.keys.toList() } == listOf(SEARCH_CARD)) {
            "World mode must start with main only, got ${client { session().cards.keys }}"
        }

        // Open Combat through the actual main-card click path. The point is the centre of its drawn switch row.
        client { session().aimOverride = SEARCH_CARD to (30f to 162f) }
        ticks(2)
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        ticks(4)
        check(client { session().cards.keys.toList() } == listOf(SEARCH_CARD, "Combat")) {
            "Clicking Combat on main did not create its adjacent card: ${client { session().cards.keys }}"
        }

        // Further categories join in opening order: odd to the left, even to the right.
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            screen.setCategoryVisible("Exploit", true)
            screen.setCategoryVisible("Movement", true)
            screen.setCategoryVisible("Render", true)
        }
        ticks(5)
        val slots = client { session().cards.mapValues { it.value.layoutSlot } }
        check(slots == mapOf(SEARCH_CARD to 0, "Combat" to -1, "Exploit" to 1,
            "Movement" to -2, "Render" to 2)) {
            "Categories were not laid out odd-left/even-right: $slots"
        }

        val anchors = client { session().cards.values.map { it.anchor } }
        val spread = (anchors.maxOf { it.x } - anchors.minOf { it.x }).coerceAtLeast(
            anchors.maxOf { it.z } - anchors.minOf { it.z })
        check(spread > 1.0) { "The cards were placed on top of each other (spread $spread)" }

        val distances = client {
            val main = session().cards.getValue(SEARCH_CARD)
            session().cards.values.map { it.anchor.distanceTo(main.anchor) }
        }
        val expectedGap = client {
            val main = session().cards.getValue(SEARCH_CARD)
            (CardLayout.CARD_WIDTH + 14f) * main.worldHeight / CardLayout.CARD_HEIGHT
        }
        check(abs(distances[1] - expectedGap) < 0.01 && abs(distances[2] - expectedGap) < 0.01) {
            "The first two cards are not one grid cell beside main: $distances, expected $expectedGap"
        }

        val heights = client { session().cards.values.map { it.worldHeight } }
        check(heights.all { it > 0.1f }) { "A card was placed with no height: $heights" }

        // The player must keep the camera: world mode grabs the mouse so the crosshair can be aimed.
        check(client { it.mouseHandler.`liquidbounce$isMouseGrabbed`() }) {
            "World mode must keep the mouse grabbed so the crosshair can aim"
        }

        // Walking has to work. The screen is open, so the keyboard handler only feeds movement to the game because
        // the world screen opts in — this is the regression the VR mode used to have.
        val before = client { it.player!!.position() }
        input.holdKey(InputConstants.KEY_W)
        ticks(20)
        input.releaseKey(InputConstants.KEY_W)
        ticks(2)
        val after = client { it.player!!.position() }
        check(after.distanceTo(before) > 0.5) {
            "The player could not walk while the world ClickGUI was open (${before.distanceTo(after)})"
        }

        // The cards are anchored in the world: walking away must leave them behind instead of following the camera.
        val anchorsBefore = client { session().cards.values.map { it.anchor } }
        input.holdKey(InputConstants.KEY_S)
        ticks(20)
        input.releaseKey(InputConstants.KEY_S)
        ticks(4)
        val anchorsAfter = client { session().cards.values.map { it.anchor } }
        check(anchorsBefore == anchorsAfter) { "Walking moved the cards; they must stay at their anchors" }

        // World mode is a live overlay, not a modal screen: a module's own key must still toggle and run it.
        client {
            ModuleTracers.enabled = false
            ModuleTracers.bindValue.set(InputBind(
                InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_R),
                InputBind.BindAction.TOGGLE,
                emptySet(),
            ))
        }
        input.pressKey(InputConstants.KEY_R)
        ticks(2)
        check(client { ModuleTracers.enabled && ModuleTracers.running }) {
            "A module bind did not run while the world ClickGUI was open"
        }
        input.pressKey(InputConstants.KEY_R)
        ticks(2)
        check(client { !ModuleTracers.enabled }) { "The same module bind did not toggle the module back off" }

        val afterWalk = ImageIO.read(context.takeScreenshot("native-world-clickgui-after-walk").toFile())
        check(differentPixels(world, afterWalk) > 1_000) {
            "The frame did not change after walking, so the cards cannot be fixed in the world"
        }

        // Turn back toward the cards, then aim at the first card's header and drag it.
        client { it.player!!.yRot = 0f; it.player!!.xRot = 0f }
        ticks(4)

        val firstCard = client { session().cards.keys.first { it != SEARCH_CARD } }
        val headerPoint = 100f to CardLayout.HEADER_HEIGHT / 2f
        client { session().aimOverride = firstCard to headerPoint }
        ticks(2)
        check(client { session().hovering }) { "The aim override did not make the session hover a card" }

        // A long press on the header swings the card; the click path is the one the mouse would take.
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
        }
        ticks(12)  // longer than the long-press threshold
        client { session().aimOverride = firstCard to (headerPoint.first + 42f to headerPoint.second) }
        ticks(2)
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenDrag`(42.0, 0.0)
        }
        ticks(2)
        val dragged = client { (it.gui.screen() as NativeClickGuiScreen).lastDraggedPanelDeltaX }
        check(dragged != null && dragged > 10f) {
            "Long-pressing a card header did not drag the card ($dragged)"
        }
        client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
        ticks(2)

        // The interface card drags from its own header like any other. It is the card a player most needs to move, and
        // its height is the one that differs from the fixed design height, so it is the card that goes wrong when the
        // painted size and the hit test disagree.
        client { (it.gui.screen() as NativeClickGuiScreen).resetForTest() }
        client { session().aimOverride = SEARCH_CARD to (30f to CardLayout.HEADER_HEIGHT / 2f) }
        ticks(2)
        check(client { session().hoveredCard?.category } == SEARCH_CARD) {
            "Aiming at the interface card's header did not hover it (${client { session().hoveredCard?.category }})"
        }
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
        }
        ticks(12)
        check(client { session().isDragging }) {
            "Pressing the interface card's header did not start a drag"
        }
        // The card follows the crosshair, so the view has to move for the drag to be observable: the session
        // integrates the header hold from the camera ray every frame.
        val mainHeightBefore = client { session().cards.getValue(SEARCH_CARD).centre() }
        client { it.player!!.xRot = 18f }
        ticks(6)
        val mainHeightAfter = client { session().cards.getValue(SEARCH_CARD).centre() }
        check(mainHeightAfter.distanceTo(mainHeightBefore) > 0.05) {
            "Dragging the interface card's header did not move it " +
                "($mainHeightBefore -> $mainHeightAfter); " +
                "dragCard=${client { (it.gui.screen() as NativeClickGuiScreen).dragTagForTest() }} " +
                "sessionDragging=${client { session().isDragging }}"
        }
        client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
        ticks(2)
        check(!client { session().isDragging }) { "Releasing the interface card did not end its drag" }
        client { it.player!!.xRot = 0f }
        ticks(2)

        // A click on a module row toggles it. The interface card holds the search field, so target a category card.
        client { (it.gui.screen() as NativeClickGuiScreen).resetForTest() }
        val firstCategory = client { session().cards.keys.first { it != SEARCH_CARD } }
        client { session().aimOverride = firstCategory to (30f to CardLayout.HEADER_HEIGHT + 8f) }
        ticks(2)
        val beforeToggle = client {
            (it.gui.screen() as NativeClickGuiScreen).firstVisibleModule(firstCategory)?.enabled
        }
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
        }
        ticks(4)
        client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
        ticks(2)
        val afterToggle = client {
            (it.gui.screen() as NativeClickGuiScreen).firstVisibleModule(firstCategory)?.enabled
        }
        check(beforeToggle != null && afterToggle != null && beforeToggle != afterToggle) {
            "A left click on a module row did not toggle it ($beforeToggle -> $afterToggle)"
        }
        val runningMatches = client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            screen.firstVisibleModule(firstCategory)?.running == afterToggle
        }
        check(runningMatches) { "The module state changed in the UI but its event listener did not follow" }

        // The right button opens the settings of the module under the crosshair instead of toggling it.
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_RIGHT)
        }
        ticks(2)
        client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
        ticks(2)
        check(client { (it.gui.screen() as NativeClickGuiScreen).expandedModuleName != null }) {
            "A right click on a module row did not open its settings"
        }

        // In world mode the settings open on their own card beside main, not folded into the category card.
        val settingsTag = client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            screen.expandedModuleName?.let { "settings:$it" }
        }
        check(settingsTag != null && client { session().cards.containsKey(settingsTag) }) {
            "The right click did not create a settings card ($settingsTag): ${client { session().cards.keys }}"
        }
        val settingsSlot = client { session().cards[settingsTag!!]?.layoutSlot }
        check(settingsSlot != null && settingsSlot != 0) {
            "The settings card was not placed beside main (slot $settingsSlot)"
        }

        // A left click on the settings card's header starts (and, on release, cancels) a drag without touching any
        // value row - a row click could arm a slider, a choice popup or a bind, all of which would swallow the next
        // click, which is exactly what this test must not depend on.
        client { session().aimOverride = settingsTag!! to (30f to CardLayout.HEADER_HEIGHT / 2f) }
        ticks(2)
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
        }
        ticks(2)
        client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
        ticks(2)

        // Right-clicking the same module again closes its settings card.
        client { session().aimOverride = firstCategory to (30f to CardLayout.HEADER_HEIGHT + 8f) }
        ticks(2)
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_RIGHT)
        }
        ticks(2)
        client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
        ticks(2)
        check(client { !session().cards.containsKey(settingsTag) }) {
            "Right-clicking the same module again did not close its settings card"
        }

        // A stale selection must never turn a module row into a setting row: select a module that owns no card
        // anymore, then right-click a different module's row - the card that opens has to be that module's.
        // The point is inside the SECOND module row: rows start at the viewport top (60), each 36 tall.
        client { (it.gui.screen() as NativeClickGuiScreen).resetForTest() }
        val secondModule = client { (it.gui.screen() as NativeClickGuiScreen).secondVisibleModule(firstCategory) }
        client { session().aimOverride = firstCategory to (30f to (CardLayout.HEADER_HEIGHT + 44f)) }
        ticks(2)
        val secondTag = client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            secondModule?.name?.let { "settings:$it" }
        }
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_RIGHT)
        }
        ticks(2)
        client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
        ticks(2)
        check(secondTag != null && client { session().cards.containsKey(secondTag) }) {
            "The second right click did not open the module's own settings card ($secondTag): " +
                client { session().cards.keys }
        }
        check(client { !session().cards.containsKey(settingsTag) }) {
            "The first module's settings card came back from a stale selection"
        }
        client { (it.gui.screen() as NativeClickGuiScreen).resetForTest() }

        // A card also moves vertically and toward or away from the player: the header drag lifts it, the wheel while
        // holding a header changes its distance. Both go through the same session call the live path uses.
        val heightBefore = client { session().cards[firstCategory]!!.yOffset }
        client { session().dragBy(firstCategory, 0f, 60f) }
        val heightAfter = client { session().cards[firstCategory]!!.yOffset }
        check(heightAfter < heightBefore) { "A downward drag did not lower the card ($heightBefore -> $heightAfter)" }

        val radiusBefore = client { session().cards[firstCategory]!!.orbitRadius }
        client { session().push(firstCategory, 1.0f) }
        val radiusAfter = client { session().cards[firstCategory]!!.orbitRadius }
        check(radiusAfter > radiusBefore) { "Pushing a card did not move it away ($radiusBefore -> $radiusAfter)" }

        // Escape must not close VR mode: the player needs it to give the keyboard back after typing.
        input.pressKey(InputConstants.KEY_ESCAPE)
        ticks(2)
        check(client { it.gui.screen() is NativeClickGuiScreen }) {
            "Escape closed the VR ClickGUI; it must only end a typing session"
        }

        client { ModuleClickGui.nativeWorldSpace = false }
        ticks(4)
        ImageIO.read(context.takeScreenshot("native-world-clickgui-flat").toFile())
        check(client { it.gui.screen() is NativeClickGuiScreen }) {
            "Switching back to flat mode must keep the ClickGUI open"
        }
        input.pressKey(InputConstants.KEY_ESCAPE)
        ticks(4)

        // Step behind the cards and look back at them: a pane of glass has to be visible from its back, not vanish.
        client {
            ModuleClickGui.nativeWorldSpace = true
            it.gui.setScreen(NativeClickGuiScreen())
        }
        run("tp $playerName 0.5 $y 9.5 180 0")
        ticks(8)
        val fromBehind = ImageIO.read(context.takeScreenshot("native-world-clickgui-behind").toFile())
        client {
            ModuleClickGui.nativeWorldSpace = false
            it.gui.setScreen(null)
        }
        ticks(8)
        val behindOff = ImageIO.read(context.takeScreenshot("native-world-clickgui-behind-off").toFile())
        check(differentPixels(fromBehind, behindOff) > 1_000) {
            "Cards seen from behind draw nothing; the back of a glass card must stay visible"
        }
    } finally {
        client {
            ModuleClickGui.nativeWorldSpace = false
            ModuleTracers.enabled = false
            ModuleTracers.bindValue.set(oldTracersBind)
        }
        if (hidHud) client { it.gui.hud.toggle() }
    }
})

private fun <A, B, C> tripleOf(a: A, b: B, c: C): Triple<A, B, C> = Triple(a, b, c)

private fun differentPixels(first: BufferedImage, second: BufferedImage): Int {
    require(first.width == second.width && first.height == second.height)
    var count = 0
    for (y in 0 until first.height) {
        for (x in 0 until first.width) {
            val a = first.getRGB(x, y)
            val b = second.getRGB(x, y)
            if (abs((a and 0xFF) - (b and 0xFF)) > 24 ||
                abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > 24 ||
                abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) > 24
            ) {
                count++
            }
        }
    }
    return count
}
