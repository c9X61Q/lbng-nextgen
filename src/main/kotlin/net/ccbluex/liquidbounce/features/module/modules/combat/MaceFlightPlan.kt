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

import java.util.function.UnaryOperator
import kotlin.jvm.optionals.getOrNull
import net.minecraft.core.Direction.Axis
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3

/**
 * Discrete 1.21.11 projectile motion. All times are ticks, positions are relative to the launch
 * eye.
 */
@JvmRecord
internal data class MaceFlightPlan(val pearl: Vec3, val tick: Int, val destination: Vec3) {
    @JvmRecord data class Intercept(val direction: Vec3, val age: Int, val error: Double)

    @JvmRecord
    data class JumpShot(
        val jumpAt: Int,
        val fireAt: Int,
        val origin: Vec3,
        val motion: Vec3,
        val shot: Intercept,
    )

    @JvmRecord data class Boost(val delay: Int, val plan: MaceFlightPlan)

    @JvmRecord data class Landing(val age: Int, val eye: Vec3)

    @JvmRecord data class TargetStep(val box: AABB, val motion: Vec3)

    @JvmRecord private data class PearlImpact(val age: Int, val point: Vec3)

    @JvmRecord private data class Candidate(val plan: MaceFlightPlan, val cost: Double)

    companion object {

        // After Wind Burst both projectiles inherit a different player velocity.
        // Plan the charge two ticks after the pearl, while both are still in flight.
        @JvmStatic
        fun airborne(target: Vec3, inherited: Vec3, next: Vec3, landingAge: Int): MaceFlightPlan? {
            val flat: Vec3 = target.with(Axis.Y, 0.0)
            val axis: Vec3 = flat.normalize()
            val windMotion: Vec3 = nextMotion(next, false)
            val origin: Vec3 = next.add(windMotion)
            var best: MaceFlightPlan? = null
            var cost: Double = Double.POSITIVE_INFINITY
            for (age in 6..<Math.min(landingAge - 1, 38)) {
                for (step in -6..6) {
                    val horizontal: Vec3 =
                        flat
                            .add(axis.scale(step * 0.25))
                            .scale(1 / travel(age))
                            .subtract(inherited.with(Axis.Y, 0.0))
                    val y2: Double = 2.25 - horizontal.lengthSqr()
                    if (y2 <= 0) continue
                    val shot: Vec3 = horizontal.with(Axis.Y, Math.sqrt(y2))
                    val velocity: Vec3 = shot.add(inherited)
                    val end: Vec3 = position(velocity, age)
                    if (end.y < target.y + 6) continue
                    val catchShot = entryAt(velocity, 2, origin, windMotion, age, age)
                    if (catchShot == null) continue
                    val score: Double =
                        age + Math.abs(step) * 0.45 + 55 * (1 + Math.max(-1.0, catchShot.error))
                    if (score < cost) {
                        cost = score
                        best = MaceFlightPlan(shot.scale(1 / 1.5), age, end)
                    }
                }
            }
            return best
        }

        @JvmStatic
        fun airShot(
            v: Vec3,
            target: Vec3,
            elapsed: Int,
            origin: Vec3,
            inherited: Vec3,
            landingAge: Int,
        ): Intercept? {
            var best: Intercept? = null
            for (age in elapsed + 2..<Math.min(landingAge - 1, 38)) {
                val offset: Vec3 = position(v, age).subtract(target)
                if (offset.y < 5 || offset.horizontalDistance() > 2.5) continue
                val shot = entryAt(v, elapsed, origin, inherited, age, age)
                if (shot != null && (best == null || shot.error < best.error)) best = shot
            }
            return best
        }

        private const val MIN_HEIGHT: Double = 0.8

        // The charge is pickable, the pearl isn't. The pearl must cross the top
        // or bottom face during a single tick, not just be inside the volume.
        @JvmStatic
        fun highCatch(v: Vec3, landingAge: Int, floor: Vec3): JumpShot? {
            val peak: Int = apex(v.y)
            // Use the previous 40.73-block launch as the boost baseline. The pearl
            // itself now travels higher to cross the charge faster on the way down.
            val peakRise: Double = position(v, peak).y - floor.y
            val minY: Double =
                floor.y + (if (floor.y < -2) 41 * MIN_HEIGHT - 1.62 else MIN_HEIGHT * peakRise)
            var best: JumpShot? = null
            for (t in Math.max(landingAge + 2, 2)..peak + 65) {
                val start: Vec3 = position(v, t - 1)
                val end: Vec3 = position(v, t)
                if (t > peak && end.y < minY) break
                if (start.y < minY || Math.abs(end.y - start.y) < 0.18) continue
                var origin: Vec3 = floor
                var motion: Vec3 = Vec3.ZERO
                for (j in 0..5) {
                    if (j > 0) {
                        motion =
                            if (j == 1) Vec3(0.0, 0.42f.toDouble(), 0.0)
                            else nextMotion(motion, false)
                        origin = origin.add(motion)
                    }
                    val aim: Vec3 =
                        start
                            .lerp(end, 0.5)
                            .add(0.0, Math.copySign(HALF, end.y - start.y) - CENTER_Y, 0.0)
                            .subtract(origin)
                    // Solve |aim - n * inherited| = speed * n before quantizing to ticks.
                    val dot: Double = aim.dot(motion)
                    val a: Double = 2.25 - motion.lengthSqr()
                    val n: Int =
                        (Math.round((Math.sqrt(dot * dot + a * aim.lengthSqr()) - dot) / a)).toInt()
                    val fire: Int = t - n - 1
                    if (n < 1 || fire - j < landingAge) continue
                    val shot = verticalEntry(v, t, fire, origin, motion)
                    if (shot != null && (best == null || shot.error < best.shot.error)) {
                        best = JumpShot(if (j == 0) -1 else fire - j, fire, origin, motion, shot)
                    }
                }
            }
            return best
        }

        @JvmStatic
        fun verticalEntry(v: Vec3, age: Int, fire: Int, origin: Vec3, motion: Vec3): Intercept? {
            val n: Int = age - fire - 1
            if (n <= 0) return null
            val start: Vec3 = position(v, age - 1)
            val end: Vec3 = position(v, age)
            val diff: Vec3 = end.subtract(start)
            val base: Vec3 = origin.add(motion.scale(n.toDouble())).add(0.0, CENTER_Y, 0.0)
            val mid: Vec3 = start.lerp(end, 0.5).subtract(base)
            val lateral: Vec3 = mid.with(Axis.Y, 0.0)
            val horizontal: Double = lateral.horizontalDistance()
            val radius: Double = 1.5 * n
            var best: Intercept? = null
            for (i in -4..4) {
                val r: Double = horizontal + i * 0.04
                if (r < 0 || r >= radius) continue
                val y: Double = Math.sqrt(radius * radius - r * r)
                if (Math.abs(y - mid.y - Math.copySign(HALF, diff.y)) > Math.abs(diff.y) * 0.5)
                    continue
                val wind: Vec3 = lateral.normalize().scale(r).add(0.0, y, 0.0)
                val center: Vec3 = base.add(wind)
                if (AABB.ofSize(center, 2 * HALF, 2 * HALF, 2 * HALF).clip(start, end).isEmpty())
                    continue
                val chance: Double = entryChance(mid.subtract(wind), diff, SPREAD * n)
                var clearance: Double =
                    Math.min(
                        HALF - Math.abs(mid.x - wind.x) - Math.abs(diff.x) * 0.5,
                        HALF - Math.abs(mid.z - wind.z) - Math.abs(diff.z) * 0.5,
                    )
                clearance =
                    Math.min(
                        clearance,
                        Math.abs(diff.y) * 0.5 - Math.abs(y - mid.y - Math.copySign(HALF, diff.y)),
                    ) - SPREAD * n
                val score: Double = if (clearance > 0.004) 1.1 + clearance else chance
                if (best == null || score > -best.error)
                    best = Intercept(wind.normalize(), age, -score)
            }
            return best
        }

        @JvmStatic
        fun forCatch(target: Vec3, movement: Vec3): MaceFlightPlan? {
            // Aim for the target on descent. Aiming at it at the apex overshoots.
            val peak: Int = apex(1.5 + movement.y)
            val t: Int = peak + (if (movement.y > 0.4) 49 else 21)
            val offset = target.with(Axis.Y, 0.0)
            return solve(offset.scale(travel(peak) / travel(t)), movement)
        }

        // A long charge flight can scatter wider than the projectile hitbox.
        // Instead solve the earliest low arc into melee range and save the charge.
        @JvmStatic
        fun approach(target: Vec3, inherited: Vec3): MaceFlightPlan? {
            val flat: Vec3 = target.with(Axis.Y, 0.0)
            var best: Double = 1.2
            var result: MaceFlightPlan? = null
            for (t in 2..70) {
                val distance: Double = travel(t)
                val y: Double =
                    (target.y + 1.2 + TERMINAL * (t - distance)) / distance - inherited.y
                if (Math.abs(y) >= 1.5) continue
                val horizontal: Vec3 =
                    flat.scale(1 / distance).subtract(inherited.with(Axis.Y, 0.0))
                val shot: Vec3 =
                    horizontal.normalize().scale(Math.sqrt(2.25 - y * y)).with(Axis.Y, y)
                val end: Vec3 = position(shot.add(inherited), t)
                val miss: Double = end.subtract(target).horizontalDistance()
                if (miss >= best) continue
                best = miss
                result = MaceFlightPlan(shot.scale(1 / 1.5), t, end)
                if (miss < 0.45) break
            }
            return result
        }

        @JvmStatic
        fun velocityAfterSample(displacement: Vec3, ticks: Int, gravity: Double): Vec3 {
            val average: Vec3 = displacement.scale(1.0 / ticks)
            if (gravity == 0.0) return average
            // movement(n) = (movement(0) + terminal) * drag^n - terminal
            // The samples measure the moves already completed, so return the velocity for the next
            // move.
            val drag: Double = 0.98f.toDouble()
            val decay: Double = Math.pow(drag, (ticks).toDouble())
            val sum: Double = (1 - decay) / (1 - drag)
            val terminal: Double = gravity * drag / (1 - drag)
            return average.with(
                Axis.Y,
                (displacement.y + ticks * terminal) / sum * decay - terminal,
            )
        }

        // Match a fixed target box to each swept segment, including the time before the throw
        // reaches the server.
        @JvmStatic
        fun directHit(
            initialTarget: TargetStep,
            inherited: Vec3,
            leadTicks: Int,
            eyeHeight: Double,
            reach: Double,
            advance: UnaryOperator<TargetStep>,
        ): MaceFlightPlan? {
            var target = initialTarget
            val boxes = ArrayList<AABB>()
            boxes.add(target.box)
            var best: MaceFlightPlan? = null
            var bestScore: Double = -1.0
            var firstIntercept: Int = 50
            for (t in 1..50) {
                if (t > firstIntercept + 2) break
                while (boxes.size <= leadTicks + t + 3) {
                    target = advance.apply(target)
                    boxes.add(target.box)
                }
                val baseStart: Vec3 = position(inherited, t - 1)
                val baseEnd: Vec3 = position(inherited, t)
                for (offset in -1..1) {
                    val box: AABB = boxes.get(Math.max(0, leadTicks + t + offset))
                    if (box.distanceToSqr(baseEnd) > Math.pow(1.5 * travel(t) + 0.3, 2.0)) continue
                    for (height in -1..1) {
                        val center: Vec3 =
                            box.getCenter().add(0.0, height * box.getYsize() * 0.2, 0.0)
                        val aim: Vec3 =
                            pearlDirection(center.subtract(baseStart), center.subtract(baseEnd), t)
                        val initial: Vec3 = aim.scale(1.5).add(inherited)
                        val lastStep: Int = t + 2
                        val impact =
                            directImpact(initial, boxes, leadTicks, lastStep, eyeHeight, reach)
                        if (impact == null) continue
                        // Prefer shots with room for projectile spread and one tick of snapshot
                        // jitter.
                        var score: Double = -impact.age * 0.05
                        var worst: Int = PEARL_SPREAD_SAMPLES.size
                        for (jitter in -1..1) {
                            val age: Int = Math.max(0, leadTicks + jitter)
                            var hits: Int = 0
                            for (spread in PEARL_SPREAD_SAMPLES) {
                                if (
                                    directImpact(
                                        initial.add(spread),
                                        boxes,
                                        age,
                                        lastStep,
                                        eyeHeight,
                                        reach,
                                    ) != null
                                ) {
                                    hits++
                                }
                            }
                            worst = Math.min(worst, hits)
                            score += if (jitter == 0) 2 * hits else hits
                        }
                        if (worst <= PEARL_SPREAD_SAMPLES.size / 2) continue
                        firstIntercept = Math.min(firstIntercept, t)
                        score += 4 * worst
                        if (score > bestScore) {
                            bestScore = score
                            best = MaceFlightPlan(aim, impact.age, impact.point)
                        }
                    }
                }
            }
            return best
        }

        private fun pearlDirection(from: Vec3, to: Vec3, tick: Int): Vec3 {
            val startRadius: Double = 1.5 * travel(tick - 1)
            val endRadius: Double = 1.5 * travel(tick)
            var low = 0.0
            var high = 1.0
            for (i in 0..<8) {
                val fraction: Double = (low + high) * 0.5
                val radius: Double = startRadius + (endRadius - startRadius) * fraction
                if (from.lerp(to, fraction).lengthSqr() > radius * radius) low = fraction
                else high = fraction
            }
            return from.lerp(to, (low + high) * 0.5).normalize()
        }

        private fun directImpact(
            velocity: Vec3,
            boxes: List<AABB>,
            leadTicks: Int,
            maxAge: Int,
            eyeHeight: Double,
            reach: Double,
        ): PearlImpact? {
            var start: Vec3 = position(velocity, 0)
            for (t in 1..maxAge) {
                val end: Vec3 = position(velocity, t)
                val box: AABB = boxes.get(t + leadTicks)
                // Vanilla clips against the expanded box and requires an entry face on this step.
                val hit =
                    box.inflate(((t - 2) / 20f).coerceIn(0f, 0.3f).toDouble())
                        .clip(start, end)
                        .getOrNull()
                if (hit != null) {
                    return if (box.distanceToSqr(start.add(0.0, eyeHeight, 0.0)) <= reach * reach)
                        PearlImpact(t, hit)
                    else null
                }
                start = end
            }
            return null
        }

        // Aim at the intercept, not the summit. The first three ticks allow the
        // server's spawn velocity to arrive before committing to a jump or throw.
        @JvmStatic
        fun quick(target: Vec3, inherited: Vec3): MaceFlightPlan? {
            return quick(target, inherited, 3, Vec3.ZERO, true)
        }

        @JvmStatic
        fun quick(
            target: Vec3,
            inherited: Vec3,
            earliest: Int,
            origin: Vec3,
            canJump: Boolean,
        ): MaceFlightPlan? {
            return quick(target, inherited, earliest, origin, canJump, false)
        }

        @JvmStatic
        fun quick(
            target: Vec3,
            inherited: Vec3,
            earliest: Int,
            origin: Vec3,
            canJump: Boolean,
            close: Boolean,
        ): MaceFlightPlan? {
            val flat: Vec3 = target.with(Axis.Y, 0.0)
            var best: MaceFlightPlan? = null
            var cost: Double = Double.POSITIVE_INFINITY
            for (t in Math.max(8, ((flat.length() / 1.5)).toInt())..75) {
                if (!(t < cost)) break
                val horizontal: Vec3 =
                    flat.scale(1 / travel(t)).subtract(inherited.with(Axis.Y, 0.0))
                val y2: Double = 2.25 - horizontal.lengthSqr()
                if (y2 <= 0) continue
                val shot: Vec3 = horizontal.with(Axis.Y, Math.sqrt(y2))
                val v: Vec3 = shot.add(inherited)
                val jump =
                    if (canJump) atTick(v, target, earliest, origin, t, close)
                    else
                        runningAt(
                            v,
                            target,
                            earliest,
                            inherited.scale(earliest.toDouble()),
                            inherited,
                            t,
                        )
                if (jump == null || close && !closeRelease(jump.fireAt)) continue
                val score: Double = hitCost(v, target, jump, close)
                if (score < cost) {
                    cost = score
                    best = MaceFlightPlan(shot.scale(1 / 1.5), t, position(v, t))
                }
            }
            return best
        }

        @JvmStatic
        fun quickShot(v: Vec3, target: Vec3, elapsed: Int, origin: Vec3): JumpShot? {
            return quickShot(v, target, elapsed, origin, null)
        }

        @JvmStatic
        fun quickShot(v: Vec3, target: Vec3, elapsed: Int, origin: Vec3, drift: Vec3?): JumpShot? {
            return quickShot(v, target, elapsed, origin, drift, false)
        }

        @JvmStatic
        fun closeRelease(elapsed: Int): Boolean {
            return elapsed >= 8 && elapsed <= 14
        }

        @JvmStatic
        fun quickShot(
            v: Vec3,
            target: Vec3,
            elapsed: Int,
            origin: Vec3,
            drift: Vec3?,
            close: Boolean,
        ): JumpShot? {
            var best: JumpShot? = null
            var cost: Double = Double.POSITIVE_INFINITY
            for (t in elapsed + 2..75) {
                if (!(t < cost)) break
                val jump =
                    if (drift == null) atTick(v, target, elapsed, origin, t, close)
                    else runningAt(v, target, elapsed, origin, drift, t)
                if (jump == null || close && !closeRelease(jump.fireAt)) continue
                val score: Double = hitCost(v, target, jump, close)
                if (score < cost) {
                    cost = score
                    best = jump
                }
            }
            return best
        }

        private fun hitCost(v: Vec3, target: Vec3, jump: JumpShot, close: Boolean): Double {
            val age: Int = jump.shot.age
            val offset: Vec3 = position(v, age).subtract(target)
            // Include the fall to melee reach and penalize shots sensitive to spread.
            return age + Math.sqrt(25 * (offset.y - 3)) + 2 * offset.horizontalDistance()
            +(if (close) 120 else 40) * Math.max(0.0, 1 + jump.shot.error)
        }

        private fun atTick(
            v: Vec3,
            target: Vec3,
            elapsed: Int,
            initialOrigin: Vec3,
            t: Int,
            close: Boolean,
        ): JumpShot? {
            var origin = initialOrigin
            val end: Vec3 = position(v, t)
            if (
                end.y < Math.max(4.0, target.y + 5) ||
                    end.subtract(target).horizontalDistance() >= 2
            )
                return null
            val mid: Vec3 = position(v, t - 1).lerp(end, 0.5)
            var best: JumpShot? = null
            var motion: Vec3 = Vec3.ZERO
            for (j in 0..5) {
                if (j > 0) {
                    motion =
                        if (j == 1) Vec3(0.0, 0.42f.toDouble(), 0.0) else nextMotion(motion, false)
                    origin = origin.add(motion)
                }
                val aim: Vec3 = mid.subtract(origin)
                val dot: Double = aim.dot(motion)
                val a: Double = 2.25 - motion.lengthSqr()
                val steps: Int =
                    (Math.round((Math.sqrt(dot * dot + a * aim.lengthSqr()) - dot) / a)).toInt()
                val fire: Int = t - steps - 1
                if (fire - j < elapsed || close && !closeRelease(fire)) continue
                val shot = entryAt(v, fire, origin, motion, t, t)
                if (shot != null && (best == null || shot.error < best.shot.error)) {
                    best = JumpShot(if (j == 0) -1 else fire - j, fire, origin, motion, shot)
                }
            }
            return best
        }

        // When the player controls movement, keep the current velocity only until
        // the next update. The wind charge also inherits that velocity on release.

        private fun runningAt(
            v: Vec3,
            target: Vec3,
            elapsed: Int,
            origin: Vec3,
            motion: Vec3,
            t: Int,
        ): JumpShot? {
            val end: Vec3 = position(v, t)
            if (
                end.y < Math.max(4.0, target.y + 5) ||
                    end.subtract(target).horizontalDistance() >= 2
            )
                return null
            val mid: Vec3 = position(v, t - 1).lerp(end, 0.5)
            val relative: Vec3 =
                mid.subtract(origin).subtract(motion.scale((t - 1 - elapsed).toDouble()))
            val fire: Int = t - 1 - (Math.round(relative.length() / 1.5)).toInt()
            if (fire < elapsed) return null
            val from: Vec3 = origin.add(motion.scale((fire - elapsed).toDouble()))
            val shot = entryAt(v, fire, from, motion, t, t)
            return if (shot == null) null else JumpShot(-1, fire, from, motion, shot)
        }

        // ThrowableProjectile applies gravity before multiplying by a float, then moves.
        private val DRAG: Double = 0.99f.toDouble()
        private val TERMINAL: Double = 0.03 * DRAG / (1 - DRAG)
        private val HALF: Double = 0.3125 / 2 + 0.3f
        private val CENTER_Y: Double = 0.3125 / 2 - 0.15f
        private val SPREAD: Double = 1.5 * 0.0172275
        private val PEARL_SPREAD_SAMPLES: Array<Vec3> =
            arrayOf(
                Vec3.ZERO,
                Vec3(SPREAD, 0.0, 0.0),
                Vec3(-SPREAD, 0.0, 0.0),
                Vec3(0.0, SPREAD, 0.0),
                Vec3(0.0, -SPREAD, 0.0),
                Vec3(0.0, 0.0, SPREAD),
                Vec3(0.0, 0.0, -SPREAD),
                Vec3(SPREAD, SPREAD, SPREAD),
                Vec3(SPREAD, SPREAD, -SPREAD),
                Vec3(SPREAD, -SPREAD, SPREAD),
                Vec3(SPREAD, -SPREAD, -SPREAD),
                Vec3(-SPREAD, SPREAD, SPREAD),
                Vec3(-SPREAD, SPREAD, -SPREAD),
                Vec3(-SPREAD, -SPREAD, SPREAD),
                Vec3(-SPREAD, -SPREAD, -SPREAD),
            )
        private val AXES: Array<Axis> = Axis.values()

        // Vanilla Player.causeFallDamage caps the fall at the height of the wind
        // impact. A pearl teleport or a new launch invalidates this cap.
        @JvmStatic
        fun needsClutch(
            peakY: Double,
            windImpactY: Double,
            landingY: Double,
            safe: Double,
            multiplier: Double,
        ): Boolean {
            val drop: Double = Math.min(peakY, windImpactY) - landingY
            return (drop + 1e-6 - safe) * multiplier >= 1
        }

        @JvmStatic
        fun clutchWindow(
            initialHeight: Double,
            eyeHeight: Double,
            inheritedY: Double,
            initialNextY: Double,
        ): Boolean {
            var height = initialHeight
            var nextY = initialNextY
            // The charge starts at the eye and inherits the last completed step.
            // Aim to burst one movement tick before ground contact.
            val steps: Int = (Math.ceil((height + eyeHeight) / (1.5 - inheritedY))).toInt()
            if (steps > 4) return false
            for (tick in 0..<steps) {
                height += nextY
                nextY = (nextY - 0.08) * 0.98f
            }
            return height + nextY <= 0.15
        }

        @JvmStatic
        fun preferEmpty(
            ticks: Int,
            swordDelay: Double,
            emptyDelay: Double,
            charge: Double,
            empty: Boolean,
        ): Boolean {
            // On an item change the next player tick resets attack strength. Keep the current
            // hand if switching would leave less charge at impact, even when neither can fill.
            val afterSwitch: Double = Math.max(0.0, ticks - 0.5)
            if (empty) return afterSwitch < swordDelay
            val sword: Double = Math.min(1.0, charge + ticks / swordDelay)
            return Math.min(1.0, afterSwitch / emptyDelay) > sword
        }

        @JvmStatic
        fun arrived(eye: Vec3, launch: Vec3, destination: Vec3): Boolean {
            return eye.subtract(launch).subtract(destination).horizontalDistance() < 6
        }

        private fun travel(t: Int): Double {
            return DRAG * (1 - Math.pow(DRAG, (t).toDouble())) / (1 - DRAG)
        }

        @JvmStatic
        fun position(initialVelocity: Vec3, t: Int): Vec3 {
            val travel: Double = travel(t)
            return initialVelocity.scale(travel).add(0.0, -0.1 - TERMINAL * (t - travel), 0.0)
        }

        @JvmStatic
        fun initialVelocity(observed: Vec3, ticks: Int): Vec3 {
            return observed
                .add(0.0, TERMINAL, 0.0)
                .scale(1 / Math.pow(DRAG, (ticks).toDouble()))
                .add(0.0, -TERMINAL, 0.0)
        }

        @JvmStatic
        fun apex(vy: Double): Int {
            return if (vy <= 0) 0
            else (Math.floor(Math.log(TERMINAL / (vy + TERMINAL)) / Math.log(DRAG))).toInt()
        }

        @JvmStatic
        fun solve(offset: Vec3, inherited: Vec3): MaceFlightPlan? {
            var t: Int = apex(1.5 + inherited.y)
            for (i in 0..<5) {
                if (!(t > 0)) break
                val x: Double = offset.x / travel(t) - inherited.x
                val z: Double = offset.z / travel(t) - inherited.z
                val vertical: Double = 2.25 - x * x - z * z
                if (vertical <= 0) return null
                val shot: Vec3 = Vec3(x, Math.sqrt(vertical), z)
                val velocity: Vec3 = shot.add(inherited)
                val next: Int = apex(velocity.y)
                if (next == t) return MaceFlightPlan(shot.scale(1 / 1.5), t, position(velocity, t))
                t = next
            }
            return null
        }

        // Every tick of delay changes the reachable radius by 1.5 blocks. Search nearby
        // drop points which the player can steer back from during the descent.
        @JvmStatic
        fun choose(target: Vec3, movement: Vec3, next: Vec3, grounded: Boolean): MaceFlightPlan? {
            val candidate = search(target, movement, next, grounded)
            return if (candidate == null) null else candidate.plan
        }

        @JvmStatic
        fun nextMotion(motion: Vec3, grounded: Boolean): Vec3 {
            return if (grounded) Vec3(motion.x * 0.546, 0.0, motion.z * 0.546)
            else airMotion(motion, 0.08)
        }

        @JvmStatic
        fun airMotion(motion: Vec3, gravity: Double): Vec3 {
            return motion
                .multiply(0.91f.toDouble(), 0.98f.toDouble(), 0.91f.toDouble())
                .add(0.0, -gravity * 0.98f, 0.0)
        }

        @JvmStatic
        fun landing(
            origin: Vec3,
            initialNext: Vec3,
            initialHeight: Double,
            elapsed: Int,
        ): Landing? {
            var next = initialNext
            var height = initialHeight
            var floor: Vec3 = origin.add(0.0, -height, 0.0)
            for (i in 1..36) {
                floor = floor.add(next.x, 0.0, next.z)
                height += next.y
                if (height <= 0) return Landing(elapsed + i, floor)
                next = nextMotion(next, false)
            }
            return null
        }

        // Choose the pearl release before the player reaches the top. Rescore the
        // predicted landing against the measured pearl velocity after it spawns.
        @JvmStatic
        fun boost(
            initialTarget: Vec3,
            initialMovement: Vec3,
            initialNext: Vec3,
            initialHeight: Double,
            maxWait: Int,
        ): Boost? {
            var target = initialTarget
            var movement = initialMovement
            var next = initialNext
            var height = initialHeight
            var best: Boost? = null
            var score: Double = Double.POSITIVE_INFINITY
            val simulateJump: Boolean = height > 0
            for (i in 0..maxWait) {
                if (!(movement.y > 0)) break
                val early = search(target, movement, next, false)
                if (early != null && early.cost < score) {
                    best = Boost(i, early.plan)
                    score = early.cost
                }
                val floor: Landing? =
                    if (simulateJump) landing(Vec3.ZERO, next, height, 0) else null
                val axis: Vec3 = Vec3(target.x, 0.0, target.z).normalize()
                for (step in 0..26) {
                    if (!(floor != null)) break
                    val extra: Double = step * 0.25
                    val plan = solve(target.add(axis.scale(extra)), movement)
                    if (plan == null) continue
                    val v: Vec3 = plan.pearl.scale(1.5).add(movement)
                    val jump = jumpShot(v, floor.age, floor.eye)
                    if (jump == null) continue
                    // Test both sides of the drag-dependent apex tick boundary.
                    // A plan that only works at exactly the mean launch speed is brittle.
                    var cost: Double = 0.5 * jump.shot.error + extra * extra * 0.0007
                    for (side in -1..1 step 2) {
                        val sample =
                            jumpShot(v.add(0.0, side * SPREAD * 0.5, 0.0), floor.age, floor.eye)
                        if (sample != null) cost += 0.25 * sample.shot.error
                    }
                    if (cost < score) {
                        score = cost
                        best = Boost(i, plan)
                    }
                }
                height += next.y
                target = target.subtract(next)
                movement = next
                next = nextMotion(next, false)
            }
            return best
        }

        // A normal jump after landing trades a few ticks of waiting for a shorter
        // charge flight. Each extra flight tick increases the width of the spread.
        @JvmStatic
        fun jumpShot(velocity: Vec3, landingAge: Int, floorEye: Vec3): JumpShot? {
            var best: JumpShot? = null
            for (wait in 0..4) {
                var origin: Vec3 = floorEye
                var motion: Vec3 = Vec3(0.0, 0.42f.toDouble(), 0.0)
                for (tick in 1..3) {
                    origin = origin.add(motion)
                    val fire: Int = landingAge + wait + tick
                    val shot = intercept(velocity, fire, origin, motion)
                    if (
                        shot != null &&
                            shot.age == apex(velocity.y) &&
                            (best == null || shot.error < best.shot.error)
                    ) {
                        best = JumpShot(landingAge + wait, fire, origin, motion, shot)
                    }
                    motion = nextMotion(motion, false)
                }
            }
            return best
        }

        private fun search(
            target: Vec3,
            movement: Vec3,
            next: Vec3,
            grounded: Boolean,
        ): Candidate? {
            val axis: Vec3 = Vec3(target.x, 0.0, target.z).normalize()
            var best: MaceFlightPlan? = null
            var score: Double = Double.POSITIVE_INFINITY
            for (step in -8..(if (grounded) 16 else 21)) {
                val correction: Double = 0.25 * step
                if (target.horizontalDistance() + correction < 0.5) continue
                val plan = solve(target.add(axis.scale(correction)), movement)
                if (plan == null) continue
                val velocity: Vec3 = plan.pearl.scale(1.5).add(movement)
                var displacement: Vec3 = Vec3.ZERO
                var motion: Vec3 = next
                for (dt in 1..(if (grounded) 26 else 16)) {
                    displacement = displacement.add(motion)
                    if (dt >= 4) {
                        val shot = intercept(velocity, dt, displacement, motion)
                        if (shot != null) {
                            val value: Double = shot.error + correction * correction * 0.0006
                            if (value < score) {
                                best = plan
                                score = value
                            }
                        }
                    }
                    motion = nextMotion(motion, grounded)
                }
            }
            return if (best == null) null else Candidate(best, score)
        }

        // CDF of the difference of two independent uniform samples (RandomSource.triangle).
        private fun cumulative(x: Double): Double {
            val tail: Double = Math.max(0.0, 1 - Math.abs(x))
            return if (x < 0) 0.5 * tail * tail else 1 - 0.5 * tail * tail
        }

        private fun mass(offset: Double, half: Double, spread: Double): Double {
            return cumulative((offset + half) / spread) - cumulative((offset - half) / spread)
        }

        // Integrate the swept leading faces. With diagonal motion either face can be
        // entered first. Their volumes only meet at the edges, so their masses add.
        @JvmStatic
        fun entryChance(mid: Vec3, diff: Vec3, spread: Double): Double {
            var chance: Double = 0.0
            for (axis in AXES) {
                val delta: Double = diff.get(axis)
                if (Math.abs(delta) < 1e-7) continue
                for (part in -1..1 step 2) {
                    val face: Double =
                        mid.get(axis) + Math.copySign(HALF, delta) + part * delta * 0.25
                    var probability: Double = mass(face, Math.abs(delta) * 0.25, spread)
                    for (a in AXES) {
                        if (a != axis)
                            probability *=
                                mass(mid.get(a) + part * 0.25 * diff.get(a), HALF, spread)
                    }
                    chance += probability
                }
            }
            return chance
        }

        // The pearl moves first. Target the leading face, as a ray starting inside the box
        // does not register entry. The charge is 0.3125 wide with a 0.3 projectile margin.
        @JvmStatic
        fun intercept(velocity: Vec3, elapsed: Int, windOrigin: Vec3, inherited: Vec3): Intercept? {
            val peak: Int = apex(velocity.y)
            return entryAt(velocity, elapsed, windOrigin, inherited, peak - 1, peak + 1)
        }

        @JvmStatic
        fun entryAt(
            velocity: Vec3,
            elapsed: Int,
            windOrigin: Vec3,
            inherited: Vec3,
            first: Int,
            last: Int,
        ): Intercept? {
            val peak: Int = (first + last) / 2
            var best: Intercept? = null
            for (t in first..last) {
                val steps: Int = t - elapsed - 1
                if (steps <= 0) continue
                val start: Vec3 = position(velocity, t - 1)
                val end: Vec3 = position(velocity, t)
                val mid: Vec3 = start.lerp(end, 0.5)
                val diff: Vec3 = end.subtract(start)
                val base: Vec3 = windOrigin.add(inherited.scale(steps.toDouble()))
                val radius: Double = 1.5 * steps
                if (Math.abs(mid.distanceTo(base) - radius) > 0.85) continue
                for (axis in AXES) {
                    val delta: Double = diff.get(axis)
                    if (Math.abs(delta) < 0.001) continue
                    // Fix the entry axis and solve the two remaining coordinates on the speed
                    // sphere.
                    val relative: Vec3 = mid.subtract(base)
                    val fixed: Double = relative.get(axis) + Math.copySign(HALF, delta)
                    -(if (axis == Axis.Y) CENTER_Y else 0.0)
                    val perpendicular: Vec3 = relative.with(axis, 0.0)
                    val radiusSq: Double = radius * radius - fixed * fixed
                    if (radiusSq < 0 || perpendicular.lengthSqr() < 1e-9) continue
                    // For a diagonal pearl, bias the second horizontal axis too. Keep
                    // the first entry point fixed and solve Y again at constant speed.
                    val side: Axis = if (axis == Axis.X) Axis.Z else Axis.X
                    val samples: Int =
                        if (axis != Axis.Y && Math.abs(diff.get(side)) > 0.04) 3 else 1
                    val closest: Vec3 =
                        perpendicular.normalize().scale(Math.sqrt(radiusSq)).with(axis, fixed)
                    for (k in 0..<samples) {
                        var wind: Vec3 = closest
                        if (k > 0) {
                            val across: Double =
                                relative.get(side) + Math.copySign(0.15 * k, diff.get(side))
                            if (across * across >= radiusSq) continue
                            wind =
                                wind
                                    .with(side, across)
                                    .with(Axis.Y, Math.sqrt(radiusSq - across * across))
                        }
                        val center: Vec3 = base.add(wind).add(0.0, CENTER_Y, 0.0)
                        val box = AABB.ofSize(center, 2 * HALF, 2 * HALF, 2 * HALF)
                        if (box.clip(start, end).isEmpty()) continue
                        val chance: Double = entryChance(mid.subtract(center), diff, SPREAD * steps)
                        val error: Double = 0.25 * Math.abs(t - peak) - chance
                        if (best == null || error < best.error)
                            best = Intercept(wind.scale(1 / radius), t, error)
                    }
                }
            }
            return best
        }
    }
}
