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
package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import com.google.common.base.Predicates;
import net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2.ModuleCrystalAura2.Stage;
import net.ccbluex.liquidbounce.render.RenderShortcutsKt;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.aiming.data.RotationWithVector;
import net.ccbluex.liquidbounce.utils.aiming.preference.LeastDifferencePreference;
import net.ccbluex.liquidbounce.utils.aiming.utils.RotationFindingKt;
import net.ccbluex.liquidbounce.utils.aiming.utils.VisibilityPredicate;
import net.ccbluex.liquidbounce.utils.block.BlockExtensionsKt;
import net.ccbluex.liquidbounce.utils.block.SwingMode;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTargetFindingOptions;
import net.ccbluex.liquidbounce.utils.block.targetfinding.ClickTrace;
import net.ccbluex.liquidbounce.utils.block.targetfinding.FailedClick;
import net.ccbluex.liquidbounce.utils.block.targetfinding.PlacementVerificationKt;
import net.ccbluex.liquidbounce.utils.block.targetfinding.TargetFindingKt;
import net.ccbluex.liquidbounce.utils.entity.EntityExtensionsKt;
import net.ccbluex.liquidbounce.utils.entity.PlayerSimulationCache;
import net.ccbluex.liquidbounce.utils.entity.InteractionUtilsKt;
import net.ccbluex.liquidbounce.utils.inventory.HotbarItemSlot;
import net.ccbluex.liquidbounce.utils.inventory.Slots;
import net.ccbluex.liquidbounce.utils.inventory.SlotsKt;
import net.ccbluex.liquidbounce.utils.math.MinecraftVectorExtensionsKt;
import net.ccbluex.liquidbounce.utils.raytracing.RaytracingKt;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SupportType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class CrystalAura2Spots {
    private static final float TERRAIN_BLAST_RESISTANCE = 9f;
    private static final double CRYSTAL_DIAMETER = 12.0;
    private static final double DAMAGE_SCALE = 8.0;
    private static final double MAX_RAW_DAMAGE = DAMAGE_SCALE * CRYSTAL_DIAMETER + 1.0;
    private static final double ANCHOR_TARGET_RANGE_SQR = 100.0;
    private static final int MAX_CRATER_DEPTH = 8;
    private static final int MAX_SCORED_BASES = 64;
    private static final int MAX_BASE_CANDIDATES = 32;
    private static final List<Item> PLACEABLE_GUARD_BLOCKS = List.of(
        Items.OBSIDIAN, Items.COBBLESTONE, Items.STONE, Items.DIRT
    );

    private CrystalAura2Spots() {
    }

    public static final class Placement {
        public final BlockPos base;
        public final Vec3 explosion;
        public final float selfDamage;
        public final float targetDamage;
        public final float efficiency;

        private Placement(BlockPos base, Vec3 explosion, float selfDamage, float targetDamage, float efficiency) {
            this.base = base;
            this.explosion = explosion;
            this.selfDamage = selfDamage;
            this.targetDamage = targetDamage;
            this.efficiency = efficiency;
        }
    }

    public static final class Detonation {
        public final EndCrystal crystal;
        public final float selfDamage;
        public final float targetDamage;
        public final float efficiency;

        private Detonation(EndCrystal crystal, float selfDamage, float targetDamage, float efficiency) {
            this.crystal = crystal;
            this.selfDamage = selfDamage;
            this.targetDamage = targetDamage;
            this.efficiency = efficiency;
        }
    }

    public static List<BlockPos> placementBases(LivingEntity target, float radius) {
        List<BlockPos> result = new ArrayList<>();
        for (BlockPos base : searchPositions(target, radius)) {
            var block = BlockExtensionsKt.getStateOrEmpty(base).getBlock();
            if ((block == Blocks.OBSIDIAN || block == Blocks.BEDROCK) && crystalSpaceClear(base)) {
                result.add(base);
                if (result.size() >= MAX_SCORED_BASES) {
                    break;
                }
            }
        }
        return result;
    }

    public static List<Placement> basePlacements(LivingEntity target, float radius) {
        int highestBaseY = player().blockPosition().getY();
        List<Placement> result = new ArrayList<>();
        for (BlockPos base : searchPositions(target, radius)) {
            if (base.getY() > highestBaseY || !BlockExtensionsKt.getStateOrEmpty(base).canBeReplaced()
                || !world().isEmptyBlock(base.above()) || !isUnobstructed(base) || !crystalSpaceClear(base)) {
                continue;
            }
            Placement placement = scorePlacement(base, target, base);
            if (placement != null) {
                result.add(placement);
                if (result.size() >= MAX_BASE_CANDIDATES) {
                    break;
                }
            }
        }
        result.sort((left, right) -> Float.compare(right.efficiency, left.efficiency));
        return result;
    }

    private static List<BlockPos> searchPositions(LivingEntity target, float radius) {
        LocalPlayer player = player();
        BlockPos[] around = BlockExtensionsKt.getSortedSphere(player.blockPosition(), radius);
        double toTargetX = target.getX() - player.getX();
        double toTargetZ = target.getZ() - player.getZ();
        List<BlockPos> toward = new ArrayList<>(around.length);
        List<BlockPos> rest = new ArrayList<>(around.length);
        for (BlockPos pos : around) {
            double dx = pos.getX() + 0.5 - player.getX();
            double dz = pos.getZ() + 0.5 - player.getZ();
            if (dx * toTargetX + dz * toTargetZ >= 0.0) {
                toward.add(pos.immutable());
            } else {
                rest.add(pos.immutable());
            }
        }
        toward.addAll(rest);
        return toward;
    }

    private static boolean crystalSpaceClear(BlockPos base) {
        BlockPos above = base.above();
        if (!world().isEmptyBlock(above)) {
            return false;
        }
        AABB box = new AABB(
            base.getX(), above.getY(), base.getZ(),
            base.getX() + 1.0, above.getY() + 2.0, base.getZ() + 1.0
        );
        return world().getEntities(null, box).isEmpty();
    }

    public static boolean canBreakFromPlayer(BlockPos base) {
        AABB box = new AABB(
            base.getX() - 0.5, base.getY() + 1.0, base.getZ() - 0.5,
            base.getX() + 1.5, base.getY() + 3.0, base.getZ() + 1.5
        );
        LocalPlayer player = player();
        double reached = player.entityInteractionRange();
        return RotationFindingKt.raytraceBox(
            player.getEyePosition(), box, reached, reached, VisibilityPredicate.Outline.INSTANCE,
            LeastDifferencePreference.leastDifferenceToCurrentRotation(), null, true
        ) != null;
    }

    public static List<EndCrystal> crystalsAround(Vec3 centre, double radius) {
        AABB box = new AABB(
            centre.x - radius, centre.y - radius, centre.z - radius,
            centre.x + radius, centre.y + radius, centre.z + radius
        );
        return world().getEntitiesOfClass(EndCrystal.class, box, crystal -> !crystal.isRemoved());
    }

    public static Placement scorePlacement(BlockPos base, LivingEntity target) {
        return scorePlacement(base, target, null);
    }

    public static Placement scorePlacement(BlockPos base, LivingEntity target, BlockPos include) {
        Vec3 explosion = MinecraftVectorExtensionsKt.getTopCenter(base);
        float self = explosionDamage(player(), explosion, 6f, include);
        if (!safe(self)) {
            return null;
        }
        float efficiency = Math.min(efficiencyOf(target, explosion), predictedEfficiency(target, explosion));
        if (!worth(efficiency)) {
            return null;
        }
        float dealt = explosionDamage(target, explosion, 6f, include);
        return new Placement(base, explosion, self, dealt, efficiency);
    }

    public static Detonation scoreDetonation(EndCrystal crystal) {
        LivingEntity target = ModuleCrystalAura2.INSTANCE.targetTracker.getTarget();
        if (target == null) {
            return null;
        }
        Vec3 explosion = crystal.position();
        float self = explosionDamage(player(), explosion, 6f, null);
        if (!safe(self)) {
            return null;
        }
        float efficiency = efficiencyOf(target, explosion);
        if (!worth(efficiency)) {
            return null;
        }
        float dealt = explosionDamage(target, explosion, 6f, null);
        return new Detonation(crystal, self, dealt, efficiency);
    }

    private static float explosionDamage(LivingEntity entity, Vec3 explosion, float power, BlockPos include) {
        float range = power * 2f;
        return EntityExtensionsKt.getDamageFromExplosion(
            entity, explosion, power, range, range * range, null, include,
            TERRAIN_BLAST_RESISTANCE, null, null
        );
    }

    private static float efficiencyOf(LivingEntity target, Vec3 explosion) {
        double normalized = Math.sqrt(target.distanceToSqr(explosion)) / CRYSTAL_DIAMETER;
        if (normalized > 1.0) {
            return -1f;
        }
        double density = ServerExplosion.getSeenPercent(explosion, target);
        double impact = (1.0 - normalized) * density;
        double damage = (impact * impact + impact) / 2.0 * DAMAGE_SCALE * CRYSTAL_DIAMETER + 1.0;
        return (float) (damage / MAX_RAW_DAMAGE);
    }

    private static float predictedEfficiency(LivingEntity target, Vec3 explosion) {
        Vec3 predicted = PlayerSimulationCache.INSTANCE.extrapolate(target).getPositionInTicks(2.0);
        return CrystalAura2DamagePrediction.efficiency(
            explosion, EntityExtensionsKt.getBoundingBoxAt(target, predicted)
        );
    }

    private static boolean worth(float efficiency) {
        return efficiency > 0f && efficiency * 100f >= ModuleCrystalAura2.INSTANCE.Advanced.minEfficiency.get();
    }

    private static boolean safe(float selfDamage) {
        ModuleCrystalAura2.AdvancedGroup advanced = ModuleCrystalAura2.INSTANCE.Advanced;
        if (selfDamage > advanced.maxSelfDamage.get()) {
            return false;
        }
        LocalPlayer player = player();
        return player.getHealth() + player.getAbsorptionAmount() - selfDamage >= advanced.minHealth.get();
    }

    static BlockPos nearestAnchor(LivingEntity target, Vec3 eye, float radius) {
        for (BlockPos pos : BlockExtensionsKt.getSortedSphere(player().blockPosition(), radius)) {
            if (BlockExtensionsKt.getStateOrEmpty(pos).getBlock() == Blocks.RESPAWN_ANCHOR
                && eye.distanceToSqr(MinecraftVectorExtensionsKt.getTopCenter(pos)) <= radius * radius
                && target.distanceToSqr(MinecraftVectorExtensionsKt.getTopCenter(pos)) <= ANCHOR_TARGET_RANGE_SQR) {
                return pos.immutable();
            }
        }
        return null;
    }

    static BlockPos findNewAnchor(LivingEntity target, HotbarItemSlot slot) {
        float range = ModuleCrystalAura2.INSTANCE.range.get();
        BlockPlacementTargetFindingOptions options = CrystalAura2Planner.placementOptions(slot, range);
        for (BlockPos pos : searchPositions(target, range)) {
            if (BlockExtensionsKt.getStateOrEmpty(pos).canBeReplaced()
                && BlockExtensionsKt.canStandOn(pos.below()) && isUnobstructed(pos)
                && target.distanceToSqr(MinecraftVectorExtensionsKt.getTopCenter(pos)) <= ANCHOR_TARGET_RANGE_SQR
                && guardSpot(pos) != null && safeAnchor(pos)
                && TargetFindingKt.findBestBlockPlacementTarget(pos, options) != null) {
                return pos.immutable();
            }
        }
        return null;
    }

    static Stage placeAnchorAt(BlockPos anchor) {
        HotbarItemSlot slot = CrystalAura2Combos.findUsableSlot(Slots.OffhandWithHotbar, stack -> stack.is(Items.RESPAWN_ANCHOR));
        return slot == null ? Stage.NoAnchor : placeBlockAt(anchor, slot);
    }

    private static boolean safeAnchor(BlockPos anchor) {
        float self = EntityExtensionsKt.getDamageFromExplosion(
            player(), MinecraftVectorExtensionsKt.getTopCenter(anchor), 5f, 10f, 100f,
            null, guardPos(anchor), TERRAIN_BLAST_RESISTANCE, null, null
        );
        return safe(self);
    }

    static Stage chargeAnchor(BlockPos anchor) {
        HotbarItemSlot slot = CrystalAura2Combos.findUsableSlot(Slots.OffhandWithHotbar, stack -> stack.is(Items.GLOWSTONE));
        return slot == null ? Stage.NoGlowstone : useAnchor(anchor, slot, slot.getUseHand());
    }

    static Stage detonateAnchor(BlockPos anchor) {
        HotbarItemSlot slot = CrystalAura2Combos.findUsableSlot(Slots.Hotbar, stack -> !stack.is(Items.GLOWSTONE));
        return slot == null ? Stage.Waiting : useAnchor(anchor, slot, InteractionHand.MAIN_HAND);
    }

    private static Stage useAnchor(BlockPos anchor, HotbarItemSlot slot, InteractionHand hand) {
        Rotation aimed = anchorAim(anchor);
        if (aimed == null) {
            return Stage.OutOfRange;
        }
        if (!CrystalAura2Combos.aimReady(aimed)) {
            return Stage.Rotating;
        }
        BlockHitResult hit = visibleAnchorHit(anchor, CrystalAura2Combos.aimRotation());
        if (hit == null || !CrystalAura2ActionController.prepareSlot(slot)) {
            return Stage.Waiting;
        }
        return InteractionUtilsKt.interactBlock(CrystalAura2Interaction.clampToBlock(hit), hand, SwingMode.DO_NOT_HIDE)
            instanceof InteractionResult.Success ? Stage.Acting : Stage.Waiting;
    }

    private static BlockHitResult visibleAnchorHit(BlockPos anchor, Rotation rotation) {
        BlockHitResult hit = RaytracingKt.traceFromPlayer(rotation, ModuleCrystalAura2.INSTANCE.range.get(),
            ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, 1.0f);
        return hit != null && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(anchor) ? hit : null;
    }

    private static Rotation anchorAim(BlockPos anchor) {
        for (Vec3 point : anchorAimPoints(anchor)) {
            Rotation rotation = Rotation.lookingAt(point, player().getEyePosition());
            if (visibleAnchorHit(anchor, rotation) != null) {
                return rotation;
            }
        }
        return null;
    }

    private static List<Vec3> anchorAimPoints(BlockPos anchor) {
        List<Vec3> points = new ArrayList<>(13);
        for (double x : new double[]{0.2, 0.5, 0.8}) {
            for (double z : new double[]{0.2, 0.5, 0.8}) {
                points.add(new Vec3(anchor.getX() + x, anchor.getY() + 1.0, anchor.getZ() + z));
            }
        }
        for (Direction direction : Direction.values()) {
            if (!direction.getAxis().isHorizontal()) {
                continue;
            }
            points.add(new Vec3(
                anchor.getX() + 0.5 + direction.getStepX() * 0.51,
                anchor.getY() + 0.5,
                anchor.getZ() + 0.5 + direction.getStepZ() * 0.51
            ));
        }
        return points;
    }

    public static Direction guardDirection(BlockPos anchor, Vec3 playerPosition) {
        double dx = playerPosition.x - (anchor.getX() + 0.5);
        double dz = playerPosition.z - (anchor.getZ() + 0.5);
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0.0 ? Direction.EAST : Direction.WEST;
        }
        return dz >= 0.0 ? Direction.SOUTH : Direction.NORTH;
    }

    public static BlockPos guardPos(BlockPos anchor) {
        return guardPos(anchor, player().position());
    }

    public static BlockPos guardPos(BlockPos anchor, Vec3 playerPosition) {
        return anchor.relative(guardDirection(anchor, playerPosition));
    }

    static boolean guardPlacedAt(BlockPos guard) {
        BlockState state = BlockExtensionsKt.getStateOrEmpty(guard);
        return !state.canBeReplaced() && !state.getCollisionShape(world(), guard).isEmpty();
    }

    static Stage placeGuard(BlockPos guard) {
        HotbarItemSlot slot = CrystalAura2Combos.findUsableSlot(
            Slots.OffhandWithHotbar, stack -> PLACEABLE_GUARD_BLOCKS.contains(stack.getItem())
        );
        return slot == null ? Stage.NoGuardBlock : placeBlockAt(guard, slot);
    }

    private static Stage placeBlockAt(BlockPos pos, HotbarItemSlot slot) {
        if (!BlockExtensionsKt.getStateOrEmpty(pos).canBeReplaced() || !isUnobstructed(pos)) {
            return Stage.NoBase;
        }
        double range = ModuleCrystalAura2.INSTANCE.range.get();
        BlockPlacementTargetFindingOptions options = CrystalAura2Planner.placementOptions(slot, range);
        BlockPlacementTarget placement = TargetFindingKt.findBestBlockPlacementTarget(pos, options);
        if (placement == null) {
            return Stage.NoBase;
        }
        if (!CrystalAura2Combos.aimReady(placement.getRotation())) {
            return Stage.Rotating;
        }
        BlockHitResult hit = PlacementVerificationKt.verifyClick(
            placement, CrystalAura2Combos.aimRotation(), range, ClickTrace.WORLD, FailedClick.NOTHING
        );
        if (hit == null || !CrystalAura2ActionController.prepareSlot(slot)) {
            return Stage.Waiting;
        }
        return InteractionUtilsKt.interactBlock(
            CrystalAura2Interaction.clampToBlock(hit), slot.getUseHand(), SwingMode.DO_NOT_HIDE
        ) instanceof InteractionResult.Success ? Stage.Acting : Stage.Waiting;
    }

    private static BlockPos guardSpot(BlockPos anchor) {
        BlockPos guard = guardPos(anchor);
        return BlockExtensionsKt.getStateOrEmpty(guard).canBeReplaced() && world().isEmptyBlock(guard)
            && isUnobstructed(guard) ? guard : null;
    }

    public static BlockPos craterFloor(BlockPos anchor) {
        BlockPos current = anchor.below();
        for (int depth = 0; depth < MAX_CRATER_DEPTH; depth++) {
            BlockState state = BlockExtensionsKt.getStateOrEmpty(current);
            if (!state.getCollisionShape(world(), current).isEmpty()
                && state.isFaceSturdy(world(), current, Direction.UP, SupportType.CENTER)) {
                return current;
            }
            current = current.below();
        }
        return null;
    }

    public static boolean isInCrater(BlockPos floor) {
        BlockPos feet = player().blockPosition();
        return feet.getY() <= floor.getY() + 1 && feet.getY() >= floor.getY() - 1
            && Math.abs(feet.getX() - floor.getX()) <= 1 && Math.abs(feet.getZ() - floor.getZ()) <= 1;
    }

    private static boolean isUnobstructed(BlockPos pos) {
        return BlockExtensionsKt.isUnobstructed(
            pos, null, RenderShortcutsKt.FULL_BOX, Predicates.alwaysTrue()
        );
    }

    private static LocalPlayer player() {
        return Minecraft.getInstance().player;
    }

    private static ClientLevel world() {
        return Minecraft.getInstance().level;
    }
}
