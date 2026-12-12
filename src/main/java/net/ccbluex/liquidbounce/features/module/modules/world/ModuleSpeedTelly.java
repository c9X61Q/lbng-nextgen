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
package net.ccbluex.liquidbounce.features.module.modules.world;

import com.mojang.blaze3d.platform.InputConstants;
import net.ccbluex.liquidbounce.config.types.RangedValue;
import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.event.EventState;
import net.ccbluex.liquidbounce.event.events.PlayerNetworkMovementTickEvent;
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ModuleScaffold;
import net.ccbluex.liquidbounce.features.module.modules.world.scaffold.ScaffoldBlockItemSelection;
import net.ccbluex.liquidbounce.utils.aiming.RotationManager;
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.aiming.features.MovementCorrection;
import net.ccbluex.liquidbounce.utils.block.SwingMode;
import net.ccbluex.liquidbounce.utils.client.SilentHotbar;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.input.InputBind;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.inventory.SlotsKt;
import net.ccbluex.liquidbounce.utils.kotlin.Priority;
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Places bridge blocks along the player's movement without taking over movement input. */
public final class ModuleSpeedTelly extends ClientModule {
    public static final ModuleSpeedTelly INSTANCE = new ModuleSpeedTelly();

    private static final double MAX_AIM_DISTANCE_PAST_EDGE = 1.25;
    private static final double BUMP_DISTANCE_PAST_EDGE = 0.35;
    private static final double RAISED_LANDING_CLEARANCE = 0.02;

    public final RangedValue<Integer> variationChance = integer("VariationChance", 18, 0, 100, "%");
    public final Value<Boolean> raisedSteps = bool("RaisedSteps", true);
    public final Value<Boolean> loweredSteps = bool("LoweredSteps", true);
    public final Value<Boolean> bumps = bool("Bumps", true);

    private Bridge bridge;
    private Placement pendingPlacement;

    private ModuleSpeedTelly() {
        super(
            "SpeedTelly", ModuleCategories.WORLD, InputConstants.KEY_B, InputBind.BindAction.TOGGLE,
            false, false, false, true, List.of(), false
        );
        on(RotationUpdateEvent.class, event -> planTick());
        on(PlayerNetworkMovementTickEvent.class, event -> {
            if (event.getState() == EventState.POST && pendingPlacement != null) {
                LocalPlayer player = getMc().player;
                if (canBridge(player) && movementDirection(player).lengthSqr() > 0.0) {
                    tryPlace(player, pendingPlacement);
                }
                pendingPlacement = null;
            }
        });
        on(WorldChangeEvent.class, event -> stopBridge());
    }

