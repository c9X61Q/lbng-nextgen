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
package net.ccbluex.liquidbounce.features.hud

/** Theme zoom is GUI scale * 50%; the native HUD uses a 1.5x multiple of those dimensions. */
internal fun originalHudPx(value: Float, scale: Float = 1f): Float = value * 0.75f * scale

/** Dimensions from the Svelte theme, in CSS pixels, before its zoom is applied. */
internal object OriginalHudMetrics {
    const val NOTIFICATION_WIDTH = 300f
    const val NOTIFICATION_OUTER_WIDTH = 320f
    const val NOTIFICATION_ICON = 40f
    const val NOTIFICATION_PADDING = 10f
    const val NOTIFICATION_HEIGHT = 60f
}

internal data class OriginalArrayRow(
    val name: String,
    val tag: String?,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width get() = right - left
    val height get() = bottom - top
}

internal fun originalArrayListRows(
    modules: List<Pair<String, String?>>,
    right: Float,
    top: Float,
    lineHeight: Float,
    scale: Float = 1f,
    measure: (String) -> Float,
): List<OriginalArrayRow> {
    val sorted = modules.map { (name, tag) ->
        val text = name + tag?.let { " $it" }.orEmpty()
        Triple(name, tag, measure(text) + originalHudPx(20f, scale))
    }.sortedByDescending { it.third }
    var y = top
    return sorted.map { (name, tag, width) ->
        val row = OriginalArrayRow(
            name, tag, right - width, y, right, y + lineHeight + originalHudPx(10f, scale),
        )
        y = row.bottom
        row
    }
}

internal fun originalKeybindHeight(rows: Int, scale: Float = 1f): Float {
    val entries = if (rows == 0) 22f else rows * 17f + (rows - 1) * 5f
    return originalHudPx(30f + 12f + entries, scale)
}
