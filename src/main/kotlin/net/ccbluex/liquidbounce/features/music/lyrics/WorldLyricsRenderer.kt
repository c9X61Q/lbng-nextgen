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
import net.ccbluex.liquidbounce.render.engine.font.FontRenderer
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPositionRelativeToCamera
import net.ccbluex.liquidbounce.render.withPush
import net.minecraft.world.phys.Vec3
import net.ccbluex.liquidbounce.render.effect.OutlineGlow
import net.ccbluex.liquidbounce.render.getDynamicTransformsUniform
import net.ccbluex.liquidbounce.render.mesh.BatchCollector
import kotlin.math.min

/**
 * Look of the world-space lyrics, independent of where they are placed.
 *
 * The palette is deliberately narrow: white text with a white outline and a subtle shadow, so the words stay readable
 * against sky, stone and night alike.
 */
data class WorldLyricsStyle(
    /** Relative height at placement, independent of the atlas resolution. */
    val scale: Float = 0.025f,
    val glow: Boolean = true,
    val depthTest: Boolean = true,
    val fadeDurationMillis: Long = 400L,
    /** Loudness of the audio, `0..1`; widens the aura instead of moving anything. */
    val amplitude: Float = 0f,
    /** Word-by-word reveal with a small pop on every newly sung character. */
    val karaoke: Boolean = true,
    val textColor: Color4b = Color4b.WHITE,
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
)

/**
 * Draws one sentence per world-space anchor without a background.
 *
 * The renderer caches the visible text and karaoke layout. It prepares the current glyphs once for each
 * visible run, then shares that preparation across the shadow, glow and core passes. It never touches the
 * network or audio stream, and it leaves pose and batch lifetimes to the render event.
 */
@Suppress("TooManyFunctions")
class WorldLyricsRenderer {

    private val layouts = WorldLyricsLayoutCache()
    private val outlineBatch = BatchCollector()
    private val shadowBatch = BatchCollector()

    fun render(
        environment: WorldRenderEnvironment, anchor: Vec3, timeline: LyricTimeline, positionMillis: Long,
        style: WorldLyricsStyle, opacity: Float = 1f, ambience: WorldLyricsAmbience = WorldLyricsAmbience(),
    ): Boolean {
        val frame = LyricsEngine.frameAt(timeline, positionMillis, style.fadeDurationMillis) ?: return false
        if (frame.alpha * opacity <= 0f) return false
        val layout = layouts.resolve(timeline, frame)
        val point = LyricPoint(anchor, 4f)
        renderPasses(environment, style) { env, mask ->
            env.drawLine(point, layout, positionMillis, style, frame.alpha * opacity, ambience.lightLevel, mask)
        }
        return true
    }

    internal fun renderFloating(
        environment: WorldRenderEnvironment, lines: List<FloatingLyric>, position: Long, style: WorldLyricsStyle,
    ) {
        if (lines.isEmpty()) return
        renderPasses(environment, style) { env, mask ->
            for (cue in lines) {
                env.drawLine(cue.point, cue.layout, position, style, cue.opacity, 1f, mask, cue.brightness)
            }
        }
    }

    /** One vanilla entity_outline pass for all visible lines, followed by the crisp, unlit glyphs. */
    private fun renderPasses(
        scene: WorldRenderEnvironment, style: WorldLyricsStyle, draw: (WorldRenderEnvironment, Boolean) -> Unit,
    ) {
        if (style.glow) {
            OutlineGlow.drawVanillaText(scene.renderTarget) { target ->
                draw(WorldRenderEnvironment(target, scene.poseStack, scene.camera, outlineBatch), true)
                if (outlineBatch.isEmpty) return@drawVanillaText false
                outlineBatch.flush(
                    target.colorTextureView!!, scene.renderTarget.depthTextureView, getDynamicTransformsUniform(),
                )
                true
            }
        }
        draw(scene, false)
        // The world batch sorts quads by camera distance. Submit shadows first so that
        // an off-axis line can never sort its own shadow in front of the letters.
        if (!shadowBatch.isEmpty) {
            shadowBatch.flush(
                scene.renderTarget.colorTextureView!!, scene.renderTarget.depthTextureView, getDynamicTransformsUniform(),
            )
        }
    }

