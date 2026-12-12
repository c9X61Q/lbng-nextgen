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

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HumanActionClockTest {

    private companion object {
        const val MS = 1_000_000L
    }

    @Test
    fun `each completed action waits for the base and the next sampled delay`() {
        val delays = ArrayDeque(listOf(30, 55, 70))
        val clock = HumanActionClock(baseDelay = { 0 }, jitter = { delays.removeFirst() })

        assertTrue(clock.isReady(1_000L * MS))
        clock.markAction(1_000L * MS)
        assertFalse(clock.isReady(1_000L * MS + 29L * MS))
        assertTrue(clock.isReady(1_000L * MS + 30L * MS))

        clock.markAction(2_000L * MS)
        assertFalse(clock.isReady(2_000L * MS + 54L * MS))
        assertTrue(clock.isReady(2_000L * MS + 55L * MS))

        clock.markAction(3_000L * MS)
        assertFalse(clock.isReady(3_000L * MS + 69L * MS))
        assertTrue(clock.isReady(3_000L * MS + 70L * MS))
    }

    @Test
    fun `reset permits a new sequence immediately`() {
        val clock = HumanActionClock(baseDelay = { 10 }, jitter = { 50 })
        clock.markAction(100L * MS)
        assertFalse(clock.isReady(150L * MS))

        clock.reset()
        assertTrue(clock.isReady(101L * MS))
    }
}
