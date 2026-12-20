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

    fun play(url: String, durationMillis: Long = 0L) {
        val currentGeneration = synchronized(lock) {
            generation++
            backend.stop()
            state = state.copy(
                status = PlaybackStatus.LOADING,
                positionMillis = 0L,
                durationMillis = durationMillis.coerceAtLeast(0L),
                error = null,
            )
            generation
        }
        backend.play(url, GenerationListener(currentGeneration))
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

    private inner class GenerationListener(private val expectedGeneration: Long) : AudioBackend.Listener {
        override fun onStarted(durationMillis: Long?) {
            updateIfCurrent { current ->
                if (current.status == PlaybackStatus.LOADING) {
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
                if (expectedGeneration != generation || state.status == PlaybackStatus.ENDED) {
                    false
                } else {
                    state = state.copy(status = PlaybackStatus.ENDED, positionMillis = state.durationMillis)
                    true
                }
            }
            // Outside the lock: the owner's handler starts the next track, which stops this backend.
            if (becameEnded) onEnded?.invoke()
        }

        override fun onError(message: String) {
            updateIfCurrent { current -> current.copy(status = PlaybackStatus.ERROR, error = message) }
        }

        private fun updateIfCurrent(update: (PlaybackSnapshot) -> PlaybackSnapshot) {
            synchronized(lock) {
                if (expectedGeneration != generation) return
                state = update(state)
            }
        }
    }
}
