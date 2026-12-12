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
package net.ccbluex.liquidbounce.utils.clicking

internal class HumanActionClock(
    private val baseDelay: () -> Int,
    private val jitter: () -> Int,
) {
    private var lastActionAt = 0L
    private var nextJitter = 0

    fun isReady(now: Long): Boolean = (now - lastActionAt) / NANOS_PER_MS >= baseDelay() + nextJitter

    fun markAction(now: Long) {
        lastActionAt = now
        nextJitter = jitter().coerceAtLeast(0)
    }

    fun reset() {
        lastActionAt = 0L
        nextJitter = 0
    }

    private companion object {
        const val NANOS_PER_MS = 1_000_000L
    }
}