    fun reset() = layouts.clear()

    private fun WorldRenderEnvironment.drawLine(
        point: LyricPoint, layout: WorldLyricsLayout, position: Long, style: WorldLyricsStyle,
        alpha: Float, lightLevel: Float, mask: Boolean, brightness: Float = 1f,
    ) {
        val font = FontManager.LYRICS_RENDERER
        val timed = style.karaoke && layout.pieces.isNotEmpty()
        val width = if (timed) {
            layout.preparePieces { font.prepareWorldText(it.component, it.run) }
        } else {
            font.prepareWorldText(layout.current.component, layout.current.run)
        }
        val scale = lyricWorldScale(style.scale, point.distance, font.height, width)
        withPositionRelativeToCamera(point.center) {
            poseStack.withPush {
                poseStack.rotate(point.rotation ?: camera.rotation())
                poseStack.scale(scale, -scale, scale)
                poseStack.translate(0f, -font.height * 0.5f, 0f)
                if (mask) {
                    val color = style.glowColor.fade(alpha)
                    val maskScale = 1f + (brightness - 1f).coerceAtLeast(0f) * 0.16f
                    if (timed) {
                        for (piece in layout.pieces) {
                            val x = piece.centerFromLeft - width / 2f
                            font.drawPreparedWorldText(piece.text.run, x, 0f, maskScale, color, style.depthTest)
                        }
                    } else {
                        font.drawPreparedWorldText(layout.current.run, 0f, 0f, maskScale, color, style.depthTest)
                    }
                } else {
                    val amplitude = style.amplitude.coerceIn(0f, 1f)
                    val aura = 1.35f - 0.75f * lightLevel
                    if (timed) {
                        drawKaraoke(font, layout, width, position, style, alpha, amplitude, aura, brightness)
                    } else {
                        drawHologram(font, layout.current, 0f, 0f, alpha, amplitude, style, aura, brightness = brightness)
                    }
                }
            }
        }
    }

    /** The positions are cached, but the pop and highlight always follow the current audio time. */
    private fun WorldRenderEnvironment.drawKaraoke(
        font: FontRenderer,
        layout: WorldLyricsLayout,
        width: Float,
        positionMillis: Long,
        style: WorldLyricsStyle,
        alpha: Float,
        amplitude: Float,
        aura: Float,
        brightness: Float,
    ) {
        val left = -width / 2f
        for (piece in layout.pieces) {
            val center = left + piece.centerFromLeft
            val since = positionMillis - piece.timeMillis
            if (since >= 0L) {
                val popAlpha = alpha * min(1f, since / POP_RISE_MILLIS.toFloat())
                drawHologram(font, piece.text, center, 0f, popAlpha, amplitude, style, aura, scale = popScale(since),
                    brightness = brightness)
            } else {
                drawHologram(font, piece.text, center, 0f, alpha * 0.38f, amplitude * 0.35f, style, aura,
                    color = style.nextColor, brightness = brightness)
            }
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

    /** All layers share glyphs and the depth policy; only their placement, scale and color change. */
    private fun WorldRenderEnvironment.drawHologram(
        font: FontRenderer,
        text: WorldLyricText,
        centerX: Float,
        y: Float,
        alpha: Float,
        amplitude: Float,
        style: WorldLyricsStyle,
        aura: Float,
        color: Color4b = style.textColor,
        scale: Float = 1f,
        brightness: Float = 1f,
    ) {
        if (!text.hasInk || alpha <= 0f) return
        style.forEachTextPass(alpha, amplitude, aura, scale, color, brightness) { dx, dy, passScale, passColor, depth ->
            val layer = if (dx == 0f && dy == 0f) this
                else WorldRenderEnvironment(renderTarget, poseStack, camera, shadowBatch)
            with(layer) {
                font.drawPreparedWorldText(text.run, centerX + dx, y + dy, passScale, passColor, depth)
            }
        }
    }

    private companion object {
        /** A new character grows to this size... */
        const val POP_SCALE = 1.16f

        /** ...over this long... */
        const val POP_RISE_MILLIS = 70L

        /** ...and is back to normal by then. */
        const val POP_SETTLE_MILLIS = 210L
    }
}
