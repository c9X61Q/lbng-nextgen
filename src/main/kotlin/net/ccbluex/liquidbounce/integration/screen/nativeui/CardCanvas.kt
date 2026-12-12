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

import com.mojang.blaze3d.vertex.VertexConsumer
import net.ccbluex.liquidbounce.render.ClientRenderPipelines
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.WorldRenderEnvironment
import net.ccbluex.liquidbounce.render.addVertex
import net.ccbluex.liquidbounce.render.copyPosePooled
import net.ccbluex.liquidbounce.render.drawCustomMesh
import net.ccbluex.liquidbounce.render.drawCustomMeshTextured
import net.ccbluex.liquidbounce.render.drawTriangle
import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.GlassBackdrop
import net.ccbluex.liquidbounce.render.engine.font.WorldTextClip
import net.ccbluex.liquidbounce.render.gui.element.GlassGuiElementRenderState
import net.ccbluex.liquidbounce.render.gui.element.TexQuadGuiElementRenderState
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.getBounds
import net.ccbluex.liquidbounce.render.transformMaxBounds
import net.ccbluex.liquidbounce.utils.render.textureSetup
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.texture.AbstractTexture
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sqrt
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Horizontal placement of a text run on a [CardCanvas]. */
internal enum class CardTextAlign { START, CENTER, END }

/**
 * The surface a category card is painted onto, in card design units.
 *
 * A card is laid out once, in [CardLayout]'s units, and then painted by one of two backends: [GuiCardCanvas] drops the
 * shapes into Minecraft's GUI batch for the flat mode, and [WorldCardCanvas] emits world-space triangles and glyphs for
 * the holographic mode. One layout with two backends is what keeps the world cards sharp at any distance: nothing is
 * rasterised into a texture that could be stretched.
 */
internal interface CardCanvas {

    /**
     * `false` on a world card seen at a glancing angle: long hairlines (header divider, accent glint) are then
     * skipped, because perspective turns them into streaks that reach across neighbouring cards. The material and
     * the text are unaffected.
     */
    var decorativeDetails: Boolean

    /** Height of one line of text at [scale], in design units. */
    fun lineHeight(scale: Float = 1f): Float

    fun textWidth(text: String, scale: Float = 1f): Float

    /** A rectangle shaded from [topColor] to [bottomColor]. */
    fun quad(left: Float, top: Float, right: Float, bottom: Float, topColor: Color4b, bottomColor: Color4b = topColor)

    /**
     * A frosted glass surface. The backend fills the rounded rectangle with the shared blurred scene plus [tint], and
     * the shader adds the specular pool and edge optics - so this one call is the whole material, not an outline.
     *
     * @param density how strongly the tint wins over the blurred backdrop: a main panel sits around 0.55, a floating
     * search field nearer 0.3, which is what keeps the hierarchy instead of one uniform material everywhere.
     */
    fun glass(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        tint: Color4b,
        density: Float = 0.45f,
        body: Float = 0f,
    )

    fun roundedRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        fill: Color4b,
        fillBottom: Color4b = fill,
        outline: Color4b = Color4b.TRANSPARENT,
        outlineWidth: Float = 1f,
    )

    /** Connects [points] (`x0, y0, x1, y1, ...`) with hairlines in [color]. */
    fun polyline(points: FloatArray, color: Color4b)

    /**
     * Draws [texture] to fill the rectangle, cropped to a centred aspect-filling window.
     *
     * A preview of a photograph has to keep its own aspect ratio: stretching a panorama into a square swatch makes
     * every image look wrong, and leaving letterbox bars inside a card wastes the row. Filling and cropping is what
     * every picture grid does.
     */
    fun image(
        texture: AbstractTexture,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        tint: Color4b = Color4b.WHITE,
    )

    /**
     * Draws [text] with its top-left (or top-centre / top-right) at [x]/[y].
     *
     * @param maxWidth truncates with an ellipsis instead of overflowing the card.
     */
    fun text(
        text: String,
        x: Float,
        y: Float,
        color: Color4b,
        scale: Float = 1f,
        maxWidth: Float = Float.MAX_VALUE,
        align: CardTextAlign = CardTextAlign.START,
    )

    /** Draws [text] with each glyph coloured from the [stops] ramp along its width. */
    fun gradientText(
        text: String,
        x: Float,
        y: Float,
        stops: Array<Color4b>,
        scale: Float = 1f,
        maxWidth: Float = Float.MAX_VALUE,
    )

    /** Runs [block] with drawing restricted to the rectangle. */
    fun clip(left: Float, top: Float, right: Float, bottom: Float, block: () -> Unit)

    /** The longest prefix of [text] that fits [maxWidth], with an ellipsis when it had to be cut. */
    fun fit(text: String, scale: Float, maxWidth: Float): String {
        if (text.isEmpty() || maxWidth == Float.MAX_VALUE || textWidth(text, scale) <= maxWidth) return text
        if (maxWidth <= textWidth("…", scale)) return "…"
        var low = 0
        var high = text.length
        while (low < high) {
            val middle = (low + high + 1) / 2
            if (textWidth(text.substring(0, middle) + "…", scale) <= maxWidth) low = middle else high = middle - 1
        }
        return text.substring(0, low) + "…"
    }
}

