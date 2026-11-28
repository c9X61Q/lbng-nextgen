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

import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.text.asPlainText
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component

object NativeGuiTheme {
    val canvas = Color4b(0xF0010102.toInt())
    val surface = Color4b(0xFF0F1011.toInt())
    val raised = Color4b(0xFF18191A.toInt())
    val hover = Color4b(0xFF202126.toInt())
    val hairline = Color4b(0xFF23252A.toInt())
    val hairlineStrong = Color4b(0xFF34343A.toInt())
    val text = Color4b(0xFFF7F8F8.toInt())
    val muted = Color4b(0xFF8A8F98.toInt())
    val accent = Color4b(0xFF37D8FF.toInt())
    val accentHover = Color4b(0xFFA9F2FF.toInt())
    val success = Color4b(0xFF27A644.toInt())

    // Holographic layer: cold light on near-black glass.
    val glassTop = Color4b(0xFF101A24.toInt())
    val glassBottom = Color4b(0xFF070B11.toInt())
    // Liquid glass accents: a wide, faint specular sheen and a cold band where the surface refracts the world.
    val sheenHigh = Color4b(0x1AFFFFFF)
    val sheenStreak = Color4b(0x2EFFFFFF)
    val glassRefraction = Color4b(0x1614C8FF)
    val neon = Color4b(0xFF37D8FF.toInt())
    val neonBright = Color4b(0xFFA9F2FF.toInt())
    val neonSoft = Color4b(0x5537D8FF)
    val neonDim = Color4b(0x2637D8FF)
    val gridLine = Color4b(0x0DFFFFFF)
    val scanline = Color4b(0x0AFFFFFF)
    val warning = Color4b(0xFFFFC24B.toInt())
}

class NativeGuiRenderer {
    private data class CacheKey(val text: String, val scale: Float)
    private data class CachedText(val component: Component, val width: Float)

    /** Screen-wide fade for the panel reveal animation. */
    var opacity: Float = 1f

    private val textCache = object : LinkedHashMap<CacheKey, CachedText>(128, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<CacheKey, CachedText>) = size > 512
    }

    /** Line height of a text run at [scale], in the same units as [text] positions. */
    /**
     * One line of text at [scale], in GUI units.
     *
     * The renderer's own font is far larger than the vanilla grid, so its height is converted down by
     * [AbstractFontRenderer.scaleToVanillaFont] - multiplying by it, not dividing: dividing by the ratio inverts it and
     * returns a line dozens of units tall, which silently pushes centred labels out of their controls.
     */
    fun textHeight(scale: Float = 1f): Float =
        FontManager.FONT_RENDERER.height * FontManager.FONT_RENDERER.scaleToVanillaFont * scale

    fun textWidth(text: String, scale: Float = 1f): Float {
        if (text.isEmpty()) return 0f
        val key = CacheKey(text, scale)
        val cached = textCache[key]
        if (cached != null) return cached.width

        val component = text.asPlainText()
        val font = FontManager.FONT_RENDERER
        val width = font.getStringWidth(component, font.scaleToVanillaFont * scale)
        textCache[key] = CachedText(component, width)
        return width
    }

    fun text(
        graphics: GuiGraphicsExtractor,
        text: String,
        x: Float,
        y: Float,
        color: Color4b = NativeGuiTheme.text,
        scale: Float = 1f,
        maxWidth: Float = Float.MAX_VALUE,
    ) {
        if (text.isEmpty() || maxWidth <= 0f) return
        val shown = fitText(text, scale, maxWidth)
        val font = FontManager.FONT_RENDERER
        val component = textCache[CacheKey(shown, scale)]?.component ?: shown.asPlainText()
        font.draw(
            graphics,
            component,
            x,
            y,
            color.fade(opacity),
            scale = font.scaleToVanillaFont * scale,
        )
    }

    fun centeredText(
        graphics: GuiGraphicsExtractor,
        text: String,
        centerX: Float,
        y: Float,
        color: Color4b = NativeGuiTheme.text,
        scale: Float = 1f,
        maxWidth: Float = Float.MAX_VALUE,
    ) {
        val shown = fitText(text, scale, maxWidth)
        text(graphics, shown, centerX - textWidth(shown, scale) / 2f, y, color, scale)
    }

    fun rightText(
        graphics: GuiGraphicsExtractor,
        text: String,
        rightX: Float,
        y: Float,
        color: Color4b = NativeGuiTheme.text,
        scale: Float = 1f,
        maxWidth: Float = Float.MAX_VALUE,
    ) {
        val shown = fitText(text, scale, maxWidth)
        text(graphics, shown, rightX - textWidth(shown, scale), y, color, scale)
    }

    private fun fitText(text: String, scale: Float, maxWidth: Float): String {
        if (textWidth(text, scale) <= maxWidth) return text
        if (maxWidth <= textWidth("…", scale)) return "…"

        var low = 0
        var high = text.length
        while (low < high) {
            val middle = (low + high + 1) / 2
            val candidate = text.substring(0, middle) + "…"
            if (textWidth(candidate, scale) <= maxWidth) low = middle else high = middle - 1
        }
        return text.substring(0, low) + "…"
    }
}

fun GuiGraphicsExtractor.panel(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    color: Color4b,
    radius: Float = 6f,
    border: Color4b = NativeGuiTheme.hairline,
) {
    drawRoundedRect(left, top, right, bottom, radius, color, outlineColor = border)
}

fun GuiGraphicsExtractor.fill(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    color: Color4b,
) {
    drawQuad(left, top, right, bottom, color)
}
