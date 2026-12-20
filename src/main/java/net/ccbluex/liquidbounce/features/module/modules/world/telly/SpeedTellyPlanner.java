/*
 * Copyright (C) 2026 DanielAtias
 *
 * Speed layout and behavior adapted from DanielAtiasYT/speed-telly.
 * This adapted file is licensed under GPL-3.0-only.
 */
package net.ccbluex.liquidbounce.features.module.modules.world.telly;

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget;
import net.ccbluex.liquidbounce.utils.movement.DirectionalInput;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Speed Telly layout adapted from DanielAtiasYT/speed-telly (GPL-3.0-only).
 * It keeps the player's camera and movement keys, while silently aiming and
 * placing the reference mod's 4-block flat opener and 5-block raised speed cycles.
 * The cap is queued after the landing block so it can finish on the first
 * grounded tick when the player's body temporarily overlaps its placement box.
 */
final class SpeedTellyPlanner {
    private static final double EPSILON = 1.0E-5;
    private static final double FOOTING_DEPTH = 0.08;
    private static final double TAKEOFF_LOOKAHEAD = 0.080;
    private static final double CARDINAL_DOT = 0.995;
    private static final double TAKEOFF_LANE_TOLERANCE = 0.32;
    private static final float FORWARD_PITCH = 20.0f;

    record Plan(@Nullable BlockPlacementTarget target, Rotation aim) {}

    private enum Segment {
        OPENER,
        SPEED
    }

    private record Target(BlockPos support, BlockPos next, Direction face, boolean optional) {}

    private final List<Target> required = new ArrayList<>();
    private final Set<BlockPos> segmentBlocks = new HashSet<>();
    private @Nullable Segment activeSegment;
    private @Nullable Segment nextSegment = Segment.OPENER;
    private @Nullable Direction direction;
    private @Nullable Direction idleDirection;
    private int surfaceY;

    boolean updateInput(LocalPlayer player, DirectionalInput keys, boolean canBuild, boolean canJump) {
        if (player.isPassenger() || player.getAbilities().flying || player.isInWater()
            || player.isFallFlying() || !canBuild) {
            reset();
            return false;
        }

        Vec3 keyTravel = travelDirection(player, keys);
        Direction currentDirection = cardinalDirection(keyTravel);

        if (!player.onGround()) {
            return false;
        }

        if (activeSegment != null) {
            BlockPos support = findFooting(player, player.getBoundingBox());
            boolean onSegmentSupport = false;
            if (support != null && segmentBlocks.contains(support)) {
                nextSegment = Segment.SPEED;
                onSegmentSupport = true;
            } else {
                nextSegment = Segment.OPENER;
            }
            clearSegment();
            direction = null;
            if (currentDirection != null) {
                idleDirection = currentDirection;
            } else {
                idleDirection = null;
            }
            if (!onSegmentSupport) {
                return false;
            }
        }

        if (currentDirection != null) {
            idleDirection = currentDirection;
        } else if (!keys.isMoving()) {
            direction = null;
            idleDirection = null;
            return false;
        }
        boolean willLeave = willLeaveFootingNextTick(player, keyTravel);
        if (!keys.isMoving() || currentDirection == null || !willLeave) {
            return false;
        }

        BlockPos support = findFooting(player, player.getBoundingBox());
        if (support == null || !canJump) {
            return false;
        }

        return startSegment(support, currentDirection);
    }

    boolean startTakeoff(LocalPlayer player, DirectionalInput keys) {
        if (player.isPassenger() || player.getAbilities().flying || player.isInWater()
            || player.isFallFlying() || !player.onGround() || !keys.isMoving()) {
            return false;
        }
        Direction currentDirection = cardinalDirection(travelDirection(player, keys));
        BlockPos support = findFooting(player, player.getBoundingBox());
        if (currentDirection == null || support == null) {
            return false;
        }
        if (!isLaneAlignedForTakeoff(player, currentDirection)) {
            return false;
        }
        return startSegment(support, currentDirection);
    }

    boolean isLaneAlignedForTakeoff(LocalPlayer player, Direction heading) {
        BlockPos support = findFooting(player, player.getBoundingBox());
        if (support == null) {
            return false;
        }
        double lateralOffset = heading.getAxis() == Direction.Axis.X
            ? player.getZ() - (support.getZ() + 0.5)
            : player.getX() - (support.getX() + 0.5);
        double lateralVelocity = heading.getAxis() == Direction.Axis.X
            ? player.getDeltaMovement().z
            : player.getDeltaMovement().x;
        double projectedLateral = Math.abs(lateralOffset + lateralVelocity * 5.0);
        return Math.abs(lateralOffset) <= TAKEOFF_LANE_TOLERANCE
            && projectedLateral <= TAKEOFF_LANE_TOLERANCE;
    }

