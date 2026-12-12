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

/**
 * Geometry of the interface card's rows - the switches for the categories and the client's own controls.
 *
 * The card is stretched to the window in the flat mode and fixed in the world, so one fixed row height cannot serve
 * both: on a short window it pushes the last switches onto the card's rim, where the rounded corner cuts them and a
 * press on the curve lands on nothing. The rows therefore compress together down to a floor, and only when the floor
 * itself does not fit do they start scrolling inside the card.
 *
 * The arithmetic lives here, away from the screen, so the cases that used to be wrong - a 240-unit-tall card from a
 * doubled GUI scale, a stretched card at 1080p - can be checked without a window.
 */
internal object ClickGuiMainRows {
    const val SECTION_GAP = 28f
    private const val FLAT_TOP = 108f

    /** Height of a row. Fixed: the rows scroll inside the card instead of changing their spacing. */
    const val ROW_HEIGHT = 25f

    /** Height of the "CATEGORIES" heading above the first row. */
    const val HEADER = 22f

    /** Where the heading sits in the card. A card too short for that raises it, but never past its own body. */
    const val TOP = 132f

    /** Room left under the last row: the card's corner radius, so no row sits on the curve. */
    const val BOTTOM_SPACE = 20f

    /**
     * @param top design-space y of the heading
     * @param rowHeight height of one row, the same at every card height
     * @param viewportTop/​viewportBottom the band the rows are drawn in
     * @param contentHeight total height of all rows
     */
    class Layout(
        val top: Float,
        val rowHeight: Float,
        val viewportTop: Float,
        val viewportBottom: Float,
        val contentHeight: Float,
        private val sectionAfter: Int?,
    ) {
        /** How far the rows must scroll to reach the last one; `0` when they all fit. */
        val scrollMax: Float get() = (contentHeight - (viewportBottom - viewportTop)).coerceAtLeast(0f)

        /** Design-space y of row [index] with [scroll] applied. */
        fun rowY(index: Int, scroll: Float): Float = viewportTop - scroll + index * rowHeight +
            if (sectionAfter != null && index >= sectionAfter) SECTION_GAP else 0f
    }

    /**
     * The height of a card cut to fit its rows exactly: heading, search field's band, the rows, and the bottom rim.
     *
     * The flat layout stretches cards to the window, which for a card holding ten switches leaves a long empty body.
     * A list is as tall as it is long, so the interface card is given this height instead - never more than the
     * window allows, in which case it scrolls.
     */
    fun naturalHeight(rowCount: Int, sectionAfter: Int? = null): Float =
        headingTop(sectionAfter) + HEADER + contentHeight(rowCount, sectionAfter) + BOTTOM_SPACE

    fun solve(cardHeight: Float, rowCount: Int, sectionAfter: Int? = null): Layout {
        // Rows keep their spacing at every card height; a card that cannot show them all scrolls, which is what keeps
        // a switch from moving under a pointer aimed at it, and the list from changing rhythm with the window.
        // The heading needs one row's worth of room under it to be worth drawing; on a card that short it moves up
        // instead of pushing the band off the bottom, where nothing could be pressed.
        val top = headingTop(sectionAfter)
            .coerceAtMost((cardHeight - HEADER - BOTTOM_SPACE - ROW_HEIGHT).coerceAtLeast(0f))
        val bandTop = top + HEADER
        val bandBottom = cardHeight - BOTTOM_SPACE
        return Layout(top, ROW_HEIGHT, bandTop, bandBottom, contentHeight(rowCount, sectionAfter), sectionAfter)
    }

    private fun headingTop(sectionAfter: Int?) = if (sectionAfter == null) TOP else FLAT_TOP

    private fun contentHeight(rowCount: Int, sectionAfter: Int?) =
        rowCount.coerceAtLeast(1) * ROW_HEIGHT + if (sectionAfter == null) 0f else SECTION_GAP
}
