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
package net.ccbluex.liquidbounce.features.module.modules.combat

import net.ccbluex.liquidbounce.features.module.modules.combat.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.player.Player
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl
import net.minecraft.world.level.ClipContext
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

internal data class AutoMacePearlTargetSample(
    val entity: LivingEntity,
    val position: Vec3,
    val tick: Int,
    val observedUpdate: Boolean,
    val velocity: Vec3?,
)

internal fun ModuleAutoMace.pearl(p: LocalPlayer): Int {
    return if (pearlBoost.get() || highAltitude.get()) availablePearl(p) else -1
}

internal fun ModuleAutoMace.elevated(p: LocalPlayer, e: LivingEntity): Boolean {
    return !e.onGround() && e.getY() > p.getY() && p.distanceToSqr(e) <= targetRange * targetRange
}

internal fun ModuleAutoMace.throwAtTarget(p: LocalPlayer, enemy: LivingEntity): Boolean {
    val slot: Int = availablePearl(p)
    if (slot < 0 || !p.hasLineOfSight(enemy)) return false
    val eye: Vec3 = p.getEyePosition()
    val inherited: Vec3 = movement(p)
    val remotePlayer: Boolean = enemy is Player
    val reported: Vec3 = reportedPosition(enemy)
    val ballistic: Boolean =
        !enemy.isNoGravity() &&
            !enemy.isFallFlying() &&
            !enemy.isInLiquid() &&
            !enemy.isPassenger() &&
            !(enemy is Player && enemy.abilities.flying)
    val gravity: Double = if (ballistic) enemy.getGravity() else 0.0
    val velocity =
        if (remotePlayer) samplePearlTarget(p, enemy, reported, gravity)
        else enemy.getDeltaMovement()
    if (velocity == null)
        return true // Wait briefly for a usable interval before committing a pearl.
    val box = enemy.getBoundingBox().move(reported.subtract(enemy.position()).subtract(eye))
    val info = p.connection.getPlayerInfo(p.getUUID())
    // The server keeps moving the target while the snapshot is delivered and the throw is
    // processed.
    var leadTicks: Int =
        2 + (if (info == null) 0 else Math.round(info.getLatency() / 50f).coerceIn(0, 3))
    if (remotePlayer && velocity.lengthSqr() > 0)
        leadTicks += (p.tickCount - checkNotNull(pearlTargetSample).tick).coerceIn(0, 2)
    val plan =
        MaceFlightPlan.directHit(
            MaceFlightPlan.TargetStep(box, velocity),
            inherited,
            leadTicks,
            p.getEyeHeight().toDouble(),
            p.entityInteractionRange(),
            { step ->
                val moved: Vec3 =
                    Entity.collideBoundingBox(
                        enemy,
                        step.motion,
                        step.box.move(eye),
                        p.level(),
                        emptyList(),
                    )
                var motion: Vec3 =
                    Vec3(
                        if (moved.x == step.motion.x) moved.x else 0.0,
                        if (moved.y == step.motion.y) moved.y else 0.0,
                        if (moved.z == step.motion.z) moved.z else 0.0,
                    )
                if (ballistic) {
                    val next: Vec3 = MaceFlightPlan.airMotion(motion, gravity)
                    // Air strafe input can keep a player's horizontal speed steady.
                    motion = if (remotePlayer) Vec3(motion.x, next.y, motion.z) else next
                }
                MaceFlightPlan.TargetStep(step.box.move(moved), motion)
            },
        )
    if (plan == null || !launchPearl(p, slot, plan, inherited, Phase.STRIKE_PEARL)) return false
    target = enemy
    arrivalTick = -1
    releaseHand(p)
    var fast: Int = if (autoSwap) fastHotbar(p) else -1
    if (fast < 0 && autoSwap) fast = find(p, ModuleAutoMace::fastItem)
    if (heldSlot < 0) equip(p, if (fast >= 0) fast else mace(p))
    else if (fast >= 0 && fast < 9) {
        chargeSlot = fast
        select(p, fast)
    }
    return true
}

