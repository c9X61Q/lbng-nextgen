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

import net.ccbluex.liquidbounce.features.music.lyrics.LyricTimeline

interface MusicService {
    suspend fun search(query: String, limit: Int = 20): List<MusicTrack>
    suspend fun resolve(trackId: Long): ResolvedAudio
    suspend fun lyrics(trackId: Long): LyricTimeline
    suspend fun coverUrl(trackId: Long): String? = null

    /** The signed-in account, or `null` when the session is anonymous. */
    suspend fun account(): MusicAccount?

    /**
     * The playlists the signed-in account owns.
     *
     * Not every provider has an account or a playlist, but a service that has one must expose it here rather than
     * pretending the list is empty: an empty list means "this account has no playlists".
     */
    suspend fun playlists(userId: Long): List<MusicPlaylist>

    suspend fun playlistTracks(playlistId: Long): List<MusicTrack>

    /**
     * Asks for a fresh QR code to scan.
     *
     * The default implementation reports that the provider has no QR sign-in, so a service that only takes a cookie
     * does not have to write this method to say so.
     */
    suspend fun createQrLogin(): MusicLogin.QrCode? = null

    /** Polls a QR key; `null` when the provider has no QR sign-in. */
    suspend fun pollQrLogin(key: String): MusicLogin.QrState? = null

    /** Session issued by the last successful QR flow, if the provider supplies one. */
    fun issuedCookieValue(): String? = null

    /**
     * Signs in with a phone number and a password.
     *
     * Returns the cookie the provider issued, which the caller stores; a provider without phone sign-in returns `null`.
     */
    suspend fun loginWithPhone(phone: String, password: String): String? = null

    /** Sends the SMS code a phone sign-in can use instead of a password. */
    suspend fun sendPhoneCode(phone: String): Boolean = false

    /**
     * Signs in with a phone number and the SMS code sent by [sendPhoneCode].
     *
     * Returns the cookie the provider issued; a provider without SMS sign-in returns `null`.
     */
    suspend fun loginWithPhoneCode(phone: String, code: String): String? = null
}
