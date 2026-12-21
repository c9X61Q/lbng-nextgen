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
import net.ccbluex.liquidbounce.features.music.playback.PlaybackStatus
import kotlin.math.min

/** Every pointer event and every frame use the same centred, 4:3 coordinate space. */
internal class MusicViewport(width: Int, height: Int) {
    val scale = min(width.coerceAtLeast(1) / 640f, height.coerceAtLeast(1) / 480f) * 0.85f
    val left = (width - 640f * scale) / 2f
    val top = (height - 480f * scale) / 2f

    fun point(x: Float, y: Float) = (x - left) / scale to (y - top) / scale
}

internal data class MusicRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width get() = right - left
    val height get() = bottom - top
    val cx get() = (left + right) / 2f
    val cy get() = (top + bottom) / 2f
    val action get() = copy(left = right - 24f)
    val addAction get() = copy(left = right - 48f, right = right - 24f)

    operator fun contains(point: Pair<Float, Float>) =
        point.first >= left && point.first < right && point.second >= top && point.second < bottom

    fun fraction(x: Float) = ((x - left) / width).coerceIn(0f, 1f)

    fun segments(count: Int, gap: Float = 3f): List<MusicRect> {
        val stride = (width + gap) / count
        return List(count) { copy(left = left + stride * it, right = left + stride * (it + 1) - gap) }
    }
}

/** Geometry shared by painting, IME placement, clicking and dragging. */
internal object MusicWindowLayout {
    val panels = MusicRect(20f, 334f, 226f, 363f).segments(3)
    val tabs = MusicRect(251f, 18f, 565f, 47f).segments(4)
    val close = MusicRect(592f, 18f, 620f, 46f)
    val search = MusicRect(251f, 59f, 542f, 88f)
    val submit = MusicRect(550f, 59f, 620f, 88f)
    val listBack = MusicRect(251f, 59f, 308f, 88f)
    val list = MusicRect(251f, 98f, 620f, 348f)
    val rows = List(10) {
        val y = list.top + it * 25f
        MusicRect(list.left, y, list.right, y + 24f)
    }
    val listModes = List(10) {
        val row = rows[it]
        MusicRect(487f, row.top + 4f, 567f, row.bottom - 3f)
    }
    val listPlay = rows.map { row -> MusicRect(445f, row.top + 2f, 484f, row.bottom - 2f) }

    val picker = MusicRect(378f, 62f, 620f, 350f)
    val pickerClose = MusicRect(593f, 66f, 614f, 87f)
    val pickerRows = List(9) {
        val y = 96f + it * 25f
        MusicRect(389f, y, 611f, y + 23f)
    }
    val pickerNew = MusicRect(389f, 323f, 611f, 346f)

    val login = MusicRect(24f, 57f, 222f, 83f).segments(3)
    val cookie = MusicRect(24f, 111f, 222f, 137f)
    val verify = MusicRect(24f, 150f, 117f, 175f)
    val accountBack = MusicRect(154f, 19f, 222f, 46f)
    val addAccount = MusicRect(24f, 57f, 119f, 83f)
    val guestAccount = MusicRect(127f, 57f, 222f, 83f)
    val accountList = MusicRect(24f, 91f, 222f, 246f)
    val accountRows = List(5) {
        val y = accountList.top + 31f * it
        MusicRect(accountList.left, y, accountList.right, y + 28f)
    }
    val importLegacy = MusicRect(24f, 251f, 148f, 277f)
    val discardLegacy = MusicRect(156f, 251f, 222f, 277f)
    val confirmAccountRemoval = MusicRect(24f, 276f, 119f, 302f)
    val cancelAccountRemoval = MusicRect(127f, 276f, 222f, 302f)
    val phone = cookie
    val password = MusicRect(24f, 159f, 222f, 185f)
    val code = MusicRect(24f, 207f, 132f, 233f)
    val send = MusicRect(138f, 207f, 222f, 233f)
    val logIn = MusicRect(24f, 246f, 222f, 272f)
    val refresh = MusicRect(73f, 263f, 173f, 287f)

    val lyricsVisibility = MusicRect(24f, 53f, 222f, 78f).segments(3)
    val karaoke = MusicRect(24f, 82f, 116f, 106f)
    val glow = MusicRect(120f, 82f, 222f, 106f)
    val sides = MusicRect(24f, 112f, 222f, 136f).segments(3)
    val distance = MusicRect(120f, 142f, 218f, 162f)
    val offset = MusicRect(120f, 168f, 218f, 188f)
    val hudScale = MusicRect(120f, 194f, 218f, 214f)
    val hudOpacity = MusicRect(120f, 220f, 218f, 240f)
    val hudX = MusicRect(120f, 246f, 218f, 266f)
    val hudY = MusicRect(120f, 272f, 218f, 292f)
    val font = MusicRect(24f, 300f, 119f, 325f)
    val lyricPlacement = MusicRect(123f, 300f, 222f, 325f)
    val lyricHudPosition = MusicRect(125f, 19f, 222f, 46f)

    val seek = MusicRect(67f, 387f, 573f, 405f)
    val mode = MusicRect(24f, 425f, 124f, 453f)
    val previous = MusicRect(247f, 421f, 283f, 457f)
    val toggle = MusicRect(298f, 417f, 342f, 461f)
    val next = MusicRect(357f, 421f, 393f, 457f)
    val volume = MusicRect(496f, 428f, 581f, 450f)
}

/** A page always derives its bounds from the current list, even if the queue shrank between frames. */
internal class MusicPage(private val size: Int, scroll: Int, private val rows: List<MusicRect> = MusicWindowLayout.rows) {
    val first = scroll.coerceIn(0, (size - rows.size).coerceAtLeast(0))
    val end = min(first + rows.size, size)

    fun indexAt(point: Pair<Float, Float>): Int? {
        val slot = rows.indexOfFirst { point in it }
        return if (slot < 0 || first + slot >= end) null else first + slot
    }

    /** The visible slot, 0-based from the top of the list. */
    fun slotAt(point: Pair<Float, Float>): Int? =
        rows.indexOfFirst { point in it }.takeIf { it >= 0 && first + it < end }
}

internal val MusicSnapshot.playerDuration: Long
    get() = when {
        track == null -> 0
        playback.status == PlaybackStatus.IDLE -> track.durationMillis
        playback.durationMillis > 0L -> playback.durationMillis
        else -> track.durationMillis
    }.coerceAtLeast(0L)

/** A stream seek restarts decoding. Preview locally, then submit once on release, only for the original track. */
internal class MusicSeek private constructor(
    private val trackId: Long,
    private val index: Int,
    private val duration: Long,
) {
    private var target = 0L

    fun dragTo(x: Float) {
        target = (MusicWindowLayout.seek.fraction(x) * duration).toLong()
            .coerceAtMost((duration - 1000L).coerceAtLeast(0L))
    }

    fun targetFor(snapshot: MusicSnapshot): Long? = target.takeIf {
        snapshot.track?.id == trackId && snapshot.queueIndex == index && active(snapshot)
    }

    companion object {
        private fun active(snapshot: MusicSnapshot) = snapshot.playback.status == PlaybackStatus.PLAYING ||
            snapshot.playback.status == PlaybackStatus.PAUSED

        fun start(snapshot: MusicSnapshot, x: Float): MusicSeek? {
            val track = snapshot.track ?: return null
            if (!active(snapshot) || snapshot.playerDuration <= 0L) return null
            return MusicSeek(track.id, snapshot.queueIndex, snapshot.playerDuration).apply { dragTo(x) }
        }
    }
}
