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

import net.ccbluex.liquidbounce.config.autoconfig.AutoConfig
import net.ccbluex.liquidbounce.config.types.FileDialogMode
import net.ccbluex.liquidbounce.event.events.ClientShutdownEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.events.WorldRenderEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.ClientHudElement
import net.ccbluex.liquidbounce.features.hud.HudBounds
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.PlaybackMode
import net.ccbluex.liquidbounce.features.music.VanillaMusicSuppression
import net.ccbluex.liquidbounce.features.music.lyrics.LyricsEngine
import net.ccbluex.liquidbounce.features.music.lyrics.ScreenLyricsDock
import net.ccbluex.liquidbounce.features.music.lyrics.LyricPlacement
import net.ccbluex.liquidbounce.features.music.lyrics.LyricTracking
import net.ccbluex.liquidbounce.features.music.lyrics.LyricView
import net.ccbluex.liquidbounce.features.music.lyrics.WorldLyricsTracker
import net.ccbluex.liquidbounce.utils.raytracing.hasLineOfSight
import net.ccbluex.liquidbounce.utils.math.toRadians
import kotlin.math.tan
import org.joml.Quaternionf
import net.ccbluex.liquidbounce.features.music.lyrics.WorldLyricsRenderer
import net.ccbluex.liquidbounce.features.music.lyrics.WorldLyricsStyle
import net.ccbluex.liquidbounce.integration.screen.impl.CustomStandaloneMinecraftScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.MusicHudRenderer
import net.ccbluex.liquidbounce.integration.screen.nativeui.NativeMusicScreen
import net.ccbluex.liquidbounce.integration.screen.impl.MusicScreen
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleClickGuiScreen
import net.ccbluex.liquidbounce.render.FontManager
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.sounds.SoundSource
import net.minecraft.world.phys.Vec3

object ModuleMusic : ClientModule("Music", ModuleCategories.RENDER, aliases = listOf("NetEaseCloudMusic")) {
    private val hologram = WorldLyricsTracker()
    internal val worldLyrics = boolean("WorldLyrics", true).onChanged { hologram.clear() }

    /** Word-by-word reveal: each newly sung character pops, as the lyric data allows. */
    internal val karaoke = boolean("Karaoke", true)

    internal val lyricsSide = enumChoice("ScatterSide", LyricsSide.RANDOM).onChanged { hologram.clear() }

    internal val placement = enumChoice("LyricPlacement", LyricPlacement.DYNAMIC).onChanged { hologram.clear() }
    internal val distance = float("Distance", 7.5f, 2f..16f, "m").onChanged { hologram.clear() }
    private val followSpeed by float("FollowSpeed", 0.65f, 0.1f..1f)
    private val inertia by float("Inertia", 0.35f, 0f..1f)
    private val viewMargin by int("ViewMargin", 15, 5..25, "%")
    private val prediction by boolean("MotionPrediction", true)
    private val faceCamera by boolean("FaceCamera", true)
    private val releaseOnEnd by boolean("ReleaseOnEnd", true)
    private val lingerTime = int("LingerTime", 2000, 0..5000, "ms").onChanged { hologram.clear() }
    private val avoidCrosshair by boolean("AvoidCrosshair", true)
    private val avoidHud by boolean("AvoidHUD", true)

    /** What a finished track does; the player's own button writes the same value. */
    internal val playbackMode = enumChoice("PlaybackMode", PlaybackMode.SEQUENTIAL)
        .onChanged(MusicController::setMode)

    /**
     * Lyric timing, in milliseconds. A positive value shows every line later, which is what a track whose lyrics are
     * authored slightly ahead of the audio needs; the world hologram, the HUD and the player window share it.
     */
    internal val lyricsOffset = int("LyricsOffset", 0, -3000..3000, "ms")
    private val worldScale by float("WorldScale", 0.025f, 0.005f..0.08f)
    private val maximumRenderDistance by float("MaximumRenderDistance", 64f, 8f..256f, "m")
    private val fadeDuration by int("FadeDuration", 400, 0..2000, "ms")
    private val showNext by boolean("ShowNext", true)
    private val showTranslation by boolean("ShowTranslation", true)
    internal val glow = boolean("Glow", true)
    internal val depthTest = boolean("DepthTest", true)
    /** Keep the persisted Hud key, now labelled Screen Lyrics in the player. */
    internal val hud = boolean("Hud", true)
    internal val lyricsHudPosition = enumChoice("ScreenLyricsPosition", LyricsHudPosition.BOTTOM)
    internal val hudScale = float("LyricsHudScale", 0.7f, 0.4f..1.5f)
    internal val hudOpacity = float("LyricsHudOpacity", 1f, 0f..1f)
    internal val hudX = float("LyricsHudX", 0f, -1f..1f)
    internal val hudY = float("LyricsHudY", 0f, -1f..1f)
    private val hudSpectrum by boolean("HudSpectrum", true)
    internal val volume = float("Volume", 0.7f, 0f..1f).onChanged(MusicController::setVolume)

    /** Retained only so an existing installation can explicitly migrate its old single session. */
    private val legacyCookie = text("Cookie", "").notAnOption().doNotIncludeAlways()
        .onChanged(MusicController::setLegacyCookie)

    internal fun clearLegacyCookie() { legacyCookie.set("") }

    /** A font file the player picked for the holographic lyrics, or empty for the bundled face. */
    internal val lyricsFont = file("LyricsFont", null, FileDialogMode.OPEN_FILE, setOf("ttf")).onChanged {
        FontManager.setLyricsFontFile(it)
    }
    private val endpoint by text("ApiEndpoint", "https://music.163.com").onChanged(MusicController::configure)

    private val hudRenderer = MusicHudRenderer()
    private val lyricsRenderer = WorldLyricsRenderer()

