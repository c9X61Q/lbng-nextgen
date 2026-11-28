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
package net.ccbluex.liquidbounce.features.hud.live2d

import com.google.gson.JsonArray
import com.google.gson.JsonObject

/**
 * A Cubism motion (`.motion3.json`): a set of parameter curves over time.
 *
 * The mascot's own motions are the lightning flash and the wave. They are authored animations, not reactions, which is
 * why they are played on demand - the desktop original binds them to shortcuts, and so does this pet.
 *
 * Curves are stored as the file's own segment list and evaluated the way the reference runtime does: a point at t = 0,
 * then runs of linear, Bézier, stepped or inverse-stepped segments. A Bézier whose time axis is not restricted needs
 * its parameter solved from the time, because the curve is parameterised by an implicit t rather than by the axis
 * value; that solve is what makes the ease match the animation the artist drew.
 */
internal class Live2DMotion(
    val name: String,
    val duration: Float,
    val loop: Boolean,
    val sound: String?,
    private val curves: List<Curve>,
) {

    /** One parameter's animation: the target it drives and the raw segment list from the file. */
    class Curve(val target: String, val id: String, val segments: FloatArray, val restricted: Boolean)

    /**
     * The parameters this clip writes, in file order.
     *
     * A hold (the reference runtime's `*_lock` group) uses this to know what it has to put back when it is released:
     * only the parameters it actually posed, because the rest of the model is free to keep whatever the player's keys
     * and the look have put there.
     */
    fun drivenParameters(): List<String> = curves.filter { it.target == "Parameter" }.map { it.id }.distinct()

    /**
     * Writes the motion's value at [time] into every parameter it animates.
     *
     * A motion sets values rather than adding them, so it is applied before the pet's own inputs: the pet's head turn
     * and paw presses then layer on top of whatever the animation posed.
     */
    fun apply(instance: Moc3Instance, time: Float) {
        val at = if (loop && duration > 0f) time % duration else time.coerceIn(0f, duration)
        for (curve in curves) {
            val value = evaluate(curve, at)
            when (curve.target) {
                "Parameter" -> instance.setParameter(curve.id, value)
                "PartOpacity" -> instance.setPartOpacity(curve.id, value)
            }
        }
    }

    /**
     * Whether [time] is past the end of the motion.
     *
     * The mascot's two animations both declare `Loop: true` in their files, but neither is something the pet should
     * do forever: the authoring tool writes `Loop` on every clip it exports, and the desktop original still stops
     * them. Playing them on a loop is what left the lightning flash permanently lit - the flash is a one-shot effect
     * that ends back on its neutral key, so replaying it forever means it never turns off. A clip is therefore played
     * once and dropped at its end; only a motion the caller explicitly asks to repeat would loop.
     */
    fun isFinished(time: Float): Boolean = duration > 0f && time >= duration

    // A Cubism segment walker: each branch is one segment type the format defines, and the loop advances through the
    // file's own segment list. Splitting it would mean re-deriving `previousTime`/`index` across calls.
    @Suppress("CognitiveComplexMethod", "ReturnCount")
    private fun evaluate(curve: Curve, time: Float): Float {
        val segments = curve.segments
        if (segments.size < 2) return 0f

        var index = 2
        var previousTime = segments[0]
        var previousValue = segments[1]
        if (time <= previousTime) return previousValue

        while (index < segments.size) {
            val type = segments[index].toInt()
            when (type) {
                // Linear.
                0 -> {
                    val nextTime = segments[index + 1]
                    val nextValue = segments[index + 2]
                    if (time < nextTime) return lerp(previousValue, nextValue, ratio(previousTime, nextTime, time))
                    previousTime = nextTime
                    previousValue = nextValue
                    index += 3
                }
                // Bezier: two control points and an end point.
                1 -> {
                    val c1Time = segments[index + 1]
                    val c1Value = segments[index + 2]
                    val c2Time = segments[index + 3]
                    val c2Value = segments[index + 4]
                    val nextTime = segments[index + 5]
                    val nextValue = segments[index + 6]
                    if (time < nextTime) {
                        val t = if (curve.restricted) {
                            ratio(previousTime, nextTime, time)
                        } else {
                            solveBezierTime(previousTime, c1Time, c2Time, nextTime, time)
                        }
                        return bezier(
                            previousValue, c1Value, c2Value, nextValue, t,
                        )
                    }
                    previousTime = nextTime
                    previousValue = nextValue
                    index += 7
                }
                // Stepped: the value holds until the next point.
                2 -> {
                    val nextTime = segments[index + 1]
                    if (time < nextTime) return previousValue
                    previousTime = nextTime
                    previousValue = segments[index + 2]
                    index += 3
                }
                // Inverse stepped: the value jumps immediately.
                3 -> {
                    val nextTime = segments[index + 1]
                    val nextValue = segments[index + 2]
                    if (time < nextTime) return nextValue
                    previousTime = nextTime
                    previousValue = nextValue
                    index += 3
                }
                else -> return previousValue
            }
        }
        return previousValue
    }

    private fun ratio(from: Float, to: Float, time: Float): Float {
        if (to <= from) return 0f
        return ((time - from) / (to - from)).coerceIn(0f, 1f)
    }

    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    /** A cubic Bézier on its value axis, at parameter [t]. */
    private fun bezier(p0: Float, p1: Float, p2: Float, p3: Float, t: Float): Float {
        val inverse = 1f - t
        return inverse * inverse * inverse * p0 +
            3f * inverse * inverse * t * p1 +
            3f * inverse * t * t * p2 +
            t * t * t * p3
    }

    /**
     * The parameter t at which a Bézier's time axis reaches [time].
     *
     * The reference runtime solves this in closed form (Cardano); bisection converges to the same root and cannot
     * fail on a degenerate control polygon, which an artist can produce with two coincident control points.
     */
    private fun solveBezierTime(
        p0: Float,
        p1: Float,
        p2: Float,
        p3: Float,
        time: Float,
    ): Float {
        if (time <= p0) return 0f
        if (time >= p3) return 1f
        var low = 0f
        var high = 1f
        repeat(24) {
            val middle = (low + high) * 0.5f
            val value = bezier(p0, p1, p2, p3, middle)
            if (value < time) low = middle else high = middle
        }
        return (low + high) * 0.5f
    }

    companion object {

        /** Reads a `.motion3.json`. Returns `null` for a file this parser cannot use. */
        @JvmStatic
        // Validation of each curve in a file written by a third-party authoring tool: every `?: continue` is one
        // field the format allows to be missing.
        @Suppress("LoopWithTooManyJumpStatements")
        fun parse(name: String, json: JsonObject, sound: String? = null): Live2DMotion? {
            val meta = json.getAsJsonObject("Meta") ?: return null
            val duration = meta.get("Duration")?.asFloat ?: return null
            val loop = meta.get("Loop")?.asBoolean ?: false
            val restricted = meta.get("AreBeziersRestricted")?.asBoolean ?: true
            val curves = json.getAsJsonArray("Curves") ?: return null

            val parsed = ArrayList<Curve>(curves.size())
            for (element in curves) {
                val curve = element.asJsonObject
                val target = curve.get("Target")?.asString ?: continue
                val id = curve.get("Id")?.asString ?: continue
                val segments = toFloats(curve.getAsJsonArray("Segments") ?: continue) ?: continue
                if (segments.size < 2) continue
                parsed.add(Curve(target, id, segments, restricted))
            }
            if (parsed.isEmpty()) return null
            return Live2DMotion(name, duration, loop, sound, parsed)
        }

        private fun toFloats(array: JsonArray): FloatArray? = runCatching {
            FloatArray(array.size()) { array.get(it).asFloat }
        }.getOrNull()
    }
}

