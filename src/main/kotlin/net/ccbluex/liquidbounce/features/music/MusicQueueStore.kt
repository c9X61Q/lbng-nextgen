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

/**
 * The queue as it survives a restart: the tracks and the position, in one small JSON file.
 *
 * Only the metadata is stored. A resolved audio URL is a short-lived, session-bound link, so saving it would produce a
 * file that fails on the next launch and looks like a broken player; the URL is requested again when playback starts.
 * The play mode is not here either: it is a module setting, which already persists and is what the player edits.
 */
object MusicQueueStore {

    data class SavedQueue(
        val tracks: List<MusicTrack>,
        val index: Int,
    )

    fun encode(tracks: List<MusicTrack>, index: Int): String {
        val array = JsonArray()
        tracks.forEach { track ->
            array.add(
                JsonObject().apply {
                    addProperty("id", track.id)
                    addProperty("title", track.title)
                    addProperty("artists", track.artists.joinToString("\u0001"))
                    addProperty("album", track.album)
                    addProperty("duration", track.durationMillis)
                },
            )
        }
        return JsonObject().apply {
            add("tracks", array)
            addProperty("index", index)
        }.toString()
    }

    fun decode(source: String): SavedQueue? {
        if (source.isBlank()) return null
        val root = runCatching { JsonParser.parseString(source).asJsonObject }.getOrNull() ?: return null
        val array = root.getAsJsonArray("tracks") ?: return null
        val tracks = array.mapNotNull { element ->
            runCatching {
                val track = element.asJsonObject
                MusicTrack(
                    id = track.get("id").asLong,
                    title = track.get("title").asString,
                    artists = track.get("artists").asString.split('\u0001').filter { it.isNotEmpty() },
                    album = track.get("album")?.takeUnless { it.isJsonNull }?.asString.orEmpty(),
                    durationMillis = track.get("duration")?.takeUnless { it.isJsonNull }?.asLong ?: 0L,
                )
            }.getOrNull()
        }
        if (tracks.isEmpty()) return null
        val index = (root.get("index")?.takeUnless { it.isJsonNull }?.asInt ?: 0)
            .coerceIn(0, tracks.lastIndex)
        return SavedQueue(tracks, index)
    }
}
