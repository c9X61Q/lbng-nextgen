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

import net.ccbluex.liquidbounce.features.module.modules.render.ModuleMusic
import net.ccbluex.liquidbounce.features.music.MusicController
import net.ccbluex.liquidbounce.features.music.MusicSnapshot
import net.ccbluex.liquidbounce.features.music.MusicTrack
import net.ccbluex.liquidbounce.features.music.PlaybackMode
import net.ccbluex.liquidbounce.features.music.lyrics.LyricsEngine
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import kotlin.math.sin

/** Tag of the holographic card that carries the player. It is not a module category, so it never collides with one. */
internal const val MUSIC_CARD = "Music"

/** One control of the music card, resolved from a design-space point. */
internal sealed interface MusicCardTarget {
    data object Previous : MusicCardTarget
    data object Toggle : MusicCardTarget
    data object Next : MusicCardTarget
    data object Mode : MusicCardTarget
    data class Seek(val fraction: Float) : MusicCardTarget
    data class Queue(val index: Int) : MusicCardTarget
}

/**
 * Geometry and input of the music card, in the design units every card shares.
 *
 * The card is the player's own surface in the holographic interface, so its controls are hit tested in design space
 * exactly like a category card's rows: the crosshair ray is projected onto the pane once and the resulting point is
 * what these functions read. Nothing here touches the network or the audio device - [apply] only calls the published
 * [MusicController] operations, which do their own work off the render thread.
 */
internal object WorldMusicCard {

    private const val LEFT = MusicCardLayout.LEFT
    private const val RIGHT = MusicCardLayout.RIGHT
    private const val RAIL_Y = MusicCardLayout.RAIL_Y
    private const val TRANSPORT_Y = MusicCardLayout.TRANSPORT_Y
    private const val TRANSPORT_HEIGHT = MusicCardLayout.TRANSPORT_HEIGHT
    private const val QUEUE_TOP = MusicCardLayout.QUEUE_TOP
    private const val QUEUE_BOTTOM = MusicCardLayout.QUEUE_BOTTOM
    private const val QUEUE_ROW = MusicCardLayout.QUEUE_ROW

    private val viewportHeight: Float get() = QUEUE_BOTTOM - QUEUE_TOP

    fun maxScroll(queueSize: Int): Float = (queueSize * QUEUE_ROW - viewportHeight).coerceAtLeast(0f)

    fun clampScroll(scroll: Float, queueSize: Int): Float = scroll.coerceIn(0f, maxScroll(queueSize))

    /** The control under [point], or `null` when the point misses every control. */
    fun targetAt(point: Pair<Float, Float>, scroll: Float): MusicCardTarget? {
        val (x, y) = point
        if (x < 0f || x > CardLayout.CARD_WIDTH) return null
        MusicCardLayout.transportRects().firstOrNull { (_, bounds) -> contains(x, y, bounds) }?.let { return it.first }
        if (y in (RAIL_Y - 6f)..(RAIL_Y + 6f) && x in LEFT..RIGHT) {
            return MusicCardTarget.Seek(((x - LEFT) / (RIGHT - LEFT)).coerceIn(0f, 1f))
        }
        val index = queueIndexAt(y, scroll)
        return if (index in MusicController.snapshot.queue.indices) MusicCardTarget.Queue(index) else null
    }

    /** Row of the queue under [y], clamped to the viewport; the caller checks it against the queue size. */
    private fun queueIndexAt(y: Float, scroll: Float): Int = when {
        y < QUEUE_TOP || y > QUEUE_BOTTOM -> -1
        else -> ((y - QUEUE_TOP + scroll) / QUEUE_ROW).toInt()
    }

    private fun contains(x: Float, y: Float, bounds: FloatArray): Boolean =
        x in bounds[0]..bounds[2] && y in bounds[1]..bounds[3]

