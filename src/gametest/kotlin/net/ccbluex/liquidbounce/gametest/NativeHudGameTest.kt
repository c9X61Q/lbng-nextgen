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
import net.ccbluex.liquidbounce.config.types.RangedValue
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.features.hud.HudArraylist
import net.ccbluex.liquidbounce.features.hud.HudKeybinds
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.utils.input.InputBind
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * All three matte HUD components reach the game frame and scale with the Minecraft GUI.
 */
class NativeHudGameTest : SingleplayerGameTest({
    val y = origin.y
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("tp $playerName 0.5 $y 0.5 0 0")
    client { it.options.guiScale().set(2) }
    context.input.resizeWindow(1280, 720)
    ticks(20)
    val modules = client { listOf("InventoryMove", "FullBright", "Sprint").map { checkNotNull(ModuleManager[it]) } }
    val oldModules = client { modules.associateWith { it.enabled } }
    val oldHud = client { ModuleHud.enabled }
    val freeCam = client { checkNotNull(ModuleManager["FreeCam"]) }
    val oldFreeCamBind = client { freeCam.bind }

    // The vanilla HUD stays on: F1 hides everything, including the native HUD, so the test keeps it visible.
    try {
        // Enough running modules that the arraylist has rows, and a notification to put a card on screen.
        client {
            ModuleHud.enabled = false
            modules.forEach { it.enabled = true }
            freeCam.bindValue.set(InputBind(InputConstants.Type.KEYBOARD.getOrCreate(InputConstants.KEY_F),
                oldFreeCamBind.action, setOf(InputBind.Modifier.CONTROL)))
        }
        ticks(10)
        val before = ImageIO.read(context.takeScreenshot("native-hud-off").toFile())

        client {
            ModuleHud.enabled = true
            EventManager.callEvent(
                NotificationEvent("Profile changed", "Default profile", NotificationEvent.Severity.INFO),
            )
            EventManager.callEvent(NotificationEvent("", "FullBright", NotificationEvent.Severity.ENABLED))
        }
        // Keep the notification alive for this frame; the scaling screenshots below may outlive its duration.
        ticks(20)
        val after = ImageIO.read(context.takeScreenshot("native-hud-on").toFile())
        ImageIO.write(after, "png", File("../../reports/hud/amber-hud.png").apply { parentFile.mkdirs() })

        check(differentPixels(before, after) > 500) {
            "The native HUD did not reach the frame"
        }
        check(changedPixelsInUpperRight(before, after) > 200) {
            "The arraylist did not draw along the upper-right edge"
        }
        check(changedPixelsInLowerRight(before, after) > 100) {
            "The notification did not draw in the lower-right corner"
        }
        check(changedPixelsInLeftBand(before, after) > 200) { "Keybinds did not draw its panel and keycaps" }

        check(client { !HudKeybinds.collapsed }) { "The compact keybind pane disappeared" }
        check(client { HudKeybinds.lastHeight > 0f }) { "The keybind pane has no content-derived height" }

        // The shipped HUD is small on purpose: 0.7 of the theme's own zoom, not its full size.
        val defaultScale = client { (ModuleHud.settings.getValue("Scale") as RangedValue<*>).get() as Float }
        check(abs(defaultScale - 0.7f) < 0.001f) { "The HUD must ship at 0.7 scale, not $defaultScale" }

        val scaleTwo = client {
            HudArraylist.panelBottom * it.window.guiScale to HudKeybinds.lastHeight * it.window.guiScale
        }
        client { it.options.guiScale().set(1) }
        ticks(8)
        settle(context, "native-hud-scale-1")
        val scaleOne = client {
            HudArraylist.panelBottom * it.window.guiScale to HudKeybinds.lastHeight * it.window.guiScale
        }
        client { it.options.guiScale().set(3) }
        ticks(8)
        settle(context, "native-hud-scale-3")
        val scaleThree = client {
            HudArraylist.panelBottom * it.window.guiScale to HudKeybinds.lastHeight * it.window.guiScale
        }
        check(abs(scaleOne.first * 2f - scaleTwo.first) < 2f) {
            "The arraylist did not retain the theme's physical size at GUI scale 1: $scaleOne vs $scaleTwo"
        }
        check(abs(scaleThree.first - scaleTwo.first * 1.5f) < 2f) {
            "The arraylist did not scale at GUI scale 3: $scaleThree vs $scaleTwo"
        }
        check(abs(scaleOne.second * 2f - scaleTwo.second) < 2f) {
            "The keybinds layout did not adapt to GUI scale 1: $scaleOne vs $scaleTwo"
        }
        check(abs(scaleThree.second - scaleTwo.second * 1.5f) < 2f) {
            "The keybinds layout did not adapt to GUI scale 3: $scaleThree vs $scaleTwo"
        }

        client { it.options.guiScale().set(2) }
        ticks(170)
        val compact = ImageIO.read(context.takeScreenshot("native-hud-compact").toFile())
        check(client { !HudKeybinds.collapsed && HudKeybinds.lastHeight > 0f }) {
            "The keybind pane did not remain available"
        }
        check(compact.width > 0)
    } finally {
        client {
            ModuleHud.enabled = false
            oldModules.forEach { (module, enabled) -> module.enabled = enabled }
            freeCam.bindValue.set(oldFreeCamBind)
            ModuleHud.enabled = oldHud
        }
    }
})

