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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleViewModel
import net.ccbluex.liquidbounce.render.drawLines
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.getBounds
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent

/**
 * Drag frame of [ModuleViewModel].
 *
 * The item is drawn by the game, so a frame cannot be an ordinary menu: it has to sit over the world while the world
 * keeps rendering, let the player see the model they are moving, and take the mouse so the drag does not look around.
 * That is what a screen with `isPauseScreen` and `isInGameUi` set to false does - the level keeps drawing
 * behind it, and
 * the pointer is released instead of being grabbed as a camera.
 *
 * The frame itself is only an outline: a box over the item, an axis cross to show where the offsets are measured from,
 * and the three numbers being changed. The box is dragged to set X and Y; the wheel changes Z; the size and the tilt
 * stay in the module's own settings, because a drag cannot express six numbers at once without a mode switch.
 *
 * Escape ends the session. `removed()` is the single exit, so closing the frame any other way - a command, another
 * screen - also clears the module's Edit switch.
 */
class ViewmodelDragScreen : Screen(ui(Strings.VIEW_MODEL).asPlainText()) {

    private val renderer = NativeGuiRenderer()

    private var dragging = false
    private var dragStartX = 0f
    private var dragStartY = 0f
    private var startOffsetX = 0f
    private var startOffsetY = 0f

    override fun isPauseScreen() = false

    override fun isInGameUi() = true

    /** The world must be visible: this screen edits the thing the world is drawing. */
    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) = Unit

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        val width = mc.window.guiScaledWidth.toFloat()
        val height = mc.window.guiScaledHeight.toFloat()

        // The box always sits over the model, which the game draws in the lower right of the view. Its position on
        // screen is not the offset - that lives in the pose - so the frame is a fixed guide the player drags.
        val boxLeft = width * 0.62f
        val boxTop = height * 0.55f
        val boxRight = width * 0.94f
        val boxBottom = height * 0.95f

        // Crosshair of the frame: where the model sat before it was moved. Dragging the box away from it shows the
        // offset directly, which makes the numbers below mean something.
        val originX = boxLeft + (boxRight - boxLeft) / 2f
        val originY = boxTop + (boxBottom - boxTop) / 2f
        graphics.drawLines(
            floatArrayOf(
                originX - 14f, originY, originX + 14f, originY, originX, originY - 14f, originX, originY + 14f,
            ),
            Color4b(0x8890C4FF.toInt()).argb,
            graphics.getBounds(originX - 15f, originY - 15f, originX + 15f, originY + 15f),
        )

        graphics.drawRoundedRect(
            boxLeft, boxTop, boxRight, boxBottom, 6f,
            Color4b(0x1AFFFFFF), outlineColor = Color4b(0x99FFFFFF.toInt()), outlineWidth = 1.5f,
        )

        val hint = ui(Strings.VIEW_MODEL_HINT)
        renderer.centeredText(graphics, hint, width / 2f, (boxTop - 14f).coerceAtLeast(2f), Color4b(0xFFFFFFFF.toInt()))

        val readout = "X %.2f   Y %.2f   Z %.2f   Scale %.2f".format(
            ModuleViewModel.offsetX, ModuleViewModel.offsetY, ModuleViewModel.offsetZ, ModuleViewModel.currentScale,
        )
        renderer.centeredText(graphics, readout, width / 2f, boxBottom + 4f, Color4b(0xFFD6DAE2.toInt()))
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        if (click.button() != InputConstants.MOUSE_BUTTON_LEFT) return super.mouseClicked(click, doubled)
        dragging = true
        dragStartX = click.x.toFloat()
        dragStartY = click.y.toFloat()
        startOffsetX = ModuleViewModel.offsetX
        startOffsetY = ModuleViewModel.offsetY
        return true
    }

    override fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        if (!dragging) return super.mouseDragged(click, offsetX, offsetY)
        // Dragging down moves the model down: the pose's Y grows upwards, the screen's grows downwards, hence the sign.
        ModuleViewModel.setHorizontalOffset(
            startOffsetX + ModuleViewModel.dragToOffset(click.x.toFloat() - dragStartX),
            startOffsetY - ModuleViewModel.dragToOffset(click.y.toFloat() - dragStartY),
        )
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        dragging = false
        return super.mouseReleased(click)
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        horizontalAmount: Double,
        verticalAmount: Double,
    ): Boolean {
        ModuleViewModel.setDepthOffset(
            ModuleViewModel.offsetZ + ModuleViewModel.dragToOffset(verticalAmount.toFloat() * 24f),
        )
        return true
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        if (input.key == InputConstants.KEY_ESCAPE) {
            onClose()
            return true
        }
        return super.keyPressed(input)
    }

    override fun removed() {
        ModuleViewModel.onEditorClosed()
        super.removed()
    }
}