/**
 * Paints a card into Minecraft's GUI batch, the way every other native screen does.
 */
internal class GuiCardCanvas(
    private val graphics: GuiGraphicsExtractor,
    private val renderer: NativeGuiRenderer,
) : CardCanvas {

    override var decorativeDetails: Boolean = true

    override fun lineHeight(scale: Float): Float = renderer.textHeight(scale)

    override fun textWidth(text: String, scale: Float): Float = renderer.textWidth(text, scale)

    override fun quad(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        topColor: Color4b,
        bottomColor: Color4b,
    ) {
        if (topColor.isTransparent && bottomColor.isTransparent) return
        graphics.quad(left, top, right, bottom, topColor, bottomColor)
    }

    override fun glass(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        tint: Color4b,
        density: Float,
        body: Float,
    ) {
        if (tint.isTransparent || !GlassBackdrop.isReady) return
        graphics.guiRenderState.addGuiElement(
            GlassGuiElementRenderState(
                left, top, right, bottom, radius, tint.argb, density, body,
                graphics.copyPosePooled(), graphics.scissorStack.peek(),
                graphics.getBounds(left, top, right, bottom),
            ),
        )
    }

    override fun roundedRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        fill: Color4b,
        fillBottom: Color4b,
        outline: Color4b,
        outlineWidth: Float,
    ) {
        graphics.drawRoundedRect(left, top, right, bottom, radius, fill,
            fillBottomColor = fillBottom, outlineColor = outline, outlineWidth = outlineWidth)
    }

    override fun polyline(points: FloatArray, color: Color4b) {
        if (points.size < 4 || color.isTransparent) return
        var index = 0
        while (index + 3 < points.size) {
            val x0 = points[index]
            val y0 = points[index + 1]
            val x1 = points[index + 2]
            val y1 = points[index + 3]
            val dx = x1 - x0
            val dy = y1 - y0
            val length = sqrt(dx * dx + dy * dy)
            if (length > 0.0001f) {
                val nx = -dy / length * 0.55f
                val ny = dx / length * 0.55f
                graphics.drawTriangle(x0 + nx, y0 + ny, x1 + nx, y1 + ny,
                    x1 - nx, y1 - ny, fillColor = color, cull = false)
                graphics.drawTriangle(x0 + nx, y0 + ny, x1 - nx, y1 - ny,
                    x0 - nx, y0 - ny, fillColor = color, cull = false)
            }
            index += 2
        }
    }

    override fun image(
        texture: AbstractTexture,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        tint: Color4b,
    ) {
        val source = texture.texture ?: return
        val sourceWidth = source.getWidth(0).toFloat()
        val sourceHeight = source.getHeight(0).toFloat()
        if (sourceWidth <= 0f || sourceHeight <= 0f || tint.isTransparent) return

        val width = right - left
        val height = bottom - top
        if (width <= 0f || height <= 0f) return

        // Centre-crop: the shorter axis of the target decides the visible window of the source.
        val targetAspect = width / height
        val sourceAspect = sourceWidth / sourceHeight
        val uSpan = if (sourceAspect > targetAspect) targetAspect / sourceAspect else 1f
        val vSpan = if (sourceAspect > targetAspect) 1f else sourceAspect / targetAspect
        val u0 = (1f - uSpan) / 2f
        val v0 = (1f - vSpan) / 2f

        graphics.guiRenderState.addGuiElement(
            TexQuadGuiElementRenderState(
                left, top, right, bottom,
                u0, v0, u0 + uSpan, v0 + vSpan, tint.argb,
                ClientRenderPipelines.GUI.SmoothTexture, texture.textureSetup,
                graphics.copyPosePooled(), graphics.scissorStack.peek(),
                graphics.getBounds(left, top, right, bottom),
            ),
        )
    }

    override fun text(
        text: String,
        x: Float,
        y: Float,
        color: Color4b,
        scale: Float,
        maxWidth: Float,
        align: CardTextAlign,
    ) {
        if (text.isEmpty() || color.isTransparent) return
        val shown = fit(text, scale, maxWidth)
        renderer.text(graphics, shown, alignedX(shown, x, scale, maxWidth, align), y, color, scale)
    }

    override fun gradientText(
        text: String,
        x: Float,
        y: Float,
        stops: Array<Color4b>,
        scale: Float,
        maxWidth: Float,
    ) {
        if (text.isEmpty() || stops.isEmpty()) return
        val shown = fit(text, scale, maxWidth)
        val width = textWidth(shown, scale)
        if (width <= 0f) return
        val lineHeight = lineHeight(scale)
        for (band in 0 until GRADIENT_BANDS) {
            val color = stops[(band.toFloat() / (GRADIENT_BANDS - 1) * (stops.size - 1)).toInt()]
            val start = x + width * band / GRADIENT_BANDS
            val end = x + width * (band + 1) / GRADIENT_BANDS
            // A glyph may draw a pixel or two outside its nominal line; the band has to allow for that.
            graphics.scissorStack.withPush(graphics.getBounds(start, y - 2f, end, y + lineHeight + 2f)) {
                renderer.text(graphics, shown, x, y, color, scale)
            }
        }
    }

    override fun clip(left: Float, top: Float, right: Float, bottom: Float, block: () -> Unit) {
        val x0 = floor(left).toInt()
        val y0 = floor(top).toInt()
        val x1 = ceil(right).toInt()
        val y1 = ceil(bottom).toInt()
        // A vanished rectangle would intersect the parent scissor down to nothing, and the renderer throws on an empty
        // scissor rather than skipping the draw. Such a clip can only mean "nothing here is visible", so the block is
        // skipped instead of pushed.
        if (x1 <= x0 || y1 <= y0) return
        // The rectangle is resolved here, through the same pose, rather than handed to `enableScissor`: vanilla pushes
        // it through `ScreenRectangle.transformAxisAligned`, whose rounding can turn a one-pixel band into a zero-width
        // one - and the frontend render pass throws on a zero dimension instead of skipping the draw. Pushing the
        // rectangle this code has already validated keeps the two roundings from disagreeing.
        val rect = graphics.pose().transformMaxBounds(x0.toFloat(), y0.toFloat(), x1.toFloat(), y1.toFloat())
        val parent = graphics.scissorStack.peek()
        val scissor = parent?.intersection(rect) ?: rect
        // A card can be scrolled until only a sliver of it is on screen; its own viewport clip then has no area left
        // inside the scissor that already bounds it. Nothing in the block can be visible in that case either.
        if (scissor.width <= 0 || scissor.height <= 0) return
        graphics.scissorStack.push(scissor)
        try {
            block()
        } finally {
            graphics.scissorStack.pop()
        }
    }

    private fun alignedX(text: String, x: Float, scale: Float, maxWidth: Float, align: CardTextAlign): Float =
        when (align) {
            CardTextAlign.START -> x
            CardTextAlign.CENTER -> x - textWidth(fit(text, scale, maxWidth), scale) / 2f
            CardTextAlign.END -> x - textWidth(fit(text, scale, maxWidth), scale)
        }
}