    private void planTick() {
        pendingPlacement = null;
        LocalPlayer player = getMc().player;
        if (!canBridge(player)) {
            stopBridge();
            return;
        }

        Vec3 movement = movementDirection(player);
        HotbarItemSlot slot = findBlockSlot();
        if (slot == null || movement.lengthSqr() == 0.0) {
            stopBridge();
            return;
        }

        Level level = player.level();
        BlockPos underPlayer = player.blockPosition().below();
        if (bridge == null) {
            if (!player.onGround() || !isSupport(level, underPlayer)) {
                return;
            }
            bridge = new Bridge(underPlayer, chooseVariation());
        }
        if (bridge.descent != null) {
            double landingY = bridge.descent.getY() + 1.0;
            if (player.getY() < landingY - 0.1 || !isSupport(level, bridge.descent)) {
                stopBridge();
                return;
            }
            if (!player.onGround() || player.getY() > landingY + 0.05) {
                return;
            }
            bridge.descent = null;
        }
        if (player.onGround() && !underPlayer.equals(bridge.support) && isSupport(level, underPlayer)) {
            advanceSupport(underPlayer);
        }
        if (bridge.raisedSupport != null && sameColumn(underPlayer, bridge.raisedSupport)
            && isSupport(level, bridge.raisedSupport) && player.getY() >= bridge.raisedSupport.getY() + 1.0) {
            advanceSupport(bridge.raisedSupport);
            bridge.raisedSupport = null;
        }

        Direction direction = nextFace(bridge.support, player.position(), movement);
        BlockPos next = bridge.support.relative(direction);
        double overhang = overhang(bridge.support, direction, player.position());
        if (overhang >= 0.0 && isSupport(level, next)) {
            advanceSupport(next);
            direction = nextFace(bridge.support, player.position(), movement);
            next = bridge.support.relative(direction);
            overhang = overhang(bridge.support, direction, player.position());
        }
        if (!isSupport(level, bridge.support) || overhang > MAX_AIM_DISTANCE_PAST_EDGE
            || player.getY() < bridge.support.getY() + 0.9 || !level.getWorldBorder().isWithinBounds(next)) {
            stopBridge();
            return;
        }

        if (bridge.variation == Variation.LOWER && player.onGround() && canDescend(level, next, direction)) {
            bridge.descent = next.below();
            return;
        }

        Vec3 motion = predictedMotion(player, movement);
        boolean gapAhead = !player.onGround() || TellyMovementPrediction.wouldFallAfterOneBlock(player, movement);
        if (gapAhead && level.getBlockState(next).canBeReplaced()
            && overhang(bridge.support, direction, player.position().add(motion)) > 0.0) {
            Placement forward = new Placement(bridge.support, next, direction, slot, PlacementKind.FORWARD);
            if (overhang <= 0.0 || !tryPlace(player, forward)) {
                aimAtPlacement(player, forward, motion);
            }
            return;
        }

        Placement variation = findOptionalPlacement(player, slot, motion, direction);
        if (variation != null) {
            aimAtPlacement(player, variation, motion);
        }
    }

    private void advanceSupport(BlockPos support) {
        if (support.equals(bridge.support)) {
            return;
        }
        if (bridge.builtSupport && bridge.variation == Variation.BUMP && support.getY() == bridge.support.getY()) {
            bridge.bumpSupport = bridge.support;
        }
        bridge.builtSupport = support.equals(bridge.lastForwardPlaced) || support.equals(bridge.raisedSupport);
        bridge.support = support;
        bridge.variation = chooseVariation();
    }

    private Vec3 movementDirection(LocalPlayer player) {
        DirectionalInput keys = new DirectionalInput(getMc().options);
        float forward = (keys.getForwards() ? 1f : 0f) - (keys.getBackwards() ? 1f : 0f);
        float sideways = (keys.getLeft() ? 1f : 0f) - (keys.getRight() ? 1f : 0f);
        return Entity.getInputVector(new Vec3(sideways, 0.0, forward), 1.0f, player.getYRot());
    }

    private static Vec3 predictedMotion(LocalPlayer player, Vec3 movement) {
        Vec3 velocity = player.getDeltaMovement();
        double observedX = player.getX() - player.xo;
        double observedZ = player.getZ() - player.zo;
        double observedSpeedSquared = observedX * observedX + observedZ * observedZ;
        if (observedSpeedSquared <= 0.64 && observedX * movement.x + observedZ * movement.z > 0.0) {
            return new Vec3(observedX, velocity.y, observedZ);
        }
        return velocity;
    }

    private static Direction nextFace(BlockPos support, Vec3 position, Vec3 movement) {
        Direction x = movement.x >= 0 ? Direction.EAST : Direction.WEST;
        Direction z = movement.z >= 0 ? Direction.SOUTH : Direction.NORTH;
        double xDistance = Math.abs(movement.x) < 1.0E-5 ? Double.POSITIVE_INFINITY
            : -overhang(support, x, position) / Math.abs(movement.x);
        double zDistance = Math.abs(movement.z) < 1.0E-5 ? Double.POSITIVE_INFINITY
            : -overhang(support, z, position) / Math.abs(movement.z);
        return xDistance < zDistance ? x : z;
    }

