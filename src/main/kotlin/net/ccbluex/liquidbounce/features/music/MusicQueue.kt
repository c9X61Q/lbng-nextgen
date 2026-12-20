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

import net.ccbluex.liquidbounce.config.types.list.Tagged
import kotlin.random.Random

/**
 * What happens when a track ends, which is the whole difference between the modes.
 */
enum class PlaybackMode(override val tag: String) : Tagged {
    /** Play the queue once, then stop. */
    SEQUENTIAL("Sequential"),

    /** Play the queue over and over. */
    REPEAT_ALL("Repeat all"),

    /** Play the same track until the player changes it. */
    REPEAT_ONE("Repeat one"),

    /** Play the queue in a random order that never repeats the track that just played. */
    SHUFFLE("Shuffle");

    /** The mode the button in the player cycles to. */
    fun next(): PlaybackMode = entries[(ordinal + 1) % entries.size]
}

/**
 * The play queue: an ordered list of tracks and the position in it.
 *
 * The queue is the client's own state, not the service's: a player can queue a search result, skip it or drop it
 * without touching the NetEase account. Every method is synchronized, because the queue is written by the interface
 * thread and read by the audio thread that asks for the next track when one ends.
 */
class MusicQueue(private val random: Random = Random.Default) {

    private val lock = Any()
    private var items: List<MusicTrack> = emptyList()
    private var cursor = -1
    // Removing the playing row selects its successor before the old audio finishes.
    private var successorPending = false

    @Volatile
    var mode: PlaybackMode = PlaybackMode.SEQUENTIAL

    val tracks: List<MusicTrack> get() = synchronized(lock) { items }

    val index: Int get() = synchronized(lock) { cursor }

    val current: MusicTrack? get() = synchronized(lock) { items.getOrNull(cursor) }

    /**
     * Replaces the queue and starts at [startAt].
     *
     * @return the track now selected, or `null` when [newTracks] is empty
     */
    fun replace(newTracks: List<MusicTrack>, startAt: Int = 0): MusicTrack? = synchronized(lock) {
        items = newTracks.toList()
        successorPending = false
        cursor = if (items.isEmpty()) -1 else startAt.coerceIn(0, items.lastIndex)
        items.getOrNull(cursor)
    }

    fun enqueue(track: MusicTrack) = synchronized(lock) {
        items = items + track
    }

    fun enqueueAll(additional: List<MusicTrack>) = synchronized(lock) {
        if (additional.isNotEmpty()) {
            items = items + additional
        }
    }

    fun removeAt(index: Int) = synchronized(lock) {
        if (index !in items.indices) return@synchronized
        items = items.filterIndexed { position, _ -> position != index }
        if (index == cursor) successorPending = index < items.size
        cursor = when {
            items.isEmpty() -> -1
            index < cursor -> cursor - 1
            cursor > items.lastIndex -> items.lastIndex
            else -> cursor
        }
    }

    fun clear() = synchronized(lock) {
        items = emptyList()
        successorPending = false
        cursor = -1
    }

    /**
     * The next track, or `null` when the queue is finished.
     *
     * [auto] is `true` when the current track ended on its own and `false` when the player pressed next. The
     * distinction is what makes `Sequential` stop at the end while the button still wraps around, and what makes
     * `Repeat one` repeat unattended playback without trapping the player who wants to move on.
     */
    fun next(auto: Boolean): MusicTrack? = synchronized(lock) {
        if (items.isEmpty()) return@synchronized null
        if (successorPending) {
            successorPending = false
            if (!auto || mode != PlaybackMode.SHUFFLE) return@synchronized items[cursor]
            cursor = random.nextInt(items.size)
            return@synchronized items[cursor]
        }
        if (auto && mode == PlaybackMode.REPEAT_ONE) return@synchronized items.getOrNull(cursor)

        val target = when {
            auto && mode == PlaybackMode.SHUFFLE -> shuffleIndexLocked()
            auto && mode == PlaybackMode.SEQUENTIAL && cursor >= items.lastIndex -> return@synchronized null
            cursor >= items.lastIndex -> 0
            else -> cursor + 1
        }
        cursor = target
        items[target]
    }

    fun previous(): MusicTrack? = synchronized(lock) {
        successorPending = false
        if (items.isEmpty()) return@synchronized null
        cursor = if (cursor <= 0) items.lastIndex else cursor - 1
        items[cursor]
    }

    /** Moves to a queued track by position, which is what a click on a queue row means. */
    fun jumpTo(index: Int): MusicTrack? = synchronized(lock) {
        if (index !in items.indices) return@synchronized null
        successorPending = false
        cursor = index
        items[cursor]
    }

    fun seekToEnd() = synchronized(lock) {
        successorPending = false
        cursor = items.lastIndex
    }

    private fun shuffleIndexLocked(): Int {
        if (items.size <= 1) return (items.size - 1).coerceAtLeast(0)
        var candidate = random.nextInt(items.size)
        while (candidate == cursor) {
            candidate = random.nextInt(items.size)
        }
        return candidate
    }
}
