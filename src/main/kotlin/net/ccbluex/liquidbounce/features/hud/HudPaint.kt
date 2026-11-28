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
package net.ccbluex.liquidbounce.features.hud

import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.copyPosePooled
import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.GlassBackdrop
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.getBounds
import net.ccbluex.liquidbounce.render.gui.element.GlassGuiElementRenderState
import net.ccbluex.liquidbounce.render.gui.element.TexQuadGuiElementRenderState
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import kotlin.math.abs

/**
 * Drawing state shared by the HUD elements for one frame.
 *
 * Everything is in GUI-scaled units - the same space [net.ccbluex.liquidbounce.event.events.OverlayRenderEvent] hands
 * out - so the HUD scales with the player's GUI scale exactly like the vanilla HUD does, and each glass element carries
 * the pose and scissor of the moment it was added.
 */
@Suppress("TooManyFunctions")
internal class HudPaint(
    val graphics: GuiGraphicsExtractor,
    private val scale: Float,
) {

    private val font = FontManager.FONT_RENDERER

    /** Renderer scale that lands one line on [lineHeight]; the HUD's type is this much smaller than vanilla's. */
    private val drawScale: Float get() = font.scaleToVanillaFont * scale * TYPE_SCALE

    /** Width of the window in GUI units; the HUD lays itself out against the same edge the vanilla HUD uses. */
    val screenWidth: Float get() = mc.window.guiScaledWidth.toFloat()
    val screenHeight: Float get() = mc.window.guiScaledHeight.toFloat()

    /**
     * Height of one line of type, in GUI units.
     *
     * The renderer draws at `scaleToVanillaFont * scale * TYPE_SCALE`, which normalises the face to vanilla's
     * nine-pixel line and then takes the HUD's own step down from it - so a HUD row is exactly [TYPE_SCALE] of a
     * vanilla line and every element that measures type agrees with every element that draws it.
     */
    val lineHeight: Float get() = mc.font.lineHeight * scale * TYPE_SCALE

    fun width(text: String): Float =
        font.getStringWidth(Component.literal(text), drawScale)

    /**
     * A glass pill: the blurred scene, the neutral tint and the shader's edge light, all from one quad.
     *
     * Falls back to a plain translucent capsule when this frame has no backdrop yet - the first frame, or a frame in
     * which nothing captured - so the HUD is never invisible.
     */
    fun pill(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float = (bottom - top) / 2f,
        tint: Color4b = GLASS_TINT,
        density: Float = 0.42f,
        body: Float = 0f,
    ) {
        if (right - left <= 1f || bottom - top <= 1f) return
        if (GlassBackdrop.isReady) {
            graphics.guiRenderState.addGuiElement(
                GlassGuiElementRenderState(
                    left, top, right, bottom, radius, tint.argb, density, body,
                    graphics.copyPosePooled(), graphics.scissorStack.peek(),
                    graphics.getBounds(left, top, right, bottom),
                ),
            )
        } else {
            graphics.drawRoundedRect(left, top, right, bottom, radius, tint.fade(0.9f))
        }
    }

    /**
     * A panel: the same material as a pill, but with the radius and density of a larger surface.
     *
     * A big pane needs slightly more body than a small control, otherwise the scene behind it competes with the rows;
     * [density] is therefore a parameter rather than a constant.
     */
    fun panel(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float = RADIUS_PANEL,
        tint: Color4b = GLASS_TINT,
    ) {
        if (right - left <= 1f || bottom - top <= 1f) return
        pill(left, top, right, bottom, radius = radius, tint = tint, density = PANEL_DENSITY)
        // Every pane in the HUD wears the same rim and the same top highlight. One edge spec is what makes a set of
        // panels look like one material instead of several skins.
        graphics.drawRoundedRect(left + 0.5f, top + 0.5f, right - 0.5f, bottom - 0.5f, radius - 0.5f,
            Color4b.TRANSPARENT, outlineColor = EDGE, outlineWidth = 1f)
        sheen(left + radius, top + 1f, right - radius, top + radius * 0.6f)
    }

    /** The faint light that collects along the top curve of a pane. Not a gradient band: it fades in both axes. */
    private fun sheen(left: Float, top: Float, right: Float, bottom: Float) {
        if (right <= left || bottom <= top) return
        val bands = 6
        for (band in 0 until bands) {
            val t = (band + 0.5f) / bands
            val alpha = (SHEEN.a * (1f - t) * (1f - t)).toInt().coerceIn(0, 255)
            if (alpha <= 0) continue
            val y0 = top + (bottom - top) * band / bands
            val y1 = top + (bottom - top) * (band + 1) / bands
            graphics.drawQuad(left, y0, right, y1, SHEEN.alpha(alpha))
        }
    }

    /** A small filled dot, used as a category marker. */
    fun dot(centreX: Float, centreY: Float, radius: Float, color: Color4b) {
        if (radius <= 0f || color.isTransparent) return
        graphics.drawRoundedRect(centreX - radius, centreY - radius, centreX + radius, centreY + radius,
            radius, color)
    }

    /** A hairline that separates a pane's header from its rows. */
    fun divider(left: Float, right: Float, y: Float) {
        if (right <= left) return
        graphics.drawQuad(left, y, right, y + 1f, HAIRLINE)
    }

    /** A group's rule: one hairline in the group's own hue, fading out at both ends. */
    fun rule(left: Float, right: Float, y: Float, color: Color4b) {
        if (right <= left || color.isTransparent) return
        val bands = 8
        val width = right - left
        for (band in 0 until bands) {
            val t = (band + 0.5f) / bands
            val weight = 1f - abs(t - 0.5f) * 2f
            graphics.drawQuad(
                left + width * band / bands, y, left + width * (band + 1) / bands, y + 1f,
                color.alpha((color.a * weight).toInt().coerceIn(0, 255)),
            )
        }
    }

    /** A short vertical bar, used to line a group's rows up. Rounded, because a square end reads as a table cell. */
    fun bar(left: Float, top: Float, height: Float, color: Color4b) {
        if (height <= 0f || color.isTransparent) return
        val radius = MARKER_WIDTH / 2f
        graphics.drawRoundedRect(left, top, left + MARKER_WIDTH, top + height, radius, color)
    }

    /**
     * Text on the pane.
     *
     * No drop shadow: the pane is dark enough to carry white type itself, and a shadow would only thicken the letters
     * at the sizes a HUD uses - the geometry of the glass is what separates the type from the world, not a smear
     * under every glyph.
     */
    fun text(text: String, x: Float, y: Float, color: Color4b) {
        if (text.isEmpty()) return
        font.draw(graphics, Component.literal(text), x, y, color, false, drawScale)
    }

    fun textRight(text: String, right: Float, y: Float, color: Color4b) =
        text(text, right - width(text), y, color)

    /** [text], shortened with an ellipsis so it never spills out of its pane. */
    fun fit(text: String, maxWidth: Float): String {
        if (maxWidth <= 0f || width(text) <= maxWidth) return text
        var end = text.length
        while (end > 0 && width(text.substring(0, end) + "…") > maxWidth) end--
        return text.substring(0, end) + "…"
    }

    /** [text] centred on [centreX]. */
    fun textCentred(text: String, centreX: Float, y: Float, color: Color4b) =
        text(text, centreX - width(text) / 2f, y, color)

    /**
     * The LiquidBounce wordmark, drawn as a textured quad on the pane.
     *
     * The quad goes through the GUI batch with its own texture binding rather than the game's texture manager: the
     * mark is uploaded once with mipmaps, so it stays smooth at the sizes a HUD pane draws it at and costs one draw.
     */
    fun logo(left: Float, top: Float, width: Float, height: Float, tint: Color4b = Color4b.WHITE) {
        if (width <= 0f || height <= 0f) return
        val setup = HudLogo.setup() ?: return
        graphics.guiRenderState.addGuiElement(
            TexQuadGuiElementRenderState(
                left, top, left + width, top + height,
                0f, 0f, 1f, 1f, tint.argb,
                ClientRenderPipelines.GUI.SmoothTexture, setup,
                graphics.copyPosePooled(), graphics.scissorStack.peek(),
                graphics.getBounds(left, top, left + width, top + height),
            ),
        )
    }

    companion object {
        /**
         * The HUD's glass.
         *
         * Deeper than the ClickGUI's, and for a reason: a HUD pane is always over the world at full brightness - sky,
         * grass, a torch-lit wall - while a ClickGUI panel is over a scene the interface already dimmed. White type on
         * the interface's near-white glaze dissolves against a bright sky, so the HUD carries its own body:
         * `rgba(20, 24, 32, 0.62)`, which is dark enough to read against noon and still lets the scene through.
         */
        val GLASS_TINT = Color4b(0xE010141E.toInt())

        /** How much of the blurred backdrop the tint replaces; a pane is mostly its own material. */
        const val PANEL_DENSITY = 0.72f

        /**
         * The HUD's type step relative to the interface's own: three quarters. The ClickGUI is a menu read up close and
         * keeps its size; the HUD is glanced at while walking, and at vanilla size its labels competed with the game.
         */
        const val TYPE_SCALE = 0.75f

        /** Width of a group marker bar, in GUI units. */
        const val MARKER_WIDTH = 3f

        /** Corner radii: two sizes only. A large pane is 14, a small card 10 - one proportion, never a third value. */
        const val RADIUS_PANEL = 14f
        const val RADIUS_CARD = 10f

        /** The top sheen of a pane, at its brightest. */
        val SHEEN = Color4b(0x14FFFFFF)

        /** The pane's rim: a 1px white edge at 20%. */
        val EDGE = Color4b(0x33FFFFFF)

        /** Type on the pane: white, a cool grey for the second level, and a dim grey for labels. */
        val INK = Color4b(0xFFFFFFFF.toInt())
        val INK_SECONDARY = Color4b(0xE6D6DAE2.toInt())

        /** Small labels (a pane's title, a count). Darker than body type, but never below `#AEB6C4`. */
        val INK_MUTED = Color4b(0xCCB4BCCA.toInt())

        /** The single accent of the HUD: the brand blue, used for state that is on. */
        val ACCENT = Color4b(0xFF0A84FF.toInt())

        /** Source resolution of the bundled wordmark, used to keep its aspect when it is laid out. */
        const val TEXTURE_WIDTH = HudLogo.WIDTH
        const val TEXTURE_HEIGHT = HudLogo.HEIGHT

        /**
         * A separation line inside a pane. One pixel at 15%, in every panel: a rule that is visible under one group and
         * invisible under the next is worse than no rule at all.
         */
        val HAIRLINE = Color4b(0x26FFFFFF)

        /** Group rules and category markers share the alpha they are drawn at, so groups weigh the same. */
        const val ACCENT_ALPHA = 0x26
    }

}
