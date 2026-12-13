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

    private @Nullable Run run;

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

    public @Nullable BlockPlacementTarget findTarget(LocalPlayer player) {
        Run active = run;
        if (active == null) {
            return null;
        }
        Vec3 movement = predictedMotion(player);
        if (player.onGround()) {
            active.landingMotion = movement;
            return null;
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
        BlockPlacementTarget best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (BlockPos next : BlockPos.betweenClosed(
            Mth.floor(body.minX + EPSILON), active.floorY, Mth.floor(body.minZ + EPSILON),
            Mth.floor(body.maxX - EPSILON), active.floorY, Mth.floor(body.maxZ - EPSILON)
        )) {
            double distance = next.distToCenterSqr(position);
            if (distance >= bestDistance) {
                continue;
            }
            for (Direction face : Direction.Plane.HORIZONTAL) {
                BlockPos support = next.relative(face.getOpposite());
                var candidate = placementTarget(player, support, next.immutable(), face, position, movement, body);
                if (candidate != null) {
                    best = candidate;
                    bestDistance = distance;
                    break;
                }
            }
        }
        return best;
    }

    private static @Nullable BlockPlacementTarget placementTarget(
        LocalPlayer player, BlockPos support, BlockPos next, Direction face, Vec3 position, Vec3 movement, AABB body
    ) {
        if (!canPlace(player, support, next, face, position, body)) {
            return null;
        }

        Vec3 eye = player.getEyePosition().add(movement);
        Vec3 hit = switch (face.getAxis()) {
            case X -> new Vec3(support.getX() + (face == Direction.EAST ? 1 : 0), support.getY() + 0.5,
                Mth.clamp(eye.z, support.getZ() + 0.2, support.getZ() + 0.8));
            case Z -> new Vec3(Mth.clamp(eye.x, support.getX() + 0.2, support.getX() + 0.8),
                support.getY() + 0.5, support.getZ() + (face == Direction.SOUTH ? 1 : 0));
            case Y -> throw new IllegalArgumentException("Telly only uses side faces");
        };
        double range = player.blockInteractionRange();
        if (eye.distanceToSqr(hit) > range * range) {
            return null;
        }
        return new BlockPlacementTarget(
            support, next, face, hit, support.getY(), Rotation.lookingAt(hit, eye)
        );
    }

    public boolean isCurrentTarget(LocalPlayer player, BlockPlacementTarget target) {
        Run active = run;
        return active != null
            && target.getPlacedBlock().getY() == active.floorY
            && canPlace(player, target.getInteractedBlockPos(), target.getPlacedBlock(), target.getDirection(),
                player.position(), player.getBoundingBox());
    }

    public boolean isAirborne(LocalPlayer player) {
        return run != null && !player.onGround() && player.getY() >= run.floorY + 1.0 - EPSILON;
    }

    public void reset() {
        run = null;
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
