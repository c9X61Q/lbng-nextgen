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

import kotlin.test.assertFalse
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MusicQueueStoreTest {

    private val first = MusicTrack(1, "First", listOf("A", "B"), "Album", 183_000)
    private val second = MusicTrack(2, "Second", listOf("C"), "Other", 240_000)

    @Test
    fun `a saved queue comes back with its order and position`() {
        val saved = MusicQueueStore.encode(listOf(first, second), index = 1)

        val restored = checkNotNull(MusicQueueStore.decode(saved))

        assertEquals(listOf(first, second), restored.tracks)
        assertEquals(1, restored.index)
    }

    @Test
    fun `an empty or unreadable file restores nothing instead of failing`() {
        assertNull(MusicQueueStore.decode(""))
        assertNull(MusicQueueStore.decode("not json"))
        assertNull(MusicQueueStore.decode("""{"tracks":[]}"""))
    }

    @Test
    fun `queue does not duplicate the module playback mode`() {
        assertFalse(MusicQueueStore.encode(listOf(first), 0).contains("\"mode\""))
        assertNull(MusicQueueStore.decode("""{"tracks":[],"mode":"SHUFFLE"}"""))
    }

    @Test
    fun `an older queue without a mode still restores its tracks`() {
        val saved = """{"tracks":[{"id":7,"title":"Rain","artists":"A"}],"index":0}"""
        val restored = checkNotNull(MusicQueueStore.decode(saved))

        assertEquals(7L, restored.tracks.single().id)
        val legacy = """{"tracks":[{"id":7,"title":"Rain","artists":"A"}],"index":0,"mode":"SHUFFLE"}"""
        assertEquals(restored, MusicQueueStore.decode(legacy))
    }

    @Test
    fun `a saved index outside the queue is clamped`() {
        val saved = MusicQueueStore.encode(listOf(first), index = 7)

        val restored = checkNotNull(MusicQueueStore.decode(saved))

        assertEquals(0, restored.index)
    }
}
