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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.PI
import kotlin.math.sin

/**
 * Drawing primitives for the holographic look the client uses: glass panels, corner brackets, hairline grids, glow
 * rails and level meters.
 *
 * Everything here is plain geometry submitted through [GuiGraphicsExtractor], so it costs one draw call per rectangle
 * on the same layer as the rest of the GUI and never touches the world render state.
 */
object SciFiDecor {

    /** Length of the corner brackets in GUI units. */
    private const val BRACKET = 9f

    /**
     * Liquid glass: a vertical gradient plus a soft specular sheen at the top and a faint cold refractive band at
     * the bottom. Three rounded rectangles on the same GUI layer as everything else, so no blur pass and no extra
     * texture is needed; the sheen and band are inset so they never break the corner radius.
     */
    fun liquidGlass(
        graphics: GuiGraphicsExtractor,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float = 8f,
        topColor: Color4b = NativeGuiTheme.glassTop,
        bottomColor: Color4b = NativeGuiTheme.glassBottom,
        outline: Color4b = NativeGuiTheme.hairline,
    ) {
        val width = right - left
        val height = bottom - top
        if (width <= 1f || height <= 1f) return

        graphics.drawRoundedRect(left, top, right, bottom, radius, topColor,
            fillBottomColor = bottomColor, outlineColor = outline)

        val inset = radius.coerceAtMost(width * 0.25f)
        val sheenHeight = (height * 0.34f).coerceAtLeast(1f)
        graphics.drawRoundedRect(left + inset, top + 1f, right - inset, top + sheenHeight,
            radius.coerceAtMost(sheenHeight / 2f),
            NativeGuiTheme.sheenHigh, fillBottomColor = Color4b.TRANSPARENT,
            outlineColor = Color4b.TRANSPARENT)

        val streakWidth = width * 0.42f
        graphics.drawRoundedRect(left + (width - streakWidth) / 2f, top + 2.5f,
            left + (width + streakWidth) / 2f, top + 4f, 1f,
            NativeGuiTheme.sheenStreak, outlineColor = Color4b.TRANSPARENT)

        val bandHeight = (height * 0.22f).coerceAtLeast(1f)
        graphics.drawRoundedRect(left + inset, bottom - bandHeight, right - inset, bottom - 1f,
            radius.coerceAtMost(bandHeight / 2f),
            Color4b.TRANSPARENT, fillBottomColor = NativeGuiTheme.glassRefraction,
            outlineColor = Color4b.TRANSPARENT)
    }

    /**
     * A vertical glass gradient with a hairline and optional inner glow. Cheaper than blurring, and reads as depth.
     */
    fun glassPanel(
        graphics: GuiGraphicsExtractor,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        radius: Float = 8f,
        topColor: Color4b = NativeGuiTheme.glassTop,
        bottomColor: Color4b = NativeGuiTheme.glassBottom,
        outline: Color4b = NativeGuiTheme.hairline,
    ) {
        graphics.drawRoundedRect(
            left, top, right, bottom, radius, topColor, fillBottomColor = bottomColor, outlineColor = outline,
        )
    }

    /**
     * Four L-shaped brackets around [left]..[bottom], the sign of a targeting frame.
     */
    fun cornerBrackets(
        graphics: GuiGraphicsExtractor,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        color: Color4b = NativeGuiTheme.neonSoft,
        thickness: Float = 1f,
        length: Float = BRACKET,
    ) {
        val half = thickness / 2f
        fun horizontal(x1: Float, x2: Float, y: Float) =
            graphics.drawQuad(x1, y - half, x2, y + half, color)

        fun vertical(x: Float, y1: Float, y2: Float) =
            graphics.drawQuad(x - half, y1, x + half, y2, color)

        horizontal(left, left + length, top)
        vertical(left, top, top + length)
        horizontal(right - length, right, top)
        vertical(right, top, top + length)
        horizontal(left, left + length, bottom)
        vertical(left, bottom - length, bottom)
        horizontal(right - length, right, bottom)
        vertical(right, bottom - length, bottom)
    }

