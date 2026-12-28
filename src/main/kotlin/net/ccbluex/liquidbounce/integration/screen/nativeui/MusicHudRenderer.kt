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
import net.ccbluex.liquidbounce.features.music.lyrics.LyricLine
import net.ccbluex.liquidbounce.features.music.lyrics.LyricTimeline
import net.ccbluex.liquidbounce.features.music.lyrics.SCREEN_LYRIC_HEIGHT
import net.ccbluex.liquidbounce.features.music.lyrics.SCREEN_LYRIC_WIDTH
import net.ccbluex.liquidbounce.features.music.lyrics.ScreenLyricProgress
import net.ccbluex.liquidbounce.features.music.lyrics.ScreenLyricsDock
import net.ccbluex.liquidbounce.features.music.lyrics.ScreenLyricsFrame
import net.ccbluex.liquidbounce.features.music.lyrics.TimedLyricReveal
import net.ccbluex.liquidbounce.features.music.lyrics.lyricBoundaries
import net.ccbluex.liquidbounce.features.music.lyrics.screenLyricBounds
import net.ccbluex.liquidbounce.features.music.lyrics.screenLyricsFrame
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.engine.font.FontRenderer
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.render.withPush
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.locale.Language
import kotlin.math.abs

/** Dedicated caption card, independent of the world-space billboard and of the player window. */
internal class MusicHudRenderer {
    private var renderer = NativeGuiRenderer()
    private var lastFont: FontRenderer? = null
    private var lastLanguage: Language? = null
    private var lastTimeline: LyricTimeline? = null
    private var layout: ActiveLayout? = null

    private data class Row(val text: String, val start: Int, val end: Int, val width: Float)
    private data class ActiveLayout(val line: LyricLine, val rows: List<Row>, val reveal: TimedLyricReveal)

    @Suppress("LongParameterList")
    fun draw(
        graphics: GuiGraphicsExtractor,
        snapshot: MusicSnapshot,
        offset: Long,
        spectrum: Boolean,
        karaoke: Boolean,
        showNext: Boolean,
        translation: Boolean,
        fadeDuration: Long,
        dock: ScreenLyricsDock = ScreenLyricsDock.BOTTOM,
        scaleFactor: Float = 0.7f,
        opacity: Float = 1f,
        offsetX: Float = 0f,
        offsetY: Float = 0f,
    ) {
        val track = snapshot.track ?: return
        val bounds = screenLyricBounds(graphics.guiWidth().toFloat(), graphics.guiHeight().toFloat(), dock,
            scaleFactor, offsetX, offsetY)
        if (bounds.scale <= 0f) return
        val font = FontManager.FONT_RENDERER
        val language = Language.getInstance()
        if (font !== lastFont || language !== lastLanguage) {
            lastFont = font
            lastLanguage = language
            renderer = NativeGuiRenderer()
            layout = null
        }
        if (lastTimeline !== snapshot.lyrics) {
            lastTimeline = snapshot.lyrics
            layout = null
        }
        val playback = snapshot.playback
        val frame = screenLyricsFrame(snapshot.lyrics, playback.positionMillis, offset, fadeDuration)
        graphics.pose().withPush {
            translate(bounds.x, bounds.y)
            scale(bounds.scale)
            with(GuiCardCanvas(graphics, renderer)) {
                roundedRect(0f, 3f, SCREEN_LYRIC_WIDTH, SCREEN_LYRIC_HEIGHT + 1f, 13f, Color4b.BLACK.fade(0.2f * opacity))
                roundedRect(0f, 0f, SCREEN_LYRIC_WIDTH, SCREEN_LYRIC_HEIGHT, 13f,
                    ink.fade(opacity), shadow.fade(opacity), white.fade(0.16f * opacity))
                roundedRect(10f, 20f, 294f, 21f, 0.5f, white.fade(0.12f * opacity))
                roundedRect(12f, 8f, 15f, 13f, 1.5f, accent)
                text(fitLyric(track.title, 1.01f, 250f), 21f, 6f, white.alpha(193), 1.01f)
                if (spectrum) headerLevel(if (playback.status == PlaybackStatus.PLAYING) playback.amplitude else 0f)
                when {
                    playback.status == PlaybackStatus.ERROR ->
                        emptyCaption(ui(Strings.PLAYBACK_ERROR))
                    frame != null -> captions(frame, karaoke, showNext, translation)
                    playback.status == PlaybackStatus.LOADING || playback.status == PlaybackStatus.IDLE ->
                        emptyCaption(ui(Strings.PLAYLISTS_LOADING))
                    else -> emptyCaption(musicLabel("No lyrics available", "暂无可用歌词"))
                }
            }
        }
    }

    private fun CardCanvas.headerLevel(level: Float) {
        for (i in 0..3) {
            val x = 278f + i * 4f
            val h = 2f + level.coerceIn(0f, 1f) * (5f + (i % 2) * 4f)
            roundedRect(x, 14f - h, x + 2f, 14f, 1f, accent.alpha(118 + i * 17))
        }
    }

    private fun CardCanvas.emptyCaption(value: String) =
        text(value, SCREEN_LYRIC_WIDTH / 2, 52f, white.alpha(180), 1.24f, 266f, CardTextAlign.CENTER)