    boolean willStartSpeedCycle() {
        return (nextSegment == null ? Segment.OPENER : nextSegment) == Segment.SPEED;
    }

    int takeoffSupportY(LocalPlayer player) {
        BlockPos support = findFooting(player, player.getBoundingBox());
        return support == null ? Integer.MIN_VALUE : support.getY();
    }

    private boolean startSegment(BlockPos support, Direction heading) {
        direction = heading;
        idleDirection = null;
        Segment segment = nextSegment == null ? Segment.OPENER : nextSegment;
        if (segment == Segment.OPENER) {
            startOpener(support, heading);
        } else {
            startSpeedCycle(support, heading);
        }
        activeSegment = segment;
        nextSegment = Segment.SPEED;
        return true;
    }

    boolean isAtTakeoffEdge(LocalPlayer player, DirectionalInput keys) {
        if (player.isPassenger() || player.getAbilities().flying || player.isInWater() || player.isFallFlying()
            || !player.onGround()) {
            return false;
        }
        Vec3 travel = travelDirection(player, keys);
        Direction currentDirection = cardinalDirection(travel);
        return currentDirection != null && findFooting(player, player.getBoundingBox()) != null
            && willLeaveFootingNextTick(player, travel);
    }

    @Nullable Plan prepare(LocalPlayer player) {
        if (activeSegment == null && required.isEmpty()) {
            return player.onGround() ? idlePlan() : null;
        }

        while (!required.isEmpty() && isSupport(player, required.get(0).next())) {
            required.remove(0);
        }
        if (required.isEmpty()) {
            return idlePlan();
        }

        Vec3 motion = predictedMotion(player);
        Candidate chosen = candidate(player, required.get(0), motion);
        return new Plan(chosen.target(), chosen.rotation());
    }

    private @Nullable Plan idlePlan() {
        Direction idle = currentHeading();
        if (idle == null) {
            return null;
        }
        return new Plan(null, forwardAim(idle));
    }

    @Nullable Rotation forwardAim() {
        Direction active = currentHeading();
        return active == null ? null : forwardAim(active);
    }

    float placementYaw() {
        Direction active = currentHeading();
        if (active == null) {
            return 180f;
        }
        float forward = forwardAim(active).yaw();
        return Mth.wrapDegrees(forward + 180f);
    }

    private @Nullable Direction currentHeading() {
        if (activeSegment != null) {
            return direction;
        }
        return idleDirection != null ? idleDirection : direction;
    }

    boolean isOpenerSegment() {
        return activeSegment == Segment.OPENER;
    }

    private static Rotation forwardAim(Direction heading) {
        Rotation forward = Rotation.fromRotationVec(
            new Vec3(heading.getStepX(), 0.0, heading.getStepZ())
        );
        return new Rotation(Mth.wrapDegrees(forward.yaw()), FORWARD_PITCH, false);
    }

    boolean isCurrentTarget(LocalPlayer player, BlockPlacementTarget target) {
        if (required.isEmpty()) {
            return false;
        }
        Target pending = required.get(0);
        if (!pending.next().equals(target.getPlacedBlock())
            || !pending.support().equals(target.getInteractedBlockPos())
            || pending.face() != target.getDirection()) {
            return false;
        }
        return canPlace(player, pending, player.position(), player.getBoundingBox());
    }

    boolean isFinalOpenerPending() {
        return activeSegment == Segment.OPENER && required.size() == 1;
    }

    boolean hasPendingTargets() {
        return !required.isEmpty();
    }

    boolean hasActiveSegment() {
        return activeSegment != null;
    }

    boolean isOnSegmentSupport(LocalPlayer player) {
        BlockPos support = findFooting(player, player.getBoundingBox());
        return support != null && segmentBlocks.contains(support);
    }

    boolean hasFooting(LocalPlayer player) {
        return findFooting(player, player.getBoundingBox()) != null;
    }

    int landingSupportY(LocalPlayer player) {
        BlockPos support = findFooting(player, player.getBoundingBox());
        return support != null
            ? support.getY()
            : Mth.floor(player.getY() + EPSILON) - 1;
    }

