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
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.ccbluex.liquidbounce.utils.render.trajectory.TrajectoryInfo
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

internal fun ModuleAutoMace.pearl(p: LocalPlayer): Int =
    if (projectilePursuit && pearlBoost.get()) availablePearl(p) else -1

internal fun ModuleAutoMace.tryPearlApproach(p: LocalPlayer, enemy: LivingEntity): Boolean {
    if (!projectilePursuit || !pearlApproach || !p.hasLineOfSight(enemy)) return false
    val offset = enemy.position().subtract(p.eyePosition)
    val threshold = if (pearlBoost.get() && charge(p) >= 0) 30 else 12
    if (offset.horizontalDistance() < threshold) return false
    val slot = availablePearl(p)
    if (slot < 0) return false
    val inherited = movement(p)
    val plan = approach(offset, inherited) ?: return false
    if (!launchPearl(p, slot, plan, inherited, Phase.APPROACH)) return false
    releaseHand(p)
    return true
}

private fun ModuleAutoMace.remainingAirTicks(p: LocalPlayer): Int {
    val feet: Vec3 = p.position()
    val floor =
        p.level()
            .clip(
                ClipContext(
                    feet,
                    feet.add(0.0, -48.0, 0.0),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE,
                    p,
                )
            )
    val ground: Double =
        if (floor.getType() == HitResult.Type.BLOCK) {
            floor.getLocation().y
        } else {
            checkNotNull(target).getY()
        }
    val landing = landing(Vec3.ZERO, p.getDeltaMovement(), feet.y - ground, 0)
    return if (landing == null) 37 else landing.age
}

internal fun ModuleAutoMace.wantsAirPearl(p: LocalPlayer, gap: Double): Boolean {
    return gap > (if (spear(p) >= 0) 9 else 5) && pearl(p) >= 0 && charge(p) >= 0
}

internal fun ModuleAutoMace.tryAirPearl(p: LocalPlayer, reach: Double): Boolean {
    val enemy = target ?: return false
    val offset = enemy.position().subtract(p.eyePosition)
    val gap: Double = offset.horizontalDistance()
    if (
        gap <= reach || !wantsAirPearl(p, gap) ||
            p.getDeltaMovement().y > 0.95 ||
            p.getDeltaMovement().y < -0.35 ||
            charge(p) < 0 || !p.hasLineOfSight(enemy)
    ) {
        return false
    }
    val pearl: Int = pearl(p)
    if (pearl < 0) return false

    val remaining: Int = remainingAirTicks(p)
    val vy: Double = p.getDeltaMovement().y
    if (
        vy > 0.06 &&
            remaining - Math.ceil((vy - 0.06) / 0.08) >= Math.max(21.0, Math.ceil(gap / 1.3) + 4)
    ) {
        return false
    }
    val inherited: Vec3 = movement(p)
    var lead: Vec3 =
        checkNotNull(target).position().subtract(checkNotNull(target).oldPosition()).scale(8.0)
    if (lead.length() > 2) lead = lead.normalize().scale(2.0)
    val next = p.deltaMovement
    return planPearl(p, pearl, offset.add(lead), inherited, Phase.AIR_PEARL) {
        airborne(it, inherited, next, remaining)
    }
}

internal fun ModuleAutoMace.updateAirPearl(p: LocalPlayer): Boolean {
    val eye: Vec3 = p.getEyePosition()
    val elapsed: Int = p.tickCount - pearlAt
    if (eye.distanceToSqr(checkNotNull(lastAirEye)) > 16 && elapsed > 2) {
        peakY = p.getY()
        windImpactY = Double.POSITIVE_INFINITY
        chaseAtApex = false
        enter(Phase.TRACK)
        return true
    }
    lastAirEye = eye
    peakY = Math.max(peakY, p.getY())
    if (p.onGround() || !valid(target) || elapsed > checkNotNull(flight).tick + 5) {
        enter(Phase.RECOVER)
        return false
    }
    if (!airChargeThrown) {
        observePearl(p, elapsed)
        if (elapsed >= 2) {
            val slot: Int = charge(p)
            val shot =
                airShot(
                    checkNotNull(pearlVelocity),
                    pearlAim(checkNotNull(target)).subtract(checkNotNull(pearlEye)),
                    elapsed,
                    eye.subtract(checkNotNull(pearlEye)),
                    movement(p),
                    elapsed + remainingAirTicks(p),
                    neuralProjectile,
                )
            airChargeThrown = slot >= 0 && shot != null && fireIntercept(p, slot, elapsed, shot)
        }
    }
    protect(p)
    return true
}

