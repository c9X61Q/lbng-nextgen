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
package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import kotlin.Pair;
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2.Stage;
import net.ccbluex.liquidbounce.utils.aiming.PostRotationExecutor;
import net.ccbluex.liquidbounce.utils.aiming.RotationManager;
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection;
import net.ccbluex.liquidbounce.utils.aiming.features.processors.RotationProcessor;
import net.ccbluex.liquidbounce.utils.aiming.data.RotationWithVector;
import net.ccbluex.liquidbounce.utils.aiming.preference.LeastDifferencePreference;
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationFindingKt;
import net.ccbluex.liquidbounce.utils.aiming.utils.VisibilityPredicate;
import net.ccbluex.liquidbounce.utils.block.BlockExtensionsKt;
import net.ccbluex.liquidbounce.utils.block.SwingMode;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget;
import net.ccbluex.liquidbounce.utils.block.targetfinding.ClickTrace;
import net.ccbluex.liquidbounce.utils.block.targetfinding.FailedClick;
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlacementVerificationKt;
import net.ccbluex.liquidbounce.utils.block.targetfinding.TargetFindingKt;
import net.ccbluex.liquidbounce.utils.client.SilentHotbar;
import net.ccbluex.liquidbounce.utils.client.RestrictedSingleUseAction;
import net.ccbluex.liquidbounce.utils.combat.CombatExtensionsKt;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.inventory.SlotsKt;
import net.ccbluex.liquidbounce.utils.kotlin.Priority;
import net.ccbluex.liquidbounce.utils.raytracing.EntityRaytracingKt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.HashMap;
import java.util.Map;

final class CrystalAura2ActionController {
    private static final double COLLISION_MARGIN = 0.1;
    private static final int PLACEMENT_CONFIRM_TICKS = 10;
    private static final int PLACEMENT_AIM_TICKS = 8;
    private static final int PLACEMENT_RETRY_TICKS = 20;
    private static final RotationProcessor ROTATION_PROCESSOR = new CrystalAura2RotationProcessor(120.0f, 60.0f);

    private static HotbarItemSlot crystalSlot;
    private static LivingEntity target;
    private static CrystalAura2ActionCandidate currentAction;
    private static boolean placementSent;
    private static int placementWaitTicks;
    private static int placementAimTicks;
    private static int planningTick;
    private static final Map<BlockPos, Integer> blockedPlacements = new HashMap<>();
    private static int crystalAttackDelayTicks;
    private static Rotation currentAim;
    private static Stage status = Stage.Searching;

    private CrystalAura2ActionController() {
    }

    static void updateTarget(LivingEntity selected) {
        if (target != selected) {
            invalidateAction();
            blockedPlacements.clear();
            target = selected;
        }
    }

    static Stage tick() {
        onPostTick();
        onTick();
        return status;
    }

    static void reset() {
        target = null;
        invalidateAction();
        blockedPlacements.clear();
        planningTick = 0;
        status = Stage.Searching;
    }

    private static void onTick() {
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        planningTick++;
        blockedPlacements.values().removeIf(retryTick -> retryTick <= planningTick);
        crystalSlot = SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.END_CRYSTAL);
        if (currentAction != null && !actionEnabled(currentAction.getAction())) {
            invalidateAction();
        }
        validateCurrentAction();
        if (currentAction == null) {
            currentAction = findAction(4.0);
            if (currentAction == null) {
                if (crystalSlot == null && module.placeEnabled.get()) {
                    status = Stage.NoCrystal;
                }
                return;
            }
        }

