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
 * Geometry of the flat ClickGUI.
 *
 * The interface is one row of cards: the main card first, then every category the player chose to show, in category
 * order. That is the whole layout rule - a card is placed to the right of the cards before it - and it is what makes
 * the interface predictable: showing a category never moves the ones already open, and a card the player dragged
 * keeps the place it was dragged to on top of its slot.
 *
 * The row is fitted to the window rather than the window to the row, and it is anchored to the left edge: the main
 * card is where the player builds the interface, so it holds the leftmost place at every resolution. The scale shrinks
 * until the row fits the width, down to [MIN_SCALE]; below that the row would be unreadable, so it is left at the floor
 * and becomes wider than the window, which [panRange] reports so the caller can let the player push it sideways. Each
 * card is stretched to the window's height at that scale, so the columns always end on one line.
 */
internal object FlatGridLayout {

    /** The smallest scale the row is allowed to shrink to before it starts spilling past the window. */
    const val MIN_SCALE = 0.42f

    const val GAP = 14f

    /** Room above the row for the floating search field. */
    const val HEADER_SPACE = 56f

    /** Room under the row for the status line. */
    const val FOOTER_SPACE = 22f

    /**
     * @param scale design unit to GUI unit
     * @param originX left edge of the row, in GUI units
     * @param originY top edge of the row, in GUI units
     * @param cardHeight design-space height each card is stretched to
     * @param panRange how far the row may be pushed to the left before its last card is unreachable, `0` when it fits
     */
    data class Result(
        val scale: Float,
        val originX: Float,
        val originY: Float,
        val cardHeight: Float,
        val panRange: Float,
    )

    /** Width [count] cards occupy in design units, gaps included. */
    fun rowWidth(count: Int): Float =
        count.coerceAtLeast(1) * CardLayout.CARD_WIDTH + (count.coerceAtLeast(1) - 1) * GAP

    /**
     * Solves the row for a window of [width]x[height] GUI units holding [cardCount] cards, already panned left by
     * [pan].
     *
     * @param designHeight the height the cards want in design units - the interface card's own list. The scale is
     * capped by it as well as by the width: with a high GUI scale the window is short in GUI units, and a row that
     * only fitted horizontally would be given a card too short for its switches, which then scrolls behind a nearly
     * empty pane. Shrinking the whole row instead keeps every card whole and every switch on it.
     */
    fun solve(
        width: Float,
        height: Float,
        cardCount: Int,
        userScale: Float,
        pan: Float = 0f,
        designHeight: Float = 0f,
    ): Result {
        val count = cardCount.coerceAtLeast(1)
        val availableWidth = (width - GAP * 2f).coerceAtLeast(1f)
        val availableHeight = (height - HEADER_SPACE - FOOTER_SPACE).coerceAtLeast(1f)
        val designWidth = rowWidth(count)

        // Fit the row to the window: shrink below the designed size when the cards do not fit side by side, but never
        // past the readability floor. A row that still does not fit at the floor is panned instead.
        val fittedWidth = (availableWidth / designWidth).coerceAtMost(1f)
        val fittedHeight = if (designHeight > 0f) {
            (availableHeight / designHeight).coerceAtMost(1f)
        } else {
            1f
        }
        val fitted = minOf(fittedWidth, fittedHeight)
        val scale = (maxOf(fitted, MIN_SCALE) * userScale.coerceIn(0.5f, 2f)).coerceAtLeast(0.05f)

        val rowWidthPx = designWidth * scale
        val panRange = (rowWidthPx - availableWidth).coerceAtLeast(0f)
        val panned = pan.coerceIn(0f, panRange)

        // The row is anchored to the left edge: the main card is where the player builds the interface, so it keeps
        // the leftmost place at every resolution instead of drifting to the middle of a wide window. A row too wide
        // to fit is pushed left by the player, which is what [pan] is.
        val originX = GAP - panned
        val cardHeight = (availableHeight / scale)
            .coerceAtLeast(CardLayout.VIEWPORT_TOP + CardLayout.MODULE_ROW_HEIGHT * 2f)

        return Result(scale, originX, HEADER_SPACE, cardHeight, panRange)
    }

    /** Design-space x of card [index] in the row. */
    fun slotX(index: Int): Float = index * (CardLayout.CARD_WIDTH + GAP)
}
