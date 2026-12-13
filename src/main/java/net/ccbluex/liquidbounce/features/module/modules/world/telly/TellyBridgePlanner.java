/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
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

import java.util.List;

/** Plans face-connected blocks at the takeoff height along the player's travel line. */
final class TellyBridgePlanner {
    private static final double EPSILON = 1.0E-5;
    private static final double FOOTING_DEPTH = 0.08;
    private static final double CORNER_MARGIN = 0.72;

    private @Nullable Run run;
    private @Nullable BlockPlacementTarget aimedTarget;

    public boolean updateInput(LocalPlayer player, DirectionalInput keys, boolean canBuild) {
        if (player.isPassenger() || player.getAbilities().flying || player.isInWater() || player.isFallFlying()) {
            reset();
            return false;
        }

        if (!player.onGround()) {
            return false;
        }

        Vec3 direction = travelDirection(player, keys);
        AABB body = player.getBoundingBox();
        BlockPos support = findFooting(player, body);
        if (support == null && run != null) {
            // Vanilla resolves landing before the horizontal part of that move.
            Vec3 previousStep = run.landingMotion;
            support = findFooting(player, body.move(-previousStep.x, 0, -previousStep.z));
        }
        reset();
        if (support == null || !canBuild || direction.horizontalDistanceSqr() < EPSILON
            || !runsOutOfFooting(player, direction)) {
            return false;
        }

        run = new Run(support.getY());
        return true;
    }

    public @Nullable BlockPlacementTarget findTarget(LocalPlayer player, @Nullable Rotation previousLook) {
        var target = findNextTarget(player, previousLook);
        aimedTarget = target;
        return target;
    }

    private @Nullable BlockPlacementTarget findNextTarget(LocalPlayer player, @Nullable Rotation previousLook) {
        Run active = run;
        if (active == null) {
            return null;
        }
        Vec3 movement = predictedMotion(player);
        if (player.onGround()) {
            active.landingMotion = movement;
            movement = new Vec3(movement.x, 0, movement.z);
        }

        double floor = active.floorY + 1.0;
        if (player.getY() < floor - EPSILON) {
            return null;
        }
        if (player.getY() >= floor && player.getY() + movement.y < floor) {
            // Aim for the landing height. The actual click still requires the player to stop at that height.
            movement = new Vec3(movement.x, floor - player.getY(), movement.z);
        }
        Vec3 position = player.position().add(movement);
        AABB body = player.getBoundingBox().move(movement);
        boolean supported = isSupport(player, BlockPos.containing(position.x, active.floorY, position.z));
        BlockPlacementTarget target = supported ? null
            : findTargetIn(player, active.floorY, position, movement, body, body, previousLook);
        if (target != null || movement.horizontalDistanceSqr() < 0.02 * 0.02) {
            return target;
        }
        // At a diagonal corner the next foothold may touch the old bridge only at a vertex.
        // Place the closest connecting side block while it is still reachable.
        if (!supported) {
            target = findTargetIn(player, active.floorY, position, movement, body,
                body.inflate(CORNER_MARGIN, 0, CORNER_MARGIN), previousLook);
            if (target != null) {
                return target;
            }
        }
        // Look ahead along the current motion while there is still time to turn.
        // The eventual click is rechecked against the actual body and reported look.
        for (int step = 2; step <= 4; step++) {
            Vec3 futureMovement = new Vec3(movement.x * step, movement.y, movement.z * step);
            Vec3 future = player.position().add(futureMovement);
            if (isSupport(player, BlockPos.containing(future.x, active.floorY, future.z))) {
                continue;
            }
            AABB futureBody = player.getBoundingBox().move(futureMovement);
            target = findTargetIn(player, active.floorY, future, futureMovement, futureBody,
                futureBody.inflate(CORNER_MARGIN, 0, CORNER_MARGIN), previousLook);
            if (target != null) {
                return target;
            }
        }
        return null;
    }