private fun ModuleAutoMace.reportedPosition(enemy: LivingEntity): Vec3 {
    val interpolation = enemy.getInterpolation().target()
    return if (enemy.isInterpolating() && interpolation != null) interpolation.position()
    else enemy.position()
}

private fun ModuleAutoMace.samplePearlTarget(
    p: LocalPlayer,
    enemy: LivingEntity,
    reported: Vec3,
    gravity: Double,
): Vec3? {
    val previous = pearlTargetSample
    val now: Int = p.tickCount
    if (previous == null || previous.entity != enemy || now - previous.tick > 6) {
        pearlTargetSample = AutoMacePearlTargetSample(enemy, reported, now, false, null)
        return null
    }
    val age: Int = now - previous.tick
    if (reported.equals(previous.position)) {
        // Repeated render ticks are not new movement updates.
        if (age < 4) return previous.velocity
        return Vec3.ZERO
    }
    val change: Vec3 = reported.subtract(previous.position)
    var velocity: Vec3? = null
    if (previous.observedUpdate && age > 0 && change.lengthSqr() <= 9 * age * age) {
        velocity = MaceFlightPlan.velocityAfterSample(change, age, gravity)
    }
    pearlTargetSample = AutoMacePearlTargetSample(enemy, reported, now, true, velocity)
    return velocity
}

internal fun ModuleAutoMace.finishPearlStrike(p: LocalPlayer) {
    if (
        !airPearlStrike.get() ||
            !valid(target) ||
            (if (arrivalTick < 0) ticks > checkNotNull(flight).tick + 12
            else ticks - arrivalTick > PEARL_STRIKE_WINDOW)
    ) {
        reset(p)
        return
    }
    if (arrivalTick < 0) return
    // A direct pearl resets fall distance. Swing once after arrival without waiting for a smash.
    peakY = p.getY()
    windImpactY = Double.POSITIVE_INFINITY
    val reach: Double = p.entityInteractionRange()
    val box: AABB =
        checkNotNull(target)
            .getBoundingBox()
            .move(reportedPosition(checkNotNull(target)).subtract(checkNotNull(target).position()))
    aimForStrike(p, reach, p.getEyePosition(), box)
    if (canStrike(p, reach, box)) {
        val slot: Int = if (autoSwap) prepareMace(p, 0.0) else heldSlot
        if (!attackMace(p, slot)) reset(p)
    }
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
        if (floor.getType() == HitResult.Type.BLOCK) floor.getLocation().y
        else checkNotNull(target).getY()
    val landing = MaceFlightPlan.landing(Vec3.ZERO, p.getDeltaMovement(), feet.y - ground, 0)
    return if (landing == null) 37 else landing.age
}

internal fun ModuleAutoMace.wantsAirPearl(p: LocalPlayer, gap: Double): Boolean {
    return gap > (if (spear(p) >= 0) 9 else 5) && pearl(p) >= 0 && charge(p) >= 0
}