internal fun ModuleAutoMace.startPearl(p: LocalPlayer, slot: Int): Boolean {
    val eye: Vec3 = p.getEyePosition()
    val inherited: Vec3 = movement(p)
    var lead: Vec3 =
        checkNotNull(target).position().subtract(checkNotNull(target).oldPosition()).scale(8.0)
    if (lead.horizontalDistance() > 2) lead = lead.normalize().scale(2.0)
    val offset: Vec3 = checkNotNull(target).position().add(lead).subtract(eye)
    val canJump = canJumpAgain(p)
    return planPearl(p, slot, offset, inherited, Phase.WIND_FOLLOW) { point ->
        if (phase == Phase.HOP) quick(point, inherited, 8, Vec3(0.0, launchY - p.y, 0.0), true)
        else quick(point, inherited, 3, Vec3.ZERO, canJump, closeBoost)
    }
}

private fun ModuleAutoMace.planPearl(
    p: LocalPlayer,
    slot: Int,
    offset: Vec3,
    inherited: Vec3,
    next: Phase,
    planner: (Vec3) -> AutoMaceFlightPlan?,
): Boolean {
    val direct = planner(offset)
    if (direct != null && launchPearl(p, slot, direct, inherited, next)) return true
    if (!heightFollowUp || next == Phase.WIND_FOLLOW && closeBoost) return false

    val enemy = target ?: return false
    val lanceSlot = spear(p)
    val level = if (lanceSlot < 0) 0 else p.inventory.getItem(lanceSlot).getEnchantment(Enchantments.LUNGE)
    val canGlide = !glideUsed && wings(p) >= 0
    if (level == 0 && !canGlide) return false

    val gap = offset.horizontalDistance()
    val axis = Vec3(offset.x, 0.0, offset.z).normalize()
    val eye = p.eyePosition
    // Preserve the height requirement and scan successively shorter throws.
    for (shortfall in 3..12 step 3) {
        if (shortfall > gap) break
        val waypoint = offset.subtract(axis.scale(shortfall.toDouble()))
        val plan = planner(waypoint) ?: continue
        val arrival = eye.add(plan.destination)
        val remaining = eye.add(offset).subtract(arrival)
        if (!canFollowUp(remaining, p.entityInteractionRange(), level, canGlide) ||
            !clear(p, arrival.add(0.0, p.eyeHeight.toDouble(), 0.0), enemy.eyePosition)) continue
        if (!launchPearl(p, slot, plan, inherited, next)) continue
        pearlRelayTarget = eye.add(waypoint)
        return true
    }
    return false
}

internal fun ModuleAutoMace.pearlAim(enemy: LivingEntity): Vec3 = pearlRelayTarget ?: enemy.position()

internal fun ModuleAutoMace.launchPearl(
    p: LocalPlayer,
    slot: Int,
    plan: AutoMaceFlightPlan,
    inherited: Vec3,
    next: Phase,
): Boolean {
    val eye = p.eyePosition
    val direction = Rotation.fromRotationVec(plan.pearl).normalize()
    val initial = direction.directionVector.scale(TrajectoryInfo.GENERIC.initialVelocity).add(inherited)
    if (!canLaunchPearl(p, plan, eye, initial, next)) return false
    if (!projectile(p, slot, direction)) return false
    if (next == Phase.AIR_PEARL) releaseHand(p)
    pearlEye = eye
    pearlVelocity = initial
    pearlAt = p.tickCount
    observedPearl = null
    followJump = null
    airChargeThrown = false
    lastAirEye = eye
    flight = plan
    enter(next)
    return true
}

internal fun ModuleAutoMace.canLaunchPearl(
    p: LocalPlayer,
    plan: AutoMaceFlightPlan,
    eye: Vec3,
    velocity: Vec3,
    next: Phase,
): Boolean {
    val strike = next == Phase.STRIKE_PEARL
    val enemy = if (next == Phase.WIND_FOLLOW || next == Phase.AIR_PEARL) target else null
    val step = enemy?.let { it.position().subtract(it.oldPosition()) } ?: Vec3.ZERO
    val motion = if (step.lengthSqr() > .36) step.normalize().scale(.6) else step
    val destination = eye.add(plan.destination)
    var previous = eye.add(0.0, -0.1, 0.0)
    for (tick in 1..plan.tick) {
        val lastStrikeStep = strike && tick == plan.tick
        val point = if (lastStrikeStep) destination else eye.add(position(velocity, tick))
        if (!clear(p, previous, point)) return false
        val movingBox = enemy?.boundingBox?.move(motion.scale(minOf(tick, 8).toDouble()))?.inflate(.3)
        if (movingBox?.clip(previous, point)?.isPresent == true) return false
        if (!lastStrikeStep) previous = point
    }
    val bounds = p.boundingBox
    return if (strike) {
        p.level().noCollision(p, bounds.move(previous.subtract(p.position())))
    } else {
        clear(p, eye, destination) &&
            p.level().noCollision(p, bounds.move(destination.subtract(p.position())).inflate(0.4))
    }
}
