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

import kotlin.ranges.IntRange;
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2.ComboMode;
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2.Stage;
import net.ccbluex.liquidbounce.utils.aiming.RotationManager;
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection;
import net.ccbluex.liquidbounce.utils.aiming.features.processors.RotationProcessor;
import net.ccbluex.liquidbounce.utils.block.BlockExtensionsKt;
import net.ccbluex.liquidbounce.utils.block.SwingMode;
import net.ccbluex.liquidbounce.utils.clicking.HumanActionClock;
import net.ccbluex.liquidbounce.utils.client.SilentHotbar;
import net.ccbluex.liquidbounce.utils.combat.CombatExtensionsKt;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.inventory.SlotsKt;
import net.ccbluex.liquidbounce.utils.item.ItemCategorizationsKt;
import net.ccbluex.liquidbounce.utils.kotlin.Priority;
import net.ccbluex.liquidbounce.utils.render.trajectory.PearlShotSolver;
import net.ccbluex.liquidbounce.utils.raytracing.EntityRaytracingKt;
import net.ccbluex.liquidbounce.utils.world.WorldExtensionsKt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RespawnAnchorBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.concurrent.ThreadLocalRandom;
import java.util.List;
import java.util.function.Predicate;

public final class CrystalAura2Combos {
    private static final long NANOS_PER_MS = 1_000_000L;
    private static final double SWORD_REACH = 3.0;
    private static final double LIFT_THRESHOLD = 0.035;
    private static final long LIFT_CONFIRMATION_MS = 150L;
    private static final float AIM_TOLERANCE = 1.0f;
    private static final int MAX_ANCHOR_CHARGE = 4;
    private static final long MIN_ANCHOR_FOLLOW_UP_MS = 1500L;
    private static final RotationProcessor ROTATION_PROCESSOR = new CrystalAura2RotationProcessor(120.0f, 60.0f);

    private enum AnchorStep { Place, Charge, Guard, Detonate }

    private static ComboMode mode = ComboMode.None;
    private static int targetId = -1;
    private static long startedAt;
    private static long retryAt;
    private static long swordHitAt;
    private static double swordHitHeight;
    private static boolean swordLiftObserved;
    private static boolean swordCrystalBroke;
    private static BlockPos anchor;
    private static BlockPos guard;
    private static AnchorStep pendingAnchorStep;
    private static int expectedCharge;
    private static long explodedAt;
    private static boolean pearlThrown;
    private static boolean complete;
    private static boolean anchorFollowUpFinished;

    private static final HumanActionClock actionClock = new HumanActionClock(
        () -> ModuleCrystalAura2.INSTANCE.Combo.actionDelay.get(),
        () -> randomJitter()
    );

    private CrystalAura2Combos() {
    }

    public static Stage tick(LivingEntity target, ComboMode selectedMode) {
        int selectedTargetId = target == null ? -1 : target.getId();
        if (mode != selectedMode || targetId != selectedTargetId && !ownsAnchorSequence(selectedMode)) {
            resetSequence(selectedMode, selectedTargetId);
        }
        if (complete) {
            return null;
        }

        long now = System.nanoTime();
        if (selectedMode == ComboMode.SwordCrystal) {
            updateSwordWindow(target, now);
            if (swordHitAt == 0L && target.distanceToSqr(player()) > SWORD_REACH * SWORD_REACH) {
                startedAt = 0L;
                return findUsableSlot(Slots.Hotbar, ItemCategorizationsKt::isSword) == null
                    ? Stage.NoSword : Stage.Waiting;
            }
        }
        if (now < retryAt) {
            return selectedMode == ComboMode.None ? null : Stage.Waiting;
        }
        if (startedAt == 0L) {
            startedAt = now;
        }
        ModuleCrystalAura2.ComboGroup config = ModuleCrystalAura2.INSTANCE.Combo;
        long duration = config.maxDuration.get();
        if (explodedAt != 0L) {
            duration = Math.max(duration, MIN_ANCHOR_FOLLOW_UP_MS + config.anchorSettleDelay.get());
        }
        if (!swordLiftObserved && elapsedMs(startedAt, now) >= duration) {
            if (ownsAnchorSequence(selectedMode)) {
                complete = true;
                return null;
            }
            resetSequence(selectedMode, selectedTargetId);
            retryAt = now + ModuleCrystalAura2.INSTANCE.Combo.retryDelay.get() * NANOS_PER_MS;
            return Stage.TimedOut;
        }

        Stage stage = switch (selectedMode) {
            case None -> null;
            case SwordCrystal -> swordCrystal(target, now);
            case AnchorPearlCrystal -> anchorPearlCrystal(target, now);
        };
        if (stage == Stage.Acting) {
            startedAt = now;
        }
        return stage;
    }