internal fun ModuleAutoMace.tryAirPearl(p: LocalPlayer, reach: Double): Boolean {
    val offset: Vec3 = checkNotNull(target).position().subtract(p.getEyePosition())
    val gap: Double = offset.horizontalDistance()
    if (
        gap <= reach ||
            p.getDeltaMovement().y > 0.95 ||
            p.getDeltaMovement().y < -0.35 ||
            !wantsAirPearl(p, gap) ||
            !p.hasLineOfSight(checkNotNull(target))
    )
        return false
    val pearl: Int = pearl(p)
    // Prefer a low vertical speed at charge release. Start earlier if
    // waiting for the apex would leave too few ticks to intercept.
    val remaining: Int = remainingAirTicks(p)
    val vy: Double = p.getDeltaMovement().y
    if (
        vy > 0.06 &&
            !highAltitude.get() &&
            remaining - Math.ceil((vy - 0.06) / 0.08) >= Math.max(21.0, Math.ceil(gap / 1.3) + 4)
    )
        return false
    val inherited: Vec3 = movement(p)
    var lead: Vec3 =
        checkNotNull(target).position().subtract(checkNotNull(target).oldPosition()).scale(8.0)
    if (lead.length() > 2) lead = lead.normalize().scale(2.0)
    val plan = MaceFlightPlan.airborne(offset.add(lead), inherited, p.getDeltaMovement(), remaining)
    if (plan == null) return false
    releaseHand(p)
    return launchPearl(p, pearl, plan, inherited, Phase.AIR_PEARL)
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
                MaceFlightPlan.airShot(
                    checkNotNull(pearlVelocity),
                    checkNotNull(target).position().subtract(checkNotNull(pearlEye)),
                    elapsed,
                    eye.subtract(checkNotNull(pearlEye)),
                    movement(p),
                    elapsed + remainingAirTicks(p),
                )
            if (
                slot >= 0 &&
                    shot != null &&
                    clear(
                        p,
                        eye,
                        checkNotNull(pearlEye)
                            .add(MaceFlightPlan.position(checkNotNull(pearlVelocity), shot.age)),
                    )
            ) {
                airChargeThrown = projectile(p, slot, Rotation.fromRotationVec(shot.direction))
            }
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
    var next: Vec3 = p.getDeltaMovement()
    if (p.onGround()) next = Vec3(next.x, 0.0, next.z)
    val offset: Vec3 = checkNotNull(target).position().add(lead).subtract(eye)
    val direct: Boolean = !highFlight && phase != Phase.BOOST
    val approach: Boolean = direct && offset.horizontalDistance() >= 30
    val plan: MaceFlightPlan?
    if (highFlight) {
        plan =
            if (canJumpAgain(p)) MaceFlightPlan.forCatch(offset, inherited)
            else MaceFlightPlan.choose(offset, inherited, next, p.onGround())
    } else if (approach) {
        plan = MaceFlightPlan.approach(offset, inherited)
    } else {
        plan =
            when (phase) {
                Phase.HOP ->
                    MaceFlightPlan.quick(
                        offset,
                        inherited,
                        8,
                        Vec3(0.0, launchY - p.getY(), 0.0),
                        true,
                    )
                Phase.BOOST -> MaceFlightPlan.choose(offset, inherited, next, false)
                else ->
                    MaceFlightPlan.quick(
                        offset,
                        inherited,
                        3,
                        Vec3.ZERO,
                        canJumpAgain(p),
                        closeBoost,
                    )
            }
    }
    if (plan == null) return false
    directPearl = direct
    return launchPearl(
        p,
        slot,
        plan,
        inherited,
        if (approach) Phase.APPROACH else Phase.WIND_FOLLOW,
    )
}

