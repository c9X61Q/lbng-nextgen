package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import kotlin.Pair;
import net.ccbluex.liquidbounce.utils.aiming.RotationManager;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.aiming.data.RotationWithVector;
import net.ccbluex.liquidbounce.utils.block.BlockExtensionsKt;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget;
import net.ccbluex.liquidbounce.utils.raytracing.RaytracingKt;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

final class CrystalAura2Interaction {
    private static final Direction[] SEARCH_FACES = {
        Direction.UP, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST, Direction.DOWN
    };

    private CrystalAura2Interaction() {
    }

    static Direction facing(int index) {
        return Direction.values()[index];
    }

    static Vec3 point(BlockPos position, int facingIndex) {
        return switch (facingIndex) {
            case 1 -> Vec3.atCenterOf(position).add(0.0, 0.5, 0.0);
            case 0 -> Vec3.atCenterOf(position).add(0.0, -0.5, 0.0);
            case 2 -> new Vec3(position.getX() + 0.5, position.getY() + 0.75, position.getZ());
            case 3 -> new Vec3(position.getX() + 0.5, position.getY() + 0.75, position.getZ() + 1.0);
            case 4 -> new Vec3(position.getX(), position.getY() + 0.75, position.getZ() + 0.5);
            case 5 -> new Vec3(position.getX() + 1.0, position.getY() + 0.75, position.getZ() + 0.5);
            default -> Vec3.atCenterOf(position).add(0.0, 0.5, 0.0);
        };
    }

    static BlockHitResult clampToBlock(BlockHitResult hit) {
        BlockPos pos = hit.getBlockPos();
        double x = Mth.clamp(hit.getLocation().x - pos.getX(), 0.0, 1.0);
        double y = Mth.clamp(hit.getLocation().y - pos.getY(), 0.0, 1.0);
        double z = Mth.clamp(hit.getLocation().z - pos.getZ(), 0.0, 1.0);
        return new BlockHitResult(
            new Vec3(pos.getX() + x, pos.getY() + y, pos.getZ() + z),
            hit.getDirection(), pos, hit.isInside(), hit.isWorldBorderHit()
        );
    }

    static boolean isValidClickSupport(BlockState state) {
        return isValidClickSupport(state.isAir(), state.getFluidState().isEmpty());
    }

    static boolean isValidClickSupport(boolean air, boolean fluidEmpty) {
        return !air && fluidEmpty;
    }

    static BlockPlacementTarget placementTarget(BlockPos base, Pair<RotationWithVector, Direction> aimed) {
        Direction direction = aimed.getSecond();
        Vec3 point = aimed.getFirst().vec();
        return new BlockPlacementTarget(
            base,
            base.relative(direction),
            direction,
            point,
            direction == Direction.UP ? base.getY() + 1.0 : base.getY(),
            aimed.getFirst().rotation()
        );
    }

    static BlockHitResult findPlacementHit(
        BlockPos base,
        Pair<RotationWithVector, Direction> aimed,
        Rotation rotation,
        double range
    ) {
        BlockHitResult hit = RaytracingKt.traceFromPlayer(
            rotation, range, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, 1.0f
        );
        if (hit == null) {
            return null;
        }
        BlockState support = BlockExtensionsKt.getStateOrEmpty(hit.getBlockPos());
        return isHitOnCrystalBase(
            hit, base, support.isAir(), support.getFluidState().isEmpty()
        ) ? clampToBlock(hit) : null;
    }

    static boolean isHitOnCrystalBase(
        BlockHitResult hit,
        BlockPos base,
        boolean air,
        boolean fluidEmpty
    ) {
        return hit != null
            && hit.getType() == HitResult.Type.BLOCK
            && hit.getBlockPos().equals(base)
            && isValidClickSupport(air, fluidEmpty);
    }

    static boolean isClickOnSupport(
        BlockHitResult hit,
        BlockPos base,
        Direction direction
    ) {
        return hit != null
            && hit.getBlockPos().equals(base)
            && hit.getDirection() == direction;
    }

    static boolean isPlacementHitOnSupport(
        BlockHitResult hit,
        BlockPos base,
        Direction direction,
        boolean air,
        boolean fluidEmpty
    ) {
        return hit.getBlockPos().equals(base)
            && hit.getDirection() == direction
            && isValidClickSupport(air, fluidEmpty);
    }

