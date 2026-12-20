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

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import net.ccbluex.liquidbounce.features.music.lyrics.LyricTimeline
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicAccountManagerTest {
    @TempDir lateinit var directory: Path

    private val store by lazy { MusicAccountStore(directory.resolve("accounts.json")) }
    private val first = MusicAccount(101, "Synthetic first")
    private val second = MusicAccount(202, "Synthetic second")

    @Test
    fun `a rejected candidate leaves the selected session untouched`() = runBlocking {
        val manager = manager()
        assertTrue(manager.verifyCookie("synthetic-first"))
        assertFalse(manager.verifyCookie("synthetic-invalid"))
        assertEquals(first.userId, manager.snapshot().activeId)
        assertEquals(listOf(first), manager.snapshot().accounts)
        assertEquals(first, manager.service().account())
        assertEquals(first.userId, manager().snapshot().activeId)
    }

    @Test
    fun `QR and phone converge on the same saved account list`() = runBlocking {
        val manager = manager()
        assertNotNull(manager.startQr())
        assertEquals(MusicLogin.QrState.AUTHORIZED, manager.pollQr())
        assertNull(manager.pendingQr)
        assertTrue(manager.loginWithPhone("test-number", "test-code", sms = true))
        assertEquals(listOf(first, second), manager.snapshot().accounts)
        assertEquals(second, manager.service().account())

        assertTrue(manager.remove(second.userId))
        assertEquals(listOf(first), manager.snapshot().accounts)
        assertNull(manager.service().account())
        assertTrue(manager.select(first.userId))
        assertEquals(first, manager.service().account())
    }

    @Test
    fun `a legacy cookie is not used until the explicit verified migration`() = runBlocking {
        val manager = manager()
        manager.setLegacyCookie("synthetic-first")
        assertTrue(manager.snapshot().canImportLegacy)
        assertNull(manager.service().account())
        assertTrue(manager.importLegacy())
        assertFalse(manager.snapshot().canImportLegacy)
        assertEquals(first, manager.service().account())
        assertTrue(manager.remove(first.userId))

        val reopened = manager()
        reopened.setLegacyCookie("synthetic-first")
        assertFalse(reopened.snapshot().canImportLegacy)
        assertNull(reopened.service().account())
    }

    @Test
    fun `changing the configured origin cannot carry a saved cookie or commit a late login`() = runBlocking {
        val began = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val manager = manager { cookie ->
            if (cookie == "MUSIC_U=synthetic-late") {
                began.complete(Unit)
                release.await()
                second
            } else lookup(cookie)
        }
        assertTrue(manager.verifyCookie("synthetic-first"))
        val pending = async { manager.verifyCookie("synthetic-late") }
        began.await()
        try {
            manager.configure("https://music.example/")
            assertNull(manager.service().account())
            assertEquals(emptyList(), manager.snapshot().accounts)
        } finally {
            release.complete(Unit)
        }
        assertFalse(pending.await())
        manager.configure("https://music.163.com/")
        assertEquals(listOf(first), manager.snapshot().accounts)
        assertEquals(first, manager.service().account())
    }

    @Test
    fun `the account manager rejects authentication on insecure endpoints before making a request`() = runBlocking {
        var created = 0
        val manager = MusicAccountManager(store) { _, _ ->
            created++
            error("The insecure login must not request any service")
        }
        manager.configure("http://music.example/")
        assertFalse(manager.verifyCookie("synthetic-first"))
        assertNull(manager.startQr())
        assertEquals(0, created)
    }

    private fun manager(account: suspend (String?) -> MusicAccount? = { lookup(it) }) =
        MusicAccountManager(store) { _, session -> FakeService { account(session) } }

    private fun lookup(cookie: String?): MusicAccount? = when (cookie) {
        "MUSIC_U=synthetic-first" -> first
        "MUSIC_U=synthetic-second" -> second
        else -> null
    }

    private class FakeService(private val accountResult: suspend () -> MusicAccount?) : MusicService {
        override suspend fun account() = accountResult()
        override suspend fun search(query: String, limit: Int) = emptyList<MusicTrack>()
        override suspend fun resolve(trackId: Long): ResolvedAudio = error("Audio is not used")
        override suspend fun lyrics(trackId: Long) = LyricTimeline(emptyList())
        override suspend fun playlists(userId: Long) = emptyList<MusicPlaylist>()
        override suspend fun playlistTracks(playlistId: Long) = emptyList<MusicTrack>()
        override suspend fun createQrLogin() = MusicLogin.QrCode("synthetic-qr", "synthetic-qr-text")
        override suspend fun pollQrLogin(key: String) = MusicLogin.QrState.AUTHORIZED
        override fun issuedCookieValue() = "MUSIC_U=synthetic-first"
        override suspend fun loginWithPhoneCode(phone: String, code: String) = "MUSIC_U=synthetic-second"
    }
}
