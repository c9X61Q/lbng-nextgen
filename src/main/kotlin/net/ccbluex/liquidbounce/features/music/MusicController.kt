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

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.features.music.lyrics.LyricLine
import net.ccbluex.liquidbounce.features.music.lyrics.LyricTimeline
import net.ccbluex.liquidbounce.features.music.playback.MusicPlayback
import net.ccbluex.liquidbounce.features.music.playback.PlaybackSnapshot
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import net.ccbluex.liquidbounce.features.music.playback.StreamingAudioBackend
import java.io.File

/**
 * The one place that knows what is playing, what could play next, and where the queue lives between restarts.
 *
 * Threading: the queue is synchronized inside [MusicQueue], playback state inside [MusicPlayback]. Network and audio
 * work runs on [scope] and never on the render thread, so [snapshot] is safe to read every frame.
 */
@Suppress("TooManyFunctions")
object MusicController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Saves are serialized, so two quick queue edits cannot land on disk out of order. */
    private val saveDispatcher = Dispatchers.IO.limitedParallelism(1)
    private val playback = MusicPlayback(StreamingAudioBackend())
    private val queue = MusicQueue()
    private val emptyTimeline = LyricTimeline(emptyList())

    /** The session cookie the player supplied, if any. Never written to a log. */
    @Volatile
    private var cookie: String? = null

    @Volatile
    private var service: MusicService = NetEaseMusicService(cookieProvider = { cookie })

    @Volatile
    private var generation = 0L

    @Volatile
    private var track: MusicTrack? = null

    @Volatile
    private var timeline: LyricTimeline = emptyTimeline

    private val queueFile: File by lazy { ConfigSystem.rootFolder.resolve("music/queue.json") }

    @Volatile
    private var queueRestored = false

    init {
        // A finished track moves the queue on by itself; the mode decides what "next" means.
        playback.onEnded = { advanceAfterEnd() }
        // Reading the saved queue is disk work, so it happens once on the IO scope instead of on the first frame that
        // asks for a snapshot.
        scope.launch { restoreQueueOnce() }
    }

    val snapshot: MusicSnapshot
        get() = MusicSnapshot(
            track = track,
            playback = playback.snapshot,
            lyrics = timeline,
            queue = queue.tracks,
            queueIndex = queue.index,
            mode = queue.mode,
        )

    /** The play queue, in order. */
    val queueTracks: List<MusicTrack> get() = queue.tracks

    val queueMode: PlaybackMode get() = queue.mode

    fun configure(endpoint: String) {
        service = NetEaseMusicService(endpoint, cookieProvider = { cookie })
    }

    /**
     * Signs the session in with a NetEase cookie.
     *
     * The client does not scrape a login page: a browser session is the player's own, and the only thing the music
     * API needs from it is the `MUSIC_U` cookie. Passing it in explicitly is the smallest integration that is honest
     * about what it is - the session belongs to whoever supplied it, and clearing the value signs out again.
     */
    fun setCookie(value: String?) {
        cookie = value?.trim()?.takeIf { it.isNotEmpty() }
        service = NetEaseMusicService(cookieProvider = { cookie })
    }

    val isSignedIn: Boolean
        get() = cookie != null

    /**
     * A sign-in the player started, if one is in progress.
     *
     * It lives here rather than in the window because the window is closed and reopened: a code that was issued must
     * still be pollable after the player has looked away, and the session belongs to the client, not to a screen.
     */
    @Volatile
    var pendingQr: MusicLogin.QrCode? = null
        private set

    /** Asks the service for a QR code and remembers it. */
    suspend fun startQrLogin(): MusicLogin.QrCode? {
        val code = service.createQrLogin()
        pendingQr = code
        return code
    }

    /** Polls the remembered code; `AUTHORIZED` stores the session. */
    suspend fun pollQrLogin(): MusicLogin.QrState? {
        val code = pendingQr ?: return null
        val state = service.pollQrLogin(code.key) ?: return null
        if (state == MusicLogin.QrState.AUTHORIZED) {
            // The service captured the cookie from the response headers; storing it is what makes the session live.
            (service as? NetEaseMusicService)?.issuedCookieValue()?.let { applySession(it) }
            pendingQr = null
        }
        if (state == MusicLogin.QrState.EXPIRED) pendingQr = null
        return state
    }

    /** Signs in with a phone number and a password. Returns `false` when the service refused. */
    suspend fun loginWithPhone(phone: String, password: String): Boolean {
        val issued = service.loginWithPhone(phone, password) ?: return false
        applySession(issued)
        return true
    }

    /** Sends the SMS code for a phone sign-in. */
    suspend fun sendPhoneCode(phone: String): Boolean = service.sendPhoneCode(phone)

    /** Signs in with a phone number and the SMS code. Returns `false` when the service refused. */
    suspend fun loginWithPhoneCode(phone: String, code: String): Boolean {
        val issued = service.loginWithPhoneCode(phone, code) ?: return false
        applySession(issued)
        return true
    }

    /** Stores a session cookie and rebuilds the service around it. */
    fun applySession(cookieValue: String) {
        val normalized = cookieValue.trim().removePrefix("MUSIC_U=").takeIf { it.isNotEmpty() } ?: return
        setCookie("MUSIC_U=$normalized")
    }

    fun cancelQrLogin() {
        pendingQr = null
    }

    suspend fun account(): MusicAccount? = service.account()

    suspend fun search(query: String): List<MusicTrack> = service.search(query)

    /** The account's own playlists; an anonymous session is told to sign in instead of shown an empty list. */
    suspend fun playlists(): List<MusicPlaylist> {
        val me = service.account()
            ?: throw MusicServiceException("Sign in with a MUSIC_U cookie to see your playlists")
        return service.playlists(me.userId)
    }

    suspend fun playlistTracks(playlistId: Long): List<MusicTrack> = service.playlistTracks(playlistId)

    suspend fun playFirst(query: String): MusicTrack {
        val result = search(query).firstOrNull()
            ?: throw MusicServiceException("No tracks found for '$query'")
        play(result)
        return result
    }

    fun play(nextTrack: MusicTrack) {
        val currentGeneration = synchronized(this) {
            generation++
            track = nextTrack
            timeline = emptyTimeline
            playback.stop()
            generation
        }
        val currentService = service
        scope.launch {
            try {
                val audio = currentService.resolve(nextTrack.id)
                val duration = audio.durationMillis?.takeIf { it > 0L } ?: nextTrack.durationMillis
                synchronized(this@MusicController) {
                    if (currentGeneration != generation) return@launch
                    playback.play(audio.url, duration)
                }
                try {
                    val lyrics = currentService.lyrics(nextTrack.id)
                    synchronized(this@MusicController) {
                        if (currentGeneration == generation) timeline = lyrics
                    }
                } catch (_: Exception) {
                    // Audio remains usable when a track has no available lyric response.
                }
            } catch (exception: Exception) {
                synchronized(this@MusicController) {
                    if (currentGeneration == generation) {
                        timeline = LyricTimeline(
                            listOf(
                                LyricLine(
                                    0L,
                                    exception.message ?: "Unable to load track",
                                ),
                            ),
                        )
                    }
                }
            }
        }
    }

    // ---- queue ----

    /** Adds a track to the end of the queue; if nothing is playing yet, it starts it. */
    fun enqueue(item: MusicTrack) {
        queue.enqueue(item)
        persistQueue()
        if (queue.index < 0) {
            queue.seekToEnd()
            play(item)
        }
    }

    fun enqueueAll(items: List<MusicTrack>) {
        if (items.isEmpty()) return
        queue.enqueueAll(items)
        persistQueue()
    }

    /** Replaces the queue with [items] and starts at [startAt]; this is what playing a playlist does. */
    fun replaceQueue(items: List<MusicTrack>, startAt: Int = 0) {
        val selected = queue.replace(items, startAt)
        persistQueue()
        if (selected != null) {
            play(selected)
        } else {
            stop()
        }
    }

    fun playQueueAt(index: Int) {
        val selected = queue.jumpTo(index) ?: return
        persistQueue()
        play(selected)
    }

    fun removeQueueAt(index: Int) {
        queue.removeAt(index)
        persistQueue()
    }

    fun clearQueue() {
        queue.clear()
        stop()
        persistQueue()
    }

    fun next() {
        queue.next(auto = false)?.let(::play)
    }

    fun previous() {
        queue.previous()?.let(::play)
    }

    fun setMode(mode: PlaybackMode) {
        queue.mode = mode
    }

    /** Moves the playhead; a drag on the progress rail ends here. */
    fun seekTo(millis: Long): Boolean = playback.seekTo(millis)

    /** Pauses or resumes the current track; the caller does not need to know which state it was in. */
    fun setPaused(paused: Boolean) {
        if (paused) playback.pause() else playback.resume()
    }

    fun togglePause() {
        when (playback.snapshot.status) {
            PlaybackStatus.PAUSED -> setPaused(paused = false)
            PlaybackStatus.PLAYING -> setPaused(paused = true)
            else -> Unit
        }
    }

    fun stop() {
        synchronized(this) {
            generation++
            playback.stop()
            track = null
            timeline = emptyTimeline
        }
    }

    fun setVolume(volume: Float) = playback.setVolume(volume)

    fun shutdown() {
        persistQueue()
        stop()
        scope.cancel()
    }

    /** The queue advanced after a track ended on its own; in `Sequential` at the end there is simply nothing to do. */
    private fun advanceAfterEnd() {
        val next = queue.next(auto = true) ?: return
        persistQueue()
        play(next)
    }

    // ---- persistence ----

    private fun restoreQueueOnce() {
        if (queueRestored) return
        synchronized(this) {
            if (queueRestored) return
            queueRestored = true
            val saved = runCatching { queueFile.takeIf { it.isFile }?.readText() }
                .getOrNull()
                ?.let(MusicQueueStore::decode)
                ?: return
            // Only the list is restored: a track is not started by opening the client, but the queue is ready so the
            // next press of next plays what the player left there.
            queue.replace(saved.tracks, saved.index)
        }
    }

    private fun persistQueue() {
        val payload = MusicQueueStore.encode(queue.tracks, queue.index)
        scope.launch(saveDispatcher) {
            // A queue that cannot be written is not worth interrupting the player over; it simply will not survive a
            // restart, and the next edit tries again.
            runCatching {
                queueFile.parentFile?.mkdirs()
                queueFile.writeText(payload)
            }
        }
    }
}

data class MusicSnapshot(
    val track: MusicTrack?,
    val playback: PlaybackSnapshot,
    val lyrics: LyricTimeline,
    val queue: List<MusicTrack> = emptyList(),
    val queueIndex: Int = -1,
    val mode: PlaybackMode = PlaybackMode.SEQUENTIAL,
)