    public static void reset() {
        resetSequence(ComboMode.None, -1);
        retryAt = 0L;
    }

    public static void onCrystalPlaced() {
        if (awaitingSwordFollowUp()) {
            long now = System.nanoTime();
            actionClock.markAction(now);
            startedAt = now;
        }
    }

    public static void onCrystalBroke() {
        if (mode == ComboMode.AnchorPearlCrystal && complete) {
            anchorFollowUpFinished = true;
        }
        if (awaitingSwordFollowUp()) {
            swordCrystalBroke = true;
            startedAt = System.nanoTime();
        }
    }

    private static void updateSwordWindow(LivingEntity target, long now) {
        if (!awaitingSwordFollowUp()) {
            return;
        }
        if (swordLiftObserved) {
            if (!target.onGround() || target.getDeltaMovement().y > LIFT_THRESHOLD) {
                return;
            }
        } else {
            if (!target.onGround() && (target.getY() - swordHitHeight > LIFT_THRESHOLD
                || target.getDeltaMovement().y > LIFT_THRESHOLD)) {
                swordLiftObserved = true;
                return;
            }
            if (!swordCrystalBroke || elapsedMs(swordHitAt, now) < LIFT_CONFIRMATION_MS) {
                return;
            }
        }

        swordHitAt = 0L;
        swordLiftObserved = false;
        swordCrystalBroke = false;
        startedAt = 0L;
        actionClock.reset();
        retryAt = now + ModuleCrystalAura2.INSTANCE.Combo.retryDelay.get() * NANOS_PER_MS;
    }

    private static Stage swordCrystal(LivingEntity target, long now) {
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        if (swordHitAt != 0L) {
            if (elapsedMs(swordHitAt, now) >= module.Combo.swordCrystalDelay.get() && actionClock.isReady(now)) {
                return null;
            }
            return Stage.Waiting;
        }
        if (!actionClock.isReady(now)) {
            return Stage.Waiting;
        }
        LocalPlayer player = player();
        if (target.distanceToSqr(player) > SWORD_REACH * SWORD_REACH) {
            return Stage.OutOfRange;
        }
        HotbarItemSlot sword = findUsableSlot(Slots.Hotbar, ItemCategorizationsKt::isSword);
        if (sword == null) {
            return Stage.NoSword;
        }

        Rotation rotation = Rotation.lookingAt(
            target.position().add(0.0, target.getEyeHeight() * 0.6, 0.0), player.getEyePosition()
        );
        requestTurn(rotation);
        if (EntityRaytracingKt.isLookingAtEntity(
            target, SWORD_REACH, aimRotation()
        ) == null) {
            return Stage.Rotating;
        }

        double hitHeight = target.getY();
        if (!CrystalAura2ActionController.prepareSlot(sword)
            || !CombatExtensionsKt.attackEntity(target, SwingMode.DO_NOT_HIDE)) {
            return Stage.Waiting;
        }
        ModuleCrystalAura2.requestInteractionPositionUpdate();
        swordHitAt = now;
        swordHitHeight = hitHeight;
        actionClock.markAction(now);
        return Stage.Acting;
    }

