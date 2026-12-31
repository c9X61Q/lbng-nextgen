/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.minecraft.world.entity.LivingEntity
import net.ccbluex.liquidbounce.flightmodel.AutoMaceFlightModels
import net.ccbluex.liquidbounce.flightmodel.AutoMaceFlightModels.GlideForecast
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.pow

private fun hasStandardGravity(p: LocalPlayer) =
    abs(p.getAttributeValue(Attributes.GRAVITY) - LivingEntity.DEFAULT_BASE_GRAVITY) < 1e-5 &&
        !p.hasEffect(MobEffects.SLOW_FALLING)

internal fun ModuleAutoMace.forecastGlide(p: LocalPlayer, rotation: Rotation): GlideForecast? {
    val current = RotationManager.currentRotation
    if (!hasStandardGravity(p) || current != null && rotation.directionAngleTo(current) >= 12) return null
    val velocity = p.deltaMovement
    val forecast = if (elytraTechnology == ModuleAutoMace.Technology.NEURAL) {
        AutoMaceFlightModels.glideForecast(velocity, rotation.yaw)
    } else {
        null
    }
    return forecast ?: AutoMaceFlightModels.geometricGlide(velocity, rotation.yaw)
}

internal fun shouldDismount(
    offset: Vec3,
    targetMotion: Vec3,
    velocity: Vec3,
    forecast: GlideForecast,
    reach: Double,
): Boolean {
    val now = dropMiss(offset, targetMotion, velocity)
    if (now > reach * .9) return false
    val after = offset.add(targetMotion.scale(AutoMaceFlightModels.GLIDE_TICKS.toDouble()))
        .subtract(forecast.displacement)
    return after.y > -2.75 || now <= dropMiss(after, targetMotion, forecast.velocity) + .12
}

private fun dropMiss(initialOffset: Vec3, targetMotion: Vec3, initialVelocity: Vec3): Double {
    var offset = initialOffset
    var velocity = initialVelocity
    var miss = Double.POSITIVE_INFINITY
    repeat(16) {
        offset = offset.add(targetMotion).subtract(velocity)
        if (offset.y > .5) return miss
        if (offset.y >= -2.75) miss = minOf(miss, offset.horizontalDistance())
        velocity = nextMotion(velocity, false)
    }
    return miss
}

internal fun neuralLunge(p: LocalPlayer, geometric: Rotation, targetOffset: Vec3, travel: Double, level: Int): Rotation {
    if (!hasStandardGravity(p)) return geometric
    val feet = p.position()
    val floor = p.level().clip(ClipContext(feet, feet.add(0.0, -6.0, 0.0),
        ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, p))
    val height = feet.y - floor.location.y
    val desired = targetOffset.scale((1 - .91.pow(4)) / (.09 * travel))
    var bestPitch = geometric.pitch
    var best = Double.POSITIVE_INFINITY
    for (offset in -20..20 step 10) {
        val pitch = (geometric.pitch + offset).coerceIn(0f, 79f)
        val prediction = AutoMaceFlightModels.lungeDisplacement(p.deltaMovement, geometric.yaw, pitch, level, height)
            ?: continue
        if (!p.level().noCollision(p, p.boundingBox.expandTowards(prediction))) continue
        val error = desired.subtract(prediction).horizontalDistanceSqr() + abs(offset) * .001
        if (error < best) {
            best = error
            bestPitch = pitch
        }
    }
    return Rotation(geometric.yaw, bestPitch)
}

@JvmOverloads
internal fun canFollowUp(
    remaining: Vec3,
    reach: Double,
    lungeLevel: Int,
    canGlide: Boolean,
    lowClimb: Boolean = false,
): Boolean {
    var gap = remaining.horizontalDistance()
    var height = -remaining.y - if (lowClimb) 1.5 else 2.75
    if (height <= 0 || !lowClimb && height < 2 || gap <= reach) return false
    if (lungeLevel > 0) {
        val flightTicks = landing(Vec3.ZERO, Vec3.ZERO, height, 0)?.age ?: 36
        // The fast slot can be selected while a low-climb pearl is still in flight.
        val thrustTicks = (flightTicks - if (lowClimb) 3 else 6).coerceAtLeast(0)
        val travel = .458 * lungeLevel * (1 - .91.pow(thrustTicks)) / .09
        if (gap <= reach * .9 + travel) return true
    }
    if (!canGlide || -remaining.y < 2.5) return false
    var velocity = Vec3.ZERO
    repeat(12) {
        val step = AutoMaceFlightModels.geometricGlide(velocity, 0f)
        height += step.displacement.y
        if (height <= 0) return false
        gap -= step.displacement.z
        if (gap <= reach * .9) return true
        velocity = step.velocity
    }
    return false
}