    /** Applies one press. Playback state is already published, so no IO happens on the render thread. */
    fun apply(target: MusicCardTarget) {
        when (target) {
            MusicCardTarget.Previous -> MusicController.previous()
            MusicCardTarget.Toggle -> MusicController.togglePause()
            MusicCardTarget.Next -> MusicController.next()
            MusicCardTarget.Mode -> MusicController.setMode(nextMode(MusicController.snapshot.mode))
            is MusicCardTarget.Seek -> {
                val duration = MusicController.snapshot.track?.durationMillis ?: return
                MusicController.seekTo((duration * target.fraction).toLong())
            }
            is MusicCardTarget.Queue -> MusicController.playQueueAt(target.index)
        }
    }

    private fun nextMode(mode: PlaybackMode): PlaybackMode {
        val modes = PlaybackMode.entries
        return modes[(mode.ordinal + 1) % modes.size]
    }
}

/** Shared layout of the music card, so the hit test and the painter cannot drift apart. */
private object MusicCardLayout {
    const val LEFT = CardLayout.PADDING
    const val RIGHT = CardLayout.CARD_WIDTH - CardLayout.PADDING
    const val COVER_TOP = 64f
    const val COVER_SIZE = 86f
    const val TEXT_LEFT = LEFT + COVER_SIZE + 12f
    const val RAIL_Y = 168f
    const val TIMES_Y = 176f
    const val TRANSPORT_Y = 196f
    const val TRANSPORT_HEIGHT = 22f
    const val DIVIDER_Y = 232f
    const val QUEUE_HEADER_Y = 242f
    const val QUEUE_TOP = 262f
    const val QUEUE_BOTTOM = CardLayout.CARD_HEIGHT - 12f
    const val QUEUE_ROW = 22f
    const val BUTTON_GAP = 6f
    const val PLAY_WIDTH = 46f
    const val STEP_WIDTH = 30f
    const val MODE_WIDTH = 62f

    /** The four transport buttons, left to right, in the design units of a card. */
    fun transportRects(): List<Pair<MusicCardTarget, FloatArray>> {
        val playRight = (LEFT + RIGHT) / 2f + PLAY_WIDTH / 2f
        val playLeft = playRight - PLAY_WIDTH
        val nextLeft = playRight + BUTTON_GAP
        val modeLeft = nextLeft + STEP_WIDTH + BUTTON_GAP
        val top = TRANSPORT_Y
        val bottom = TRANSPORT_Y + TRANSPORT_HEIGHT
        return listOf(
            MusicCardTarget.Previous to
                floatArrayOf(playLeft - BUTTON_GAP - STEP_WIDTH, top, playLeft - BUTTON_GAP, bottom),
            MusicCardTarget.Toggle to floatArrayOf(playLeft, top, playRight, bottom),
            MusicCardTarget.Next to floatArrayOf(nextLeft, top, nextLeft + STEP_WIDTH, bottom),
            MusicCardTarget.Mode to floatArrayOf(modeLeft, top, modeLeft + MODE_WIDTH, bottom),
        )
    }
    const val TAU = (Math.PI * 2).toFloat()
}

/**
 * Paints the music card.
 *
 * Everything it shows comes from [MusicController.snapshot] - a read of already published state - so a repaint costs
 * no network work and never blocks the frame. The queue is cut with [CardCanvas.clip], the same cut the category lists
 * use, so content that runs past the pane is trimmed per triangle and per glyph instead of spilling out of the card.
 */
@Suppress("TooManyFunctions")
internal object MusicCardPainter {

