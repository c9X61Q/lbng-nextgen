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
package net.ccbluex.liquidbounce.features.music.playback

import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import net.ccbluex.liquidbounce.features.music.MusicServiceException
import net.ccbluex.liquidbounce.features.music.ResolvedAudio
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals

class MusicPlaybackTest {
    @Test
    fun `a newer selection cancels an in-flight resolution and discards its retries`() = runTest {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        var cancelled = false
        playback.load(this, 45000) {
            try { awaitCancellation() } finally { cancelled = true }
        }
        assertEquals(PlaybackStatus.LOADING, playback.snapshot.status)
        yield()
        playback.load(this, 60000) { ResolvedAudio("new.mp3") }
        yield()
        assertEquals(true, cancelled)
        assertEquals("new.mp3", backend.url)
        backend.listener.onStarted(null)
        assertEquals(60000, playback.snapshot.durationMillis)
    }

    @Test
    fun `a stream failing before its first frame gets one fresh URL and late events cannot advance it`() = runTest {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        var requests = 0
        playback.load(this, 20000) { ResolvedAudio("attempt-${++requests}") }
        yield()
        val failed = backend.listener
        failed.onError("Audio HTTP 503")
        testScheduler.advanceTimeBy(1000)
        assertEquals("attempt-2", backend.url)
        backend.listener.onStarted(null)
        failed.onFinished()
        assertEquals(PlaybackStatus.PLAYING, playback.snapshot.status)
        backend.listener.onError("broken after start")
        testScheduler.advanceUntilIdle()
        assertEquals(PlaybackStatus.ERROR, playback.snapshot.status)
        assertEquals(2, requests)
    }

    @Test
    fun `resolution errors are bounded and unavailable tracks are not retried`() = runTest {
        val playback = MusicPlayback(FakeAudioBackend())
        var attempts = 0
        playback.load(this, 500) { attempts++; throw IOException("timeout") }
        testScheduler.advanceUntilIdle()
        assertEquals(2, attempts)
        assertEquals(PlaybackStatus.ERROR, playback.snapshot.status)
        playback.load(this, 500) { attempts++; throw MusicServiceException("unavailable") }
        testScheduler.advanceUntilIdle()
        assertEquals(3, attempts)
        assertEquals(PlaybackStatus.ERROR, playback.snapshot.status)
    }
    @Test
    fun `stopping during retry backoff leaves no pending playback`() = runTest {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        var requests = 0
        playback.load(this, 5000) { ResolvedAudio("attempt-${++requests}") }
        yield()
        backend.listener.onFinished()
        testScheduler.advanceTimeBy(100)
        playback.stop()
        testScheduler.advanceUntilIdle()
        assertEquals(1, requests)
        assertEquals(PlaybackStatus.IDLE, playback.snapshot.status)
    }

    @Test
    fun `missing start callbacks cannot leave the transport loading forever`() = runTest {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        var requests = 0
        playback.load(this, 5000) { ResolvedAudio("attempt-${++requests}") }
        testScheduler.advanceUntilIdle()
        assertEquals(2, requests)
        assertEquals(PlaybackStatus.ERROR, playback.snapshot.status)
        backend.listener.onStarted(null)
        assertEquals(PlaybackStatus.ERROR, playback.snapshot.status)
    }

