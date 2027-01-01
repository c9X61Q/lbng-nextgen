/* SPDX-License-Identifier: GPL-3.0-or-later */
package net.ccbluex.liquidbounce.features.module.modules.combat.automace

import net.ccbluex.liquidbounce.features.module.modules.combat.automace.ModuleAutoMace.Phase
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.item.getEnchantment
import net.minecraft.client.player.LocalPlayer
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.enchantment.Enchantments
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

internal fun ModuleAutoMace.canTriggerClimb(p: LocalPlayer, enemy: LivingEntity): Boolean =
    enemy.y > p.y && p.distanceToSqr(enemy) < climbTriggerDistance * climbTriggerDistance

internal fun ModuleAutoMace.tryPassiveClimb(p: LocalPlayer, enemy: LivingEntity, weaponSlot: Int): Boolean {
    if (!highAltitude.get() || !canTriggerClimb(p, enemy) || !p.hasLineOfSight(enemy)) return false
    if (charge(p) >= 0 && (launchClimb(p, enemy, weaponSlot) || isAimingProjectile)) return true
    return airPearlStrike.get() && !enemy.onGround() && throwAtTarget(p, enemy)
}

private fun ModuleAutoMace.launchClimb(p: LocalPlayer, enemy: LivingEntity, weaponSlot: Int): Boolean {
    if (availablePearl(p) < 0) return false
    val inherited = movement(p)
    val lead = enemy.position().subtract(enemy.oldPosition()).scale(5.0)
    val horizontal = Vec3(lead.x, 0.0, lead.z)
    val destination = enemy.position().add(if (horizontal.lengthSqr() > 1) horizontal.normalize() else horizontal)
    val route = climbRoute(p, enemy, destination, inherited) ?: return false
    val (waypoint, cast, relay) = route
    if (heldSlot < 0) equip(p, weaponSlot)
    val pearl = availablePearl(p)
    if (pearl < 0 || !launchPearl(p, pearl, cast.plan, inherited, Phase.WIND_FOLLOW)) return false

    releaseHand(p)
    climbTarget = waypoint
    climbFireAt = cast.fireAt
    pearlRelayTarget = waypoint.takeIf { relay }
    arrivalTick = -1
    if (cast.fireAt == 0) followClimb(p, 0, waypoint)
    if (cast.jump) jumpAt = p.tickCount + 1
    if (relay && spear(p) >= 0) {
        chargeSlot = fastHotbar(p)
        if (chargeSlot >= 0) select(p, chargeSlot)
    }
    return true
}

private data class ClimbRoute(val waypoint: Vec3, val cast: ClimbCast, val relay: Boolean)

private fun ModuleAutoMace.climbRoute(
    p: LocalPlayer,
    enemy: LivingEntity,
    destination: Vec3,
    inherited: Vec3,
): ClimbRoute? {
    val eye = p.eyePosition
    val canJump = p.onGround() && canJumpAgain(p)
    val reach = p.entityInteractionRange()
    val spear = if (heightFollowUp && fastHotbar(p) >= 0) spear(p) else -1
    val level = if (spear < 0) 0 else p.inventory.getItem(spear).getEnchantment(Enchantments.LUNGE)
    val canGlide = heightFollowUp && !glideUsed && wings(p) >= 0
    val canRelay = level > 0 || canGlide
    val start = Vec3(p.x, destination.y, p.z)
    val lead = destination.subtract(enemy.position())

    // Shorten the throw without reducing the height to gain on the opponent.
    for (fraction in if (canRelay) CLIMB_WAYPOINTS else DIRECT_CLIMB) {
        val waypoint = destination.lerp(start, fraction)
        val cast = planClimb(waypoint.subtract(eye), inherited, p.deltaMovement, p.onGround(), canJump) { plan ->
            val arrival = eye.add(plan.destination)
            val remaining = destination.subtract(arrival)
            val relay = remaining.horizontalDistance() > reach
            if (relay && !canFollowUp(remaining, reach, level, canGlide, lowClimb = true)) {
                return@planClimb false
            }
            if (!clear(p, arrival.add(0.0, p.eyeHeight.toDouble(), 0.0), enemy.eyePosition.add(lead))) {
                return@planClimb false
            }
            val direction = Rotation.fromRotationVec(plan.pearl).normalize().directionVector
            canLaunchPearl(p, plan, eye, direction.scale(1.5).add(inherited), Phase.WIND_FOLLOW)
        } ?: continue
        val relay = destination.subtract(eye.add(cast.plan.destination)).horizontalDistance() > reach
        return ClimbRoute(waypoint, cast, relay)
    }
    return null
}

internal fun ModuleAutoMace.followClimb(p: LocalPlayer, elapsed: Int, destination: Vec3) {
    if (!highAltitude.get() || elapsed < climbFireAt) return
    val slot = charge(p, hotbarOnly = true)
    if (slot < 0) return
    val source = checkNotNull(pearlEye)
    val velocity = checkNotNull(pearlVelocity)
    val plan = checkNotNull(flight)
    val relativeTarget = destination.subtract(source)
    val origin = p.eyePosition.subtract(source)
    val motion = movement(p)
    for (offset in CLIMB_AGE_OFFSETS) {
        if (elapsed == 0 && offset != 0) break
        val age = plan.tick + offset
        if (age !in elapsed + 2..CLIMB_WINDOW || !withinClimbHeight(velocity, age, relativeTarget)) continue
        val shot = climbInterceptAt(velocity, elapsed, origin, motion, age, relativeTarget, neuralProjectile) ?:
            continue
        if (fireIntercept(p, slot, elapsed, shot)) {
            enter(Phase.TELEPORT)
            return
        }
    }
}

