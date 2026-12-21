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

import net.minecraft.world.phys.Vec3
import org.joml.Quaternionf
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

internal data class LyricPoint(val center: Vec3, val distance: Float, val rotation: Quaternionf? = null)

/** Coordinates are fractions of the two visible half-extents at a given depth. */
internal class LyricView(
    val eye: Vec3, val forward: Vec3, val right: Vec3, private val up: Vec3,
    val tangent: Double, aspect: Double, val rotation: Quaternionf? = null,
) {
    val halfWidth = tangent * aspect
    val size = minOf(1.0, tangent / 0.7, halfWidth / 0.9)

    /** Normalized screen coordinates (positive Y points up) plus signed camera depth. */
    fun project(center: Vec3): Vec3 {
        val offset = center.subtract(eye)
        val depth = offset.dot(forward)
        val divisor = depth.coerceAtLeast(0.001)
        return Vec3(offset.dot(right) / (divisor * halfWidth), offset.dot(up) / (divisor * tangent), depth)
    }

    fun point(x: Double, y: Double, depth: Double): LyricPoint {
        val center = eye.add(forward.scale(depth)).add(right.scale(depth * halfWidth * x))
            .add(up.scale(depth * tangent * y))
        return LyricPoint(center, (depth * size).toFloat(), rotation)
    }

    fun pick(
        distance: Double, side: Int, random: Random,
        allowed: (Double, Double) -> Boolean = { _, _ -> true }, visible: (Vec3) -> Boolean,
    ): LyricPoint? {
        // Reserve both screen edges for HUDs, including the full half-width of a long line.
        val maxX = minOf(0.48, 0.66 - size * 0.4 / halfWidth)
        repeat(20) { attempt ->
            // Try the requested range first. Narrow indoor spaces may only have room closer to the viewer.
            val range = when (attempt / 4) {
                0 -> distance
                1 -> distance * 0.75
                2 -> distance * 0.5
                3 -> minOf(distance * 0.45, 1.6)
                else -> 0.8
            }
            val depth = range * random.nextDouble(0.84, 1.0)
            val sign = if (side == 0) (if (random.nextBoolean()) 1 else -1) else side
            val x = sign * random.nextDouble(0.15, maxX)
            val y = if (random.nextInt(5) == 0) random.nextDouble(-0.22, -0.16) else random.nextDouble(0.16, 0.64)
            if (!allowed(x, y)) return@repeat
            val candidate = point(x, y, depth)
            val center = candidate.center
            val edge = right.scale(depth * size * 0.4)
            if (visible(center) && visible(center.add(edge)) && visible(center.subtract(edge))) {
                return candidate
            }
        }
        return null
    }
}

internal class FloatingLyric(
    val index: Int,
    val line: LyricLine,
    var point: LyricPoint,
    val endAt: Long,
    val expiresAt: Long,
) {
    val layout by lazy(LazyThreadSafetyMode.NONE) { WorldLyricsLayout(line, null) }
    var opacity = 1f
    var brightness = 1f
    var preferred: Vec3? = null
    var nextVisibilityCheck = 0L
    var obstructed = false
    var movedAt: Long? = null
}

/**
 * Keeps every line that is singing or has just finished.
 *
 * Lifetimes follow the audio position instead of wall time, so pausing freezes both the line and its tail. A finished
 * line lingers for two seconds; a new line can enter while the previous one is still there. During the final half
 * second the line receives two brightness pulses, never an opacity blink.
 */
internal class FloatingLyrics {
    private var source: LyricTimeline? = null
    private var lastPosition = -1L
    private val live = ArrayList<FloatingLyric>()

    fun clear() {
        live.clear()
        source = null
        lastPosition = -1L
    }

    fun update(
        timeline: LyricTimeline,
        position: Long,
        trackEndMillis: Long? = null,
        lingerMillis: Long = LINGER_MILLIS,
        place: (List<FloatingLyric>) -> LyricPoint?,
    ): List<FloatingLyric> {
        if (source !== timeline || position < lastPosition || position - lastPosition > 2000L) clear()
        source = timeline
        lastPosition = position

        live.removeAll { position >= it.expiresAt }

        for (index in timeline.lines.indices) {
            val line = timeline.lines[index]
            if (line.text.isBlank() || position < line.timeMillis || live.any { it.index == index }) continue

            val lineEnd = lineEndMillis(timeline, index, trackEndMillis)
            val expiresAt = lineEnd + lingerMillis
            if (position < expiresAt) {
                place(live)?.let {
                    live += FloatingLyric(index, line, it, lineEnd, expiresAt)
                }
            }
        }

        for (entry in live) {
            entry.opacity = 1f
            entry.brightness = tailBrightness(position, entry.endAt, entry.expiresAt)
        }
        return live
    }

    private fun lineEndMillis(timeline: LyricTimeline, index: Int, trackEndMillis: Long?): Long {
        val line = timeline.lines[index]
        val explicitEnd = line.durationMillis?.let { line.timeMillis + it.coerceAtLeast(0L) }
        val wordEnd = line.words?.maxOfOrNull { it.timeMillis + it.durationMillis.coerceAtLeast(0L) }
        val nextStart = timeline.lines.getOrNull(index + 1)?.timeMillis
        val trackEnd = trackEndMillis?.takeIf { it > line.timeMillis }

        return maxOfNotNull(explicitEnd, wordEnd) ?: nextStart ?: trackEnd ?: (line.timeMillis + DEFAULT_PLAIN_LINE_MILLIS)
    }

    private fun tailBrightness(position: Long, lineEnd: Long, expires: Long): Float {
        val pulseStart = maxOf(lineEnd, expires - PULSE_WINDOW_MILLIS)
        if (position < pulseStart || position >= expires) return 1f

        val progress = (position - pulseStart).toDouble() / (expires - pulseStart)
        val wave = sin(progress * 2.0 * PI)
        return 1f + PULSE_BRIGHTNESS * (wave * wave).toFloat()
    }

    private fun maxOfNotNull(vararg values: Long?): Long? =
        values.filterNotNull().maxOrNull()

    private companion object {
        const val LINGER_MILLIS = 2000L
        const val PULSE_WINDOW_MILLIS = 500L
        const val PULSE_BRIGHTNESS = 0.55f
        const val DEFAULT_PLAIN_LINE_MILLIS = 4000L
    }
}

internal fun lyricWorldScale(setting: Float, distance: Float, height: Float, width: Float): Float =
    minOf(setting * 3.4f * distance / height.coerceAtLeast(1f), distance * 0.8f / width.coerceAtLeast(1f))

object WorldLyricsPlacement {
    fun resolve(
        followPlayer: Boolean,
        eyePosition: Vec3,
        lookDirection: Vec3,
        fixedPosition: Vec3,
        distance: Double,
        verticalOffset: Double,
        sideSign: Float = 0f,
    ): Vec3 {
        if (!followPlayer) return fixedPosition
        val forward = lookDirection.normalize()
        val anchor = eyePosition.add(forward.scale(distance)).add(0.0, verticalOffset, 0.0)
        if (sideSign == 0f) return anchor

        // The lateral axis is the view's own right vector, flattened onto the ground plane: sliding along it keeps the
        // hologram at the requested distance from the player instead of pushing it further away when they look up.
        val right = Vec3(-forward.z, 0.0, forward.x).let { if (it.lengthSqr() < 1.0E-6) Vec3.ZERO else it.normalize() }
        return anchor.add(right.scale(distance * SIDE_FRACTION * sideSign))
    }

    /** How far off the view axis a side placement sits, as a fraction of the distance. */
    private const val SIDE_FRACTION = 0.55
}
