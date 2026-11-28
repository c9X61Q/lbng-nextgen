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
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.MouseButtonInfo
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.features.hud.PlaceableElement
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMinimap
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativePositionEditorScreen
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * The position editor on a real client: the card is 4:3, it lists what is on screen, and dragging moves the module.
 *
 * The last part is the whole point. A card that drew boxes in the right place but wrote nowhere would look completely
 * correct in a screenshot, so the check is that the module's own rectangle actually moved.
 */
private fun press(point: Pair<Double, Double>, button: Int) =
    MouseButtonEvent(point.first, point.second, MouseButtonInfo(button, 0))

class PositionEditorGameTest : SingleplayerGameTest({
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("tp $playerName 0.5 ${origin.y} 0.5 0 0")
    client { it.options.guiScale().set(2) }
    ticks(20)

    context.restoring(ModuleMinimap) {
        client { ModuleMinimap.enabled = true }
        ticks(6)

        val before = client {
            ModuleMinimap.smallMapRect(it.window.guiScaledWidth.toFloat(), it.window.guiScaledHeight.toFloat())
        }
        client { it.gui.setScreen(NativePositionEditorScreen()) }
        ticks(4)

        val screen = client { it.gui.screen() as? NativePositionEditorScreen }
        check(screen != null) { "The position editor did not open as a screen" }

        // The map is on screen, so it has to be one of the boxes the editor offers.
        val box = client { screen!!.boxForTest(PlaceableElement.Minimap) }
        check(box != null) { "The minimap has no box in the position editor" }

        // The thumbnail is 16:9 and fits inside the 4:3 card.
        val thumbnail = client { screen!!.thumbnailForTest() }
        check(thumbnail[2] - thumbnail[0] > 0f && thumbnail[3] - thumbnail[1] > 0f) {
            "The editor's screen thumbnail has no area"
        }
        val aspect = (thumbnail[2] - thumbnail[0]) / (thumbnail[3] - thumbnail[1])
        check(abs(aspect - 16f / 9f) < 0.05f) { "The thumbnail is not the shape of a display: $aspect" }

        // Drag the map's box towards the middle of the thumbnail and check the module followed.
        val scale = client { screen!!.scaleForTest() }
        val grabX = (box!![0] + box[2]) / 2f
        val grabY = (box[1] + box[3]) / 2f
        val dropX = grabX - (thumbnail[2] - thumbnail[0]) * 0.25f
        val dropY = grabY - (thumbnail[3] - thumbnail[1]) * 0.2f
        val from = client { screen!!.screenPointForTest(grabX, grabY) }
        val to = client { screen!!.screenPointForTest(dropX, dropY) }

        client {
            screen!!.mouseClicked(press(from, InputConstants.MOUSE_BUTTON_LEFT), false)
            val dx = to.first - from.first
            val dy = to.second - from.second
            screen!!.mouseDragged(press(to, InputConstants.MOUSE_BUTTON_LEFT), dx, dy)
            screen!!.mouseReleased(press(to, InputConstants.MOUSE_BUTTON_LEFT))
        }
        ticks(2)

        val after = client {
            ModuleMinimap.smallMapRect(it.window.guiScaledWidth.toFloat(), it.window.guiScaledHeight.toFloat())
        }
        check(abs(after[0] - before[0]) > 4f || abs(after[1] - before[1]) > 4f) {
            "Dragging the box did not move the minimap: $before -> $after"
        }
        check(scale > 0.1f) { "The editor's card scale is degenerate: $scale" }

        runCatching {
            val out = File("build/reports/position-editor.png")
            out.parentFile.mkdirs()
            ImageIO.write(ImageIO.read(context.takeScreenshot("position-editor").toFile()), "png", out)
        }

        // A right click puts it back where it started.
        val restoredBox = client { screen!!.boxForTest(PlaceableElement.Minimap) }
        if (restoredBox != null) {
            val point = client {
                screen!!.screenPointForTest(
                    (restoredBox[0] + restoredBox[2]) / 2f, (restoredBox[1] + restoredBox[3]) / 2f,
                )
            }
            client { screen!!.mouseClicked(press(point, InputConstants.MOUSE_BUTTON_RIGHT), false) }
            ticks(2)
            val reset = client {
                ModuleMinimap.smallMapRect(it.window.guiScaledWidth.toFloat(), it.window.guiScaledHeight.toFloat())
            }
            check(abs(reset[0] - before[0]) < 1f && abs(reset[1] - before[1]) < 1f) {
                "Right clicking did not restore the map's corner: $reset vs $before"
            }
        }

        client { it.gui.setScreen(null) }
    }
})
