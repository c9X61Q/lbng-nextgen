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
package net.ccbluex.liquidbounce.features.module.modules.render

import net.ccbluex.liquidbounce.config.types.FileDialogMode
import net.ccbluex.liquidbounce.event.events.ClientShutdownEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.PlaybackMode
import net.ccbluex.liquidbounce.features.music.lyrics.LyricsEngine
import net.ccbluex.liquidbounce.features.music.lyrics.WorldLyricsAmbience
import net.ccbluex.liquidbounce.features.music.lyrics.WorldLyricsPlacement
import net.ccbluex.liquidbounce.features.music.lyrics.WorldLyricsRenderer
import net.ccbluex.liquidbounce.features.music.lyrics.WorldLyricsStyle
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeGuiRenderer
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeMusicScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeGuiTheme
import net.ccbluex.liquidbounce.integration.screen.nativeui.SciFiDecor
import net.ccbluex.liquidbounce.render.FontManager
import net.ccbluex.liquidbounce.render.drawQuad
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.core.BlockPos
import net.minecraft.world.phys.Vec3

object ModuleMusic : ClientModule("Music", ModuleCategories.RENDER, aliases = listOf("NetEaseCloudMusic")) {
    private val worldLyrics by boolean("WorldLyrics", true)
    private val followPlayer by boolean("FollowPlayer", true)
    private val fixedPosition by vec3d("WorldPosition", Vec3.ZERO)

    /** Word-by-word reveal: each newly sung character pops, as the lyric data allows. */
    internal val karaoke = boolean("Karaoke", true)

    /** Which half of the view the hologram hangs in; `RANDOM` picks a side once per track and keeps it. */
    internal val lyricsSide = enumChoice("LyricsSide", LyricsSide.RANDOM)

    internal val distance = float("Distance", 6f, 2f..16f, "m")

    /** What a finished track does; the player's own button writes the same value. */
    internal val playbackMode = enumChoice("PlaybackMode", PlaybackMode.SEQUENTIAL)
        .onChanged(MusicController::setMode)

    /**
     * Lyric timing, in milliseconds. A positive value shows every line later, which is what a track whose lyrics are
     * authored slightly ahead of the audio needs; the world hologram, the HUD and the player window share it.
     */
    internal val lyricsOffset = int("LyricsOffset", 0, -3000..3000, "ms")
    private val verticalOffset by float("VerticalOffset", 0.5f, -4f..4f, "m")
    private val worldScale by float("WorldScale", 0.025f, 0.005f..0.08f)
    private val maximumRenderDistance by float("MaximumRenderDistance", 64f, 8f..256f, "m")
    private val fadeDuration by int("FadeDuration", 400, 0..2000, "ms")
    private val showNext by boolean("ShowNext", true)
    private val showTranslation by boolean("ShowTranslation", true)
    private val glow by boolean("Glow", true)
    private val glass by boolean("Glass", true)
    private val glassOpacity by float("GlassOpacity", 0.6f, 0f..1f)
    private val depthTest by boolean("DepthTest", true)
    private val hud by boolean("Hud", true)
    private val hudSpectrum by boolean("HudSpectrum", true)
    internal val volume = float("Volume", 0.7f, 0f..1f).onChanged(MusicController::setVolume)

    /**
     * The session cookie the player supplied. Sensitive, so it is never logged, never drawn in full and can be cleared
     * by emptying it; it is stored in the configuration like any other value.
     */
    internal val cookie = text("Cookie", "").onChanged { value -> MusicController.setCookie(value) }

    /** A font file the player picked for the holographic lyrics, or empty for the bundled face. */
    internal val lyricsFont = file("LyricsFont", null, FileDialogMode.OPEN_FILE, setOf("ttf")).onChanged {
        FontManager.setLyricsFontFile(it)
    }
    private val endpoint by text("ApiEndpoint", "https://music.163.com").onChanged(MusicController::configure)

    private val hudRenderer = NativeGuiRenderer()
    private val lyricsRenderer = WorldLyricsRenderer()

    private const val hudWidth = HUD_WIDTH
    private const val hudHeight = HUD_HEIGHT

    override fun onEnabled() {
        MusicController.setVolume(volume.get())
        // The player is the module's control surface, so switching the module on opens it. It is a window, not a mode:
        // closing it leaves the music playing, which is what a player expects from a player.
        mc.execute {
            if (mc.gui.screen() !is NativeMusicScreen) {
                mc.gui.setScreen(NativeMusicScreen())
            }
        }
    }

