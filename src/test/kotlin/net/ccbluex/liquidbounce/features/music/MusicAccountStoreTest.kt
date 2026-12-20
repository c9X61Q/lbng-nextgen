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

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicAccountStoreTest {
    @TempDir lateinit var directory: Path

    private val origin = "https://music.163.com/"
    private val otherOrigin = "https://music.example/"
    private val first = MusicAccount(1, "First")
    private val second = MusicAccount(2, "Second")
    private val store by lazy { MusicAccountStore(directory.resolve("accounts.json")) }

    @Test
    fun `saving and reopening preserves both accounts and selected identity`() {
        val added = MusicAccountBook().remember(origin, first, "MUSIC_U=synthetic-first")
            .remember(origin, second, "MUSIC_U=synthetic-second")
        store.save(checkNotNull(added.select(origin, first.userId)))

        val restored = store.load()
        assertEquals(listOf(first, second), restored.view(origin).accounts)
        assertEquals(1L, restored.view(origin).activeId)
        assertEquals("MUSIC_U=synthetic-first", restored.activeCookie(origin))
        val path = directory.resolve("accounts.json")
        if (Files.getFileStore(path).supportsFileAttributeView("posix")) {
            assertEquals("rw-------", PosixFilePermissions.toString(Files.getPosixFilePermissions(path)))
        }
    }

    @Test
    fun `removing the currently selected account returns to guest but retains the other row`() {
        val added = MusicAccountBook().remember(origin, first, "MUSIC_U=synthetic-first")
            .remember(origin, second, "MUSIC_U=synthetic-second")
        val removed = assertNotNull(added.remove(origin, second.userId))
        store.save(removed)
        val restored = store.load()
        assertNull(restored.activeCookie(origin))
        assertNull(restored.view(origin).activeId)
        assertEquals(listOf(first), restored.view(origin).accounts)
        assertNull(restored.select(origin, second.userId))
    }

    @Test
    fun `signing in again updates the same row and cookies never follow another endpoint`() {
        val edited = first.copy(nickname = "Renamed")
        val added = MusicAccountBook().remember(origin, first, "MUSIC_U=synthetic-old")
            .remember(origin, edited, "MUSIC_U=synthetic-new")
        assertEquals(listOf(edited), added.view(origin).accounts)
        assertEquals("MUSIC_U=synthetic-new", added.activeCookie(origin))
        assertEquals(emptyList(), added.view(otherOrigin).accounts)
        assertNull(added.activeCookie(otherOrigin))
        assertNull(added.select(otherOrigin, first.userId))
    }

    @Test
    fun `a completed legacy migration cannot resurrect a removed session`() {
        val empty = MusicAccountBook()
        assertTrue(empty.view(origin, legacyExists = true).canImportLegacy)
        val added = empty.remember(origin, first, "MUSIC_U=synthetic-legacy", handlesLegacy = true)
        store.save(checkNotNull(added.remove(origin, first.userId)))
        val loaded = store.load()
        assertFalse(loaded.view(origin, legacyExists = true).canImportLegacy)
        assertNull(loaded.activeCookie(origin))
    }

    @Test
    fun `the guest action keeps the saved accounts and clipboard extracts just MUSIC_U`() {
        val added = MusicAccountBook().remember(origin, first, "MUSIC_U=synthetic-first")
        val guest = added.guest()
        assertEquals(listOf(first), guest.view(origin).accounts)
        assertNull(guest.view(origin).activeId)
        assertEquals("MUSIC_U=synthetic-only", musicCookie("os=pc; MUSIC_U=synthetic-only; other=x"))
        assertEquals("MUSIC_U=synthetic-raw", musicCookie("synthetic-raw"))
        assertNull(musicCookie("foo=bar; other=x"))
        assertNull(musicCookie("MUSIC_U=bad\nheader"))
    }
}