    private static Stage anchorPearlCrystal(LivingEntity target, long now) {
        ModuleCrystalAura2 module = ModuleCrystalAura2.INSTANCE;
        if (WorldExtensionsKt.getRespawnAnchorWorks(player().level())) {
            return Stage.NoAnchor;
        }
        if (anchor == null) {
            if (!actionClock.isReady(now)) {
                return Stage.Waiting;
            }
            if (SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.ENDER_PEARL) == null) {
                return Stage.NoPearl;
            }
            BlockPos selected = CrystalAura2Spots.nearestAnchor(target, player().getEyePosition(), module.range.get());
            if (selected == null) {
                HotbarItemSlot slot = findUsableSlot(Slots.OffhandWithHotbar, stack -> stack.is(Items.RESPAWN_ANCHOR));
                if (slot == null) {
                    return Stage.NoAnchor;
                }
                selected = CrystalAura2Spots.findNewAnchor(target, slot);
            }
            if (selected == null) {
                return Stage.NoAnchor;
            }
            anchor = selected;
        }

        if (explodedAt == 0L) {
            return prepareAnchor(BlockExtensionsKt.getStateOrEmpty(anchor), now);
        }
        if (elapsedMs(explodedAt, now) < module.Combo.anchorSettleDelay.get()) {
            return Stage.Waiting;
        }

        BlockPos floor = CrystalAura2Spots.craterFloor(anchor);
        if (floor == null) {
            return Stage.NoBase;
        }
        LocalPlayer player = player();
        if (pearlThrown && CrystalAura2Spots.isInCrater(floor)) {
            complete = true;
            return null;
        }
        if (pearlThrown || !actionClock.isReady(now)) {
            return Stage.Waiting;
        }

        HotbarItemSlot pearl = findUsableSlot(Slots.OffhandWithHotbar, stack -> stack.is(Items.ENDER_PEARL));
        if (pearl == null) {
            return Stage.NoPearl;
        }
        PearlShotSolver.Shot shot = PearlShotSolver.INSTANCE.solve(
            player, new PearlShotSolver.Landing(floor), 200
        );
        if (shot == null) {
            return Stage.Waiting;
        }
        if (!aimReady(shot.getRotation())) {
            return Stage.Rotating;
        }

