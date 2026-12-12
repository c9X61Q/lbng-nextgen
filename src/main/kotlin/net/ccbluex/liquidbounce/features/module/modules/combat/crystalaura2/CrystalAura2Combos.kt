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
package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2

import net.ccbluex.liquidbounce.event.EventListener
import net.ccbluex.liquidbounce.features.module.MinecraftShortcuts
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2.ComboMode
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2.Stage
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.block.stateOrEmpty
import net.ccbluex.liquidbounce.utils.client.SilentHotbar
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.findClosestSlot
import net.ccbluex.liquidbounce.utils.inventory.useHotbarSlotOrOffhand
import net.ccbluex.liquidbounce.utils.item.isSword
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.render.trajectory.PearlShotSolver
import net.ccbluex.liquidbounce.utils.world.respawnAnchorWorks
import net.minecraft.core.BlockPos
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RespawnAnchorBlock
import net.minecraft.world.level.block.state.BlockState

@Suppress("TooManyFunctions")
internal object CrystalAura2Combos : MinecraftShortcuts {

    private var mode = ModuleCrystalAura2.ComboMode.None
    private var targetId = -1
    private var startedAt = 0L
    private var lastActionAt = 0L
    private var retryAt = 0L

    private var swordHitAt = 0L
    private var swordHitHeight = 0.0
    private var swordLiftObserved = false
    private var swordCrystalBroke = false

    private var anchor: BlockPos? = null
    private var guard: BlockPos? = null
    private var detonationRequested = false
    private var explodedAt = 0L
    private var pearlThrown = false
    private var complete = false
    private var anchorFollowUpFinished = false

    internal fun tick(target: LivingEntity?, selectedMode: ComboMode): Stage? {
        val selectedTarget = target?.id ?: -1
        if (mode != selectedMode || targetId != selectedTarget && !ownsAnchorSequence(selectedMode)) {
            resetSequence(selectedMode, selectedTarget)
        }
        if (complete) return null

        val now = System.nanoTime()
        if (selectedMode == ComboMode.SwordCrystal && target != null) {
            updateSwordWindow(target, now)
            if (swordHitAt == 0L && target.distanceToSqr(player) > SWORD_REACH * SWORD_REACH) {
                startedAt = 0L
                return if (Slots.Hotbar.findClosestSlot { it.isSword } == null) Stage.NoSword else Stage.Waiting
            }
        }
        if (now < retryAt) return Stage.Waiting
        if (startedAt == 0L) startedAt = now
        val config = ModuleCrystalAura2.Combo
        val duration = if (explodedAt == 0L) {
            config.maxDuration.get().toLong()
        } else {
            maxOf(config.maxDuration.get().toLong(), MIN_ANCHOR_FOLLOW_UP_MS + config.anchorSettleDelay.get())
        }
        if (!swordLiftObserved && elapsedMs(startedAt, now) >= duration) {
            if (ownsAnchorSequence(selectedMode)) {
                complete = true
                return null
            }
            resetSequence(selectedMode, selectedTarget)
            retryAt = now + ModuleCrystalAura2.Combo.retryDelay.get() * NANOS_PER_MS
            return Stage.TimedOut
        }

        return when (selectedMode) {
            ComboMode.None -> null
            ComboMode.SwordCrystal -> target?.let { swordCrystal(it, now) }
            ComboMode.AnchorPearlCrystal -> anchorPearlCrystal(target, now)
        }.also { if (it == Stage.Acting) startedAt = now }
    }

    internal fun reset() {
        resetSequence(ComboMode.None, -1)
    }

    internal fun onCrystalBroke() {
        if (mode == ComboMode.AnchorPearlCrystal && complete) anchorFollowUpFinished = true
        if (swordHitAt != 0L) {
            swordCrystalBroke = true
            startedAt = System.nanoTime()
        }
    }

    internal fun ownsAnchorSequence(selectedMode: ComboMode): Boolean =
        mode == ComboMode.AnchorPearlCrystal && mode == selectedMode && !anchorFollowUpFinished &&
            (detonationRequested || explodedAt != 0L || complete)

    internal fun awaitingSwordFollowUp(): Boolean = swordHitAt != 0L