    @Test
    fun `empty responses cannot advance the queue as if a song had played`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        var ended = 0
        playback.onEnded = { ended++ }
        playback.play("missing.mp3")
        backend.listener.onFinished()
        assertEquals(0, ended)
        assertEquals(PlaybackStatus.ERROR, playback.snapshot.status)
    }

    @Test
    fun `a failed stream cannot later advance the queue`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        playback.play("broken.mp3")
        backend.listener.onError("timeout")
        backend.listener.onFinished()
        assertEquals(PlaybackStatus.ERROR, playback.snapshot.status)
    }

    @Test
    fun `pause and resume preserve the backend position`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)

        playback.play("https://music.example/song.mp3")
        backend.listener.onStarted(120_000)
        backend.position = 12_500
        playback.pause()

        assertEquals(PlaybackStatus.PAUSED, playback.snapshot.status)
        assertEquals(12_500, playback.snapshot.positionMillis)

        playback.resume()
        assertEquals(PlaybackStatus.PLAYING, playback.snapshot.status)
        assertEquals(1, backend.resumeCalls)
    }

    @Test
    fun `late callbacks from replaced playback are ignored`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)

        playback.play("https://music.example/old.mp3")
        val oldListener = backend.listener
        playback.play("https://music.example/new.mp3")
        backend.listener.onStarted(200_000)
        oldListener.onError("old stream failed")
        oldListener.onFinished()

        assertEquals(PlaybackStatus.PLAYING, playback.snapshot.status)
        assertEquals("https://music.example/new.mp3", backend.url)
    }

    @Test
    fun `volume is clamped and forwarded to the audio backend`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)

        playback.setVolume(2.5f)

        assertEquals(1f, playback.snapshot.volume)
        assertEquals(1f, backend.appliedVolume)
    }

    @Test
    fun `the known duration is kept until the backend reports one`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)

        playback.play("https://music.example/song.mp3", durationMillis = 319_039)
        assertEquals(319_039, playback.snapshot.durationMillis)

        backend.listener.onStarted(null)
        assertEquals(319_039, playback.snapshot.durationMillis)

        playback.play("https://music.example/other.mp3", durationMillis = 180_000)
        backend.listener.onStarted(181_000)
        assertEquals(181_000, playback.snapshot.durationMillis)
    }

    @Test
    fun `the end of a track is reported once, to whoever asks to be told`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        var ended = 0
        playback.onEnded = { ended++ }

        playback.play("https://music.example/song.mp3")
        backend.listener.onStarted(100_000)
        backend.listener.onFinished()
        // A late duplicate must not advance the queue a second time.
        backend.listener.onFinished()

        assertEquals(1, ended)
        assertEquals(PlaybackStatus.ENDED, playback.snapshot.status)
    }

    @Test
    fun `seeking forwards to the backend and follows the new position`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        playback.play("https://music.example/song.mp3", durationMillis = 200_000)
        backend.listener.onStarted(200_000)

        val accepted = playback.seekTo(90_000)

        assertEquals(true, accepted)
        assertEquals(90_000, backend.seekedTo)
        assertEquals(90_000, playback.snapshot.positionMillis)
    }

    @Test
    fun `dragging back to the beginning uses the live playhead`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        playback.play("test:track", durationMillis = 120_000)
        backend.listener.onStarted(null)
        backend.position = 12_000

        assertEquals(true, playback.seekTo(0))
        assertEquals(0L, playback.snapshot.positionMillis)
        assertEquals(false, playback.seekTo(0))
    }

    @Test
    fun `a previously sought position is reachable again after audio advances`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        playback.play("test:track", durationMillis = 120_000)
        backend.listener.onStarted(null)
        assertEquals(true, playback.seekTo(30_000))
        backend.position = 44_000

        assertEquals(true, playback.seekTo(30_000))
        assertEquals(30_000L, playback.snapshot.positionMillis)
    }

    @Test
    fun `dragging while paused stays paused when the backend reopens the stream`() {
        val backend = FakeAudioBackend()
        val playback = MusicPlayback(backend)
        playback.play("test:track", durationMillis = 120_000)
        backend.listener.onStarted(null)
        backend.position = 19_000
        playback.pause()

        assertEquals(true, playback.seekTo(75_000))
        backend.listener.onStarted(null)
        assertEquals(PlaybackStatus.PAUSED, playback.snapshot.status)
        assertEquals(75_000L, playback.snapshot.positionMillis)
    }

    @Test
    fun `seeking is refused when there is nothing to seek in`() {
        val playback = MusicPlayback(FakeAudioBackend())

        assertEquals(false, playback.seekTo(10_000))
    }

    private class FakeAudioBackend : AudioBackend {
        lateinit var listener: AudioBackend.Listener
        var url: String? = null
        var position = 0L
        var resumeCalls = 0
        var appliedVolume = 1f

        override fun play(url: String, listener: AudioBackend.Listener) {
            this.url = url
            this.listener = listener
        }

        var seekedTo: Long? = null

        override fun seekTo(millis: Long): Boolean {
            seekedTo = millis
            position = millis
            return true
        }

        override fun pause() = Unit

        override fun resume() {
            resumeCalls++
        }

        override fun stop() = Unit

        override fun positionMillis() = position

        override fun setVolume(volume: Float) {
            this.appliedVolume = volume
        }
    }
}
