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

import kotlinx.coroutines.CancellationException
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
    private val localPlaylists = MusicPlaylistLibrary()
    private val emptyTimeline = LyricTimeline(emptyList())

    private val accountManager by lazy {
        MusicAccountManager(MusicAccountStore(ConfigSystem.rootFolder.resolve("music/accounts.json").toPath()))
    }
    private val service: MusicService get() = accountManager.service()

    @Volatile
    private var generation = 0L

    @Volatile
    private var track: MusicTrack? = null

    @Volatile
    private var timeline: LyricTimeline = emptyTimeline

    private val queueFile: File by lazy { ConfigSystem.rootFolder.resolve("music/queue.json") }
    private val playlistsFile: File by lazy { ConfigSystem.rootFolder.resolve("music/playlists.json") }

    @Volatile
    private var queueRestored = false

    @Volatile
    private var playlistsRestored = false

    @Volatile
    private var activePlaylistId: Long? = null

    init {
        // A finished track moves the queue on by itself; the mode decides what "next" means.
        playback.onEnded = { advanceAfterEnd() }
        // Reading saved state is disk work, so it happens once on the IO scope instead of on the first frame.
        scope.launch {
            restoreQueueOnce()
            restorePlaylistsOnce()
        }
    }

    val snapshot: MusicSnapshot
        get() = MusicSnapshot(
            track = track,
            playback = playback.snapshot,
            lyrics = timeline,
            queue = queue.tracks,
            queueIndex = queue.index,
            mode = queue.mode,
            localPlaylists = localPlaylists.all,
            activePlaylistId = activePlaylistId,
        )

    /** The play queue, in order. */
    val queueTracks: List<MusicTrack> get() = queue.tracks

    val queueMode: PlaybackMode get() = queue.mode

    val localPlaylistTracks: List<LocalPlaylist> get() = localPlaylists.all

    fun configure(endpoint: String) = accountManager.configure(endpoint)

    internal fun setLegacyCookie(value: String?) = accountManager.setLegacyCookie(value)

    internal val accounts: MusicAccountsSnapshot get() = accountManager.snapshot()
    val isSignedIn: Boolean get() = accounts.activeId != null
    val pendingQr: MusicLogin.QrCode? get() = accountManager.pendingQr

    internal suspend fun verifyCookie(value: String): Boolean = accountManager.verifyCookie(value)
    internal suspend fun importLegacyAccount(): Boolean = accountManager.importLegacy()
    internal fun discardLegacyAccount(): Boolean = accountManager.discardLegacy()
    internal fun selectAccount(id: Long): Boolean = accountManager.select(id)
    internal fun removeAccount(id: Long): Boolean = accountManager.remove(id)
    internal fun signOutAccount(): Boolean = accountManager.guest()

    suspend fun startQrLogin(): MusicLogin.QrCode? = accountManager.startQr()
    suspend fun pollQrLogin(): MusicLogin.QrState? = accountManager.pollQr()
    fun cancelQrLogin() = accountManager.cancelLogin()

    suspend fun loginWithPhone(phone: String, password: String): Boolean =
        accountManager.loginWithPhone(phone, password, sms = false)

    suspend fun loginWithPhoneCode(phone: String, code: String): Boolean =
        accountManager.loginWithPhone(phone, code, sms = true)

    suspend fun sendPhoneCode(phone: String): Boolean = accountManager.sendPhoneCode(phone)

    suspend fun search(query: String): List<MusicTrack> = service.search(query)

    internal suspend fun coverUrl(trackId: Long): String? = service.coverUrl(trackId)

    /** The account's own playlists; an anonymous session is told to sign in instead of shown an empty list. */
    suspend fun playlists(): List<MusicPlaylist> = withCurrentAccount { current ->
        val me = current.account() ?: throw MusicServiceException("Sign in to see your playlists")
        current.playlists(me.userId)
    }

    suspend fun playlistTracks(playlistId: Long): List<MusicTrack> =
        withCurrentAccount { it.playlistTracks(playlistId) }

    private suspend fun <T> withCurrentAccount(request: suspend (MusicService) -> T): T {
        val current = service
        val result = request(current)
        if (current !== service) throw CancellationException("The music account changed")
        return result
    }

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
        activePlaylistId = null
        queue.enqueue(item)
        persistQueue()
        if (queue.index < 0) {
            queue.seekToEnd()
            play(item)
        }
    }

    fun enqueueAll(items: List<MusicTrack>) {
        if (items.isEmpty()) return
        activePlaylistId = null
        queue.enqueueAll(items)
        persistQueue()
    }

    /** Replaces the queue with [items] and starts at [startAt]; this is what playing a playlist does. */
    fun replaceQueue(items: List<MusicTrack>, startAt: Int = 0) {
        activePlaylistId = null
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
        activePlaylistId = null
        persistQueue()
        play(selected)
    }

    fun removeQueueAt(index: Int) {
        activePlaylistId = null
        queue.removeAt(index)
        persistQueue()
    }

    fun clearQueue() {
        activePlaylistId = null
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
        val playlistId = activePlaylistId ?: return
        if (mode != PlaybackMode.SEQUENTIAL && mode != PlaybackMode.REPEAT_ONE) return
        if (localPlaylists.setMode(playlistId, mode) != null) persistPlaylists()
    }

    // ---- local playlists ----

    fun createLocalPlaylist(name: String): LocalPlaylist {
        val created = localPlaylists.create(name)
        persistPlaylists()
        return created
    }

    /** Adds without duplicating the same track. When this list is playing, its queue grows with it. */
    fun addToLocalPlaylist(id: Long, track: MusicTrack): Boolean {
        val added = localPlaylists.addTrack(id, track)
        if (!added) return false
        persistPlaylists()
        if (activePlaylistId == id) {
            queue.enqueue(track)
            persistQueue()
        }
        return true
    }

    fun setLocalPlaylistMode(id: Long, mode: PlaybackMode): LocalPlaylist? {
        val updated = localPlaylists.setMode(id, mode) ?: return null
        if (activePlaylistId == id) queue.mode = updated.mode
        persistPlaylists()
        return updated
    }

    fun deleteLocalPlaylist(id: Long): Boolean {
        if (!localPlaylists.delete(id)) return false
        if (activePlaylistId == id) activePlaylistId = null
        persistPlaylists()
        return true
    }

    fun playLocalPlaylist(id: Long): LocalPlaylist? {
        val playlist = localPlaylists.get(id) ?: return null
        if (playlist.tracks.isEmpty()) return null
        activePlaylistId = id
        queue.mode = playlist.mode
        val selected = queue.replace(playlist.tracks)
        persistQueue()
        if (selected != null) play(selected)
        return playlist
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
        persistPlaylists()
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

    private fun restorePlaylistsOnce() {
        if (playlistsRestored) return
        synchronized(this) {
            if (playlistsRestored) return
            playlistsRestored = true
            val saved = runCatching { playlistsFile.takeIf { it.isFile }?.readText() }
                .getOrNull()
                ?.let(MusicPlaylistStore::decode)
                ?: return
            localPlaylists.restore(saved)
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

    private fun persistPlaylists() {
        val payload = MusicPlaylistStore.encode(localPlaylists.all)
        scope.launch(saveDispatcher) {
            runCatching {
                playlistsFile.parentFile?.mkdirs()
                playlistsFile.writeText(payload)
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
    val localPlaylists: List<LocalPlaylist> = emptyList(),
    val activePlaylistId: Long? = null,
)
