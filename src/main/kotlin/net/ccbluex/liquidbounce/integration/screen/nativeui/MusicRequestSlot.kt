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
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** Owns requests from one section of the music window; called from the screen's dispatcher. */
internal class MusicRequestSlot(private val scope: CoroutineScope) {
    private var pending: Job? = null
    val isActive: Boolean get() = pending?.isActive == true

    fun cancel() {
        pending?.cancel()
        pending = null
    }

    fun <T> submit(fetch: suspend () -> T, publish: (T) -> Unit) {
        cancel()
        pending = scope.launch {
            val result = fetch()
            // A provider may return after cancellation, including when the screen itself has closed.
            ensureActive()
            publish(result)
        }
    }
}
