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

import net.ccbluex.liquidbounce.render.engine.type.Color4b
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WorldLyricsLayoutTest {
    private val first = LyricLine(1_000L, "雨夜", "Rainy night",
        listOf(LyricWord(1_000L, 300L, "雨"), LyricWord(1_300L, 400L, "夜")))
    private val second = LyricLine(3_000L, "Next")
    private val timeline = LyricTimeline(listOf(first, second))

    @Test
    fun `the same line keeps its prepared word and neighbor entries across frames`() {
        val cache = WorldLyricsLayoutCache()
        val start = cache.resolve(timeline, checkNotNull(LyricsEngine.frameAt(timeline, 1_040)))
        val later = cache.resolve(timeline, checkNotNull(LyricsEngine.frameAt(timeline, 1_580)))
        assertSame(start, later)
        assertSame(start.pieces[0].text, later.pieces[0].text)
        assertEquals(listOf(1_000L, 1_300L), later.pieces.map { it.timeMillis })
        assertEquals("Rainy night", later.translation?.value)
        assertEquals("Next", later.next?.value)
    }

    @Test
    fun `new line new timeline and reset each discard cached layout`() {
        val cache = WorldLyricsLayoutCache()
        val firstFrame = checkNotNull(LyricsEngine.frameAt(timeline, 1_100))
        val atFirst = cache.resolve(timeline, firstFrame)
        assertNotSame(atFirst, cache.resolve(timeline, checkNotNull(LyricsEngine.frameAt(timeline, 3_200))))
        val seekBack = cache.resolve(timeline, firstFrame)
        assertEquals("雨夜", seekBack.current.value)

        val replacement = LyricTimeline(listOf(first.copy(text = "New", words = null)))
        val replaced = cache.resolve(replacement, checkNotNull(LyricsEngine.frameAt(replacement, 1_100)))
        assertNotSame(seekBack, replaced)
        assertEquals("New", replaced.current.value)
        cache.clear()
        assertNotSame(replaced, cache.resolve(replacement, checkNotNull(LyricsEngine.frameAt(replacement, 1_100))))
    }

    @Test
    fun `late glyph or new font widths recompute positions without changing timing`() {
        val view = WorldLyricsLayout(first, second)
        var measurements = 0
        val initial = view.preparePieces { measurements++; 4f }
        assertEquals(2, measurements)
        assertEquals(8f, initial)
        assertEquals(listOf(2f, 6f), view.pieces.map { it.centerFromLeft })

        val updated = view.preparePieces { if (it.value == "雨") 10f else 6f }
        assertEquals(16f, updated)
        assertEquals(listOf(5f, 13f), view.pieces.map { it.centerFromLeft })
        assertEquals(listOf(1_000L, 1_300L), view.pieces.map { it.timeMillis })
    }

    @Test
    fun `edge whitespace does not shift timed words and their Unicode stays intact`() {
        val timeline = YrcParser.parse("[1000,600](1000,300,0)  雨(1300,300,0)🌙  ")
        val view = WorldLyricsLayout(timeline.lines.single(), null)
        assertEquals("雨🌙", view.current.value)
        assertEquals(listOf("雨", "🌙"), view.pieces.map { it.text.value })
        assertEquals(listOf(1_000L, 1_300L), view.pieces.map { it.timeMillis })
    }

    @Test
    fun `mismatched timing cannot replace the actual lyric text`() {
        val view = WorldLyricsLayout(first.copy(text = "No timings match"), null)
        assertEquals("No timings match", view.current.value)
        assertTrue(view.pieces.isEmpty())
    }

    @Test
    fun `every text pass uses the same depth switch`() {
        for (depth in listOf(true, false)) {
            val passes = mutableListOf<Pair<Boolean, Float>>()
            WorldLyricsStyle(depthTest = depth).forEachTextPass(1f, 0.5f, 1f, 1f, Color4b.WHITE) {
                _, _, scale, _, testDepth -> passes += testDepth to scale
            }
            assertEquals(List(4) { depth }, passes.map { it.first })
            assertEquals(1f, passes.first().second)
            assertTrue(passes[1].second > passes[2].second)
            assertEquals(1f, passes.last().second)
        }
    }

    @Test
    fun `disabling glow leaves the shadow and core as before`() {
        val passes = mutableListOf<Float>()
        WorldLyricsStyle(glow = false, depthTest = false)
            .forEachTextPass(1f, 0.5f, 1f, 1.13f, Color4b.WHITE) {
                x, _, scale, _, depth -> assertEquals(false, depth); assertEquals(1.13f, scale); passes += x
            }
        assertEquals(2, passes.size)
        assertTrue(passes.first() > 0f)
        assertEquals(0f, passes.last())
    }

    @Test
    fun `the tail pulse adds light without lowering the core opacity`() {
        fun passes(brightness: Float) = buildList {
            WorldLyricsStyle(depthTest = false)
                .forEachTextPass(1f, 0.5f, 1f, 1f, Color4b.WHITE, brightness) { _, _, _, color, _ ->
                    add(color.a to color)
                }
        }

        val normal = passes(1f)
        val flash = passes(1.55f)
        assertEquals(normal.last().first, flash.last().first)
        assertEquals(255, flash.last().first)
        assertTrue(flash.size > normal.size)
        assertTrue(flash.drop(1).dropLast(1).maxOf { it.first } > normal.drop(1).dropLast(1).maxOf { it.first })
    }
}
