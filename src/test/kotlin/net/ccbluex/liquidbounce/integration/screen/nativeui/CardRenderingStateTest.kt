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
import kotlin.test.assertNull

class CardRenderingStateTest {

    @Test
    fun `only module rows intersecting the viewport are painted`() {
        val rows = mutableListOf<Int>()

        forEachVisibleCardRow(100, rowHeight = 34f, scroll = 170f, viewportHeight = 70f) { index, _ ->
            rows += index
        }

        assertEquals(listOf(4, 5, 6, 7), rows)
    }

    @Test
    fun `world text measurement is shared and bounded`() {
        var measurements = 0
        val cache = TextMeasurementCache(capacity = 4) { text, scale ->
            measurements++
            text.length * scale
        }

        repeat(20) {
            assertEquals(60f, cache.width("CrystalAura2", 5f))
        }
        assertEquals(1, measurements)

        repeat(10) { cache.width("module-$it", 1f) }
        cache.width("CrystalAura2", 5f)
        assertEquals(12, measurements)
    }

    @Test
    fun `an action only belongs to the card that painted it`() {
        val actions = listOf(
            ActionRegion(SEARCH_CARD, "main:category:Combat", CardRect(10f, 100f, 230f, 130f)),
            ActionRegion("Settings", "pet", CardRect(10f, 100f, 230f, 130f)),
        )

        assertEquals("pet", actionAt(actions, "Settings", 50f, 110f)?.id)
        assertEquals("main:category:Combat", actionAt(actions, SEARCH_CARD, 50f, 110f)?.id)
        assertNull(actionAt(actions, "Combat", 50f, 110f))
    }
}