    static Pair<RotationWithVector, Direction> findBestAim(
        LocalPlayer player,
        BlockPos base,
        double range,
        Direction preferredFace
    ) {
        Vec3 eye = player.getEyePosition();
        AABB bounds = new AABB(
            base.getX(), base.getY(), base.getZ(),
            base.getX() + 1.0, base.getY() + 1.0, base.getZ() + 1.0
        ).contract(0.002, 0.002, 0.002);
        Direction[] faces = preferredFace == null ? SEARCH_FACES : new Direction[]{preferredFace};
        Rotation origin = RotationManager.INSTANCE.getCurrentRotation();
        if (origin == null) {
            origin = RotationManager.INSTANCE.getServerRotation();
        }
        double rangeSquared = range * range;
        double bestDistance = Double.MAX_VALUE;
        Pair<RotationWithVector, Direction> best = null;

        for (Direction direction : faces) {
            if (!isFaceVisible(eye, bounds, direction)) {
                continue;
            }
            for (int horizontalInset = 0; horizontalInset <= 70; horizontalInset += 10) {
                for (int verticalInset = 0; verticalInset <= 70; verticalInset += 10) {
                    for (Vec3 candidate : faceCorners(direction, bounds, horizontalInset, verticalInset)) {
                        double distanceSquared = eye.distanceToSqr(candidate);
                        if (distanceSquared > rangeSquared) {
                            continue;
                        }
                        Rotation rotation = Rotation.lookingAt(candidate, eye);
                        double rotationDistance = rotationDistanceSquared(rotation, origin);
                        if (rotationDistance >= bestDistance) {
                            continue;
                        }
                        BlockHitResult hit = player.level().clip(new ClipContext(
                            eye, candidate, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player
                        ));
                        if (hit.getType() != HitResult.Type.BLOCK
                            || !isClickOnSupport(hit, base, direction)
                            || !isValidClickSupport(BlockExtensionsKt.getStateOrEmpty(base))) {
                            continue;
                        }
                        bestDistance = rotationDistance;
                        best = new Pair<>(new RotationWithVector(rotation, hit.getLocation()), direction);
                        if (bestDistance < 1.0) {
                            return best;
                        }
                    }
                }
            }
        }
        return best;
    }

    static boolean isFaceVisible(Vec3 eye, AABB bounds, Direction direction) {
        return switch (direction) {
            case UP -> eye.y > bounds.maxY;
            case DOWN -> bounds.minY > eye.y;
            case NORTH -> bounds.minZ > eye.z;
            case SOUTH -> eye.z > bounds.maxZ;
            case WEST -> bounds.minX > eye.x;
            case EAST -> eye.x > bounds.maxX;
        };
    }

    private static double rotationDistanceSquared(Rotation first, Rotation second) {
        double yaw = Mth.wrapDegrees(first.yaw() - second.yaw());
        double pitch = first.pitch() - second.pitch();
        return yaw * yaw + pitch * pitch;
    }

    private static Vec3[] faceCorners(
        Direction direction,
        AABB bounds,
        int horizontalInset,
        int verticalInset
    ) {
        double horizontalScale = 1.0 - horizontalInset / 100.0;
        double verticalScale = 1.0 - verticalInset / 100.0;
        double insetX = (bounds.maxX - bounds.minX) / 2.0 * horizontalScale;
        double insetY = (bounds.maxY - bounds.minY) / 2.0 * verticalScale;
        double insetZ = (bounds.maxZ - bounds.minZ) / 2.0 * horizontalScale;
        double x = direction.getStepX();
        double y = direction.getStepY();
        double z = direction.getStepZ();
        double minX = bounds.minX + (x > 0.0 ? bounds.maxX - bounds.minX : x < 0.0 ? 0.0 : insetX);
        double minY = bounds.minY + (y > 0.0 ? bounds.maxY - bounds.minY : y < 0.0 ? 0.0 : insetY);
        double minZ = bounds.minZ + (z > 0.0 ? bounds.maxZ - bounds.minZ : z < 0.0 ? 0.0 : insetZ);
        double maxX = bounds.maxX - (x < 0.0 ? bounds.maxX - bounds.minX : x > 0.0 ? 0.0 : insetX);
        double maxY = bounds.maxY - (y < 0.0 ? bounds.maxY - bounds.minY : y > 0.0 ? 0.0 : insetY);
        double maxZ = bounds.maxZ - (z < 0.0 ? bounds.maxZ - bounds.minZ : z > 0.0 ? 0.0 : insetZ);

        return switch (direction) {
            case DOWN -> new Vec3[]{
                new Vec3(minX, minY, minZ), new Vec3(minX, minY, maxZ),
                new Vec3(maxX, minY, maxZ), new Vec3(maxX, minY, minZ)
            };
            case UP -> new Vec3[]{
                new Vec3(minX, maxY, minZ), new Vec3(maxX, maxY, minZ),
                new Vec3(maxX, maxY, maxZ), new Vec3(minX, maxY, maxZ)
            };
            case NORTH -> new Vec3[]{
                new Vec3(minX, minY, minZ), new Vec3(maxX, minY, minZ),
                new Vec3(maxX, maxY, minZ), new Vec3(minX, maxY, minZ)
            };
            case SOUTH -> new Vec3[]{
                new Vec3(minX, minY, maxZ), new Vec3(maxX, minY, maxZ),
                new Vec3(maxX, maxY, maxZ), new Vec3(minX, maxY, maxZ)
            };
            case WEST -> new Vec3[]{
                new Vec3(minX, minY, minZ), new Vec3(minX, minY, maxZ),
                new Vec3(minX, maxY, maxZ), new Vec3(minX, maxY, minZ)
            };
            case EAST -> new Vec3[]{
                new Vec3(maxX, minY, minZ), new Vec3(maxX, minY, maxZ),
                new Vec3(maxX, maxY, maxZ), new Vec3(maxX, maxY, minZ)
            };
        };
    }
}
