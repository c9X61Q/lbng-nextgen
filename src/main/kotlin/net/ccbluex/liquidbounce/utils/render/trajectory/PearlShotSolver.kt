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
package net.ccbluex.liquidbounce.utils.render.trajectory

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.Entity
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import kotlin.math.abs

/**
 * A pearl shot solved by flying it, not by trusting an analytic equation.
 *
 * A ground landing sits on a block's top face, and that is exactly where a point-target solver is most likely to reject
 * a pearl which actually touches down. This solver first samples the whole useful arc, then bisects the pitch between a
 * shot which falls short and one which overshoots. It accepts only a simulated landing on the target's top face.
 */
internal object PearlShotSolver {

    /** Where a pearl has to arrive: on top of [blockPos]. */
    data class Landing(val blockPos: BlockPos) {
        val aim: Vec3 get() = Vec3(blockPos.x + 0.5, blockPos.y + 1.0, blockPos.z + 0.5)
    }

    data class Shot(val rotation: Rotation, val simulation: TrajectoryInfoRenderer.SimulationResult)

    private data class Probe(val pitch: Float, val range: Double, val shot: Shot?)

    /**
     * Finds a shot which reaches [target] from the owner's current eye position.
     *
     * Player momentum is excluded: the player is allowed to move after the click, and an inherited sideways velocity
     * would move the pearl off the line that was just chosen.
     */
    fun solve(owner: Entity, target: Landing, maxTicks: Int = 200): Shot? {
        val horizontal = Rotation.lookingAt(target.aim, owner.eyePosition)
        val forward = horizontal.directionVector
        val targetRange = owner.eyePosition.subtract(target.aim).horizontalDistance()
        val probes = ArrayList<Probe>()

        for (pitch in INITIAL_PITCHES) {
            val probe = probe(owner, target, horizontal.yaw, pitch, maxTicks)
            if (probe.shot != null) return probe.shot
            probes += probe
        }

        // Bisect a bracket of pitches whose landing ranges straddle the target. It works with terrain collisions too:
        // a wall is simply an early landing, so the search still moves in the right direction and the final acceptance
        // rejects it if no pearl can reach the selected block.
        // The pair nearest to the target's own direction is searched first. Searching an extreme bracket first can
        // return a near-vertical lob even when an ordinary throw would have reached the point.
        val pairs = probes.indices.flatMap { first ->
            (first + 1 until probes.size).map { second ->
                (minOf(abs(probes[first].pitch - horizontal.pitch), abs(probes[second].pitch - horizontal.pitch))) to
                    (first to second)
            }
        }.sortedBy { it.first }
        for ((_, indices) in pairs) {
            val first = indices.first
            val second = indices.second
            run {
                val low = probes[first]
                val high = probes[second]
                if (low.range <= targetRange && high.range <= targetRange) continue
                if (low.range >= targetRange && high.range >= targetRange) continue

                val shot = bisect(owner, target, horizontal.yaw, low, high, targetRange, maxTicks)
                if (shot != null) return shot
            }
        }

        // Directly above or below has no meaningful horizontal range. A steep arc is then the actual route.
        if (targetRange < 0.2) {
            return probe(owner, target, horizontal.yaw, 85f, maxTicks).shot
        }
        return null
    }

    private fun bisect(
        owner: Entity,
        target: Landing,
        yaw: Float,
        low: Probe,
        high: Probe,
        targetRange: Double,
        maxTicks: Int,
    ): Shot? {
        var left = low
        var right = high
        repeat(18) {
            val middle = (left.pitch + right.pitch) * 0.5f
            val probe = probe(owner, target, yaw, middle, maxTicks)
            if (probe.shot != null) return probe.shot
            if (probe.range < targetRange) {
                if (left.range < targetRange) left = probe else right = probe
            } else {
                if (left.range >= targetRange) left = probe else right = probe
            }
        }
        return null
    }

    /** Flies one pitch and records its forward range, regardless of which block stopped it. */
    private fun probe(
        owner: Entity,
        target: Landing,
        yaw: Float,
        pitch: Float,
        maxTicks: Int,
    ): Probe {
        val rotation = Rotation(yaw, pitch)
        val simulation = trajectory(owner, rotation).runSimulation(maxTicks)
        val shot = accepted(simulation, target, rotation)
        val landing = (simulation.hitResult as? BlockHitResult)?.location
        val forward = Rotation(rotation.yaw, 0f).directionVector
        val offset = landing?.subtract(owner.eyePosition)
        val range = if (offset == null) 0.0 else offset.x * forward.x + offset.z * forward.z
        return Probe(pitch, range, shot)
    }

    /** A shot counts only when it lands on the top face of the chosen block. */
    private fun accepted(
        simulation: TrajectoryInfoRenderer.SimulationResult,
        target: Landing,
        rotation: Rotation,
    ): Shot? {
        val hit = simulation.hitResult as? BlockHitResult ?: return null
        if (hit.direction != Direction.UP) return null
        if (abs(hit.location.y - target.aim.y) > 0.5) return null

        val distance = hit.location.subtract(target.aim).horizontalDistance()
        if (hit.blockPos != target.blockPos && distance > HORIZONTAL_TOLERANCE) return null
        return Shot(rotation, simulation)
    }

    private fun trajectory(owner: Entity, rotation: Rotation): TrajectoryInfoRenderer =
        TrajectoryInfoRenderer.getHypotheticalTrajectory(
            simulationOwner = owner,
            trajectoryInfo = TrajectoryInfo.GENERIC.copy(copiesPlayerVelocity = false),
            trajectoryType = TrajectoryType.ENDER_PEARL,
            rotation = rotation,
        )

    private val INITIAL_PITCHES = listOf(-85f, -65f, -45f, -25f, -10f, 0f, 10f, 25f, 45f, 65f, 85f)
    private const val HORIZONTAL_TOLERANCE = 1.2
}
