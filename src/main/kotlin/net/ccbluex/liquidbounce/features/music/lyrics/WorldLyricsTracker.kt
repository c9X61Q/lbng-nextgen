/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.music.lyrics

import net.ccbluex.liquidbounce.config.types.list.Tagged
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.exp
import kotlin.random.Random

internal enum class LyricPlacement(override val tag: String) : Tagged {
    FIXED("Fixed"), DYNAMIC("Dynamic"), FOLLOW("Follow")
}

internal data class LyricTracking(
    val placement: LyricPlacement = LyricPlacement.DYNAMIC,
    val distance: Double = 7.5,
    val side: Int = 0,
    val speed: Double = 0.65,
    val inertia: Double = 0.35,
    val margin: Double = 0.15,
    val predict: Boolean = true,
    val faceCamera: Boolean = true,
    val release: Boolean = true,
    val lingerMillis: Long = 2000,
    val avoidCrosshair: Boolean = true,
    val scale: Float = 0.025f,
)

internal class WorldLyricsTracker(private val random: Random = Random.Default) {
    private val lyrics = FloatingLyrics()
    private var previous: LyricView? = null
    private var lastFrame = 0L

    fun clear() {
        lyrics.clear()
        previous = null
    }

    fun update(
        timeline: LyricTimeline, position: Long, trackEnd: Long?, view: LyricView, settings: LyricTracking,
        now: Long, overlapsHud: (Double, Double, Double, Double) -> Boolean = { _, _, _, _ -> false },
        visible: (Vec3) -> Boolean,
    ): List<FloatingLyric> {
        val before = previous ?: view
        val dt = ((now - lastFrame) * 1e-9).coerceIn(0.001, 0.1)
        previous = view
        lastFrame = now
        val frame = Frame(view, before, dt, settings, now, overlapsHud, visible, random)
        val live = lyrics.update(timeline, position, trackEnd, settings.lingerMillis) { frame.pick(it) }
        for (cue in live) {
            if (settings.placement != LyricPlacement.FIXED && (!settings.release || position < cue.endAt)) {
                frame.track(cue, live)
            }
            cue.movedAt?.let { start ->
                val fade = ((now - start) / 100_000_000f).coerceIn(0f, 1f)
                cue.opacity = 0.35f + 0.65f * fade
                if (fade >= 1f) cue.movedAt = null
            }
        }
        return live
    }

    private class Frame(
        val view: LyricView, val before: LyricView, val dt: Double, val config: LyricTracking,
        val now: Long, val overlapsHud: (Double, Double, Double, Double) -> Boolean,
        val visible: (Vec3) -> Boolean, val random: Random,
    ) {
        // Use the same maximum glyph extents as lyricWorldScale, including narrow FOVs.
        val halfLine = 0.4 * view.size / view.halfWidth
        val halfHeight = 1.7 * config.scale * view.size / view.tangent
        val maxX = 1.0 - config.margin - halfLine
        val maxY = 1.0 - config.margin - halfHeight
        val minY = if (config.avoidCrosshair) 0.09 + halfHeight else 0.0

        fun pick(
            live: List<FloatingLyric>, replacing: FloatingLyric? = null, allowFallback: Boolean = true,
        ): LyricPoint? {
            fun allowed(x: Double, y: Double) = abs(x) <= maxX && abs(y) in minY..maxY &&
                !overlapsHud(x, y, halfLine, halfHeight) && live.none { other ->
                    if (other === replacing) return@none false
                    val p = view.project(other.point.center)
                    p.z > 0 && abs(p.y - y) < halfHeight * 2 + 0.03 && abs(p.x - x) < halfLine * 2
                }
            // Crowded scenes may have no fully clear rectangle. Prefer a readable line over losing the cue.
            val selected = view.pick(config.distance, config.side, random, ::allowed, visible)
            if (selected != null || !allowFallback) return selected
            return view.pick(config.distance, config.side, random, visible = visible)
        }

        fun track(cue: FloatingLyric, live: List<FloatingLyric>) {
            val current = view.project(cue.point.center)
            val home = cue.preferred
            if (home == null) {
                cue.preferred = current
                cue.nextVisibilityCheck = now + CHECK_INTERVAL
                return
            }
            // A discontinuous turn must never sweep the line across the crosshair.
            if (current.z < home.z * 0.3 || abs(current.x) > 1 + halfLine || abs(current.y) > 1 + halfHeight) {
                relocate(cue, live)
                return
            }
            val next = follow(current, home, cue.point)
            if (next != current) {
                val moved = view.point(next.x, next.y, next.z)
                cue.point = if (config.faceCamera) moved else moved.copy(rotation = cue.point.rotation)
            } else if (config.faceCamera && cue.point.rotation != view.rotation) {
                cue.point = cue.point.copy(rotation = view.rotation)
            }
            if (now < cue.nextVisibilityCheck) return
            cue.nextVisibilityCheck = now + CHECK_INTERVAL
            val edge = view.right.scale(cue.point.distance * 0.4)
            val center = cue.point.center
            val behindWall = !visible(center) || !visible(center.add(edge)) || !visible(center.subtract(edge))
            val blocked = behindWall || overlapsHud(next.x, next.y, halfLine, halfHeight)
            if (blocked && cue.obstructed) relocate(cue, live, behindWall) else cue.obstructed = blocked
        }

        private fun relocate(cue: FloatingLyric, live: List<FloatingLyric>, allowFallback: Boolean = true) {
            val replacement = pick(live, cue, allowFallback) ?: return
            cue.point = replacement
            cue.preferred = view.project(replacement.center)
            cue.movedAt = now
            cue.obstructed = false
            cue.nextVisibilityCheck = now + CHECK_INTERVAL
        }

        private fun follow(current: Vec3, home: Vec3, point: LyricPoint): Vec3 {
            val old = before.project(point.center)
            // Project the camera's recent motion 180 ms ahead. Only use the forecast to start
            // following earlier, never to fling the text past its destination when motion stops.
            val shift = current.subtract(old)
            val forecast = if (config.predict) current.add(shift.scale(0.18 / dt)) else current
            val rapid = view.eye.distanceTo(before.eye) > dt * 4.0 ||
                view.forward.distanceTo(before.forward) > dt * 1.4
            val atRisk = abs(forecast.x) > maxX || abs(forecast.y) > maxY ||
                forecast.y * home.y < minY * abs(home.y) || forecast.z !in home.z * 0.75..home.z * 1.3
            val outside = abs(current.x) > maxX || abs(current.y) > maxY ||
                current.y * home.y < minY * abs(home.y) || current.z !in home.z * 0.75..home.z * 1.3
            if (config.placement == LyricPlacement.DYNAMIC && !rapid && !atRisk && !outside) return current

            val blend = 1.0 - exp(-dt * (4.0 + 18.0 * config.speed))
            val carried = current.lerp(old, 1.0 - config.inertia)
            val target = carried.lerp(home, blend)
            val y = if (home.y > 0) target.y.coerceIn(minY, maxY) else target.y.coerceIn(-maxY, -minY)
            return Vec3(target.x.coerceIn(-maxX, maxX), y, target.z.coerceIn(home.z * 0.75, home.z * 1.3))
        }
    }

    private companion object {
        const val CHECK_INTERVAL = 100_000_000L
    }
}
