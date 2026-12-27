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

import kotlin.math.abs
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.PlaybackMode
import net.ccbluex.liquidbounce.features.music.lyrics.LyricsEngine
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import net.ccbluex.liquidbounce.render.drawTriangle
import net.minecraft.client.renderer.texture.AbstractTexture
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.minecraft.client.gui.GuiGraphicsExtractor
import kotlin.math.roundToInt
import kotlin.math.sin
import net.ccbluex.liquidbounce.integration.screen.nativeui.MusicWindowLayout as Layout

internal fun musicLabel(english: String, chinese: String): String =
    if (UILanguage.current == UILanguageChoice.CHINESE) chinese else english

internal fun musicTime(millis: Long): String {
    val seconds = millis.coerceAtLeast(0L) / 1000L
    return "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}

private val ink = Color4b(24, 23, 21)
internal val musicAmber = Color4b(255, 193, 112)
private val warmWhite = Color4b(251, 245, 234)
private val hairline = warmWhite.alpha(27)
internal val musicColors = LiquidGlass.Window.copy(
    text = warmWhite, textSecondary = Color4b(218, 211, 200), textMuted = Color4b(165, 159, 149),
)

@Suppress("TooManyFunctions")
internal class MusicWindowPainter(
    private val graphics: GuiGraphicsExtractor,
    renderer: NativeGuiRenderer,
    val pointer: Pair<Float, Float>,
) : CardCanvas by GuiCardCanvas(graphics, renderer) {

    fun background() {
        roundedRect(-3f, 4f, 643f, 486f, 20f, Color4b.BLACK.alpha(62))
        roundedRect(0f, 0f, 640f, 480f, 17f, Color4b(34, 33, 30), ink, warmWhite.alpha(47))
        roundedRect(10f, 10f, 236f, 372f, 12f, Color4b(58, 49, 40), Color4b(37, 35, 32))
        quad(23f, 330f, 223f, 331f, hairline)
        quad(251f, 52f, 620f, 53f, hairline)
        quad(20f, 378f, 620f, 379f, hairline)
        val close = Layout.close
        if (pointer in close) fill(close, Color4b.WHITE.alpha(38))
        val x = close.cx
        val y = close.cy
        polyline(floatArrayOf(x - 5f, y - 5f, x + 5f, y + 5f), musicColors.textSecondary)
        polyline(floatArrayOf(x - 5f, y + 5f, x + 5f, y - 5f), musicColors.textSecondary)
    }

    fun fill(rect: MusicRect, color: Color4b, radius: Float = 7f, outline: Color4b = Color4b.TRANSPARENT) {
        roundedRect(rect.left, rect.top, rect.right, rect.bottom, radius, color, outline = outline)
    }

    fun label(
        rect: MusicRect,
        title: String,
        color: Color4b = musicColors.text,
        scale: Float = 1.22f,
    ) = text(title, rect.cx, rect.cy - lineHeight(scale) / 2f, color, scale, rect.width - 6f, CardTextAlign.CENTER)

    fun button(rect: MusicRect, title: String, primary: Boolean = false, scale: Float = 1.22f) {
        val hover = pointer in rect
        val fill = if (primary) musicAmber.alpha(if (hover) 255 else 226) else Color4b.WHITE.alpha(if (hover) 46 else 22)
        fill(rect, fill, outline = hairline)
        label(rect, title, if (primary) ink else musicColors.text, scale)
    }

    fun segment(rect: MusicRect, title: String, selected: Boolean, scale: Float = 1.18f) {
        if (selected) {
            roundedRect(rect.cx - 12f, rect.bottom - 2f, rect.cx + 12f, rect.bottom, 1f, musicAmber)
        } else if (pointer in rect) {
            fill(rect, Color4b.WHITE.alpha(21))
        }
        label(rect, title, if (selected) musicAmber else musicColors.textSecondary, scale)
    }

    fun rail(rect: MusicRect, fraction: Float, enabled: Boolean = true) {
        val level = fraction.coerceIn(0f, 1f)
        val x = rect.left + rect.width * level
        val y = rect.cy
        roundedRect(rect.left, y - 2f, rect.right, y + 2f, 2f, Color4b.WHITE.alpha(45))
        if (level > 0f) roundedRect(rect.left, y - 2f, x, y + 2f, 2f, musicAmber)
        if (enabled) circle(x, y, if (pointer in rect) 5f else 3.5f, Color4b.WHITE)
    }

    private fun circle(x: Float, y: Float, radius: Float, color: Color4b, edge: Color4b = Color4b.TRANSPARENT) {
        roundedRect(x - radius, y - radius, x + radius, y + radius, radius, color, outline = edge)
    }

    fun player(snapshot: MusicSnapshot, position: Long, cover: AbstractTexture?) {
        val track = snapshot.track
        val playing = snapshot.playback.status == PlaybackStatus.PLAYING
        val level = if (playing) snapshot.playback.amplitude.coerceIn(0f, 1f) else 0f
        bars(36f, 32f, level, position)
        text(musicLabel("NetEase Cloud Music", "网易云音乐"), 54f, 25f, warmWhite, 1.24f, 162f)
        roundedRect(38f, 54f, 208f, 224f, 6f, Color4b.BLACK.alpha(75))
        if (cover != null) image(cover, 40f, 51f, 206f, 217f) else sleeve()
        val status = when (snapshot.playback.status) {
            PlaybackStatus.PLAYING -> musicLabel("NOW PLAYING", "正在播放")
            PlaybackStatus.PAUSED -> musicLabel("PAUSED", "已暂停")
            PlaybackStatus.LOADING -> musicLabel("LOADING", "加载中")
            PlaybackStatus.ERROR -> musicLabel("PRESS PLAY TO RETRY", "点击播放重试")
            else -> musicLabel("MUSIC PLAYER", "音乐播放器")
        }
        text(status, 123f, 225f, musicAmber, 0.98f, 194f, CardTextAlign.CENTER)
        val title = fitLyric(track?.title ?: ui(Strings.NOTHING_PLAYING), 1.69f, 202f)
        text(title, 123f, 240f, warmWhite, 1.69f, align = CardTextAlign.CENTER)
        val subtitle = track?.artist ?: if (snapshot.queue.isEmpty()) {
            ui(Strings.SEARCH_TO_QUEUE)
        } else {
            musicLabel("Press play to start the queue", "点击播放，从队列开始")
        }
        text(subtitle, 123f, 262f, musicColors.textMuted, 1.04f, 204f, CardTextAlign.CENTER)
        if (track == null) return
        val clock = LyricsEngine.shiftedPosition(position, ModuleMusic.lyricsOffset.get().toLong())
        val frame = LyricsEngine.frameAt(snapshot.lyrics, clock)
        val message = when {
            snapshot.playback.status == PlaybackStatus.ERROR -> ui(Strings.PLAYBACK_ERROR)
            frame != null -> frame.current.text
            snapshot.playback.status == PlaybackStatus.LOADING ||
                snapshot.playback.status == PlaybackStatus.IDLE -> ui(Strings.PLAYLISTS_LOADING)
            else -> musicLabel("No lyrics available", "暂无可用歌词")
        }
        quad(76f, 281f, 170f, 282f, hairline)
        val shown = fitLyric(message, 1.15f, 185f)
        val start = 123f - textWidth(shown, 1.15f) / 2f
        val karaoke = frame?.hasWordTimings == true && ModuleMusic.karaoke.get() && message == frame.current.text
        text(shown, start, 288f, if (karaoke) musicColors.textMuted else musicAmber, 1.15f)
        if (karaoke && frame != null && frame.sungCharacters > 0) {
            text(shown.take(frame.sungCharacters), start, 288f, musicAmber, 1.15f)
        }
        val detail = frame?.current?.translation?.takeIf { it.isNotBlank() } ?: frame?.next?.text
        if (detail != null) text(fitLyric(detail, 0.98f, 182f), 123f, 308f, warmWhite.alpha(155), 0.98f, align = CardTextAlign.CENTER)
    }

    /** A printed sunset sleeve while the album art loads, also used for offline playback. */
    private fun sleeve() {
        val sun = Color4b(255, 222, 155)
        quad(40f, 51f, 206f, 217f, Color4b(117, 57, 41), Color4b(240, 161, 87))
        circle(123f, 129f, 47f, sun)
        for (i in 0..15) {
            val y = 130f + i * 5.4f
            quad(40f, y, 206f, y + 1.2f + i * 0.27f, Color4b(73, 43, 35, 140 + i * 7))
        }
        for (i in 0..82) {
            val x = 40f + i * 2f
            val top = 168f + sin(i * 0.073f) * 11f + sin(i * 0.18f) * 3f
            quad(x, top, x + 2f, 217f, Color4b(51, 38, 33))
        }
        text("L B   /   S T E R E O", 51f, 61f, sun, 0.91f)
        bars(60f, 201f, 0f, 0L)
    }

    fun bars(cx: Float, cy: Float, amplitude: Float, position: Long) {
        repeat(5) { i ->
            val left = cx - 9f + i * 4f
            val wave = sin(i * 2.1f + (position % 1000) * 0.006283f)
            val half = 2f + (2 - abs(2 - i)) * 2f + (wave + 1f) * 4f * amplitude
            roundedRect(left, cy - half, left + 2.5f, cy + half, 1.2f, musicAmber)
        }
    }

    fun empty(title: String, description: String) {
        val x = Layout.list.cx
        val y = Layout.list.cy - 36f
        circle(x, y, 29f, musicAmber.alpha(22), musicAmber.alpha(50))
        roundedRect(x - 11f, y + 3f, x - 1f, y + 10f, 3.5f, musicAmber)
        roundedRect(x + 3f, y, x + 13f, y + 7f, 3.5f, musicAmber)
        quad(x - 3f, y - 9f, x - 1f, y + 7f, musicAmber)
        quad(x + 11f, y - 12f, x + 13f, y + 4f, musicAmber)
        for (i in 0..2) polyline(floatArrayOf(x - 3f, y - 9f + i, x + 13f, y - 12f + i), musicAmber)
        text(title, x, y + 44f, musicColors.text, 1.35f, 344f, CardTextAlign.CENTER)
        text(description, x, y + 68f, musicColors.textMuted, 1.22f, 344f, CardTextAlign.CENTER)
    }

    fun transport(snapshot: MusicSnapshot, position: Long) {
        val duration = snapshot.playerDuration
        val progress = if (duration > 0) position.toFloat() / duration else 0f
        val status = snapshot.playback.status
        val active = status == PlaybackStatus.PLAYING || status == PlaybackStatus.PAUSED
        rail(Layout.seek, progress, active && duration > 0)
        text(musicTime(position), 24f, 391f, musicColors.textSecondary, 1.06f, 40f)
        text(musicTime(duration), 616f, 391f, musicColors.textSecondary, 1.06f, 40f, CardTextAlign.END)

        segment(Layout.mode, snapshot.mode.label(), false)
        if (snapshot.queueIndex in snapshot.queue.indices) {
            text("${snapshot.queueIndex + 1} / ${snapshot.queue.size}", 137f, 434f, musicColors.textMuted, 1f, 92f)
        }
        step(Layout.previous, -1f, snapshot.queue.isNotEmpty())
        step(Layout.next, 1f, snapshot.queue.isNotEmpty())
        val toggle = Layout.toggle
        val enabled = snapshot.track != null || snapshot.queue.isNotEmpty()
        val fill = when {
            !enabled -> musicColors.textMuted.alpha(94)
            pointer in toggle -> Color4b.WHITE
            else -> musicAmber
        }
        circle(toggle.cx, toggle.cy, 20f, fill)
        val x = toggle.cx
        val y = toggle.cy
        when (status) {
            PlaybackStatus.PLAYING -> {
                roundedRect(x - 6f, y - 7f, x - 2f, y + 7f, 1f, ink)
                roundedRect(x + 2f, y - 7f, x + 6f, y + 7f, 1f, ink)
            }
            PlaybackStatus.LOADING -> repeat(3) { circle(x - 6f + 6f * it, y, 1.8f, ink) }
            else -> graphics.drawTriangle(x - 4f, y - 8f, x - 4f, y + 8f, x + 9f, y, ink, cull = false)
        }
        val volume = ModuleMusic.volume.get()
        text(valueDisplayName("Volume"), 483f, 434f, musicColors.textSecondary, 1.04f, 74f, CardTextAlign.END)
        rail(Layout.volume, volume)
        text("${(volume * 100).roundToInt()}%", 618f, 434f, musicColors.text, 1.04f, 32f, CardTextAlign.END)
    }

    private fun step(rect: MusicRect, direction: Float, enabled: Boolean) {
        if (enabled && pointer in rect) fill(rect, Color4b.WHITE.alpha(25), 18f)
        val color = if (enabled) musicColors.text else musicColors.textMuted.alpha(102)
        val x = rect.cx
        val y = rect.cy
        graphics.drawTriangle(x - direction * 6f, y - 6f, x - direction * 6f, y + 6f,
            x + direction * 4f, y, color, cull = false)
        val end = x + direction * 6f
        quad(end - 1f, y - 6f, end + 1f, y + 6f, color)
    }
}

internal fun PlaybackMode.label() = when (this) {
    PlaybackMode.SEQUENTIAL -> musicLabel(tag, "顺序播放")
    PlaybackMode.REPEAT_ALL -> musicLabel(tag, "列表循环")
    PlaybackMode.REPEAT_ONE -> musicLabel(tag, "单曲循环")
    PlaybackMode.SHUFFLE -> musicLabel(tag, "随机播放")
}

internal fun PlaybackMode.listModeLabel(): String =
    if (this == PlaybackMode.REPEAT_ONE) musicLabel("Repeat one", "单曲循环")
    else musicLabel("Sequential", "顺序播放")