    private fun CardCanvas.captions(frame: ScreenLyricsFrame, karaoke: Boolean, showNext: Boolean, translation: Boolean) {
        val line = frame.current
        val measured = layout?.takeIf { it.line === line } ?: buildRows(line).also { layout = it }
        val reveal = if (karaoke) measured.reveal.at(frame.positionMillis) else null
        val midpoint = 55f + frame.scrollRows * ROW_STEP
        val translationLine = line.translation?.takeIf { translation && it.isNotBlank() }
        val y = midpoint - (measured.rows.size - 1) * TEXT_ROW / 2f - lineHeight(TYPE) / 2f
        clip(PAD, 23f, SCREEN_LYRIC_WIDTH - PAD, SCREEN_LYRIC_HEIGHT - 5f) {
            frame.previous?.let { neighbour(it.text, midpoint - ROW_STEP) }
            if (showNext) frame.next?.let {
                val extra = if (translationLine != null) 9f else 0f
                neighbour(it.text, midpoint + ROW_STEP + extra)
            }
            measured.rows.forEachIndexed { i, row -> lyricRow(row, y + i * TEXT_ROW, reveal) }
            if (translationLine != null) {
                text(fitLyric(translationLine, 0.96f, TEXT_WIDTH), SCREEN_LYRIC_WIDTH / 2,
                    y + measured.rows.size * TEXT_ROW - 0.5f, accent.alpha(184), 0.96f,
                    align = CardTextAlign.CENTER)
            }
        }
    }

    private fun CardCanvas.buildRows(line: LyricLine): ActiveLayout {
        var start = 0
        val rows = wrapLyric(line.text, TEXT_WIDTH) { textWidth(it, TYPE) }.map { value ->
            val text = fitLyric(value, TYPE, TEXT_WIDTH)
            val visible = if (text == value) text.length else (text.length - 1).coerceAtLeast(0)
            Row(text, start, start + visible, textWidth(text, TYPE)).also { start += value.length }
        }
        return ActiveLayout(line, rows, TimedLyricReveal(line))
    }

    private fun CardCanvas.lyricRow(row: Row, y: Float, reveal: ScreenLyricProgress?) {
        val x = (SCREEN_LYRIC_WIDTH - row.width) / 2
        val base = if (reveal == null) white else white.alpha(177)
        text(row.text, x, y, base, TYPE)
        if (reveal == null || reveal.end <= row.start || row.width <= 0f) return
        val first = (reveal.start - row.start).coerceIn(0, row.end - row.start)
        val last = (reveal.end - row.start).coerceIn(first, row.end - row.start)
        val left = textWidth(row.text.substring(0, first), TYPE)
        val right = textWidth(row.text.substring(0, last), TYPE)
        val fill = (left + (right - left) * reveal.fraction).coerceIn(0f, row.width)
        if (fill > 0.01f) {
            // Clip a second pass of the same shaped line instead of slicing glyphs, bidi runs, or accents.
            clip(x, y - 1f, x + fill, y + lineHeight(TYPE) + 2f) { text(row.text, x, y, accent, TYPE) }
        }
    }

    private fun CardCanvas.neighbour(value: String, center: Float) {
        val distance = abs(55f - center)
        val alpha = (173f - distance * 2.25f).toInt().coerceIn(34, 170)
        val scale = 1.04f
        text(fitLyric(value, scale, TEXT_WIDTH), SCREEN_LYRIC_WIDTH / 2f, center - lineHeight(scale) / 2f,
            white.alpha(alpha), scale, align = CardTextAlign.CENTER)
    }

    private companion object {
        const val PAD = 13f
        const val TEXT_WIDTH = SCREEN_LYRIC_WIDTH - PAD * 2f
        const val TYPE = 1.55f
        const val TEXT_ROW = 15.5f
        const val ROW_STEP = 23f
        val white = Color4b(244, 245, 250)
        val accent get() = WorldClickGuiStyle.accent
        val ink get() = WorldClickGuiStyle.fallback
        val shadow get() = ink
    }
}

/** Two lines at most, preferring a word break; scripts without spaces split on a whole grapheme. */
internal fun wrapLyric(text: String, width: Float, measure: (String) -> Float): List<String> {
    if (text.isEmpty() || measure(text) <= width) return listOf(text)
    val boundaries = lyricBoundaries(text)
    var low = 0
    var high = boundaries.lastIndex
    while (low < high) {
        val mid = (low + high + 1) / 2
        if (measure(text.take(boundaries[mid])) <= width) low = mid else high = mid - 1
    }
    val end = boundaries[low.coerceAtLeast(1)]
    val space = text.lastIndexOf(' ', end - 1)
    val split = if (space > 0 && boundaries.binarySearch(space + 1) >= 0) space + 1 else end
    return listOf(text.take(split), text.drop(split))
}

/** Unlike the generic card ellipsis, lyric truncation cannot bisect an emoji or a combining sequence. */
internal fun CardCanvas.fitLyric(value: String, scale: Float, width: Float): String {
    if (textWidth(value, scale) <= width) return value
    val boundaries = lyricBoundaries(value)
    var low = 0
    var high = boundaries.lastIndex
    while (low < high) {
        val mid = (low + high + 1) / 2
        if (textWidth(value.take(boundaries[mid]) + "…", scale) <= width) low = mid else high = mid - 1
    }
    return value.take(boundaries[low]) + "…"
}
