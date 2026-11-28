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
import net.ccbluex.liquidbounce.features.hud.PlaceableElement
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.client.mc
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The position editor: a 4:3 card that stands for the screen, with every on-screen module on it.
 *
 * The card is a scale model, not a second layout. Each box is drawn from the module's own rectangle, converted by the
 * real screen's size, so moving a box here is moving the thing itself - there is no stored copy to fall out of step.
 *
 * A module that is off is not drawn and not listed: there is nothing on screen to place, and an empty box would only
 * invite the player to position something that never appears.
 */
// Nineteen functions: drawing the card, its thumbnail, the drag arithmetic and the test hooks belong to one screen.
@Suppress("TooManyFunctions")
class NativePositionEditorScreen : Screen(ui(Strings.POSITIONS).asPlainText()) {

    private val renderer = NativeGuiRenderer()

    private var scale = 1f
    private var originX = 0f
    private var originY = 0f

    /** The element being dragged, and the pointer position the drag started from, in design units. */
    private var dragging: PlaceableElement? = null
    private var dragFromX = 0f
    private var dragFromY = 0f
    private var dragOriginLeft = 0f
    private var dragOriginTop = 0f

    override fun isPauseScreen() = false

    override fun isInGameUi() = true

    override fun extractBackground(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) = Unit

    override fun extractRenderState(graphics: GuiGraphicsExtractor, mouseX: Int, mouseY: Int, delta: Float) {
        updateLayout()
        val canvas = GuiCardCanvas(graphics, renderer)
        val tokens = LiquidGlass.Window

        graphics.pose().withPush {
            translate(originX, originY)
            scale(scale)

            canvas.glass(0f, 0f, WIDTH, HEIGHT, 16f, tokens.glassTint, density = 0.8f, body = 0.84f)
            canvas.text(ui(Strings.POSITIONS), PADDING, 14f, tokens.text, CardLayout.TYPE_TITLE)
            canvas.text(ui(Strings.POSITIONS_HINT), PADDING, 34f, tokens.textMuted, CardLayout.TYPE_META,
                WIDTH - PADDING * 2)

            drawScreenThumbnail(canvas, tokens, mouseX.toDouble(), mouseY.toDouble())

            canvas.text(footer(), PADDING, HEIGHT - 16f, tokens.textMuted, CardLayout.TYPE_META,
                WIDTH - PADDING * 2)
        }
    }

    /**
     * The display, drawn 16:9, with one box per on-screen module.
     *
     * The boxes are drawn from the modules' own rectangles scaled into this thumbnail, so what the player drags is
     * exactly where the module sits, at the size it will sit there.
     */
    private fun drawScreenThumbnail(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        mouseX: Double,
        mouseY: Double,
    ) {
        canvas.roundedRect(
            SCREEN_LEFT, SCREEN_TOP, SCREEN_LEFT + SCREEN_WIDTH, SCREEN_TOP + SCREEN_HEIGHT, 8f,
            tokens.field.fade(0.55f), outline = tokens.refract.fade(0.22f), outlineWidth = 1f,
        )

        val guiWidth = mc.window.guiScaledWidth.toFloat()
        val guiHeight = mc.window.guiScaledHeight.toFloat()
        if (guiWidth <= 0f || guiHeight <= 0f) return
        val sx = SCREEN_WIDTH / guiWidth
        val sy = SCREEN_HEIGHT / guiHeight

        val hovered = elementAt(mouseX, mouseY)
        for (element in PlaceableElement.visible()) {
            val rect = element.rect(guiWidth, guiHeight) ?: continue
            val left = SCREEN_LEFT + rect[0] * sx
            val top = SCREEN_TOP + rect[1] * sy
            val right = SCREEN_LEFT + max(rect[2], rect[0] + MIN_BOX) * sx
            val bottom = SCREEN_TOP + max(rect[3], rect[1] + MIN_BOX) * sy
            val accent = if (element == hovered || element == dragging) {
                Color4b(0x4E8DF5).alpha(210)
            } else {
                Color4b(0x9FB4CC).alpha(140)
            }
            canvas.roundedRect(
                left, top, max(right, left + 8f), max(bottom, top + 8f), 4f,
                tokens.field.fade(0.42f), outline = accent, outlineWidth = 1f,
            )
            canvas.text(moduleDisplayName(element.name), left + 3f, top + 3f, tokens.text, CardLayout.TYPE_META,
                max(right, left + 8f) - left - 6f)
        }
    }

    /** The element whose box is under a design-space point, the smallest box first so overlaps stay reachable. */
    private fun elementAt(x: Double, y: Double): PlaceableElement? {
        val guiWidth = mc.window.guiScaledWidth.toFloat()
        val guiHeight = mc.window.guiScaledHeight.toFloat()
        if (guiWidth <= 0f || guiHeight <= 0f) return null
        val sx = SCREEN_WIDTH / guiWidth
        val sy = SCREEN_HEIGHT / guiHeight
        return PlaceableElement.visible()
            .mapNotNull { element ->
                val rect = element.rect(guiWidth, guiHeight) ?: return@mapNotNull null
                val left = SCREEN_LEFT + rect[0] * sx
                val top = SCREEN_TOP + rect[1] * sy
                val right = SCREEN_LEFT + max(rect[2], rect[0] + MIN_BOX) * sx
                val bottom = SCREEN_TOP + max(rect[3], rect[1] + MIN_BOX) * sy
                if (x in left..right && y in top..bottom) Triple((right - left) * (bottom - top), element, 0) else null
            }
            .minByOrNull { it.first }
            ?.second
    }

