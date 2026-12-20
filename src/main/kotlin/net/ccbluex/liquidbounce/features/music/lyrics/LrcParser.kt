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
package net.ccbluex.liquidbounce.features.music.lyrics

/**
 * One displayable line of a lyric file, positioned on the track's timeline.
 */
data class LyricLine(
    val timeMillis: Long,
    val text: String,
    val translation: String? = null,
    /** Word timings when the source provides them, `null` for a plain line. */
    val words: List<LyricWord>? = null,
    /** Timed line length from YRC, when the source provides one instead of only per-word durations. */
    val durationMillis: Long? = null,
) {
    /** Characters of [text] that have been sung at [positionMillis], for word-by-word highlighting. */
    fun sungCharactersAt(positionMillis: Long): Int {
        val words = words ?: return 0
        var sung = 0
        for (word in words) {
            if (word.timeMillis > positionMillis) break
            sung += word.text.length
        }
        return sung.coerceIn(0, text.length)
    }
}

/**
 * A parsed lyric file. Immutable: the renderer only reads it, so it can be handed to the game thread once and
 * reused for every frame of the song.
 */
class LyricTimeline(
    val lines: List<LyricLine>,
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
) {

    /**
     * Index of the line that is sung at [positionMillis], or `null` when the timeline is empty. Before the first
     * line, the first line already counts, so the opening lyric is visible while the track starts.
     */
    fun lineIndexAt(positionMillis: Long): Int? {
        if (lines.isEmpty()) return null

        var low = 0
        var high = lines.size - 1
        var found = 0
        while (low <= high) {
            val middle = (low + high) ushr 1
            if (lines[middle].timeMillis <= positionMillis) {
                found = middle
                low = middle + 1
            } else {
                high = middle - 1
            }
        }
        return found
    }

    val isEmpty: Boolean get() = lines.isEmpty()

    /**
     * The line shown at [positionMillis], the same line that [lineIndexAt] resolves.
     */
    fun currentLineAt(positionMillis: Long): LyricLine? = lineIndexAt(positionMillis)?.let(lines::get)
}

/**
 * Parses the LRC lyric format used by NetEase Cloud Music and most other lyric services.
 *
 * Supports several timestamps on one line, the `[ar:]`, `[ti:]` and `[al:]` metadata tags, and the `[offset:]`
 * correction. Lines that carry no valid timestamp are dropped instead of being shown at an invented position,
 * because a wrong position is worse than a missing line.
 */
object LrcParser {

    private val TIMESTAMP = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val TAG = Regex("""^\[(ar|ti|al|by|offset):(.*)]$""")

    fun parse(source: String): LyricTimeline {
        if (source.isBlank()) return LyricTimeline(emptyList())

        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var offsetMillis = 0L
        val lines = mutableListOf<LyricLine>()

        @Suppress("LoopWithTooManyJumpStatements")
        for (rawLine in source.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            TAG.find(line)?.let { match ->
                val value = match.groupValues[2].trim()
                when (match.groupValues[1].lowercase()) {
                    "ar" -> artist = value.ifEmpty { null }
                    "ti" -> title = value.ifEmpty { null }
                    "al" -> album = value.ifEmpty { null }
                    "offset" -> value.toLongOrNull()?.let { offsetMillis = it }
                }
                return@let
            }
            if (TAG.matches(line)) continue

            val stamps = TIMESTAMP.findAll(line).toList()
            if (stamps.isEmpty()) continue

            val text = TIMESTAMP.replace(line, "").trim()
            if (text.isEmpty()) continue

            for (stamp in stamps) {
                val time = stamp.toMillis() ?: continue
                lines += LyricLine(time + offsetMillis, text)
            }
        }

        lines.sortBy { it.timeMillis }
        return LyricTimeline(lines, title, artist, album)
    }

    /**
     * `null` for an out-of-range timestamp such as minute 99, so a malformed line is dropped.
     */
    private fun MatchResult.toMillis(): Long? {
        val minutes = groupValues[1].toLongOrNull() ?: return null
        val seconds = groupValues[2].toLongOrNull() ?: return null
        if (seconds >= 60) return null

        val fraction = groupValues[3]
        val millis = when (fraction.length) {
            0 -> 0L
            1 -> fraction.toLong() * 100
            2 -> fraction.toLong() * 10
            else -> fraction.take(3).toLong()
        }

        return minutes * 60_000 + seconds * 1_000 + millis
    }
}
