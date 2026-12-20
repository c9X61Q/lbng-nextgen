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
package net.ccbluex.liquidbounce.features.hud.target

import java.util.regex.Pattern
import kotlin.math.round

internal object TargetOverlayGeometry {
    // Keep saved Size values intact: 0.20 is the design size, with no dead section of the slider.
    fun scaleOf(size: Float) = 0.75f + 1.25f * size

    const val CARD_ENTER_OFFSET = 4f
    const val CARD_SHADOW_OFFSET = 1.5f

    fun card(
        viewportWidth: Int, viewportHeight: Int, requestedScale: Float, titleWidth: Float,
        face: Boolean, health: Boolean,
    ): TargetCard? {
        val left = round(viewportWidth / 2f) + 16f
        val top = round(viewportHeight / 2f) + 16f
        val availableWidth = viewportWidth - left - 4f
        val availableHeight = viewportHeight - top - 4f
        val height = when {
            health -> 42f
            face -> 38f
            else -> 32f
        }
        val textInset = if (face) 41f else 8f
        val padding = textInset + 8f
        val scale = minOf(
            requestedScale,
            availableWidth / (padding + 61f),
            availableHeight / (height + CARD_ENTER_OFFSET + CARD_SHADOW_OFFSET),
        )
        if (scale < 0.5f) return null

        val contentWidth = (titleWidth / requestedScale * scale)
            .coerceIn(61f * scale, 116f * scale).coerceAtMost(availableWidth - padding * scale)
        return TargetCard(left, top, padding * scale + contentWidth, height * scale,
            left + textInset * scale, contentWidth, scale)
    }

    fun tag(x: Float, anchorY: Float, width: Float, scale: Float): TagBounds {
        val height = 17f * scale
        return TagBounds(round(x - width / 2f), round(anchorY - height - 3f * scale), width, height)
    }

    private val grapheme = Pattern.compile("\\X")

    /** Measure logarithmically without splitting a user-perceived character at the ellipsis. */
    fun fit(text: String, maxWidth: Float, measure: (String) -> Float): String {
        if (measure(text) <= maxWidth) return text
        if (measure("…") > maxWidth) return ""
        val boundaries = IntArray(text.length + 1)
        val matcher = grapheme.matcher(text)
        var high = 0
        while (matcher.find()) {
            boundaries[++high] = matcher.end()
        }
        var low = 0
        while (low < high) {
            val middle = (low + high + 1) / 2
            val candidate = text.substring(0, boundaries[middle]) + "…"
            if (measure(candidate) <= maxWidth) low = middle else high = middle - 1
        }
        return text.substring(0, boundaries[low]) + "…"
    }
}

internal data class TargetCard(
    val x: Float, val y: Float, val width: Float, val height: Float,
    val textX: Float, val textWidth: Float, val scale: Float,
)

internal data class TagBounds(val x: Float, val y: Float, val width: Float, val height: Float) {
    fun overlaps(other: TagBounds): Boolean =
        x < other.x + other.width + 2f && x + width + 2f > other.x &&
            y < other.y + other.height + 2f && y + height + 2f > other.y
}
