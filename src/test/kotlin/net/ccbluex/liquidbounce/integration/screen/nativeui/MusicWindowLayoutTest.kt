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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.MusicTrack
import net.ccbluex.liquidbounce.features.music.lyrics.LyricTimeline
import net.ccbluex.liquidbounce.features.music.playback.PlaybackSnapshot
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MusicWindowLayoutTest {
    private val track = MusicTrack(42, "歌名", listOf("Artist"), "Album", 180_000)
    private val playing = MusicSnapshot(
        track,
        PlaybackSnapshot(PlaybackStatus.PLAYING, durationMillis = 200_000),
        LyricTimeline(emptyList()),
        listOf(track),
        0,
    )

    @Test
    fun `the same controls fit a tiny or wide window without stretching`() {
        for ((width, height) in listOf(320 to 240, 1280 to 720, 500 to 900)) {
            val view = MusicViewport(width, height)
            assertTrue(view.left > 0 && view.top > 0)
            val w = width - 2 * view.left
            val h = height - 2 * view.top
            assertEquals(4f / 3, w / h, 0.001f)
            val center = view.point(width / 2f, height / 2f)
            assertEquals(320f, center.first, 0.001f)
            assertEquals(240f, center.second, 0.001f)
        }
    }

    @Test
    fun `side panel and blank space cannot activate a list row`() {
        val page = MusicPage(2, 0)
        val first = MusicWindowLayout.rows.first()
        assertNull(page.indexAt(100f to first.cy))
        assertNull(page.indexAt(first.right + 1f to first.cy))
        assertNull(page.indexAt(first.cx to first.bottom))
        assertNull(page.indexAt(first.cx to MusicWindowLayout.rows[2].cy))
        assertEquals(0, page.indexAt(first.cx to first.cy))
        assertFalse((first.cx to first.cy) in first.action)
        assertTrue((first.action.cx to first.cy) in first.action)
    }

    @Test
    fun `four tabs and the list picker stay inside the right panel without overlap`() {
        assertEquals(4, MusicWindowLayout.tabs.size)
        assertTrue(MusicWindowLayout.tabs.zipWithNext().all { (first, second) -> first.right < second.left })

        val picker = MusicWindowLayout.picker
        val rows = MusicWindowLayout.pickerRows
        assertTrue(rows.all { it.left >= picker.left && it.right <= picker.right })
        assertTrue(rows.all { it.top >= picker.top && it.bottom <= picker.bottom })
        assertTrue(rows.zipWithNext().all { (first, second) -> first.bottom < second.top })
        assertTrue(rows.last().bottom < MusicWindowLayout.pickerNew.top)
        assertTrue(MusicWindowLayout.pickerNew.bottom < picker.bottom)
    }

    @Test
    fun `deleting from the last page clamps its scroll and keeps the last row reachable`() {
        val last = MusicWindowLayout.rows.last()
        val count = MusicWindowLayout.rows.size
        val page = MusicPage(count + 5, 99)
        assertEquals(5, page.first)
        assertEquals(count + 4, page.indexAt(last.cx to last.cy))
        val lastSlot = checkNotNull(page.slotAt(last.action.cx to last.cy))
        assertEquals(count - 1, lastSlot)
        assertEquals(count + 4, page.first + lastSlot)
        assertNull(MusicPage(0, 25).slotAt(last.action.cx to last.cy))
        assertEquals(4, MusicPage(count + 4, page.first).first)
        assertEquals(0, MusicPage(1, -4).first)
        assertNull(MusicPage(0, 25).indexAt(last.cx to last.cy))
    }

    @Test
    fun `account removal hitboxes target the corresponding scrolled account`() {
        val rows = MusicWindowLayout.accountRows
        val page = MusicPage(8, 3, rows)
        val row = rows.first()
        assertEquals(3, page.indexAt(row.action.cx to row.action.cy))
        assertEquals(0, page.slotAt(row.action.cx to row.action.cy))
        assertNull(page.indexAt(row.right + 1f to row.cy))
        assertEquals(2, MusicPage(7, 3, rows).first)
    }

    @Test
    fun `seek previews the resolved duration and cannot jump a replacement track`() {
        val rail = MusicWindowLayout.seek
        val seek = requireNotNull(MusicSeek.start(playing, rail.cx))
        assertEquals(100_000L, seek.targetFor(playing))
        seek.dragTo(-12f)
        assertEquals(0L, seek.targetFor(playing))
        seek.dragTo(rail.right + 1f)
        assertEquals(199_000L, seek.targetFor(playing))
        assertNull(seek.targetFor(playing.copy(track = track.copy(id = 43))))
        assertNull(seek.targetFor(playing.copy(queueIndex = 1)))
        assertNull(seek.targetFor(playing.copy(playback = PlaybackSnapshot(PlaybackStatus.ENDED))))
        assertNull(MusicSeek.start(playing.copy(track = null), rail.cx))
        assertNull(MusicSeek.start(playing.copy(playback = PlaybackSnapshot()), rail.cx))
    }

    @Test
    fun `lyric wrapping respects English word boundaries Chinese and surrogate pairs`() {
        fun wrap(s: String, width: Int) = wrapLyric(s, width.toFloat()) { it.codePointCount(0, it.length).toFloat() }
        assertEquals(listOf("rain"), wrap("rain", 4))
        assertEquals(listOf("soft ", "rain"), wrap("soft rain", 6))
        assertEquals(listOf("雨夜", "散步"), wrap("雨夜散步", 2))
        assertEquals(listOf("夜🌙", "色"), wrap("夜🌙色", 2))
    }
}
