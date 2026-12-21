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

/**
 * The local song lists. Every mutation replaces an immutable list, so render and IO threads can safely take snapshots.
 */
class MusicPlaylistLibrary {
    private val lock = Any()
    private var lists: List<LocalPlaylist> = emptyList()
    private var nextId = 1L

    val all: List<LocalPlaylist> get() = synchronized(lock) { lists }

    fun restore(saved: List<LocalPlaylist>) = synchronized(lock) {
        lists = saved.filter { it.id > 0L }.distinctBy(LocalPlaylist::id)
        nextId = (lists.maxOfOrNull(LocalPlaylist::id) ?: 0L) + 1L
    }

    fun get(id: Long): LocalPlaylist? = synchronized(lock) { lists.firstOrNull { it.id == id } }

    fun create(name: String): LocalPlaylist = synchronized(lock) {
        val base = name.trim().take(MAX_NAME_LENGTH).ifEmpty { "Playlist" }
        val unique = uniqueNameLocked(base)
        LocalPlaylist(nextId++, unique).also { lists = lists + it }
    }

    /** Returns `false` when the same track is already in the list. */
    fun addTrack(id: Long, track: MusicTrack): Boolean = synchronized(lock) {
        val index = lists.indexOfFirst { it.id == id }
        if (index < 0) return@synchronized false
        val playlist = lists[index]
        if (playlist.tracks.any { it.id == track.id }) return@synchronized false
        lists = lists.toMutableList().also {
            it[index] = playlist.copy(tracks = playlist.tracks + track)
        }
        true
    }

    fun removeTrack(id: Long, trackId: Long): Boolean = synchronized(lock) {
        val index = lists.indexOfFirst { it.id == id }
        if (index < 0) return@synchronized false
        val playlist = lists[index]
        val kept = playlist.tracks.filterNot { it.id == trackId }
        if (kept.size == playlist.tracks.size) return@synchronized false
        lists = lists.toMutableList().also { it[index] = playlist.copy(tracks = kept) }
        true
    }

    fun setMode(id: Long, mode: PlaybackMode): LocalPlaylist? = synchronized(lock) {
        val index = lists.indexOfFirst { it.id == id }
        if (index < 0) return@synchronized null
        if (mode != PlaybackMode.SEQUENTIAL && mode != PlaybackMode.REPEAT_ONE) return@synchronized null
        lists[index].copy(mode = mode).also {
            lists = lists.toMutableList().also { mutable -> mutable[index] = it }
        }
    }

    fun delete(id: Long): Boolean = synchronized(lock) {
        val filtered = lists.filterNot { it.id == id }
        if (filtered.size == lists.size) {
            false
        } else {
            lists = filtered
            true
        }
    }

    private fun uniqueNameLocked(base: String): String {
        if (lists.none { it.name.equals(base, ignoreCase = true) }) return base
        var suffix = 2
        while (true) {
            val candidate = "$base $suffix"
            if (lists.none { it.name.equals(candidate, ignoreCase = true) }) return candidate
            suffix++
        }
    }

    private companion object {
        const val MAX_NAME_LENGTH = 48
    }
}
