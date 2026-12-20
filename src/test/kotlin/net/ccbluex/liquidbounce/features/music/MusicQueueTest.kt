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
package net.ccbluex.liquidbounce.features.music

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MusicQueueTest {
    @Test
    fun `removing a playing song does not skip its successor`() {
        val queue = queue(1, 2, 3, 4)
        queue.jumpTo(1)
        queue.removeAt(1)
        assertEquals(3L, queue.next(auto = true)?.id)
        assertEquals(4L, queue.next(auto = true)?.id)
    }

    @Test
    fun `explicit selection after removal cancels pending successor`() {
        val queue = queue(1, 2, 3)
        queue.removeAt(0)
        queue.jumpTo(0)
        assertEquals(3L, queue.next(auto = false)?.id)
    }


    private fun track(id: Long) = MusicTrack(id, "Track $id", listOf("Artist"), "Album", 180_000)

    private fun queue(vararg ids: Long) = MusicQueue(Random(7)).apply {
        replace(ids.map(::track), startAt = 0)
    }

    @Test
    fun `sequential playback stops after the last track`() {
        val queue = queue(1, 2, 3)
        queue.mode = PlaybackMode.SEQUENTIAL

        assertEquals(2L, queue.next(auto = true)?.id)
        assertEquals(3L, queue.next(auto = true)?.id)
        assertNull(queue.next(auto = true), "A finished queue must not start over on its own")
        assertEquals(3L, queue.current?.id)
    }

    @Test
    fun `pressing next at the end wraps around`() {
        val queue = queue(1, 2, 3)
        queue.mode = PlaybackMode.SEQUENTIAL
        queue.next(auto = false)
        queue.next(auto = false)

        assertEquals(1L, queue.next(auto = false)?.id)
    }

    @Test
    fun `repeat one replays the same track when it ends, but next still moves on`() {
        val queue = queue(1, 2)
        queue.mode = PlaybackMode.REPEAT_ONE

        assertEquals(1L, queue.next(auto = true)?.id)
        assertEquals(1L, queue.current?.id)
        assertEquals(2L, queue.next(auto = false)?.id)
    }

    @Test
    fun `repeat all wraps at the end`() {
        val queue = queue(1, 2)
        queue.mode = PlaybackMode.REPEAT_ALL

        assertEquals(2L, queue.next(auto = true)?.id)
        assertEquals(1L, queue.next(auto = true)?.id)
    }

    @Test
    fun `shuffle never repeats the track that just played`() {
        val queue = queue(1, 2, 3, 4)
        queue.mode = PlaybackMode.SHUFFLE

        repeat(20) {
            val current = queue.current
            val next = queue.next(auto = true)
            assertEquals(true, next != null)
            assertEquals(false, next === current, "Shuffle picked the same track twice")
        }
    }

    @Test
    fun `previous wraps to the last track`() {
        val queue = queue(1, 2, 3)

        assertEquals(3L, queue.previous()?.id)
        assertEquals(2L, queue.previous()?.id)
    }

    @Test
    fun `removing the playing track keeps a valid current track`() {
        val queue = queue(1, 2, 3)
        queue.next(auto = false)

        queue.removeAt(1)

        assertEquals(listOf(1L, 3L), queue.tracks.map { it.id })
        // The track that took the removed one's place becomes current, instead of an out-of-range index.
        assertEquals(3L, queue.current?.id)
    }

    @Test
    fun `replacing the queue starts at the requested index`() {
        val queue = queue(1, 2, 3)

        queue.replace(listOf(track(9), track(8)), startAt = 1)

        assertEquals(8L, queue.current?.id)
        assertEquals(1, queue.index)
    }

    @Test
    fun `an empty queue has no current track and cannot advance`() {
        val queue = MusicQueue(Random(1))

        assertNull(queue.current)
        assertNull(queue.next(auto = true))
        assertNull(queue.previous())
        assertEquals(PlaybackMode.SEQUENTIAL, queue.mode)
    }

    @Test
    fun `enqueue appends without jumping the current track`() {
        val queue = queue(1)

        queue.enqueue(track(2))

        assertEquals(1L, queue.current?.id)
        assertEquals(listOf(1L, 2L), queue.tracks.map { it.id })
    }
}