    fun draw(
        canvas: CardCanvas,
        pointer: Pair<Float, Float>?,
        opacity: Float,
        time: Long,
        tokens: LiquidGlassTokens,
        scroll: Float,
    ) {
        val snapshot = MusicController.snapshot
        LiquidGlass.surface(
            canvas, 0f, 0f, CardLayout.CARD_WIDTH, CardLayout.CARD_HEIGHT,
            CardLayout.CARD_RADIUS, tokens, opacity, 1.2f, ClickGuiPalette.blue,
            interactive = if (pointer != null) 1f else 0f,
        )

        val left = MusicCardLayout.LEFT
        val right = MusicCardLayout.RIGHT
        canvas.text(ui(Strings.MUSIC).uppercase(), left, 16f, tokens.text.fade(opacity), 0.98f)
        canvas.text(subtitle(snapshot), left, 36f, tokens.textMuted.fade(opacity * 0.9f), 0.66f, right - left)
        LiquidGlass.divider(canvas, left, right, 54f, tokens, opacity)

        drawCover(canvas, snapshot, tokens, opacity, time)
        drawTrack(canvas, snapshot, tokens, opacity)
        drawProgress(canvas, snapshot, tokens, opacity)
        drawTransport(canvas, snapshot, pointer, tokens, opacity)
        LiquidGlass.divider(canvas, left, right, MusicCardLayout.DIVIDER_Y, tokens, opacity)
        drawQueue(canvas, snapshot, pointer, tokens, opacity, scroll)
    }

    /** What the card is showing, said in one line above the cover. */
    private fun subtitle(snapshot: MusicSnapshot): String = when {
        snapshot.playback.error != null -> ui(Strings.PLAYBACK_ERROR)
        snapshot.track != null -> snapshot.mode.tag
        MusicController.isSignedIn -> ui(Strings.NETEASE)
        else -> ui(Strings.SIGN_IN_FOR_PLAYLISTS)
    }

    /**
     * Cover art, drawn rather than loaded.
     *
     * The service does not hand out artwork that can be trusted to be fetchable on every install, so the card shows a
     * material swatch in the accent hue with a level meter: the same size and weight as a cover, no network request,
     * and never a grey placeholder box.
     */
    private fun drawCover(
        canvas: CardCanvas,
        snapshot: MusicSnapshot,
        tokens: LiquidGlassTokens,
        opacity: Float,
        time: Long,
    ) {
        val left = MusicCardLayout.LEFT
        val size = MusicCardLayout.COVER_SIZE
        val top = MusicCardLayout.COVER_TOP
        val bottom = top + size
        canvas.roundedRect(left, top, left + size, bottom, 12f,
            ClickGuiPalette.blue.fade(opacity * 0.42f),
            fillBottom = ClickGuiPalette.indigo.fade(opacity * 0.30f),
            outline = tokens.refract.fade(opacity * 0.30f), outlineWidth = 1f)

        // A note: a stem, a flag and a head, drawn as hairlines so it stays crisp at any distance.
        val cx = left + size / 2f
        val cy = top + size / 2f - 2f
        val glyph = tokens.text.fade(opacity * 0.85f)
        canvas.polyline(floatArrayOf(cx + 6f, cy - 16f, cx + 6f, cy + 8f), glyph)
        canvas.polyline(floatArrayOf(cx + 6f, cy - 16f, cx + 18f, cy - 11f), glyph)
        canvas.roundedRect(cx - 4f, cy + 6f, cx + 7f, cy + 14f, 4f, glyph)

        drawLevelMeter(canvas, left, size, bottom, snapshot.playback.amplitude, tokens, opacity, time)
    }

    /** Five live bars along the bottom of the cover: the only motion in the pane, and it follows the audio level. */
    private fun drawLevelMeter(
        canvas: CardCanvas,
        left: Float,
        size: Float,
        bottom: Float,
        amplitude: Float,
        tokens: LiquidGlassTokens,
        opacity: Float,
        time: Long,
    ) {
        val bars = 5
        val width = 4f
        val gap = 3f
        val startX = left + (size - (bars * width + (bars - 1) * gap)) / 2f
        val baseY = bottom - 12f
        val level = amplitude.coerceIn(0f, 1f)
        repeat(bars) { index ->
            val phase = (time % 2400L) / 2400f * MusicCardLayout.TAU + index * 0.8f
            val height = (2f + 10f * (0.25f + 0.75f * level) * (0.55f + 0.45f * sin(phase))).coerceAtMost(14f)
            val barLeft = startX + index * (width + gap)
            canvas.roundedRect(barLeft, baseY - height, barLeft + width, baseY, width / 2f,
                tokens.text.fade(opacity * 0.75f))
        }
    }