    internal fun keepsTarget(target: LivingEntity, selectedMode: ComboMode): Boolean =
        mode == selectedMode && targetId == target.id && (swordHitAt != 0L || anchor != null && !complete)

    private fun updateSwordWindow(target: LivingEntity, now: Long) {
        if (swordHitAt == 0L) return
        if (swordLiftObserved) {
            if (!target.onGround() || target.deltaMovement.y > LIFT_THRESHOLD) return
        } else {
            if (!target.onGround() &&
                (target.y - swordHitHeight > LIFT_THRESHOLD || target.deltaMovement.y > LIFT_THRESHOLD)
            ) {
                swordLiftObserved = true
                return
            }
            if (!swordCrystalBroke || elapsedMs(swordHitAt, now) < LIFT_CONFIRMATION_MS) return
        }

        swordHitAt = 0L
        swordLiftObserved = false
        swordCrystalBroke = false
        startedAt = 0L
        lastActionAt = 0L
        retryAt = now + ModuleCrystalAura2.Combo.retryDelay.get() * NANOS_PER_MS
    }

    private fun swordCrystal(target: LivingEntity, now: Long): Stage? {
        if (swordHitAt != 0L) {
            return if (elapsedMs(swordHitAt, now) >= ModuleCrystalAura2.Combo.swordCrystalDelay.get()) {
                null
            } else {
                Stage.Waiting
            }
        }
        if (!actionReady(now)) return Stage.Waiting
        if (target.distanceToSqr(player) > SWORD_REACH * SWORD_REACH) return Stage.OutOfRange
        val sword = Slots.Hotbar.findClosestSlot { it.isSword } ?: return Stage.NoSword
        val rotation = Rotation.lookingAt(
            target.position().add(0.0, target.eyeHeight * 0.6, 0.0),
            player.eyePosition,
        )
        requestTurn(rotation)
        if (RotationManager.serverRotation.directionAngleTo(rotation) > AIM_TOLERANCE) return Stage.Rotating

        SilentHotbar.selectSlotSilently(ModuleCrystalAura2, sword, 2)
        if (!attackEntity(target, SwingMode.DO_NOT_HIDE)) return Stage.Waiting
        swordHitAt = now
        swordHitHeight = target.y
        markAction(now)
        return Stage.Acting
    }

    @Suppress("ReturnCount")
    private fun anchorPearlCrystal(target: LivingEntity?, now: Long): Stage? {
        if (world.respawnAnchorWorks) return Stage.NoAnchor
        val currentAnchor = anchor
        if (currentAnchor == null) {
            if (target == null) return Stage.NoTarget
            if (Slots.OffhandWithHotbar.findClosestSlot(Items.ENDER_PEARL) == null) return Stage.NoPearl
            if (!actionReady(now)) return Stage.Waiting
            val existing = CrystalAura2Spots.nearestAnchor(player.eyePosition, ModuleCrystalAura2.range.get())
            val selected = existing ?: CrystalAura2Spots.placeNewAnchor(target, ModuleCrystalAura2)
                ?: return Stage.NoAnchor
            selectAnchor(selected)
            markAction(now)
            return Stage.Acting
        }

        val state = currentAnchor.stateOrEmpty
        if (detonationRequested) {
            if (state.block == Blocks.RESPAWN_ANCHOR) return Stage.Waiting
            detonationRequested = false
            explodedAt = now
            return Stage.Acting
        }

        if (explodedAt == 0L) {
            return prepareAnchor(currentAnchor, state, now)
        }
        if (elapsedMs(explodedAt, now) < ModuleCrystalAura2.Combo.anchorSettleDelay.get()) return Stage.Waiting

        val floor = CrystalAura2Spots.craterFloor(currentAnchor) ?: return Stage.NoBase
        if (pearlThrown && CrystalAura2Spots.isInCrater(floor)) {
            complete = true
            return null
        }
        if (pearlThrown) return Stage.Waiting
        if (!actionReady(now)) return Stage.Waiting

        val pearl = Slots.OffhandWithHotbar.findClosestSlot(Items.ENDER_PEARL) ?: return Stage.NoPearl
        val shot = PearlShotSolver.solve(player, PearlShotSolver.Landing(floor)) ?: return Stage.NoPearl
        requestTurn(shot.rotation)
        if (RotationManager.serverRotation.directionAngleTo(shot.rotation) > AIM_TOLERANCE) return Stage.Rotating
        val result = with(ModuleCrystalAura2 as EventListener) {
            useHotbarSlotOrOffhand(pearl, 2, shot.rotation.yaw, shot.rotation.pitch)
        }
        if (result !is InteractionResult.Success) return Stage.Waiting
        pearlThrown = true
        markAction(now)
        return Stage.Acting
    }

