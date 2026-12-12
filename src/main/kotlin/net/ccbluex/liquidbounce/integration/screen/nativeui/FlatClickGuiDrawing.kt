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

import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.integration.screen.nativeui.FlatClickGuiColors as Colors

internal object FlatClickGuiColors {
    val panel = Color4b(0xFA252723.toInt())
    val panelBottom = Color4b(0xFA1D201E.toInt())
    val header = Color4b(0xFF31332E.toInt())
    val border = Color4b(0xFF4A4C44.toInt())
    val activeBorder = Color4b(0xFF997C54.toInt())
    val row = Color4b(0xFF292D27.toInt())
    val hover = Color4b(0xFF3A3D34.toInt())
    val selected = Color4b(0xFF40362A.toInt())
    val input = Color4b(0xFF191C18.toInt())
    val text = Color4b(0xFFF2EEE4.toInt())
    val secondary = Color4b(0xFFC8CBBF.toInt())
    val muted = Color4b(0xFFADB1A4.toInt())
    val accent = Color4b(0xFFF4C37B.toInt())
    val track = Color4b(0xFF454C41.toInt())
}

internal fun CardCanvas.flatPanelChrome(
    state: OriginalPanelState,
    title: String,
    contentHeight: Float,
    focused: Boolean,
) {
    val width = state.width
    val height = state.height(contentHeight)
    roundedRect(0f, 4f, width, height + 4f, 10f, Color4b(0x660D100D))
    roundedRect(0f, 0f, width, height, 10f, Colors.panel, Colors.panelBottom,
        outline = if (focused) Colors.activeBorder else Colors.border)
    roundedRect(1f, 1f, width - 1f, 39f, 9f, Colors.header)
    if (state.expanded) {
        quad(1f, 32f, width - 1f, 39f, Colors.header)
        quad(1f, 39f, width - 1f, 40f, Colors.border)
    }
    for (y in 15..25 step 5) {
        roundedRect(10f, y.toFloat(), 12f, y + 2f, 1f, Colors.muted)
        roundedRect(14f, y.toFloat(), 16f, y + 2f, 1f, Colors.muted)
    }
    roundedRect(24f, 8f, 48f, 32f, 5f, if (focused) Colors.selected else Colors.hover)
    originalCategoryIcon(this, state.tag, 28f, 12f, if (focused) Colors.accent else Colors.secondary)
    text(title, 56f, 10f, Colors.text, 2f, width - 103f)
    if (state.tag != SEARCH_CARD) {
        roundedRect(width - 37f, 8f, width - 10f, 32f, 5f, Colors.input, outline = Colors.border)
        flatChevron(width - 29f, 16f, state.expanded, vertical = true)
    }
}

internal fun CardCanvas.flatSearchIcon(left: Float, top: Float) {
    roundedRect(left, top, left + 9f, top + 9f, 4.5f, Color4b.TRANSPARENT, outline = Colors.accent)
    polyline(floatArrayOf(left + 7f, top + 7f, left + 12f, top + 12f), Colors.accent)
}

internal fun CardCanvas.flatChevron(x: Float, y: Float, expanded: Boolean, vertical: Boolean = false) {
    val points = when {
        expanded -> floatArrayOf(x, y + 6f, x + 5f, y + 1f, x + 10f, y + 6f)
        vertical -> floatArrayOf(x, y + 1f, x + 5f, y + 6f, x + 10f, y + 1f)
        else -> floatArrayOf(x + 3f, y, x + 8f, y + 4f, x + 3f, y + 8f)
    }
    polyline(points, if (expanded) Colors.accent else Colors.muted)
}

internal fun CardCanvas.flatSwitch(x: Float, y: Float, enabled: Boolean) {
    val fill = if (enabled) Color4b(0xFF755A3A.toInt()) else Colors.input
    roundedRect(x, y, x + 25f, y + 12f, 6f, fill, outline = if (enabled) Colors.activeBorder else Colors.track)
    val knob = x + if (enabled) 15f else 3f
    roundedRect(knob, y + 2.5f, knob + 7f, y + 9.5f, 3.5f, if (enabled) Colors.accent else Colors.muted)
}

internal fun CardCanvas.flatSlider(left: Float, top: Float, width: Float, start: Float, end: Float, range: Boolean) {
    roundedRect(left, top, left + width, top + 4f, 2f, Colors.track)
    val startX = if (range) left + width * start else left
    val endX = left + width * end
    if (startX < endX) roundedRect(startX, top, endX, top + 4f, 2f, Colors.accent)
    roundedRect(endX - 4f, top - 2f, endX + 4f, top + 6f, 4f, Colors.accent)
    if (range && start < end) roundedRect(startX - 4f, top - 2f, startX + 4f, top + 6f, 4f, Colors.accent)
}
