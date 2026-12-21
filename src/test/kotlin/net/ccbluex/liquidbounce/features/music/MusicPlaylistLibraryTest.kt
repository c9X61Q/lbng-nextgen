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
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class MusicPlaylistLibraryTest {
    private val first = MusicTrack(1, "First", listOf("Artist"), "Album", 180_000)
    private val second = MusicTrack(2, "Second", listOf("Artist"), "Album", 200_000)

    @Test
    fun `removing by track id survives reload without deleting an empty list or touching another list`() {
        val library = MusicPlaylistLibrary()
        val one = library.create("One")
        val two = library.create("Two")
        library.addTrack(one.id, first)
        library.addTrack(one.id, second)
        library.addTrack(two.id, first)
        library.setMode(one.id, PlaybackMode.REPEAT_ONE)
        assertTrue(library.removeTrack(one.id, first.id))
        assertFalse(library.removeTrack(one.id, first.id))
        assertEquals(listOf(second), library.get(one.id)?.tracks)
        assertTrue(library.removeTrack(one.id, second.id))
        val restored = assertNotNull(MusicPlaylistStore.decode(MusicPlaylistStore.encode(library.all)))
        assertEquals(one.copy(mode = PlaybackMode.REPEAT_ONE), restored.first())
        assertEquals(listOf(first), restored.last().tracks)
    }

    @Test
    fun `lists keep their names and mode while songs are added without duplicates`() {
        val library = MusicPlaylistLibrary()
        val list = library.create("Favourites")

        assertTrue(library.addTrack(list.id, first))
        assertFalse(library.addTrack(list.id, first))
        assertTrue(library.addTrack(list.id, second))
        assertEquals(list, library.get(list.id)?.copy(tracks = emptyList()))

        val repeated = assertNotNull(library.setMode(list.id, PlaybackMode.REPEAT_ONE))
        assertEquals(PlaybackMode.REPEAT_ONE, repeated.mode)
        assertEquals(listOf(first, second), repeated.tracks)
    }

    @Test
    fun `duplicate names receive a suffix and restored ids continue forward`() {
        val library = MusicPlaylistLibrary().apply {
            restore(listOf(LocalPlaylist(7, "Mix"), LocalPlaylist(2, "Other")))
        }

        assertEquals("mix 2", library.create("mix").name)
        assertEquals("Mix 3", library.create(" Mix ").name)
        assertEquals(10L, library.create("Next").id)
    }

    @Test
    fun `deleting a list leaves the others intact`() {
        val library = MusicPlaylistLibrary()
        val firstList = library.create("One")
        val secondList = library.create("Two")

        assertTrue(library.delete(firstList.id))
        assertFalse(library.delete(firstList.id))
        assertEquals(listOf(secondList), library.all)
    }
}
