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
package net.ccbluex.liquidbounce.features.module.modules.combat.knockbackrelease

import net.minecraft.world.phys.Vec3
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class KnockbackBufferTest {
    @Test
    fun `the last prepared slot goes first while keeping its original number`() {
        val buffer = KnockbackBuffer()
        repeat(3) { buffer.add(Vec3(0.0, 1.0, 0.0)) }

        buffer.toggle(3)
        buffer.toggle(2)
        assertEquals(listOf(2, 3, 1), buffer.rows().map { it.number })
        assertEquals(listOf(true, true, false), buffer.rows().map { it.prepared })

        buffer.toggle(2)
        assertEquals(listOf(3, 1, 2), buffer.rows().map { it.number })
    }

    @Test
    fun `release adds every prepared impulse and frees only its slots`() {
        val buffer = KnockbackBuffer()
        buffer.add(Vec3(1.0, 0.5, -1.0))
        buffer.add(Vec3(5.0, 5.0, 5.0))
        buffer.add(Vec3(-0.5, 0.25, 2.0))
        buffer.toggle(1)
        buffer.toggle(3)

        assertEquals(Vec3(0.5, 0.75, 1.0), buffer.release())
        assertEquals(listOf(2), buffer.rows().map { it.number })
        assertFalse(buffer.hasPrepared)
        assertEquals(Vec3.ZERO, buffer.release())

        buffer.add(Vec3(1.0, 0.0, 0.0))
        assertEquals(listOf(1, 2), buffer.rows().map { it.number })
    }

    @Test
    fun `clearing a full queue also clears its prepared IDs`() {
        val buffer = KnockbackBuffer()
        repeat(KnockbackBuffer.CAPACITY) { buffer.add(Vec3(0.0, 1.0, 0.0)) }
        buffer.toggle(6)
        assertTrue(buffer.isFull)

        buffer.clear()
        assertFalse(buffer.isFull)
        assertFalse(buffer.hasPrepared)
        assertTrue(buffer.rows().isEmpty())
        assertFalse(buffer.hasSlot(6))
    }
}
