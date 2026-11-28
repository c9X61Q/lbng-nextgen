/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.features.music.lyrics

import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.WorldRenderEnvironment
import net.ccbluex.liquidbounce.render.engine.font.HorizontalAnchor
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.render.withPush
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.minecraft.network.chat.Component
import net.minecraft.world.phys.Vec3
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Look of the world-space lyrics, independent of where they are placed.
 *
 * The palette is deliberately narrow: white text with a white aura and a black drop shadow, so the words stay readable
 * against sky, stone and night alike.
 */
data class WorldLyricsStyle(
    /** Size of one font unit in blocks. */
    val scale: Float = 0.025f,
    val glow: Boolean = true,
    /** Frosted glass card behind the current line, in the style of a visionOS window. */
    val glass: Boolean = true,
    /** How present the glass is, `0..1`; low values keep only a faint frost so the words stay the subject. */
    val glassOpacity: Float = 0.6f,
    val depthTest: Boolean = true,
    val showTranslation: Boolean = true,
    val showNext: Boolean = true,
    val fadeDurationMillis: Long = 400L,
    /** Loudness of the audio, `0..1`; widens the aura instead of moving anything. */
    val amplitude: Float = 0f,
    /** Word-by-word reveal with a small pop on every newly sung character. */
    val karaoke: Boolean = true,
    val textColor: Color4b = Color4b.WHITE,
    val translationColor: Color4b = Color4b(214, 226, 238, 220),
    val nextColor: Color4b = Color4b(196, 206, 220),
    val glowColor: Color4b = Color4b.WHITE,
    val shadowColor: Color4b = Color4b(0, 0, 0, 170),
)

/**
 * How the surrounding world looks where the lyrics hang, so they can sit in the scene instead of on top of it.
 */
data class WorldLyricsAmbience(
    /** Raw block/sky light at the anchor, `0` in a cave, `1` in full daylight. */
    val lightLevel: Float = 1f,
    /** Wall clock for the idle motion; animations stay smooth at any frame rate because they are time based. */
    val timeMillis: Long = System.currentTimeMillis(),
)

/**
 * Draws the current lyric line and its neighbours as a billboard at a world position.
 *
 * The renderer owns its text cache: a [LyricTimeline] is turned into [Component]s once when the shown line changes,
 * so a frame only measures and submits glyph quads. It never touches the network, the audio stream or any resource
 * that has to be closed, and everything it draws is scoped to [render] - the pose stack and the batch collector are
 * restored by the caller's event lifecycle.
 */
@Suppress("TooManyFunctions")
class WorldLyricsRenderer {

    private var cachedTimeline: LyricTimeline? = null
    private var cachedIndex = -1
    private var current: Component = Component.empty()
    private var currentPlain: String = ""
    private var translation: Component? = null
    private var next: Component? = null

    /**
     * Draws [timeline] at [positionMillis] around [anchor].
     *
     * @param opacity multiplied into every line's alpha, for distance fade
     * @return whether anything was drawn
     */
    fun render(
        environment: WorldRenderEnvironment,
        anchor: Vec3,
        timeline: LyricTimeline,
        positionMillis: Long,
        style: WorldLyricsStyle,
        opacity: Float = 1f,
        ambience: WorldLyricsAmbience = WorldLyricsAmbience(),
    ): Boolean {
        if (timeline.isEmpty || opacity <= 0f) return false
        val frame = LyricsEngine.frameAt(timeline, positionMillis, style.fadeDurationMillis) ?: return false
        val alpha = frame.alpha * opacity
        if (alpha <= 0f) return false

        updateCache(timeline, frame)
        val sway = idleSway(ambience.timeMillis)

        environment.withPositionRelativeToCamera(anchor) {
            poseStack.withPush {
                poseStack.rotate(camera.rotation())
                poseStack.translate(sway, frame.rise + idleBob(ambience.timeMillis), 0f)
                val fontScale = style.scale / FontManager.LYRICS_FONT_SCALE
                poseStack.scale(fontScale, -fontScale, fontScale)
                drawLines(style, frame, alpha, ambience.lightLevel.coerceIn(0f, 1f))
            }
        }
        return true
    }