    override fun onDisabled() {
        MusicController.stop()
        lyricsRenderer.reset()
    }

    @Suppress("unused")
    private val shutdownHandler = handler<ClientShutdownEvent> {
        MusicController.shutdown()
    }

    @Suppress("unused")
    private val worldRenderHandler = handler<WorldRenderEvent> { event ->
        if (!worldLyrics) return@handler
        val snapshot = MusicController.snapshot
        if (snapshot.track == null) return@handler
        val lyricPosition = LyricsEngine.shiftedPosition(snapshot.playback.positionMillis, lyricsOffset.get().toLong())
        val eyePosition = player.getEyePosition(event.partialTicks)
        val anchor = WorldLyricsPlacement.resolve(
            followPlayer = followPlayer,
            eyePosition = eyePosition,
            lookDirection = player.lookAngle,
            fixedPosition = fixedPosition,
            distance = distance.get().toDouble(),
            verticalOffset = verticalOffset.toDouble(),
            sideSign = lyricsSide.get().resolve(snapshot.track.id).sign,
        )
        val cameraDistance = event.camera.position().distanceTo(anchor)
        val maximumDistance = maximumRenderDistance.toDouble()
        if (cameraDistance > maximumDistance) return@handler
        val opacity = ((maximumDistance - cameraDistance) / (maximumDistance * 0.15))
            .coerceIn(0.0, 1.0)
            .toFloat()

        lyricsRenderer.render(
            environment = event.environment,
            anchor = anchor,
            timeline = snapshot.lyrics,
            positionMillis = lyricPosition,
            style = WorldLyricsStyle(
                karaoke = karaoke.get(),
                scale = worldScale,
                glow = glow,
                glass = glass,
                glassOpacity = glassOpacity,
                depthTest = depthTest,
                showTranslation = showTranslation,
                showNext = showNext,
                fadeDurationMillis = fadeDuration.toLong(),
                amplitude = snapshot.playback.amplitude,
            ),
            opacity = opacity,
            ambience = WorldLyricsAmbience(lightLevel = lightLevelAt(anchor)),
        )
    }

    /**
     * Daylight at the lyrics, `0..1`. The hologram dims its aura in bright sun and lets it bloom at night or
     * underground, so it belongs to the scene instead of glowing like a HUD over it.
     */
    private fun lightLevelAt(anchor: Vec3): Float {
        val world = player.level()
        // getMaxLocalRawBrightness already folds in the sky darkening, so the raw value is the whole answer.
        val raw = world.getMaxLocalRawBrightness(BlockPos.containing(anchor))
        return (raw / 15f).coerceIn(0f, 1f)
    }

    @Suppress("unused")
    private val overlayRenderHandler = handler<OverlayRenderEvent> { event ->
        if (!hud) return@handler
        val snapshot = MusicController.snapshot
        if (snapshot.track == null) return@handler
        event.context.drawHud(snapshot)
    }

