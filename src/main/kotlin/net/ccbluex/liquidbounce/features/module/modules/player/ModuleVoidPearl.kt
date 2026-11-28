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
package net.ccbluex.liquidbounce.features.module.modules.player

import net.ccbluex.liquidbounce.event.events.GameTickEvent
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.block.canStandOn
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.findClosestSlot
import net.ccbluex.liquidbounce.utils.inventory.useHotbarSlotOrOffhand
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.render.trajectory.PearlShotSolver
import net.ccbluex.liquidbounce.utils.world.LandingSpot
import net.ccbluex.liquidbounce.utils.world.LandingSpots
import net.ccbluex.liquidbounce.utils.world.LevelLandingProbe
import net.minecraft.client.player.LocalPlayer
import net.minecraft.core.BlockPos
import net.minecraft.util.Mth
import net.minecraft.world.item.Items
import net.minecraft.world.phys.Vec3

/**
 * Void pearl rescue
 *
 * Catches a fall with an ender pearl. A fall is caught once the drop to the ground below reaches [minFallDistance],
 * or at once when there is no ground below within [scanDepth] - the void case.
 *
 * The first choice is a full 3x3 platform around where the player last stood; the fallback is the nearest ground. Every
 * candidate is flown before it is chosen, so a wall or an unreachable ledge does not consume a pearl.
 *
 * The server throws along the player's actual rotation. A shot is therefore held until the silent turn has arrived,
 * and re-solved each tick while it waits: the player keeps falling, and an angle computed at a higher position is not a
 * valid answer at the lower one.
 */