    /**
     * A hologram in daylight must not outshine the sky, and one at night may glow; this keeps the aura proportional
     * to how dark the place is, so the text sits in the scene instead of on top of it.
     */
    private fun auraStrength(ambience: Float): Float = 1.35f - 0.75f * ambience.coerceIn(0f, 1f)

    /** Horizontal drift in blocks, slow enough to read as the hologram breathing rather than as movement. */
    private fun idleSway(timeMillis: Long): Float =
        (sin(timeMillis / 1_000.0 * 0.55) * 0.02).toFloat()

    /** Vertical drift in blocks, out of phase with [idleSway] so the motion is a slow figure eight. */
    private fun idleBob(timeMillis: Long): Float =
        (sin(timeMillis / 1_000.0 * 0.9 + 1.3) * 0.015).toFloat()

    /**
     * Drops the cached text, for when the renderer outlives the timeline it showed.
     */
    fun reset() {
        cachedTimeline = null
        cachedIndex = -1
        current = Component.empty()
        currentPlain = ""
        translation = null
        next = null
    }

    private fun updateCache(timeline: LyricTimeline, frame: LyricsFrame) {
        if (cachedTimeline === timeline && cachedIndex == frame.index) return
        cachedTimeline = timeline
        cachedIndex = frame.index
        currentPlain = frame.current.text
        current = frame.current.text.asPlainText()
        translation = frame.current.translation?.takeIf { it.isNotBlank() }?.asPlainText()
        next = frame.next?.text?.takeIf { it.isNotBlank() }?.asPlainText()
    }

    private fun WorldRenderEnvironment.drawLines(
        style: WorldLyricsStyle,
        frame: LyricsFrame,
        alpha: Float,
        lightLevel: Float,
    ) {
        // The aura follows the loudness of the track, scaled by how dark the place is: bright sun means a faint
        // halo, a cave or the night lets it bloom.
        val amplitude = style.amplitude.coerceIn(0f, 1f)
        val aura = auraStrength(lightLevel)

        if (style.glass) {
            drawGlass(style, alpha, amplitude)
        }

        if (style.karaoke && frame.hasWordTimings) {
            drawKaraoke(style, frame, alpha, amplitude, aura)
        } else {
            drawHologram(current, centeredLeft(current), 0f, alpha, amplitude, style, aura = aura)
        }

        val fontHeight = FontManager.LYRICS_RENDERER.height
        val translated = translation
        if (style.showTranslation && translated != null) {
            drawHologram(
                translated,
                centeredLeft(translated),
                fontHeight * 0.85f,
                alpha * 0.82f,
                amplitude * 0.5f,
                style,
                color = style.translationColor,
                aura = aura,
            )
        }
        val upcoming = next
        if (style.showNext && upcoming != null) {
            drawHologram(
                upcoming,
                centeredLeft(upcoming),
                fontHeight * 2.05f,
                alpha * (0.38f + 0.1f * amplitude),
                amplitude * 0.3f,
                style,
                color = style.nextColor,
                aura = aura,
            )
        }
    }