    private fun drawTrack(
        canvas: CardCanvas,
        snapshot: MusicSnapshot,
        tokens: LiquidGlassTokens,
        opacity: Float,
    ) {
        val track = snapshot.track
        val left = MusicCardLayout.TEXT_LEFT
        val top = MusicCardLayout.COVER_TOP
        val width = MusicCardLayout.RIGHT - left
        canvas.text(
            track?.title ?: ui(Strings.NOTHING_PLAYING), left, top + 4f,
            (if (track != null) tokens.text else tokens.textMuted).fade(opacity), 0.82f, width,
        )
        canvas.text(
            track?.artist ?: ui(Strings.SEARCH_IN_PLAYER), left, top + 26f,
            tokens.textSecondary.fade(opacity * 0.92f), 0.66f, width,
        )
        val lyric = snapshot.lyrics.currentLineAt(lyricPosition(snapshot))?.text?.takeIf { it.isNotBlank() }
        canvas.text(
            lyric ?: "—", left, top + 48f, tokens.textMuted.fade(opacity * 0.95f), 0.62f, width,
        )
    }

    private fun drawProgress(
        canvas: CardCanvas,
        snapshot: MusicSnapshot,
        tokens: LiquidGlassTokens,
        opacity: Float,
    ) {
        val left = MusicCardLayout.LEFT
        val right = MusicCardLayout.RIGHT
        val duration = snapshot.track?.durationMillis ?: 0L
        val position = snapshot.playback.positionMillis
        val fraction = if (duration > 0L) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
        LiquidGlass.rail(canvas, left, right, MusicCardLayout.RAIL_Y, 4f, 0f, fraction, tokens, opacity,
            ClickGuiPalette.blue)
        canvas.text(formatTime(position), left, MusicCardLayout.TIMES_Y, tokens.textMuted.fade(opacity), 0.6f)
        val total = formatTime(duration)
        canvas.text(total, right - canvas.textWidth(total, 0.6f), MusicCardLayout.TIMES_Y,
            tokens.textMuted.fade(opacity), 0.6f)
    }

    private fun drawTransport(
        canvas: CardCanvas,
        snapshot: MusicSnapshot,
        pointer: Pair<Float, Float>?,
        tokens: LiquidGlassTokens,
        opacity: Float,
    ) {
        val rects = MusicCardLayout.transportRects()
        val playing = snapshot.playback.status == PlaybackStatus.PLAYING
        rects.forEach { (target, bounds) ->
            val label = when (target) {
                MusicCardTarget.Previous -> "|<"
                MusicCardTarget.Toggle -> if (playing) "||" else ">"
                MusicCardTarget.Next -> ">|"
                else -> snapshot.mode.tag
            }
            transportButton(canvas, tokens, opacity, pointer, bounds, label,
                primary = target == MusicCardTarget.Toggle)
        }
    }

    private fun transportButton(
        canvas: CardCanvas,
        tokens: LiquidGlassTokens,
        opacity: Float,
        pointer: Pair<Float, Float>?,
        bounds: FloatArray,
        label: String,
        primary: Boolean = false,
    ) {
        val hovered = pointer != null && pointer.first in bounds[0]..bounds[2] &&
            pointer.second in bounds[1]..bounds[3]
        val width = bounds[2] - bounds[0]
        val height = bounds[3] - bounds[1]
        val accent = if (primary) ClickGuiPalette.blue else tokens.refract
        canvas.roundedRect(bounds[0], bounds[1], bounds[2], bounds[3], height / 2f,
            accent.fade(opacity * transportFill(primary, hovered)),
            outline = accent.fade(opacity * if (hovered) 0.7f else 0.32f), outlineWidth = 1f)
        val scale = if (label.length > 4) 0.54f else 0.64f
        canvas.text(label, bounds[0] + (width - canvas.textWidth(label, scale)) / 2f,
            bounds[1] + (height - canvas.lineHeight(scale)) / 2f,
            (if (primary) tokens.text else tokens.textSecondary).fade(opacity), scale)
    }

