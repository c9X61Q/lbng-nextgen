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

/** Dimensions in theme pixels before HUD and Minecraft GUI scaling. */
internal object HudMetrics {
    const val NOTIFICATION_WIDTH = 278f
    const val NOTIFICATION_ICON = 32f
    const val NOTIFICATION_PADDING = 10f
    const val NOTIFICATION_HEIGHT = 52f
}

internal data class ArrayListItem(val moduleName: String, val label: String, val tag: String?)

internal data class OriginalArrayRow(
    val item: ArrayListItem,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
) {
    val width get() = right - left
    val height get() = bottom - top
}

internal fun originalArrayListRows(
    modules: List<ArrayListItem>,
    right: Float,
    top: Float,
    lineHeight: Float,
    scale: Float = 1f,
    maximumWidth: Float = Float.MAX_VALUE,
    rowSpacing: Float = 3f,
    measure: (ArrayListItem) -> Float,
): List<OriginalArrayRow> {
    val sorted = modules.map { item ->
        item to (measure(item) + originalHudPx(31f, scale)).coerceAtMost(maximumWidth)
    }.sortedByDescending { it.second }
    var y = top
    return sorted.map { (item, width) ->
        val row = OriginalArrayRow(item, right - width, y, right, y + lineHeight + originalHudPx(7f, scale))
        y = row.bottom + originalHudPx(rowSpacing, scale)
        row
    }
}

internal fun originalKeybindHeight(rows: Int, scale: Float = 1f): Float {
    val entries = if (rows == 0) 22f else rows * 17f + (rows - 1) * 5f
    return originalHudPx(30f + 12f + entries, scale)
}
