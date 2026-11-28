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

data class LyricsFrame(
    val index: Int,
    val current: LyricLine,
    val next: LyricLine?,
    val alpha: Float,
    val rise: Float,
    /** Characters of [current] already sung at the requested position, `0` when the line has no word timings. */
    val sungCharacters: Int = 0,
    /** The position this frame was computed for, so animations can follow the audio clock. */
    val positionMillis: Long = 0L,
) {
    /** Progress of the line itself, used to fade the next line in over the current one. */
    val hasWordTimings: Boolean get() = current.words != null
}

object LyricsEngine {

    /**
     * The lyric clock for a given audio position.
     *
     * [offsetMillis] is the player's lyric offset: positive delays the lyrics (the words come later than the audio),
     * which is the convention every desktop player uses. The clock never goes below zero, so an offset larger than the
     * position does not push the first line into a negative time.
     */
    @JvmStatic
    fun shiftedPosition(positionMillis: Long, offsetMillis: Long): Long =
        (positionMillis - offsetMillis).coerceAtLeast(0L)

    @JvmStatic
    @JvmOverloads
    fun frameAt(timeline: LyricTimeline, positionMillis: Long, fadeDurationMillis: Long = 400L): LyricsFrame? {
        val index = timeline.lineIndexAt(positionMillis) ?: return null
        val current = timeline.lines[index]
        val elapsed = positionMillis - current.timeMillis
        val progress = if (elapsed < 0L) {
            1f
        } else {
            (elapsed.toFloat() / fadeDurationMillis.coerceAtLeast(1L)).coerceIn(0f, 1f)
        }
        return LyricsFrame(
            index = index,
            current = current,
            next = timeline.lines.getOrNull(index + 1),
            alpha = progress,
            rise = (1f - progress) * 0.2f,
            sungCharacters = current.sungCharactersAt(positionMillis),
            positionMillis = positionMillis,
        )
    }
}
