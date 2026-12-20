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

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Validates a new session separately from the active account, then commits the change once to local storage. */
@Suppress("TooManyFunctions")
internal class MusicAccountManager(
    private val store: MusicAccountStore,
    private val createService: (String, String?) -> MusicService = { endpoint, cookie ->
        NetEaseMusicService(endpoint, cookieProvider = { cookie })
    },
) {
    private val lock = Any()
    private val initialBook by lazy { runCatching(store::load) }
    private var changedBook: MusicAccountBook? = null
    private var endpoint = DEFAULT_ENDPOINT
    private var origin: String? = DEFAULT_ENDPOINT
    private var legacyCookie: String? = null
    private var cachedService: MusicService? = null
    private var attemptVersion = 0L
    private var qr: PendingQr? = null

    private data class LoginAttempt(val endpoint: String, val origin: String, val version: Long)
    private class PendingQr(val attempt: LoginAttempt, val login: MusicService, val code: MusicLogin.QrCode)

    private fun book(): MusicAccountBook = changedBook ?: initialBook.getOrThrow()

    fun snapshot(): MusicAccountsSnapshot = synchronized(lock) {
        val currentOrigin = origin ?: return MusicAccountsSnapshot()
        val saved = runCatching { book() }.getOrNull() ?: return MusicAccountsSnapshot()
        saved.view(currentOrigin, legacyExists = currentOrigin == DEFAULT_ENDPOINT && legacyCookie != null)
    }

    fun service(): MusicService = synchronized(lock) {
        cachedService?.let { return it }
        val cookie = origin?.let { runCatching { book().activeCookie(it) }.getOrNull() }
        createService(endpoint, cookie).also { cachedService = it }
    }

    fun configure(value: String) {
        val url = value.toHttpUrlOrNull() ?: return
        synchronized(lock) {
            endpoint = url.toString()
            origin = if (url.isHttps) {
                url.newBuilder().username("").password("").encodedPath("/").query(null).fragment(null).build().toString()
            } else {
                null
            }
            cachedService = null
            invalidateLogin()
        }
    }

    fun setLegacyCookie(value: String?) = synchronized(lock) {
        legacyCookie = musicCookie(value)
    }

    fun select(id: Long): Boolean = update { book, origin -> book.select(origin, id) }
    fun remove(id: Long): Boolean = update { book, origin -> book.remove(origin, id) }
    fun guest(): Boolean = update { book, _ -> book.guest() }
    fun discardLegacy(): Boolean = update { book, origin ->
        book.discardLegacy().takeIf { origin == DEFAULT_ENDPOINT }
    }

    private fun update(change: (MusicAccountBook, String) -> MusicAccountBook?): Boolean = synchronized(lock) {
        val currentOrigin = origin ?: return false
        val before = book()
        val after = change(before, currentOrigin) ?: return false
        if (after !== before) commit(after)
        true
    }

    private fun commit(updated: MusicAccountBook) {
        store.save(updated)
        changedBook = updated
        cachedService = null
        if (updated.legacyHandled) legacyCookie = null
        invalidateLogin()
    }

    private fun invalidateLogin() {
        attemptVersion++
        qr = null
    }

    fun cancelLogin() = synchronized(lock) { invalidateLogin() }

    private fun beginLogin(): LoginAttempt? = synchronized(lock) {
        val currentOrigin = origin ?: return null
        invalidateLogin()
        LoginAttempt(endpoint, currentOrigin, attemptVersion)
    }

    suspend fun verifyCookie(value: String): Boolean {
        val attempt = beginLogin() ?: return false
        return accept(attempt, value)
    }

    suspend fun importLegacy(): Boolean {
        val value = synchronized(lock) {
            legacyCookie?.takeIf { origin == DEFAULT_ENDPOINT && !book().legacyHandled }
        } ?: return false
        val attempt = beginLogin()?.takeIf { it.origin == DEFAULT_ENDPOINT } ?: return false
        return accept(attempt, value)
    }

    suspend fun loginWithPhone(phone: String, value: String, sms: Boolean): Boolean {
        val attempt = beginLogin() ?: return false
        val login = createService(attempt.endpoint, null)
        val issued = if (sms) login.loginWithPhoneCode(phone, value) else login.loginWithPhone(phone, value)
        return accept(attempt, issued)
    }

    suspend fun sendPhoneCode(phone: String): Boolean {
        val address = synchronized(lock) { endpoint.takeIf { origin != null } } ?: return false
        return createService(address, null).sendPhoneCode(phone)
    }

    val pendingQr: MusicLogin.QrCode? get() = synchronized(lock) { qr?.code }

    suspend fun startQr(): MusicLogin.QrCode? {
        val attempt = beginLogin() ?: return null
        val login = createService(attempt.endpoint, null)
        val code = login.createQrLogin() ?: return null
        currentCoroutineContext().ensureActive()
        return synchronized(lock) {
            if (attempt.version != attemptVersion) return null
            qr = PendingQr(attempt, login, code)
            code
        }
    }

    suspend fun pollQr(): MusicLogin.QrState? {
        val pending = synchronized(lock) { qr } ?: return null
        val status = pending.login.pollQrLogin(pending.code.key) ?: return null
        return when (status) {
            MusicLogin.QrState.AUTHORIZED -> try {
                status.takeIf { accept(pending.attempt, pending.login.issuedCookieValue()) }
            } finally {
                synchronized(lock) { if (qr === pending) invalidateLogin() }
            }
            else -> synchronized(lock) {
                if (qr !== pending) return null
                if (status == MusicLogin.QrState.EXPIRED) invalidateLogin()
                status
            }
        }
    }

    private suspend fun accept(attempt: LoginAttempt, candidate: String?): Boolean {
        val cookie = musicCookie(candidate) ?: return false
        val account = createService(attempt.endpoint, cookie).account() ?: return false
        currentCoroutineContext().ensureActive()
        return synchronized(lock) {
            if (attempt.version != attemptVersion) return false
            val migratesLegacy = attempt.origin == DEFAULT_ENDPOINT && cookie == legacyCookie
            commit(book().remember(attempt.origin, account, cookie, handlesLegacy = migratesLegacy))
            true
        }
    }

    private companion object {
        const val DEFAULT_ENDPOINT = "https://music.163.com/"
    }
}
