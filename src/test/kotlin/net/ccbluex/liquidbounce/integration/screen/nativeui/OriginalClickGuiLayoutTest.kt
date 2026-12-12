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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class OriginalClickGuiLayoutTest {

    @Test
    fun `panels form a horizontal workspace and start collapsed`() {
        val first = OriginalPanelState("Combat", 1)
        val second = OriginalPanelState("Player", 2)

        assertEquals(282f, first.left)
        assertEquals(20f, first.top)
        assertEquals(544f, second.left)
        assertEquals(20f, second.top)
        assertEquals(250f, first.width)
        assertFalse(first.expanded)
        assertEquals(OriginalClickGuiMetrics.HEADER_HEIGHT, first.height(500f))
    }

    @Test
    fun `expanded panels use the upstream module viewport limit`() {
        val panel = OriginalPanelState("Combat", 0).apply { expanded = true }

        assertEquals(OriginalClickGuiMetrics.HEADER_HEIGHT + 120f, panel.height(120f))
        assertEquals(
            OriginalClickGuiMetrics.HEADER_HEIGHT + OriginalClickGuiMetrics.MAX_MODULE_VIEWPORT,
            panel.height(900f),
        )
    }

    @Test
    fun `dragging snaps and clamps the complete panel to the viewport`() {
        val panel = OriginalPanelState("Combat", 0).apply { expanded = true }

        panel.moveTo(123f, 456f, 640f, 360f, contentHeight = 200f, snapping = true, gridSize = 10)

        assertEquals(120f, panel.left)
        assertEquals(120f, panel.top)

        panel.moveTo(-50f, 900f, 640f, 360f, contentHeight = 200f, snapping = false, gridSize = 10)
        assertEquals(0f, panel.left)
        assertEquals(120f, panel.top)
    }

    @Test
    fun `panel order follows interaction rather than expansion`() {
        val main = OriginalPanelState(SEARCH_CARD, 0).apply { expanded = true }
        val category = OriginalPanelState("Combat", 1).apply { zIndex = 1 }

        assertEquals(listOf(main, category), originalPanelOrder(listOf(category, main)))
    }

    @Test
    fun `search selection wraps in both directions`() {
        assertEquals(2, originalSearchSelection(0, 3, -1))
        assertEquals(0, originalSearchSelection(2, 3, 1))
        assertEquals(0, originalSearchSelection(0, 0, 1))
    }

    @Test
    fun `search geometry matches the upstream floating field`() {
        val geometry = originalSearchGeometry(1280f, 720f, resultHeight = 100f)

        assertEquals(340f, geometry.left)
        assertEquals(70f, geometry.top)
        assertEquals(600f, geometry.width)
        assertEquals(OriginalClickGuiMetrics.SEARCH_INPUT_HEIGHT + 100f, geometry.height)
        assertTrue(geometry.contains(640f, 80f))
    }

    @Test
    fun `every panel has bundled PNG category artwork`() {
        val tags = listOf("combat", "movement", "player", "render", "world", "misc", "exploit", "fun", "settings")
        val pngSignature = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

        for (tag in tags) {
            val path = "/assets/liquidbounce/textures/clickgui/category-$tag.png"
            val stream = assertNotNull(
                javaClass.getResourceAsStream(path), "Missing category artwork: $path",
            )
            stream.use { input ->
                assertTrue(input.readNBytes(8).contentEquals(pngSignature), "Not a PNG: $path")
            }
        }
    }
}
