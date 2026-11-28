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

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull

class LyricsEngineTest {

    private val timeline = LrcParser.parse(
        """
        [00:01.00]First
        [00:03.00]Second
        """.trimIndent(),
    )

    @Test
    fun `frame exposes current and next lines without reparsing`() {
        val frame = assertNotNull(LyricsEngine.frameAt(timeline, 2_000))

        assertEquals("First", frame.current.text)
        assertEquals("Second", frame.next?.text)
        assertEquals(0, frame.index)
    }

    @Test
    fun `fade and rise depend on audio position rather than frame count`() {
        val halfway = assertNotNull(LyricsEngine.frameAt(timeline, 1_200, fadeDurationMillis = 400))
        val settled = assertNotNull(LyricsEngine.frameAt(timeline, 1_400, fadeDurationMillis = 400))

        assertEquals(0.5f, halfway.alpha)
        assertEquals(0.1f, halfway.rise)
        assertEquals(1f, settled.alpha)
        assertEquals(0f, settled.rise)
    }

    @Test
    fun `empty timeline and last line have well defined frames`() {
        assertNull(LyricsEngine.frameAt(LyricTimeline(emptyList()), 0))

        val last = assertNotNull(LyricsEngine.frameAt(timeline, 4_000))
        assertEquals("Second", last.current.text)
        assertNull(last.next)
    }

    @Test
    fun `a positive offset delays the lyrics and never runs before the track`() {
        // +500 ms means "show every line half a second later", so the lyric clock runs 500 ms behind the audio.
        assertEquals(1_500L, LyricsEngine.shiftedPosition(2_000L, 500L))
        assertEquals(0L, LyricsEngine.shiftedPosition(200L, 500L))
        assertEquals(2_000L, LyricsEngine.shiftedPosition(2_000L, 0L))
        // A negative offset pulls the lyrics forward.
        assertEquals(2_500L, LyricsEngine.shiftedPosition(2_000L, -500L))
    }
}
