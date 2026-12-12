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

import net.ccbluex.liquidbounce.features.module.MinecraftShortcuts
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura.SwitchMode
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2.Stage
import net.ccbluex.liquidbounce.utils.aiming.RotationManager
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection
import net.ccbluex.liquidbounce.utils.aiming.utils.findClosestPointOnBlockInLineWithCrystal
import net.ccbluex.liquidbounce.utils.aiming.utils.raytraceBox
import net.ccbluex.liquidbounce.utils.block.SwingMode
import net.ccbluex.liquidbounce.utils.block.stateOrEmpty
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockOffsetOptions
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTargetFindingOptions
import net.ccbluex.liquidbounce.utils.block.targetfinding.ClickableCenterTargetPositionFactory
import net.ccbluex.liquidbounce.utils.block.targetfinding.FaceHandlingOptions
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlayerLocationOnPlacement
import net.ccbluex.liquidbounce.utils.block.targetfinding.findBestBlockPlacementTarget
import net.ccbluex.liquidbounce.utils.block.targetfinding.verifyClick
import net.ccbluex.liquidbounce.utils.combat.CombatManager
import net.ccbluex.liquidbounce.utils.combat.attackEntity
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot
import net.ccbluex.liquidbounce.utils.inventory.Slots
import net.ccbluex.liquidbounce.utils.inventory.findClosestSlot
import net.ccbluex.liquidbounce.utils.kotlin.Priority
import net.ccbluex.liquidbounce.utils.network.clickBlockWithSlot
import net.ccbluex.liquidbounce.utils.raytracing.isLookingAtEntity
import net.ccbluex.liquidbounce.utils.raytracing.raytraceBlock
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.entity.EntityTypes
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.item.Items
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3

/**
 * One step of the loop: look at a target, decide which crystal would pay off, turn towards it silently, and act only
 * once the server has arrived.
 *
 * The order matters. A turn is requested first and the action is held until `RotationManager.serverRotation` actually
 * points at the spot - the same shape the player's own pearl rescue uses. Acting on the frame the turn was requested
 * would send the block-use or attack packet along the *old* angle, so the server would see the player hit something
 * they were not looking at. That single ordering mistake is what makes an aura feel unreliable.
 */
internal object CrystalAura2Planner : MinecraftShortcuts {

    /**
     * Why the last plan failed, when it did.
     *
     * "Searching" alone cannot tell a player whether there was no crystal in the hotbar, no safe base within reach, or
     * simply no target; those are three fixes with nothing in common. Each step that refuses a tick leaves the reason
     * it refused, and the module reports it.
     */
    private var reason = ModuleCrystalAura2.Stage.Searching

    internal fun lastReasonForTest(): ModuleCrystalAura2.Stage = reason

    /** What the loop decided to do this tick: either keep turning, or act on a resolved spot. */
    private sealed interface Step {
        /** A turn has been requested; wait for the server to arrive at [rotation]. */
        class Turn(val rotation: Rotation) : Step

        /** The server is already aiming at [rotation]; issue the action. */
        class Act(val rotation: Rotation) : Step
    }

    /**
     * Runs one tick of the loop and reports what the module is doing.
     *
     * Everything is decided here rather than in the module, so the module stays a configuration holder and the tick
     * callback stays four lines long.
     */
    fun tick(): Stage {
        if (CombatManager.shouldPauseCombat) {
            ModuleCrystalAura2.clearTarget()
            return Stage.Idle
        }

        val mode = ModuleCrystalAura2.comboMode()
        val tracker = ModuleCrystalAura2.targetTracker
        val target = tracker.target?.takeIf {
            it.isAlive && CrystalAura2Combos.keepsTarget(it, mode) &&
                (CrystalAura2Combos.awaitingSwordFollowUp() || tracker.validate(it))
        } ?: tracker.selectFirst(LivingEntity::isAlive)
        if (target != null || CrystalAura2Combos.ownsAnchorSequence(mode)) {
            if (mode != ModuleCrystalAura2.ComboMode.None) {
                CrystalAura2Combos.tick(target, mode)?.let {
                    if (it in COMBO_ACTIVE_STAGES) return it
                }
            } else {
                CrystalAura2Combos.reset()
            }
        } else {
            CrystalAura2Combos.reset()
        }
        if (target == null) {
            ModuleCrystalAura2.clearTarget()
            return Stage.NoTarget
        }
        if (!ModuleCrystalAura2.placeReady() && !ModuleCrystalAura2.breakReady() &&
            !ModuleCrystalAura2.basePlaceReady()
        ) {
            return Stage.Waiting
        }

        reason = Stage.Searching
        val step = plan(target)
        if (step == null) {
            ModuleCrystalAura2.clearTarget()
            return reason
        }

        return when (step) {
            is Step.Turn -> {
                requestTurn(step.rotation)
                Stage.Rotating
            }

            // The action already went out inside `plan`; asking again keeps the aim held for the rest of the window
            // instead of letting the server's rotation snap back the instant the packet was sent.
            is Step.Act -> {
                requestTurn(step.rotation)
                Stage.Acting
            }
        }
    }

