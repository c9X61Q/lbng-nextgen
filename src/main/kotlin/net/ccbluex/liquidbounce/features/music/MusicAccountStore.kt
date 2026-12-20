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
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

internal data class MusicAccountsSnapshot(
    val accounts: List<MusicAccount> = emptyList(),
    val activeId: Long? = null,
    val canImportLegacy: Boolean = false,
)

internal data class MusicAccountKey(val origin: String, val userId: Long)

// Not a data class: accidental stringification must not contain the session credential.
internal class SavedMusicAccount(val origin: String, val account: MusicAccount, val cookie: String) {
    val key get() = MusicAccountKey(origin, account.userId)
}

internal class MusicAccountBook(
    val sessions: List<SavedMusicAccount> = emptyList(),
    val active: MusicAccountKey? = null,
    val legacyHandled: Boolean = false,
) {
    fun view(origin: String, legacyExists: Boolean = false) = MusicAccountsSnapshot(
        sessions.filter { it.origin == origin }.map { it.account },
        active?.takeIf { it.origin == origin }?.userId,
        legacyExists && !legacyHandled,
    )

    fun activeCookie(origin: String): String? {
        val key = active?.takeIf { it.origin == origin } ?: return null
        return sessions.firstOrNull { it.key == key }?.cookie
    }

    fun remember(origin: String, account: MusicAccount, cookie: String, handlesLegacy: Boolean = false): MusicAccountBook {
        val entry = SavedMusicAccount(origin, account, cookie)
        val previouslySaved = sessions.any { it.key == entry.key }
        val updated = if (previouslySaved) sessions.map { if (it.key == entry.key) entry else it } else sessions + entry
        return MusicAccountBook(updated, entry.key, legacyHandled || handlesLegacy)
    }

    fun select(origin: String, id: Long): MusicAccountBook? {
        val key = MusicAccountKey(origin, id)
        if (sessions.none { it.key == key }) return null
        return if (active == key) this else MusicAccountBook(sessions, key, legacyHandled)
    }

    fun remove(origin: String, id: Long): MusicAccountBook? {
        val key = MusicAccountKey(origin, id)
        if (sessions.none { it.key == key }) return null
        return MusicAccountBook(sessions.filterNot { it.key == key }, active?.takeUnless { it == key }, legacyHandled)
    }

    fun guest(): MusicAccountBook = if (active == null) this else MusicAccountBook(sessions, null, legacyHandled)

    fun discardLegacy() = MusicAccountBook(sessions, active, true)
}

/** Only the music session cookie is persisted. Passwords, phone numbers and one-time codes are never saved. */
internal class MusicAccountStore(private val file: Path) {
    fun load(): MusicAccountBook {
        if (Files.notExists(file)) return MusicAccountBook()
        // Refuse an unreadable or unknown save rather than replacing it with an empty list.
        val json = JsonParser.parseString(Files.readString(file)).asJsonObject
        check(json.get("version").asInt == 1) { "Unsupported music account file" }
        val sessions = json.getAsJsonArray("accounts").map { value ->
            val entry = value.asJsonObject
            SavedMusicAccount(
                origin = entry.get("origin").asString,
                account = MusicAccount(entry.get("id").asLong, entry.get("name").asString, entry.get("vip").asBoolean),
                cookie = checkNotNull(musicCookie(entry.get("session").asString)) { "Invalid saved music session" },
            )
        }
        val active = json.getAsJsonObject("active")?.let { MusicAccountKey(it.get("origin").asString, it.get("id").asLong) }
            ?.takeIf { key -> sessions.any { it.key == key } }
        return MusicAccountBook(sessions, active, json.get("legacyHandled")?.asBoolean == true)
    }

    fun save(book: MusicAccountBook) {
        val state = JsonObject().apply {
            addProperty("version", 1)
            addProperty("legacyHandled", book.legacyHandled)
            add("accounts", JsonArray().apply {
                book.sessions.forEach { entry ->
                    add(JsonObject().apply {
                        addProperty("origin", entry.origin)
                        addProperty("id", entry.account.userId)
                        addProperty("name", entry.account.nickname)
                        addProperty("vip", entry.account.vip)
                        addProperty("session", entry.cookie)
                    })
                }
            })
            book.active?.let { key ->
                add("active", JsonObject().apply {
                    addProperty("origin", key.origin)
                    addProperty("id", key.userId)
                })
            }
        }
        val directory = file.toAbsolutePath().parent
        Files.createDirectories(directory)
        val temporary = if (Files.getFileStore(directory).supportsFileAttributeView("posix")) {
            val privateFile = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------"))
            Files.createTempFile(directory, ".accounts-", ".tmp", privateFile)
        } else {
            Files.createTempFile(directory, ".accounts-", ".tmp")
        }
        try {
            Files.writeString(temporary, state.toString())
            try {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

internal fun musicCookie(source: String?): String? {
    val value = source?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val token = value.split(';').firstNotNullOfOrNull { field ->
        field.trim().takeIf { it.startsWith("MUSIC_U=") }?.removePrefix("MUSIC_U=")
    } ?: value.takeUnless { ';' in it || '=' in it } ?: return null
    if (token.length !in 1..4096 || token.any { it !in '!'..'~' || it == ';' || it == ',' }) return null
    return "MUSIC_U=$token"
}
