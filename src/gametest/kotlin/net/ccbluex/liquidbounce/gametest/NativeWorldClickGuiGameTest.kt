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

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.additions.`liquidbounce$isMouseGrabbed`
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenPress`
import net.ccbluex.liquidbounce.additions.`liquidbounce$simulateScreenRelease`
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleTracers
import net.ccbluex.liquidbounce.integration.screen.nativeui.CLIENT_SETTINGS_PANEL
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeWorldClickGuiGameTestHook
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeWorldClickGuiSession
import net.ccbluex.liquidbounce.integration.screen.nativeui.OriginalClickGuiMetrics
import net.ccbluex.liquidbounce.integration.screen.nativeui.SEARCH_CARD
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.settingsTagOf
import net.ccbluex.liquidbounce.utils.input.InputBind
import net.minecraft.client.input.CharacterEvent
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

class NativeWorldClickGuiGameTest : SingleplayerGameTest({
    val y = origin.y
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("fill -12 ${y - 1} -10 12 ${y - 1} 16 stone")
    run("fill -12 ${y} 10 12 ${y + 10} 16 stone")
    run("tp $playerName 0.5 $y 0.5 0 0")
    client { it.options.guiScale().set(2) }
    ticks(20)

    val hud = client { it.gui.hud }
    val hidHud = !hud.isHidden
    if (hidHud) hud.toggle()
    val oldTracersBind = client { ModuleTracers.bind }
    val oldPanelStates = client {
        (ModuleCategories.entries.map { it.tag } + CLIENT_SETTINGS_PANEL)
            .associateWith { ModuleClickGui.isCategoryVisible(it) }
    }
    try {
        val plain = ImageIO.read(context.takeScreenshot("native-world-clickgui-off").toFile())
        client {
            ModuleClickGui.nativeWorldSpace = false
            it.gui.setScreen(SimpleClickGuiScreen())
        }
        ticks(5)
        val flat = ImageIO.read(context.takeScreenshot("native-flat-clickgui-world").toFile())
        ImageIO.write(flat, "png", File("../../reports/clickgui/original-flat-world.png").apply { parentFile.mkdirs() })
        val flatBrightness = backdropBrightnessRatio(plain, flat)
        check(flatBrightness in 0.55..0.65) {
            "The flat ClickGUI backdrop is not black at 40% opacity: brightness ratio $flatBrightness"
        }
        val flatDetail = backdropDetailRatio(plain, flat)
        check(flatDetail < 0.75) { "The flat ClickGUI backdrop is not blurred: detail ratio $flatDetail" }
        client { it.gui.setScreen(null) }
        ticks(3)

        client {
            oldPanelStates.keys.forEach { ModuleClickGui.setCategoryVisible(it, false) }
            ModuleClickGui.nativeWorldSpace = true
            it.gui.setScreen(NativeClickGuiScreen())
        }
        ticks(18)

        fun session(): NativeWorldClickGuiSession =
            NativeWorldClickGuiGameTestHook.sessionOf(client { it.gui.screen() as NativeClickGuiScreen })

        val world = ImageIO.read(context.takeScreenshot("native-world-clickgui-world").toFile())
        ImageIO.write(world, "png", File("../../reports/clickgui/spatial-main.png").apply { parentFile.mkdirs() })
        val worldBrightness = backdropBrightnessRatio(plain, world)
        check(worldBrightness in 0.90..1.10) {
            "Worldspace must not inherit the flat backdrop dimming: brightness ratio $worldBrightness"
        }
        check(differentWorldPixels(plain, world) > 1_000) { "The world-space ClickGUI did not reach the world frame" }
        val glassDetail = mainGlassDetailRatio(plain, world)
        check(glassDetail < 0.65) { "The world texture is still sharp inside the frosted glass: $glassDetail" }
        check(client { session().cards.keys.toList() } == listOf(SEARCH_CARD)) {
            "World mode must start with Main only: ${client { session().cards.keys }}"
        }
        check(client { session().cards.getValue(SEARCH_CARD).designWidth } == OriginalClickGuiMetrics.PANEL_WIDTH) {
            "Main does not use the original panel width"
        }
        check(client { session().hoveredCard?.category == SEARCH_CARD }) {
            "Pointing at the visible glass did not focus Main"
        }
        run("setblock 0 ${y + 1} 2 minecraft:stone")
        ticks(4)
        check(client { session().hoveredCard == null }) { "A block hiding the card did not clear its focus" }
        run("setblock 0 ${y + 1} 2 minecraft:air")
        ticks(4)
        check(client { session().hoveredCard?.category == SEARCH_CARD }) {
            "The card did not regain focus when the block was removed"
        }
        client {
            ModuleClickGui.setCategoryVisible("Combat", true)
            session().setCategoryVisible("Combat", true)
        }
        ticks(4)
        check(client { session().cards.containsKey("Combat") }) {
            "Main's category switch did not place the selected card"
        }

        client { session().aimOverride = "Combat" to (100f to 20f) }
        ticks(2)
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_RIGHT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        ticks(5)
        check(client {
            (it.gui.screen() as NativeClickGuiScreen).panelStatesForTest()
                .firstOrNull { state -> state.first == "Combat" }?.second == true
        }) { "Right-clicking the original panel header did not expand Combat" }

        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            check(!screen.capturesKeyboard) { "World search started focused before the field was clicked" }
            screen.charTyped(CharacterEvent('x'.code))
            check(!screen.capturesKeyboard) { "An unfocused keystroke activated world search" }
            check(screen.searchTextForTest().isEmpty()) { "An unfocused keystroke changed the search text" }
        }
        client { session().aimOverride = SEARCH_CARD to (20f to 60f) }
        ticks(2)
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        ticks(2)
        check(client { (it.gui.screen() as NativeClickGuiScreen).capturesKeyboard }) {
            "Clicking the world search field did not focus it"
        }
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            screen.charTyped(CharacterEvent('a'.code))
        }
        ticks(3)
        val searched = client { (it.gui.screen() as NativeClickGuiScreen).visibleModulesForTest() }
        check(searched.size > 8) { "World search did not filter the module registry: ${searched.size}" }
        val scrolled = client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            val before = screen.mainScrollForTest()
            screen.worldScroll(SEARCH_CARD, -1.0) to (screen.mainScrollForTest() > before)
        }
        check(scrolled.first && scrolled.second) { "The world search results cannot scroll" }
        input.pressKey(InputConstants.KEY_ESCAPE)
        ticks(2)
        check(client { !(it.gui.screen() as NativeClickGuiScreen).capturesKeyboard }) {
            "Escape did not leave world search"
        }
        repeat(2) { input.pressKey(InputConstants.KEY_ESCAPE) }
        ticks(2)

        client { session().aimOverride = "Combat" to (100f to 57f) }
        ticks(2)
        val beforeToggle = client {
            (it.gui.screen() as NativeClickGuiScreen).firstVisibleModule("Combat")?.enabled
        }
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
        }
        ticks(3)
        client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
        ticks(2)
        val afterToggle = client {
            (it.gui.screen() as NativeClickGuiScreen).firstVisibleModule("Combat")?.enabled
        }
        check(beforeToggle != null && afterToggle != null && beforeToggle != afterToggle) {
            "A left click on the painted module row did not toggle it ($beforeToggle -> $afterToggle)"
        }

        client { session().aimOverride = "Combat" to (222f to 57f) }
        ticks(2)
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        ticks(4)
        val settingsTag = client {
            (it.gui.screen() as NativeClickGuiScreen).firstVisibleModule("Combat")?.let(::settingsTagOf)
        }
        check(settingsTag != null && client { session().cards.containsKey(settingsTag) }) {
            "Clicking the detail control did not create the module's settings panel"
        }
        run("fill -11 ${y + 2} 9 11 ${y + 3} 9 minecraft:cyan_terracotta")
        run("fill -11 ${y + 4} 9 11 ${y + 4} 9 minecraft:orange_terracotta")
        ticks(6)
        val workspace = ImageIO.read(context.takeScreenshot("spatial-clickgui-workspace").toFile())
        ImageIO.write(workspace, "png", File("../../reports/clickgui/spatial-workspace.png"))
        run("fill -11 ${y + 2} 9 11 ${y + 4} 9 minecraft:air")

        // Main's first category switch occupies this same local y. The click must stay on Combat's module row.
        client { session().aimOverride = "Combat" to (100f to 159f) }
        ticks(2)
        val settingsBeforeOverlapClick = client { session().cards.keys.toSet() }
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_RIGHT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        ticks(3)
        check(client { session().cards.keys.any { it.startsWith("settings:") && it !in settingsBeforeOverlapClick } }) {
            "Main's hit regions swallowed a module right-click at an overlapping local position"
        }
        val enabledBeforeOverlapClick = client {
            ModuleManager.filter { it.category.tag == "Combat" }.associate { it.name to it.enabled }
        }
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
            it.mouseHandler.`liquidbounce$simulateScreenRelease`()
        }
        ticks(3)
        check(client {
            session().cards.containsKey("Combat") &&
                ModuleManager.filter { it.category.tag == "Combat" }
                    .associate { it.name to it.enabled } != enabledBeforeOverlapClick
        }) { "A module click activated Main's category switch instead of the module" }

        client { session().aimOverride = SEARCH_CARD to (100f to 20f) }
        ticks(2)
        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            it.mouseHandler.`liquidbounce$simulateScreenPress`(screen.width / 2.0, screen.height / 2.0,
                InputConstants.MOUSE_BUTTON_LEFT)
        }
        ticks(12)
        check(client { session().isDragging }) { "Pressing the search panel header did not start a world drag" }
        val mainBefore = client { session().cards.getValue(SEARCH_CARD).centre() }
        client { it.player!!.xRot = 18f }
        ticks(6)
        val mainAfter = client { session().cards.getValue(SEARCH_CARD).centre() }
        check(mainAfter.distanceTo(mainBefore) > 0.05) { "The search panel did not follow the world drag" }
        client { it.mouseHandler.`liquidbounce$simulateScreenRelease`() }
        client { it.player!!.xRot = 0f }
        ticks(2)
        check(!client { session().isDragging }) { "Releasing the search panel did not end its drag" }

        val heightBefore = client { session().cards.getValue("Combat").yOffset }
        client { session().dragBy("Combat", 0f, 60f) }
        val heightAfter = client { session().cards.getValue("Combat").yOffset }
        check(heightAfter < heightBefore) { "A downward drag did not lower the category panel" }
        val radiusBefore = client { session().cards.getValue("Combat").orbitRadius }
        client { session().push("Combat", 1.0f) }
        val radiusAfter = client { session().cards.getValue("Combat").orbitRadius }
        check(radiusAfter > radiusBefore) { "Pushing a panel did not move it away" }

        client {
            val screen = it.gui.screen() as NativeClickGuiScreen
            screen.setCategoryVisible("Movement", true)
            screen.setCategoryVisible("Render", true)
        }
        ticks(4)
        val placedCards = client {
            session().cards.filterKeys { it != "Combat" }.mapValues { (_, card) -> card.centre() }
        }
        repeat(4) {
            client {
                val screen = it.gui.screen() as NativeClickGuiScreen
                screen.setCategoryVisible("Combat", false)
                screen.setCategoryVisible("Combat", true)
            }
            ticks(2)
        }
        check(client {
            placedCards.all { (tag, position) -> session().cards[tag]?.centre() == position }
        }) { "Repeated Main switches moved an already placed world card" }

        check(client { it.mouseHandler.`liquidbounce$isMouseGrabbed`() }) {
            "World mode must keep the mouse grabbed for crosshair interaction"
        }
        val before = client { it.player!!.position() }
        input.holdKey(InputConstants.KEY_W)
        ticks(20)
        input.releaseKey(InputConstants.KEY_W)
        ticks(2)
        val after = client { it.player!!.position() }
        check(after.distanceTo(before) > 0.5) { "The player could not walk while the world ClickGUI was open" }
        val anchorsBefore = client { session().cards.values.map { it.anchor } }
        input.holdKey(InputConstants.KEY_S)
        ticks(20)
        input.releaseKey(InputConstants.KEY_S)
        ticks(4)
        val anchorsAfter = client { session().cards.values.map { it.anchor } }
        check(anchorsBefore == anchorsAfter) { "Walking moved the world-anchored panels" }

        client {
            ModuleTracers.enabled = false
            ModuleTracers.bindValue.set(InputBind(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_R),
                InputBind.BindAction.TOGGLE, emptySet()))
        }
        input.pressKey(InputConstants.KEY_R)
        ticks(2)
        check(client { ModuleTracers.enabled && ModuleTracers.running }) {
            "A module bind did not run while the world ClickGUI was open"
        }
        input.pressKey(InputConstants.KEY_R)
        ticks(2)
        check(client { !ModuleTracers.enabled }) { "The same module bind did not toggle the module back off" }

        input.pressKey(InputConstants.KEY_ESCAPE)
        ticks(2)
        check(client { it.gui.screen() is NativeClickGuiScreen }) {
            "Escape must release text input, not close world mode"
        }

        client { it.gui.setScreen(null) }
        run("tp $playerName 0.5 $y 9.5 180 0")
        client { it.gui.setScreen(NativeClickGuiScreen()) }
        ticks(12)
        val fromBehind = ImageIO.read(context.takeScreenshot("native-world-clickgui-behind").toFile())
        client { it.gui.setScreen(null) }
        ticks(8)
        val behindOff = ImageIO.read(context.takeScreenshot("native-world-clickgui-behind-off").toFile())
        check(differentWorldPixels(fromBehind, behindOff) > 1_000) {
            "The back of a world panel must remain visible"
        }
    } finally {
        client {
            ModuleClickGui.nativeWorldSpace = false
            ModuleTracers.enabled = false
            ModuleTracers.bindValue.set(oldTracersBind)
            oldPanelStates.forEach { (tag, expanded) -> ModuleClickGui.setCategoryVisible(tag, expanded) }
            it.gui.setScreen(null)
        }
        if (hidHud) client { it.gui.hud.toggle() }
    }
})

private fun differentWorldPixels(first: BufferedImage, second: BufferedImage): Int {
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

private fun backdropBrightnessRatio(before: BufferedImage, after: BufferedImage): Double {
    require(before.width == after.width && before.height == after.height)
    var beforeSum = 0.0
    var afterSum = 0.0
    forEachBackdropPixel(before) { x, y ->
        beforeSum += luminance(before.getRGB(x, y))
        afterSum += luminance(after.getRGB(x, y))
    }
    return afterSum / beforeSum
}

private fun backdropDetailRatio(before: BufferedImage, after: BufferedImage): Double {
    require(before.width == after.width && before.height == after.height)
    var beforeDetail = 0.0
    var afterDetail = 0.0
    for (y in 8 until before.height * 2 / 3) {
        for (x in before.width * 3 / 4 until before.width - 9) {
            beforeDetail += abs(luminance(before.getRGB(x, y)) - luminance(before.getRGB(x + 1, y)))
            afterDetail += abs(luminance(after.getRGB(x, y)) - luminance(after.getRGB(x + 1, y)))
        }
    }
    return afterDetail / beforeDetail
}

private inline fun forEachBackdropPixel(image: BufferedImage, action: (Int, Int) -> Unit) {
    for (y in 8 until image.height * 2 / 3) {
        for (x in image.width * 3 / 4 until image.width - 8) {
            action(x, y)
        }
    }
}

private fun luminance(rgb: Int): Double =
    (rgb shr 16 and 0xFF) * 0.299 + (rgb shr 8 and 0xFF) * 0.587 + (rgb and 0xFF) * 0.114

private fun mainGlassDetailRatio(before: BufferedImage, after: BufferedImage): Double {
    var beforeDetail = 0.0
    var afterDetail = 0.0
    // The patch between the search field and Main's category heading.
    for (y in before.height * 24 / 100 until before.height * 27 / 100) {
        for (x in before.width * 46 / 100 until before.width * 54 / 100) {
            beforeDetail += abs(luminance(before.getRGB(x, y)) - luminance(before.getRGB(x + 1, y)))
            afterDetail += abs(luminance(after.getRGB(x, y)) - luminance(after.getRGB(x + 1, y)))
        }
    }
    return afterDetail / beforeDetail
}
