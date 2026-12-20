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

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals

class MusicRequestSlotTest {
    @Test
    fun `a slower playlist cannot replace the latest selection`() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val slot = MusicRequestSlot(scope)
            val played = mutableListOf<String>()
            lateinit var first: Continuation<String>
            slot.submit({ suspendCoroutine { first = it } }) { value: String -> played += value }
            slot.submit({ "second" }) { played += it }
            first.resume("first")
            assertEquals(listOf("second"), played)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `leaving a tab or closing the screen drops a late response`() {
        for (closeScreen in listOf(false, true)) {
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
            try {
                val slot = MusicRequestSlot(scope)
                val played = mutableListOf<String>()
                lateinit var first: Continuation<String>
                slot.submit({ suspendCoroutine { first = it } }) { value: String -> played += value }
                if (closeScreen) scope.cancel() else slot.cancel()
                first.resume("late")
                assertEquals(emptyList(), played)
            } finally {
                scope.cancel()
            }
        }
    }
}
