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

internal data class ScreenLyricsFrame(
    val index: Int,
    val previous: LyricLine?,
    val current: LyricLine,
    val next: LyricLine?,
    val positionMillis: Long,
    /** 1 means a new line has just started moving up into the focus row; 0 is settled. */
    val scrollRows: Float,
)

internal fun screenLyricsFrame(
    timeline: LyricTimeline,
    audioMillis: Long,
    offsetMillis: Long,
    transitionMillis: Long = 360L,
): ScreenLyricsFrame? {
    val position = LyricsEngine.shiftedPosition(audioMillis, offsetMillis)
    val index = timeline.lineIndexAt(position) ?: return null
    val line = timeline.lines[index]
    val next = timeline.lines.getOrNull(index + 1)
    val duration = next?.let { (it.timeMillis - line.timeMillis).coerceAtLeast(1L) }
        ?.coerceAtMost(transitionMillis) ?: transitionMillis
    val remaining = if (index == 0 || duration <= 0L) 0f else {
        1f - ((position - line.timeMillis).toFloat() / duration).coerceIn(0f, 1f)
    }
    return ScreenLyricsFrame(index, timeline.lines.getOrNull(index - 1), line, next, position,
        remaining * remaining * remaining)
}

private val GRAPHEME = Regex("""\X""")

/** Original UTF-16 offsets, but only at boundaries of entire graphemes. */
internal fun lyricBoundaries(text: String): IntArray =
    (sequenceOf(0) + GRAPHEME.findAll(text).map { it.range.last + 1 }).toList().toIntArray()

internal data class ScreenLyricProgress(val start: Int, val end: Int, val fraction: Float)

/** Stable grapheme spans prepared once for the line; only the fractional reveal is evaluated each frame. */
internal class TimedLyricReveal(private val line: LyricLine) {
    private val boundaries = lyricBoundaries(line.text)
    private val spans = buildSpans()

    private data class Span(val first: Int, val end: Int, val time: Long, val duration: Long)

    private fun buildSpans(): List<Span> {
        val words = line.words ?: return emptyList()
        val joined = words.joinToString("") { it.text }
        val start = if (joined == line.text) 0 else {
            if (joined.trim() != line.text || line.text.isEmpty()) return emptyList()
            joined.indexOfFirst { !it.isWhitespace() }
        }
        val spans = ArrayList<Span>(words.size)
        var offset = -start
        for (word in words) {
            val left = offset.coerceAtLeast(0)
            offset += word.text.length
            val right = offset.coerceAtMost(line.text.length)
            if (left >= right) continue
            if (word.timeMillis < 0L || (spans.lastOrNull()?.time ?: 0L) > word.timeMillis) return emptyList()
            val first = boundaries.binarySearch(left)
            val end = boundaries.binarySearch(right)
            // A provider may split a user's combined glyph across timings; never display a broken fragment.
            if (first < 0 || end < 0) return emptyList()
            spans += Span(first, end, word.timeMillis, word.durationMillis.coerceAtLeast(0L))
        }
        return spans
    }

    fun at(positionMillis: Long): ScreenLyricProgress? {
        if (spans.isEmpty()) return null
        for ((i, span) in spans.withIndex()) {
            if (positionMillis < span.time) {
                val boundary = boundaries[span.first]
                return ScreenLyricProgress(boundary, boundary, 0f)
            }
            val elapsed = positionMillis - span.time
            val next = spans.getOrNull(i + 1)
            val duration = if (next == null) span.duration else minOf(span.duration, next.time - span.time)
            if (elapsed >= duration) continue
            val count = span.end - span.first
            val amount = (elapsed.toDouble() / duration * count).coerceIn(0.0, count.toDouble())
            val completed = amount.toInt().coerceAtMost(count - 1)
            val index = span.first + completed
            return ScreenLyricProgress(boundaries[index], boundaries[index + 1], (amount - completed).toFloat())
        }
        return ScreenLyricProgress(line.text.length, line.text.length, 0f)
    }
}

internal enum class ScreenLyricsDock { BOTTOM, TOP, LEFT, RIGHT }

internal const val SCREEN_LYRIC_WIDTH = 304f
internal const val SCREEN_LYRIC_HEIGHT = 106f

internal data class ScreenLyricsBounds(val x: Float, val y: Float, val scale: Float) {
    val right get() = x + SCREEN_LYRIC_WIDTH * scale
    val bottom get() = y + SCREEN_LYRIC_HEIGHT * scale
}

internal fun screenLyricBounds(
    width: Float, height: Float, dock: ScreenLyricsDock,
    userScale: Float = 0.7f, offsetX: Float = 0f, offsetY: Float = 0f,
): ScreenLyricsBounds {
    val margin = (minOf(width, height) * 0.035f).coerceIn(1f, 14f)
    val scale = minOf(1.15f, width * (if (width < 420f) 0.66f else 0.52f) / SCREEN_LYRIC_WIDTH,
        height * 0.32f / SCREEN_LYRIC_HEIGHT) * userScale.coerceIn(0.4f, 1.5f)
    val w = SCREEN_LYRIC_WIDTH * scale
    val h = SCREEN_LYRIC_HEIGHT * scale
    val centerX = (width - w) / 2f
    val yMax = (height - h).coerceAtLeast(0f)
    val y = when (dock) {
        ScreenLyricsDock.BOTTOM -> yMax - maxOf(38f, 36f * scale)
        ScreenLyricsDock.TOP -> margin
        ScreenLyricsDock.LEFT, ScreenLyricsDock.RIGHT -> height * 0.33f - h / 2f
    }.coerceIn(0f, yMax)
    val x = when (dock) {
        ScreenLyricsDock.LEFT -> margin
        ScreenLyricsDock.RIGHT -> width - w - margin
        ScreenLyricsDock.BOTTOM, ScreenLyricsDock.TOP -> centerX
    }.coerceIn(0f, (width - w).coerceAtLeast(0f))
    return ScreenLyricsBounds(
        (x + width * offsetX).coerceIn(0f, (width - w).coerceAtLeast(0f)),
        (y + height * offsetY).coerceIn(0f, yMax), scale,
    )
}
