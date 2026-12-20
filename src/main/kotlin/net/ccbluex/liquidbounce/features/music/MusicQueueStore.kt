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
 * Playback mode belongs to ModuleMusic. Ignore mode fields in older queue files.
 */
object MusicQueueStore {

    data class SavedQueue(
        val tracks: List<MusicTrack>,
        val index: Int,
    )

    fun encode(tracks: List<MusicTrack>, index: Int): String {
        val array = JsonArray()
        tracks.forEach { track ->
            array.add(MusicTrackJson.encode(track))
        }
        return JsonObject().apply {
            add("tracks", array)
            addProperty("index", index)
        }.toString()
    }

    fun decode(source: String): SavedQueue? {
        if (source.isBlank()) return null
        val root = runCatching { JsonParser.parseString(source).asJsonObject }.getOrNull() ?: return null
        val array = root.get("tracks")?.takeIf { it.isJsonArray }?.asJsonArray ?: return null
        val tracks = array.mapNotNull { element ->
            runCatching { MusicTrackJson.decode(element.asJsonObject) }.getOrNull()
        }
        if (tracks.isEmpty()) return null
        val index = (root.get("index")?.takeIf { it.isJsonPrimitive }?.asString?.toIntOrNull() ?: 0)
            .coerceIn(0, tracks.lastIndex)
        return SavedQueue(tracks, index)
    }
}

/** The small metadata record shared by the queue and local lists. Audio URLs are never persisted. */
internal object MusicTrackJson {
    fun encode(track: MusicTrack): JsonObject = JsonObject().apply {
        addProperty("id", track.id)
        addProperty("title", track.title)
        addProperty("artists", track.artists.joinToString("\u0001"))
        addProperty("album", track.album)
        addProperty("duration", track.durationMillis)
    }

    fun decode(track: JsonObject): MusicTrack? = runCatching {
        MusicTrack(
            id = track.get("id").asLong,
            title = track.get("title").asString,
            artists = track.get("artists").asString.split('\u0001').filter { it.isNotEmpty() },
            album = track.get("album")?.takeUnless { it.isJsonNull }?.asString.orEmpty(),
            durationMillis = track.get("duration")?.takeUnless { it.isJsonNull }?.asLong ?: 0L,
        )
    }.getOrNull()
}
