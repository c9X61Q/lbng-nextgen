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
    private static final float FORWARD_PITCH = 20.0f;
    private static final double[] FACE_SAMPLES = {0.06, 0.25, 0.5, 0.75, 0.94};
    private static final double REARWARD_AIM_COST = 16000;

    private @Nullable Run run;
    private @Nullable BlockPlacementTarget aimedTarget;
    private Vec3 travel = Vec3.ZERO;

    public boolean updateInput(LocalPlayer player, DirectionalInput keys, boolean canBuild) {
        if (player.isPassenger() || player.getAbilities().flying || player.isInWater() || player.isFallFlying()) {
            reset();
            return false;
        }

        Vec3 direction = travelDirection(player, keys);
        if (!player.onGround()) {
            if (direction.horizontalDistanceSqr() > EPSILON) {
                travel = direction;
            }
            return false;
        }

        AABB body = player.getBoundingBox();
        BlockPos support = findFooting(player, body);
        if (support == null && run != null) {
            // Vanilla resolves landing before the horizontal part of that move.
            Vec3 previousStep = run.landingMotion;
            support = findFooting(player, body.move(-previousStep.x, 0, -previousStep.z));
        }
        int floorY = support != null ? support.getY() : Integer.MIN_VALUE;
        if (floorY == Integer.MIN_VALUE && player.onGround()) {
            // Vanilla can report ground on the tick its box grazes the bridge edge, while findFooting
            // already sees no solid block under the current box. Recover the floor from the foot height
            // instead of losing the takeoff opportunity.
            floorY = Mth.floor(player.getBoundingBox().minY - EPSILON) - 1;
        }
        resetRun();
        if (floorY == Integer.MIN_VALUE || !canBuild || direction.horizontalDistanceSqr() < EPSILON
            || !runsOutOfFooting(player, direction)) {
            return false;
        }

        run = new Run(floorY);
        travel = direction;
        return true;
    }

    /**
     * Whether the next movement-input tick is expected to take off from the current footing.
     * Used to prepare the takeoff rotation before the jump vector is constructed.
     */
    public boolean isAtTakeoffEdge(LocalPlayer player, DirectionalInput keys) {
        if (player.isPassenger() || player.getAbilities().flying || player.isInWater() || player.isFallFlying()
            || !player.onGround()) {
            return false;
        }
        Vec3 direction = travelDirection(player, keys);
        if (direction.horizontalDistanceSqr() < EPSILON) {
            return false;
        }
        return findFooting(player, player.getBoundingBox()) != null && runsOutOfFooting(player, direction);
    }

    boolean beginRecovery(LocalPlayer player, Vec3 direction, int floorY) {
        if (player.isPassenger() || player.getAbilities().flying || player.isInWater()
            || player.isFallFlying() || direction.horizontalDistanceSqr() < EPSILON) {
            reset();
            return false;
        }
        run = new Run(floorY);
        travel = direction;
        aimedTarget = null;
        return true;
    }

    void trackTravel(Vec3 direction) {
        if (direction.horizontalDistanceSqr() > EPSILON) {
            travel = direction;
        }
    }

    @Nullable Rotation forwardAim() {
        if (travel.horizontalDistanceSqr() <= EPSILON) {
            return null;
        }
        Rotation forward = Rotation.fromRotationVec(travel);
        return new Rotation(Mth.wrapDegrees(forward.yaw()), FORWARD_PITCH, false);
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
        Vec3 position = predictedPosition(player, movement, floor, active.floorY);
        AABB body = player.getBoundingBox().move(movement);
        Vec3 landing = predictLanding(player, movement, floor);
        boolean supported = isSupport(player, BlockPos.containing(position.x, active.floorY, position.z));
        BlockPlacementTarget target = supported ? null
            : findTargetIn(player, active.floorY, position, movement, body, body, landing, previousLook);
        if (target != null) {
            return target;
        }
        // At a diagonal corner the next foothold may touch the old bridge only at a vertex.
        // Place the closest connecting side block while it is still reachable.
        if (!supported) {
            target = findTargetIn(player, active.floorY, position, movement, body,
                body.inflate(CORNER_MARGIN, 0, CORNER_MARGIN), landing, previousLook);
            if (target != null) {
                return target;
            }
        }
        if (movement.horizontalDistanceSqr() >= 0.02 * 0.02) {
            // Look ahead along the current airborne trajectory while there is still time to turn.
            // Stop once the trajectory reaches the landing floor so we do not aim past where we land.
            double rawY = player.getY() + movement.y;
            double verticalSpeed = movement.y;
            for (int step = 2; step <= 5; step++) {
                verticalSpeed = (verticalSpeed - 0.08) * 0.98;
                rawY += verticalSpeed;
                if (rawY < floor - EPSILON) {
                    break;
                }
                Vec3 futureMovement = new Vec3(movement.x * step, rawY - player.getY(), movement.z * step);
                Vec3 future = player.position().add(futureMovement);
                if (isSupport(player, BlockPos.containing(future.x, active.floorY, future.z))) {
                    continue;
                }
                AABB futureBody = player.getBoundingBox().move(futureMovement);
                target = findTargetIn(player, active.floorY, future, futureMovement, futureBody,
                    futureBody.inflate(CORNER_MARGIN, 0, CORNER_MARGIN), landing, previousLook);
                if (target != null) {
                    return target;
                }
            }
        }
        boolean landingSupported = isSupport(player, BlockPos.containing(landing.x, active.floorY, landing.z));
        if (!supported || !landingSupported) {
            // If the player crossed past the runway edge while still turning around, search within
            // interaction range so the bridge can chain forward from the last solid block.
            double reach = player.blockInteractionRange();
            return findTargetIn(player, active.floorY, position, movement, body,
                player.getBoundingBox().inflate(reach, 0, reach), landing, previousLook);
        }
        return null;
    }

    /**
     * The nearest bridge area the player can occupy after the next movement update. A line-only
     * projection would aim on the far side of a two-block wall while the player is still stuck on
     * the near side. Once the feet clear the wall, the ordinary travel line is used again.
     */
    private Vec3 predictedPosition(LocalPlayer player, Vec3 movement, double floor, int bridgeFloorY) {
        Vec3 candidate = player.position().add(movement);
        AABB projected = player.getBoundingBox().move(new Vec3(movement.x, 0, movement.z));
        boolean blocked = false;
        for (BlockPos pos : BlockPos.betweenClosed(
            Mth.floor(projected.minX + EPSILON), bridgeFloorY + 1, Mth.floor(projected.minZ + EPSILON),
            Mth.floor(projected.maxX - EPSILON), bridgeFloorY + 2, Mth.floor(projected.maxZ - EPSILON)
        )) {
            if (isSupport(player, pos)) {
                blocked = true;
                break;
            }
        }
        if (!blocked) {
            return candidate.y < floor - EPSILON ? new Vec3(candidate.x, floor, candidate.z) : candidate;
        }

        Vec3 position = player.position();
        for (int tick = 0; tick < 10; tick++) {
            position = position.add(movement);
            if (position.y >= floor) {
                return new Vec3(position.x, floor, position.z);
            }
            movement = new Vec3(movement.x * 0.91 + travel.x * 0.02, (movement.y - 0.08) * 0.98,
                movement.z * 0.91 + travel.z * 0.02);
        }
        return new Vec3(position.x, floor, position.z);
    }

    private @Nullable BlockPlacementTarget findTargetIn(
        LocalPlayer player, int floorY, Vec3 position, Vec3 movement, AABB body, AABB search,
        Vec3 landing, @Nullable Rotation previousLook
    ) {
        BlockPlacementTarget best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (BlockPos next : BlockPos.betweenClosed(
            Mth.floor(search.minX + EPSILON), floorY, Mth.floor(search.minZ + EPSILON),
            Mth.floor(search.maxX - EPSILON), floorY, Mth.floor(search.maxZ - EPSILON)
        )) {
            double distance = next.distToCenterSqr(position) + 0.2 * next.distToCenterSqr(landing);
            if (distance >= bestScore) {
                continue;
            }
            for (Direction face : Direction.Plane.HORIZONTAL) {
                BlockPos support = next.relative(face.getOpposite());
                double candidateClearance = faceDistance(position, support, face);
                if (candidateClearance <= EPSILON) {
                    continue;
                }
                var candidate = placementTarget(player, support, next.immutable(), face, position, movement, body,
                    previousLook);
                if (candidate != null) {
                    Vec3 eye = player.getEyePosition().add(movement);
                    double cost = aimCost(eye, candidate.getInteractionPoint(), previousLook, player.blockInteractionRange());
                    double score = distance + cost / 20000.0;
                    if (score < bestScore) {
                        best = candidate;
                        bestScore = score;
                    }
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
        double range = player.blockInteractionRange();
        if (previousLook != null && travel.horizontalDistanceSqr() > EPSILON) {
            // Prefer a reachable portion of the face that lets the player keep moving
            // across it. Picking a point behind the travel line forces a full turn.
            Vec3 best = hit;
            double cost = aimCost(eye, hit, previousLook, range);
            for (double sample : FACE_SAMPLES) {
                Vec3 point = face.getAxis() == Direction.Axis.X
                    ? new Vec3(hit.x, hit.y, support.getZ() + sample)
                    : new Vec3(support.getX() + sample, hit.y, hit.z);
                double candidate = aimCost(eye, point, previousLook, range);
                if (candidate < cost) {
                    cost = candidate;
                    best = point;
                }
            }
            if (aimedTarget != null && aimedTarget.getInteractedBlockPos().equals(support)
                && aimedTarget.getDirection() == face && aimedTarget.getPlacedBlock().equals(next)) {
                Vec3 previousPoint = aimedTarget.getInteractionPoint();
                if (aimCost(eye, previousPoint, previousLook, range) <= cost + 225) {
                    best = previousPoint;
                }
            }
            hit = best;
        }
        if (eye.distanceToSqr(hit) > range * range) {
            return null;
        }
        return new BlockPlacementTarget(
            support, next, face, hit, support.getY(), Rotation.lookingAt(hit, eye)
        );
    }

    private double aimCost(Vec3 eye, Vec3 hit, @Nullable Rotation previousLook, double range) {
        if (eye.distanceToSqr(hit) > range * range) {
            return Double.POSITIVE_INFINITY;
        }
        Vec3 offset = hit.subtract(eye);
        double alongTravel = (offset.x * travel.x + offset.z * travel.z) / Math.max(EPSILON, offset.horizontalDistance());
        double rearward = Math.max(0, -alongTravel);
        double turn = previousLook == null ? 0 : angularDistance(previousLook, Rotation.lookingAt(hit, eye));
        // The reverse of the travel heading has rearward=1. Prefer an aim that
        // preserves lateral or forward acceleration whenever the face allows it.
        return turn + REARWARD_AIM_COST * rearward * rearward;
    }

    private Vec3 predictLanding(LocalPlayer player, Vec3 step, double floor) {
        Vec3 position = player.position();
        for (int i = 0; i < 12; i++) {
            position = position.add(step);
            if (position.y <= floor) {
                break;
            }
            // Only the horizontal component guides the bridge route. The click is
            // validated against the actual eye position and world on the next tick.
            step = new Vec3(step.x * 0.91 + travel.x * 0.02, (step.y - 0.08) * 0.98,
                step.z * 0.91 + travel.z * 0.02);
        }
        return new Vec3(position.x, floor, position.z);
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
        resetRun();
    }

    private void resetRun() {
        run = null;
        aimedTarget = null;
        travel = Vec3.ZERO;
    }

    static Vec3 travelDirection(LocalPlayer player, DirectionalInput keys) {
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
        for (int i = 1; i <= 4; i++) {
            Vec3 intended = direction.scale(i / 4.0);
            Vec3 reachable = Entity.collideBoundingBox(player, intended, body, player.level(), List.of());
            AABB projected = body.move(reachable);
            AABB footing = new AABB(
                projected.minX + EPSILON, projected.minY - FOOTING_DEPTH, projected.minZ + EPSILON,
                projected.maxX - EPSILON, projected.minY, projected.maxZ - EPSILON
            );
            if (!player.level().getBlockCollisions(player, footing).iterator().hasNext()) {
                return true;
            }
            if (reachable.horizontalDistanceSqr() + EPSILON < intended.horizontalDistanceSqr()
                && player.level().noCollision(player, projected.move(0, 1.0 + EPSILON, 0))) {
                // A single course of blocks across the travel line is a jumpable obstacle.
                // Start while it is still in reach instead of walking into it and losing speed.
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