    private @Nullable BlockPlacementTarget findTargetIn(
        LocalPlayer player, int floorY, Vec3 position, Vec3 movement, AABB body, AABB search,
        @Nullable Rotation previousLook
    ) {
        BlockPlacementTarget best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (BlockPos next : BlockPos.betweenClosed(
            Mth.floor(search.minX + EPSILON), floorY, Mth.floor(search.minZ + EPSILON),
            Mth.floor(search.maxX - EPSILON), floorY, Mth.floor(search.maxZ - EPSILON)
        )) {
            double distance = next.distToCenterSqr(position);
            if (distance >= bestDistance) {
                continue;
            }
            double clearance = EPSILON;
            double turn = Double.POSITIVE_INFINITY;
            for (Direction face : Direction.Plane.HORIZONTAL) {
                BlockPos support = next.relative(face.getOpposite());
                double candidateClearance = faceDistance(position, support, face);
                if (candidateClearance <= EPSILON || previousLook == null && candidateClearance <= clearance) {
                    continue;
                }
                var candidate = placementTarget(player, support, next.immutable(), face, position, movement, body,
                    previousLook);
                if (candidate != null) {
                    double candidateTurn = previousLook == null ? 0 : angularDistance(previousLook, candidate.getRotation());
                    if (previousLook != null && candidateTurn >= turn) {
                        continue;
                    }
                    best = candidate;
                    bestDistance = distance;
                    clearance = candidateClearance;
                    turn = candidateTurn;
                }
            }
        }
        return best;
    }

    private @Nullable BlockPlacementTarget placementTarget(
        LocalPlayer player, BlockPos support, BlockPos next, Direction face, Vec3 position, Vec3 movement, AABB body,
        @Nullable Rotation previousLook
    ) {
        if (!canPlace(player, support, next, face, position, body)) {
            return null;
        }

        Vec3 eye = player.getEyePosition().add(movement);
        Vec3 preferred = projectLookOntoFace(eye, support, face, previousLook);
        // Aim toward the leading edge of the face rather than pulling the travel line
        // toward its centre on every diagonal step.
        double tangentX = Math.abs(movement.x) > 0.02
            ? support.getX() + (movement.x > 0 ? 0.95 : 0.05)
            : preferred == null ? eye.x : preferred.x;
        double tangentZ = Math.abs(movement.z) > 0.02
            ? support.getZ() + (movement.z > 0 ? 0.95 : 0.05)
            : preferred == null ? eye.z : preferred.z;
        if (previousLook != null) {
            Vec3 view = Entity.calculateViewVector(previousLook.pitch(), previousLook.yaw());
            if (preferred == null) {
                // When changing faces, use the endpoint nearest the existing ray.
                // Turning toward the opposite endpoint can require an unnecessary half turn.
                tangentX = support.getX() + (view.x > 0 ? 0.95 : 0.05);
                tangentZ = support.getZ() + (view.z > 0 ? 0.95 : 0.05);
            }
        }
        double hitY = preferred == null ? support.getY() + 0.5
            : Mth.clamp(preferred.y, support.getY() + 0.2, support.getY() + 0.8);
        Vec3 hit = switch (face.getAxis()) {
            case X -> new Vec3(support.getX() + (face == Direction.EAST ? 1 : 0), hitY,
                Mth.clamp(tangentZ, support.getZ() + 0.05, support.getZ() + 0.95));
            case Z -> new Vec3(Mth.clamp(tangentX, support.getX() + 0.05, support.getX() + 0.95),
                hitY, support.getZ() + (face == Direction.SOUTH ? 1 : 0));
            case Y -> throw new IllegalArgumentException("Telly only uses side faces");
        };
        if (aimedTarget != null && aimedTarget.getInteractedBlockPos().equals(support)
            && aimedTarget.getDirection() == face && aimedTarget.getPlacedBlock().equals(next)) {
            hit = aimedTarget.getBlockHitResult().getLocation();
        }
        double range = player.blockInteractionRange();
        if (eye.distanceToSqr(hit) > range * range) {
            return null;
        }
        return new BlockPlacementTarget(
            support, next, face, hit, support.getY(), Rotation.lookingAt(hit, eye)
        );
    }