    /**
     * The visionOS-style glass card behind the current line. It wraps the line and, when present, its translation;
     * the next line stays outside the card so the hierarchy reads as "now" versus "later".
     */
    private fun WorldRenderEnvironment.drawGlass(style: WorldLyricsStyle, alpha: Float, amplitude: Float) {
        val font = FontManager.LYRICS_RENDERER
        val translated = if (style.showTranslation) translation else null
        val contentWidth = max(
            font.getStringWidth(current, 1f),
            translated?.let { font.getStringWidth(it, 1f) } ?: 0f,
        )
        if (contentWidth <= 0f) return
        val fontHeight = font.height
        val contentHeight = if (translated != null) fontHeight * 0.85f + fontHeight else fontHeight
        val halfHeight = contentHeight / 2f + GLASS_PAD_Y
        WorldLyricsGlass.render(
            this,
            centerY = contentHeight / 2f,
            halfWidth = contentWidth / 2f + GLASS_PAD_X,
            halfHeight = halfHeight,
            radius = halfHeight * 0.55f,
            z = -1.5f * FontManager.LYRICS_FONT_SCALE,
            alpha = alpha * style.glassOpacity.coerceIn(0f, 1f),
            depthTest = style.depthTest,
            amplitude = amplitude,
            unitScale = FontManager.LYRICS_FONT_SCALE,
        )
    }

    /**
     * Word-by-word reveal. Each character enters with a short scale pop - small, then slightly larger than final,
     * then settling - and the prefix is already solid while the rest waits dim.
     *
     * The pop is computed from the word timings, not from a frame counter, so it looks the same at any frame rate.
     */
    private fun WorldRenderEnvironment.drawKaraoke(
        style: WorldLyricsStyle,
        frame: LyricsFrame,
        alpha: Float,
        amplitude: Float,
        aura: Float,
    ) {
        val line = frame.current
        val words = line.words ?: return
        val text = currentPlain
        val font = FontManager.LYRICS_RENDERER
        val fullWidth = font.getStringWidth(current, 1f)
        val left = -fullWidth / 2f
        val positionMillis = frame.positionMillis

        var cursor = left
        var consumed = 0
        for (word in words) {
            val piece = word.text
            if (piece.isEmpty()) continue
            val pieceWidth = font.getStringWidth(piece.asPlainText(), 1f)
            val sung = word.timeMillis <= positionMillis

            if (sung) {
                val since = (positionMillis - word.timeMillis).coerceAtLeast(0L)
                val pop = popScale(since)
                val popAlpha = (alpha * min(1f, since / POP_RISE_MILLIS.toFloat())).coerceIn(0f, 1f)
                // Grow around the word's own centre so the line does not shift while characters pop.
                val center = cursor + pieceWidth / 2f
                drawHologram(
                    piece.asPlainText(),
                    center,
                    0f,
                    popAlpha,
                    amplitude,
                    style,
                    color = style.textColor,
                    aura = aura,
                    scale = pop,
                    centered = true,
                )
            } else {
                drawHologram(
                    piece.asPlainText(),
                    cursor,
                    0f,
                    alpha * 0.38f,
                    amplitude * 0.35f,
                    style,
                    color = style.nextColor,
                aura = aura,
                )
            }
            cursor += pieceWidth
            consumed += piece.length
        }

        // Anything the timings do not cover (trailing spaces, mismatched text) is drawn as the waiting rest.
        if (consumed < text.length) {
            drawHologram(
                text.substring(consumed).asPlainText(),
                cursor,
                0f,
                alpha * 0.38f,
                amplitude * 0.35f,
                style,
                color = style.nextColor,
                aura = aura,
            )
        }
    }

    /**
     * Scale of a character that was sung [sinceMillis] ago: pops out to [POP_SCALE] over the first frames, settles
     * back to 1 shortly after.
     */
    private fun popScale(sinceMillis: Long): Float = when {
        sinceMillis >= POP_SETTLE_MILLIS -> 1f
        sinceMillis < POP_RISE_MILLIS -> {
            val t = sinceMillis / POP_RISE_MILLIS.toFloat()
            1f + (POP_SCALE - 1f) * easeOutCubic(t)
        }
        else -> {
            val t = (sinceMillis - POP_RISE_MILLIS) / (POP_SETTLE_MILLIS - POP_RISE_MILLIS).toFloat()
            POP_SCALE - (POP_SCALE - 1f) * easeInOutCubic(t)
        }
    }

    private fun easeOutCubic(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return 1f - u * u * u
    }