    int recoveryFloorY() {
        return surfaceY;
    }

    void abandonToSpeed() {
        clearSegment();
        nextSegment = Segment.SPEED;
        direction = null;
        idleDirection = null;
    }

    void completeSegment() {
        clearSegment();
        nextSegment = Segment.SPEED;
        direction = null;
        idleDirection = null;
    }

    void reset() {
        clearSegment();
        nextSegment = Segment.OPENER;
        direction = null;
        idleDirection = null;
        surfaceY = 0;
    }

    private void clearSegment() {
        required.clear();
        segmentBlocks.clear();
        activeSegment = null;
    }

    private void startOpener(BlockPos origin, Direction heading) {
        clearSegment();
        direction = heading;
        surfaceY = origin.getY();
        BlockPos support = origin;
        for (int i = 1; i <= 4; i++) {
            BlockPos next = origin.relative(heading, i);
            required.add(new Target(support, next, heading, false));
            segmentBlocks.add(next);
            support = next;
        }
    }

    private void startSpeedCycle(BlockPos origin, Direction heading) {
        clearSegment();
        direction = heading;
        surfaceY = origin.getY() + 1;

        BlockPos first = origin.relative(heading);
        BlockPos raisedFirst = first.above();
        BlockPos raisedSecond = raisedFirst.relative(heading);
        BlockPos raisedThird = raisedSecond.relative(heading);
        BlockPos cap = raisedSecond.above();

        required.add(new Target(origin, first, heading, false));
        required.add(new Target(first, raisedFirst, Direction.UP, false));
        required.add(new Target(raisedFirst, raisedSecond, heading, false));
        required.add(new Target(raisedSecond, raisedThird, heading, false));
        required.add(new Target(raisedSecond, cap, Direction.UP, true));
        segmentBlocks.add(first);
        segmentBlocks.add(raisedFirst);
        segmentBlocks.add(raisedSecond);
        segmentBlocks.add(cap);
        segmentBlocks.add(raisedThird);
    }

    private Candidate candidate(LocalPlayer player, Target target, Vec3 motion) {
        Vec3 position = player.position().add(motion);
        Vec3 eye = player.getEyePosition().add(motion);
        Vec3 hit = interactionPoint(target, eye);
        Rotation rotation = aimedRotation(hit, eye);
        AABB body = player.getBoundingBox().move(motion);

        if (!canPlace(player, target, position, body)) {
            return new Candidate(null, rotation);
        }
        return new Candidate(
            new BlockPlacementTarget(
                target.support(), target.next(), target.face(), hit, target.support().getY(), rotation
            ),
            rotation
        );
    }

    private boolean canPlace(LocalPlayer player, Target target, Vec3 position, AABB body) {
        if (!isSupport(player, target.support())
            || !player.level().getBlockState(target.next()).canBeReplaced()
            || !player.level().getWorldBorder().isWithinBounds(target.next())
            || body.intersects(new AABB(target.next()))) {
            return false;
        }

        if (target.face() != Direction.UP) {
            double clearance = faceDistance(position, target.support(), target.face());
            if (clearance <= EPSILON) {
                return false;
            }
        }

        Vec3 eye = player.getEyePosition();
        return eye.distanceToSqr(interactionPoint(target, eye))
            <= player.blockInteractionRange() * player.blockInteractionRange();
    }

    private Vec3 interactionPoint(Target target, Vec3 eye) {
        BlockPos support = target.support();
        Direction face = target.face();
        return switch (face) {
            case UP -> {
                double behindX = eye.x - (direction == null ? 0 : direction.getStepX()) * 0.08;
                double behindZ = eye.z - (direction == null ? 0 : direction.getStepZ()) * 0.08;
                yield new Vec3(
                    Mth.clamp(behindX, support.getX() + 0.15, support.getX() + 0.85),
                    support.getY() + 1.0,
                    Mth.clamp(behindZ, support.getZ() + 0.15, support.getZ() + 0.85)
                );
            }
            case DOWN -> new Vec3(
                Mth.clamp(eye.x, support.getX() + 0.15, support.getX() + 0.85),
                support.getY(),
                Mth.clamp(eye.z, support.getZ() + 0.15, support.getZ() + 0.85)
            );
            case NORTH -> new Vec3(
                Mth.clamp(eye.x, support.getX() + 0.12, support.getX() + 0.88),
                targetHeight(support),
                support.getZ()
            );
            case SOUTH -> new Vec3(
                Mth.clamp(eye.x, support.getX() + 0.12, support.getX() + 0.88),
                targetHeight(support),
                support.getZ() + 1.0
            );
            case WEST -> new Vec3(
                support.getX(),
                targetHeight(support),
                Mth.clamp(eye.z, support.getZ() + 0.12, support.getZ() + 0.88)
            );
            case EAST -> new Vec3(
                support.getX() + 1.0,
                targetHeight(support),
                Mth.clamp(eye.z, support.getZ() + 0.12, support.getZ() + 0.88)
            );
        };
    }