    /** Keep the aim on the usable part of the same ray when the bridge turns a corner. */
    private static @Nullable Vec3 projectLookOntoFace(
        Vec3 eye, BlockPos support, Direction face, @Nullable Rotation previousLook
    ) {
        if (previousLook == null) {
            return null;
        }
        Vec3 direction = Entity.calculateViewVector(previousLook.pitch(), previousLook.yaw());
        double approach = -(direction.x * face.getStepX() + direction.z * face.getStepZ());
        return approach > EPSILON ? eye.add(direction.scale(faceDistance(eye, support, face) / approach)) : null;
    }

    private static double angularDistance(Rotation from, Rotation to) {
        double yaw = Mth.wrapDegrees(to.yaw() - from.yaw());
        double pitch = to.pitch() - from.pitch();
        return yaw * yaw + pitch * pitch;
    }

    public boolean isCurrentTarget(LocalPlayer player, BlockPlacementTarget target) {
        Run active = run;
        return active != null
            && target.getPlacedBlock().getY() == active.floorY
            && canPlace(player, target.getInteractedBlockPos(), target.getPlacedBlock(), target.getDirection(),
                player.position(), player.getBoundingBox());
    }

    public boolean isActive() {
        return run != null;
    }

    public void reset() {
        run = null;
        aimedTarget = null;
    }

    private static Vec3 travelDirection(LocalPlayer player, DirectionalInput keys) {
        int forward = (keys.getForwards() ? 1 : 0) - (keys.getBackwards() ? 1 : 0);
        int sideways = (keys.getLeft() ? 1 : 0) - (keys.getRight() ? 1 : 0);
        return Entity.getInputVector(new Vec3(sideways, 0, forward), 1f, player.getYRot());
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

    private static boolean runsOutOfFooting(LocalPlayer player, Vec3 direction) {
        AABB body = player.getBoundingBox();
        Vec3 reachable = Entity.collideBoundingBox(player, direction, body, player.level(), List.of());
        if (reachable.horizontalDistanceSqr() < EPSILON) {
            return false;
        }

        for (int i = 1; i <= 4; i++) {
            AABB projected = body.move(reachable.scale(i / 4.0));
            AABB footing = new AABB(
                projected.minX + EPSILON, projected.minY - FOOTING_DEPTH, projected.minZ + EPSILON,
                projected.maxX - EPSILON, projected.minY, projected.maxZ - EPSILON
            );
            if (!player.level().getBlockCollisions(player, footing).iterator().hasNext()) {
                return true;
            }
        }
        return false;
    }

    private static Vec3 predictedMotion(LocalPlayer player) {
        Vec3 velocity = player.getDeltaMovement();
        double observedX = player.getX() - player.xo;
        double observedZ = player.getZ() - player.zo;
        if (observedX * observedX + observedZ * observedZ > 0.64) {
            return velocity;
        }
        return new Vec3(observedX, velocity.y, observedZ);
    }

    private static boolean canPlace(
        LocalPlayer player, BlockPos support, BlockPos next, Direction direction, Vec3 position, AABB body
    ) {
        double distance = faceDistance(position, support, direction);
        return distance > EPSILON && position.y >= next.getY() + 1.0 - EPSILON
            && isSupport(player, support) && player.level().getWorldBorder().isWithinBounds(next)
            && player.level().getBlockState(next).canBeReplaced()
            && !body.intersects(new AABB(next));
    }

    private static double faceDistance(Vec3 position, BlockPos support, Direction direction) {
        return (position.x - support.getX() - 0.5) * direction.getStepX()
            + (position.z - support.getZ() - 0.5) * direction.getStepZ() - 0.5;
    }

    private static boolean isSupport(LocalPlayer player, BlockPos pos) {
        return player.level().getBlockState(pos).isCollisionShapeFullBlock(player.level(), pos);
    }

    private static final class Run {
        private final int floorY;
        private Vec3 landingMotion = Vec3.ZERO;

        private Run(int floorY) {
            this.floorY = floorY;
        }
    }
}