    override fun mouseClicked(click: MouseButtonEvent, doubled: Boolean): Boolean {
        updateLayout()
        val local = designPoint(click.x, click.y)
        val element = elementAt(local.first.toDouble(), local.second.toDouble()) ?: return true

        when (click.button()) {
            InputConstants.MOUSE_BUTTON_RIGHT -> {
                element.reset()
                dragging = null
            }
            InputConstants.MOUSE_BUTTON_LEFT -> {
                val guiWidth = mc.window.guiScaledWidth.toFloat()
                val guiHeight = mc.window.guiScaledHeight.toFloat()
                val rect = element.rect(guiWidth, guiHeight) ?: return true
                dragging = element
                dragFromX = local.first
                dragFromY = local.second
                dragOriginLeft = rect[0]
                dragOriginTop = rect[1]
            }
        }
        return true
    }

    override fun mouseDragged(click: MouseButtonEvent, offsetX: Double, offsetY: Double): Boolean {
        val element = dragging ?: return true
        updateLayout()
        val local = designPoint(click.x, click.y)
        val guiWidth = mc.window.guiScaledWidth.toFloat()
        val guiHeight = mc.window.guiScaledHeight.toFloat()
        if (guiWidth <= 0f || guiHeight <= 0f) return true
        val sx = SCREEN_WIDTH / guiWidth
        val sy = SCREEN_HEIGHT / guiHeight
        val left = dragOriginLeft + (local.first - dragFromX) / sx
        val top = dragOriginTop + (local.second - dragFromY) / sy
        element.move(left, top, guiWidth, guiHeight)
        return true
    }

    override fun mouseReleased(click: MouseButtonEvent): Boolean {
        dragging = null
        return true
    }

    override fun keyPressed(input: KeyEvent): Boolean {
        if (input.key == InputConstants.KEY_ESCAPE) {
            mc.gui.setScreen(null)
            return true
        }
        return false
    }

    private fun footer(): String {
        val visible = PlaceableElement.visible()
        return if (visible.isEmpty()) {
            ui(Strings.POSITIONS_HINT)
        } else {
            visible.joinToString(" · ") { moduleDisplayName(it.name) }
        }
    }

    /** A screen point in the card's own design space. */
    private fun designPoint(x: Double, y: Double): Pair<Float, Float> =
        (((x - originX) / scale).toFloat()) to (((y - originY) / scale).toFloat())

    private fun updateLayout() {
        val fit = min(width / WIDTH, height / HEIGHT) * 0.94f
        scale = fit.coerceAtLeast(0.2f)
        originX = (width - WIDTH * scale) / 2f
        originY = (height - HEIGHT * scale) / 2f
    }

    /** Test hook: the screen thumbnail's rectangle in design units. */
    internal fun thumbnailForTest(): FloatArray =
        floatArrayOf(SCREEN_LEFT, SCREEN_TOP, SCREEN_LEFT + SCREEN_WIDTH, SCREEN_TOP + SCREEN_HEIGHT)

    /** Test hook: the card point a real screen coordinate maps to, for driving drags from a test. */
    internal fun designPointForTest(x: Double, y: Double): Pair<Float, Float> {
        updateLayout()
        return designPoint(x, y)
    }

    /** Test hook: the design-space box of an element, or `null` when it is off. */
    internal fun boxForTest(element: PlaceableElement): FloatArray? {
        val guiWidth = mc.window.guiScaledWidth.toFloat()
        val guiHeight = mc.window.guiScaledHeight.toFloat()
        val rect = element.rect(guiWidth, guiHeight) ?: return null
        val sx = SCREEN_WIDTH / guiWidth
        val sy = SCREEN_HEIGHT / guiHeight
        return floatArrayOf(
            SCREEN_LEFT + rect[0] * sx, SCREEN_TOP + rect[1] * sy,
            SCREEN_LEFT + rect[2] * sx, SCREEN_TOP + rect[3] * sy,
        )
    }

    /** Test hook: the element currently being dragged. */
    internal fun draggingForTest(): PlaceableElement? = dragging

    /** Test hook: the scale the card is currently drawn at. */
    internal fun scaleForTest(): Float {
        updateLayout()
        return scale
    }

    /** Test hook: a card-space point converted back to real screen pixels. */
    internal fun screenPointForTest(x: Float, y: Float): Pair<Double, Double> =
        ((x * scale + originX).toDouble()) to ((y * scale + originY).toDouble())

    private companion object {
        /** The window is 4:3, so the thumbnail of a 16:9 display sits inside it with room for the header. */
        const val WIDTH = 548f
        const val HEIGHT = 411f
        const val PADDING = 16f

        const val SCREEN_LEFT = PADDING
        const val SCREEN_TOP = 54f
        const val SCREEN_WIDTH = WIDTH - PADDING * 2
        const val SCREEN_HEIGHT = SCREEN_WIDTH * 9f / 16f

        /** Smallest box a box is drawn at, so a small module is still something to grab. */
        const val MIN_BOX = 14f
    }
}