object ModuleVoidPearl : ClientModule(
    "VoidPearl",
    ModuleCategories.PLAYER,
    aliases = listOf("FallPearl", "PearlSave"),
) {

    /** How far the ground below has to be before the fall is caught, in blocks. */
    private val minFallDistance by float("MinFallDistance", 8f, 3f..64f, "m")

    /** How far around the platform last stood on the first choice may look. */
    private val platformRadius by int("PlatformRadius", 5, 1..16, "blocks")

    /** How far the fallback may look for any land, measured horizontally. */
    private val groundRadius by int("GroundRadius", 24, 4..64, "blocks")

    /** How far down a column is searched before it counts as void. */
    private val scanDepth by int("ScanDepth", 48, 8..128, "blocks")

    /** Ticks the pearl's hotbar slot stays chosen; the quarter-second lock the rescue needs. */
    private val slotLock by int("SlotLock", 5, 1..20, "ticks")

    /** How many spots per source are flown before giving up. */
    private val attempts by int("Attempts", 6, 1..16, "spots")

    /** Where the player last stood, which is what the first choice aims at. */
    private var lastGround: Vec3? = null

    /** Set once a pearl has left the hand, so one fall is not thrown at twice. */
    private var thrown = false

    /** The spot being lined up. Its rotation is recomputed every tick, not kept. */
    private var pending: BlockPos? = null

    @Suppress("unused")
    private val worldChangeHandler = handler<WorldChangeEvent> {
        reset()
    }

    @Suppress("unused")
    private val tickHandler = handler<GameTickEvent> {
        if (!inGame) return@handler
        val player = player

        if (player.onGround()) {
            // `onGround` remains true during the tick a teleport arrives on. Only remember an actual stance on solid
            // ground, or the first choice would be a point in mid-air where the player was teleported from.
            if (player.blockPosition().below().canStandOn()) lastGround = player.position()
            clearPlan()
            return@handler
        }
        if (thrown || !isFalling(player)) return@handler

        // Offhand and hotbar both count. A player who carries the rescue pearl off-hand is exactly who this is for.
        val slot = Slots.OffhandWithHotbar.findClosestSlot(Items.ENDER_PEARL) ?: return@handler

        // The threshold is the drop *below* the player, not the fall so far: once the ground is more than
        // `minFallDistance` away there is no catching it with legs, and the pearl is spent. Measured on the first
        // airborne tick, so a short hop never fires and a real fall fires while there is still height to spare.
        if (!deepEnough()) return@handler

        val shot = ensurePlan() ?: return@handler
        aimAndThrow(slot, shot.rotation)
    }

    /** The solved shot for the current fall, kept until the player has fallen far enough to invalidate it. */
    private var plan: PearlShotSolver.Shot? = null

    /** Where the plan was solved, so it can be discarded when that is no longer the player's position. */
    private var planX = 0.0
    private var planY = 0.0
    private var planZ = 0.0

    /**
     * Returns the plan, solving it if there is none or the player has moved away from where it was solved.
     *
     * A plan is good for a couple of blocks of fall: the pearl is thrown from the eye, so a small change of height
     * changes the arc by very little, and re-solving every tick would spend the whole fall recalculating. It is solved
     * *before* the rescue is allowed to fire, which is what takes the search out of the critical moment.
     */
    private fun ensurePlan(): PearlShotSolver.Shot? {
        val player = player
        val current = plan
        if (current != null) {
            val moved = player.position().subtract(planX, planY, planZ).lengthSqr()
            if (moved < PLAN_TOLERANCE * PLAN_TOLERANCE) return current
        }
        val target = findTarget() ?: run {
            clearPlan()
            return null
        }
        val solved = PearlShotSolver.solve(player, PearlShotSolver.Landing(target)) ?: run {
            clearPlan()
            return null
        }
        plan = solved
        planX = player.x
        planY = player.y
        planZ = player.z
        return solved
    }

    private fun clearPlan() {
        plan = null
        thrown = false
    }

    /**
     * Whether the ground below is further than [minFallDistance], or absent altogether.
     *
     * This is the rescue's own condition, not a distance fallen: the pearl has to be in the air long enough to arrive,
     * so what matters is how much room is left below the player, not how far they have already dropped.
     */
    private fun deepEnough(): Boolean {
        val player = player
        val feetY = Mth.floor(player.y)
        val floorY = feetY - scanDepth
        val probe = LevelLandingProbe(player.level())
        val ground = probe.standableY(Mth.floor(player.x), Mth.floor(player.z), feetY - 1, floorY)
        return ground == null || feetY - ground >= minFallDistance
    }

    /** A fall a pearl can interrupt: airborne, moving down, and not inside a flight the player controls. */
    private fun isFalling(player: LocalPlayer): Boolean {
        if (player.isFallFlying || player.abilities.flying || player.isPassenger) return false
        if (player.isDeadOrDying || player.health <= 0f) return false
        // `fallDistance` covers the first tick of a step off a ledge, where `deltaMovement` is still zero or still
        // pointing up from the jump that carried the player over the edge.
        return player.deltaMovement.y < 0.0 || player.fallDistance > 0f
    }

    /** Finds the first reachable spot, preferring the platform the player last stood on. */
    private fun findTarget(): BlockPos? {
        val player = player
        val feetY = Mth.floor(player.y)
        val floorY = feetY - scanDepth
        val probe = LevelLandingProbe(player.level())
        val fromPlatform = lastGround?.let { groundPos ->
            LandingSpots.candidates(
                groundPos.x, groundPos.z, platformRadius, feetY, floorY, requirePlatform = true, probe = probe,
            )
        }.orEmpty().take(attempts)
        val fromGround = LandingSpots.candidates(
            player.x, player.z, groundRadius, feetY, floorY, requirePlatform = false, probe = probe,
        ).take(attempts)

        // Both sources keep their own budget, so a large platform cannot starve the nearest-ground fallback.
        return (fromPlatform + fromGround).firstOrNull { spot ->
            PearlShotSolver.solve(player, PearlShotSolver.Landing(BlockPos(spot.x, spot.y, spot.z))) != null
        }?.pos
    }

    /**
     * Keeps the silent turn pointed at [rotation] and throws once the server has arrived there.
     *
     * The empty processor list is deliberate. The user's ordinary smoothing would take several ticks to turn, and a
     * short fall is over before the aim arrives - which is why a rescue could satisfy all its conditions and never
     * throw. Movement correction is off so the player's own steering is not changed by the silent turn.
     */
    private fun aimAndThrow(slot: HotbarItemSlot, rotation: Rotation) {
        RotationManager.setRotationTarget(
            RotationTarget(rotation, processors = emptyList(), movementCorrection = MovementCorrection.OFF),
            Priority.IMPORTANT_FOR_PLAYER_LIFE,
            this,
        )
        if (RotationManager.serverRotation.directionAngleTo(rotation) > AIM_TOLERANCE) return
        useHotbarSlotOrOffhand(slot, slotLock, rotation.yaw, rotation.pitch)
        pending = null
        thrown = true
    }

    override fun onDisabled() {
        reset()
    }

    private fun reset() {
        lastGround = null
        clearPlan()
    }

    /** How far the player may fall before a solved shot is recalculated, in blocks. */
    private const val PLAN_TOLERANCE = 2.5

    /** Degrees the server rotation may differ from the shot before the pearl is released. */
    private const val AIM_TOLERANCE = 1.0f
}