/**
 * Screenshots until two frames in a row are identical, and returns the last one.
 *
 * A HUD that fades in is not done at a fixed tick count - the frame is still moving, and a pixel-band assertion run
 * against it passes or fails on timing. Stability is the condition the assertion actually wants.
 */
private fun settle(
    context: ClientGameTestContext,
    name: String,
    maxTicks: Int = 40,
): BufferedImage {
    var previous = ImageIO.read(context.takeScreenshot("$name-0").toFile())
    for (attempt in 1..maxTicks) {
        context.waitTicks(2)
        val frame = ImageIO.read(context.takeScreenshot("$name-$attempt").toFile())
        if (differentPixels(previous, frame) < 40) return frame
        previous = frame
    }
    return previous
}

private fun differentPixels(first: BufferedImage, second: BufferedImage): Int {
    var count = 0
    for (y in 0 until first.height) {
        for (x in 0 until first.width) {
            val a = first.getRGB(x, y)
            val b = second.getRGB(x, y)
            if (abs((a and 0xFF) - (b and 0xFF)) > 20 ||
                abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > 20 ||
                abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) > 20
            ) {
                count++
            }
        }
    }
    return count
}

/** Changed pixels in the left third of the frame, where the keybind pane lives. */
private fun changedPixelsInLeftBand(first: BufferedImage, second: BufferedImage): Int {
    var count = 0
    val end = first.width / 3
    for (y in 0 until first.height) {
        for (x in 0 until end) {
            val a = first.getRGB(x, y)
            val b = second.getRGB(x, y)
            if (abs((a and 0xFF) - (b and 0xFF)) > 20 ||
                abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) > 20 ||
                abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) > 20
            ) {
                count++
            }
        }
    }
    return count
}

private fun changedPixelsInUpperRight(first: BufferedImage, second: BufferedImage): Int {
    var count = 0
    for (y in 0 until first.height / 3) {
        for (x in first.width * 4 / 5 until first.width) {
            if (different(first.getRGB(x, y), second.getRGB(x, y))) count++
        }
    }
    return count
}

private fun changedPixelsInLowerRight(first: BufferedImage, second: BufferedImage): Int {
    var count = 0
    for (y in first.height / 2 until first.height) {
        for (x in first.width * 3 / 4 until first.width) {
            if (different(first.getRGB(x, y), second.getRGB(x, y))) count++
        }
    }
    return count
}

private fun different(first: Int, second: Int): Boolean =
    abs((first and 0xFF) - (second and 0xFF)) > 20 ||
        abs((first shr 8 and 0xFF) - (second shr 8 and 0xFF)) > 20 ||
        abs((first shr 16 and 0xFF) - (second shr 16 and 0xFF)) > 20
