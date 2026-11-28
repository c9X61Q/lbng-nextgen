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
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleDeskPet
import net.ccbluex.liquidbounce.integration.screen.nativeui.CardLayout
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeClickGuiScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeDeskPetScreen
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.math.abs

/**
 * The desk pet's own window: the picture and its parameters, on screen together.
 *
 * The point of moving these settings out of the ClickGUI's list is that the pet is a picture - the window has to show
 * it, and every control has to write into the same module the HUD reads. This checks the parts a player would notice
 * immediately: the window opens from the interface card, it draws the pet, and changing the size there is a change the
 * HUD would see too.
 *
 * Run with `./gradlew runClientGameTest -PgameTestServerOnly=DeskPetWindow`. It needs no world.
 */
class DeskPetWindowGameTest : ClientGameTest({ context ->
    // Scale 1 keeps every row of the interface card on screen, so the pet's row can be pressed without scrolling
    // the card first - the row itself is what this test is about.
    context.fromClient { it.options.guiScale().set(1) }
    context.waitTicks(2)

    // The window is reachable from the interface card, which is the only route a player has to it.
    context.setScreen { NativeClickGuiScreen() }
    context.waitForScreen(NativeClickGuiScreen::class.java)
    context.waitTicks(3)

    // The desk pet has one row: its body is the switch the module already has, and the chevron beside it opens this
    // window. A press on the switch must not open a window, and a press on the chevron must not toggle the pet.
    val targets = context.fromClient { client ->
        val screen = client.gui.screen() as NativeClickGuiScreen
        // The card scrolls when the window cannot hold all ten rows; the pet's row is near the end, so the card has
        // to be scrolled to its end before the row is on screen to press.
        screen.mainScrollToEndForTest()
        val rows = screen.mainRowsForTest()
        val rowHeight = rows[1]
        val rowCount = (rows[4] / rowHeight).toInt()
        // Rows are looked up by what they are, not by position: the interface card grows new rows over time.
        val bodyX = CardLayout.CARD_WIDTH / 2f
        val petRow = (0 until rowCount).firstOrNull { index ->
            val centre = rows[2] - rows[5] + index * rowHeight + rowHeight / 2f
            screen.mainTargetNameForTest(bodyX, centre) == "desk-pet"
        } ?: error("The interface card has no desk pet row")
        val petRowCentre = rows[2] - rows[5] + petRow * rowHeight + rowHeight / 2f
        val toggleEdge = CardLayout.CARD_WIDTH - CardLayout.PADDING - 13f
        val chevronCentre = CardLayout.CARD_WIDTH - CardLayout.PADDING - 26f - 4f - 10f
        arrayOf(
            screen.mainTargetNameForTest(bodyX, petRowCentre),
            screen.mainTargetNameForTest(chevronCentre, petRowCentre),
            screen.mainTargetNameForTest(toggleEdge, petRowCentre),
        )
    }
    check(targets[0] == "desk-pet") { "The pet row's body should toggle the pet, but it is ${targets[0]}" }
    check(targets[1] == "open-desk-pet") { "The pet row's chevron should open the window, but it is ${targets[1]}" }
    check(targets[2] == "desk-pet") { "The pet row's switch must stay a switch, but it is ${targets[2]}" }
    val openable = context.fromClient { client ->
        val screen = client.gui.screen() as NativeClickGuiScreen
        screen.openDeskPetForTest()
        client.gui.screen() is NativeDeskPetScreen
    }
    check(openable) { "The Desk pet row did not open the pet's window" }

    context.waitForScreen(NativeDeskPetScreen::class.java)
    context.waitTicks(4)

    val before = ImageIO.read(context.takeScreenshot("desk-pet-window").toFile())
    keep(before)

    // The preview has to paint: the pet and its desk occupy the well on the left, not an empty rectangle. The test
    // counts what the artwork is - a white cat and a pale desk on a dark well - rather than colours, so a change of
    // art cannot quietly make it pass by drawing nothing.
    val preview = context.fromClient { client ->
        val screen = client.gui.screen() as NativeDeskPetScreen
        val frame = screen.windowFrameForTest()
        val rect = screen.previewRectForTest()
        val scaleX = client.window.width / screen.width.toDouble()
        val scaleY = client.window.height / screen.height.toDouble()
        intArrayOf(
            ((frame[0] + rect[0] * frame[2]) * scaleX).toInt(),
            ((frame[1] + rect[1] * frame[2]) * scaleY).toInt(),
            ((frame[0] + (rect[0] + rect[2]) * frame[2]) * scaleX).toInt(),
            ((frame[1] + (rect[1] + rect[3]) * frame[2]) * scaleY).toInt(),
        )
    }
    val painted = brightPixels(before, preview)
    val wellArea = (preview[2] - preview[0]) * (preview[3] - preview[1])
    check(painted > wellArea / 4) {
        "The pet window's preview drew almost nothing ($painted of $wellArea pixels)"
    }

    // Placement is done by dragging in the screen thumbnail, so a press there has to move the pet the HUD draws -
    // and it has to move it where the pointer is, not merely somewhere else.
    val padPress = context.fromClient { client ->
        val screen = client.gui.screen() as NativeDeskPetScreen
        val frame = screen.windowFrameForTest()
        val pad = screen.padRectForTest()
        Pair(
            (frame[0] + (pad[0] + pad[2] * 0.25f) * frame[2]) * client.window.width / screen.width.toDouble(),
            (frame[1] + (pad[1] + pad[3] * 0.25f) * frame[2]) * client.window.height / screen.height.toDouble(),
        )
    }
    val placedBefore = context.fromClient { (it.gui.screen() as NativeDeskPetScreen).petRectForTest() }
    context.input.setCursorPos(padPress.first, padPress.second)
    context.waitTicks(2)
    context.input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
    context.waitTicks(2)
    context.input.releaseMouse(InputConstants.MOUSE_BUTTON_LEFT)
    context.waitTicks(3)
    val placedAfter = context.fromClient { (it.gui.screen() as NativeDeskPetScreen).petRectForTest() }
    check(placedAfter[0] < placedBefore[0] - 10f && placedAfter[1] < placedBefore[1] - 10f) {
        "Dragging in the thumbnail did not move the pet: ${placedBefore.toList()} -> ${placedAfter.toList()}"
    }
    check(placedAfter[0] >= 0f && placedAfter[1] >= 0f) {
        "The pet was placed outside the screen: ${placedAfter.toList()}"
    }

    // A right click in the thumbnail puts it back in its corner, which is the way out of a bad placement.
    context.input.pressMouse(InputConstants.MOUSE_BUTTON_RIGHT)
    context.waitTicks(2)
    context.input.releaseMouse(InputConstants.MOUSE_BUTTON_RIGHT)
    context.waitTicks(3)
    val corner = context.fromClient { client ->
        val screen = client.gui.screen() as NativeDeskPetScreen
        val rect = screen.petRectForTest()
        val guiWidth = client.window.guiScaledWidth.toFloat()
        val guiHeight = client.window.guiScaledHeight.toFloat()
        floatArrayOf(rect[0], rect[1], guiWidth - rect[2] - 12f, guiHeight - rect[2] - 24f)
    }
    check(kotlin.math.abs(corner[0] - corner[2]) < 1f && kotlin.math.abs(corner[1] - corner[3]) < 1f) {
        "The right click did not restore the pet's corner: ${corner.toList()}"
    }

    // The window's own controls write into the module, and they write when the mouse hits them - not only when a
    // test calls the module directly. The size row is the clearest one: it is a slider, and it moves the picture.
    val originalSize = context.fromClient { ModuleDeskPet.sizeForTest() }
    val press = context.fromClient { client ->
        val screen = client.gui.screen() as NativeDeskPetScreen
        val frame = screen.windowFrameForTest()
        val row = screen.rowCentreForTest("Size") ?: error("The pet window has no Size row")
        // Design space -> GUI space -> physical pixels, the same mapping the screen's own input path inverts.
        Pair(
            (frame[0] + row[0] * frame[2]) * client.window.width / screen.width.toDouble(),
            (frame[1] + row[1] * frame[2]) * client.window.height / screen.height.toDouble(),
        )
    }
    context.input.setCursorPos(press.first, press.second)
    context.waitTicks(2)
    context.input.pressMouse(InputConstants.MOUSE_BUTTON_LEFT)
    context.waitTicks(2)
    context.input.releaseMouse(InputConstants.MOUSE_BUTTON_LEFT)
    context.waitTicks(3)

    val clickedSize = context.fromClient { ModuleDeskPet.sizeForTest() }
    check(abs(clickedSize - originalSize) > 1f) {
        "Pressing the Size row with the mouse did not change the setting ($originalSize -> $clickedSize)"
    }

    context.waitTicks(3)
    val after = ImageIO.read(context.takeScreenshot("desk-pet-window-resized").toFile())
    check(changedPixels(before, after) > 0) {
        "The size row changed, but the picture in the window did not"
    }

    context.fromClient { ModuleDeskPet.setSizeForTest(originalSize) }
    // The placement is configuration like any other, so the next test starts from the pet's own corner.
    context.fromClient { ModuleDeskPet.resetPosition() }
})

private fun keep(image: BufferedImage) {
    val out = File("build/reports/desk-pet-window.png")
    out.parentFile.mkdirs()
    ImageIO.write(image, "png", out)
}

/** Bright pixels inside [box] (`left, top, right, bottom`): the mascot's white body and desk. */
private fun brightPixels(image: BufferedImage, box: IntArray): Int {
    var count = 0
    for (y in box[1].coerceAtLeast(0) until box[3].coerceAtMost(image.height)) {
        for (x in box[0].coerceAtLeast(0) until box[2].coerceAtMost(image.width)) {
            val rgb = image.getRGB(x, y)
            val r = rgb shr 16 and 0xFF
            val g = rgb shr 8 and 0xFF
            val b = rgb and 0xFF
            if ((r + g + b) / 3 > 110) count++
        }
    }
    return count
}

/** Pixels that differ between two frames. */
private fun changedPixels(first: BufferedImage, second: BufferedImage): Int {
    var count = 0
    for (y in 0 until minOf(first.height, second.height)) {
        for (x in 0 until minOf(first.width, second.width)) {
            if (first.getRGB(x, y) != second.getRGB(x, y)) count++
        }
    }
    return count
}
