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

import net.ccbluex.liquidbounce.render.engine.type.Color4b
import kotlin.math.abs

/**
 * The material tokens of the Liquid Glass system.
 *
 * Every value here describes a *layer* of one optical material rather than a decoration, and every surface in the
 * interface is built from the same layers in the same order:
 *
 * 1. [field] - the ambient light a floating surface sheds on what is behind it, which is what makes it read as an
 *    object above the content instead of a printed rectangle.
 * 2. [bodyTop] to [bodyBottom] - the glass itself: a near-clear pane that thins out toward the bottom.
 * 3. [absorb] just outside [refract] - the two rim layers. Real glass has both: a dark, faint absorption where the
 *    edge turns away from the viewer, and a bright refraction line where light passes through the thickness. Drawing
 *    only one of them is what makes simulated glass look like a sticker: a single white outline vanishes on a bright
 *    background, a single dark outline vanishes on a dark one.
 * 4. [specular] - the soft light pooling on the upper curve.
 * 5. [reflected] - the much weaker bounce along the bottom edge, from whatever the surface stands on.
 *
 * The palette is neutral by construction. Colour comes from the content underneath and from one accent per
 * category, never from a gradient baked into the material.
 */
internal data class LiquidGlassTokens(
    /** Base colour of the frosted body; its alpha is how opaque the pane is over the *sharp* scene. */
    val glassTint: Color4b,
    val bodyTop: Color4b,
    val bodyBottom: Color4b,
    val absorb: Color4b,
    val refract: Color4b,
    val refractStrong: Color4b,
    val specular: Color4b,
    val reflected: Color4b,
    val field: Color4b,
    val text: Color4b,
    val textSecondary: Color4b,
    val textMuted: Color4b,
    val selection: Color4b,
    val selectionEdge: Color4b,
)

/**
 * Liquid Glass, built on the shared blurred scene.
 *
 * A surface is a single [CardCanvas.glass] quad: the shader samples the backdrop that [GlassBackdrop] frosted once per
 * frame, mixes in the material's tint and adds the specular pool and the refractive rim. The layered geometry that
 * used to fake all of this is gone - no stacked outlines, no sheen rectangles - so a panel is one draw, has no line
 * work to alias, and reads as a solid optical material over grass, stone and sky alike.
 *
 * Small controls (selections, toggles, rails) still use the token colours below as plain geometry; they sit *on* the
 * glass and never need a backdrop of their own.
 */
internal object LiquidGlass {

    /**
     * Light glass, the default: a clear, cool-neutral pane meant to be read over a lit scene.
     *
     * A light material over a dark scene cannot rely on its body for contrast, which is exactly why the rim carries
     * two layers here - the absorption line gives the edge to the eye when the pane itself is nearly invisible.
     */
    val Light = LiquidGlassTokens(
        glassTint = Color4b(0xDCEAF1F8.toInt()),
        bodyTop = Color4b(0x2BFFFFFF.toInt()),
        bodyBottom = Color4b(0x0BFFFFFF.toInt()),
        absorb = Color4b(0x24000000),
        refract = Color4b(0x7DFFFFFF.toInt()),
        refractStrong = Color4b(0xB3FFFFFF.toInt()),
        specular = Color4b(0x26FFFFFF),
        reflected = Color4b(0x14FFFFFF),
        field = Color4b(0x16FFFFFF),
        text = Color4b(0xFFFFFFFF.toInt()),
        textSecondary = Color4b(0xD9FFFFFF.toInt()),
        textMuted = Color4b(0x99FFFFFF.toInt()),
        selection = Color4b(0x38FFFFFF),
        selectionEdge = Color4b(0x8CFFFFFF.toInt()),
    )

    /**
     * Frosted glass: the material a surface uses when it cannot blur what is behind it.
     *
     * A pane over the game world has no backdrop filter to lean on - the scene is right there, in focus, at full
     * contrast. A near-clear body over grass and stone therefore reads as nothing but its own outline. This variant
     * gives the body enough density to be a surface, and a faint dark base so white type keeps its contrast on a bright
     * wall as well as on a dark one. It is still glass: the rim layers and the specular pool are unchanged.
     */
    val Frosted = LiquidGlassTokens(
        glassTint = Color4b(0xDEE9F1F9.toInt()),
        bodyTop = Color4b(0x6E12161C),
        bodyBottom = Color4b(0x4A10151B),
        absorb = Color4b(0x59000000),
        refract = Color4b(0x8CFFFFFF.toInt()),
        refractStrong = Color4b(0xCCFFFFFF.toInt()),
        specular = Color4b(0x2EFFFFFF),
        reflected = Color4b(0x14FFFFFF),
        field = Color4b(0x26000000),
        text = Color4b(0xFFFFFFFF.toInt()),
        textSecondary = Color4b(0xE6F2F5FA.toInt()),
        textMuted = Color4b(0xA6C2C8D2.toInt()),
        selection = Color4b(0x33FFFFFF),
        selectionEdge = Color4b(0x8CFFFFFF.toInt()),
    )