    init {
        enabledValue.onChanged { enabled ->
            VanillaMusicSuppression.setSuppressed(enabled)
            mc.soundManager?.refreshCategoryVolume(SoundSource.MUSIC)
        }
    }

    override fun onEnabled() {
        MusicController.setVolume(volume.get())
        // The player is the module's control surface, so switching the module on opens it. It is a window, not a mode:
        // closing it leaves the music playing, which is what a player expects from a player.
        if (!AutoConfig.loadingNow) mc.execute { openPlayer() }
    }

    internal fun openPlayer() {
        if (!playerOpen) mc.gui.setScreen(MusicScreen.create())
    }

    private val playerOpen get() = mc.gui.screen() is NativeMusicScreen || mc.gui.screen() is MusicScreen

    override fun onDisabled() {
        MusicController.stop()
        hologram.clear()
        lyricsRenderer.reset()
    }

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> { hologram.clear() }

    @Suppress("unused")
    private val shutdownHandler = handler<ClientShutdownEvent> {
        MusicController.shutdown()
    }

    @Suppress("unused")
    private val worldRenderHandler = handler<WorldRenderEvent> { event ->
        if (!worldLyrics.get() || playerOpen || mc.gui.screen() is SimpleClickGuiScreen ||
            mc.gui.screen() is CustomStandaloneMinecraftScreen
        ) return@handler
        drawWorldLyrics(event, MusicController.snapshot)
    }

    internal fun drawWorldLyrics(event: WorldRenderEvent, snapshot: MusicSnapshot) {
        if (snapshot.track == null) {
            hologram.clear()
            return
        }
        val position = LyricsEngine.shiftedPosition(snapshot.playback.positionMillis, lyricsOffset.get().toLong())
        val camera = event.camera
        val eye = camera.position()
        val trackEnd = snapshot.playback.durationMillis.takeIf { it > 0L }
        val tangent = tan(camera.fov.toRadians().toDouble() / 2.0).coerceIn(0.01, 4.0)
        val view = LyricView(eye, Vec3(camera.forwardVector()), Vec3(camera.leftVector()).scale(-1.0),
            Vec3(camera.upVector()), tangent, mc.window.width.toDouble() / mc.window.height.coerceAtLeast(1),
            Quaternionf(camera.rotation()))
        val settings = LyricTracking(
            placement = placement.get(), distance = minOf(distance.get(), maximumRenderDistance * 0.72f).toDouble(),
            side = lyricsSide.get().sign, speed = followSpeed.toDouble(), inertia = inertia.toDouble(),
            margin = viewMargin / 100.0, predict = prediction, faceCamera = faceCamera, release = releaseOnEnd,
            lingerMillis = lingerTime.get().toLong(), avoidCrosshair = avoidCrosshair, scale = worldScale,
        )
        val cues = hologram.update(snapshot.lyrics, position, trackEnd, view, settings, System.nanoTime(),
            ::overlapsHud) { point ->
            !depthTest.get() || hasLineOfSight(eye, point, player)
        }
        if (cues.isEmpty()) return
        val maxDistance = maximumRenderDistance * maximumRenderDistance
        val visible = cues.filter { eye.distanceToSqr(it.point.center) < maxDistance }
        lyricsRenderer.renderFloating(event.environment, visible, position, WorldLyricsStyle(
            karaoke = karaoke.get(), scale = worldScale, glow = glow.get(), depthTest = depthTest.get(),
            amplitude = snapshot.playback.amplitude,
        ))
    }

    private fun overlapsHud(x: Double, y: Double, halfWidth: Double, halfHeight: Double): Boolean {
        if (!avoidHud || mc.gui.hud.isHidden) return false
        val width = mc.window.guiScaledWidth.toFloat()
        val height = mc.window.guiScaledHeight.toFloat()
        fun intersects(bounds: HudBounds) =
            (1 + x - halfWidth) * width / 2 < bounds.right && (1 + x + halfWidth) * width / 2 > bounds.left &&
                (1 - y - halfHeight) * height / 2 < bounds.bottom && (1 - y + halfHeight) * height / 2 > bounds.top
        return ModuleHud.isVisible && ClientHudElement.entries.any {
            ModuleHud.isDisplayed(it) && intersects(it.bounds(width, height))
        }
    }

    @Suppress("unused")
    private val overlayRenderHandler = handler<OverlayRenderEvent> { event ->
        if (!playerOpen && mc.gui.screen() !is CustomStandaloneMinecraftScreen) {
            drawMusicHud(event.context, MusicController.snapshot)
        }
    }

    internal fun drawMusicHud(graphics: GuiGraphicsExtractor, snapshot: MusicSnapshot) {
        if (!hud.get() || snapshot.track == null) return
        hudRenderer.draw(
            graphics, snapshot, lyricsOffset.get().toLong(), hudSpectrum, karaoke.get(),
            showNext, showTranslation, fadeDuration.toLong(), lyricsHudPosition.get().dock,
            hudScale.get(), hudOpacity.get(), hudX.get(), hudY.get(),
        )
    }
}

/** Zero picks a fresh side for each sentence. */
enum class LyricsSide(override val tag: String, val sign: Int) : Tagged {
    LEFT("Left", -1),
    RIGHT("Right", 1),
    RANDOM("Random", 0),
}

internal enum class LyricsHudPosition(override val tag: String, val dock: ScreenLyricsDock) : Tagged {
    BOTTOM("Bottom", ScreenLyricsDock.BOTTOM),
    TOP("Top", ScreenLyricsDock.TOP),
    LEFT("Left", ScreenLyricsDock.LEFT),
    RIGHT("Right", ScreenLyricsDock.RIGHT),
}
