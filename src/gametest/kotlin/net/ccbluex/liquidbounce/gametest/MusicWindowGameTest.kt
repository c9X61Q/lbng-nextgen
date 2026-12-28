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

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.gametest.harness.SingleplayerGameTest
import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.lyrics.LyricLine
import net.ccbluex.liquidbounce.features.music.lyrics.LyricTimeline
import net.ccbluex.liquidbounce.features.music.playback.PlaybackSnapshot
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.features.music.MusicTrack
import net.ccbluex.liquidbounce.integration.screen.nativeui.MusicRect
import net.ccbluex.liquidbounce.integration.screen.nativeui.MusicViewport
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeMusicScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguage
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguageChoice
import net.minecraft.client.input.CharacterEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.client.input.MouseButtonInfo
import kotlin.math.abs
import net.ccbluex.liquidbounce.integration.screen.nativeui.MusicWindowLayout as Layout

/** Exercises the module entry and actual screen input. No login, search request, stream or audio device is needed. */
class MusicWindowGameTest : SingleplayerGameTest({
    val language = client { UILanguage.current }
    val volume = client { ModuleMusic.volume.get() }
    val mode = client { ModuleMusic.playbackMode.get() }
    val karaoke = client { ModuleMusic.karaoke.get() }
    val guiScale = client { it.options.guiScale().get() }
    try {
        context.input.resizeWindow(1280, 720)
        ticks(4)
        client {
            it.options.guiScale().set(2)
            UILanguage.set(UILanguageChoice.CHINESE)
            ModuleMusic.enabled = true
        }
        ticks(8)
        val screen = client { it.gui.screen() as NativeMusicScreen }
        val view = client { MusicViewport(screen.width, screen.height) }
        fun event(rect: MusicRect, button: Int = InputConstants.MOUSE_BUTTON_LEFT): MouseButtonEvent = MouseButtonEvent(
            (view.left + view.scale * rect.cx).toDouble(), (view.top + view.scale * rect.cy).toDouble(),
            MouseButtonInfo(button, 0),
        )
        fun click(rect: MusicRect, button: Int = InputConstants.MOUSE_BUTTON_LEFT) {
            val press = event(rect, button)
            screen.mouseClicked(press, false)
            screen.mouseReleased(press)
        }
        context.takeScreenshot("music-window")
        client {
            click(Layout.search)
            check(screen.charTyped(CharacterEvent('雨'.code))) { "Search did not accept Chinese text" }
            check(screen.charTyped(CharacterEvent('夜'.code)))
            click(Layout.volume)
            check(abs(ModuleMusic.volume.get() - 0.5f) < 0.01f) { "Volume did not follow the pointer" }
            click(Layout.mode)
            check(MusicController.snapshot.mode == mode.next()) { "The transport did not change the queue mode" }
            check(MusicController.queueTracks.isEmpty())
            MusicController.enqueueAll(List(14) { i ->
                MusicTrack(1000L + i, if (i == 0) "雨夜" else "Track ${i + 1}",
                    listOf(if (i == 0) "示例歌手" else "Artist"), "", 181_000L + i * 1000L)
            })
            click(Layout.tabs[1])
        }
        ticks(4)
        context.takeScreenshot("music-queue")
        client {
            val row = Layout.rows.first()
            click(row.action, button = InputConstants.MOUSE_BUTTON_RIGHT)
            click(MusicRect(30f, row.top, 90f, row.bottom))
            check(MusicController.snapshot.track == null && MusicController.queueTracks.size == 14)
            val point = event(row)
            screen.mouseScrolled(point.x, point.y, 0.0, -30.0)
            click(Layout.rows.last().action)
            click(Layout.rows.last().action)
            check(MusicController.queueTracks.last().id == 1011L) { "Last page did not adjust after removal" }
            click(Layout.panels[2])
            click(Layout.karaoke)
            check(ModuleMusic.karaoke.get() != karaoke)
        }
        ticks(4)
        context.takeScreenshot("music-lyrics-settings")
        client {
            UILanguage.set(UILanguageChoice.ENGLISH)
            click(Layout.panels[1])
            click(Layout.login[1])
            click(Layout.tabs[2])
        }
        ticks(4)
        context.takeScreenshot("music-account-playlists")
        client {
            click(Layout.close)
            check(it.gui.screen() == null)
            check(ModuleMusic.enabled && MusicController.queueTracks.size == 12)
        }
        val probe = MusicHudProbe()
        try {
            ticks(5)
            check(probe.frames > 0)
            context.takeScreenshot("music-hud")
            probe.snapshot = probe.snapshot.copy(lyrics = LyricTimeline(emptyList()))
            ticks(4)
            context.takeScreenshot("music-no-lyrics")
            probe.snapshot = probe.snapshot.copy(playback = probe.snapshot.playback.copy(status = PlaybackStatus.ERROR))
            ticks(4)
            context.takeScreenshot("music-playback-error")
        } finally {
            probe.hook.close()
        }
    } finally {
        client {
            ModuleMusic.enabled = false
            MusicController.clearQueue()
            ModuleMusic.volume.set(volume)
            ModuleMusic.playbackMode.set(mode)
            ModuleMusic.karaoke.set(karaoke)
            UILanguage.set(language)
            it.options.guiScale().set(guiScale)
            it.gui.setScreen(null)
        }
    }
})

/** The same overlay event and renderer as playback, with entirely local sample metadata. */
private class MusicHudProbe : EventListener {
    @Volatile var frames = 0
    @Volatile var snapshot = MusicSnapshot(
        MusicTrack(1001, "雨夜", listOf("示例歌手"), "示例专辑", 174_000),
        PlaybackSnapshot(PlaybackStatus.PLAYING, 65_000, 174_000, amplitude = 0.62f),
        LyricTimeline(listOf(
            LyricLine(56_000, "远处的风围着旧路灯"),
            LyricLine(58_000, "树影在窗边转圈"),
            LyricLine(62_000, "雨点敲着玻璃像一支熟悉的曲子", "Rain plays a familiar tune"),
            LyricLine(68_000, "路口亮起一盏绿灯"),
            LyricLine(71_000, "夜色慢慢退去"),
        )),
    )

    val hook = on(OverlayRenderEvent::class.java) { event ->
        ModuleMusic.drawMusicHud(event.context, snapshot)
        frames++
    }
}
