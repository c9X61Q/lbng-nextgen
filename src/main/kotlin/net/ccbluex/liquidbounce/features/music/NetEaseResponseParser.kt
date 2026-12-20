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

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.ccbluex.liquidbounce.features.music.lyrics.LrcParser
import net.ccbluex.liquidbounce.features.music.lyrics.LyricTimeline
import net.ccbluex.liquidbounce.features.music.lyrics.YrcParser
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

// One function per response shape: each is a distinct, single-purpose mapping.
@Suppress("TooManyFunctions")
object NetEaseResponseParser {

    internal fun cover(source: String, id: Long): String? {
        val root = parse(source)
        requireSuccess(root)
        val song = root.getAsJsonArray("songs")?.firstOrNull()?.asJsonObject ?: return null
        if (song.get("id")?.asLong != id) return null
        val album = song.path("album") ?: song.path("al") ?: return null
        val url = album.get("picUrl")?.takeUnless { it.isJsonNull }?.asString?.toHttpUrlOrNull() ?: return null
        if (!url.host.endsWith(".music.126.net") || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        return url.newBuilder().scheme("https").port(443).query("param=400y400").build().toString()
    }

    fun search(source: String): List<MusicTrack> {
        val root = parse(source)
        requireSuccess(root)
        val songs = root.path("result")?.getAsJsonArray("songs") ?: return emptyList()
        return songs.mapNotNull { element -> runCatching { parseTrack(element.asJsonObject) }.getOrNull() }
    }

    fun playback(source: String): ResolvedAudio {
        val root = parse(source)
        requireSuccess(root)
        val data = root.getAsJsonArray("data").firstOrNull()?.asJsonObject
            ?: throw MusicServiceException("NetEase returned no playback information")
        val itemCode = data.get("code")?.takeUnless { it.isJsonNull }?.asInt ?: 200
        val url = data.get("url")?.takeUnless { it.isJsonNull }?.asString
        if (itemCode != 200 || url.isNullOrBlank()) {
            throw MusicServiceException("Track is unavailable (NetEase code $itemCode)")
        }
        return ResolvedAudio(url, data.get("time")?.takeUnless { it.isJsonNull }?.asLong)
    }

    /**
     * `/api/user/account` answers 200 with `account` for a live session and 301/250 for an anonymous one, which is not
     * an error the player should see as a failure: it means "not signed in".
     */
    fun account(source: String): MusicAccount? {
        val root = parse(source)
        val account = root.path("account") ?: return null
        val id = account.get("id")?.takeUnless { it.isJsonNull }?.asLong ?: return null
        return MusicAccount(
            userId = id,
            nickname = account.path("userName")?.takeUnless { it.isJsonNull }?.asString ?: "NetEase user",
            vip = account.path("vipType")?.takeUnless { it.isJsonNull }?.asInt?.let { it > 0 } ?: false,
        )
    }

    fun lyrics(source: String): LyricTimeline {
        val root = parse(source)
        requireSuccess(root)
        val wordByWord = root.lyricText("yrc")
        val original = root.lyricText("lrc")
        val translated = root.lyricText("ytlrc").ifBlank { root.lyricText("tlyric") }

        // Word-by-word when the service has it, the plain line otherwise: the renderer only highlights what it
        // actually knows the timing of.
        val timeline = YrcParser.parse(wordByWord).takeUnless { it.isEmpty } ?: LrcParser.parse(original)
        if (translated.isBlank() || timeline.isEmpty) return timeline

        val translations = LrcParser.parse(translated).lines
            .groupBy { it.timeMillis }
            .mapValues { entry -> entry.value.joinToString(" / ") { it.text } }
        return LyricTimeline(
            lines = timeline.lines.map { it.copy(translation = translations[it.timeMillis]) },
            title = timeline.title,
            artist = timeline.artist,
            album = timeline.album,
        )
    }

    fun playlistTracks(source: String): List<MusicTrack> {
        val root = parse(source)
        requireSuccess(root)
        val playlist = root.path("playlist")
            ?: throw MusicServiceException("This playlist is not available to the current session")
        val tracks = playlist.getAsJsonArray("tracks") ?: return emptyList()
        return tracks.mapNotNull { element -> runCatching { parseTrack(element.asJsonObject) }.getOrNull() }
    }

    fun playlists(source: String): List<MusicPlaylist> {
        val root = parse(source)
        requireSuccess(root)
        val lists = root.getAsJsonArray("playlist") ?: return emptyList()
        return lists.mapNotNull { element ->
            runCatching {
                val list = element.asJsonObject
                MusicPlaylist(
                    id = list.get("id").asLong,
                    name = list.get("name").asString,
                    trackCount = list.get("trackCount")?.takeUnless { it.isJsonNull }?.asInt ?: 0,
                )
            }.getOrNull()
        }
    }

    /**
     * One track in the search, playlist and detail shapes.
     *
     * NetEase answers with `artists`/`album`/`duration` on the older endpoints and with the abbreviated
     * `ar`/`al`/`dt` on the newer ones, and a client that only understands one of them shows empty rows.
     */
    private fun parseTrack(song: JsonObject): MusicTrack {
        val artists = song.getAsJsonArray("artists") ?: song.getAsJsonArray("ar")
        val album = song.path("album") ?: song.path("al")
        val duration = song.get("duration")?.takeUnless { it.isJsonNull }?.asLong
            ?: song.get("dt")?.takeUnless { it.isJsonNull }?.asLong
            ?: 0L
        return MusicTrack(
            id = song.get("id").asLong,
            title = song.get("name").asString,
            artists = artists?.map { it.asJsonObject.get("name").asString }.orEmpty(),
            album = album?.get("name")?.takeUnless { it.isJsonNull }?.asString.orEmpty(),
            durationMillis = duration,
        )
    }

    private fun parse(source: String): JsonObject = try {
        JsonParser.parseString(source).asJsonObject
    } catch (exception: Exception) {
        throw MusicServiceException("Invalid NetEase response", exception)
    }

    private fun requireSuccess(root: JsonObject) {
        val code = root.get("code")?.asInt ?: throw MusicServiceException("NetEase response has no status code")
        if (code != 200) {
            throw MusicServiceException(netEaseMessage(code))
        }
    }

    /**
     * The message a sign-in failure carries.
     *
     * NetEase answers a rejected login with 200 and a failing `code` inside the body, so a login cannot be checked
     * with [requireSuccess] alone: the codes are what tell a wrong password (502) from a missing cookie (301).
     */
    internal fun requireLoginSuccess(source: String) {
        val root = parse(source)
        val code = root.get("code")?.asInt ?: throw MusicServiceException("NetEase response has no status code")
        if (code != 200) {
            val message = root.get("msg")?.takeUnless { it.isJsonNull }?.asString
            throw MusicServiceException(message?.takeIf { it.isNotBlank() } ?: netEaseMessage(code))
        }
    }

    /**
     * The answer to an SMS request.
     *
     * Like a login, this endpoint can answer HTTP 200 with a failing body code - "sent too often" is code 503 - so the
     * body code and its message are what the window has to show.
     */
    internal fun requireSmsSuccess(source: String) {
        val root = parse(source)
        val code = root.get("code")?.asInt ?: throw MusicServiceException("NetEase response has no status code")
        if (code != 200) {
            val message = root.get("msg")?.takeUnless { it.isJsonNull }?.asString
                ?: root.get("message")?.takeUnless { it.isJsonNull }?.asString
            throw MusicServiceException(message?.takeIf { it.isNotBlank() } ?: netEaseMessage(code))
        }
    }

    private fun netEaseMessage(code: Int): String = when (code) {
        301 -> "Sign in to continue (NetEase code 301)"
        502 -> "Wrong phone number or password (NetEase code 502)"
        -462 -> "NetEase asks for a captcha (code -462)"
        else -> "NetEase request failed with code $code"
    }

    /** The `unikey` a fresh QR code is polled with, or `null` when the service refused to issue one. */
    fun qrKey(source: String): String? {
        val root = parse(source)
        val code = root.get("code")?.asInt ?: return null
        if (code != 200) throw MusicServiceException(netEaseMessage(code))
        return root.get("unikey")?.takeUnless { it.isJsonNull }?.asString?.takeIf { it.isNotBlank() }
    }

    /**
     * The state of a QR sign-in, read from the polling endpoint.
     *
     * `800` means the code expired, `801` that nothing scanned it, `802` that the phone is asking for confirmation and
     * `803` that it was confirmed - at which point the response's `Set-Cookie` carries the session.
     */
    fun qrState(source: String): MusicLogin.QrState? {
        val root = parse(source)
        return when (root.get("code")?.asInt ?: return null) {
            800 -> MusicLogin.QrState.EXPIRED
            801 -> MusicLogin.QrState.WAITING
            802 -> MusicLogin.QrState.SCANNED
            803 -> MusicLogin.QrState.AUTHORIZED
            else -> null
        }
    }

    /** Optional lyric fields can be null or have an unexpected shape without invalidating the other formats. */
    private fun JsonObject.lyricText(name: String): String =
        path(name)?.get("lyric")?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isString }?.asString.orEmpty()

    private fun JsonObject.path(name: String): JsonObject? =
        get(name)?.takeIf { it.isJsonObject }?.asJsonObject
}
