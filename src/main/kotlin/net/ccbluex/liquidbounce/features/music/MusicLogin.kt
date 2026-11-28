/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.features.music

/**
 * A sign-in that is in progress, as the UI needs to see it.
 *
 * The QR flow is a conversation: the client asks for a key, the phone scans it, then confirms it. Each of those steps
 * changes what the window shows, so the service reports them instead of blocking until the last one.
 */
sealed interface MusicLogin {
    /** The QR code a phone scans, and the key behind it. */
    data class QrCode(
        /** The `unikey` the polling endpoint wants. */
        val key: String,
        /** What is encoded in the image the window draws: a URL the NetEase app understands. */
        val content: String,
    ) : MusicLogin

    /** What polling a [QrCode] last reported. */
    enum class QrState {
        /** Nothing has scanned it yet. */
        WAITING,

        /** The phone scanned it and is asking the player to confirm. */
        SCANNED,

        /** The player confirmed; the cookie is now set and polling can stop. */
        AUTHORIZED,

        /** The code is no longer valid; the window asks for a new one. */
        EXPIRED,
    }

    /** Signs in with a phone number and a password, or with the SMS code sent to that number. */
    data class PhoneLogin(
        val phone: String,
        val password: String = "",
        val smsCode: String = "",
    ) : MusicLogin
}

/** Everything needed to draw a QR code: the module and the checksum of the payload. */
data class QrPayload(val text: String)
