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

/**
 * The flat layout is one row: the main card anchored to the left edge, then the categories the player switched on.
 *
 * These tests describe what a player depends on rather than the arithmetic behind it: the main card keeps the leftmost
 * place at every resolution, cards stand side by side in the order they were opened, the row fits the window by
 * shrinking, and a row that cannot shrink any further is pannable rather than cut off.
 */
class FlatGridLayoutTest {

    /** A 1920x1080 window at GUI scale 2, a normal desktop case. */
    private val wideWidth = 960f
    private val wideHeight = 540f

    private fun rowRightEdge(grid: FlatGridLayout.Result, count: Int): Float =
        grid.originX + FlatGridLayout.rowWidth(count) * grid.scale

    @Test
    fun `the main card is anchored to the left edge`() {
        for (count in listOf(1, 2, 5, 9)) {
            for (width in listOf(320f, 427f, 640f, 960f, 1280f)) {
                val grid = FlatGridLayout.solve(width, 540f, count, userScale = 1f)
                assertEquals(
                    FlatGridLayout.GAP, grid.originX, 0.01f,
                    "the row did not start at the left margin for $count cards in a $width window",
                )
            }
        }
    }

    @Test
    fun `a row that fits keeps the designed scale and shows every card`() {
        val grid = FlatGridLayout.solve(wideWidth, wideHeight, 3, userScale = 1f)

        // Three 248-unit cards plus two gaps is 772 units, which fits a 960-unit window without shrinking.
        assertEquals(1f, grid.scale)
        assertEquals(0f, grid.panRange)
        assertTrue(rowRightEdge(grid, 3) <= wideWidth, "the row runs off the right edge")
    }

    @Test
    fun `columns are stretched to the window height`() {
        val grid = FlatGridLayout.solve(wideWidth, wideHeight, 3, userScale = 1f)
        val available = wideHeight - FlatGridLayout.HEADER_SPACE - FlatGridLayout.FOOTER_SPACE

        // The card's design height is whatever fills the window at this scale; that is what makes them columns rather
        // than cards floating in it.
        assertEquals(available / grid.scale, grid.cardHeight, 0.5f)
        assertTrue(
            grid.originY + grid.cardHeight * grid.scale <= wideHeight + 0.01f,
            "the columns run past the window's bottom edge",
        )
    }

    @Test
    fun `a wide row shrinks to fit instead of spilling past the window`() {
        val grid = FlatGridLayout.solve(wideWidth, wideHeight, 6, userScale = 1f)

        assertTrue(grid.scale < 1f, "six cards cannot fit 960 units at the designed width")
        assertTrue(grid.scale >= FlatGridLayout.MIN_SCALE, "the row shrank below the readability floor")
        assertTrue(rowRightEdge(grid, 6) <= wideWidth + 0.01f, "the shrunken row still overflows")
    }

    @Test
    fun `a row past the readability floor becomes pannable`() {
        // Nine cards at the floor are wider than a narrow window; the player reaches the rest by panning.
        val grid = FlatGridLayout.solve(320f, 480f, 9, userScale = 1f)

        assertEquals(FlatGridLayout.MIN_SCALE, grid.scale, 0.001f)
        assertTrue(grid.panRange > 0f, "the overflowing row is not pannable")
        val panned = FlatGridLayout.solve(320f, 480f, 9, userScale = 1f, pan = grid.panRange)
        assertEquals(FlatGridLayout.GAP - grid.panRange, panned.originX, 0.01f)
    }

    @Test
    fun `cards are placed in a row in slot order`() {
        // The main card owns slot 0 and every category one slot further right.
        assertEquals(0f, FlatGridLayout.slotX(0))
        assertEquals(CardLayout.CARD_WIDTH + FlatGridLayout.GAP, FlatGridLayout.slotX(1))
        assertEquals(2 * (CardLayout.CARD_WIDTH + FlatGridLayout.GAP), FlatGridLayout.slotX(2))
    }

    @Test
    fun `the player scale magnifies and shrinks the row`() {
        val large = FlatGridLayout.solve(wideWidth, wideHeight, 3, userScale = 2f)
        val small = FlatGridLayout.solve(wideWidth, wideHeight, 3, userScale = 0.5f)

        assertTrue(large.scale > small.scale, "the scale setting did not change the row's size")
        assertTrue(small.cardHeight > large.cardHeight, "a smaller row should stretch its columns further")
    }
}