internal const val CLIMB_WINDOW = 24
private val CLIMB_AGE_OFFSETS = intArrayOf(0, -1, 1, -2, 2)
private val CLIMB_SIDE_OFFSETS = intArrayOf(0, -1, 1)
private val DIRECT_CLIMB = doubleArrayOf(0.0)
private val CLIMB_WAYPOINTS = doubleArrayOf(0.0, 0.5, 0.75, 1.0)
internal data class ClimbCast(val plan: AutoMaceFlightPlan, val fireAt: Int, val jump: Boolean)
private data class ClimbFrame(val origin: Vec3, val motion: Vec3, val jump: Boolean)

internal fun planClimb(
    target: Vec3,
    inherited: Vec3,
    next: Vec3,
    grounded: Boolean,
    canJump: Boolean,
    clear: (AutoMaceFlightPlan) -> Boolean,
): ClimbCast? {
    val steady = climbFrames(next, grounded, false)
    val jumping = if (canJump) climbFrames(Vec3.ZERO, false, true) else emptyList()
    val forecast = listOf(steady, jumping)
    val flat = Vec3(target.x, 0.0, target.z)
    var best: ClimbCast? = null
    var bestCost = Double.POSITIVE_INFINITY
    // The pearl teleports its owner to its position before the impact tick.
    for (age in 3..CLIMB_WINDOW) {
        if (age > bestCost) break
        val travel = travel(age - 1)
        val aim = flat.scale(1 / travel).subtract(Vec3(inherited.x, 0.0, inherited.z))
        val axis = if (aim.lengthSqr() > 1e-6) aim.normalize() else Vec3(0.0, 0.0, 1.0)
        for (step in -3..3) {
            val y = (target.y + 3.0 + step * 0.25 + 0.1 + TERMINAL * (age - 1 - travel)) / travel - inherited.y
            if (abs(y) >= 1.5) continue
            val speed = sqrt(2.25 - y * y)
            for (side in CLIMB_SIDE_OFFSETS) {
                val direction = axis.add(-axis.z * side * 0.25, 0.0, axis.x * side * 0.25).normalize()
                val pearl = direction.scale(speed).add(0.0, y, 0.0)
                val velocity = pearl.add(inherited)
                val landing = position(velocity, age - 1)
                if (!withinClimbHeight(velocity, age, target)) continue
                val intercept = climbIntercept(velocity, age, forecast, target) ?: continue
                val cost = age + (1.1 + intercept.shot.error).coerceAtLeast(0.0) * 4 +
                    landing.subtract(target).horizontalDistance() + abs(landing.y - target.y - 3.0)
                if (cost >= bestCost) continue
                val plan = AutoMaceFlightPlan(pearl.scale(1 / 1.5), age, landing)
                if (!clear(plan)) continue
                best = ClimbCast(plan, intercept.fireAt, intercept.jumpAt >= 0)
                bestCost = cost
            }
        }
    }
    return best
}

private fun climbIntercept(
    velocity: Vec3,
    age: Int,
    forecast: List<List<ClimbFrame>>,
    target: Vec3,
): AutoMaceFlightPlan.JumpShot? {
    var best: AutoMaceFlightPlan.JumpShot? = null
    for (fire in 0..minOf(14, age - 2)) {
        for (frames in forecast) {
            val frame = frames.getOrNull(fire) ?: continue
            val shot = climbInterceptAt(velocity, fire, frame.origin, frame.motion, age, target, false) ?: continue
            if (shot.error < (best?.shot?.error ?: 0.0)) {
                best = AutoMaceFlightPlan.JumpShot(if (frame.jump) 0 else -1, fire, frame.origin, frame.motion, shot)
            }
        }
    }
    return best
}

private fun climbInterceptAt(
    velocity: Vec3,
    fire: Int,
    origin: Vec3,
    motion: Vec3,
    age: Int,
    target: Vec3,
    neural: Boolean,
): AutoMaceFlightPlan.Intercept? {
    return liveEntryAt(velocity, fire, origin, motion, age, age, neural) { direction, _ ->
        interceptsAtClimbHeight(velocity, fire, origin, direction.scale(1.5).add(motion), age, target)
    }
}

private fun interceptsAtClimbHeight(
    velocity: Vec3,
    fire: Int,
    origin: Vec3,
    wind: Vec3,
    age: Int,
    target: Vec3,
): Boolean {
    // The pearl was spawned first, so each sweep sees the charge from the previous tick.
    for (tick in fire + 1..age) {
        val steps = tick - fire - 1
        val start = position(velocity, tick - 1)
        val end = position(velocity, tick)
        val box = windBox(origin.add(wind.scale(steps.toDouble())), tick)
        if (box.clip(start, end).isPresent) return tick == age && validClimbLanding(start, target)
    }
    return false
}

private fun climbFrames(next: Vec3, grounded: Boolean, jump: Boolean): List<ClimbFrame> {
    var motion = if (grounded) Vec3(next.x, 0.0, next.z) else next
    var origin = Vec3.ZERO
    return List(15) { tick ->
        if (jump && tick == 1) motion = jumpMotion(1, motion)
        if (tick > 0) origin = origin.add(motion)
        ClimbFrame(origin, motion, jump && tick > 0).also {
            if (tick > 0) motion = nextMotion(motion, grounded)
        }
    }
}

private fun withinClimbHeight(velocity: Vec3, age: Int, target: Vec3): Boolean {
    val landing = position(velocity, age - 1)
    // Leave room for impact one tick earlier and for the pearl's launch spread.
    val earlier = position(velocity, age - 2)
    return validClimbLanding(landing, target) && earlier.y - target.y in 2.1..3.9
}

private fun validClimbLanding(point: Vec3, target: Vec3): Boolean =
    point.y - target.y in 2.1..3.9 && point.subtract(target).horizontalDistanceSqr() <= 2.75 * 2.75
