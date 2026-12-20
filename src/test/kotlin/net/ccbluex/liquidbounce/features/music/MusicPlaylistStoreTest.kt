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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class MusicPlaylistStoreTest {
    private val first = MusicTrack(1, "First", listOf("A", "B"), "Album", 183_000)
    private val second = MusicTrack(2, "Second", listOf("C"), "Other", 240_000)

    @Test
    fun `local lists survive a restart with tracks and playback mode`() {
        val lists = listOf(
            LocalPlaylist(3, "Favourites", listOf(first, second), PlaybackMode.REPEAT_ONE),
            LocalPlaylist(8, "Empty", emptyList(), PlaybackMode.SEQUENTIAL),
        )

        assertEquals(lists, MusicPlaylistStore.decode(MusicPlaylistStore.encode(lists)))
    }

    @Test
    fun `invalid playlist files are ignored`() {
        assertNull(MusicPlaylistStore.decode(""))
        assertNull(MusicPlaylistStore.decode("not json"))
        assertEquals(emptyList(), MusicPlaylistStore.decode("""{"playlists":[]}"""))
    }
}
