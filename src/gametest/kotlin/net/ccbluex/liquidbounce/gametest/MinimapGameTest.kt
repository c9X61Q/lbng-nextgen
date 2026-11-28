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
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMinimap
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * The minimap on a real level: it reaches the frame, and it draws the ground rather than a flat block.
 *
 * A map that sampled nothing would still put a quad on screen, so the check is not just "pixels changed": the corner it
 * occupies has to hold many distinct colours, which is what a sampled landscape looks like and what a single flat fill
 * does not.
 */
class MinimapGameTest : SingleplayerGameTest({
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    // Ground the map cannot mistake for a flat fill: a stone slab and a pool of water, both within the small map's
    // footprint. Grass alone is one map colour, so a map of it is a legitimately flat picture - which is exactly the
    // result a broken sampler produces too, and the two have to be told apart.
    run("fill -8 ${origin.y - 1} 4 8 ${origin.y - 1} 12 stone")
    run("fill -6 ${origin.y - 1} -12 6 ${origin.y - 1} -6 water")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    client { it.options.guiScale().set(2) }
    ticks(20)

    context.restoring(ModuleMinimap) {
        // The module has to be in the manager at all: an object that nothing registers exists as a class and
        // never as a feature, which is exactly how these three shipped once - compiled, tested, and absent.
        check(client { ModuleManager.any { it === ModuleMinimap } }) {
            "ModuleMinimap is not registered in ModuleManager, so it can never be enabled"
        }
        val before = ImageIO.read(context.takeScreenshot("minimap-off").toFile())

        client { ModuleMinimap.enabled = true }
        ticks(20)
        val after = ImageIO.read(context.takeScreenshot("minimap-on").toFile())
        runCatching {
            val out = File("build/reports/minimap.png")
            out.parentFile.mkdirs()
            ImageIO.write(after, "png", out)
        }

        check(client { ModuleMinimap.running }) { "The minimap did not start" }

        // The map's own rectangle, read from the module. Measuring a guessed corner fails the moment the size setting
        // changes, and - worse - it measures the world behind the map, so a map that drew nothing at all still scores
        // as "colourful". That is what the first version of this test did.
        val paint = client {
            val guiScale = it.window.guiScale.toFloat()
            val rect = ModuleMinimap.rectForTest() ?: error("The map was not drawn")
            intArrayOf(
                (rect[0] * guiScale).toInt(), (rect[1] * guiScale).toInt(),
                (rect[2] * guiScale).toInt(), (rect[3] * guiScale).toInt(),
            )
        }
        val changed = changedPixels(before, after, paint)
        check(changed > 2000) { "The minimap did not reach the frame (only $changed pixels changed)" }

        val colours = distinctColours(after, paint)
        check(colours > 3) {
            "The minimap drew a flat fill instead of the ground ($colours distinct colours)"
        }

        // ---- the expanded window is a centred square, not the corner map blown up ----
        // The window owns the cursor: opening it has to free the mouse, and it has to do so on its own, because the
        // pearl module is not even loaded in this test.
        check(client { it.mouseHandler.isMouseGrabbed }) { "The mouse was not grabbed before the window opened" }
        client { ModuleMinimap.setExpandedForTest(true) }
        ticks(2)
        check(client { !it.mouseHandler.isMouseGrabbed }) {
            "Opening the enlarged map did not release the mouse, so a column cannot be picked on it"
        }
        ticks(10)
        runCatching {
            val out = File("build/reports/minimap-expanded.png")
            out.parentFile.mkdirs()
            ImageIO.write(ImageIO.read(context.takeScreenshot("minimap-expanded").toFile()), "png", out)
        }
        val expandedRect = client { ModuleMinimap.expandedRectForTest() }
        check(expandedRect != null) { "The expanded map did not occupy any rectangle" }
        val guiWidth = client { it.window.guiScaledWidth.toFloat() }
        val guiHeight = client { it.window.guiScaledHeight.toFloat() }
        val rectWidth = expandedRect!![2] - expandedRect[0]
        val rectHeight = expandedRect[3] - expandedRect[1]
        check(abs(rectWidth - rectHeight) < 2f) { "The expanded map is not square: $rectWidth x $rectHeight" }
        check(rectWidth < guiWidth * 0.9f) {
            "The expanded map covers the whole screen ($rectWidth of $guiWidth): it has to be a window"
        }
        val centreX = (expandedRect[0] + expandedRect[2]) / 2f
        check(abs(centreX - guiWidth / 2f) < guiWidth * 0.15f) {
            "The expanded map is not centred (centre $centreX of $guiWidth)"
        }

        // ---- the pointer is sized by the world, so it survives a change of zoom ----
        // A marker scaled only by the window shrinks to nothing the moment the map is widened, which is exactly what
        // happened when the arrow was a fixed fraction of the map's width. Measuring its dark pixels at two zooms shows
        // whether it is still findable.
        runCatching {
            val near = ImageIO.read(context.takeScreenshot("arrow-near").toFile())
            client { ModuleMinimap.applyZoomForTest(0.5f) }
            ticks(8)
            val wide = ImageIO.read(context.takeScreenshot("arrow-wide").toFile())
            val nearRed = markerPixels(near, expandedRect)
            val wideRed = markerPixels(wide, expandedRect)
            check(nearRed > 20) { "The pointer is invisible at the near zoom ($nearRed dark pixels)" }
            check(wideRed > 20) { "The pointer is invisible at the wide zoom ($wideRed dark pixels)" }
        }
        client { ModuleMinimap.applyZoomForTest(1f) }
        ticks(6)

        // ---- the pointer points where the player faces ----
        // The tip is read from the marker's own geometry, and the same frame is checked for the marker being visible at
        // the map's centre: the art is the game's 8x8 sprite, whose middle cell is the player's position.
        for (yaw in listOf(0f, 90f, -90f, 180f)) {
            val tip = client { ModuleMinimap.pointerTipForTest(yaw) }!!
            val label = when (yaw) {
                0f -> "south (down)"
                90f -> "west (left)"
                -90f -> "east (right)"
                else -> "north (up)"
            }
            when (yaw) {
                0f -> check(tip.second > 2f && abs(tip.first) < 0.01f) {
                    "yaw 0 should aim $label, got ${tip.first},${tip.second}"
                }
                90f -> check(tip.first < -2f && abs(tip.second) < 0.01f) {
                    "yaw 90 should aim $label, got ${tip.first},${tip.second}"
                }
                -90f -> check(tip.first > 2f && abs(tip.second) < 0.01f) {
                    "yaw -90 should aim $label, got ${tip.first},${tip.second}"
                }
                else -> check(tip.second < -2f && abs(tip.first) < 0.01f) {
                    "yaw 180 should aim $label, got ${tip.first},${tip.second}"
                }
            }
        }

        // And it is actually painted: the sprite is black-outlined, so the map's centre must hold dark pixels.
        if (expandedRect != null) {
            val guiScale = client { it.window.guiScale.toFloat() }
            val boxCentreX = (expandedRect[0] + expandedRect[2]) / 2f * guiScale
            val boxCentreY = (expandedRect[1] + expandedRect[3]) / 2f * guiScale
            val half = 14f * guiScale
            val pointerBox = floatArrayOf(
                boxCentreX - half, boxCentreY - half, boxCentreX + half, boxCentreY + half,
            )
            val shot = ImageIO.read(context.takeScreenshot("pointer-centre").toFile())
            val ink = markerPixels(shot, pointerBox)
            check(ink > 8) { "The player pointer is not drawn at the map's centre ($ink dark pixels)" }
        }

        client { ModuleMinimap.setExpandedForTest(false) }
        ticks(2)
        check(client { it.mouseHandler.isMouseGrabbed }) {
            "Closing the enlarged map did not hand the mouse back to the camera"
        }

        // Walk the map into existence the way a player does: at the small zoom the sampler records the ground, and a
        // zoomed-out view can then show it. A static player only ever sees one screenful, so the test walks a lap of
        // the platform first - without it the zoomed map would be a small island of ground on a sheet of paper, which
        // is correct but says nothing about whether the record works.
        for (step in 0 until 4) {
            run("tp $playerName ${2.5 + step * 4} ${origin.y} ${2.5 + step * 4} 0 0")
            ticks(6)
        }
        run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
        ticks(6)

        // Zooming out has to change what the map shows: at a wider zoom the same corner covers more ground, so the
        // picture cannot be identical.
        val zoomed = client { ModuleMinimap.applyZoomForTest(2f) }
        check(zoomed) { "The zoom could not be set" }
        ticks(25)
        val zoomedShot = ImageIO.read(context.takeScreenshot("minimap-zoomed").toFile())
        val zoomChanged = changedPixels(after, zoomedShot, paint)
        check(zoomChanged > 500) { "Zooming out did not change the map ($zoomChanged pixels)" }

        // Ground the player has already walked stays on the map when it is zoomed out. Without the record of seen
        // columns, a zoomed-out view would repaint the country the player just crossed as unexplored paper - which is
        // what the first zoomed screenshot showed.
        val paperShare = paperFraction(zoomedShot, paint)
        check(paperShare < 0.5f) {
            "Zooming out erased the explored ground: ${"%.0f".format(paperShare * 100)}% of the map is paper"
        }
    }
})