    /**
     * Dark glass: the same material in a dim room, where the body has to carry the contrast instead of the rim.
     */
    val Dark = LiquidGlassTokens(
        glassTint = Color4b(0xDDE4ECF4.toInt()),
        bodyTop = Color4b(0x38101418),
        bodyBottom = Color4b(0x140A0C0F),
        absorb = Color4b(0x40000000),
        refract = Color4b(0x3DFFFFFF),
        refractStrong = Color4b(0x66FFFFFF),
        specular = Color4b(0x1FFFFFFF),
        reflected = Color4b(0x0FFFFFFF),
        field = Color4b(0x22000000),
        text = Color4b(0xFFF5F6F8.toInt()),
        textSecondary = Color4b(0xCCE6E9EF.toInt()),
        textMuted = Color4b(0x8AA8AEB8.toInt()),
        selection = Color4b(0x2EFFFFFF),
        selectionEdge = Color4b(0x59FFFFFF),
    )

    /**
     * The material a window over the game uses.
     *
     * A floating window sits on the world at full brightness, so - like the HUD - it cannot rely on the backdrop being
     * dimmed. The body is the same cool near-black the HUD panes use, and the type stays white.
     */
    val Window = Light.copy(
        glassTint = Color4b(0xE010141E.toInt()),
        text = Color4b(0xFFFFFFFF.toInt()),
        textSecondary = Color4b(0xE6D6DAE2.toInt()),
        textMuted = Color4b(0xCCB4BCCA.toInt()),
        selection = Color4b(0x38FFFFFF),
        selectionEdge = Color4b(0x8CFFFFFF.toInt()),
    )

    /** Corner radii, chosen per surface size so the curvature stays optically continuous instead of uniformly round. */
    const val RADIUS_CARD = 18f
    const val RADIUS_ROW = 11f
    const val RADIUS_POPUP = 22f
    const val RADIUS_SMALL = 7f

    /** Anti-aliased rim thickness in design units. A rim is a hairline, never a border. */
    private const val RIM = 1.1f

    /**
     * A floating glass surface: one material quad, plus the single accent glint a category is allowed.
     *
     * @param elevation raises the specular pool inside the shader through the pane's opacity; `0` is an inline
     * control, `1` a card, `2` a popover above everything.
     * @param density how much of the blurred backdrop the tint replaces; main panels are denser than floating fields.
     */
    @Suppress("UnusedParameter")
    fun surface(
        canvas: CardCanvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float,
        tokens: LiquidGlassTokens,
        opacity: Float = 1f,
        elevation: Float = 1f,
        accent: Color4b = Color4b.TRANSPARENT,
        interactive: Float = 0f,
        density: Float = 0.55f,
    ) {
        val width = right - left
        val height = bottom - top
        if (width <= 2f || height <= 2f || opacity <= 0.01f) return

        // The pointer answers with light, not with a new colour: the pane clears a little (less milk) and its
        // opacity rises a touch, so a hovered surface brightens without any added decoration.
        val hover = interactive.coerceIn(0f, 1f)
        val lift = 1f + 0.06f * hover
        canvas.glass(left, top, right, bottom, radius,
            tokens.glassTint.fade((opacity * lift).coerceAtMost(1f)), density * (1f - 0.22f * hover))

        // The one place a hue is allowed: a short glint near the leading corner, never a full-width rule.
        if (!accent.isTransparent && canvas.decorativeDetails) {
            val lit = (width * 0.28f).coerceAtMost(64f)
            canvas.quad(
                left + radius, top, left + radius + lit, top + RIM * 1.4f,
                accent.fade(opacity * 0.8f), Color4b.TRANSPARENT,
            )
        }
    }

    /**
     * A capsule control: the shape iOS gives toolbars, search fields and segmented track.
     */
    fun capsule(
        canvas: CardCanvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        tokens: LiquidGlassTokens,
        opacity: Float = 1f,
        elevation: Float = 1f,
        accent: Color4b = Color4b.TRANSPARENT,
        interactive: Float = 0f,
    ) = surface(canvas, left, top, right, bottom, (bottom - top) / 2f, tokens, opacity, elevation, accent, interactive,
        density = 0.34f)

    /**
     * The moving selection of a segmented control: a lighter pane that sits *inside* the track, with its own light
     * catch. It is deliberately not a coloured block.
     */
    fun selection(
        canvas: CardCanvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        tokens: LiquidGlassTokens,
        opacity: Float = 1f,
        accent: Color4b = Color4b.TRANSPARENT,
    ) {
        val radius = (bottom - top) / 2f
        canvas.roundedRect(left, top, right, bottom, radius, tokens.selection.fade(opacity),
            fillBottom = tokens.selection.fade(opacity * 0.5f))
        canvas.roundedRect(left, top, right, bottom, radius, Color4b.TRANSPARENT,
            outline = tokens.selectionEdge.fade(opacity), outlineWidth = RIM)
        canvas.quad(left + radius * 0.7f, top + RIM * 1.4f, right - radius * 0.7f,
            top + (bottom - top) * 0.45f, tokens.specular.fade(opacity), Color4b.TRANSPARENT)
        if (!accent.isTransparent && canvas.decorativeDetails) {
            canvas.quad(left + radius, bottom - RIM * 2f, right - radius, bottom - RIM,
                Color4b.TRANSPARENT, accent.fade(opacity * 0.9f))
        }
    }

