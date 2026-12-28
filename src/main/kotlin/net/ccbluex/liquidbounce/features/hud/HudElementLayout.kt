/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.hud

import net.ccbluex.liquidbounce.config.types.group.ValueGroup

internal data class HudBounds(val left: Float, val top: Float, val width: Float, val height: Float) {
    val right get() = left + width
    val bottom get() = top + height
}

/** A stored position uses the available travel on each axis, so the element can stay at any screen edge. */
internal class HudElementLayout(name: String, showVisibility: Boolean = true) : ValueGroup(name) {
    private val horizontal = float("X", -1f, -1f..1f)
    private val vertical = float("Y", -1f, -1f..1f)
    private val zoom = float("Scale", 1f, 0.5f..2f, "x")
    private val visibility = if (showVisibility) boolean("Visible", true) else null

    var visible: Boolean
        get() = visibility?.get() ?: true
        set(value) { visibility?.set(value) }

    var scale: Float
        get() = zoom.get()
        set(value) { zoom.set(value.coerceIn(0.5f, 2f)) }

    val xFraction get() = horizontal.get()
    val yFraction get() = vertical.get()

    val isDefault get() = horizontal.get() < 0f && vertical.get() < 0f && scale == 1f

    fun position(default: HudBounds, screenWidth: Float, screenHeight: Float): HudBounds {
        val availableX = (screenWidth - default.width).coerceAtLeast(0f)
        val availableY = (screenHeight - default.height).coerceAtLeast(0f)
        return default.copy(
            left = horizontal.get().takeIf { it >= 0f }?.times(availableX) ?: default.left,
            top = vertical.get().takeIf { it >= 0f }?.times(availableY) ?: default.top,
        )
    }

    fun move(bounds: HudBounds, x: Float, y: Float, screenWidth: Float, screenHeight: Float) {
        setPosition(fraction(x, screenWidth - bounds.width), fraction(y, screenHeight - bounds.height))
    }

    fun setPosition(x: Float, y: Float) {
        horizontal.set(x)
        vertical.set(y)
    }

    fun resetGeometry() {
        horizontal.restore()
        vertical.restore()
        zoom.restore()
    }

    private fun fraction(value: Float, travel: Float): Float =
        if (travel > 0f) (value / travel).coerceIn(0f, 1f) else 0f
}
