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
package net.ccbluex.liquidbounce.features.hud

import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.mc

/**
 * The key display: a small keyboard cluster that sinks as the player types.
 *
 * Layout is the standard movement cluster - one key on top, three under it, the wide bar below, and the modifiers
 * above - because that is the shape every player already knows by hand. Reading it therefore takes no thought: a
 * glance tells which direction is held while the player is busy doing something else.
 *
 * A held key is *darker*, not brighter. The neutral state is the HUD's glass and white type; pressing a key sinks it
 * into the pane. A bright highlight would compete with the game for attention at exactly the moment the player is
 * looking at the world rather than at the interface.
 */
internal object HudKeystrokes {

    private const val KEY = 17f
    private const val WIDE_KEY = 27f
    private const val GAP = 3f
    private const val RADIUS = 4f

    /** How far the space bar extends past the row above it, per side. */
    private const val OVERHANG = 3f

    private const val PRESENCE = 0.92f

    /** Draws the cluster with its bottom-left corner at ([left], [bottom]). */
    fun render(
        paint: HudPaint,
        left: Float,
        bottom: Float,
        showSpace: Boolean,
        showModifiers: Boolean,
    ) {
        val options = mc.options
        val rowWidth = KEY * 3 + GAP * 2
        val barWidth = rowWidth + OVERHANG * 2

        val rows = buildList {
            if (showModifiers) add(2)
            add(1)
            add(1)
            if (showSpace) add(1)
        }
        var y = bottom - KEY * rows.size - GAP * (rows.size - 1)

        if (showModifiers) {
            var x = left
            key(paint, "SHIFT", x, y, WIDE_KEY, options.keyShift.isDown)
            x += WIDE_KEY + GAP
            key(paint, "CTRL", x, y, WIDE_KEY, options.keySprint.isDown)
            y += KEY + GAP
        }

        key(paint, "W", left + (rowWidth - KEY) / 2f, y, KEY, options.keyUp.isDown)
        y += KEY + GAP

        var x = left
        key(paint, "A", x, y, KEY, options.keyLeft.isDown)
        x += KEY + GAP
        key(paint, "S", x, y, KEY, options.keyDown.isDown)
        x += KEY + GAP
        key(paint, "D", x, y, KEY, options.keyRight.isDown)
        y += KEY + GAP

        if (showSpace) {
            key(paint, "SPACE", left - OVERHANG, y, barWidth, options.keyJump.isDown)
        }
    }

    /** One keycap. A held key changes material, not just tint, so the state reads on any background. */
    private fun key(
        paint: HudPaint,
        label: String,
        left: Float,
        top: Float,
        width: Float,
        down: Boolean,
    ) {
        val right = left + width
        val bottom = top + KEY
        paint.graphics.drawRoundedRect(
            left, top, right, bottom, RADIUS,
            (if (down) HELD_FILL else GLASS_FILL).fade(PRESENCE),
            outlineColor = (if (down) HELD_EDGE else EDGE).fade(PRESENCE),
            outlineWidth = 1f,
        )

        val labelWidth = paint.width(label)
        paint.text(
            label,
            right - (width + labelWidth) / 2f,
            top + (KEY - paint.lineHeight) / 2f,
            (if (down) HELD_INK else INK).fade(PRESENCE),
        )
    }

    private val GLASS_FILL = Color4b(0x1AFFFFFF)
    private val EDGE = Color4b(0x40FFFFFF)
    private val INK = Color4b(0xFFFFFFFF.toInt())

    /** A held key: a sunken well in the same footprint, with type that steps back with it. */
    private val HELD_FILL = Color4b(0x8C000000.toInt())
    private val HELD_EDGE = Color4b(0x2EFFFFFF)
    private val HELD_INK = Color4b(0xB3B4BCCA.toInt())
}
