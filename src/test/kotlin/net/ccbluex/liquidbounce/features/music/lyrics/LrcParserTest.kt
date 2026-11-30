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
import kotlin.test.assertTrue

class LrcParserTest {

    @Test
    fun `parses timestamps and sorts the lines`() {
        val timeline = LrcParser.parse(
            """
            [00:12.34]Second line
            [00:02.00]First line
            [ar:Some Artist]
            [ti:Some Title]
            """.trimIndent(),
        )

        assertEquals("Some Artist", timeline.artist)
        assertEquals("Some Title", timeline.title)
        assertEquals(2, timeline.lines.size)
        assertEquals("First line", timeline.lines[0].text)
        assertEquals(2_000, timeline.lines[0].timeMillis)
        assertEquals(12_340, timeline.lines[1].timeMillis)
    }

    @Test
    fun `repeated timestamps of a chorus become separate lines`() {
        val timeline = LrcParser.parse(
            """
            [00:01.00]Chorus
            [00:05.00]Verse
            [00:01.00]Chorus
            """.trimIndent(),
        )

        assertEquals(listOf("Chorus", "Chorus", "Verse"), timeline.lines.map { it.text })
        assertEquals(listOf(1_000L, 1_000L, 5_000L), timeline.lines.map { it.timeMillis })
    }

    @Test
    fun `metadata lines and empty lines are ignored`() {
        val timeline = LrcParser.parse(
            """
            [offset:500]
            [00:03.50]
            [00:04.50]Text
            """.trimIndent(),
        )

        assertEquals(1, timeline.lines.size)
        assertEquals("Text", timeline.lines.first().text)
    }

    @Test
    fun `unknown formats do not pretend to be a timeline`() {
        assertTrue(LrcParser.parse("").lines.isEmpty())
        assertTrue(LrcParser.parse("just some text").lines.isEmpty())
        assertTrue(LrcParser.parse("[00:99.999]Bad minute").lines.isEmpty())
    }

    @Test
    fun `index lookup returns the line that is currently sung`() {
        val timeline = LrcParser.parse(
            """
            [00:00.00]Zero
            [00:02.00]Two
            [00:04.00]Four
            """.trimIndent(),
        )

        assertEquals(0, timeline.lineIndexAt(-100))
        assertEquals(0, timeline.lineIndexAt(1_999))
        assertEquals(1, timeline.lineIndexAt(2_000))
        assertEquals(2, timeline.lineIndexAt(99_999))
        assertNull(LrcParser.parse("").lineIndexAt(0))
    }

    @Test
    fun `current line returns the lyric at the playback position`() {
        val timeline = LrcParser.parse(
            """
            [00:00.00]Zero
            [00:02.00]Two
            """.trimIndent(),
        )

        assertEquals("Zero", timeline.currentLineAt(0)?.text)
        assertEquals("Two", timeline.currentLineAt(2_500)?.text)
        assertNull(LrcParser.parse("").currentLineAt(1_000))
    }
}
