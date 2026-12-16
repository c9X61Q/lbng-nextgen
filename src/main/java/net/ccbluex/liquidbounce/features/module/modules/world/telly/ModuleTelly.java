/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.module.modules.world.telly;

import net.ccbluex.liquidbounce.event.events.MovementInputEvent;
import net.ccbluex.liquidbounce.event.events.PacketEvent;
import net.ccbluex.liquidbounce.event.events.PlayerJumpEvent;
import net.ccbluex.liquidbounce.event.events.RotationUpdateEvent;
import net.ccbluex.liquidbounce.event.events.TransferOrigin;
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
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget;
import net.ccbluex.liquidbounce.utils.block.targetfinding.ClickTrace;
import net.ccbluex.liquidbounce.utils.block.targetfinding.FailedClick;
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlacementVerificationKt;
import net.ccbluex.liquidbounce.utils.client.SilentHotbar;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.inventory.SlotsKt;
import net.ccbluex.liquidbounce.utils.kotlin.Priority;
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Automatically jumps at the end of a flat runway and bridges along the player's movement. */
public final class ModuleTelly extends ClientModule {
    public static final ModuleTelly INSTANCE = new ModuleTelly();
    private static final float TURN_YAW_STEP = 27.5f;
    private static final float TURN_PITCH_STEP = 27.5f;
    private static final int TAKEOFF_CORRECTION_TICKS = 6;

    private final TellyBridgePlanner planner = new TellyBridgePlanner();
    private @Nullable BlockPlacementTarget target;
    private @Nullable Rotation bridgeRotation;
    private @Nullable Rotation takeoffRotation;
    private int takeoffCorrectionTicks;
    private boolean positivePitchBias;
    private boolean catchUpTakeoffTurn;
    private DirectionalInput lastDirectionalInput = DirectionalInput.NONE;

    private ModuleTelly() {
        super("Telly", ModuleCategories.WORLD);
        on(MovementInputEvent.class, this::handleMovement);
        on(PlayerJumpEvent.class, event -> {
            if (takeoffRotation != null) {
                event.setYaw(takeoffRotation.yaw());
            }
        });
        on(RotationUpdateEvent.class, event -> {
            // Use the last reported position and look, before this tick's movement.
            place();
            preparePlacement();
        });
        on(WorldChangeEvent.class, event -> reset());
        on(PacketEvent.class, event -> {
            if (event.getOrigin() == TransferOrigin.INCOMING
                && event.getPacket() instanceof ClientboundPlayerPositionPacket positionPacket) {
                LocalPlayer current = getMc().player;
                Vec3 previous = current == null ? null : current.position();
                Vec3 destination = positionPacket.change().position();
                getMc().execute(() -> handlePositionCorrection(previous, destination));
            }
        });
    }

    private void handleMovement(MovementInputEvent event) {
        LocalPlayer player = getMc().player;
        if (!canBridge(player) || event.getSneak()) {
            reset();
            return;
        }
        boolean wasAirborne = takeoffCorrectionTicks > 0 || !player.onGround();
        if (takeoffCorrectionTicks > 0) {
            takeoffCorrectionTicks--;
            if (takeoffCorrectionTicks == 0) {
                takeoffRotation = null;
            }
        }
        DirectionalInput input = event.getDirectionalInput();
        lastDirectionalInput = input;
        if (planner.updateInput(player, input, findBlock(player) != null)) {
            takeoffCorrectionTicks = TAKEOFF_CORRECTION_TICKS;
            takeoffRotation = input.isMoving() ? travelRotation(player, input) : null;
            event.setJump(true);
        } else if (wasAirborne && takeoffCorrectionTicks > 0 && input.isMoving()) {
            takeoffRotation = travelRotation(player, input);
        }
        Rotation rotation = RotationManager.INSTANCE.getCurrentRotation();
        if (!player.onGround() && target != null && rotation != null) {
            DirectionalInput placementInput = placementInput(player, input, rotation);
            if (placementInput != input && canClickAfterCoasting(player, target, rotation)) {
                event.setDirectionalInput(placementInput);
            }
        }
    }

