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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The interface card's row geometry.
 *
 * The card is stretched to the window, so its height is whatever the player's resolution and GUI scale produce. The
 * rows have to end inside it at every one of those heights: a row drawn on the card's rounded rim is cut by the
 * curve and its switch cannot be pressed. These cases are the heights that actually occur - a card in the world, a
 * stretched card at 1080p, and the short cards a doubled GUI scale produces on a small window.
 */
class ClickGuiMainRowsTest {

    private val categories = 8
    private val rows = categories + 2

    /** The heights that actually occur: a world card, stretched cards, and the short ones a doubled scale gives. */
    private val heights = listOf(
        120f, 162f, 200f, 240f, 300f, 320f, 375f, 394f, 402f, 500f, 620f, 900f,
    )

    @Test
    fun `rows keep one spacing at every card height`() {
        for (height in heights) {
            val layout = ClickGuiMainRows.solve(height, rows)
            assertEquals(
                ClickGuiMainRows.ROW_HEIGHT, layout.rowHeight,
                "the row spacing changed on a $height card",
            )
        }
    }

    @Test
    fun `every row is reachable - visible, or by scrolling`() {
        for (height in heights) {
            val layout = ClickGuiMainRows.solve(height, rows)
            val band = layout.viewportBottom - layout.viewportTop
            assertTrue(band > 0f, "the row band is empty on a $height card")
            if (layout.contentHeight <= band + 0.01f) {
                assertEquals(0f, layout.scrollMax, "a $height card scrolls although its rows fit")
                continue
            }
            assertTrue(layout.scrollMax > 0f, "on a $height card the rows overflow with no way to scroll")
            // Scrolled to the end, the last row has to be inside the band.
            val lastBottom = layout.rowY(rows - 1, layout.scrollMax) + layout.rowHeight
            assertTrue(
                lastBottom <= layout.viewportBottom + 0.01f,
                "the last row never scrolls into view on a $height card",
            )
            // And at rest, the first row is.
            assertEquals(layout.viewportTop, layout.rowY(0, 0f), "the first row does not start at the band's top")
        }
    }

    @Test
    fun `the band stays inside the card at every height`() {
        for (height in heights) {
            val layout = ClickGuiMainRows.solve(height, rows)
            assertTrue(layout.viewportTop > 0f, "the band starts above the card on a $height card")
            assertTrue(
                layout.viewportBottom <= height + 0.01f,
                "the band ends at ${layout.viewportBottom} in a $height card",
            )
        }
    }

    @Test
    fun `a card tall enough shows every row without scrolling`() {
        // Eight categories plus the music switch and the desk pet's row, at the fixed spacing, under the heading.
        val needed = ClickGuiMainRows.TOP + ClickGuiMainRows.HEADER + rows * ClickGuiMainRows.ROW_HEIGHT +
            ClickGuiMainRows.BOTTOM_SPACE
        val layout = ClickGuiMainRows.solve(needed, rows)
        assertEquals(0f, layout.scrollMax, "a card cut to fit still scrolls")
        assertEquals(ClickGuiMainRows.TOP, layout.top, "the heading moved on a card with room")
    }

    @Test
    fun `a short card raises the heading rather than dropping rows`() {
        val layout = ClickGuiMainRows.solve(150f, rows)
        assertTrue(layout.top < ClickGuiMainRows.TOP, "the heading should rise on a short card")
        assertTrue(layout.top >= 0f, "the heading left the card")
        // Nothing is dropped: the rows are all there, reached by scrolling.
        assertEquals(rows * ClickGuiMainRows.ROW_HEIGHT, layout.contentHeight)
        assertTrue(layout.scrollMax > 0f, "a card this short has to scroll")
    }

    @Test
    fun `scrolling by the maximum reveals the bottom of the list and no further`() {
        val layout = ClickGuiMainRows.solve(240f, rows)
        val lastBottom = layout.rowY(rows - 1, layout.scrollMax) + layout.rowHeight
        assertTrue(
            abs(lastBottom - layout.viewportBottom) < 0.5f,
            "scrolling to the end left the list at $lastBottom in a band ending at ${layout.viewportBottom}",
        )
    }

    @Test
    fun `flat client section has room for a heading and its last row scrolls into view`() {
        for (height in heights) {
            val layout = ClickGuiMainRows.solve(height, rows, sectionAfter = categories)
            val lastCategoryBottom = layout.rowY(categories - 1, 0f) + layout.rowHeight
            assertEquals(ClickGuiMainRows.SECTION_GAP, layout.rowY(categories, 0f) - lastCategoryBottom)
            assertTrue(layout.rowY(rows - 1, layout.scrollMax) + layout.rowHeight <= layout.viewportBottom)
        }
    }
}