    private fun easeInOutCubic(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) 4f * x * x * x else 1f - (-2f * x + 2f).let { it * it * it / 2f }
    }

    /** Left edge that centres [text] on the billboard origin. */
    private fun centeredLeft(text: Component): Float = -FontManager.LYRICS_RENDERER.getStringWidth(text, 1f) / 2f

    /**
     * One text layer of the hologram: a black drop shadow, a white aura, then the readable core.
     *
     * The aura is an enlarged copy drawn without depth testing, so it forms a halo around the glyphs; the shadow sits
     * behind the glyphs and the core is drawn last, opaque and depth tested.
     */
    private fun WorldRenderEnvironment.drawHologram(
        text: Component,
        x: Float,
        y: Float,
        alpha: Float,
        amplitude: Float,
        style: WorldLyricsStyle,
        aura: Float,
        color: Color4b = style.textColor,
        scale: Float = 1f,
        centered: Boolean = false,
    ) {
        if (alpha <= 0f) return
        val width = FontManager.LYRICS_RENDERER.getStringWidth(text, scale)
        val centerX = if (centered) x else x + width / 2f

        // Drop shadow: offset down-right in screen space, wider as the aura grows.
        drawText(
            text,
            centerX + SHADOW_OFFSET,
            y + SHADOW_OFFSET,
            style.shadowColor.alpha((alpha * style.shadowColor.a).toInt().coerceIn(0, 255)),
            style,
            depthTest = false,
            scale = scale,
            centered = true,
        )

        if (style.glow) {
            val reach = GLOW_SCALE + amplitude * GLOW_AMPLITUDE_REACH
            drawText(
                text,
                centerX,
                y,
                style.glowColor.alpha((alpha * (26f * aura + 30f * amplitude)).toInt().coerceIn(0, 255)),
                style,
                depthTest = false,
                scale = scale * reach,
                centered = true,
            )
            drawText(
                text,
                centerX,
                y,
                style.glowColor.alpha((alpha * (34f * aura + 46f * amplitude)).toInt().coerceIn(0, 255)),
                style,
                depthTest = false,
                scale = scale * ((1f + reach) / 2f),
                centered = true,
            )
        }

        val alphaByte = (alpha * 255f).toInt().coerceIn(0, 255)
        drawText(text, x, y, color.alpha(alphaByte), style, scale = scale, centered = centered)
    }

    private fun WorldRenderEnvironment.drawText(
        text: Component,
        x: Float,
        y: Float,
        color: Color4b,
        style: WorldLyricsStyle,
        depthTest: Boolean = style.depthTest,
        scale: Float = 1f,
        centered: Boolean = false,
    ) {
        if (color.isTransparent || text.string.isEmpty()) return
        FontManager.LYRICS_RENDERER.draw(text) {
            this.x = x
            this.y = y
            this.z = 0f
            this.color = color
            this.scale = scale
            this.depthTest = depthTest
            this.horizontalAnchor = if (centered) HorizontalAnchor.CENTER else HorizontalAnchor.START
        }
    }

    private companion object {
        /** Extra size of the outer aura. */
        const val GLOW_SCALE = 1.06f

        /** How much loudness widens the aura. */
        const val GLOW_AMPLITUDE_REACH = 0.05f

        /** Screen-space offset of the drop shadow, in the same units as the text. */
        const val SHADOW_OFFSET = 0.9f * FontManager.LYRICS_FONT_SCALE

        /** A new character grows to this size... */
        const val POP_SCALE = 1.16f

        /** ...over this long... */
        const val POP_RISE_MILLIS = 70L

        /** ...and is back to normal by then. */
        const val POP_SETTLE_MILLIS = 210L

        /** Breathing room the glass card adds around the current line, in font units. */
        const val GLASS_PAD_X = 8f * FontManager.LYRICS_FONT_SCALE
        const val GLASS_PAD_Y = 6f * FontManager.LYRICS_FONT_SCALE
    }
}
