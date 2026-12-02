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

import kotlin.test.Test
import kotlin.test.assertEquals

class OriginalHudLayoutTest {

    @Test
    fun `upstream CSS pixels become GUI units before the renderer applies GUI scale`() {
        assertEquals(10.5f, originalHudPx(14f))
        assertEquals(15.75f, originalHudPx(14f, 1.5f))
        assertEquals(3f, originalHudPx(4f))
        assertEquals(240f, originalHudPx(OriginalHudMetrics.NOTIFICATION_OUTER_WIDTH))
    }

    @Test
    fun `arraylist rows have independent upstream widths and no card header`() {
        val rows = originalArrayListRows(
            listOf("Short" to null, "VeryLongModule" to "Rage"),
            right = 320f,
            top = 8f,
            lineHeight = originalHudPx(17f),
        ) { it.length.toFloat() * originalHudPx(7f) }

        assertEquals(2, rows.size)
        assertEquals("VeryLongModule", rows[0].name)
        assertEquals(320f, rows[0].right)
        assertEquals(originalHudPx(7f * "VeryLongModule Rage".length + 20f), rows[0].width)
        assertEquals(originalHudPx(27f), rows[0].height)
        assertEquals(8f + originalHudPx(27f), rows[1].top)
    }

    @Test
    fun `keybind height follows content without empty space`() {
        assertEquals(48f, originalKeybindHeight(0))
        assertEquals(44.25f, originalKeybindHeight(1))
        assertEquals(60.75f, originalKeybindHeight(2))
    }

    @Test
    fun `bundled HUD artwork is the upstream keyboard and notification artwork`() {
        listOf(
            "keybinds",
            "notification-toggle",
            "notification-success",
            "notification-error",
            "notification-info",
        ).forEach { name ->
            val resource = javaClass.getResource("/assets/liquidbounce/textures/hud/$name.png")
                ?: error("Missing upstream HUD artwork: $name")
            val signature = resource.openStream().use { it.readNBytes(8) }
            assertEquals(listOf(137, 80, 78, 71, 13, 10, 26, 10), signature.map { it.toInt() and 0xff })
        }
    }

    @Test
    fun `notifications retain the upstream dimensions including horizontal padding`() {
        assertEquals(300f, OriginalHudMetrics.NOTIFICATION_WIDTH)
        assertEquals(320f, OriginalHudMetrics.NOTIFICATION_OUTER_WIDTH)
        assertEquals(40f, OriginalHudMetrics.NOTIFICATION_ICON)
        assertEquals(10f, OriginalHudMetrics.NOTIFICATION_PADDING)
        assertEquals(60f, OriginalHudMetrics.NOTIFICATION_HEIGHT)
    }
}
