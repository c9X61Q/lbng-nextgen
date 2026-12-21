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

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.ccbluex.liquidbounce.api.core.HttpClient
import net.ccbluex.liquidbounce.features.music.lyrics.LyricTimeline
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.coroutines.executeAsync
import java.io.IOException

// The service mirrors one endpoint per operation, so its surface is wide by nature.
@Suppress("TooManyFunctions")
class NetEaseMusicService(
    baseUrl: String = "https://music.163.com",
    cookieProvider: () -> String? = { null },
) : MusicService {
    private val baseUrl = baseUrl.toHttpUrl()

    /**
     * The cookie the last sign-in call issued.
     *
     * NetEase answers a login with `Set-Cookie` headers rather than the body, so the session is captured at the HTTP
     * layer and handed straight to the caller. It is never logged.
     */
    @Volatile
    private var issuedCookie: String? = null

    private val client = HttpClient.defaultClient.newBuilder()
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val onService = request.url.host == this.baseUrl.host && request.url.scheme == this.baseUrl.scheme &&
                request.url.port == this.baseUrl.port
            val trustedSessionOrigin = onService && this.baseUrl.isHttps
            if (!onService && request.method != "GET") {
                throw IOException("The music service redirected a form outside its origin")
            }
            // The session goes to the service only, but every request has to look like the desktop client: the login
            // endpoints answer `401 ENC` to a plain form post and only accept it with `os=pc` on the request.
            val cookies = buildList {
                if (onService) add(DESKTOP_CLIENT_COOKIE)
                if (trustedSessionOrigin) cookieProvider()?.let { add(it) }
            }
            val response = chain.proceed(
                if (cookies.isEmpty()) {
                    if (request.header("Cookie") != null) request.newBuilder().removeHeader("Cookie").build() else request
                } else {
                    request.newBuilder()
                        .header("Cookie", cookies.joinToString("; "))
                        .header("User-Agent", BROWSER_AGENT)
                        .header("Referer", "$baseUrl/")
                        .build()
                },
            )
            // Only a login response carries a session worth keeping; every other response's cookies are noise.
            if (trustedSessionOrigin) {
                response.headers("Set-Cookie")
                    .firstNotNullOfOrNull { header -> header.substringBefore(';').takeIf { it.startsWith("MUSIC_U=") } }
                    ?.let { issuedCookie = it }
            }
            response
        }
        .build()

    override suspend fun search(query: String, limit: Int): List<MusicTrack> {
        require(query.isNotBlank()) { "Search query must not be blank" }
        val url = endpoint("/api/search/get/web") {
            addQueryParameter("s", query)
            addQueryParameter("type", "1")
            addQueryParameter("offset", "0")
            addQueryParameter("limit", limit.coerceIn(1, 50).toString())
        }
        return NetEaseResponseParser.search(get(url))
    }

    override suspend fun resolve(trackId: Long): ResolvedAudio {
        val body = FormBody.Builder()
            .add("ids", "[$trackId]")
            .add("level", "standard")
            .add("encodeType", "mp3")
            .build()
        return NetEaseResponseParser.playback(post(PLAYBACK_PATH, body))
    }

    override suspend fun account(): MusicAccount? =
        NetEaseResponseParser.account(get(endpoint("/api/user/account") {
            addQueryParameter("timestamp", System.currentTimeMillis().toString())
        }))

    override suspend fun playlists(userId: Long): List<MusicPlaylist> =
        NetEaseResponseParser.playlists(get(endpoint("/api/user/playlist") {
            addQueryParameter("uid", userId.toString())
            addQueryParameter("limit", "100")
            addQueryParameter("offset", "0")
        }))

    override suspend fun playlistTracks(playlistId: Long): List<MusicTrack> =
        NetEaseResponseParser.playlistTracks(get(endpoint("/api/v6/playlist/detail") {
            addQueryParameter("id", playlistId.toString())
            // The endpoint pages tracks; asking for the page size is what makes the list complete in one call.
            addQueryParameter("n", "1000")
            addQueryParameter("s", "0")
        }))

    override suspend fun coverUrl(trackId: Long): String? =
        NetEaseResponseParser.cover(get(endpoint("/api/song/detail") {
            addQueryParameter("ids", "[$trackId]")
        }), trackId)

    override suspend fun lyrics(trackId: Long): LyricTimeline {
        val url = endpoint("/api/song/lyric") {
            addQueryParameter("id", trackId.toString())
            addQueryParameter("lv", "1")
            addQueryParameter("tv", "1")
            // Word-by-word timings; the parser falls back to the plain line when the service has none.
            addQueryParameter("yv", "1")
            addQueryParameter("ytv", "1")
        }
        return NetEaseResponseParser.lyrics(get(url))
    }

    /**
     * Asks for a fresh QR code.
     *
     * The key is the whole state: the image the window draws is a URL that carries it, so a scanned code and a
     * re-drawn one are the same sign-in from the service's point of view.
     */
    override suspend fun createQrLogin(): MusicLogin.QrCode? {
        val key = NetEaseResponseParser.qrKey(post("/api/login/qrcode/unikey", FormBody.Builder()
            .add("type", "1")
            .build())) ?: return null
        issuedCookie = null
        return MusicLogin.QrCode(key, "https://music.163.com/login?codekey=$key")
    }

    override suspend fun pollQrLogin(key: String): MusicLogin.QrState? {
        val body = FormBody.Builder()
            .add("key", key)
            .add("type", "1")
            .build()
        return NetEaseResponseParser.qrState(post("/api/login/qrcode/client/login", body))
    }

    /**
     * Signs in with a phone number and a password.
     *
     * This is the `/api/login/cellphone` form the desktop client uses: `phone`, `countrycode`, `password` and
     * `rememberLogin`, all over HTTPS. The session is read from the response headers, not the body.
     */
    override suspend fun loginWithPhone(phone: String, password: String): String? {
        issuedCookie = null
        val body = FormBody.Builder()
            .add("phone", phone)
            .add("countrycode", "86")
            .add("password", password)
            .add("rememberLogin", "true")
            .build()
        val response = post("/api/login/cellphone", body)
        // A non-200 code is a rejected login; the parser turns it into the message the window shows.
        NetEaseResponseParser.requireLoginSuccess(response)
        return issuedCookie
    }

    /**
     * Sends the sign-in code by SMS.
     *
     * NetEase's desktop endpoints use `/api/sms/captcha/sent` with the number and its country code; a refusal is an
     * HTTP 200 whose body carries a non-200 code and the sentence the window shows.
     */
    override suspend fun sendPhoneCode(phone: String): Boolean {
        val body = FormBody.Builder()
            .add("phone", phone)
            .add("ctcode", "86")
            .build()
        NetEaseResponseParser.requireSmsSuccess(post("/api/sms/captcha/sent", body))
        return true
    }

    /**
     * Signs in with a phone number and the SMS code.
     *
     * This uses the current `/api/w/login/cellphone` endpoint rather than the password endpoint: it is the one that
     * accepts `captcha` in place of a password.
     */
    override suspend fun loginWithPhoneCode(phone: String, code: String): String? {
        issuedCookie = null
        val body = FormBody.Builder()
            .add("phone", phone)
            .add("countrycode", "86")
            .add("captcha", code)
            .add("rememberLogin", "true")
            .build()
        val response = post("/api/w/login/cellphone", body)
        NetEaseResponseParser.requireLoginSuccess(response)
        return issuedCookie
    }

    private fun endpoint(path: String, builder: HttpUrl.Builder.() -> Unit = {}): HttpUrl =
        baseUrl.newBuilder().encodedPath(path).apply(builder).build()

    /** The cookie the last login call issued, already normalized to `MUSIC_U=…`; `null` when none arrived. */
    override fun issuedCookieValue(): String? = issuedCookie?.takeIf { it.isNotBlank() }

    private suspend fun get(url: HttpUrl): String = execute(Request.Builder().url(url).get().build())

    private suspend fun post(path: String, body: FormBody): String =
        execute(Request.Builder().url(endpoint(path)).post(body).build())

    private suspend fun execute(request: Request): String = withContext(Dispatchers.IO) {
        client.newCall(request).executeAsync().use { response ->
            val body = response.body.string()
            if (!response.isSuccessful) {
                if (request.url.encodedPath == PLAYBACK_PATH && (response.code == 408 || response.code in 500..599)) {
                    throw IOException("NetEase HTTP ${response.code}")
                }
                throw MusicServiceException("NetEase HTTP ${response.code}")
            }
            body
        }
    }

    private companion object {
        const val PLAYBACK_PATH = "/api/song/enhance/player/url/v1"

        /** Pins the desktop client the endpoints were written for; without it a login post is refused. */
        const val DESKTOP_CLIENT_COOKIE = "os=pc; appver=8.9.70"

        /** A browser identity, because the login endpoints reject the client's own agent. */
        const val BROWSER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
    }
}
