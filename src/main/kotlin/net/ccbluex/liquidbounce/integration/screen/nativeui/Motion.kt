/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.integration.screen.nativeui

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The motion language of the interface, in one place.
 *
 * Every curve here is a pure function of elapsed time, never of a frame count, so a control settles at the same
 * speed at 30 and at 300 frames per second. Durations are short on purpose: a system interface answers immediately
 * and then finishes, and anything the eye can watch arrive is already too slow for a menu opened every session.
 */
internal object Motion {

    /** A control reacts within this long. */
    const val INSTANT = 90f

    /** A surface appearing or disappearing. */
    const val SURFACE = 220f

    /** A surface carried to a new place by the pointer. */
    const val TRAVEL = 300f

    /** A layout that reflows. */
    const val LAYOUT = 260f

    /** Damped progress `0..1` for [elapsedMillis] out of [durationMillis]. */
    fun progress(elapsedMillis: Float, durationMillis: Float): Float =
        (elapsedMillis / durationMillis.coerceAtLeast(1f)).coerceIn(0f, 1f)

    /** Decelerating curve: quick off the mark, easing to rest. For anything that arrives. */
    fun easeOut(t: Float): Float {
        val u = 1f - t.coerceIn(0f, 1f)
        return 1f - u * u * u * u
    }

    /** Symmetric curve for motion that starts and stops, such as a selection sliding between segments. */
    fun easeInOut(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return if (x < 0.5f) 8f * x * x * x * x else 1f - (-2f * x + 2f).let { it * it * it * it } / 2f
    }

    /**
     * Step response of an under-damped spring, `0..1` with a small overshoot near the end.
     *
     * The overshoot is what gives a control its weight on touch: it arrives, settles back past its target, and stops.
     * [damping] `1` is critical (no overshoot), lower values ring more.
     */
    fun spring(t: Float, damping: Float = 0.72f): Float {
        val x = t.coerceIn(0f, 1f)
        if (x >= 1f) return 1f
        val natural = NATURAL_FREQUENCY
        val d = damping.coerceIn(0.2f, 1f)
        val decay = exp(-d * natural * x)
        if (d >= 1f) return 1f - decay * (1f + natural * x)
        val damped = natural * sqrt(1f - d * d)
        return 1f - decay * (cos(damped * x) + d * natural / damped * sin(damped * x))
    }

    /** A short compression of a control that is being pressed; `1` at rest. */
    fun press(pressed: Boolean): Float = if (pressed) 0.965f else 1f

    /**
     * Frame-rate independent approach toward [target], for highlights and hover states.
     *
     * @param rate how quickly the gap closes; larger is snappier.
     */
    fun approach(current: Float, target: Float, deltaSeconds: Float, rate: Float = 14f): Float {
        val step = (1f - exp(-rate * deltaSeconds.coerceIn(0f, 0.1f))).coerceIn(0f, 1f)
        return current + (target - current) * step
    }

    /** Angular frequency shared by every spring in the interface, in units of one full transition. */
    private const val NATURAL_FREQUENCY = 9.2f
}

/** The entrance of a floating world control, so it can be drawn consistently while still arriving. */
internal fun appearCurve(appear: Float): Float = Motion.spring(appear, damping = 0.68f)