/**
 * The pointer's tip inside [box]: the dark pixel furthest from the box's centre.
 *
 * The marker is centred on the player, so its centroid is the player - which says nothing about where it aims. Its
 * furthest dark pixel is the sharp end, and that is the thing the eye reads as the direction.
 */
private fun markerTip(image: BufferedImage, box: FloatArray): Pair<Float, Float>? {
    var sumX = 0.0
    var sumY = 0.0
    var count = 0
    var best = -1.0
    for (y in box[1].toInt().coerceAtLeast(0) until box[3].toInt().coerceAtMost(image.height)) {
        for (x in box[0].toInt().coerceAtLeast(0) until box[2].toInt().coerceAtMost(image.width)) {
            val rgb = image.getRGB(x, y)
            val red = rgb shr 16 and 0xFF
            val green = rgb shr 8 and 0xFF
            val blue = rgb and 0xFF
            val luminance = (red * 299 + green * 587 + blue * 114) / 1000
            if (luminance < 70) {
                val dx = x - (box[0] + box[2]) / 2.0
                val dy = y - (box[1] + box[3]) / 2.0
                val distance = dx * dx + dy * dy
                if (distance > best) {
                    best = distance
                    sumX = x.toDouble()
                    sumY = y.toDouble()
                    count = 1
                }
            }
        }
    }
    return if (count < 1) null else sumX.toFloat() to sumY.toFloat()
}

