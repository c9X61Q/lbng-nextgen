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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TargetOverlayGeometryTest {

    @Test
    fun `the entire local size slider works including both sides of the default`() {
        val scales = (1..60).map { TargetOverlayGeometry.scaleOf(it / 100f) }
        assertTrue(scales.zipWithNext().all { (a, b) -> a < b })
        assertEquals(1f, TargetOverlayGeometry.scaleOf(0.20f))
        assertEquals(1.5f, scales.last())
    }

    @Test
    fun `long titles fit the right half on narrow screens without covering the crosshair`() {
        for (face in listOf(true, false)) {
            for (hp in listOf(true, false)) {
                val card = requireNotNull(TargetOverlayGeometry.card(320, 240, 1.5f, 1000f, face, hp))
                assertTrue(card.x >= 172f && card.x + card.width <= 316f)
                assertTrue(card.y >= 132f && card.y + card.height <= 200f)
                assertTrue(card.textWidth > 50f)
                assertTrue(card.textX + card.textWidth <= card.x + card.width)
            }
        }
    }

    @Test
    fun `a short window still fits the card including its entrance and shadow`() {
        val card = requireNotNull(TargetOverlayGeometry.card(180, 100, 1.5f, 1000f, true, true))
        assertTrue(card.scale >= 0.60f)
        assertTrue(card.x + card.width <= 176f)
        assertTrue(card.y + card.height + 5.5f * card.scale <= 96f)
    }

    @Test
    fun `a viewport with no room for a readable card draws nothing`() {
        assertNull(TargetOverlayGeometry.card(72, 48, 1.5f, 1000f, true, true))
    }

    @Test
    fun `removing details reclaims space instead of leaving empty rows`() {
        val full = requireNotNull(TargetOverlayGeometry.card(640, 360, 1f, 74f, true, true))
        val plain = requireNotNull(TargetOverlayGeometry.card(640, 360, 1f, 74f, false, false))
        assertTrue(plain.height < full.height && plain.width < full.width)
        assertEquals(plain.textWidth, full.textWidth)
        assertEquals(plain.x, full.x)
    }

    @Test
    fun `name tags stay above the anchor and collision checks include a gap`() {
        val tag = TargetOverlayGeometry.tag(70f, 40f, 60f, 1f)
        assertEquals(40f, tag.x)
        assertTrue(tag.y + tag.height < 40f)
        assertTrue(tag.overlaps(tag.copy(x = tag.x + tag.width + 1f)))
        assertTrue(!tag.overlaps(tag.copy(x = tag.x + tag.width + 4f)))
    }

    @Test
    fun `only explicit displayed health units qualify`() {
        assertEquals(14, VisibleTargetOverlay.parseHealth("14 HP"))
        assertEquals(6, VisibleTargetOverlay.parseHealth("6 生命值"))
        assertEquals(0, VisibleTargetOverlay.parseHealth("0 ❤"))
        for (score in listOf("42", "15 Points", "XP: 12", "HP", "12/20 HP", "999999999999 HP")) {
            assertNull(VisibleTargetOverlay.parseHealth(score))
        }
    }

    @Test
    fun `truncation does not split a combining mark or emoji sequence`() {
        for (cluster in listOf("e\u0301", "👩‍🚀")) {
            val label = TargetOverlayGeometry.fit("猫${cluster}Alex", 3f) {
                it.codePointCount(0, it.length).toFloat()
            }
            assertEquals("猫…", label)
        }
    }

    @Test
    fun `ellipsizing a long label keeps surrogate pairs together and needs few measurements`() {
        var calls = 0
        val text = TargetOverlayGeometry.fit("猫😀" + "x".repeat(500), 3f) {
            calls++
            it.codePointCount(0, it.length).toFloat()
        }
        assertEquals("猫😀…", text)
        assertTrue(calls < 15)
    }
}