    private static Rotation travelRotation(LocalPlayer player, DirectionalInput keys) {
        return Rotation.fromRotationVec(TellyBridgePlanner.travelDirection(player, keys));
    }

    private static DirectionalInput placementInput(LocalPlayer player, DirectionalInput keys, Rotation rotation) {
        int forward = (keys.getForwards() ? 1 : 0) - (keys.getBackwards() ? 1 : 0);
        int sideways = (keys.getLeft() ? 1 : 0) - (keys.getRight() ? 1 : 0);
        float yaw = (player.getYRot() - rotation.yaw()) * Mth.DEG_TO_RAD;
        float sin = Mth.sin(yaw);
        float cos = Mth.cos(yaw);
        if (forward * cos + sideways * sin >= -1.0E-4f) {
            return keys;
        }
        int strafe = Math.round(sideways * cos - forward * sin);
        if (strafe == 0) {
            return DirectionalInput.NONE;
        }
        int strafeForward = Math.round(-strafe * sin);
        int strafeSideways = Math.round(strafe * cos);
        return strafeForward * cos + strafeSideways * sin < -1.0E-4f
            ? DirectionalInput.NONE : new DirectionalInput(strafeForward, strafeSideways);
    }

    private boolean canClickAfterCoasting(LocalPlayer player, BlockPlacementTarget planned, Rotation rotation) {
        Vec3 motion = player.getDeltaMovement();
        if (player.getY() + motion.y < planned.getPlacedBlock().getY() + 1.0) {
            return false;
        }
        Vec3 eye = player.getEyePosition().add(motion);
        Vec3 end = eye.add(rotation.viewVector().scale(player.blockInteractionRange()));
        var hit = player.level().clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
        return planned.doesCrosshairTargetMatchRequirements(hit);
    }

    private void preparePlacement() {
        LocalPlayer player = getMc().player;
        if (!canBridge(player)) {
            reset();
            return;
        }
        boolean hasBlock = findBlock(player) != null;
        boolean takeoffNow = player.onGround() && lastDirectionalInput.isMoving() && hasBlock
            && planner.isAtTakeoffEdge(player, lastDirectionalInput);

        Rotation targetLook = bridgeRotation != null ? bridgeRotation : takeoffRotation;
        target = planner.findTarget(player, targetLook);

        if (takeoffNow) {
            Rotation takeoff = travelRotation(player, lastDirectionalInput);
            bridgeRotation = takeoff;
            catchUpTakeoffTurn = true;
            Rotation takeoffLook = stepTowardsLimited(
                RotationManager.INSTANCE.getActualServerRotation(), takeoff, 159f
            );
            RotationManager.INSTANCE.setRotationTarget(
                new RotationTarget(takeoffLook, null, List.of(), 1, 1f, true, MovementCorrection.OFF, null),
                Priority.IMPORTANT_FOR_PLAYER_LIFE, this
            );
            target = null;
            return;
        } else if (target != null) {
            Rotation desired = target.getRotation();
            Rotation from = bridgeRotation != null ? bridgeRotation
                : takeoffRotation != null ? takeoffRotation
                : RotationManager.INSTANCE.getActualServerRotation();
            bridgeRotation = stepTurnTowards(from, desired);
            if (catchUpTakeoffTurn) {
                bridgeRotation = stepTurnTowards(bridgeRotation, desired);
                catchUpTakeoffTurn = false;
            }
        } else if (bridgeRotation != null && player.onGround()) {
            bridgeRotation = null;
        }

        if (bridgeRotation != null) {
            RotationManager.INSTANCE.setRotationTarget(
                new RotationTarget(
                    applyPitchRhythm(bridgeRotation), null, List.of(), 1, 1f, true, MovementCorrection.SILENT, null
                ),
                Priority.IMPORTANT_FOR_PLAYER_LIFE, this
            );
        }
    }