    /**
     * Chooses the crystal to work with this tick, or `null` when nothing is worth doing.
     *
     * A crystal already in the world comes first: detonating one that is already there is both the larger hit and the
     * safer one, because the alternative is leaving live crystals next to the target. Only when there is nothing to
     * detonate does the module look for a spot to place on.
     */
    private fun plan(target: LivingEntity): Step? {
        detonationStep(target)?.let { return it }
        placementStep(target)?.let { return it }
        return basePlacementStep(target)
    }

    private fun detonationStep(target: LivingEntity): Step? {
        if (!ModuleCrystalAura2.breakEnabled.get() || !ModuleCrystalAura2.breakReady()) return null

        val reached = minOf(ModuleCrystalAura2.range.get().toDouble(), player.entityInteractionRange())
        val best = CrystalAura2Spots.crystalsAround(target.position(), ModuleCrystalAura2.range.get().toDouble())
            .filter { it.boundingBox.distanceToSqr(player.eyePosition) <= reached * reached }
            .mapNotNull(CrystalAura2Spots::scoreDetonation)
            .maxByOrNull { it.efficiency }
            ?: return null

        val aimed = raytraceBox(
            player.eyePosition,
            best.crystal.boundingBox,
            range = reached,
            wallsRange = reached,
            prioritizeVisible = true,
        ) ?: return null

        ModuleCrystalAura2.showTarget(best.crystal.blockPosition())
        return resolve(aimed.rotation) {
            // The spot is re-checked against the *server's* rotation before the hit goes out, so the packet leaves
            // along an angle the server agrees with rather than the one the planner hoped for.
            val serverRotation = RotationManager.serverRotation
            if (isLookingAtEntity(best.crystal, reached, serverRotation) == null) return@resolve null
            if (!ModuleCrystalAura2.breakReady()) return@resolve null
            if (!attackEntity(best.crystal, SwingMode.DO_NOT_HIDE)) return@resolve null
            ModuleCrystalAura2.markBroke()
            Unit
        }
    }

    private fun placementStep(target: LivingEntity): Step? {
        if (!ModuleCrystalAura2.placeEnabled.get() || !ModuleCrystalAura2.placeReady()) return null

        val slot = Slots.OffhandWithHotbar.findClosestSlot(Items.END_CRYSTAL)
        if (slot == null) {
            reason = ModuleCrystalAura2.Stage.NoCrystal
            return null
        }
        val reached = ModuleCrystalAura2.range.get().toDouble()
        val bases = CrystalAura2Spots.placementBases(target, ModuleCrystalAura2.range.get())
        val best = bases.asSequence()
            .filter { !CrystalAura2Combos.awaitingSwordFollowUp() || canReachPlacedCrystal(it) }
            .mapNotNull { CrystalAura2Spots.scorePlacement(it, target) }
            // The reference implementation picks the most efficient direct placement, and only falls back to placing
            // an obsidian base when no direct spot is worth using.
            .maxByOrNull { it.efficiency }
            ?: run {
                reason = if (bases.isEmpty()) {
                    ModuleCrystalAura2.Stage.NoBase
                } else {
                    // A base exists in reach, so the refusal came from damage or the self-damage rules, not distance.
                    ModuleCrystalAura2.Stage.LowDamage
                }
                return null
            }

        val (aimed, side) = findClosestPointOnBlockInLineWithCrystal(
            player.eyePosition,
            reached,
            reached,
            best.base,
            notFacingAway = false,
        ) ?: return null

        ModuleCrystalAura2.showTarget(best.base)
        return resolve(aimed.rotation) { placeCrystal(best.base, side, slot, reached) }
    }

    private fun canReachPlacedCrystal(base: BlockPos): Boolean {
        val reach = minOf(ModuleCrystalAura2.range.get().toDouble(), player.entityInteractionRange())
        val box = EntityTypes.END_CRYSTAL.dimensions.makeBoundingBox(Vec3.atBottomCenterOf(base.above()))
        return box.distanceToSqr(player.eyePosition) <= reach * reach
    }