/** Dark pixels inside [box], which is how the pointer is found without knowing its exact geometry. */
private fun markerPixels(image: BufferedImage, box: FloatArray): Int {
    var count = 0
    for (y in box[1].toInt().coerceAtLeast(0) until box[3].toInt().coerceAtMost(image.height)) {
        for (x in box[0].toInt().coerceAtLeast(0) until box[2].toInt().coerceAtMost(image.width)) {
            val rgb = image.getRGB(x, y)
            val red = rgb shr 16 and 0xFF
            val green = rgb shr 8 and 0xFF
            val blue = rgb and 0xFF
            if ((red * 299 + green * 587 + blue * 114) / 1000 < 70) count++
        }
    }
    return count
}

/** How much of [box] is the map's unexplored paper colour. */
private fun paperFraction(image: BufferedImage, box: IntArray): Float {
    var paperPixels = 0
    var total = 0
    for (y in box[1].coerceAtLeast(0) until box[3].coerceAtMost(image.height)) {
        for (x in box[0].coerceAtLeast(0) until box[2].coerceAtMost(image.width)) {
            val rgb = image.getRGB(x, y) and 0xFFFFFF
            val red = rgb shr 16 and 0xFF
            val green = rgb shr 8 and 0xFF
            val blue = rgb and 0xFF
            // The paper is warm and light; the map's own colours are greens, greys and blues, which are all colder or
            // darker. A tolerance keeps the border, which is the same tone, from being counted as map.
            if (red > 0xDC && green > 0xD0 && blue > 0xB0 && blue < 0xD8) paperPixels++
            total++
        }
    }
    return if (total == 0) 1f else paperPixels.toFloat() / total
}

/** How many distinct colours [box] holds; a sampled landscape has many, a flat fill has one. */
private fun distinctColours(image: BufferedImage, box: IntArray): Int {
    val seen = HashSet<Int>()
    for (y in box[1].coerceAtLeast(0) until box[3].coerceAtMost(image.height)) {
        for (x in box[0].coerceAtLeast(0) until box[2].coerceAtMost(image.width)) {
            seen += image.getRGB(x, y) and 0xFFFFFF
        }
    }
    return seen.size
}

/** Pixels that differ between the two images inside [box]. */
private fun changedPixels(first: BufferedImage, second: BufferedImage, box: IntArray): Int {
    var count = 0
    for (y in box[1].coerceAtLeast(0) until box[3].coerceAtMost(first.height)) {
        for (x in box[0].coerceAtLeast(0) until box[2].coerceAtMost(first.width)) {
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
