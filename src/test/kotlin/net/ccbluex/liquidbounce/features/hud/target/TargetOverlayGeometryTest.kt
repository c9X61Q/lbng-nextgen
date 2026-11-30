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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TargetOverlayGeometryTest {

    @Test
    fun `name tag has a two to one face and three row layout`() {
        val layout = TargetOverlayGeometry.nameTag(1f, 640f, 360f)

        assertEquals(120f, layout.width)
        assertEquals(60f, layout.height)
        assertEquals(45f, layout.faceSize)
        assertTrue(layout.faceX < layout.width / 2f)
        assertTrue(layout.faceX + layout.faceSize < layout.width / 2f)
        assertEquals(layout.width / 2f + 4f, layout.contentX)
        assertEquals(20f, layout.rowHeight)
    }

    @Test
    fun `name tag fits narrow and short GUI viewports`() {
        val layout = TargetOverlayGeometry.nameTag(1.6f, 100f, 60f)

        assertTrue(layout.width <= 90f)
        assertTrue(layout.height <= 30f)
        assertEquals(2f, layout.width / layout.height)
        assertEquals(layout.width * 0.375f, layout.faceSize)
    }

    @Test
    fun `target HUD is centered on its projected collision box anchor`() {
        assertEquals(130f, TargetOverlayGeometry.centeredTop(160f, 60f))
    }

    @Test
    fun `the size setting is a fraction of the reference plate`() {
        // The default draws half of the plate the overlays were designed at: a small tag over the head rather than a
        // panel, while the top of the slider still reaches the old full size.
        assertEquals(0.5f, TargetOverlayGeometry.scaleOf(0.20f), 1e-4f)
        assertEquals(1.5f, TargetOverlayGeometry.scaleOf(0.60f), 1e-4f)
        assertEquals(0.025f, TargetOverlayGeometry.scaleOf(0.01f), 1e-4f)
    }
}