    @Suppress("LongMethod")
    private fun GuiGraphicsExtractor.drawHud(snapshot: MusicSnapshot) {
        val track = snapshot.track ?: return
        val left = 12f
        val top = 12f
        val right = left + hudWidth
        val bottom = top + hudHeight
        val accent = statusColor(snapshot.playback.status)
        val phase = (System.currentTimeMillis() % 4_000L) / 4_000f * (Math.PI.toFloat() * 2f)

        // Backdrop: glass gradient, grid, scanlines, brackets. All one layer.
        SciFiDecor.glassPanel(this, left, top, right, bottom, 6f)
        SciFiDecor.grid(this, left + 1f, top + 1f, right - 1f, bottom - 1f, 22f)
        SciFiDecor.scanlines(this, left + 1f, top + 1f, right - 1f, bottom - 1f, 3f)
        SciFiDecor.cornerBrackets(this, left, top, right, bottom, accent.alpha(160), 1f, 11f)

        // Header: source tag on the left, live indicator on the right.
        hudRenderer.text(this, "NETEASE · STREAM", left + 12f, top + 9f, NativeGuiTheme.neonSoft.alpha(220), 0.62f)
        val live = when (snapshot.playback.status) {
            PlaybackStatus.PLAYING -> if (snapshot.playback.amplitude > 0.02f) "● LIVE" else "● LIVE"
            PlaybackStatus.PAUSED -> "❚❚ HOLD"
            PlaybackStatus.LOADING -> "◌ SYNC"
            PlaybackStatus.ENDED -> "■ END"
            PlaybackStatus.ERROR -> "! FAULT"
            PlaybackStatus.IDLE -> "○ IDLE"
        }
        hudRenderer.rightText(this, live, right - 12f, top + 9f, accent, 0.62f)
        drawQuad(left + 12f, top + 21f, right - 12f, top + 21.5f, NativeGuiTheme.neonDim)

        // Track identity.
        hudRenderer.text(this, track.title, left + 12f, top + 28f, NativeGuiTheme.text, 1.02f, hudWidth - 24f)
        hudRenderer.text(this, track.artist, left + 12f, top + 44f, NativeGuiTheme.muted, 0.76f, hudWidth - 24f)

        // Level meter on the right of the identity block, driven by decoded PCM.
        if (hudSpectrum) {
            val bars = 13
            val meterWidth = 62f
            SciFiDecor.levelMeter(
                graphics = this,
                left = right - 12f - meterWidth,
                bottom = top + 60f,
                width = meterWidth,
                barCount = bars,
                height = 20f,
                level = if (snapshot.playback.status == PlaybackStatus.PLAYING) snapshot.playback.amplitude else 0f,
                phase = phase,
                color = accent,
            )
        }

        // Current lyric line, dimmer than the world lyrics but the same voice.
        val line = snapshot.lyrics.currentLineAt(
            LyricsEngine.shiftedPosition(snapshot.playback.positionMillis, lyricsOffset.get().toLong()),
        )
        val lyricText = line?.text?.takeIf { it.isNotBlank() } ?: "—"
        hudRenderer.text(
            this, lyricText, left + 12f, top + 64f, NativeGuiTheme.neonBright.alpha(190), 0.7f, hudWidth - 24f,
        )

        // Progress with a neon head.
        val progress = if (track.durationMillis > 0L) {
            (snapshot.playback.positionMillis.toFloat() / track.durationMillis).coerceIn(0f, 1f)
        } else {
            0f
        }
        SciFiDecor.glowRail(this, left + 12f, right - 12f, top + 82f, progress, 2f, NativeGuiTheme.hairline, accent)
        hudRenderer.text(
            this,
            formatTime(snapshot.playback.positionMillis),
            left + 12f,
            top + 88f,
            NativeGuiTheme.muted,
            0.66f,
        )
        hudRenderer.rightText(
            this,
            formatTime(track.durationMillis),
            right - 12f,
            top + 88f,
            NativeGuiTheme.muted,
            0.66f,
        )

        snapshot.playback.error?.let {
            hudRenderer.text(this, it, left + 12f, top + 88f, NativeGuiTheme.warning, 0.62f, hudWidth - 24f)
        }
    }

    private fun statusColor(status: PlaybackStatus): Color4b = when (status) {
        PlaybackStatus.PLAYING -> NativeGuiTheme.neon
        PlaybackStatus.PAUSED -> NativeGuiTheme.warning
        PlaybackStatus.ERROR -> Color4b(0xFFFF6B6B.toInt())
        else -> NativeGuiTheme.neonSoft
    }

    private fun formatTime(milliseconds: Long): String {
        val seconds = milliseconds.coerceAtLeast(0L) / 1_000L
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }
}

/**
 * Which side of the view the hologram hangs in.
 *
 * Lyrics that always sit dead centre cover what the player is aiming at; moving them to one side leaves the crosshair
 * clear. `RANDOM` decides once per track, so the hologram does not jump between halves when the next song starts.
 */
enum class LyricsSide(override val tag: String) : Tagged {
    LEFT("Left"),
    RIGHT("Right"),
    RANDOM("Random");

    /** Resolves `RANDOM` against [trackId], so one track always hangs on the same side. */
    fun resolve(trackId: Long): LyricsSide = when (this) {
        RANDOM -> if ((trackId and 1L) == 0L) LEFT else RIGHT
        else -> this
    }

    /** `-1` for the left half, `+1` for the right: how far, and which way, the anchor moves off the view axis. */
    val sign: Float get() = if (this == LEFT) -1f else 1f
}

/** Size of the music card, in GUI units. */
private const val HUD_WIDTH = 268f
private const val HUD_HEIGHT = 104f