    private Rotation stepTurnTowards(Rotation from, Rotation to) {
        return new Rotation(
            from.yaw() + Mth.clamp(Mth.wrapDegrees(to.yaw() - from.yaw()), -TURN_YAW_STEP, TURN_YAW_STEP),
            from.pitch() + Mth.clamp(to.pitch() - from.pitch(), -TURN_PITCH_STEP, TURN_PITCH_STEP),
            false
        );
    }

    private static Rotation stepTowardsLimited(Rotation from, Rotation to, float maxStep) {
        return new Rotation(
            from.yaw() + Mth.clamp(Mth.wrapDegrees(to.yaw() - from.yaw()), -maxStep, maxStep),
            from.pitch() + Mth.clamp(to.pitch() - from.pitch(), -maxStep, maxStep),
            false
        );
    }

    private Rotation applyPitchRhythm(Rotation planned) {
        Rotation actual = RotationManager.INSTANCE.getActualServerRotation();
        float deltaYaw = Math.abs(Mth.wrapDegrees(planned.yaw() - actual.yaw()));
        float deltaPitch = Math.abs(planned.pitch() - actual.pitch());
        if (deltaYaw <= 10f || deltaPitch <= 10f) {
            return planned;
        }
        positivePitchBias = !positivePitchBias;
        float adjustedPitch = Mth.clamp(
            planned.pitch() + (positivePitchBias ? 0.3f : -0.3f), -90f, 90f
        );
        return new Rotation(planned.yaw(), adjustedPitch, false);
    }

    private void place() {
        BlockPlacementTarget planned = target;
        target = null;
        LocalPlayer player = getMc().player;
        if (planned == null || !canBridge(player)
            || !planner.isCurrentTarget(player, planned)) {
            return;
        }

        BlockHitResult hit = PlacementVerificationKt.verifyClick(
            planned, RotationManager.INSTANCE.getActualServerRotation(),
            player.blockInteractionRange(), ClickTrace.WORLD, FailedClick.NOTHING
        );
        HotbarItemSlot slot = hit == null ? null : findBlock(player);
        if (slot == null) {
            return;
        }

        SilentHotbar hotbar = SilentHotbar.INSTANCE;
        Integer index = slot.getHotbarIndex();
        if (index != null && index != hotbar.getClientsideSlot() && !hotbar.selectSlotSilently(this, slot, 1)) {
            return;
        }
        try {
            InteractionUtilsKt.interactBlock(hit, slot.getUseHand(), SwingMode.DO_NOT_HIDE);
        } finally {
            hotbar.resetSlot(this);
        }
    }

    private void handlePositionCorrection(@Nullable Vec3 previous, Vec3 destination) {
        if (previous == null || previous.distanceToSqr(destination) > 36.0) {
            reset();
            return;
        }
        target = null;
    }

    private boolean canBridge(@Nullable LocalPlayer player) {
        return player != null && getMc().gameMode != null && getMc().gui.screen() == null
            && !getMc().options.keyShift.isDown() && !player.isDeadOrDying() && !player.isSpectator()
            && !player.isUsingItem() && !ModuleScaffold.INSTANCE.getRunning();
    }

    private static @Nullable HotbarItemSlot findBlock(LocalPlayer player) {
        var slots = SilentHotbar.INSTANCE.isSlotModified() ? List.of(HotbarItemSlot.OFFHAND) : Slots.OffhandWithHotbar;
        return SlotsKt.findClosestSlot(slots, stack -> isFlatBridgeBlock(player, stack));
    }

    private static boolean isFlatBridgeBlock(LocalPlayer player, ItemStack stack) {
        return stack.getItem() instanceof BlockItem item
            && ScaffoldBlockItemSelection.INSTANCE.isValidBlock(stack)
            && item.getBlock().defaultBlockState().isCollisionShapeFullBlock(player.level(), BlockPos.ZERO);
    }

    private void reset() {
        target = null;
        bridgeRotation = null;
        takeoffRotation = null;
        takeoffCorrectionTicks = 0;
        positivePitchBias = false;
        catchUpTakeoffTurn = false;
        lastDirectionalInput = DirectionalInput.NONE;
        planner.reset();
    }

    @Override
    public void onDisabled() {
        reset();
    }
}