        if (placementSent) {
            status = Stage.Waiting;
            return;
        }
        aimAtAction();
        if (currentAction == null) {
            return;
        }
        if (crystalAttackDelayTicks > 0) {
            crystalAttackDelayTicks--;
            ModuleCrystalAura2.requestInteractionPositionUpdate();
            status = Stage.Rotating;
            return;
        }
        if (currentAction.getAction() == CrystalAura2Action.ATTACKING_CRYSTAL) {
            validateAction(null);
            return;
        }
        HotbarItemSlot requiredSlot = currentAction.getAction() == CrystalAura2Action.PLACING_OBSIDIAN
            ? SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.OBSIDIAN) : crystalSlot;
        if (requiredSlot == null) {
            status = currentAction.getAction() == CrystalAura2Action.PLACING_OBSIDIAN
                ? Stage.NoBase : Stage.NoCrystal;
            invalidateAction();
            return;
        }
        if (!prepareSlot(requiredSlot)) {
            status = Stage.Waiting;
            return;
        }
        validateAction(requiredSlot);
        if (currentAction != null && status == Stage.Rotating && !placementSent
            && ++placementAimTicks >= PLACEMENT_AIM_TICKS) {
            deferPlacement();
        }
    }

    private static void onPostTick() {
        if (currentAction == null || !placementSent) {
            return;
        }
        if (!actionEnabled(currentAction.getAction())) {
            invalidateAction();
            return;
        }

        if (currentAction.getAction() == CrystalAura2Action.PLACING_OBSIDIAN) {
            BlockPos placedPosition = currentAction.obsidianPlaced != null
                ? currentAction.obsidianPlaced
                : currentAction.directionalPosition.relative(
                    CrystalAura2Interaction.facing(currentAction.facingIndex)
                );
            BlockState state = BlockExtensionsKt.getStateOrEmpty(placedPosition);
            if (state.getBlock() == Blocks.OBSIDIAN) {
                if (!ModuleCrystalAura2.INSTANCE.basePlaceReady()) {
                    status = Stage.Waiting;
                    return;
                }
                Pair<RotationWithVector, Direction> aimed = findUsableCrystalAim(
                    placedPosition, ModuleCrystalAura2.INSTANCE.range.get()
                );
                if (aimed == null) {
                    invalidateAction();
                    return;
                }
                currentAction.setAction(CrystalAura2Action.PLACING_CRYSTAL);
                currentAction.directionalPosition = placedPosition.immutable();
                currentAction.facingIndex = aimed.getSecond().ordinal();
                currentAction.placementAim = aimed;
                currentAim = aimed.getFirst().rotation();
                placementSent = false;
                placementWaitTicks = 0;
                placementAimTicks = 0;
                aimAtAction();
                return;
            }
            if (shouldInvalidateUnconfirmedPlacement(++placementWaitTicks)) {
                deferPlacement();
            }
            return;
        }

        if (currentAction.getAction() == CrystalAura2Action.PLACING_CRYSTAL) {
            EndCrystal crystal = findCrystalAbove(currentAction.directionalPosition);
            if (crystal != null) {
                beginCrystalAttack(crystal);
            } else if (shouldInvalidateUnconfirmedPlacement(++placementWaitTicks)) {
                status = Stage.OutOfRange;
                deferPlacement();
            }
        }
    }

    private static CrystalAura2ActionCandidate findAction(double searchRange) {
        int playerY = floor(player().getY());
        CrystalAura2ActionCandidate currentLevel = findActionAtYLevel(searchRange, playerY, true);
        if (currentLevel != null) {
            return currentLevel;
        }
        Stage currentLevelStatus = status;
        CrystalAura2ActionCandidate upperLevel = findActionAtYLevel(searchRange, playerY + 1, true);
        if (upperLevel != null) {
            return upperLevel;
        }
        Stage upperLevelStatus = status;
        CrystalAura2ActionCandidate lowerLevel = findActionAtYLevel(searchRange, playerY - 1, false);
        if (lowerLevel != null) {
            return lowerLevel;
        }
        if (statusPriority(currentLevelStatus) >= statusPriority(upperLevelStatus)
            && statusPriority(currentLevelStatus) > statusPriority(status)) {
            status = currentLevelStatus;
        } else if (statusPriority(upperLevelStatus) > statusPriority(status)) {
            status = upperLevelStatus;
        }
        return null;
    }

    private static CrystalAura2ActionCandidate findActionAtYLevel(
        double searchRange,
        int searchY,
        boolean allowObsidian
    ) {
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        LocalPlayer player = player();
        ClientLevel world = getMc().level;
        if (target == null) {
            status = Stage.NoTarget;
            return null;
        }

        CrystalAura2ActionCandidate bestDirect = null;
        CrystalAura2ActionCandidate bestObsidian = null;
        CrystalAura2PlacementSearchState searchState = new CrystalAura2PlacementSearchState();
        HotbarItemSlot obsidianSlot = SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.OBSIDIAN);
        boolean canPlaceCrystal = module.placeEnabled.get() && crystalSlot != null;
        boolean canPlaceObsidian = canPlaceCrystal && allowObsidian
            && module.Advanced.basePlace.get() && obsidianSlot != null;
        int playerBlockX = floor(player.getX());
        int playerBlockZ = floor(player.getZ());
        double targetOffsetX = target.getX() - player.getX();
        double targetOffsetZ = target.getZ() - player.getZ();
        boolean targetIsClose = player.distanceTo(target) <= 1.75f;
        int radius = (int) searchRange;

        for (int searchPass = 0; searchPass < 2; searchPass++) {
            boolean onlyTowardTarget = searchPass == 0 && !targetIsClose;
            for (int x = playerBlockX - radius; x <= playerBlockX + radius; x++) {
                for (int z = playerBlockZ - radius; z <= playerBlockZ + radius; z++) {
                    if (x == playerBlockX && z == playerBlockZ) {
                        continue;
                    }
                    double candidateOffsetX = x - player.getX();
                    double candidateOffsetZ = z - player.getZ();
                    if (onlyTowardTarget
                        && targetOffsetX * candidateOffsetX + targetOffsetZ * candidateOffsetZ < 0.0) {
                        continue;
                    }

                    if (module.breakEnabled.get()) {
                        CrystalAura2ActionCandidate attack = findCrystalAttack(x, searchY, z);
                        if (attack != null) {
                            return attack;
                        }
                    }

                    BlockPos candidatePos = new BlockPos(x, searchY, z);
                    if (blockedPlacements.containsKey(candidatePos)) {
                        continue;
                    }
                    BlockState candidateState = BlockExtensionsKt.getStateOrEmpty(candidatePos);
                    boolean crystalBase = isCrystalBase(candidateState);
                    boolean needsObsidian = canPlaceObsidian && candidateState.canBeReplaced();
                    if (!crystalBase && !needsObsidian) {
                        continue;
                    }

                    if (crystalBase && canPlaceCrystal && module.placeReady()) {
                        if (CrystalAura2Combos.awaitingSwordFollowUp() && !canReachPlacedCrystal(candidatePos)) {
                            continue;
                        }
                        CrystalAura2Spots.Placement score = CrystalAura2Spots.scorePlacement(candidatePos, target);
                        if (score == null) {
                            searchState.markLowEfficiency();
                        } else if (bestDirect == null || score.efficiency > bestDirect.getDamage()) {
                            Pair<RotationWithVector, Direction> aimed = findUsableCrystalAim(candidatePos, searchRange);
                            if (aimed == null) {
                                searchState.markOutOfRange();
                            } else if (crystalSpaceClear(candidatePos)) {
                                bestDirect = new CrystalAura2ActionCandidate(
                                    candidatePos, aimed.getSecond().ordinal(), score.explosion, score.efficiency
                                );
                                bestDirect.placementAim = aimed;
                            } else {
                                searchState.markBlocked();
                            }
                        }
                        continue;
                    }

                    if (needsObsidian && module.Advanced.basePlace.get() && module.basePlaceReady()) {
                        CrystalAura2Spots.Placement score = CrystalAura2Spots.scorePlacement(
                            candidatePos, target, candidatePos
                        );
                        if (score == null) {
                            searchState.markLowEfficiency();
                            continue;
                        }
                        if (bestObsidian != null && score.efficiency <= bestObsidian.getDamage()) {
                            continue;
                        }
                        if (!crystalSpaceClear(candidatePos)) {
                            searchState.markBlocked();
                            continue;
                        }
                        BlockPlacementTarget placement = TargetFindingKt.findBestBlockPlacementTarget(
                            candidatePos, CrystalAura2Planner.placementOptions(obsidianSlot, searchRange)
                        );
                        if (placement == null) {
                            searchState.markNoPlacement();
                            continue;
                        }
                        if (crystalAim(candidatePos, searchRange) == null) {
                            searchState.markOutOfRange();
                            continue;
                        }
                        bestObsidian = new CrystalAura2ActionCandidate(
                            placement.getInteractedBlockPos(), placement.getDirection().ordinal(),
                            score.explosion, score.efficiency
                        );
                        bestObsidian.setAction(CrystalAura2Action.PLACING_OBSIDIAN);
                        bestObsidian.obsidianPoint = placement.getInteractionPoint();
                        bestObsidian.obsidianPlaced = placement.getPlacedBlock();
                    }
                }
            }
            if (bestDirect != null || bestObsidian != null || searchPass == 0 && targetIsClose) {
                break;
            }
        }

        CrystalAura2ActionCandidate result = bestDirect != null ? bestDirect : bestObsidian;
        if (result == null) {
            if (searchState.lowEfficiency) {
                status = Stage.LowDamage;
            } else if (searchState.blocked) {
                status = Stage.NoBase;
            } else if (searchState.outOfRange || searchState.noPlacement) {
                status = Stage.OutOfRange;
            } else {
                status = Stage.Searching;
            }
        } else {
            status = Stage.Searching;
            ModuleCrystalAura2.INSTANCE.showTarget(result.directionalPosition);
        }
        return result;
    }

    private static CrystalAura2ActionCandidate findCrystalAttack(int x, int searchY, int z) {
        LocalPlayer player = player();
        Vec3 eye = player.getEyePosition();
        AABB box = new AABB(
            x - COLLISION_MARGIN, searchY + 1.0, z - COLLISION_MARGIN,
            x + 1.0 + COLLISION_MARGIN, searchY + 3.0, z + 1.0 + COLLISION_MARGIN
        );
        for (EndCrystal crystal : getMc().level.getEntitiesOfClass(EndCrystal.class, box)) {
            Vec3 crystalPosition = crystal.position();
            if (eye.distanceTo(crystalPosition) > 4.0
                || crystal.getX() < x || crystal.getX() > x + 1.0
                || crystal.getZ() < z || crystal.getZ() > z + 1.0) {
                continue;
            }
            CrystalAura2Spots.Detonation score = CrystalAura2Spots.scoreDetonation(crystal);
            if (score == null) {
                continue;
            }
            RotationWithVector aimed = aimAtCrystal(crystal);
            if (aimed == null) {
                continue;
            }
            CrystalAura2ActionCandidate candidate = new CrystalAura2ActionCandidate(
                new BlockPos(x, searchY, z), Direction.UP.ordinal(), crystalPosition, score.efficiency
            );
            candidate.setAction(CrystalAura2Action.ATTACKING_CRYSTAL);
            candidate.setTargetEntity(crystal);
            return candidate;
        }
        return null;
    }

    private static void validateCurrentAction() {
        if (currentAction == null) {
            return;
        }
        BlockPos actionPosition = currentAction.directionalPosition;
        if (currentAction.getAction() == CrystalAura2Action.ATTACKING_CRYSTAL) {
            EndCrystal crystal = currentAction.getTargetEntity();
            if (crystal == null || crystal.isRemoved()) {
                invalidateAction();
                return;
            }
            if (aimAtCrystal(crystal) == null) {
                status = Stage.OutOfRange;
                invalidateAction();
                return;
            }
        }

        if (currentAction.getAction() == CrystalAura2Action.PLACING_CRYSTAL
            && !isCrystalBase(BlockExtensionsKt.getStateOrEmpty(actionPosition))) {
            status = Stage.NoBase;
            invalidateAction();
        }
    }

    private static void aimAtAction() {
        if (currentAction == null) {
            return;
        }
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        Vec3 eye = player().getEyePosition();
        Vec3 targetPoint;
        if (currentAction.getAction() == CrystalAura2Action.ATTACKING_CRYSTAL) {
            EndCrystal crystal = currentAction.getTargetEntity();
            RotationWithVector aimed = crystal != null ? aimAtCrystal(crystal) : null;
            targetPoint = aimed != null ? aimed.vec()
                : CrystalAura2Interaction.point(currentAction.directionalPosition, currentAction.facingIndex);
        } else if (currentAction.getAction() == CrystalAura2Action.PLACING_CRYSTAL) {
            Pair<RotationWithVector, Direction> aimed = CrystalAura2Interaction.findBestAim(
                player(), currentAction.directionalPosition, module.range.get(),
                CrystalAura2Interaction.facing(currentAction.facingIndex)
            );
            if (aimed == null) {
                status = Stage.OutOfRange;
                invalidateAction();
                return;
            }
            currentAction.placementAim = aimed;
            targetPoint = aimed.getFirst().vec();
        } else {
            if (placementSent && currentAction.obsidianPoint != null) {
                targetPoint = currentAction.obsidianPoint;
            } else {
                HotbarItemSlot obsidian = SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.OBSIDIAN);
                BlockPlacementTarget placement = obsidian == null ? null
                    : TargetFindingKt.findBestBlockPlacementTarget(
                    currentAction.directionalPosition.relative(
                        CrystalAura2Interaction.facing(currentAction.facingIndex)
                    ),
                    CrystalAura2Planner.placementOptions(obsidian, module.range.get())
                );
                if (placement == null) {
                    status = Stage.OutOfRange;
                    invalidateAction();
                    return;
                }
                currentAction.directionalPosition = placement.getInteractedBlockPos();
                currentAction.facingIndex = placement.getDirection().ordinal();
                currentAction.obsidianPoint = placement.getInteractionPoint();
                currentAction.obsidianPlaced = placement.getPlacedBlock();
                targetPoint = placement.getInteractionPoint();
            }
        }
        currentAim = Rotation.lookingAt(targetPoint, eye);
        requestTurn(currentAim);
        ModuleCrystalAura2.INSTANCE.showTarget(currentAction.directionalPosition);
        status = Stage.Rotating;
    }

    private static void validateAction(HotbarItemSlot requiredSlot) {
        if (currentAction == null || currentAim == null) {
            return;
        }
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        LocalPlayer player = player();
        if (currentAction.getAction() == CrystalAura2Action.ATTACKING_CRYSTAL) {
            if (!module.breakEnabled.get()) {
                status = Stage.Waiting;
                return;
            }
            if (!module.breakReady()) {
                status = Stage.Waiting;
                return;
            }
            EndCrystal crystal = currentAction.getTargetEntity();
            double reached = Math.min(module.range.get(), player.entityInteractionRange());
            HitResult attackHit = crystal == null || crystal.isRemoved() ? null : EntityRaytracingKt.isLookingAtEntity(
                crystal, reached, RotationManager.INSTANCE.getServerRotation()
            );
            if (attackHit == null) {
                status = Stage.Rotating;
                return;
            }
            if (CombatExtensionsKt.attackEntity(crystal, SwingMode.DO_NOT_HIDE)) {
                module.markBroke();
                invalidateAction();
                status = Stage.Acting;
            }
            return;
        }

        if (currentAction.getAction() == CrystalAura2Action.PLACING_OBSIDIAN) {
            if (!module.basePlaceReady()) {
                status = Stage.Waiting;
                return;
            }
        } else {
            if (!module.placeReady()) {
                status = Stage.Waiting;
                return;
            }
        }

        CrystalAura2ActionCandidate queuedAction = currentAction;
        CrystalAura2Action queuedType = queuedAction.getAction();
        status = Stage.Rotating;
        requestTurn(currentAim, () -> canExecutePlacement(queuedAction, queuedType)
            && findPlacementHit(queuedAction, requiredSlot, interactionRotation()) != null, () -> {
            if (!canExecutePlacement(queuedAction, queuedType)) {
                return;
            }
            BlockHitResult currentHit = findPlacementHit(queuedAction, requiredSlot, interactionRotation());
            if (currentHit == null) {
                status = Stage.Rotating;
                return;
            }
            InteractionResult result = InteractionUtilsKt.interactBlock(
                currentHit, requiredSlot.getUseHand(), SwingMode.DO_NOT_HIDE
            );
            if (result instanceof InteractionResult.Success) {
                if (queuedAction.getAction() == CrystalAura2Action.PLACING_OBSIDIAN) {
                    module.markBasePlaced();
                } else {
                    module.markPlaced();
                }
                placementWaitTicks = 0;
                placementSent = true;
                status = Stage.Acting;
            }
        });
    }

    private static boolean canExecutePlacement(CrystalAura2ActionCandidate action, CrystalAura2Action type) {
        return currentAction == action && action.getAction() == type && !placementSent && actionEnabled(type)
            && getMc().gui.screen() == null;
    }

    private static boolean actionEnabled(CrystalAura2Action type) {
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        return switch (type) {
            case ATTACKING_CRYSTAL -> module.breakEnabled.get();
            case PLACING_CRYSTAL -> module.placeEnabled.get();
            case PLACING_OBSIDIAN -> module.placeEnabled.get() && module.Advanced.basePlace.get();
        };
    }

    private static Rotation interactionRotation() {
        Rotation rotation = RotationManager.INSTANCE.getCurrentRotation();
        return rotation != null ? rotation : RotationManager.INSTANCE.getServerRotation();
    }

    private static BlockHitResult findPlacementHit(
        CrystalAura2ActionCandidate action,
        HotbarItemSlot slot,
        Rotation rotation
    ) {
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        if (action.getAction() == CrystalAura2Action.PLACING_OBSIDIAN) {
            BlockPlacementTarget placement = TargetFindingKt.findBestBlockPlacementTarget(
                action.directionalPosition.relative(CrystalAura2Interaction.facing(action.facingIndex)),
                CrystalAura2Planner.placementOptions(slot, module.range.get())
            );
            BlockHitResult hit = placement == null ? null : PlacementVerificationKt.verifyClick(
                placement, rotation, module.range.get(),
                ClickTrace.WORLD, FailedClick.NOTHING
            );
            return hit == null ? null : CrystalAura2Interaction.clampToBlock(hit);
        }
        Pair<RotationWithVector, Direction> aimed = action.placementAim;
        if (aimed == null) {
            aimed = findUsableCrystalAim(action.directionalPosition, module.range.get());
            action.placementAim = aimed;
        }
        if (aimed == null) {
            return null;
        }
        BlockHitResult hit = CrystalAura2Interaction.findPlacementHit(
            action.directionalPosition, aimed, rotation, module.range.get()
        );
        return hit;
    }

    static boolean shouldInvalidateUnconfirmedPlacement(int waitedTicks) {
        return waitedTicks >= PLACEMENT_CONFIRM_TICKS;
    }

    private static Pair<RotationWithVector, Direction> crystalAim(BlockPos position, double range) {
        return RotationFindingKt.findClosestPointOnBlockInLineWithCrystal(
            player().getEyePosition(), range, range, position, false, List.of()
        );
    }

    private static Pair<RotationWithVector, Direction> findUsableCrystalAim(BlockPos position, double range) {
        return CrystalAura2Interaction.findBestAim(player(), position, range, null);
    }

    private static RotationWithVector aimAtCrystal(EndCrystal crystal) {
        LocalPlayer player = player();
        double reached = Math.min(ModuleCrystalAura2.INSTANCE.range.get(), player.entityInteractionRange());
        return RotationFindingKt.raytraceBox(
            player.getEyePosition(), crystal.getBoundingBox(), reached, reached,
            VisibilityPredicate.Outline.INSTANCE, LeastDifferencePreference.leastDifferenceToCurrentRotation(),
            null, true
        );
    }

    private static EndCrystal findCrystalAbove(BlockPos base) {
        AABB box = new AABB(
            base.getX() - 0.5, base.getY() + 1.0, base.getZ() - 0.5,
            base.getX() + 1.5, base.getY() + 3.0, base.getZ() + 1.5
        );
        List<EndCrystal> crystals = getMc().level.getEntitiesOfClass(EndCrystal.class, box);
        return crystals.isEmpty() ? null : crystals.get(0);
    }

    private static boolean crystalSpaceClear(BlockPos base) {
        if (!getMc().level.isEmptyBlock(base.above())) {
            return false;
        }
        AABB box = new AABB(
            base.getX(), base.getY() + 1.0, base.getZ(),
            base.getX() + 1.0, base.getY() + 3.0, base.getZ() + 1.0
        );
        return getMc().level.getEntities(null, box).isEmpty();
    }

    private static boolean isCrystalBase(BlockState state) {
        return state.getBlock() == Blocks.OBSIDIAN || state.getBlock() == Blocks.BEDROCK;
    }

    static boolean prepareSlot(HotbarItemSlot slot) {
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        if (!module.autoSwitch.get()) {
            Integer hotbarIndex = slot.getHotbarIndex();
            return hotbarIndex == null || hotbarIndex == SilentHotbar.INSTANCE.getServersideSlot();
        }
        return SilentHotbar.INSTANCE.selectSlotSilently(module, slot, 2);
    }

    private static void requestTurn(Rotation rotation) {
        requestTurn(rotation, null, null);
    }

    private static void requestTurn(Rotation rotation, java.util.function.BooleanSupplier canExecute, Runnable action) {
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        if (!module.silentRotation()) {
            if (action != null) {
                action.run();
            }
            return;
        }
        RestrictedSingleUseAction whenReached = action == null ? null : new RestrictedSingleUseAction(
            canExecute, () -> PostRotationExecutor.INSTANCE.addTask(module, false, true, action)
        );
        RotationManager.INSTANCE.setRotationTarget(
            new RotationTarget(
                rotation, null, List.of(ROTATION_PROCESSOR), 3, 0.5f, false, MovementCorrection.SILENT, whenReached
            ),
            Priority.IMPORTANT_FOR_USAGE_2, module
        );
    }

    private static int statusPriority(Stage stage) {
        if (stage == Stage.LowDamage) {
            return 6;
        }
        if (stage == Stage.OutOfRange || stage == Stage.NoBase) {
            return 5;
        }
        if (stage == Stage.NoTarget) {
            return 2;
        }
        return 1;
    }

    private static void beginCrystalAttack(EndCrystal crystal) {
        currentAction.setAction(CrystalAura2Action.ATTACKING_CRYSTAL);
        currentAction.setTargetEntity(crystal);
        placementSent = false;
        placementWaitTicks = 0;
        crystalAttackDelayTicks = CrystalAura2Combos.awaitingSwordFollowUp() ? 0 : 1;
    }

    private static boolean canReachPlacedCrystal(BlockPos base) {
        LocalPlayer player = player();
        double reach = Math.min(ModuleCrystalAura2.INSTANCE.range.get(), player.entityInteractionRange());
        AABB box = EntityTypes.END_CRYSTAL.getDimensions().makeBoundingBox(Vec3.atBottomCenterOf(base.above()));
        return box.distanceToSqr(player.getEyePosition()) <= reach * reach;
    }

    private static void invalidateAction() {
        currentAction = null;
        placementSent = false;
        placementWaitTicks = 0;
        placementAimTicks = 0;
        crystalAttackDelayTicks = 0;
        currentAim = null;
        ModuleCrystalAura2.INSTANCE.clearTarget();
    }

    private static void deferPlacement() {
        BlockPos base = currentAction.getAction() == CrystalAura2Action.PLACING_OBSIDIAN
            ? currentAction.obsidianPlaced : currentAction.directionalPosition;
        if (base != null) {
            blockedPlacements.put(base.immutable(), planningTick + PLACEMENT_RETRY_TICKS);
        }
        invalidateAction();
    }

    static void cancelPendingAction() {
        if (currentAction != null) {
            invalidateAction();
        }
    }

    private static LocalPlayer player() {
        return getMc().player;
    }

    private static Minecraft getMc() {
        return Minecraft.getInstance();
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
