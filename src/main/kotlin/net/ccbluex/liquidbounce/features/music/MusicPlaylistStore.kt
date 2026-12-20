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

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/** JSON persistence for local playlists; only track metadata and the per-list playback mode are stored. */
object MusicPlaylistStore {
    fun encode(playlists: List<LocalPlaylist>): String {
        val array = JsonArray()
        playlists.forEach { playlist ->
            val tracks = JsonArray()
            playlist.tracks.forEach { tracks.add(MusicTrackJson.encode(it)) }
            array.add(
                JsonObject().apply {
                    addProperty("id", playlist.id)
                    addProperty("name", playlist.name)
                    addProperty("mode", playlist.mode.tag)
                    add("tracks", tracks)
                },
            )
        }
        return JsonObject().apply { add("playlists", array) }.toString()
    }

    fun decode(source: String): List<LocalPlaylist>? {
        if (source.isBlank()) return null
        val root = runCatching { JsonParser.parseString(source).asJsonObject }.getOrNull() ?: return null
        val array = root.get("playlists")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        return array.mapNotNull { element ->
            runCatching {
                val playlist = element.asJsonObject
                val trackArray = playlist.get("tracks")?.takeIf { it.isJsonArray }?.asJsonArray ?: JsonArray()
                val tracks = trackArray.mapNotNull {
                    runCatching { MusicTrackJson.decode(it.asJsonObject) }.getOrNull()
                }
                LocalPlaylist(
                    id = playlist.get("id").asLong,
                    name = playlist.get("name").asString.trim(),
                    tracks = tracks,
                    mode = decodeMode(playlist.get("mode")?.takeUnless { it.isJsonNull }?.asString),
                )
            }.getOrNull()?.takeIf { it.id > 0L && it.name.isNotEmpty() }
        }
    }

    private fun decodeMode(value: String?): PlaybackMode =
        PlaybackMode.entries.firstOrNull { it.tag.equals(value, ignoreCase = true) || it.name.equals(value, true) }
            ?: PlaybackMode.SEQUENTIAL
}
