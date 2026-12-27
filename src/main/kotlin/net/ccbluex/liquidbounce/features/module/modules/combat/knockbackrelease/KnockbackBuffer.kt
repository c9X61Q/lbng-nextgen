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

/** The caller serializes access from the packet and client threads. */
internal class KnockbackBuffer {
    private val slots = arrayOfNulls<Vec3>(CAPACITY)
    private val prepared = ArrayDeque<Int>(CAPACITY)

    val isFull: Boolean
        get() = slots.all { it != null }

    val hasPrepared: Boolean
        get() = prepared.isNotEmpty()

    fun add(vector: Vec3) {
        val index = slots.indexOfFirst { it == null }
        check(index >= 0)
        // Packet listeners can mutate the original Vec3 after we have read it.
        slots[index] = Vec3(vector.x, vector.y, vector.z)
    }

    fun hasSlot(number: Int): Boolean = slots.getOrNull(number - 1) != null

    fun toggle(number: Int) {
        val index = number - 1
        if (!prepared.remove(index)) {
            prepared.addFirst(index)
        }
    }

    fun rows(): List<Row> = buildList {
        for (index in prepared) {
            add(Row(index + 1, checkNotNull(slots[index]), true))
        }
        slots.forEachIndexed { index, vector ->
            if (vector != null && index !in prepared) {
                add(Row(index + 1, vector, false))
            }
        }
    }

    fun release(): Vec3 {
        var sum = Vec3.ZERO
        for (index in prepared) {
            sum = sum.add(checkNotNull(slots[index]))
            slots[index] = null
        }
        prepared.clear()
        return sum
    }

    fun clear() {
        slots.fill(null)
        prepared.clear()
    }

    data class Row(val number: Int, val vector: Vec3, val prepared: Boolean)

    companion object {
        const val CAPACITY = 6
    }
}
