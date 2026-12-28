/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.flightmodel

import net.ccbluex.liquidbounce.utils.client.logger
import net.minecraft.world.phys.Vec3
import java.io.IOException
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

/** Evaluates the bundled 26.3 flight models. The caller still checks world collisions. */
object AutoMaceFlightModels {
    private const val RESOURCE_PATH = "/assets/liquidbounce/flight_models"
    const val GLIDE_PITCH = -45f
    const val GLIDE_TICKS = 4

    private val intercept = ThreadLocal.withInitial { load("intercept", 8, 1) }
    private val glide = ThreadLocal.withInitial { load("glide", 3, 6) }
    private val lunge = ThreadLocal.withInitial { load("lunge", 9, 9) }

    /** Returns learned hit probability with a geometric fallback outside the training range. */
    @JvmStatic
    fun interceptionChance(start: Vec3, step: Vec3, half: Double, spread: Double, prior: Double): Double {
        val evaluation = intercept.get() ?: return prior
        // The hitbox is cubic. Reflect negative motion and order the axes by segment length.
        val input = evaluation.input
        input[0] = reflected(start.x, step.x, half)
        input[1] = reflected(start.y, step.y, half)
        input[2] = reflected(start.z, step.z, half)
        input[3] = abs(step.x / half).toFloat()
        input[4] = abs(step.y / half).toFloat()
        input[5] = abs(step.z / half).toFloat()
        swapAxesIfNeeded(input, 0, 1)
        swapAxesIfNeeded(input, 1, 2)
        swapAxesIfNeeded(input, 0, 1)
        input[6] = (spread / half).toFloat()
        input[7] = prior.toFloat()
        if (input.any { !it.isFinite() } || input[3] > 5.5f || input[6] !in 0.05f..2.8f) return prior
        val logit = evaluation.evaluate()[0]
        return if (logit.isFinite()) 1.0 / (1.0 + exp(-logit.toDouble())) else prior
    }

    data class GlideForecast(val displacement: Vec3, val velocity: Vec3)

    /** Four unobstructed ticks at [GLIDE_PITCH] with normal gravity. */
    @JvmStatic
    fun glideForecast(velocity: Vec3, yaw: Float): GlideForecast? {
        val evaluation = glide.get() ?: return null
        val forward = Vec3.directionFromRotation(0f, yaw)
        val right = Vec3(forward.z, 0.0, -forward.x)
        val input = evaluation.input
        input[0] = velocity.dot(right).toFloat()
        input[1] = velocity.y.toFloat()
        input[2] = velocity.dot(forward).toFloat()
        if (input[0] !in -1.5f..1.5f || input[1] !in -1.35f..0.7f || input[2] !in -0.85f..2.4f) return null
        val correction = evaluation.evaluate()
        if (correction.any { !it.isFinite() }) return null
        val displacement = velocity.scale(GLIDE_TICKS.toDouble()).add(toWorld(correction, 0, right, forward))
        val endVelocity = velocity.add(toWorld(correction, 3, right, forward))
        return GlideForecast(displacement, endVelocity)
    }

    @JvmStatic
    fun geometricGlide(velocity: Vec3, yaw: Float): GlideForecast {
        val forward = Vec3.directionFromRotation(0f, yaw)
        val right = Vec3(forward.z, 0.0, -forward.x)
        val pitch = Math.toRadians(-GLIDE_PITCH.toDouble())
        val lift = cos(pitch) * cos(pitch)
        val thrust = sin(pitch) * .04
        var sideways = velocity.dot(right)
        var vertical = velocity.y
        var longitudinal = velocity.dot(forward)
        var displacement = Vec3.ZERO
        repeat(GLIDE_TICKS) {
            val speed = Math.hypot(sideways, longitudinal)
            vertical += .08 * (-1 + .75 * lift)
            val convert = maxOf(-vertical, 0.0) * .1 * lift
            vertical += convert + speed * thrust * 3.2
            longitudinal += convert - speed * thrust
            sideways *= .9
            longitudinal += (speed - longitudinal) * .1
            sideways *= .99f
            vertical *= .98f
            longitudinal *= .99f
            displacement = displacement.add(right.scale(sideways)).add(0.0, vertical, 0.0)
                .add(forward.scale(longitudinal))
        }
        return GlideForecast(displacement, right.scale(sideways).add(0.0, vertical, 0.0).add(forward.scale(longitudinal)))
    }

