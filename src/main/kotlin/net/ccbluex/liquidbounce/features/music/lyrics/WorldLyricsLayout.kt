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

import net.ccbluex.liquidbounce.render.engine.font.FontRenderer
import net.ccbluex.liquidbounce.utils.text.asPlainText

/** One visible line and its neighbors; a seek or a replacement timeline invalidates the layout. */
internal class WorldLyricsLayoutCache {
    private var timeline: LyricTimeline? = null
    private var index = -1
    private var layout: WorldLyricsLayout? = null

    fun resolve(timeline: LyricTimeline, frame: LyricsFrame): WorldLyricsLayout {
        val cached = layout
        if (cached != null && this.timeline === timeline && index == frame.index) return cached
        return WorldLyricsLayout(frame.current, frame.next).also {
            this.timeline = timeline
            index = frame.index
            layout = it
        }
    }

    fun clear() {
        timeline = null
        index = -1
        layout = null
    }
}

internal class WorldLyricText(val value: String) {
    val component = value.asPlainText()
    val run = FontRenderer.WorldTextRun()
    val hasInk = value.isNotBlank()
}

internal class WorldLyricPiece(val text: WorldLyricText, val timeMillis: Long) {
    var advance = 0f
    var centerFromLeft = 0f
}

internal class WorldLyricsLayout(current: LyricLine, following: LyricLine?) {
    val current = WorldLyricText(current.text)
    val translation = current.translation?.takeIf { it.isNotBlank() }?.let(::WorldLyricText)
    val next = following?.text?.takeIf { it.isNotBlank() }?.let(::WorldLyricText)
    val pieces = timedPieces(current)
    private var piecesWidth = 0f

    /** Each visible piece is prepared once. A font change or newly available glyph may change its advance. */
    inline fun preparePieces(prepare: (WorldLyricText) -> Float): Float {
        var changed = false
        for (piece in pieces) {
            val advance = prepare(piece.text)
            if (advance != piece.advance) {
                piece.advance = advance
                changed = true
            }
        }
        if (changed) {
            var cursor = 0f
            for (piece in pieces) {
                piece.centerFromLeft = cursor + piece.advance / 2f
                cursor += piece.advance
            }
            piecesWidth = cursor
        }
        return piecesWidth
    }

    private fun timedPieces(line: LyricLine): List<WorldLyricPiece> {
        val words = line.words ?: return emptyList()
        val joined = words.joinToString("") { it.text }
        val from: Int
        val to: Int
        if (joined == line.text) {
            from = 0
            to = joined.length
        } else {
            // YRC trims the display line; retain each surviving character's source timestamp.
            if (joined.trim() != line.text || line.text.isEmpty()) return emptyList()
            from = joined.indexOfFirst { !it.isWhitespace() }
            to = from + line.text.length
        }

        var offset = 0
        return buildList {
            for (word in words) {
                val start = maxOf(from, offset)
                offset += word.text.length
                val end = minOf(to, offset)
                if (start < end) add(WorldLyricPiece(WorldLyricText(joined.substring(start, end)), word.timeMillis))
            }
        }
    }
}