/**
 * Paints a card straight into the world, in card design units.
 *
 * The caller supplies the pose: it is already at the card's centre, turned to face the player, scaled to blocks and
 * flipped so Y points down. Every coordinate here is therefore a design unit, and the card grows and shrinks with
 * distance as ordinary perspective - there is no resolution to run out of, so a card fills the screen without a single
 * stretched texel.
 *
 * Solid geometry is accumulated and submitted as one mesh per card; only the glyphs go through the font renderer, which
 * is the same path the world nametags use.
 */
@Suppress("TooManyFunctions")
internal class WorldCardCanvas(
    private val environment: WorldRenderEnvironment,
    private val textMeasurements: TextMeasurementCache,
) : CardCanvas {

    override var decorativeDetails: Boolean = true

    /** `x, y` pairs and colors of the card's solid geometry, reused between cards. */
    private var positions = FloatArray(DEFAULT_VERTEX_CAPACITY * 2)
    private var colors = IntArray(DEFAULT_VERTEX_CAPACITY)
    private var vertexCount = 0

    /**
     * Text runs, deferred until the geometry has been submitted.
     *
     * The font renderer submits its own mesh the moment it is called, so drawing a label while the glass behind it is
     * still only accumulated would put the label *under* the pane. Runs are therefore queued and drawn after [flush].
     */
    private val textRuns = ArrayList<TextRun>()

    /**
     * Pictures, deferred like the text.
     *
     * A world card cannot blit through the GUI batch: its geometry is submitted as world triangles, and an image is
     * just one more textured quad on the same card plane. Keeping them in their own list means the picture is drawn
     * with the card's own pose after the material, so it is never covered by the pane it sits on.
     */
    private val imageRuns = ArrayList<ImageRun>()

    /** Scratch for one rounded perimeter; every arc writes into it before the triangles are emitted. */
    private val perimeter = FloatArray((CORNER_SEGMENTS + 1) * 8)

    /** Active clip rectangle `left, top, right, bottom` in design units, or `null` when nothing is clipped. */
    private var clipRect: FloatArray? = null

    /** Polygon buffers used while cutting one triangle against [clipRect]; reused, never allocated per vertex. */
    private val polyX = FloatArray(CLIP_CAPACITY)
    private val polyY = FloatArray(CLIP_CAPACITY)
    private val polyC = IntArray(CLIP_CAPACITY)
    private val outX = FloatArray(CLIP_CAPACITY)
    private val outY = FloatArray(CLIP_CAPACITY)
    private val outC = IntArray(CLIP_CAPACITY)

    /** Glyph advances, keyed by codepoint and scale: a card is repainted every frame, so each is measured once. */
    private val advances = HashMap<Long, Float>()

    override fun lineHeight(scale: Float): Float {
        val font = FontManager.FONT_RENDERER
        return font.height * font.scaleToVanillaFont * scale
    }

    override fun textWidth(text: String, scale: Float): Float = textMeasurements.width(text, scale)

    override fun quad(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        topColor: Color4b,
        bottomColor: Color4b,
    ) {
        if ((topColor.isTransparent && bottomColor.isTransparent) || culled(top, bottom)) return
        triangle(left, top, topColor, left, bottom, bottomColor, right, bottom, bottomColor)
        triangle(left, top, topColor, right, bottom, bottomColor, right, top, topColor)
    }

    override fun image(
        texture: AbstractTexture,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        tint: Color4b,
    ) {
        if (culled(top, bottom) || tint.isTransparent) return
        imageRuns.add(ImageRun(texture, left, top, right, bottom, tint))
    }

    override fun glass(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        tint: Color4b,
        density: Float,
        body: Float,
    ) {
        val width = right - left
        val height = bottom - top
        if (tint.isTransparent || width <= 0f || height <= 0f || culled(top, bottom) || !GlassBackdrop.isReady) return
        val corner = radius.coerceIn(0f, min(width, height) / 2f)
        val encodedWidth = width.toInt().coerceIn(1, 32767)
        val encodedHeight = height.toInt().coerceIn(1, 32767)
        val encodedRadius = corner.toInt().coerceIn(0, 32767)
        val encodedDensity = density.coerceIn(0f, 1f)
        val encodedBody = Math.round(body.coerceIn(0f, 1f) * 100f)
        // World glass is depth-tested against the level just like the card's overlays and glyphs. The flat GUI keeps
        // the screen-space pipeline, which must not sample or write the world's depth buffer.
        environment.drawCustomMeshTextured(
            GlassBackdrop.worldTexture(),
            pipeline = ClientRenderPipelines.FrostedGlassWorld,
        ) { pose ->
            addVertex(pose, left, top, 0f).setUv(0f, 0f).setColor(tint.argb)
                .setUv1(encodedWidth, encodedHeight).setUv2(encodedRadius, encodedBody).setLineWidth(encodedDensity)
            addVertex(pose, left, bottom, 0f).setUv(0f, 1f).setColor(tint.argb)
                .setUv1(encodedWidth, encodedHeight).setUv2(encodedRadius, encodedBody).setLineWidth(encodedDensity)
            addVertex(pose, right, bottom, 0f).setUv(1f, 1f).setColor(tint.argb)
                .setUv1(encodedWidth, encodedHeight).setUv2(encodedRadius, encodedBody).setLineWidth(encodedDensity)
            addVertex(pose, right, top, 0f).setUv(1f, 0f).setColor(tint.argb)
                .setUv1(encodedWidth, encodedHeight).setUv2(encodedRadius, encodedBody).setLineWidth(encodedDensity)
        }
    }

    override fun roundedRect(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        fill: Color4b,
        fillBottom: Color4b,
        outline: Color4b,
        outlineWidth: Float,
    ) {
        val width = right - left
        val height = bottom - top
        if (width <= 0f || height <= 0f || culled(top, bottom)) return
        val corner = radius.coerceIn(0f, min(width, height) / 2f)
        if (!fill.isTransparent || !fillBottom.isTransparent) {
            fillRounded(left, top, right, bottom, corner, fill, fillBottom)
        }
        if (!outline.isTransparent && outlineWidth > 0f) {
            strokeRounded(left, top, right, bottom, corner, outline, outlineWidth)
        }
    }

    private fun fillRounded(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        corner: Float,
        fill: Color4b,
        fillBottom: Color4b,
    ) {
        val perimeter = roundedPath(left, top, right, bottom, corner)
        val centreX = (left + right) / 2f
        val centreY = (top + bottom) / 2f
        val centreColor = shade(fill, fillBottom, top, bottom, centreY)
        val count = perimeter.size / 2
        for (index in 0 until count) {
            val next = (index + 1) % count
            val x0 = perimeter[index * 2]
            val y0 = perimeter[index * 2 + 1]
            val x1 = perimeter[next * 2]
            val y1 = perimeter[next * 2 + 1]
            triangle(
                centreX, centreY, centreColor,
                x0, y0, shade(fill, fillBottom, top, bottom, y0),
                x1, y1, shade(fill, fillBottom, top, bottom, y1),
            )
        }
    }

    private fun strokeRounded(
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        corner: Float,
        color: Color4b,
        width: Float,
    ) {
        val outer = roundedPath(left, top, right, bottom, corner).copyOf()
        val insetCorner = (corner - width).coerceAtLeast(0f)
        val inner = roundedPath(left + width, top + width, right - width, bottom - width, insetCorner)
        if (inner.size != outer.size) return
        val count = outer.size / 2
        for (index in 0 until count) {
            val next = (index + 1) % count
            triangle(
                outer[index * 2], outer[index * 2 + 1], color,
                inner[index * 2], inner[index * 2 + 1], color,
                inner[next * 2], inner[next * 2 + 1], color,
            )
            triangle(
                outer[index * 2], outer[index * 2 + 1], color,
                inner[next * 2], inner[next * 2 + 1], color,
                outer[next * 2], outer[next * 2 + 1], color,
            )
        }
    }

    /**
     * Draws hairline segments as thin quads.
     *
     * A line pipeline would be one buffer shared by every card in the frame, so a segment of one card can end up
     * paired with a segment of another; quads keep each hairline in its own card's geometry and stay one pixel wide
     * however the card is scaled.
     */
    override fun polyline(points: FloatArray, color: Color4b) {
        if (points.size < 4 || color.isTransparent) return
        var index = 0
        while (index + 3 < points.size) {
            segment(points[index], points[index + 1], points[index + 2], points[index + 3], color, HAIRLINE)
            index += 2
        }
    }

    private fun segment(x0: Float, y0: Float, x1: Float, y1: Float, color: Color4b, width: Float) {
        val dx = x1 - x0
        val dy = y1 - y0
        val length = sqrt(dx * dx + dy * dy)
        if (length < 1.0E-4f) return
        val half = width / 2f
        // Perpendicular offset of the quad around the segment's centre line.
        val nx = -dy / length * half
        val ny = dx / length * half
        triangle(
            x0 + nx, y0 + ny, color,
            x1 + nx, y1 + ny, color,
            x1 - nx, y1 - ny, color,
        )
        triangle(
            x0 + nx, y0 + ny, color,
            x1 - nx, y1 - ny, color,
            x0 - nx, y0 - ny, color,
        )
    }

    override fun text(
        text: String,
        x: Float,
        y: Float,
        color: Color4b,
        scale: Float,
        maxWidth: Float,
        align: CardTextAlign,
    ) {
        if (text.isEmpty() || color.isTransparent || culled(y, y + lineHeight(scale))) return
        val shown = fit(text, scale, maxWidth)
        val left = when (align) {
            CardTextAlign.START -> x
            CardTextAlign.CENTER -> x - textWidth(shown, scale) / 2f
            CardTextAlign.END -> x - textWidth(shown, scale)
        }
        textRuns.add(TextRun(shown, left, y, color, scale))
    }

    override fun gradientText(
        text: String,
        x: Float,
        y: Float,
        stops: Array<Color4b>,
        scale: Float,
        maxWidth: Float,
    ) {
        if (text.isEmpty() || stops.isEmpty() || culled(y, y + lineHeight(scale))) return
        val shown = fit(text, scale, maxWidth)
        val font = FontManager.FONT_RENDERER
        val fontScale = font.scaleToVanillaFont * scale
        var cursor = x
        shown.forEachIndexed { index, character ->
            val t = if (shown.length <= 1) 0f else index.toFloat() / (shown.length - 1)
            textRuns.add(TextRun(character.toString(), cursor, y, sampleStops(stops, t), scale))
            cursor += advanceOf(character, fontScale)
        }
    }

    /**
     * A world card is real geometry, so there is no scissor rectangle to set; the primitives are cut against [block]'s
     * rectangle instead. A row that straddles the edge is therefore drawn in part rather than dropped whole, which is
     * what keeps lists and overflowing content inside their card.
     */
    override fun clip(left: Float, top: Float, right: Float, bottom: Float, block: () -> Unit) {
        val previous = clipRect
        clipRect = floatArrayOf(left, top, right, bottom)
        try {
            block()
        } finally {
            clipRect = previous
        }
    }

    private fun culled(top: Float, bottom: Float): Boolean {
        val rect = clipRect ?: return false
        return bottom < rect[1] || top > rect[3]
    }

    private fun drawRun(text: String, x: Float, y: Float, color: Color4b, scale: Float) {
        if (text.isEmpty() || color.isTransparent) return
        val font = FontManager.FONT_RENDERER
        val activeClip = clipRect
        if (activeClip != null &&
            (y > activeClip[3] || y + lineHeight(scale) < activeClip[1] || x > activeClip[2])
        ) {
            return
        }
        // A holographic card hangs over grass and stone, and the scene behind it is not dimmed the way a screen is.
        // A shadow is what keeps white type legible against a bright wall without making the pane opaque, and it reads
        // as depth rather than as a second copy of the letters.
        if (color.a > SHADOW_MIN_ALPHA) {
            with(environment) {
                font.worldClip = activeClip?.let {
                    WorldTextClip(it[0], it[1], it[2], it[3])
                }
                try {
                    font.draw(text.asPlainText()) {
                        this.x = x + SHADOW_OFFSET
                        this.y = y + SHADOW_OFFSET
                        this.z = WORLD_SHADOW_Z
                        this.color = Color4b(0, 0, 0, (color.a * SHADOW_STRENGTH).toInt().coerceIn(0, 255))
                        this.scale = font.scaleToVanillaFont * scale
                        // A world card is an object in the scene: blocks in front of it must hide it.
                        this.depthTest = true
                    }
                } finally {
                    font.worldClip = null
                }
            }
        }
        with(environment) {
            font.worldClip = activeClip?.let { WorldTextClip(it[0], it[1], it[2], it[3]) }
            try {
                font.draw(text.asPlainText()) {
                    this.x = x
                    this.y = y
                    this.z = WORLD_TEXT_Z
                    this.color = color
                    this.scale = font.scaleToVanillaFont * scale
                    this.depthTest = true
                }
            } finally {
                font.worldClip = null
            }
        }
    }

    private fun advanceOf(character: Char, fontScale: Float): Float {
        val key = (character.code.toLong() shl 32) or (fontScale.toRawBits().toLong() and 0xFFFFFFFFL)
        advances[key]?.let { return it }
        val width = FontManager.FONT_RENDERER.getStringWidth(character.toString().asPlainText(), fontScale)
        if (advances.size < ADVANCE_CACHE_LIMIT) advances[key] = width
        return width
    }

    private fun triangle(
        ax: Float,
        ay: Float,
        aColor: Color4b,
        bx: Float,
        by: Float,
        bColor: Color4b,
        cx: Float,
        cy: Float,
        cColor: Color4b,
    ) {
        val rect = clipRect
        if (rect == null) {
            emitTriangle(ax, ay, aColor.argb, bx, by, bColor.argb, cx, cy, cColor.argb)
            return
        }
        // Cut the triangle against the clip rectangle, then re-triangulate what is left. Clipping the vertices instead
        // of dropping the primitive is what keeps a row that straddles the viewport edge partly drawn.
        polyX[0] = ax; polyY[0] = ay; polyC[0] = aColor.argb
        polyX[1] = bx; polyY[1] = by; polyC[1] = bColor.argb
        polyX[2] = cx; polyY[2] = cy; polyC[2] = cColor.argb
        var count = 3
        count = clipAgainst(count, AXIS_RIGHT, rect[2])
        count = clipAgainst(count, AXIS_LEFT, rect[0])
        count = clipAgainst(count, AXIS_BOTTOM, rect[3])
        count = clipAgainst(count, AXIS_TOP, rect[1])
        for (index in 1 until count - 1) {
            emitTriangle(
                polyX[0], polyY[0], polyC[0],
                polyX[index], polyY[index], polyC[index],
                polyX[index + 1], polyY[index + 1], polyC[index + 1],
            )
        }
    }

    /**
     * One Sutherland-Hodgman pass over the current polygon against a single edge, returning the new vertex count.
     *
     * Colours are interpolated along a cut so a gradient keeps its ramp instead of jumping at the seam.
     */
    private fun clipAgainst(count: Int, axis: Int, limit: Float): Int {
        if (count == 0) return 0
        var out = 0
        var previous = count - 1
        for (index in 0 until count) {
            val currentInside = insideEdge(index, axis, limit)
            val previousInside = insideEdge(previous, axis, limit)
            if (currentInside != previousInside) {
                out = addCut(previous, index, axis, limit, out)
            }
            if (currentInside) {
                outX[out] = polyX[index]
                outY[out] = polyY[index]
                outC[out] = polyC[index]
                out++
            }
            previous = index
        }
        outX.copyInto(polyX, 0, 0, out)
        outY.copyInto(polyY, 0, 0, out)
        outC.copyInto(polyC, 0, 0, out)
        return out
    }

    private fun insideEdge(index: Int, axis: Int, limit: Float): Boolean = when (axis) {
        AXIS_LEFT -> polyX[index] >= limit
        AXIS_RIGHT -> polyX[index] <= limit
        AXIS_TOP -> polyY[index] >= limit
        else -> polyY[index] <= limit
    }

    private fun addCut(from: Int, to: Int, axis: Int, limit: Float, out: Int): Int {
        val horizontal = axis == AXIS_LEFT || axis == AXIS_RIGHT
        val fromValue = if (horizontal) polyX[from] else polyY[from]
        val toValue = if (horizontal) polyX[to] else polyY[to]
        val span = toValue - fromValue
        val t = if (abs(span) < 1.0E-6f) 0f else ((limit - fromValue) / span).coerceIn(0f, 1f)
        outX[out] = polyX[from] + (polyX[to] - polyX[from]) * t
        outY[out] = polyY[from] + (polyY[to] - polyY[from]) * t
        outC[out] = mixArgb(polyC[from], polyC[to], t)
        return out + 1
    }

    private fun emitTriangle(
        ax: Float,
        ay: Float,
        aColor: Int,
        bx: Float,
        by: Float,
        bColor: Int,
        cx: Float,
        cy: Float,
        cColor: Int,
    ) {
        // A clipped sliver collapses to a line; submitting it would only cost vertices.
        if (abs((bx - ax) * (cy - ay) - (by - ay) * (cx - ax)) < MIN_TRIANGLE_AREA) return
        val index = vertexCount
        if (index + 3 > colors.size) {
            colors = colors.copyOf(colors.size * 2)
            positions = positions.copyOf(positions.size * 2)
        }
        positions[index * 2] = ax
        positions[index * 2 + 1] = ay
        colors[index] = aColor
        positions[index * 2 + 2] = bx
        positions[index * 2 + 3] = by
        colors[index + 1] = bColor
        positions[index * 2 + 4] = cx
        positions[index * 2 + 5] = cy
        colors[index + 2] = cColor
        vertexCount = index + 3
    }

    private fun mixArgb(from: Int, to: Int, t: Float): Int {
        if (from == to) return from
        val inverse = 1f - t
        val a = ((from ushr 24 and 0xFF) * inverse + (to ushr 24 and 0xFF) * t).toInt().coerceIn(0, 255)
        val r = ((from ushr 16 and 0xFF) * inverse + (to ushr 16 and 0xFF) * t).toInt().coerceIn(0, 255)
        val g = ((from ushr 8 and 0xFF) * inverse + (to ushr 8 and 0xFF) * t).toInt().coerceIn(0, 255)
        val b = ((from and 0xFF) * inverse + (to and 0xFF) * t).toInt().coerceIn(0, 255)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Submits the accumulated geometry, then the text that was queued while painting.
     *
     * Solid geometry goes out as one triangle mesh and every label follows it, so the material can never paint over
     * its own text. Both buffers are reused by the next card.
     */
    fun flush() {
        if (vertexCount > 0) {
            val positions = this.positions
            val colors = this.colors
            val count = vertexCount
            // Depth tested: the card is geometry in the scene, so a block between the player and the pane occludes it
            // exactly as it occludes everything else. The glass shader keeps its own blending.
            environment.drawCustomMesh(
                ClientRenderPipelines.triangles(noDepthTest = false),
                drawer = { pose ->
                    var index = 0
                    while (index < count) {
                        addVertex(pose, positions[index * 2], positions[index * 2 + 1], 0f)
                            .setColor(colors[index])
                        index++
                    }
                },
            )
            vertexCount = 0
        }
        imageRuns.forEach { drawImage(it) }
        imageRuns.clear()
        textRuns.forEach { drawRun(it.text, it.x, it.y, it.color, it.scale) }
        textRuns.clear()
    }

    /**
     * One picture as a textured quad on the card plane.
     *
     * Centre-cropped exactly like the GUI backend, so the two modes show the same window of the same photograph.
     */
    private fun drawImage(run: ImageRun) {
        val source = run.texture.texture ?: return
        val sourceWidth = source.getWidth(0).toFloat()
        val sourceHeight = source.getHeight(0).toFloat()
        if (sourceWidth <= 0f || sourceHeight <= 0f) return

        val width = run.right - run.left
        val height = run.bottom - run.top
        if (width <= 0f || height <= 0f) return

        val targetAspect = width / height
        val sourceAspect = sourceWidth / sourceHeight
        val uSpan = if (sourceAspect > targetAspect) targetAspect / sourceAspect else 1f
        val vSpan = if (sourceAspect > targetAspect) 1f else sourceAspect / targetAspect
        val u0 = (1f - uSpan) / 2f
        val v0 = (1f - vSpan) / 2f

        environment.drawCustomMeshTextured(run.texture) { pose ->
            addVertex(pose, run.left, run.top, 0f).setUv(u0, v0).setColor(run.tint.argb)
            addVertex(pose, run.left, run.bottom, 0f).setUv(u0, v0 + vSpan).setColor(run.tint.argb)
            addVertex(pose, run.right, run.bottom, 0f).setUv(u0 + uSpan, v0 + vSpan).setColor(run.tint.argb)
            addVertex(pose, run.right, run.top, 0f).setUv(u0 + uSpan, v0).setColor(run.tint.argb)
        }
    }

    private class TextRun(val text: String, val x: Float, val y: Float, val color: Color4b, val scale: Float)

    private class ImageRun(
        val texture: AbstractTexture,
        val left: Float,
        val top: Float,
        val right: Float,
        val bottom: Float,
        val tint: Color4b,
    )

    private fun shade(fill: Color4b, fillBottom: Color4b, top: Float, bottom: Float, y: Float): Color4b {
        if (fill == fillBottom || bottom <= top) return fill
        return fill.interpolateTo(fillBottom, ((y - top) / (bottom - top)).coerceIn(0f, 1f))
    }

    private fun sampleStops(stops: Array<Color4b>, t: Float): Color4b {
        if (stops.size == 1) return stops[0]
        val position = t.coerceIn(0f, 1f) * (stops.size - 1)
        val index = position.toInt().coerceAtMost(stops.size - 2)
        return stops[index].interpolateTo(stops[index + 1], position - index)
    }

    private fun roundedPath(left: Float, top: Float, right: Float, bottom: Float, corner: Float): FloatArray {
        var index = 0
        fun arc(centreX: Float, centreY: Float, from: Float, to: Float) {
            for (step in 0..CORNER_SEGMENTS) {
                val angle = from + (to - from) * step / CORNER_SEGMENTS
                perimeter[index++] = centreX + cos(angle) * corner
                perimeter[index++] = centreY + sin(angle) * corner
            }
        }
        arc(left + corner, top + corner, PI, PI * 1.5f)
        arc(right - corner, top + corner, PI * 1.5f, PI * 2f)
        arc(right - corner, bottom - corner, 0f, PI * 0.5f)
        arc(left + corner, bottom - corner, PI * 0.5f, PI)
        return perimeter
    }

    private companion object {
        /** Points per rounded corner; eight is smooth at any distance a player can stand at. */
        const val CORNER_SEGMENTS = 8

        const val ADVANCE_CACHE_LIMIT = 4096
        const val DEFAULT_VERTEX_CAPACITY = 6144

        /** Width of a drawn hairline, in design units. */
        const val HAIRLINE = 1.1f

        /** Vertices a triangle can have after being cut by four edges; a triangle has at most seven. */
        const val CLIP_CAPACITY = 12

        /** Below this area a clipped triangle has collapsed and is dropped instead of submitted. */
        const val MIN_TRIANGLE_AREA = 1.0E-4f

        const val AXIS_LEFT = 0
        const val AXIS_TOP = 1
        const val AXIS_RIGHT = 2
        const val AXIS_BOTTOM = 3

    }
}

/**
 * World glyph layers sit slightly in front of the glass in design units. The font renderer's own 0.001-unit bias is
 * below the depth buffer's precision at the far side of a row of cards, which made distant labels z-fight and vanish.
 * These offsets are still only a fraction of a millimetre after conversion to blocks, so real blocks keep occluding
 * the whole card.
 */
private const val WORLD_SHADOW_Z = 0.04f
private const val WORLD_TEXT_Z = 0.08f

/** Offset of a text shadow, in design units, and how strongly it multiplies the glyph alpha. */
private const val SHADOW_OFFSET = 1.1f
private const val SHADOW_STRENGTH = 0.72f

/** Below this alpha a shadow would only smear the glyph, so it is skipped. */
private const val SHADOW_MIN_ALPHA = 40

/** Bands the flat-mode gradient text is split into; the world canvas colours glyphs directly instead. */
private const val GRADIENT_BANDS = 12

private const val PI = Math.PI.toFloat()

/** A flat-shaded quad on the GUI layer, shaded from [topColor] to [bottomColor]. */
internal fun GuiGraphicsExtractor.quad(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    topColor: Color4b,
    bottomColor: Color4b,
) {
    if (topColor == bottomColor) {
        drawQuad(left, top, right, bottom, topColor)
        return
    }
    // Two stacked halves carry the short vertical ramps a card uses without a per-quad vertex buffer.
    val middle = (top + bottom) / 2f
    drawQuad(left, top, right, middle, topColor)
    drawQuad(left, middle, right, bottom, topColor.interpolateTo(bottomColor, 0.5f))
}