    private fun transportFill(primary: Boolean, hovered: Boolean): Float = when {
        primary && hovered -> 0.62f
        primary -> 0.48f
        hovered -> 0.26f
        else -> 0.14f
    }

    /**
     * The queue, cut to the card's viewport.
     *
     * In world mode there is no scissor rectangle to set, so [CardCanvas.clip] cuts the triangles and the glyphs
     * themselves - which is what keeps a long queue inside the pane instead of over the cards beside it.
     */
    private fun drawQueue(
        canvas: CardCanvas,
        snapshot: MusicSnapshot,
        pointer: Pair<Float, Float>?,
        tokens: LiquidGlassTokens,
        opacity: Float,
        scroll: Float,
    ) {
        val left = MusicCardLayout.LEFT
        val right = MusicCardLayout.RIGHT
        canvas.text(ui(Strings.UP_NEXT), left, MusicCardLayout.QUEUE_HEADER_Y, tokens.textMuted.fade(opacity * 0.9f),
            0.62f, right - left)
        val counter = if (snapshot.queue.isEmpty()) "empty" else "${snapshot.queueIndex + 1}/${snapshot.queue.size}"
        canvas.text(counter, right - canvas.textWidth(counter, 0.6f), MusicCardLayout.QUEUE_HEADER_Y,
            tokens.textMuted.fade(opacity * 0.8f), 0.6f)

        if (snapshot.queue.isEmpty()) {
            canvas.text(
                if (MusicController.isSignedIn) ui(Strings.SEARCH_TO_QUEUE) else ui(Strings.SIGN_IN_TO_QUEUE),
                left, MusicCardLayout.QUEUE_TOP + 4f, tokens.textMuted.fade(opacity * 0.7f), 0.62f, right - left,
            )
            return
        }

        canvas.clip(left, MusicCardLayout.QUEUE_TOP, right, MusicCardLayout.QUEUE_BOTTOM) {
            snapshot.queue.forEachIndexed { index, track ->
                drawQueueRow(canvas, track, index, snapshot.queueIndex, pointer, tokens, opacity, scroll)
            }
        }
    }

    private fun drawQueueRow(
        canvas: CardCanvas,
        track: MusicTrack,
        index: Int,
        currentIndex: Int,
        pointer: Pair<Float, Float>?,
        tokens: LiquidGlassTokens,
        opacity: Float,
        scroll: Float,
    ) {
        val left = MusicCardLayout.LEFT
        val right = MusicCardLayout.RIGHT
        val row = MusicCardLayout.QUEUE_ROW
        val top = MusicCardLayout.QUEUE_TOP + index * row - scroll
        if (top + row < MusicCardLayout.QUEUE_TOP || top > MusicCardLayout.QUEUE_BOTTOM) return

        val current = index == currentIndex
        val hovered = pointer != null && pointer.second in top..(top + row) && pointer.first in left..right
        if (hovered || current) {
            canvas.roundedRect(left - 4f, top, right + 4f, top + row - 3f, 6f,
                (if (current) ClickGuiPalette.blue else tokens.refract)
                    .fade(opacity * (if (current) 0.16f else 0.10f)))
        }
        if (current) {
            canvas.roundedRect(left - 6f, top + 3f, left - 3f, top + row - 6f, 1.5f,
                ClickGuiPalette.blue.fade(opacity))
        }
        val titleWidth = (right - left) * 0.68f
        canvas.text(track.title, left + 4f, top + 4f,
            (if (current) tokens.text else tokens.textSecondary).fade(opacity), 0.64f, titleWidth)
        canvas.text(track.artist, left + titleWidth + 6f, top + 5f, tokens.textMuted.fade(opacity),
            0.58f, (right - left) * 0.32f - 6f)
    }

    private fun lyricPosition(snapshot: MusicSnapshot): Long =
        LyricsEngine.shiftedPosition(snapshot.playback.positionMillis, ModuleMusic.lyricsOffset.get().toLong())
}

private fun formatTime(milliseconds: Long): String {
    val seconds = milliseconds.coerceAtLeast(0L) / 1_000L
    return "%d:%02d".format(seconds / 60, seconds % 60)
}