private fun ModuleAutoMace.launchPearl(
    p: LocalPlayer,
    slot: Int,
    plan: MaceFlightPlan,
    inherited: Vec3,
    next: Phase,
): Boolean {
    val eye: Vec3 = p.getEyePosition()
    // Trace the throw along the same sensitivity-adjusted direction used for aiming and item use.
    val direction: Rotation = Rotation.fromRotationVec(plan.pearl).normalize()
    val initial: Vec3 = direction.directionVector.scale(1.5).add(inherited)
    val strike: Boolean = next == Phase.STRIKE_PEARL
    val destination: Vec3 = eye.add(plan.destination)
    var previous: Vec3 = eye.add(0.0, -0.1, 0.0)
    for (t in 1..plan.tick) {
        val point: Vec3 =
            if (strike && t == plan.tick) destination
            else eye.add(MaceFlightPlan.position(initial, t))
        if (!clear(p, previous, point)) return false
        if (t < plan.tick || !strike) previous = point
    }
    // A pearl that hits an entity teleports to the position before its last step.
    if (strike) {
        if (!p.level().noCollision(p, p.getBoundingBox().move(previous.subtract(p.position()))))
            return false
    } else if (
        !clear(p, eye, destination) ||
            !p.level()
                .noCollision(
                    p,
                    p.getBoundingBox().move(destination.subtract(p.position())).inflate(0.4),
                )
    )
        return false
    if (!projectile(p, slot, direction)) return false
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

private fun ModuleAutoMace.planHighCatch(p: LocalPlayer, elapsed: Int): MaceFlightPlan.JumpShot? {
    if (!canJumpAgain(p) || observedPearl == null) return null
    if (p.onGround())
        return MaceFlightPlan.highCatch(
            checkNotNull(pearlVelocity),
            elapsed,
            p.getEyePosition().subtract(checkNotNull(pearlEye)),
        )
    val feet: Vec3 = p.position()
    val floor =
        p.level()
            .clip(
                ClipContext(
                    feet,
                    feet.add(0.0, -16.0, 0.0),
                    ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.ANY,
                    p,
                )
            )
    if (floor.getType() != HitResult.Type.BLOCK) return null
    val landing =
        MaceFlightPlan.landing(
            p.getEyePosition().subtract(checkNotNull(pearlEye)),
            p.getDeltaMovement(),
            feet.y - floor.getLocation().y,
            elapsed,
        )
    return if (landing == null) null
    else MaceFlightPlan.highCatch(checkNotNull(pearlVelocity), landing.age, landing.eye)
}

private fun ModuleAutoMace.observePearl(p: LocalPlayer, elapsed: Int) {
    if (observedPearl != null || elapsed > 8) return
    for (e in (mc.level ?: return).entitiesForRendering()) {
        if (
            e is ThrownEnderpearl &&
                e.getOwner() === p &&
                e.tickCount <= 6 &&
                e.position().distanceToSqr(checkNotNull(pearlEye)) < 225
        ) {
            observedPearl = e
            // Undo drag and gravity already applied since the spawn packet.
            pearlVelocity = MaceFlightPlan.initialVelocity(e.getDeltaMovement(), e.tickCount)
            pearlEye =
                e.position()
                    .subtract(MaceFlightPlan.position(checkNotNull(pearlVelocity), e.tickCount))
            break
        }
    }
}

internal fun ModuleAutoMace.updateFlight(p: LocalPlayer): Boolean {
    if (phase == Phase.BOOST) {
        peakY = Math.max(peakY, p.getY())
        if (!valid(target) || !inRange(p, checkNotNull(target), targetRange, true)) {
            enter(Phase.RECOVER)
            return false
        }
        val pearl: Int = pearl(p)
        if (pearl >= 0 && movement(p).y > 0) {
            if (highFlight && canJumpAgain(p)) {
                if (p.getY() - launchY < 2 || movement(p).y > 0.84) return true
                boostThrowAt = p.tickCount
            } else if (charge(p) < 0) return true
            if (boostThrowAt < 0) {
                val offset: Vec3 = checkNotNull(target).position().subtract(p.position())
                val boost =
                    MaceFlightPlan.boost(
                        offset,
                        movement(p),
                        p.getDeltaMovement(),
                        if (canJumpAgain(p)) p.getY() - launchY else 0.0,
                        10,
                    )
                boostThrowAt = p.tickCount + (if (boost == null) 0 else boost.delay)
            }
            if (p.tickCount < boostThrowAt) return true
            if (startPearl(p, pearl)) return true
        }
        enter(Phase.TRACK)
        return false
    }
    val elapsed: Int = p.tickCount - pearlAt
    if (phase == Phase.WIND_FOLLOW) {
        observePearl(p, elapsed)
        val slot: Int = charge(p)
        if (
            slot >= 0 && (if (highFlight) highAltitude.get() else pearlBoost.get()) && elapsed > 2
        ) {
            val origin: Vec3 = p.getEyePosition().subtract(checkNotNull(pearlEye))
            var shot =
                if (directPearl) null
                else
                    MaceFlightPlan.intercept(
                        checkNotNull(pearlVelocity),
                        elapsed,
                        origin,
                        movement(p),
                    )
            if (highFlight && followJump == null && elapsed <= 12) {
                val jump = planHighCatch(p, elapsed)
                if (jump != null && (shot == null || jump.shot.error < shot.error))
                    followJump = jump
            }
            if (
                directPearl &&
                    valid(target) &&
                    p.onGround() &&
                    elapsed < checkNotNull(flight).tick &&
                    (observedPearl != null || elapsed >= 5)
            ) {
                val offset: Vec3 = checkNotNull(target).position().subtract(checkNotNull(pearlEye))
                if (!canJumpAgain(p)) {
                    followJump =
                        MaceFlightPlan.quickShot(
                            checkNotNull(pearlVelocity),
                            offset,
                            elapsed,
                            origin,
                            movement(p),
                            closeBoost,
                        )
                } else if (followJump == null) {
                    followJump =
                        MaceFlightPlan.quickShot(
                            checkNotNull(pearlVelocity),
                            offset,
                            elapsed,
                            origin,
                            null,
                            closeBoost,
                        )
                }
            }
            if (followJump != null) {
                if (!valid(target) || checkNotNull(followJump).jumpAt >= 0 && !canJumpAgain(p)) {
                    followJump = null
                } else if (elapsed == checkNotNull(followJump).fireAt) {
                    val age: Int = checkNotNull(followJump).shot.age
                    shot =
                        if (highFlight)
                            MaceFlightPlan.verticalEntry(
                                checkNotNull(pearlVelocity),
                                age,
                                elapsed,
                                origin,
                                movement(p),
                            )
                        else
                            MaceFlightPlan.entryAt(
                                checkNotNull(pearlVelocity),
                                elapsed,
                                origin,
                                movement(p),
                                age,
                                age,
                            )
                    followJump = null
                } else if (
                    elapsed < checkNotNull(followJump).jumpAt ||
                        checkNotNull(followJump).jumpAt < 0 &&
                            elapsed < checkNotNull(followJump).fireAt
                ) {
                    return true
                } else if (elapsed == checkNotNull(followJump).jumpAt && p.onGround()) {
                    jumpAt = p.tickCount + 1
                    return true
                } else if (
                    elapsed < checkNotNull(followJump).fireAt && p.getDeltaMovement().y > 0
                ) {
                    return true
                } else {
                    followJump = null
                }
            }
            if (
                !directPearl && shot != null && Math.abs(shot.age - checkNotNull(flight).tick) <= 2
            ) {
                var next: Vec3 = p.getDeltaMovement()
                var futureOrigin: Vec3 = origin
                for (later in 1..4) {
                    if (p.onGround()) next = Vec3(next.x, 0.0, next.z)
                    futureOrigin = futureOrigin.add(next)
                    val future =
                        MaceFlightPlan.intercept(
                            checkNotNull(pearlVelocity),
                            elapsed + later,
                            futureOrigin,
                            next,
                        )
                    if (future != null && future.error < shot.error) return true
                    next = MaceFlightPlan.nextMotion(next, p.onGround())
                }
            }
            if (
                shot != null &&
                    clear(
                        p,
                        p.getEyePosition(),
                        checkNotNull(pearlEye)
                            .add(MaceFlightPlan.position(checkNotNull(pearlVelocity), shot.age)),
                    )
            ) {
                if (projectile(p, slot, Rotation.fromRotationVec(shot.direction)))
                    enter(Phase.TELEPORT)
            }
        }
    }
    // The first server position correction can still carry the old onGround flag.
    if (
        p.getY() > (if (directPearl) launchY + 4 else checkNotNull(pearlEye).y + 10) && elapsed > 4
    ) {
        windImpactY = Double.POSITIVE_INFINITY
        peakY = p.getY()
        chaseAtApex = false
        enter(Phase.TRACK)
        return true
    }
    // A missed intercept leaves a live pearl on its way back down. Do not start
    // another launch while that pearl can still move the player.
    if (
        elapsed > checkNotNull(flight).tick + 9 &&
            (observedPearl != null && checkNotNull(observedPearl).isRemoved() ||
                elapsed >
                    Math.max(
                        checkNotNull(flight).tick + 20,
                        MaceFlightPlan.apex(checkNotNull(pearlVelocity).y) * 2 + 24,
                    ))
    ) {
        enter(Phase.RECOVER)
        return false
    }
    return true
}
