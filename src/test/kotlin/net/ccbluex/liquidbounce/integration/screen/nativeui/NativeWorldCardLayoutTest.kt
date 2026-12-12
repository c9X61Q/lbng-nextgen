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
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativeWorldCardLayoutTest {

    @Test
    fun `world layout starts with main only`() {
        val layout = WorldCardLayout()

        assertEquals(listOf(SEARCH_CARD), layout.cards())
        assertEquals(0, layout.slotOf(SEARCH_CARD))
        assertNull(layout.slotOf("Combat"))
    }

    @Test
    fun `categories alternate left and right in opening order`() {
        val layout = WorldCardLayout()

        assertTrue(layout.setVisible("Combat", true))
        assertTrue(layout.setVisible("Movement", true))
        assertTrue(layout.setVisible("Render", true))
        assertTrue(layout.setVisible("World", true))

        assertEquals(listOf(SEARCH_CARD, "Combat", "Movement", "Render", "World"), layout.cards())
        assertEquals(-1, layout.slotOf("Combat"))
        assertEquals(1, layout.slotOf("Movement"))
        assertEquals(-2, layout.slotOf("Render"))
        assertEquals(2, layout.slotOf("World"))
    }

    @Test
    fun `closing preserves placed cards and reopening appends in opening order`() {
        val layout = WorldCardLayout()
        layout.setVisible("Combat", true)
        layout.setVisible("Movement", true)
        layout.setVisible("Render", true)

        assertTrue(layout.setVisible("Movement", false))
        assertFalse(layout.setVisible("Movement", false))
        assertEquals(listOf(SEARCH_CARD, "Combat", "Render"), layout.cards())
        assertEquals(-2, layout.slotOf("Render"))

        layout.setVisible("Movement", true)
        assertEquals(listOf(SEARCH_CARD, "Combat", "Render", "Movement"), layout.cards())
        assertEquals(1, layout.slotOf("Movement"))
        assertFalse(layout.setVisible("Movement", true))
    }
}
