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

/** Opening order and grid columns of the cards in one world-space ClickGUI session. */
internal class WorldCardLayout {
    private val openCategories = linkedMapOf<String, Int>()
    private var nextOpeningOrder = 1

    fun cards(): List<String> = listOf(SEARCH_CARD) + openCategories.keys

    fun setVisible(category: String, visible: Boolean): Boolean {
        if (category == SEARCH_CARD) return false
        if (visible) {
            if (category in openCategories) return false
            openCategories[category] = nextOpeningOrder++
        } else {
            if (openCategories.remove(category) == null) return false
        }
        return true
    }

    fun slotOf(category: String): Int? {
        if (category == SEARCH_CARD) return 0
        if (category !in openCategories) return null
        // Slots describe the visible row, not a permanent opening number. Closing a card therefore compacts both
        // sides instead of leaving an empty cell between main and the remaining categories.
        val visibleOrder = openCategories.entries.sortedBy { it.value }.indexOfFirst { it.key == category } + 1
        return if (visibleOrder % 2 == 1) {
            -((visibleOrder + 1) / 2)
        } else {
            visibleOrder / 2
        }
    }
}