    private static boolean canDescend(Level level, BlockPos next, Direction direction) {
        BlockPos lower = next.below();
        BlockPos runway = lower.relative(direction);
        return isSupport(level, lower) && isSupport(level, runway)
            && hasHeadroom(level, lower) && hasHeadroom(level, runway);
    }

    private Placement findOptionalPlacement(LocalPlayer player, HotbarItemSlot slot, Vec3 motion, Direction direction) {
        Level level = player.level();
        BlockPos base = bridge.raiseBase;
        if (base != null) {
            BlockPos raised = base.above();
            if (player.onGround() || overhang(base, direction, player.position()) > 0.0) {
                bridge.raiseBase = null;
            } else if (isSupport(level, base) && level.getBlockState(raised).canBeReplaced()
                && hasHeadroom(level, raised) && canStepOntoRaisedBlock(player, raised, motion)) {
                return new Placement(base, raised, Direction.UP, slot, PlacementKind.RAISE);
            }
        }

        BlockPos bumpBase = bridge.bumpSupport;
        if (bumpBase != null && overhang(bumpBase, direction, player.position()) > BUMP_DISTANCE_PAST_EDGE) {
            BlockPos bump = bumpBase.above();
            if (isSupport(level, bumpBase) && level.getBlockState(bump).canBeReplaced()) {
                return new Placement(bumpBase, bump, Direction.UP, slot, PlacementKind.BUMP);
            }
            bridge.bumpSupport = null;
        }
        return null;
    }

    private static boolean canStepOntoRaisedBlock(LocalPlayer player, BlockPos raised, Vec3 motion) {
        double top = raised.getY() + 1.0 + RAISED_LANDING_CLEARANCE;
        return player.getY() >= top && player.getY() + motion.y >= top;
    }