    /**
     * Evenly spaced hairlines, fading out towards [bottom]. Subtle enough to sit under text.
     */
    fun scanlines(
        graphics: GuiGraphicsExtractor,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        spacing: Float = 3f,
        color: Color4b = NativeGuiTheme.scanline,
    ) {
        if (spacing < 1f || right <= left) return
        var y = top
        while (y < bottom) {
            graphics.drawQuad(left, y, right, y + 0.5f, color)
            y += spacing
        }
    }

    /**
     * A faint orthogonal grid, the floor of every good interface in 2010s science fiction.
     */
    fun grid(
        graphics: GuiGraphicsExtractor,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        step: Float = 24f,
        color: Color4b = NativeGuiTheme.gridLine,
    ) {
        if (step < 4f) return
        var x = left
        while (x < right) {
            graphics.drawQuad(x, top, x + 0.5f, bottom, color)
            x += step
        }
        var y = top
        while (y < bottom) {
            graphics.drawQuad(left, y, right, y + 0.5f, color)
            y += step
        }
    }

    /**
     * A progress rail: dark track, neon fill, and a bright head with a short glow tail.
     */
    fun glowRail(
        graphics: GuiGraphicsExtractor,
        left: Float,
        right: Float,
        y: Float,
        progress: Float,
        height: Float = 2f,
        track: Color4b = NativeGuiTheme.hairline,
        fill: Color4b = NativeGuiTheme.neon,
        head: Color4b = NativeGuiTheme.neonBright,
    ) {
        val width = right - left
        if (width <= 0f) return
        val clamped = progress.coerceIn(0f, 1f)
        graphics.drawQuad(left, y, right, y + height, track)
        if (clamped <= 0f) return

        val headX = left + width * clamped
        graphics.drawQuad(left, y, headX, y + height, fill)
        graphics.drawQuad(left, y, headX, y + height, fill.alpha(fill.a / 2))
        val tail = 10f.coerceAtMost(headX - left)
        if (tail > 0f) {
            graphics.drawQuad(headX - tail, y - 1f, headX, y + height + 1f, head.alpha(70))
        }
        graphics.drawQuad(headX - 1f, y - height, headX + 1f, y + height * 2f, head)
    }

    /**
     * Mirrored level meter. [level] comes from the audio backend, so the bars move with the track instead of with a
     * timer; [phase] only offsets the taper so the silhouette is not a flat block.
     */
    fun levelMeter(
        graphics: GuiGraphicsExtractor,
        left: Float,
        bottom: Float,
        width: Float,
        barCount: Int,
        height: Float,
        level: Float,
        phase: Float,
        color: Color4b = NativeGuiTheme.neon,
    ) {
        if (barCount <= 0 || width <= 0f || height <= 0f) return
        val gap = 2f
        val barWidth = ((width - gap * (barCount - 1)) / barCount).coerceAtLeast(1f)
        val clamped = level.coerceIn(0f, 1f)

        for (index in 0 until barCount) {
            val normalized = index.toFloat() / (barCount - 1).coerceAtLeast(1)
            // A centred hump: loud bars are tall in the middle, quiet at the edges.
            val shape = 0.35f + 0.65f * sin(normalized * PI.toFloat())
            val shimmer = 0.15f * sin(phase + normalized * 5.5f)
            val barHeight = height * (clamped * shape + shimmer).coerceIn(0.06f, 1f)
            val x = left + index * (barWidth + gap)
            val alpha = (110 + 145 * clamped).toInt().coerceIn(0, 255)
            graphics.drawQuad(x, bottom - barHeight, x + barWidth, bottom, color.alpha(alpha))
            graphics.drawQuad(x, bottom - barHeight, x + barWidth, bottom - barHeight + 1f, NativeGuiTheme.neonBright)
        }
    }

    /**
     * A short accent line under a title, brighter at its left end.
     */
    fun accentUnderline(graphics: GuiGraphicsExtractor, left: Float, y: Float, width: Float) {
        if (width <= 0f) return
        graphics.drawQuad(left, y, left + width, y + 1f, NativeGuiTheme.neonSoft)
        graphics.drawQuad(left, y, left + width * 0.35f, y + 1f, NativeGuiTheme.neon)
    }
}
