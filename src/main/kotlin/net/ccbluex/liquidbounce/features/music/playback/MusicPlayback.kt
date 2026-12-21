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

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import net.ccbluex.liquidbounce.features.music.ResolvedAudio
import java.io.IOException

interface AudioBackend {
    fun play(url: String, listener: Listener)
    fun pause()
    fun resume()
    fun stop()
    fun positionMillis(): Long
    fun setVolume(volume: Float)

    /**
     * Moves playback to [millis].
     *
     * A streaming backend cannot always jump, so this reports whether it could: `false` leaves playback where it was
     * and the caller must not move its own clock either.
     */
    fun seekTo(millis: Long): Boolean = false

    /**
     * Smoothed loudness of the audio written so far, `0..1`, for visualisers. A backend that cannot measure it
     * returns 0 instead of inventing one.
     */
    fun amplitude(): Float = 0f

    interface Listener {
        fun onStarted(durationMillis: Long?)
        fun onFinished()
        fun onError(message: String)
    }
}

enum class PlaybackStatus {
    IDLE,
    LOADING,
    PLAYING,
    PAUSED,
    ENDED,
    ERROR,
}

data class PlaybackSnapshot(
    val status: PlaybackStatus = PlaybackStatus.IDLE,
    val positionMillis: Long = 0L,
    val durationMillis: Long = 0L,
    val volume: Float = 1f,
    val error: String? = null,
    /** Loudness of the playing audio, `0..1`, for visualisers. */
    val amplitude: Float = 0f,
)

class MusicPlayback(private val backend: AudioBackend) {
    private val lock = Any()
    private var generation = 0L
    private var loading: Job? = null
    @Volatile
    private var state = PlaybackSnapshot()

    /**
     * Called once when a track reaches its end, so the owner can move the queue on. Called outside the lock and never
     * for a stream that has already been replaced.
     */
    var onEnded: (() -> Unit)? = null

    val snapshot: PlaybackSnapshot
        get() {
            val current = state
            return if (current.status == PlaybackStatus.PLAYING || current.status == PlaybackStatus.PAUSED) {
                current.copy(
                    positionMillis = backend.positionMillis().coerceAtLeast(0L),
                    amplitude = backend.amplitude(),
                )
            } else {
                current
            }
        }

    private fun prepare(durationMillis: Long): Long {
        generation++
        loading?.cancel()
        loading = null
        backend.stop()
        state = PlaybackSnapshot(PlaybackStatus.LOADING, durationMillis = durationMillis.coerceAtLeast(0L),
            volume = state.volume)
        return generation
    }

    fun play(url: String, durationMillis: Long = 0L) = synchronized(lock) {
        val token = prepare(durationMillis)
        backend.play(url, GenerationListener(token))
    }

    /** Resolve a fresh URL once more on transient failure, but never replay a song already heard. */
    internal fun load(scope: CoroutineScope, durationMillis: Long, resolve: suspend () -> ResolvedAudio) {
        synchronized(lock) {
            var token = prepare(durationMillis)
            loading = scope.launch {
                repeat(2) { attempt ->
                    try {
                        withTimeoutOrNull(15_000L) { startResolved(token, resolve()) }
                            ?: throw IOException("Audio startup timed out")
                        return@launch
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        synchronized(lock) {
                            if (token != generation || state.status != PlaybackStatus.LOADING) return@launch
                            token = ++generation
                            backend.stop()
                            if (attempt > 0 || failure !is IOException) {
                                state = state.copy(status = PlaybackStatus.ERROR, error = failure.message)
                                return@launch
                            }
                        }
                        delay(300)
                    }
                }
            }
        }
    }

    private suspend fun startResolved(token: Long, audio: ResolvedAudio) {
        val started = CompletableDeferred<Unit>()
        synchronized(lock) {
            if (token != generation) return
            audio.durationMillis?.takeIf { it > 0 }?.let { state = state.copy(durationMillis = it) }
            backend.play(audio.url, GenerationListener(token, started))
        }
        started.await()
    }

    fun pause() {
        synchronized(lock) {
            if (state.status != PlaybackStatus.PLAYING) return
            state = snapshot.copy(status = PlaybackStatus.PAUSED)
            backend.pause()
        }
    }

    fun resume() {
        synchronized(lock) {
            if (state.status != PlaybackStatus.PAUSED) return
            state = state.copy(status = PlaybackStatus.PLAYING, error = null)
            backend.resume()
        }
    }

    fun stop() {
        synchronized(lock) {
            generation++
            loading?.cancel()
            loading = null
            backend.stop()
            state = PlaybackStatus.IDLE.let { state.copy(status = it, positionMillis = 0L, error = null) }
        }
    }

    fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        synchronized(lock) {
            state = state.copy(volume = clamped)
            backend.setVolume(clamped)
        }
    }

    /**
     * Moves the playhead, for a drag on the progress rail.
     *
     * Only an active track can be seeked, and the request is clamped a second short of the end so a drag to the far
     * right does not look like the track finished and advance the queue.
     */
    fun seekTo(millis: Long): Boolean = synchronized(lock) {
        val status = state.status
        if (status != PlaybackStatus.PLAYING && status != PlaybackStatus.PAUSED) return false
        val limit = (state.durationMillis - 1_000L).coerceAtLeast(0L)
        val target = millis.coerceIn(0L, limit)
        // The cached position is the last state transition, not the advancing audio clock.
        if (target == backend.positionMillis() || !backend.seekTo(target)) return false
        state = state.copy(positionMillis = target)
        true
    }

    private inner class GenerationListener(
        private val expectedGeneration: Long,
        private val started: CompletableDeferred<Unit>? = null,
    ) : AudioBackend.Listener {
        override fun onStarted(durationMillis: Long?) {
            updateIfCurrent { current ->
                if (current.status == PlaybackStatus.LOADING && (started == null || started.complete(Unit))) {
                    current.copy(
                        status = PlaybackStatus.PLAYING,
                        durationMillis = durationMillis ?: current.durationMillis,
                    )
                } else {
                    current
                }
            }
        }

        override fun onFinished() {
            val becameEnded = synchronized(lock) {
                if (expectedGeneration != generation) return
                when (state.status) {
                    PlaybackStatus.LOADING -> {
                        onError("Audio stream contained no playable frames")
                        false
                    }
                    PlaybackStatus.PLAYING, PlaybackStatus.PAUSED -> {
                        state = state.copy(status = PlaybackStatus.ENDED, positionMillis = state.durationMillis)
                        true
                    }
                    else -> false
                }
            }
            // Outside the lock: the owner's handler starts the next track, which stops this backend.
            if (becameEnded) onEnded?.invoke()
        }

        override fun onError(message: String) {
            updateIfCurrent { current ->
                when {
                    current.status == PlaybackStatus.LOADING && started != null -> {
                        started.completeExceptionally(IOException(message))
                        current
                    }
                    current.status == PlaybackStatus.ENDED -> current
                    else -> current.copy(status = PlaybackStatus.ERROR, error = message)
                }
            }
        }

        private fun updateIfCurrent(update: (PlaybackSnapshot) -> PlaybackSnapshot) {
            synchronized(lock) {
                if (expectedGeneration != generation) return
                state = update(state)
            }
        }
    }
}
