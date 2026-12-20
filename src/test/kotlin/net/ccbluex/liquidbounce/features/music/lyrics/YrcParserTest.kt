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

class YrcParserTest {

    private val sample = """
        [24080,5080](24080,280,0)半(24360,210,0)夜(24570,560,0)睡(25130,300,0)不(25430,350,0)着(25780,950,0)觉
        [29520,7750](29520,290,0)只(29810,400,0)好(30210,360,0)到(30570,350,0)屋(30920,300,0)顶
    """.trimIndent()

    @Test
    fun `parses word timings from a real NetEase line`() {
        val timeline = YrcParser.parse(sample)

        assertEquals(2, timeline.lines.size)
        val first = timeline.lines[0]
        assertEquals(24_080, first.timeMillis)
        assertEquals(5_080, first.durationMillis)
        assertEquals("半夜睡不着觉", first.text)
        val words = first.words ?: error("the line must keep its word timings")
        assertEquals(listOf("半", "夜", "睡", "不", "着", "觉"), words.map { it.text })
        assertEquals(24_360, words[1].timeMillis)
        assertEquals(210, words[1].durationMillis)
    }

    @Test
    fun `sung characters follow the word timings`() {
        val line = YrcParser.parse(sample).lines[0]

        assertEquals(0, line.sungCharactersAt(24_000))
        assertEquals(2, line.sungCharactersAt(24_360))
        assertEquals(line.text.length, line.sungCharactersAt(99_999))
    }

    @Test
    fun `lines without words are dropped instead of being invented`() {
        assertTrue(YrcParser.parse("").lines.isEmpty())
        assertTrue(YrcParser.parse("[1000,500]plain text without words").lines.isEmpty())
        assertTrue(YrcParser.parse("not a yrc file").lines.isEmpty())
    }

    @Test
    fun `a plain line has no word timings`() {
        val line = LrcParser.parse("[00:01.00]Text").lines.single()

        assertNull(line.words)
        assertEquals(0, line.sungCharactersAt(10_000))
    }

    @Test
    fun `the engine exposes the sung prefix of a word timed line`() {
        val timeline = YrcParser.parse(sample)
        val frame = LyricsEngine.frameAt(timeline, 27_500) ?: error("the line at 27.5s must be found")

        assertEquals(0, frame.index)
        assertTrue(frame.hasWordTimings)
        assertTrue(frame.sungCharacters in 1..frame.current.text.length)
    }
}
