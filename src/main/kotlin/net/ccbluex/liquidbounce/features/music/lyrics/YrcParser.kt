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
 * One word (usually one character) of a lyric line with its own timing, as NetEase's YRC format provides it.
 */
data class LyricWord(
    val timeMillis: Long,
    val durationMillis: Long,
    val text: String,
)

/**
 * Parses NetEase's word-by-word lyric format, which carries a timestamp per character:
 *
 * ```
 * [24080,5080](24080,280,0)半(24360,210,0)夜(24570,560,0)睡 ... 歌
 * ```
 *
 * The leading `[start,duration]` is the line, each parenthesised triple is one word. Lines without any word are
 * dropped, the same way [LrcParser] drops lines without a timestamp: a line nobody can place is worse than none.
 */
object YrcParser {

    private val LINE = Regex("""^\[(\d+),(\d+)]\s*(.*)$""")
    private val WORD = Regex("""\((\d+),(\d+),\d+\)([^(]*)""")

    fun parse(source: String): LyricTimeline {
        if (source.isBlank()) return LyricTimeline(emptyList())

        val lines = ArrayList<LyricLine>()
        for (raw in source.lineSequence()) {
            val lineMatch = LINE.matchEntire(raw.trim()) ?: continue
            val lineStart = lineMatch.groupValues[1].toLongOrNull() ?: continue
            val lineDuration = lineMatch.groupValues[2].toLongOrNull() ?: continue
            val body = lineMatch.groupValues[3]
            val words = WORD.findAll(body).mapNotNull { match ->
                val text = match.groupValues[3]
                val start = match.groupValues[1].toLongOrNull() ?: return@mapNotNull null
                val length = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
                if (text.isEmpty()) null else LyricWord(start, length, text)
            }.toList()
            if (words.isEmpty()) continue

            val text = words.joinToString("") { it.text }.trim()
            if (text.isEmpty()) continue
            lines += LyricLine(
                timeMillis = lineStart,
                text = text,
                words = words,
                durationMillis = lineDuration,
            )
        }

        lines.sortBy { it.timeMillis }
        return LyricTimeline(lines)
    }
}