    private static double targetHeight(BlockPos support) {
        return support.getY() + 0.5;
    }

    private Rotation aimedRotation(Vec3 hit, Vec3 eye) {
        return Rotation.lookingAt(hit, eye);
    }

    private static double faceDistance(Vec3 position, BlockPos support, Direction face) {
        return (position.x - support.getX() - 0.5) * face.getStepX()
            + (position.y - support.getY() - 0.5) * face.getStepY()
            + (position.z - support.getZ() - 0.5) * face.getStepZ() - 0.5;
    }

    private static boolean willLeaveFootingNextTick(LocalPlayer player, Vec3 inputDirection) {
        double speed = Math.max(
            player.getDeltaMovement().horizontalDistance(),
            player.isSprinting() ? 0.2873 : 0.21585
        ) + TAKEOFF_LOOKAHEAD;
        Vec3 movement = inputDirection.normalize().scale(speed);
        if (!hasFooting(player, player.getBoundingBox().move(movement.x, 0.0, movement.z))) {
            return true;
        }
        Vec3 velocity = player.getDeltaMovement();
        return velocity.horizontalDistanceSqr() > EPSILON
            && !hasFooting(player, player.getBoundingBox().move(velocity.x, 0.0, velocity.z));
    }

    private static boolean hasFooting(LocalPlayer player, AABB moved) {
        AABB footing = new AABB(
            moved.minX + EPSILON, moved.minY - FOOTING_DEPTH, moved.minZ + EPSILON,
            moved.maxX - EPSILON, moved.minY, moved.maxZ - EPSILON
        );
        return player.level().getBlockCollisions(player, footing).iterator().hasNext();
    }

    private static Vec3 predictedMotion(LocalPlayer player) {
        Vec3 velocity = player.getDeltaMovement();
        return velocity.lengthSqr() > 16.0 ? Vec3.ZERO : velocity;
    }

    private static @Nullable BlockPos findFooting(LocalPlayer player, AABB body) {
        int y = Mth.floor(body.minY - EPSILON);
        BlockPos best = null;
        double distance = Double.POSITIVE_INFINITY;
        for (BlockPos pos : BlockPos.betweenClosed(
            Mth.floor(body.minX + EPSILON), y, Mth.floor(body.minZ + EPSILON),
            Mth.floor(body.maxX - EPSILON), y, Mth.floor(body.maxZ - EPSILON)
        )) {
            if (isSupport(player, pos)) {
                double delta = pos.distToCenterSqr(player.position());
                if (delta < distance) {
                    distance = delta;
                    best = pos.immutable();
                }
            }
        }
        return best;
    }

    private static boolean isSupport(LocalPlayer player, BlockPos pos) {
        return player.level().getBlockState(pos).isCollisionShapeFullBlock(player.level(), pos);
    }

    private static Vec3 travelDirection(LocalPlayer player, DirectionalInput keys) {
        int forward = (keys.getForwards() ? 1 : 0) - (keys.getBackwards() ? 1 : 0);
        int sideways = (keys.getLeft() ? 1 : 0) - (keys.getRight() ? 1 : 0);
        return Entity.getInputVector(new Vec3(sideways, 0, forward), 1f, player.getYRot());
    }

    static @Nullable Direction cardinalDirection(Vec3 travel) {
        double x = travel.x;
        double z = travel.z;
        double length = Math.sqrt(x * x + z * z);
        if (length <= EPSILON) {
            return null;
        }
        double horizontal = Math.abs(x) / length;
        double vertical = Math.abs(z) / length;
        if (Math.max(horizontal, vertical) < CARDINAL_DOT) {
            return null;
        }
        if (horizontal > vertical) {
            return x > 0 ? Direction.EAST : Direction.WEST;
        }
        return z > 0 ? Direction.SOUTH : Direction.NORTH;
    }

    private record Candidate(@Nullable BlockPlacementTarget target, Rotation rotation) {}
}