    /**
     * A switch, drawn as a track with a floating knob: the knob is a tiny piece of the same glass, so it catches the
     * same light as the surface it sits on.
     *
     * The knob's position defaults to the state being drawn, not to "on": a caller that only knows whether the value
     * is set must not have to remember to pass the travel as well, because forgetting it left every off switch with
     * its knob parked on the right - a switch that says off while looking on.
     */
    fun toggle(
        canvas: CardCanvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        on: Boolean,
        tokens: LiquidGlassTokens,
        opacity: Float,
        accent: Color4b,
        travel: Float = if (on) 1f else 0f,
    ) {
        val height = bottom - top
        val radius = height / 2f
        canvas.roundedRect(left, top, right, bottom, radius,
            if (on) accent.fade(opacity * 0.5f) else tokens.absorb.fade(opacity * 0.85f),
            fillBottom = if (on) accent.fade(opacity * 0.3f) else tokens.absorb.fade(opacity * 0.5f),
            outline = if (on) accent.fade(opacity * 0.75f) else tokens.refract.fade(opacity * 0.35f),
            outlineWidth = RIM)

        val knob = height - 3f
        val knobLeft = left + 1.5f + (right - left - knob - 3f) * travel.coerceIn(0f, 1f)
        canvas.roundedRect(knobLeft, top + 1.5f, knobLeft + knob, top + 1.5f + knob, knob / 2f,
            tokens.text.fade(opacity * 0.92f), fillBottom = tokens.textSecondary.fade(opacity * 0.8f))
    }

    /**
     * A slider rail: a recessed groove with a lit fill and one floating knob per handle.
     */
    fun rail(
        canvas: CardCanvas,
        left: Float,
        right: Float,
        centreY: Float,
        thickness: Float,
        from: Float,
        to: Float,
        tokens: LiquidGlassTokens,
        opacity: Float,
        accent: Color4b,
        handleScale: Float = 1f,
        showStartHandle: Boolean = true,
    ) {
        val radius = thickness / 2f
        canvas.roundedRect(left, centreY - radius, right, centreY + radius, radius,
            tokens.absorb.fade(opacity * 0.7f), outline = Color4b.TRANSPARENT)

        val startX = left + (right - left) * from.coerceIn(0f, 1f)
        val endX = left + (right - left) * to.coerceIn(0f, 1f)
        if (endX > startX) {
            canvas.roundedRect(startX, centreY - radius, endX, centreY + radius, radius,
                accent.fade(opacity * 0.9f))
            // The fill throws a little light onto the groove around it.
            canvas.roundedRect(startX - radius, centreY - radius * 2.2f, endX + radius, centreY + radius * 2.2f,
                radius * 2f, accent.fade(opacity * 0.12f), outline = Color4b.TRANSPARENT)
        }

        val knobRadius = thickness * 1.35f * handleScale
        val handles = if (showStartHandle && from != to) listOf(from, to) else listOf(to)
        handles.forEach { fraction ->
            val x = left + (right - left) * fraction.coerceIn(0f, 1f)
            canvas.roundedRect(x - knobRadius, centreY - knobRadius, x + knobRadius, centreY + knobRadius,
                knobRadius, tokens.text.fade(opacity * 0.95f),
                fillBottom = tokens.textSecondary.fade(opacity * 0.75f),
                outline = tokens.absorb.fade(opacity * 0.35f), outlineWidth = RIM)
        }
    }

    /**
     * A one-pixel divider that fades out at both ends, for separating rows without drawing a box.
     */
    fun divider(
        canvas: CardCanvas,
        left: Float,
        right: Float,
        y: Float,
        tokens: LiquidGlassTokens,
        opacity: Float,
    ) {
        val width = right - left
        if (width <= 0f || !canvas.decorativeDetails) return
        val bands = 8
        for (band in 0 until bands) {
            val t = (band + 0.5f) / bands
            // A triangular ramp: brightest in the middle, gone at the ends.
            val weight = 1f - abs(t - 0.5f) * 2f
            val alpha = (tokens.refract.a * 0.5f * weight * opacity).toInt().coerceIn(0, 255)
            if (alpha <= 0) continue
            canvas.quad(left + width * band / bands, y, left + width * (band + 1) / bands, y + RIM,
                tokens.refract.alpha(alpha))
        }
    }
}