    private fun placeCrystal(
        base: BlockPos,
        side: Direction,
        slot: HotbarItemSlot,
        reached: Double,
    ): Unit? {
        val hit = raytraceBlock(reached, RotationManager.serverRotation, base, base.stateOrEmpty)
            ?: return null
        if (hit.type != HitResult.Type.BLOCK || hit.blockPos != base) return null
        if (!ModuleCrystalAura2.placeReady()) return null

        player.clickBlockWithSlot(
            hit.withDirection(side),
            slot.inventorySlot,
            SwingMode.DO_NOT_HIDE,
            if (ModuleCrystalAura2.autoSwitch.get()) SwitchMode.SILENT else SwitchMode.NONE,
            true,
        )
        ModuleCrystalAura2.markPlaced()
        return Unit
    }

    private fun basePlacementStep(target: LivingEntity): Step? {
        val advanced = ModuleCrystalAura2.Advanced
        if (!ModuleCrystalAura2.placeEnabled.get() || !advanced.basePlace.get() ||
            !ModuleCrystalAura2.basePlaceReady()
        ) {
            return null
        }

        if (Slots.OffhandWithHotbar.findClosestSlot(Items.END_CRYSTAL) == null) {
            reason = ModuleCrystalAura2.Stage.NoCrystal
            return null
        }
        val slot = Slots.OffhandWithHotbar.findClosestSlot(Items.OBSIDIAN) ?: run {
            reason = ModuleCrystalAura2.Stage.NoBase
            return null
        }
        val reached = ModuleCrystalAura2.range.get().toDouble()
        val options = BlockPlacementTargetFindingOptions(
            BlockOffsetOptions.Default,
            FaceHandlingOptions(ClickableCenterTargetPositionFactory),
            slot.itemStack,
            PlayerLocationOnPlacement(),
            reached,
        )
        val placement = CrystalAura2Spots.basePlacements(target, advanced.basePlaceRange.get())
            .asSequence()
            .take(MAX_BASE_AIM_ATTEMPTS)
            .mapNotNull { findBestBlockPlacementTarget(it.base, options) }
            .firstOrNull()
            ?: run {
                reason = ModuleCrystalAura2.Stage.OutOfRange
                return null
            }

        ModuleCrystalAura2.showTarget(placement.placedBlock)
        return resolve(placement.rotation) {
            if (!ModuleCrystalAura2.basePlaceReady()) return@resolve null
            if (!placement.placedBlock.stateOrEmpty.canBeReplaced()) return@resolve null
            val hit = placement.verifyClick(RotationManager.serverRotation, reached) ?: return@resolve null
            player.clickBlockWithSlot(
                hit,
                slot.inventorySlot,
                SwingMode.DO_NOT_HIDE,
                if (ModuleCrystalAura2.autoSwitch.get()) SwitchMode.SILENT else SwitchMode.NONE,
                true,
            )
            ModuleCrystalAura2.markBasePlaced()
            Unit
        }
    }

    /**
     * Decides whether [rotation] is worth turning to, and whether the action may run yet.
     *
     * With a silent turn the module asks for the aim and then reports [Step.Turn] until the server has caught up;
     * only then does it hand back [Step.Act]. Without one it acts immediately, which is why that mode is documented as
     * only being useful when the player is already looking at the spot.
     */
    private inline fun resolve(rotation: Rotation, action: () -> Unit?): Step? {
        if (!ModuleCrystalAura2.silentRotation()) {
            requestTurn(rotation)
            return if (action() != null) Step.Act(rotation) else null
        }

        val arrived = RotationManager.serverRotation.directionAngleTo(rotation) <= AIM_TOLERANCE
        if (!arrived) return Step.Turn(rotation)

        return if (action() != null) Step.Act(rotation) else null
    }

    /**
     * Points the server's rotation at [rotation] without moving the camera.
     *
     * `MovementCorrection.SILENT` is what keeps the player's view and their keyboard movement where they were while the
     * movement and action packets carry the aim. The empty processor list means the turn happens in one step instead of
     * being smoothed over several ticks - the action is held until it arrives, so a slow turn would only add latency.
     */
    private fun requestTurn(rotation: Rotation) {
        if (!ModuleCrystalAura2.silentRotation()) return
        RotationManager.setRotationTarget(
            RotationTarget(
                rotation,
                processors = emptyList(),
                movementCorrection = MovementCorrection.SILENT,
            ),
            Priority.IMPORTANT_FOR_USAGE_2,
            ModuleCrystalAura2,
        )
    }

    /** Degrees the server rotation may differ from the aim before an action is allowed to leave. */
    private const val AIM_TOLERANCE = 1.0f
    private val COMBO_ACTIVE_STAGES = setOf(Stage.Rotating, Stage.Acting, Stage.Waiting, Stage.TimedOut)
    private const val MAX_BASE_AIM_ATTEMPTS = 8

}