    /** Four ticks of Lunge in air above a clear floor, with the model's correction to the geometric path. */
    @JvmStatic
    fun lungeDisplacement(velocity: Vec3, yaw: Float, pitch: Float, level: Int, height: Double): Vec3? {
        if (height < 0.35 || level !in 1..3 || pitch !in -28f..79f || velocity.y !in -0.55..0.75) return null
        val evaluation = lunge.get() ?: return null
        val forward = Vec3.directionFromRotation(0f, yaw)
        val right = Vec3(forward.z, 0.0, -forward.x)
        val sideways = velocity.dot(right)
        val longitudinal = velocity.dot(forward)
        if (sideways !in -0.36..0.36 || longitudinal !in -0.36..0.36) return null
        val angle = Math.toRadians(pitch.toDouble())
        val input = evaluation.input
        input[0] = level.toFloat()
        input[1] = sin(angle).toFloat()
        input[2] = cos(angle).toFloat()
        input[3] = sideways.toFloat()
        input[4] = velocity.y.toFloat()
        input[5] = longitudinal.toFloat()
        input[6] = minOf(height, 6.0).toFloat()
        input[7] = 0f
        input[8] = 16f
        val correction = evaluation.evaluate()
        if (correction.any { !it.isFinite() }) return null

        val travel = 1 + .91 + .91 * .91 + .91 * .91 * .91
        var vy = velocity.y
        var rise = 0.0
        repeat(4) {
            rise += vy
            vy = (vy - .08) * .98
        }
        return right.scale(sideways * travel).add(0.0, rise, 0.0)
            .add(forward.scale((longitudinal + .458 * level * cos(angle)) * travel))
            .add(toWorld(correction, 0, right, forward))
    }

    private fun reflected(position: Double, step: Double, half: Double): Float =
        ((if (step < 0) -position else position) / half).toFloat()

    private fun swapAxesIfNeeded(input: FloatArray, a: Int, b: Int) {
        if (input[a + 3] >= input[b + 3]) return
        val start = input[a]
        val step = input[a + 3]
        input[a] = input[b]
        input[a + 3] = input[b + 3]
        input[b] = start
        input[b + 3] = step
    }

    private fun toWorld(values: FloatArray, offset: Int, right: Vec3, forward: Vec3): Vec3 =
        right.scale(values[offset].toDouble()).add(0.0, values[offset + 1].toDouble(), 0.0)
            .add(forward.scale(values[offset + 2].toDouble()))

    private fun load(name: String, inputSize: Int, outputSize: Int): Evaluation? {
        return try {
            val resource = AutoMaceFlightModels::class.java.getResourceAsStream("$RESOURCE_PATH/$name.lbf")
                ?: throw IOException("Missing AutoMace model $name")
            val model = FlightPredictor.load(resource)
            require(model.inputSize == inputSize && model.outputSize == outputSize) { "Wrong model shape" }
            Evaluation(model)
        } catch (error: IOException) {
            logger.warn("Unable to load AutoMace model {}", name, error)
            null
        } catch (error: IllegalArgumentException) {
            logger.warn("Invalid AutoMace model {}", name, error)
            null
        }
    }

    private class Evaluation(model: FlightPredictor) {
        private val session = model.session()
        val input = FloatArray(model.inputSize)
        private val output = FloatArray(model.outputSize)

        fun evaluate(): FloatArray {
            session.evaluate(input, output)
            return output
        }
    }
}
