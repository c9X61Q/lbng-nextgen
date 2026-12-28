/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.ccbluex.liquidbounce.render.engine.GlassBackdrop
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleClickGui
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import kotlin.math.min

internal const val WORLD_PANEL_RADIUS = 20f

internal object WorldClickGuiStyle {
    val materialTint = Color4b(0xF54C535D.toInt())
    val fallback get() = Color4b(23, 24, 28).interpolateTo(accent, 0.045f)
    val rim = Color4b(0xFFDEE6F2.toInt())
    val accent get() = ModuleClickGui.themeColor.alpha(255).let {
        if (ModuleClickGui.monet) it.interpolateTo(Color4b.WHITE, 0.5f) else it
    }
    val text = Color4b(0xFFF7FAFF.toInt())
    val secondary = Color4b(0xE7E1E9F7.toInt())
    val muted = Color4b(0xCCCDD8E9.toInt())
    val field = Color4b(0x5A131C2B)
    val hover = Color4b(0x36E0F0FF)
    val selected get() = accent.alpha(74)
    val controls = LiquidGlass.Frosted.copy(
        absorb = Color4b(0x81131C2B.toInt()),
        refract = rim,
        text = text,
        textSecondary = secondary,
    )
}

internal fun CardCanvas.worldPanelChrome(
    panel: OriginalPanelState,
    title: String,
    contentHeight: Float,
    icon: String,
    opacity: Float,
    focus: Float,
) {
    val width = panel.width
    val height = panel.height(contentHeight)
    val radius = min(WORLD_PANEL_RADIUS, height / 2f - 1f)
    val style = WorldClickGuiStyle
    if (ModuleClickGui.coldGlass && GlassBackdrop.isReady) {
        glass(0f, 0f, width, height, radius, style.materialTint.fade(opacity),
            density = 0.76f - 0.12f * focus, body = 0.26f)
    } else {
        roundedRect(0f, 0f, width, height, radius, style.fallback.fade(opacity))
    }
    roundedRect(0.5f, 0.5f, width - 0.5f, height - 0.5f, radius, Color4b.TRANSPARENT,
        outline = style.rim.fade(opacity * (0.19f + 0.16f * focus)), outlineWidth = 1f)

    // A quiet raised header separates the drag surface from the content below the glass.
    roundedRect(11f, 7f, width - 11f, 34f, 13.5f, style.hover.fade(opacity * (0.36f + 0.5f * focus)))
    originalCategoryIcon(this, icon, 18f, 12f, style.text.fade(opacity))
    text(title, 43f, 11f, style.text.fade(opacity), 1.85f, width - 83f)
    if (panel.tag != SEARCH_CARD) {
        val x = width - 29f
        roundedRect(x - 7f, 10f, x + 16f, 31f, 10.5f, style.field.fade(opacity))
        if (panel.tag.startsWith(SETTINGS_TAG_PREFIX) || panel.tag.startsWith(CHOICE_TAG_PREFIX)) {
            val stroke = style.text.fade(opacity)
            polyline(floatArrayOf(x + 1f, 17f, x + 9f, 25f), stroke)
            polyline(floatArrayOf(x + 9f, 17f, x + 1f, 25f), stroke)
        } else {
            worldChevron(x, 18f, opacity, expanded = panel.expanded, vertical = true)
        }
    }
}

internal fun CardCanvas.worldChevron(
    x: Float,
    y: Float,
    opacity: Float,
    expanded: Boolean = false,
    vertical: Boolean = false,
) {
    val points = when {
        expanded -> floatArrayOf(x, y + 5f, x + 5f, y, x + 10f, y + 5f)
        vertical -> floatArrayOf(x, y, x + 5f, y + 5f, x + 10f, y)
        else -> floatArrayOf(x + 2f, y, x + 7f, y + 4f, x + 2f, y + 8f)
    }
    polyline(points, WorldClickGuiStyle.text.fade(opacity * 0.8f))
}

internal fun CardCanvas.worldSearchIcon(x: Float, y: Float, opacity: Float) {
    val ink = WorldClickGuiStyle.accent.fade(opacity)
    roundedRect(x, y, x + 9f, y + 9f, 4.5f, Color4b.TRANSPARENT, outline = ink)
    polyline(floatArrayOf(x + 7f, y + 7f, x + 12f, y + 12f), ink)
}

internal fun CardCanvas.worldSwitch(x: Float, y: Float, enabled: Boolean, opacity: Float) {
    val style = WorldClickGuiStyle
    LiquidGlass.toggle(this, x, y, x + 25f, y + 13f, enabled, style.controls, opacity, style.accent)
}

internal fun isInsideWorldPanel(x: Float, y: Float, width: Float, height: Float): Boolean {
    if (x !in 0f..width || y !in 0f..height) return false
    val radius = min(WORLD_PANEL_RADIUS, height / 2f - 1f)
    val dx = (radius - min(x, width - x)).coerceAtLeast(0f)
    val dy = (radius - min(y, height - y)).coerceAtLeast(0f)
    return dx * dx + dy * dy <= radius * radius
}
