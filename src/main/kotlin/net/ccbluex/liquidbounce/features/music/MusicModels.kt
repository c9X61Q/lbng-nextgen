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

data class MusicTrack(
    val id: Long,
    val title: String,
    val artists: List<String>,
    val album: String,
    val durationMillis: Long,
) {
    val artist: String get() = artists.joinToString(" / ")
}

data class ResolvedAudio(
    val url: String,
    val durationMillis: Long? = null,
)

/** The account a service session resolved to; only what the player needs to see. */
data class MusicAccount(
    val userId: Long,
    val nickname: String,
    val vip: Boolean = false,
)

/** A playlist the account owns, as the service lists it. */
data class MusicPlaylist(
    val id: Long,
    val name: String,
    val trackCount: Int = 0,
)

/** A player-owned list. Unlike [MusicPlaylist], it is stored locally and can be edited without an account. */
data class LocalPlaylist(
    val id: Long,
    val name: String,
    val tracks: List<MusicTrack> = emptyList(),
    val mode: PlaybackMode = PlaybackMode.SEQUENTIAL,
) {
    val trackCount: Int get() = tracks.size
}

class MusicServiceException(message: String, cause: Throwable? = null) : Exception(message, cause)