    private static boolean hasHeadroom(Level level, BlockPos support) {
        for (int offset = 1; offset <= 2; offset++) {
            BlockPos pos = support.above(offset);
            if (!level.getBlockState(pos).getCollisionShape(level, pos).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameColumn(BlockPos first, BlockPos second) {
        return first.getX() == second.getX() && first.getZ() == second.getZ();
    }

    private Variation chooseVariation() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        if (random.nextInt(100) >= variationChance.get()) {
            return Variation.NONE;
        }
        List<Variation> options = new ArrayList<>(3);
        if (raisedSteps.get()) {
            options.add(Variation.RAISE);
        }
        if (loweredSteps.get()) {
            options.add(Variation.LOWER);
        }
        if (bumps.get()) {
            options.add(Variation.BUMP);
        }
        return options.isEmpty() ? Variation.NONE : options.get(random.nextInt(options.size()));
    }

    private void aimAtPlacement(LocalPlayer player, Placement placement, Vec3 motion) {
        Direction face = placement.face();
        Vec3 point = Vec3.atCenterOf(placement.support()).add(
            face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5
        );
        pendingPlacement = placement;
        requestAim(Rotation.lookingAt(point, player.getEyePosition().add(motion)));
    }

    private boolean canBridge(LocalPlayer player) {
        return getInGame() && player != null && getMc().gui.screen() == null
            && !player.isDeadOrDying() && !player.isSpectator() && !player.isPassenger()
            && !player.getAbilities().flying && !player.isFallFlying() && !player.isInWater()
            && !player.isUsingItem() && !getMc().options.keyShift.isDown() && !ModuleScaffold.INSTANCE.getRunning();
    }

    private static HotbarItemSlot findBlockSlot() {
        var blockSelection = ScaffoldBlockItemSelection.INSTANCE;
        var slots = SilentHotbar.INSTANCE.isSlotModified() ? List.of(HotbarItemSlot.OFFHAND) : Slots.OffhandWithHotbar;
        return SlotsKt.findClosestSlot(slots, stack ->
            blockSelection.isValidBlock(stack) && !blockSelection.isBlockUnfavourable(stack)
        );
    }

    private boolean tryPlace(LocalPlayer player, Placement placement) {
        Level level = player.level();
        if (!level.getBlockState(placement.next()).canBeReplaced() || !isSupport(level, placement.support())
            || player.getBoundingBox().intersects(new AABB(placement.next()))) {
            return false;
        }
        if (placement.kind() == PlacementKind.RAISE && !canStepOntoRaisedBlock(player, placement.next(), Vec3.ZERO)) {
            return false;
        }
        Rotation aim = RotationManager.INSTANCE.getActualServerRotation();
        Vec3 eye = player.getEyePosition();
        BlockHitResult hit = level.clip(new ClipContext(
            eye, eye.add(Vec3.directionFromRotation(aim.pitch(), aim.yaw()).scale(player.blockInteractionRange())),
            ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
        ));
        if (hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(placement.support())
            || hit.getDirection() != placement.face()) {
            return false;
        }

        HotbarItemSlot slot = placement.slot();
        var blockSelection = ScaffoldBlockItemSelection.INSTANCE;
        if (!blockSelection.isValidBlock(slot.getItemStack()) || blockSelection.isBlockUnfavourable(slot.getItemStack())) {
            return false;
        }
        Integer index = slot.getHotbarIndex();
        SilentHotbar hotbar = SilentHotbar.INSTANCE;
        if (index != null && (hotbar.isSlotModified()
            || (index != hotbar.getClientsideSlot() && !hotbar.selectSlotSilently(this, slot, 1)))) {
            return false;
        }

        InteractionResult result;
        try {
            result = InteractionUtilsKt.interactBlock(hit, slot.getUseHand(), SwingMode.DO_NOT_HIDE);
        } finally {
            hotbar.resetSlot(this);
        }
        if (result instanceof InteractionResult.Success) {
            switch (placement.kind()) {
                case FORWARD -> {
                    bridge.lastForwardPlaced = placement.next();
                    if (bridge.variation == Variation.RAISE && !player.onGround()) {
                        bridge.raiseBase = placement.next();
                    }
                }
                case RAISE -> {
                    bridge.raisedSupport = placement.next();
                    bridge.raiseBase = null;
                }
                case BUMP -> bridge.bumpSupport = null;
            }
            return true;
        }
        return false;
    }

    private void requestAim(Rotation aim) {
        // Keep movement relative to the player's view while aiming the interaction.
        RotationManager.INSTANCE.setRotationTarget(
            new RotationTarget(aim, null, List.of(), 1, 1f, false, MovementCorrection.OFF, null),
            Priority.IMPORTANT_FOR_USAGE_2, this
        );
    }

    private static double overhang(BlockPos support, Direction direction, Vec3 position) {
        return (position.x - support.getX() - 0.5) * direction.getStepX()
            + (position.z - support.getZ() - 0.5) * direction.getStepZ() - 0.5;
    }

    private static boolean isSupport(Level level, BlockPos pos) {
        return level.getBlockState(pos).isCollisionShapeFullBlock(level, pos);
    }

    private void stopBridge() {
        bridge = null;
        pendingPlacement = null;
    }

    @Override
    public void onDisabled() {
        stopBridge();
    }

    private enum Variation { NONE, RAISE, LOWER, BUMP }

    private enum PlacementKind { FORWARD, RAISE, BUMP }

    private record Placement(BlockPos support, BlockPos next, Direction face, HotbarItemSlot slot, PlacementKind kind) {
    }

    private static final class Bridge {
        private BlockPos support;
        private Variation variation;
        private BlockPos lastForwardPlaced;
        private BlockPos raiseBase;
        private BlockPos raisedSupport;
        private BlockPos descent;
        private BlockPos bumpSupport;
        private boolean builtSupport;

        private Bridge(BlockPos support, Variation variation) {
            this.support = support;
            this.variation = variation;
        }
    }
}
