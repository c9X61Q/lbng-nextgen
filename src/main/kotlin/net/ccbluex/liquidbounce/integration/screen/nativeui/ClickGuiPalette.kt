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

import net.ccbluex.liquidbounce.render.engine.type.Color4b

/**
 * Accents of the native ClickGUI.
 *
 * The material itself is neutral and lives in [LiquidGlass]; this file only decides which single hue a category is
 * allowed to light up with. Hues are never blended into one another - a highlight is one accent at one alpha, and
 * nothing else - which is what keeps the palette reading as a few distinct lights instead of a gradient wash.
 *
 * The colours follow the system palette: a natural blue, an indigo, a warm orange and a mint, all at the saturation an
 * icon would use rather than a neon sign.
 */
internal object ClickGuiPalette {

    val blue = Color4b(0xFF0A84FF.toInt())
    val indigo = Color4b(0xFF5E5CE6.toInt())
    val pink = Color4b(0xFFFF375F.toInt())
    val orange = Color4b(0xFFFF9F0A.toInt())
    val mint = Color4b(0xFF32D74B.toInt())
    val teal = Color4b(0xFF40C8E0.toInt())
    val sand = Color4b(0xFFE8C07D.toInt())

    /** Accent for a module category, stable across sessions. */
    fun accentFor(category: String): Color4b = when (category.lowercase()) {
        "combat" -> pink
        "player" -> orange
        "movement" -> mint
        "render" -> blue
        "world" -> teal
        "misc" -> indigo
        "exploit" -> pink
        "fun" -> sand
        else -> blue
    }
}
