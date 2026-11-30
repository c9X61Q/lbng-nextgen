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
import kotlin.test.assertTrue

class NativeMusicCardTest {

    @Test
    fun `a short queue does not scroll`() {
        assertEquals(0f, WorldMusicCard.maxScroll(2))
        assertEquals(0f, WorldMusicCard.clampScroll(-40f, 2))
        assertEquals(0f, WorldMusicCard.clampScroll(40f, 2))
    }

    @Test
    fun `a long queue scrolls inside its viewport`() {
        val max = WorldMusicCard.maxScroll(40)
        assertTrue(max > 0f)
        assertEquals(0f, WorldMusicCard.clampScroll(-10f, 40))
        assertEquals(max, WorldMusicCard.clampScroll(max + 10f, 40))
    }

    @Test
    fun `the resize scale follows the pointer and stays inside its bounds`() {
        assertEquals(1f, resizedCardScale(1f, 100.0, 100.0))
        assertEquals(1.5f, resizedCardScale(1f, 100.0, 150.0))
        assertEquals(0.65f, resizedCardScale(1f, 100.0, 10.0))
        assertEquals(1.6f, resizedCardScale(1f, 100.0, 900.0))
        // A degenerate start distance must not divide by zero.
        assertEquals(1f, resizedCardScale(1f, 0.0, 250.0))
    }
}
