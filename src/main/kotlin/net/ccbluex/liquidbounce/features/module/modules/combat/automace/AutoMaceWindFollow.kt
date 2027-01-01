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
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.phys.Vec3

internal fun ModuleAutoMace.observePearl(p: LocalPlayer, elapsed: Int) {
    if (observedPearl != null || elapsed > 8) return
    for (e in (mc.level ?: return).entitiesForRendering()) {
        if (
            e is ThrownEnderpearl &&
                e.getOwner() === p &&
                e.tickCount <= 6 &&
                e.position().distanceToSqr(checkNotNull(pearlEye)) < 225
        ) {
            observedPearl = e

            pearlVelocity = initialVelocity(e.getDeltaMovement(), e.tickCount)
            pearlEye = e.position().subtract(position(checkNotNull(pearlVelocity), e.tickCount))
            break
        }
    }
}

internal fun ModuleAutoMace.updateFlight(p: LocalPlayer): Boolean {
    val elapsed = p.tickCount - pearlAt
    val climb = climbTarget
    if (climb != null) {
        if (phase == Phase.WIND_FOLLOW) {
            observePearl(p, elapsed)
            followClimb(p, elapsed, climb)
        }
        if (arrivalTick >= 0) {
            climbTarget = null
            return finishPearlArrival(p)
        }
        return waitForPearl(p, elapsed)
    }
    if (phase == Phase.WIND_FOLLOW && followPearl(p, elapsed)) return true
    if (p.y > launchY + 4 && elapsed > 4) return finishPearlArrival(p)
    return waitForPearl(p, elapsed)
}

private fun ModuleAutoMace.followPearl(p: LocalPlayer, elapsed: Int): Boolean {
    observePearl(p, elapsed)
    val slot = charge(p, hotbarOnly = true)
    if (slot < 0 || elapsed <= 2 || !pearlBoost.get()) return false
    val eye = checkNotNull(pearlEye)
    val velocity = checkNotNull(pearlVelocity)
    val origin = p.eyePosition.subtract(eye)
    planFollowJump(p, elapsed, origin)
    val jump = followJump?.takeIf { elapsed < it.shot.age - 1 && validFollowJump(p, it) }
    followJump = jump
    if (jump != null && elapsed < jump.fireAt) {
        aim(Rotation.fromRotationVec(jump.shot.direction))
        return waitForFollowJump(p, elapsed, jump)
    }
    if (jump != null) {
        val age = jump.shot.age
        val shot = liveEntryAt(velocity, elapsed, origin, movement(p), age, age, neuralProjectile)
        if (shot != null && fireIntercept(p, slot, elapsed, shot)) {
            followJump = null
            enter(Phase.TELEPORT)
        }
    }
    return false
}

internal val ModuleAutoMace.neuralProjectile: Boolean
    get() = projectileTechnology == ModuleAutoMace.Technology.NEURAL

internal fun ModuleAutoMace.fireIntercept(
    p: LocalPlayer,
    slot: Int,
    elapsed: Int,
    shot: AutoMaceFlightPlan.Intercept,
): Boolean {
    val windTicks = shot.age - elapsed - 1
    if (windTicks <= 0) return false
    val direction = Rotation.fromRotationVec(shot.direction).normalize()
    val eye = p.eyePosition
    val wind = eye.add(direction.directionVector.scale(1.5).add(movement(p)).scale(windTicks.toDouble()))
    val origin = checkNotNull(pearlEye)
    val velocity = checkNotNull(pearlVelocity)
    val start = origin.add(position(velocity, shot.age - 1))
    val end = origin.add(position(velocity, shot.age))
    return windBox(wind, shot.age).clip(start, end).isPresent && clear(p, eye, wind) &&
        clear(p, start, end) && projectile(p, slot, direction)
}

private fun ModuleAutoMace.finishPearlArrival(p: LocalPlayer): Boolean {
    windImpactY = Double.POSITIVE_INFINITY
    peakY = p.y
    chaseAtApex = false
    enter(Phase.TRACK)
    return true
}

private fun ModuleAutoMace.waitForPearl(p: LocalPlayer, elapsed: Int): Boolean {
    val end = checkNotNull(flight).tick
    val timeout = maxOf(end + 20, apex(checkNotNull(pearlVelocity).y) * 2 + 24)
    if (elapsed > end + 9 && (observedPearl?.isRemoved == true || elapsed > timeout)) {
        climbTarget = null
        enter(Phase.RECOVER)
        return false
    }
    return true
}
