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

import kotlin.math.min
import kotlin.math.roundToInt

internal const val CLIENT_SETTINGS_PANEL = "Settings"

internal object OriginalClickGuiMetrics {
    const val PANEL_WIDTH = 250f
    const val HEADER_HEIGHT = 40f
    const val MAX_MODULE_VIEWPORT = 545f
    const val MODULE_ROW_HEIGHT = 34f
    const val BOOLEAN_SETTING_HEIGHT = 28f
    const val SLIDER_SETTING_HEIGHT = 46f
    const val GENERIC_SETTING_HEIGHT = 34f
    const val PANEL_RADIUS = 5f

    const val SEARCH_WIDTH = 600f
    const val SEARCH_TOP = 70f
    const val SEARCH_INPUT_HEIGHT = 46f
    const val SEARCH_RESULT_HEIGHT = 36f
    const val SEARCH_MAX_RESULTS_HEIGHT = 250f
}

internal class OriginalPanelState(
    val tag: String,
    panelIndex: Int,
) {
    var left = 20f + panelIndex * (OriginalClickGuiMetrics.PANEL_WIDTH + 12f)
    var top = 20f
    var expanded = false
    var scroll = 0f
    var zIndex = 0

    var width = OriginalClickGuiMetrics.PANEL_WIDTH
    var customHeight = 0f
    var heightLimit = Float.MAX_VALUE

    fun viewportHeight(contentHeight: Float): Float =
        min(heightLimit - OriginalClickGuiMetrics.HEADER_HEIGHT,
            if (customHeight > 0f) customHeight - OriginalClickGuiMetrics.HEADER_HEIGHT
            else min(contentHeight, OriginalClickGuiMetrics.MAX_MODULE_VIEWPORT)).coerceAtLeast(0f)

    fun height(contentHeight: Float): Float = OriginalClickGuiMetrics.HEADER_HEIGHT +
        if (expanded) viewportHeight(contentHeight) else 0f

    fun moveTo(
        newLeft: Float,
        newTop: Float,
        viewportWidth: Float,
        viewportHeight: Float,
        contentHeight: Float,
        snapping: Boolean,
        gridSize: Int,
    ) {
        fun snap(value: Float): Float = if (snapping && gridSize > 0) {
            (value / gridSize).roundToInt() * gridSize.toFloat()
        } else {
            value
        }

        left = snap(newLeft).coerceIn(0f, (viewportWidth - width).coerceAtLeast(0f))
        top = snap(newTop).coerceIn(0f, (viewportHeight - height(contentHeight)).coerceAtLeast(0f))
    }
}

internal fun originalPanelOrder(panels: List<OriginalPanelState>): List<OriginalPanelState> =
    panels.sortedBy { it.zIndex }

internal data class OriginalSearchGeometry(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float,
) {
    fun contains(x: Float, y: Float): Boolean =
        x in left..(left + width) && y in top..(top + height)
}

internal fun originalSearchGeometry(
    viewportWidth: Float,
    @Suppress("UNUSED_PARAMETER") viewportHeight: Float,
    resultHeight: Float,
): OriginalSearchGeometry {
    val width = min(OriginalClickGuiMetrics.SEARCH_WIDTH, (viewportWidth - 40f).coerceAtLeast(0f))
    return OriginalSearchGeometry(
        left = (viewportWidth - width) / 2f,
        top = OriginalClickGuiMetrics.SEARCH_TOP,
        width = width,
        height = OriginalClickGuiMetrics.SEARCH_INPUT_HEIGHT + resultHeight.coerceIn(
            0f,
            OriginalClickGuiMetrics.SEARCH_MAX_RESULTS_HEIGHT,
        ),
    )
}

internal fun originalSearchSelection(current: Int, size: Int, direction: Int): Int {
    if (size <= 0) return 0
    return (current + direction).mod(size)
}