/**
 * A Cubism expression (`.exp3.json`): a set of parameter targets applied with a blend mode.
 *
 * The bundled mascots ship two joke faces - one for a thumbs-up, one for a heavenly ascension - which the desktop
 * original offers as shortcuts. They are applied multiplicatively or additively over the live pose, and fade in.
 */
internal class Live2DExpression(
    val name: String,
    val fadeIn: Float,
    private val parameters: List<Target>,
) {

    class Target(val id: String, val value: Float, val blend: String)

    /**
     * Applies the expression with [weight] in `0..1`, the fade the reference runtime gives an expression as it starts.
     */
    fun apply(instance: Moc3Instance, weight: Float) {
        if (weight <= 0f) return
        for (target in parameters) {
            val index = instance.model.parameterIndex(target.id)
            if (index < 0) continue
            val current = instance.parameter(index)
            val blended = when (target.blend) {
                "Multiply" -> current * target.value
                "Overwrite" -> target.value
                else -> current + target.value
            }
            instance.setParameter(index, current + (blended - current) * weight)
        }
    }

    companion object {
        @JvmStatic
        fun parse(name: String, json: JsonObject): Live2DExpression? {
            val fadeIn = json.get("FadeInTime")?.asFloat ?: 1f
            val parameters = json.getAsJsonArray("Parameters") ?: return null
            val targets = parameters.mapNotNull { element ->
                val entry = element.asJsonObject
                val id = entry.get("Id")?.asString ?: return@mapNotNull null
                val value = entry.get("Value")?.asFloat ?: return@mapNotNull null
                val blend = entry.get("Blend")?.asString ?: "Add"
                Target(id, value, blend)
            }
            return Live2DExpression(name, fadeIn, targets)
        }
    }
}