        if (!CrystalAura2ActionController.prepareSlot(pearl)) {
            return Stage.Waiting;
        }
        Rotation interactionRotation = aimRotation();
        InteractionResult result = InteractionUtilsKt.useItem(
            pearl.getUseHand(), interactionRotation.yaw(), interactionRotation.pitch(), SwingMode.DO_NOT_HIDE
        );
        if (!(result instanceof InteractionResult.Success)) {
            return Stage.Waiting;
        }
        ModuleCrystalAura2.requestInteractionPositionUpdate();
        pearlThrown = true;
        actionClock.markAction(now);
        return Stage.Acting;
    }

    private static Stage prepareAnchor(BlockState state, long now) {
        boolean anchorExists = state.getBlock() == Blocks.RESPAWN_ANCHOR;
        if (pendingAnchorStep != null) {
            boolean observed = switch (pendingAnchorStep) {
                case Place -> anchorExists;
                case Charge -> anchorExists && state.getValue(RespawnAnchorBlock.CHARGE) >= expectedCharge;
                case Guard -> CrystalAura2Spots.guardPlacedAt(guard);
                case Detonate -> !anchorExists;
            };
            if (!observed) {
                return Stage.Waiting;
            }
            AnchorStep confirmed = pendingAnchorStep;
            pendingAnchorStep = null;
            if (confirmed == AnchorStep.Detonate) {
                explodedAt = now;
                return Stage.Acting;
            }
        }

        if (!actionClock.isReady(now)) {
            return Stage.Waiting;
        }
        if (!anchorExists) {
            Stage stage = CrystalAura2Spots.placeAnchorAt(anchor);
            if (stage == Stage.NoBase || stage == Stage.NoAnchor) {
                anchor = null;
            }
            return recordAnchorAction(stage, AnchorStep.Place, now);
        }

        int charge = state.getValue(RespawnAnchorBlock.CHARGE);
        if (charge < MAX_ANCHOR_CHARGE) {
            expectedCharge = charge + 1;
            return recordAnchorAction(CrystalAura2Spots.chargeAnchor(anchor), AnchorStep.Charge, now);
        }

        guard = CrystalAura2Spots.guardPos(anchor);
        if (!CrystalAura2Spots.guardPlacedAt(guard)) {
            return recordAnchorAction(CrystalAura2Spots.placeGuard(guard), AnchorStep.Guard, now);
        }
        return recordAnchorAction(CrystalAura2Spots.detonateAnchor(anchor), AnchorStep.Detonate, now);
    }

    private static Stage recordAnchorAction(Stage stage, AnchorStep step, long now) {
        if (stage == Stage.Acting) {
            pendingAnchorStep = step;
            ModuleCrystalAura2.requestInteractionPositionUpdate();
            actionClock.markAction(now);
        }
        return stage;
    }

    static boolean ownsAnchorSequence(ComboMode selectedMode) {
        return mode == ComboMode.AnchorPearlCrystal && mode == selectedMode && !anchorFollowUpFinished
            && (pendingAnchorStep == AnchorStep.Detonate || explodedAt != 0L || complete);
    }

    static boolean awaitingSwordFollowUp() {
        return swordHitAt != 0L;
    }

    static boolean keepsTarget(LivingEntity target, ComboMode selectedMode) {
        return mode == selectedMode && targetId == target.getId()
            && (awaitingSwordFollowUp() || anchor != null && !complete);
    }

    static HotbarItemSlot findUsableSlot(Iterable<HotbarItemSlot> slots, Predicate<ItemStack> predicate) {
        if (ModuleCrystalAura2.INSTANCE.autoSwitch.get()) {
            return SlotsKt.findClosestSlot(slots, predicate::test);
        }
        int selected = SilentHotbar.INSTANCE.getServersideSlot();
        for (HotbarItemSlot slot : slots) {
            Integer index = slot.getHotbarIndex();
            if ((index == null || index == selected) && predicate.test(slot.getItemStack())) {
                return slot;
            }
        }
        return null;
    }

    static Rotation aimRotation() {
        return ModuleCrystalAura2.INSTANCE.silentRotation()
            ? RotationManager.INSTANCE.getServerRotation() : new Rotation(player().getYRot(), player().getXRot());
    }

    static boolean aimReady(Rotation rotation) {
        requestTurn(rotation);
        return aimRotation().directionAngleTo(rotation) <= AIM_TOLERANCE;
    }

    private static void resetSequence(ComboMode selectedMode, int selectedTarget) {
        mode = selectedMode;
        targetId = selectedTarget;
        startedAt = 0L;
        actionClock.reset();
        retryAt = 0L;
        swordHitAt = 0L;
        swordHitHeight = 0.0;
        swordLiftObserved = false;
        swordCrystalBroke = false;
        anchor = null;
        guard = null;
        pendingAnchorStep = null;
        expectedCharge = 0;
        explodedAt = 0L;
        pearlThrown = false;
        complete = false;
        anchorFollowUpFinished = false;
    }

    private static int randomJitter() {
        IntRange range = ModuleCrystalAura2.INSTANCE.Combo.actionJitter.get();
        if (range.getFirst() >= range.getLast()) {
            return range.getFirst();
        }
        return ThreadLocalRandom.current().nextInt(range.getFirst(), range.getLast() + 1);
    }

    private static long elapsedMs(long start, long now) {
        return (now - start) / NANOS_PER_MS;
    }

    private static void requestTurn(Rotation rotation) {
        if (!ModuleCrystalAura2.INSTANCE.silentRotation()) {
            return;
        }
        RotationManager.INSTANCE.setRotationTarget(
            new RotationTarget(
                rotation, null, List.of(ROTATION_PROCESSOR), 3, 0.5f, false, MovementCorrection.SILENT, null
            ),
            Priority.IMPORTANT_FOR_USAGE_2, ModuleCrystalAura2.INSTANCE
        );
    }

    private static LocalPlayer player() {
        return Minecraft.getInstance().player;
    }
}
