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
import net.ccbluex.liquidbounce.config.types.list.ChoiceListValue;
import net.ccbluex.liquidbounce.config.types.list.Tagged;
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
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionResult;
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
    private static final float SPEED_YAW_STEP = 159.0f;
    private static final float SPEED_PITCH_STEP = 140.0f;
    private static final float SPEED_TURN_TAIL = 20.0f;
    private static final float SPEED_JUMP_YAW_TOLERANCE = 22.0f;
    private static final float SPEED_HEADING_CHANGE_THRESHOLD = 18.0f;
    private static final int TAKEOFF_CORRECTION_TICKS = 6;
    private static final int SPEED_FIRST_PLACEMENT_COUNT = 2;
    private static final int SPEED_BLOCK_COUNT = 5;

    public enum Mode implements Tagged {
        Normal("Normal"),
        Speed("Speed");

        private final String tag;

        Mode(String tag) {
            this.tag = tag;
        }

        @Override
        public String getTag() {
            return tag;
        }
    }

    public final ChoiceListValue<Mode> mode = enumChoice("Mode", Mode.Normal);
    private final TellyBridgePlanner planner = new TellyBridgePlanner();
    private final SpeedTellyPlanner speedPlanner = new SpeedTellyPlanner();
    private final TellyBridgePlanner speedRecoveryPlanner = new TellyBridgePlanner();
    private @Nullable BlockPlacementTarget target;
    private @Nullable BlockPlacementTarget speedTarget;
    private @Nullable Rotation bridgeRotation;
    private @Nullable Rotation takeoffRotation;
    private @Nullable Rotation speedRotation;
    private @Nullable Rotation speedTakeoffRotation;
    private int takeoffCorrectionTicks;
    private boolean positivePitchBias;
    private boolean catchUpTakeoffTurn;
    private DirectionalInput lastDirectionalInput = DirectionalInput.NONE;
    private DirectionalInput lastSpeedDirectionalInput = DirectionalInput.NONE;
    private boolean suppressSpeedMovement;
    private SpeedPhase speedPhase = SpeedPhase.IDLE;
    private int speedPhaseTicks;
    private int speedPlacedThisJump;
    private boolean speedOpenerJump;
    private boolean speedRecoveryActive;
    private @Nullable Direction speedTakeoffHeading;
    private float speedJumpHeadingYaw;
    private int speedJumpFloorY;
    private @Nullable Mode activeMode;

    private enum SpeedPhase {
        IDLE,
        OPENER_BACK,
        FIRST_BACK,
        ACCELERATE,
        SECOND_BACK,
        RETURN,
        RECOVERY
    }

    private ModuleTelly() {
        super("Telly", ModuleCategories.WORLD);
        on(MovementInputEvent.class, this::handleMovement);
        on(PlayerJumpEvent.class, event -> {
            ensureMode();
            if (mode.get() == Mode.Speed) {
                if (speedTakeoffRotation != null) {
                    event.setYaw(speedTakeoffRotation.yaw());
                    speedTakeoffRotation = null;
                }
            } else if (takeoffRotation != null) {
                event.setYaw(takeoffRotation.yaw());
            }
        });
        on(RotationUpdateEvent.class, event -> {
            ensureMode();
            // Use the last reported position and look, before this tick's movement.
            if (mode.get() == Mode.Speed) {
                if (speedRecoveryActive) {
                    placeSpeedRecovery();
                    prepareSpeedRecovery();
                } else {
                    placeSpeed();
                    prepareSpeed();
                }
            } else {
                place();
                preparePlacement();
            }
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
        ensureMode();
        if (mode.get() == Mode.Speed) {
            handleSpeedMovement(event);
            return;
        }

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

    private void handleSpeedMovement(MovementInputEvent event) {
        LocalPlayer player = getMc().player;
        if (!canBridge(player) || event.getSneak()) {
            resetSpeedState();
            return;
        }

        DirectionalInput input = event.getDirectionalInput();
        lastSpeedDirectionalInput = input;
        Vec3 travelVec = input.isMoving() ? TellyBridgePlanner.travelDirection(player, input) : null;
        Rotation travel = travelVec == null ? null : Rotation.fromRotationVec(travelVec);
        if (speedRecoveryActive) {
            handleSpeedRecoveryMovement(event, player, input, travelVec);
            return;
        }
        if (travel != null && !player.onGround()
            && speedPhase != SpeedPhase.IDLE && speedPhase != SpeedPhase.RECOVERY
            && Math.abs(Mth.wrapDegrees(travel.yaw() - speedJumpHeadingYaw)) > SPEED_HEADING_CHANGE_THRESHOLD) {
            beginSpeedRecovery(player, travelVec, speedJumpFloorY, true);
            if (speedRecoveryActive) {
                handleSpeedRecoveryMovement(event, player, input, travelVec);
                return;
            }
        }
        if (player.onGround() && travelVec != null
            && SpeedTellyPlanner.cardinalDirection(travelVec) == null) {
            speedRecoveryPlanner.trackTravel(travelVec);
            boolean jump = speedRecoveryPlanner.updateInput(player, input, findBlock(player) != null);
            speedRecoveryPlanner.trackTravel(travelVec);
            speedRecoveryActive = true;
            speedPhase = SpeedPhase.RECOVERY;
            speedTarget = null;
            target = null;
            speedPlanner.reset();
            if (jump) {
                speedTakeoffRotation = travel;
                event.setJump(true);
            }
            return;
        }
        Direction speedHeading = travelVec == null ? null : SpeedTellyPlanner.cardinalDirection(travelVec);
        boolean changedHeading = speedPlanner.hasFooting(player)
            ? speedTakeoffHeading != null && speedHeading != null && speedTakeoffHeading != speedHeading
            : true;
        if (player.onGround() && travelVec != null && findBlock(player) != null
            && speedPlanner.hasActiveSegment() && !speedPlanner.isOnSegmentSupport(player)
            && changedHeading) {
            beginSpeedRecovery(player, travelVec, speedPlanner.landingSupportY(player), true);
            if (speedRecoveryActive) {
                handleSpeedRecoveryMovement(event, player, input, travelVec);
                return;
            }
        }
        boolean offLaneSpeedTakeoff = player.onGround() && speedHeading != null
            && speedTakeoffHeading != null && speedTakeoffHeading != speedHeading
            && speedPlanner.willStartSpeedCycle()
            && findBlock(player) != null
            && speedPlanner.isAtTakeoffEdge(player, input)
            && !speedPlanner.isLaneAlignedForTakeoff(player, speedHeading);
        if (offLaneSpeedTakeoff) {
            int floorY = speedPlanner.takeoffSupportY(player);
            if (floorY != Integer.MIN_VALUE) {
                beginSpeedRecovery(player, travelVec, floorY, true);
                if (speedRecoveryActive) {
                    handleSpeedRecoveryMovement(event, player, input, travelVec);
                    return;
                }
            }
        }
        boolean aligned = speedRotation == null || travel == null
            || Math.abs(Mth.wrapDegrees(speedRotation.yaw() - travel.yaw())) <= SPEED_JUMP_YAW_TOLERANCE;
        boolean jump = speedPlanner.updateInput(player, input, findBlock(player) != null, aligned);
        if (jump) {
            speedTakeoffHeading = speedHeading;
            speedTakeoffRotation = travel;
            speedJumpHeadingYaw = travel == null ? player.getYRot() : travel.yaw();
            speedJumpFloorY = speedPlanner.recoveryFloorY();
            speedOpenerJump = speedPlanner.isOpenerSegment();
            speedPhase = speedOpenerJump ? SpeedPhase.OPENER_BACK : SpeedPhase.FIRST_BACK;
            speedPhaseTicks = 0;
            speedPlacedThisJump = 0;
            event.setJump(true);
        }
        if (suppressSpeedMovement) {
            suppressSpeedMovement = false;
            event.setDirectionalInput(DirectionalInput.NONE);
        }
    }

    private void handleSpeedRecoveryMovement(
        MovementInputEvent event,
        LocalPlayer player,
        DirectionalInput input,
        @Nullable Vec3 travelVec
    ) {
        if (travelVec != null) {
            speedRecoveryPlanner.trackTravel(travelVec);
        }
        if (!player.onGround()) {
            return;
        }
        Rotation travel = travelVec == null ? null : Rotation.fromRotationVec(travelVec);
        boolean aligned = travel == null || speedRotation == null
            || Math.abs(Mth.wrapDegrees(speedRotation.yaw() - travel.yaw())) <= SPEED_JUMP_YAW_TOLERANCE;
        if (findBlock(player) != null && travelVec != null && SpeedTellyPlanner.cardinalDirection(travelVec) != null
            && aligned && speedRecoveryPlanner.isAtTakeoffEdge(player, input)) {
            boolean speedJump = speedPlanner.startTakeoff(player, input);
            if (speedJump) {
                speedRecoveryActive = false;
                speedRecoveryPlanner.reset();
                speedTakeoffHeading = SpeedTellyPlanner.cardinalDirection(travelVec);
                speedTakeoffRotation = travel;
                speedJumpHeadingYaw = travel.yaw();
                speedJumpFloorY = speedPlanner.recoveryFloorY();
                speedOpenerJump = speedPlanner.isOpenerSegment();
                speedPhase = speedOpenerJump ? SpeedPhase.OPENER_BACK : SpeedPhase.FIRST_BACK;
                speedPhaseTicks = 0;
                speedPlacedThisJump = 0;
                target = null;
                speedTarget = null;
                event.setJump(true);
                return;
            }
        }
        boolean jump = speedRecoveryPlanner.updateInput(player, input, findBlock(player) != null);
        if (travelVec != null) {
            speedRecoveryPlanner.trackTravel(travelVec);
        }
        if (jump) {
            speedTakeoffRotation = travelVec == null ? null : Rotation.fromRotationVec(travelVec);
            event.setJump(true);
        }
    }

    private void beginSpeedRecovery(LocalPlayer player, Vec3 travel, int floorY, boolean resumeSpeed) {
        if (findBlock(player) == null || !speedRecoveryPlanner.beginRecovery(player, travel, floorY)) {
            return;
        }
        speedRecoveryActive = true;
        speedPhase = SpeedPhase.RECOVERY;
        speedPhaseTicks = 0;
        speedTarget = null;
        target = null;
        suppressSpeedMovement = false;
        if (resumeSpeed) {
            speedPlanner.abandonToSpeed();
        } else {
            speedPlanner.reset();
        }
    }

    private static Rotation travelRotation(LocalPlayer player, DirectionalInput keys) {
        return Rotation.fromRotationVec(TellyBridgePlanner.travelDirection(player, keys));
    }

    private static Rotation cameraForwardAim(LocalPlayer player) {
        return new Rotation(Mth.wrapDegrees(player.getYRot()), 20f, false);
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

    private void prepareSpeed() {
        LocalPlayer player = getMc().player;
        if (!canBridge(player)) {
            resetSpeedState();
            return;
        }

        SpeedTellyPlanner.Plan plan = speedPlanner.prepare(player);
        updateSpeedPhase(player);
        Rotation from = speedRotation != null
            ? speedRotation
            : RotationManager.INSTANCE.getActualServerRotation();
        boolean backPhase = speedPhase == SpeedPhase.OPENER_BACK
            || speedPhase == SpeedPhase.FIRST_BACK
            || speedPhase == SpeedPhase.SECOND_BACK;
        boolean openerForwardPlacement = speedPhase == SpeedPhase.ACCELERATE && speedOpenerJump;
        Rotation forward = speedPlanner.forwardAim();
        if (forward == null) {
            forward = !lastSpeedDirectionalInput.isMoving()
                ? cameraForwardAim(player)
                : travelRotation(player, lastSpeedDirectionalInput);
        }
        Rotation desired = forward;
        BlockPlacementTarget plannedTarget = null;
        if (plan != null && backPhase) {
            Rotation back = new Rotation(
                speedPlanner.placementYaw(), plan.aim().pitch(), false
            );
            if (plan.target() != null && sameHeading(plan.aim().yaw(), back.yaw(), 55f)) {
                desired = plan.aim();
                plannedTarget = plan.target();
            } else {
                desired = back;
            }
        } else if (plan != null && openerForwardPlacement && plan.target() != null
            && sameHeading(plan.aim().yaw(), forward.yaw(), 55f)) {
            desired = plan.aim();
            plannedTarget = plan.target();
        }
        applySpeedRotation(player, from, desired);
        if (speedPlanner.isFinalOpenerPending()) {
            suppressSpeedMovement = true;
        }
        boolean alignedForPlacement = plannedTarget != null
            && sameHeading(speedRotation.yaw(), desired.yaw(), 20f)
            && Math.abs(speedRotation.pitch() - desired.pitch()) <= 5f;
        boolean takeoffNow = player.onGround() && !speedPlanner.hasPendingTargets()
            && lastSpeedDirectionalInput.isMoving()
            && speedPlanner.isAtTakeoffEdge(player, lastSpeedDirectionalInput);
        if (takeoffNow) {
            speedTarget = null;
            speedTakeoffRotation = travelRotation(player, lastSpeedDirectionalInput);
        } else {
            speedTarget = alignedForPlacement ? plannedTarget : null;
        }
        RotationManager.INSTANCE.setRotationTarget(
            new RotationTarget(
                speedRotation, null, List.of(), 1, 1f, true,
                player.onGround() ? MovementCorrection.OFF : MovementCorrection.SILENT, null
            ),
            Priority.IMPORTANT_FOR_PLAYER_LIFE, this
        );
    }

    private void prepareSpeedRecovery() {
        LocalPlayer player = getMc().player;
        if (!canBridge(player) || !speedRecoveryActive) {
            resetSpeedState();
            return;
        }
        Rotation from = speedRotation != null
            ? speedRotation
            : RotationManager.INSTANCE.getActualServerRotation();
        BlockPlacementTarget planned = speedRecoveryPlanner.findTarget(player, from);
        Rotation desired = planned != null
            ? planned.getRotation()
            : !lastSpeedDirectionalInput.isMoving()
                ? cameraForwardAim(player)
                : speedRecoveryPlanner.forwardAim();
        if (desired == null) {
            desired = from;
        }
        applySpeedRotation(player, from, desired);
        target = planned != null
            && sameHeading(speedRotation.yaw(), desired.yaw(), 20f)
            && Math.abs(speedRotation.pitch() - desired.pitch()) <= 5f
            ? planned : null;
        RotationManager.INSTANCE.setRotationTarget(
            new RotationTarget(
                speedRotation, null, List.of(), 1, 1f, true,
                player.onGround() ? MovementCorrection.OFF : MovementCorrection.SILENT, null
            ),
            Priority.IMPORTANT_FOR_PLAYER_LIFE, this
        );
    }

    private void updateSpeedPhase(LocalPlayer player) {
        if (player.onGround() && !speedPlanner.hasPendingTargets()) {
            speedPhase = SpeedPhase.IDLE;
            speedPhaseTicks = 0;
            return;
        }

        if ((speedPhase == SpeedPhase.OPENER_BACK || speedPhase == SpeedPhase.FIRST_BACK)
            && speedPlacedThisJump >= SPEED_FIRST_PLACEMENT_COUNT) {
            speedPhase = SpeedPhase.ACCELERATE;
            speedPhaseTicks = 0;
        } else if (speedPhase == SpeedPhase.ACCELERATE) {
            speedPhaseTicks++;
            if (speedPhaseTicks >= 1
                && (player.getDeltaMovement().y <= 0.10 || player.onGround() && speedPlanner.hasPendingTargets())) {
                speedPhase = SpeedPhase.SECOND_BACK;
                speedPhaseTicks = 0;
            }
        } else if (speedPhase == SpeedPhase.SECOND_BACK
            && speedPlacedThisJump >= (speedOpenerJump ? 4 : SPEED_BLOCK_COUNT)) {
            speedPhase = SpeedPhase.RETURN;
            speedPhaseTicks = 0;
        }
    }

    private void applySpeedRotation(LocalPlayer player, Rotation from, Rotation desired) {
        float yawDelta = Mth.wrapDegrees(desired.yaw() - from.yaw());
        float pitchDelta = desired.pitch() - from.pitch();
        speedRotation = new Rotation(
            Mth.wrapDegrees(from.yaw() + speedRotationStep(yawDelta, SPEED_YAW_STEP)),
            Mth.clamp(from.pitch() + speedRotationStep(pitchDelta, SPEED_PITCH_STEP), -90f, 90f),
            false
        );
    }

    /**
     * A single movement packet per tick is required. Large turns use one sub-160 degree step followed by a
     * sub-30 degree tail, which finishes fast without tripping the scaffold rotation checks.
     */
    private static float speedRotationStep(float delta, float maxStep) {
        float absDelta = Math.abs(delta);
        if (absDelta <= 0.01f) {
            return 0f;
        }
        float magnitude = absDelta <= maxStep
            ? absDelta
            : Math.min(maxStep, absDelta - SPEED_TURN_TAIL);
        return Math.copySign(magnitude, delta);
    }

    private static boolean sameHeading(float a, float b, float tolerance) {
        return Math.abs(Mth.wrapDegrees(a - b)) <= tolerance;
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
        placeWith(target, planner);
        target = null;
    }

    private void placeSpeedRecovery() {
        placeWith(target, speedRecoveryPlanner);
        target = null;
    }

    private void placeWith(@Nullable BlockPlacementTarget planned, TellyBridgePlanner targetPlanner) {
        LocalPlayer player = getMc().player;
        if (planned == null || !canBridge(player)
            || !targetPlanner.isCurrentTarget(player, planned)) {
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

    private void placeSpeed() {
        BlockPlacementTarget planned = speedTarget;
        speedTarget = null;
        LocalPlayer player = getMc().player;
        if (planned == null) {
            return;
        }
        if (!canBridge(player) || !speedPlanner.isCurrentTarget(player, planned)) {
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
            InteractionResult result = InteractionUtilsKt.interactBlock(
                hit, slot.getUseHand(), SwingMode.DO_NOT_HIDE
            );
            if (result.consumesAction()) {
                speedPlacedThisJump++;
                if (speedPlacedThisJump >= (speedPlanner.isOpenerSegment() ? 4 : SPEED_BLOCK_COUNT)) {
                    speedPlanner.completeSegment();
                }
            }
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
        // Speed targets are revalidated against the current eye and server rotation before use.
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
        resetNormalState();
        resetSpeedState();
        activeMode = null;
    }

    private void resetNormalState() {
        target = null;
        bridgeRotation = null;
        takeoffRotation = null;
        takeoffCorrectionTicks = 0;
        positivePitchBias = false;
        catchUpTakeoffTurn = false;
        lastDirectionalInput = DirectionalInput.NONE;
        planner.reset();
    }

    private void resetSpeedState() {
        speedTarget = null;
        speedRotation = null;
        speedTakeoffRotation = null;
        lastSpeedDirectionalInput = DirectionalInput.NONE;
        suppressSpeedMovement = false;
        speedPhase = SpeedPhase.IDLE;
        speedPhaseTicks = 0;
        speedPlacedThisJump = 0;
        speedOpenerJump = false;
        speedRecoveryActive = false;
        speedTakeoffHeading = null;
        speedJumpHeadingYaw = 0f;
        speedJumpFloorY = 0;
        target = null;
        speedRecoveryPlanner.reset();
        speedPlanner.reset();
    }

    private void ensureMode() {
        Mode current = mode.get();
        if (current == activeMode) {
            return;
        }
        resetNormalState();
        resetSpeedState();
        activeMode = current;
    }

    @Override
    public void onDisabled() {
        reset();
    }
}