    @Suppress("CognitiveComplexMethod", "ReturnCount")
    private fun prepareAnchor(
        currentAnchor: BlockPos,
        state: BlockState,
        now: Long,
    ): Stage {
        if (state.block != Blocks.RESPAWN_ANCHOR) {
            if (!actionReady(now)) return Stage.Waiting
            if (!CrystalAura2Spots.placeAnchorAt(currentAnchor, ModuleCrystalAura2)) {
                anchor = null
                guard = null
                return Stage.NoAnchor
            }
            markAction(now)
            return Stage.Acting
        }

        if (state.getValue(RespawnAnchorBlock.CHARGE) < MAX_ANCHOR_CHARGE) {
            if (!actionReady(now)) return Stage.Waiting
            if (!CrystalAura2Spots.chargeAnchor(currentAnchor, ModuleCrystalAura2)) return Stage.NoGlowstone
            markAction(now)
            return Stage.Acting
        }

        val currentGuard = guard ?: CrystalAura2Spots.guardPos(currentAnchor).also { guard = it }
        if (!CrystalAura2Spots.guardPlacedAt(currentGuard)) {
            if (!actionReady(now)) return Stage.Waiting
            if (!CrystalAura2Spots.placeGuard(currentAnchor, ModuleCrystalAura2, currentGuard)) {
                return Stage.NoGuardBlock
            }
            markAction(now)
            return Stage.Acting
        }

        if (!actionReady(now)) return Stage.Waiting
        if (!CrystalAura2Spots.detonateAnchor(currentAnchor, ModuleCrystalAura2)) return Stage.Waiting
        detonationRequested = true
        markAction(now)
        return Stage.Acting
    }

    private fun selectAnchor(selected: BlockPos) {
        anchor = selected
        guard = CrystalAura2Spots.guardPos(selected)
        detonationRequested = false
        explodedAt = 0L
        pearlThrown = false
    }

    private fun resetSequence(selectedMode: ModuleCrystalAura2.ComboMode, selectedTarget: Int) {
        mode = selectedMode
        targetId = selectedTarget
        startedAt = 0L
        lastActionAt = 0L
        retryAt = 0L
        swordHitAt = 0L
        swordHitHeight = 0.0
        swordLiftObserved = false
        swordCrystalBroke = false
        anchor = null
        guard = null
        detonationRequested = false
        explodedAt = 0L
        pearlThrown = false
        complete = false
        anchorFollowUpFinished = false
    }

    private fun actionReady(now: Long): Boolean =
        elapsedMs(lastActionAt, now) >= ModuleCrystalAura2.Combo.actionDelay.get()

    private fun markAction(now: Long) {
        lastActionAt = now
    }

    private fun elapsedMs(start: Long, now: Long): Long = (now - start) / NANOS_PER_MS

    private fun requestTurn(rotation: Rotation) {
        RotationManager.setRotationTarget(
            RotationTarget(rotation, processors = emptyList(), movementCorrection = MovementCorrection.SILENT),
            Priority.IMPORTANT_FOR_USAGE_2,
            ModuleCrystalAura2,
        )
    }

    private const val NANOS_PER_MS = 1_000_000L
    private const val SWORD_REACH = 3.0
    private const val LIFT_THRESHOLD = 0.035
    private const val LIFT_CONFIRMATION_MS = 150L
    private const val AIM_TOLERANCE = 1.0f
    private const val MAX_ANCHOR_CHARGE = 4
    private const val MIN_ANCHOR_FOLLOW_UP_MS = 1500L
}
