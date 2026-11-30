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
package net.ccbluex.liquidbounce.gametest

import net.ccbluex.gametest.harness.GameTestScope
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.features.music.lyrics.LyricLine
import net.ccbluex.liquidbounce.features.music.lyrics.LyricWord
import net.ccbluex.liquidbounce.features.music.lyrics.LyricTimeline
import net.ccbluex.liquidbounce.features.music.lyrics.WorldLyricsRenderer
import net.ccbluex.liquidbounce.features.music.lyrics.WorldLyricsStyle
import net.ccbluex.liquidbounce.render.FontManager
import net.minecraft.client.gui.Hud
import net.minecraft.world.phys.Vec3
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import kotlin.math.abs

private const val SETTLE_TICKS = 20

/** Bright pixels the current lyric line has to cover on screen. */
private const val MIN_TEXT_PIXELS = 120

/**
 * The real [WorldLyricsRenderer] through the real world render event: the line has to appear in front of the camera,
 * shrink with distance, leave the view when the camera turns away and vanish when the renderer stops.
 *
 * The timeline is a fixed sample, so this proves the world-space rendering rather than the NetEase playback that
 * feeds it in the client. Run with
 * `./gradlew runClientGameTest -PgameTestServerOnly=MusicWorldLyricsGameTest`.
 */
class MusicWorldLyricsGameTest : SingleplayerGameTest({
    val lyricsFont = FontManager.LYRICS_FONT
    check(lyricsFont.plainStyle.awtFont.size2D >= FontManager.DEFAULT_FONT_SIZE * 4f) {
        "World lyrics must rasterize at at least 4x resolution, not merely scale up 43px glyphs"
    }
    client {
        check(FontManager.LYRICS_RENDERER.glyphManager !== FontManager.glyphManager) {
            "High-resolution lyric glyphs must not multiply the main UI's common-Han atlas"
        }
    }

    val y = origin.y
    run("time set noon")
    run("weather clear")
    run("gamemode creative $playerName")
    run("fill -10 ${y - 2} 6 10 ${y + 8} 7 stone")
    run("fill -10 $y -2 10 ${y + 8} 0 air")
    run("tp $playerName 0.5 $y 0.5 0 0")

    val hud = client { it.gui.hud }
    val hidHud = !hud.isHidden
    if (hidHud) hud.toggle()
    try {
        val probe = LyricsProbe.attach(Vec3(0.5, y + 2.2, 4.0))
        try {
            // Baseline of the exact camera positions, so only the lyrics show up in the difference.
            ticks(SETTLE_TICKS)
            val plainNear = screenshot("music-lyrics-off-near")
            run("tp $playerName 0.5 $y -4.0 0 0")
            ticks(SETTLE_TICKS)
            val plainFar = screenshot("music-lyrics-off-far")
            run("tp $playerName 0.5 $y -4.0 90 0")
            ticks(SETTLE_TICKS)
            val plainAway = screenshot("music-lyrics-off-away")

            run("tp $playerName 0.5 $y 0.5 0 0")
            probe.enabled = true
            ticks(SETTLE_TICKS)
            val near = screenshot("music-lyrics-near")
            check(probe.framesDrawn > 0) { "The world lyrics renderer never reported a drawn frame" }
            val nearPixels = differingPixels(plainNear, near)
            check(nearPixels > MIN_TEXT_PIXELS) { "The lyrics did not show up ($nearPixels changed pixels)" }

            // The same anchor from further away: a world-space billboard shrinks, a screen overlay would not
            run("tp $playerName 0.5 $y -4.0 0 0")
            ticks(SETTLE_TICKS)
            val farPixels = differingPixels(plainFar, screenshot("music-lyrics-far"))
            check(farPixels in 1 until nearPixels) {
                "The lyrics covered $nearPixels pixels near and $farPixels far away, so they are not in world space"
            }

            // Looking away must take the lyrics out of the view entirely
            run("tp $playerName 0.5 $y -4.0 90 0")
            ticks(SETTLE_TICKS)
            val awayPixels = differingPixels(plainAway, screenshot("music-lyrics-away"))
            check(awayPixels < MIN_TEXT_PIXELS / 2) {
                "The lyrics stayed on screen after the camera turned away ($awayPixels changed pixels)"
            }

            // The line has to be legible: many distinct bright pixels, not a smear.
            check(brightPixels(near) > MIN_TEXT_PIXELS) { "The lyrics were too faint to read" }
        } finally {
            probe.detach()
        }
    } finally {
        if (hidHud) client { it.gui.hud.toggle() }
    }
})

/**
 * Evenly spaced timings for [text], so the sample renders through the same karaoke path a real NetEase YRC line does.
 */
private fun wordTimings(text: String, startMillis: Long): List<LyricWord> {
    val step = 130L
    return text.mapIndexed { index, char -> LyricWord(startMillis + index * step, step, char.toString()) }
}

private class LyricsProbe private constructor(private val anchor: Vec3) : EventListener {

    private val renderer = WorldLyricsRenderer()

    private val timeline = LyricTimeline(
        listOf(
            LyricLine(
                timeMillis = 0L,
                text = "The world is a hologram",
                words = wordTimings("The world is a hologram", 0L),
            ),
            LyricLine(
                timeMillis = 1_000L,
                text = "lyrics in the sky",
                translation = "歌词悬浮在世界中",
                words = wordTimings("lyrics in the sky", 1_000L),
            ),
            LyricLine(timeMillis = 9_000L, text = "next line"),
        ),
    )

    private val style = WorldLyricsStyle(scale = 0.02f, glow = true, depthTest = true)

    @Volatile
    var enabled: Boolean = false

    @Volatile
    var framesDrawn: Int = 0

    private val hook = on(WorldRenderEvent::class.java) { event ->
        if (!enabled) return@on
        val drawn = renderer.render(
            environment = event.environment,
            anchor = anchor,
            timeline = timeline,
            positionMillis = 5_000L,
            style = style,
        )
        if (drawn) framesDrawn++
    }

    fun detach() {
        enabled = false
        renderer.reset()
        hook.close()
    }

    companion object {
        fun attach(anchor: Vec3): LyricsProbe = LyricsProbe(anchor)
    }
}

private fun GameTestScope.screenshot(name: String): BufferedImage {    val path = context.takeScreenshot(name)
    return checkNotNull(ImageIO.read(path.toFile())) { "Unreadable screenshot $path" }
}

/** Pixels of [image] bright enough to be the white lyric text on the stone wall. */
private fun brightPixels(image: BufferedImage): Int {
    var count = 0
    for (y in 0 until image.height) {
        for (x in 0 until image.width) {
            if (luminance(image.getRGB(x, y)) > 200) count++
        }
    }
    return count
}

/** Pixels that differ by more than 24 in any channel. */
private fun differingPixels(first: BufferedImage, second: BufferedImage): Int {
    require(first.width == second.width && first.height == second.height) {
        "Screenshots of different sizes: ${first.width}x${first.height} and ${second.width}x${second.height}"
    }
    var count = 0
    for (y in 0 until first.height) {
        for (x in 0 until first.width) {
            val a = first.getRGB(x, y)
            val b = second.getRGB(x, y)
            val dr = abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF))
            val dg = abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF))
            val db = abs((a and 0xFF) - (b and 0xFF))
            if (dr > 24 || dg > 24 || db > 24) count++
        }
    }
    return count
}

private fun luminance(rgb: Int): Int {
    val r = rgb shr 16 and 0xFF
    val g = rgb shr 8 and 0xFF
    val b = rgb and 0xFF
    return (r * 299 + g * 587 + b * 114) / 1000
}
