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
import net.ccbluex.liquidbounce.event.EventManager
import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.features.hud.HudKeybinds
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * The native HUD draws itself over the game, in the same glass material as the interface.
 *
 * The web HUD is a browser surface; this one has to reach the frame on its own, so the check is the one that matters
 * for a native overlay: turn it on, and the pixels of the top-right corner change while the world stays playable.
 */
class NativeHudGameTest : SingleplayerGameTest({
    val y = origin.y
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("tp $playerName 0.5 $y 0.5 0 0")
    client { it.options.guiScale().set(2) }
    ticks(20)

    // The vanilla HUD stays on: F1 hides everything, including the native HUD, so the test keeps it visible.
    try {
        // Enough running modules that the arraylist has rows, and a notification to put a card on screen.
        client {
            ModuleManager.filter { !it.hidden && it.notActivatable.not() }
                .take(6)
                .forEach { it.enabled = true }
        }
        ticks(10)
        val before = ImageIO.read(context.takeScreenshot("native-hud-off").toFile())

        client {
            ModuleHud.enabled = true
            EventManager.callEvent(
                NotificationEvent("NativeHud", "Liquid glass over the world", NotificationEvent.Severity.INFO),
            )
        }
        // The HUD fades in, so a fixed wait races the animation: at 12 ticks the arraylist is sometimes still at half
        // its alpha and the pixel count below falls short. Waiting for two identical frames removes the race.
        val after = settle(context, "native-hud-on")

        check(differentPixels(before, after) > 500) {
            "The native HUD did not reach the frame"
        }
        // The arraylist is right-aligned, so its pixels have to appear near the right edge.
        check(changedPixelsInRightBand(before, after) > 200) {
            "The arraylist did not draw along the right edge"
        }

        // The keybind pane is a welcome, not furniture: after its hold it collapses to the wordmark alone.
        check(client { !HudKeybinds.collapsed }) { "The keybind pane collapsed before its hold had elapsed" }
        ticks(170)
        val collapsed = ImageIO.read(context.takeScreenshot("native-hud-collapsed").toFile())
        check(client { HudKeybinds.collapsed }) { "The keybind pane did not collapse after its hold" }
        check(differentPixels(after, collapsed) > 200) {
            "The frame did not change when the keybind pane collapsed"
        }
    } finally {
        client { ModuleHud.enabled = false }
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

/** Changed pixels in the right fifth of the frame, where the arraylist lives. */
private fun changedPixelsInRightBand(first: BufferedImage, second: BufferedImage): Int {
    var count = 0
    val start = first.width * 4 / 5
    for (y in 0 until first.height / 2) {
        for (x in start until first.width) {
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
