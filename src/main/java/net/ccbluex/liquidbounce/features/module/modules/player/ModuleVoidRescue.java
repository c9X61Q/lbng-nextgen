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
package net.ccbluex.liquidbounce.features.module.modules.player;

import com.google.common.base.Predicates;
import com.mojang.blaze3d.platform.InputConstants;
import kotlin.ranges.IntRange;
import net.ccbluex.liquidbounce.config.types.RangedValue;
import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.event.events.GameRenderTaskQueueEvent;
import net.ccbluex.liquidbounce.event.events.GameTickEvent;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.features.module.modules.movement.ModuleFreeze;
import net.ccbluex.liquidbounce.render.RenderShortcutsKt;
import net.ccbluex.liquidbounce.utils.aiming.RotationManager;
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.block.BlockExtensionsKt;
import net.ccbluex.liquidbounce.utils.block.SwingMode;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTargetFindingOptions;
import net.ccbluex.liquidbounce.utils.block.targetfinding.ClickTrace;
import net.ccbluex.liquidbounce.utils.block.targetfinding.FailedClick;
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlacementVerificationKt;
import net.ccbluex.liquidbounce.utils.block.targetfinding.TargetFindingKt;
import net.ccbluex.liquidbounce.utils.client.SilentHotbar;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.input.InputBind;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.ccbluex.liquidbounce.utils.inventory.InventoryUtilsKt;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.inventory.SlotsKt;
import net.ccbluex.liquidbounce.utils.kotlin.Priority;
import net.ccbluex.liquidbounce.utils.render.trajectory.PearlShotSolver;
import net.ccbluex.liquidbounce.utils.world.LandingSpot;
import net.ccbluex.liquidbounce.utils.world.LandingSpots;
import net.ccbluex.liquidbounce.utils.world.LevelLandingProbe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

public final class ModuleVoidRescue extends ClientModule {
    public static final ModuleVoidRescue INSTANCE = new ModuleVoidRescue();

    private static final double REACH = 4.5;
    private static final double PLAN_TOLERANCE = 2.5;
    private static final float AIM_TOLERANCE = 1.0f;
    private static final long NANOS_PER_MS = 1_000_000L;

    private final RangedValue<Float> minFallDistance = floating("MinFallDistance", 8f, 3f, 64f, "m");
    private final RangedValue<Integer> platformRadius = integer("PlatformRadius", 5, 1, 16, "blocks");
    private final RangedValue<Integer> groundRadius = integer("GroundRadius", 24, 4, 64, "blocks");
    private final RangedValue<Integer> scanDepth = integer("ScanDepth", 48, 8, 128, "blocks");
    private final RangedValue<Integer> slotLock = integer("SlotLock", 5, 1, 20, "ticks");
    private final RangedValue<Integer> attempts = integer("Attempts", 6, 1, 16, "spots");
    private final RangedValue<IntRange> actionJitter = intRange(
        "ActionJitter", new IntRange(30, 70), new IntRange(0, 250), "ms"
    );

    public final Value<Boolean> blockRescue = bool("Block", true);
    public final Value<Boolean> pearlRescue = bool("Pearl", true);
    public final Value<Boolean> freezeRescue = bool("Freeze", false);

    private Vec3 lastGround;
    private boolean thrown;
    private boolean blockPlaced;
    private long throwReadyAt;
    private PendingBlock pendingBlock;
    private long blockActionSentAt;
    private PearlShotSolver.Shot plan;
    private double planX;
    private double planY;
    private double planZ;
    private boolean freezeRequested;

    private ModuleVoidRescue() {
        super(
            "VoidRescue", ModuleCategories.PLAYER, InputConstants.UNKNOWN.getValue(),
            InputBind.BindAction.TOGGLE, false, false, false, false,
            List.of("VoidPearl", "FallPearl", "PearlSave"), false
        );
        on(WorldChangeEvent.class, event -> reset());
        on(GameTickEvent.class, event -> tick());
        on(GameRenderTaskQueueEvent.class, event -> updateFreezeFallback());
    }

