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

import com.mojang.blaze3d.platform.InputConstants;
import kotlin.sequences.Sequence;
import net.ccbluex.liquidbounce.config.types.RangedValue;
import net.ccbluex.liquidbounce.event.events.GameTickEvent;
import net.ccbluex.liquidbounce.event.events.WorldChangeEvent;
import net.ccbluex.liquidbounce.features.module.ClientModule;
import net.ccbluex.liquidbounce.features.module.ModuleCategories;
import net.ccbluex.liquidbounce.utils.aiming.RotationManager;
import net.ccbluex.liquidbounce.utils.aiming.RotationTarget;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.block.BlockExtensionsKt;
import net.ccbluex.liquidbounce.utils.block.SwingMode;
import net.ccbluex.liquidbounce.utils.client.SilentHotbar;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.input.InputBind;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.inventory.SlotsKt;
import net.ccbluex.liquidbounce.utils.kotlin.Priority;
import net.ccbluex.liquidbounce.utils.render.trajectory.PearlShotSolver;
import net.ccbluex.liquidbounce.utils.world.LandingSpot;
import net.ccbluex.liquidbounce.utils.world.LandingSpots;
import net.ccbluex.liquidbounce.utils.world.LevelLandingProbe;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;
import java.util.List;

public final class ModuleVoidPearl extends ClientModule {
    public static final ModuleVoidPearl INSTANCE = new ModuleVoidPearl();

    private static final double PLAN_TOLERANCE = 2.5;
    private static final float AIM_TOLERANCE = 1.0f;
    private static final int MAX_FLIGHT_TICKS = 200;

    private final RangedValue<Float> minFallDistance = floating("MinFallDistance", 8f, 3f, 64f, "m");
    private final RangedValue<Integer> platformRadius = integer("PlatformRadius", 5, 1, 16, "blocks");
    private final RangedValue<Integer> groundRadius = integer("GroundRadius", 24, 4, 64, "blocks");
    private final RangedValue<Integer> scanDepth = integer("ScanDepth", 48, 8, 128, "blocks");
    private final RangedValue<Integer> slotLock = integer("SlotLock", 5, 1, 20, "ticks");
    private final RangedValue<Integer> attempts = integer("Attempts", 6, 1, 16, "spots");

    private Vec3 lastGround;
    private ShotPlan plan;
    private boolean thrown;

    private ModuleVoidPearl() {
        super(
            "VoidPearl", ModuleCategories.PLAYER, InputConstants.UNKNOWN.getValue(),
            InputBind.BindAction.TOGGLE, false, false, false, false,
            List.of("VoidRescue", "FallPearl", "PearlSave"), false
        );
        on(WorldChangeEvent.class, event -> reset());
        on(GameTickEvent.class, event -> tick());
    }

    private void tick() {
        if (!getInGame()) {
            return;
        }
        LocalPlayer player = getPlayer();
        if (player.onGround()) {
            // A teleport can leave the on-ground flag set until the next movement tick.
            if (BlockExtensionsKt.canStandOn(player.blockPosition().below())) {
                lastGround = player.position();
            }
            clearFall();
            return;
        }
        if (thrown || !isFalling(player)) {
            return;
        }

        HotbarItemSlot slot = SlotsKt.findClosestSlot(Slots.OffhandWithHotbar, Items.ENDER_PEARL);
        if (slot == null || !deepEnough(player)) {
            return;
        }

        Rotation rotation = planRotation(player);
        if (rotation != null) {
            aimAndThrow(slot, rotation);
        }
    }

    private boolean deepEnough(LocalPlayer player) {
        int feetY = Mth.floor(player.getY());
        LevelLandingProbe probe = new LevelLandingProbe(player.level());
        Integer ground = probe.standableY(
            Mth.floor(player.getX()), Mth.floor(player.getZ()), feetY - 1, feetY - scanDepth.get()
        );
        return ground == null || feetY - ground >= minFallDistance.get();
    }

    private static boolean isFalling(LocalPlayer player) {
        return !player.isFallFlying() && !player.getAbilities().flying && !player.isPassenger()
            && !player.isDeadOrDying() && player.getHealth() > 0f
            && (player.getDeltaMovement().y < 0.0 || player.fallDistance > 0f);
    }

    private Rotation planRotation(LocalPlayer player) {
        Vec3 launchPosition = player.position();
        if (plan != null && launchPosition.distanceToSqr(plan.launchPosition()) < PLAN_TOLERANCE * PLAN_TOLERANCE) {
            return plan.rotation();
        }

        Rotation rotation = findRotation(player);
        plan = rotation == null ? null : new ShotPlan(launchPosition, rotation);
        return rotation;
    }

    private Rotation findRotation(LocalPlayer player) {
        int feetY = Mth.floor(player.getY());
        int floorY = feetY - scanDepth.get();
        LevelLandingProbe probe = new LevelLandingProbe(player.level());
        if (lastGround != null) {
            Rotation platformShot = firstReachableRotation(player, LandingSpots.INSTANCE.candidates(
                lastGround.x, lastGround.z, platformRadius.get(), feetY, floorY, true, probe
            ));
            if (platformShot != null) {
                return platformShot;
            }
        }
        return firstReachableRotation(player, LandingSpots.INSTANCE.candidates(
            player.getX(), player.getZ(), groundRadius.get(), feetY, floorY, false, probe
        ));
    }

    private Rotation firstReachableRotation(LocalPlayer player, Sequence<LandingSpot> candidates) {
        Iterator<LandingSpot> spots = candidates.iterator();
        int budget = attempts.get();
        for (int tried = 0; tried < budget && spots.hasNext(); tried++) {
            PearlShotSolver.Shot shot = PearlShotSolver.INSTANCE.solve(
                player, new PearlShotSolver.Landing(spots.next().getPos()), MAX_FLIGHT_TICKS
            );
            if (shot != null) {
                return shot.getRotation();
            }
        }
        return null;
    }

    private void aimAndThrow(HotbarItemSlot slot, Rotation rotation) {
        RotationManager manager = RotationManager.INSTANCE;
        manager.setRotationTarget(new RotationTarget(rotation), Priority.IMPORTANT_FOR_PLAYER_LIFE, this);
        if (manager.getServerRotation().directionAngleTo(rotation) > AIM_TOLERANCE
            || !SilentHotbar.INSTANCE.selectSlotSilently(this, slot, slotLock.get())) {
            return;
        }
        thrown = InteractionUtilsKt.useItem(
            slot.getUseHand(), rotation.yaw(), rotation.pitch(), SwingMode.DO_NOT_HIDE
        ) instanceof InteractionResult.Success;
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
        clearFall();
    }

    private void clearFall() {
        plan = null;
        thrown = false;
    }

    private record ShotPlan(Vec3 launchPosition, Rotation rotation) {
    }
}
