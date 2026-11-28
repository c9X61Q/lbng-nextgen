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

internal object TargetOverlayGeometry {

    /**
     * How far the whole plate is scaled, per unit of the `Size` setting.
     *
     * The setting is a fraction of the plate the overlays were designed at rather than a raw multiplier, because a raw
     * `0.20` would draw 1.8 pixel text that nobody can read. At this factor the default `0.20` draws half the design
     * plate - a small tag over the head - and the top of the slider `0.60` reaches one and a half times it, which still
     * covers the full size the old `0.6 - 1.6` range offered.
     */
    const val SIZE_REFERENCE = 2.5f

    /** Plate scale for a `Size` setting value. */
    fun scaleOf(size: Float): Float = size * SIZE_REFERENCE

    fun nameTag(requestedScale: Float, viewportWidth: Float, viewportHeight: Float): NameTagLayout {
        val scale = minOf(requestedScale, viewportWidth * 0.9f / 120f, viewportHeight * 0.5f / 60f)
            .coerceAtLeast(0.01f)
        return NameTagLayout(
            scale = scale,
            width = 120f * scale,
            height = 60f * scale,
            faceX = 7.5f * scale,
            faceY = 7.5f * scale,
            faceSize = 45f * scale,
            contentX = 64f * scale,
            contentWidth = 52f * scale,
            rowHeight = 20f * scale,
        )
    }

    fun centeredTop(screenY: Float, height: Float): Float = screenY - height / 2f
}

internal data class NameTagLayout(
    val scale: Float,
    val width: Float,
    val height: Float,
    val faceX: Float,
    val faceY: Float,
    val faceSize: Float,
    val contentX: Float,
    val contentWidth: Float,
    val rowHeight: Float,
)