    private void tick() {
        if (!getInGame()) {
            return;
        }
        LocalPlayer player = getPlayer();
        if (player.onGround()) {
            if (BlockExtensionsKt.canStandOn(player.blockPosition().below())) {
                lastGround = player.position();
            }
            clearPlan();
            return;
        }
        if (thrown || blockPlaced || !isFalling(player) || !deepEnough()) {
            return;
        }

        if (blockRescue.get() && tryBlockRescue()) {
            return;
        }

        HotbarItemSlot slot = pearlRescue.get()
            ? SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.ENDER_PEARL) : null;
        if (slot != null) {
            PearlShotSolver.Shot shot = ensurePlan();
            if (shot != null) {
                aimAndThrow(slot, shot.getRotation());
                return;
            }
        }
        requestFreezeFallback();
    }

    private void updateFreezeFallback() {
        if (!freezeRequested || !getInGame()) {
            return;
        }
        LocalPlayer player = getPlayer();
        if (player.onGround() || !isFalling(player)) {
            releaseFreezeFallback();
            clearPlan();
            return;
        }

        HotbarItemSlot blockSlot = findBlockSlot();
        boolean blockAvailable = blockRescue.get() && blockSlot != null && findBlockPlacement(blockSlot) != null;
        boolean pearlAvailable = pearlRescue.get()
            && SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.ENDER_PEARL) != null && ensurePlan() != null;
        VoidRescueMethod method = VoidRescuePolicy.selectVoidRescueMethod(
            blockAvailable, pearlAvailable, blockRescue.get(), pearlRescue.get(), freezeRescue.get()
        );
        if (method != VoidRescueMethod.FREEZE) {
            releaseFreezeFallback();
        }
    }

    private boolean tryBlockRescue() {
        if (pendingBlock == null) {
            HotbarItemSlot slot = findBlockSlot();
            if (slot == null) {
                return false;
            }
            BlockPlacementTarget placement = findBlockPlacement(slot);
            if (placement == null) {
                return false;
            }
            pendingBlock = new PendingBlock(slot, placement);
        }

        BlockPlacementTarget placement = pendingBlock.target;
        if (!BlockExtensionsKt.getStateOrEmpty(placement.getPlacedBlock()).canBeReplaced()) {
            blockPlaced = true;
            pendingBlock = null;
            blockActionSentAt = 0L;
            return true;
        }
        if (blockActionSentAt != 0L) {
            if (System.nanoTime() - blockActionSentAt < 1_000_000_000L) {
                return true;
            }
            pendingBlock = null;
            blockActionSentAt = 0L;
            return true;
        }

        LocalPlayer player = getPlayer();
        Vec3 predictedEye = player.getEyePosition().add(player.getDeltaMovement());
        Rotation aimRotation = Rotation.lookingAt(placement.getBlockHitResult().getLocation(), predictedEye);
        if (PlacementVerificationKt.verifyClick(
            placement, aimRotation, REACH, ClickTrace.WORLD, FailedClick.NOTHING
        ) == null) {
            pendingBlock = null;
            return true;
        }

        requestTurn(aimRotation);
        BlockHitResult hit = PlacementVerificationKt.verifyClick(
            placement, RotationManager.INSTANCE.getServerRotation(), REACH, ClickTrace.WORLD, FailedClick.NOTHING
        );
        if (hit == null) {
            throwReadyAt = 0L;
            return true;
        }
        if (!actionDelayElapsed()) {
            return true;
        }

        SilentHotbar.INSTANCE.selectSlotSilently(this, pendingBlock.slot, slotLock.get());
        InteractionResult result = InteractionUtilsKt.interactBlock(
            hit, pendingBlock.slot.getUseHand(), SwingMode.DO_NOT_HIDE
        );
        if (result instanceof InteractionResult.Success) {
            blockActionSentAt = System.nanoTime();
        } else {
            pendingBlock = null;
        }
        throwReadyAt = 0L;
        return true;
    }

    private HotbarItemSlot findBlockSlot() {
        return SlotsKt.findClosestSlot(
            Slots.OffhandWithHotbar, stack -> stack.getItem() instanceof BlockItem
        );
    }

    private BlockPlacementTarget findBlockPlacement(HotbarItemSlot slot) {
        for (BlockPos pos : rescueCandidates()) {
            if (!BlockExtensionsKt.getStateOrEmpty(pos).canBeReplaced() || !isUnobstructed(pos)) {
                continue;
            }
            BlockPlacementTargetFindingOptions options = CrystalPlacementOptions.create(slot, REACH);
            BlockPlacementTarget placement = TargetFindingKt.findBestBlockPlacementTarget(pos, options);
            if (placement != null) {
                return placement;
            }
        }
        return null;
    }

    private List<BlockPos> rescueCandidates() {
        LocalPlayer player = getPlayer();
        BlockPos feet = player.blockPosition();
        List<BlockPos> candidates = new ArrayList<>(81);
        for (int y = feet.getY(); y >= feet.getY() - 2; y--) {
            for (int x = feet.getX() - 1; x <= feet.getX() + 1; x++) {
                for (int z = feet.getZ() - 1; z <= feet.getZ() + 1; z++) {
                    candidates.add(new BlockPos(x, y, z));
                }
            }
        }
        candidates.sort(Comparator
            .comparingDouble((BlockPos pos) ->
                Math.abs(pos.getX() + 0.5 - player.getX()) + Math.abs(pos.getZ() + 0.5 - player.getZ()))
            .thenComparingDouble(pos -> pos.distSqr(feet)));
        return candidates;
    }

    private void aimAndThrow(HotbarItemSlot slot, Rotation rotation) {
        requestTurn(rotation);
        if (!aimSettled(rotation) || !actionDelayElapsed()) {
            return;
        }
        Rotation current = RotationManager.INSTANCE.getCurrentRotation();
        Rotation interactionRotation = current != null ? current : RotationManager.INSTANCE.getServerRotation();
        InteractionResult result = InventoryUtilsKt.useHotbarSlotOrOffhand(
            this, slot, slotLock.get(), interactionRotation.yaw(), interactionRotation.pitch(), SwingMode.DO_NOT_HIDE
        );
        if (result instanceof InteractionResult.Success) {
            thrown = true;
        }
        throwReadyAt = 0L;
    }

    private void requestTurn(Rotation rotation) {
        RotationManager.INSTANCE.setRotationTarget(
            new RotationTarget(rotation), Priority.IMPORTANT_FOR_PLAYER_LIFE, this
        );
    }

    private boolean aimSettled(Rotation rotation) {
        boolean arrived = RotationManager.INSTANCE.getServerRotation().directionAngleTo(rotation) <= AIM_TOLERANCE;
        if (!arrived) {
            throwReadyAt = 0L;
        }
        return arrived;
    }

    private boolean actionDelayElapsed() {
        long now = System.nanoTime();
        if (throwReadyAt == 0L) {
            IntRange range = actionJitter.get();
            int jitter = range.getFirst() >= range.getLast() ? range.getFirst()
                : ThreadLocalRandom.current().nextInt(range.getFirst(), range.getLast() + 1);
            throwReadyAt = now + jitter * NANOS_PER_MS;
            return false;
        }
        return now >= throwReadyAt;
    }

    private PearlShotSolver.Shot ensurePlan() {
        LocalPlayer player = getPlayer();
        if (plan != null) {
            double moved = player.position().subtract(planX, planY, planZ).lengthSqr();
            if (moved < PLAN_TOLERANCE * PLAN_TOLERANCE) {
                return plan;
            }
        }

        BlockPos target = findTarget();
        if (target == null) {
            clearPlan();
            return null;
        }
        PearlShotSolver.Shot solved = PearlShotSolver.INSTANCE.solve(
            player, new PearlShotSolver.Landing(target), 200
        );
        if (solved == null) {
            clearPlan();
            return null;
        }
        plan = solved;
        planX = player.getX();
        planY = player.getY();
        planZ = player.getZ();
        return solved;
    }

    private BlockPos findTarget() {
        LocalPlayer player = getPlayer();
        int feetY = Mth.floor(player.getY());
        int floorY = feetY - scanDepth.get();
        LevelLandingProbe probe = new LevelLandingProbe(player.level());
        List<LandingSpot> candidates = new ArrayList<>();
        if (lastGround != null) {
            addCandidates(candidates, LandingSpots.INSTANCE.candidates(
                lastGround.x, lastGround.z, platformRadius.get(), feetY, floorY, true, probe
            ));
        }
        addCandidates(candidates, LandingSpots.INSTANCE.candidates(
            player.getX(), player.getZ(), groundRadius.get(), feetY, floorY, false, probe
        ));

        for (LandingSpot spot : candidates) {
            BlockPos pos = spot.getPos();
            if (PearlShotSolver.INSTANCE.solve(player, new PearlShotSolver.Landing(pos), 200) != null) {
                return pos;
            }
        }
        return null;
    }

    private void addCandidates(List<LandingSpot> output, kotlin.sequences.Sequence<LandingSpot> input) {
        var iterator = input.iterator();
        int count = 0;
        while (iterator.hasNext() && count++ < attempts.get()) {
            output.add(iterator.next());
        }
    }

    private boolean deepEnough() {
        LocalPlayer player = getPlayer();
        int feetY = Mth.floor(player.getY());
        LevelLandingProbe probe = new LevelLandingProbe(player.level());
        Integer ground = probe.standableY(
            Mth.floor(player.getX()), Mth.floor(player.getZ()), feetY - 1, feetY - scanDepth.get()
        );
        return ground == null || feetY - ground >= minFallDistance.get();
    }

    private boolean isFalling(LocalPlayer player) {
        if (player.isFallFlying() || player.getAbilities().flying || player.isPassenger()
            || player.isDeadOrDying() || player.getHealth() <= 0f) {
            return false;
        }
        return player.getDeltaMovement().y < 0.0 || player.fallDistance > 0f;
    }

    private void requestFreezeFallback() {
        VoidRescueMethod method = VoidRescuePolicy.selectVoidRescueMethod(
            false, false, blockRescue.get(), pearlRescue.get(), freezeRescue.get()
        );
        if (method != VoidRescueMethod.FREEZE) {
            return;
        }
        freezeRequested = true;
        ModuleFreeze.INSTANCE.setEnabled(true);
    }

    private void releaseFreezeFallback() {
        freezeRequested = false;
        ModuleFreeze.INSTANCE.setEnabled(false);
    }

    private void clearPlan() {
        pendingBlock = null;
        blockActionSentAt = 0L;
        plan = null;
        thrown = false;
        blockPlaced = false;
        throwReadyAt = 0L;
    }

    private boolean isUnobstructed(BlockPos pos) {
        return BlockExtensionsKt.isUnobstructed(
            pos, null, RenderShortcutsKt.FULL_BOX, Predicates.alwaysTrue()
        );
    }

    public boolean thrownForTest() {
        return thrown;
    }

    @Override
    public void onDisabled() {
        reset();
    }

    private void reset() {
        lastGround = null;
        clearPlan();
        if (freezeRequested) {
            releaseFreezeFallback();
        }
    }

    private static final class PendingBlock {
        private final HotbarItemSlot slot;
        private final BlockPlacementTarget target;

        private PendingBlock(HotbarItemSlot slot, BlockPlacementTarget target) {
            this.slot = slot;
            this.target = target;
        }
    }

    private static final class CrystalPlacementOptions {
        private static BlockPlacementTargetFindingOptions create(HotbarItemSlot slot, double range) {
            return new BlockPlacementTargetFindingOptions(
                net.ccbluex.liquidbounce.utils.block.targetfinding.BlockOffsetOptions.Default,
                new net.ccbluex.liquidbounce.utils.block.targetfinding.FaceHandlingOptions(
                    net.ccbluex.liquidbounce.utils.block.targetfinding.ClickableCenterTargetPositionFactory.INSTANCE,
                    false
                ),
                slot.getItemStack(),
                new net.ccbluex.liquidbounce.utils.block.targetfinding.PlayerLocationOnPlacement(),
                range
            );
        }
    }
}
