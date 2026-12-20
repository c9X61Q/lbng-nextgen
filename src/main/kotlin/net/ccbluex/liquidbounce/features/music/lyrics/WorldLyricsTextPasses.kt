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
import net.ccbluex.liquidbounce.render.engine.type.Color4b

/** Enumerates the text layers from back to front without allocating pass descriptors. */
internal inline fun WorldLyricsStyle.forEachTextPass(
    alpha: Float,
    amplitude: Float,
    aura: Float,
    scale: Float,
    color: Color4b,
    brightness: Float = 1f,
    draw: (dx: Float, dy: Float, scale: Float, color: Color4b, depthTest: Boolean) -> Unit,
) {
    val shadowOffset = 0.9f * FontManager.LYRICS_FONT_SCALE
    val pulse = (brightness - 1f).coerceAtLeast(0f)
    val glowEnergy = 1f + pulse * 3.2f
    draw(shadowOffset, shadowOffset, scale, shadowColor.alpha((alpha * shadowColor.a).toInt().coerceIn(0, 255)),
        depthTest)
    if (glow) {
        val reach = 1.06f + amplitude * 0.05f + pulse * 0.07f
        val outerAlpha = (alpha * (26f * aura + 30f * amplitude) * glowEnergy).toInt().coerceIn(0, 255)
        val innerAlpha = (alpha * (34f * aura + 46f * amplitude) * glowEnergy).toInt().coerceIn(0, 255)
        draw(0f, 0f, scale * reach, glowColor.alpha(outerAlpha), depthTest)
        draw(0f, 0f, scale * ((1f + reach) / 2f), glowColor.alpha(innerAlpha), depthTest)
        val flashAlpha = (alpha * (92f + 90f * aura) * pulse).toInt().coerceIn(0, 255)
        if (flashAlpha > 0) {
            draw(0f, 0f, scale * (1.03f + pulse * 0.08f), glowColor.alpha(flashAlpha), depthTest)
        }
    }
    val coreColor = if (pulse > 0f) {
        color.interpolateTo(Color4b.WHITE, (pulse * 0.8f).coerceIn(0f, 1f))
    } else {
        color
    }
    draw(0f, 0f, scale, coreColor.alpha((alpha * 255f).toInt().coerceIn(0, 255)), depthTest)
}
