package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import kotlin.Pair;
import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.ccbluex.liquidbounce.utils.aiming.data.RotationWithVector;
import net.ccbluex.liquidbounce.utils.block.targetfinding.BlockPlacementTarget;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class CrystalAura2InteractionTest {

    @Test
    void clampsRaytracePrecisionDriftToTheTargetBlock() {
        BlockPos pos = new BlockPos(10, -60, -4);
        Vec3 location = new Vec3(
            10.0 - 1.1102230246251565E-16,
            -59.0 + 1.0 + 2.220446049250313E-16,
            -3.75
        );
        BlockHitResult hit = new BlockHitResult(location, Direction.WEST, pos, false, true);

        BlockHitResult clamped = CrystalAura2Interaction.clampToBlock(hit);

        Vec3 local = clamped.getLocation().subtract(pos.getX(), pos.getY(), pos.getZ());
        assertEquals(0.0, local.x);
        assertEquals(1.0, local.y);
        assertEquals(0.25, local.z);
        assertEquals(Direction.WEST, clamped.getDirection());
        assertEquals(pos, clamped.getBlockPos());
        assertEquals(hit.isInside(), clamped.isInside());
        assertEquals(hit.isWorldBorderHit(), clamped.isWorldBorderHit());
    }

    @Test
    void rejectsAirAndFluidClickSupports() {
        assertEquals(false, CrystalAura2Interaction.isValidClickSupport(true, true));
        assertEquals(false, CrystalAura2Interaction.isValidClickSupport(false, false));
    }

    @Test
    void acceptsSolidClickSupports() {
        assertEquals(true, CrystalAura2Interaction.isValidClickSupport(false, true));
    }

    @Test
    void buildsPlacementTargetWithTheSameSupportFace() {
        BlockPos base = new BlockPos(3, 64, -2);
        Pair<RotationWithVector, Direction> aimed = new Pair<>(
            new RotationWithVector(new Rotation(20.0f, 10.0f), new Vec3(3.5, 65.0, -1.5)),
            Direction.UP
        );

        BlockPlacementTarget target = CrystalAura2Interaction.placementTarget(base, aimed);

        assertEquals(base, target.getInteractedBlockPos());
        assertEquals(base.above(), target.getPlacedBlock());
        assertEquals(Direction.UP, target.getDirection());
        assertEquals(aimed.getFirst().vec(), target.getInteractionPoint());
        assertEquals(aimed.getFirst().rotation(), target.getRotation());
    }

    @Test
    void keepsTheAimedSupportFace() {
        BlockPos base = new BlockPos(3, 64, -2);
        Pair<RotationWithVector, Direction> aimed = new Pair<>(
            new RotationWithVector(new Rotation(20.0f, 10.0f), new Vec3(4.0, 65.0, -2.0)),
            Direction.EAST
        );

        BlockPlacementTarget target = CrystalAura2Interaction.placementTarget(base, aimed);

        assertEquals(base.east(), target.getPlacedBlock());
        assertEquals(Direction.EAST, target.getDirection());
    }

    @Test
    void rejectsPlacementHitsOutsideTheAimedSupportFace() {
        BlockPos base = new BlockPos(3, 64, -2);

        assertEquals(false, CrystalAura2Interaction.isPlacementHitOnSupport(
            new BlockHitResult(new Vec3(4.0, 65.0, -2.0), Direction.EAST, base.above(), false, false),
            base, Direction.EAST, false, true
        ));
        assertEquals(false, CrystalAura2Interaction.isPlacementHitOnSupport(
            new BlockHitResult(new Vec3(4.0, 65.0, -2.0), Direction.UP, base, false, false),
            base, Direction.EAST, false, true
        ));
    }

    @Test
    void rejectsAirAndFluidSupportsAfterRaytraceVerification() {
        BlockPos base = new BlockPos(3, 64, -2);

        assertEquals(false, CrystalAura2Interaction.isPlacementHitOnSupport(
            new BlockHitResult(new Vec3(4.0, 65.0, -2.0), Direction.EAST, base, false, false),
            base, Direction.EAST, true, true
        ));
        assertEquals(false, CrystalAura2Interaction.isPlacementHitOnSupport(
            new BlockHitResult(new Vec3(4.0, 65.0, -2.0), Direction.EAST, base, false, false),
            base, Direction.EAST, false, false
        ));
    }

    @Test
    void acceptsVerifiedPlacementHitsOnTheAimedSupportFace() {
        BlockPos base = new BlockPos(3, 64, -2);

        assertEquals(true, CrystalAura2Interaction.isPlacementHitOnSupport(
            new BlockHitResult(new Vec3(4.0, 65.0, -2.0), Direction.EAST, base, false, false),
            base, Direction.EAST, false, true
        ));
    }

    @Test
    void acceptsAnotherPointOnTheSameSupportFace() {
        BlockPos base = new BlockPos(3, 64, -2);

        assertEquals(true, CrystalAura2Interaction.isPlacementHitOnSupport(
            new BlockHitResult(new Vec3(4.0, 64.25, -1.5), Direction.EAST, base, false, false),
            base, Direction.EAST, false, true
        ));
    }

    @Test
    void usesTheFullBlockFaceForRotationTolerance() {
        BlockPos base = new BlockPos(3, 64, -2);
        Pair<RotationWithVector, Direction> sideAim = new Pair<>(
            new RotationWithVector(new Rotation(20.0f, 10.0f), new Vec3(4.0, 64.75, -1.5)),
            Direction.EAST
        );
        Pair<RotationWithVector, Direction> topAim = new Pair<>(
            new RotationWithVector(new Rotation(20.0f, 10.0f), new Vec3(3.5, 65.0, -1.5)),
            Direction.UP
        );

        assertEquals(64.0, CrystalAura2Interaction.placementTarget(base, sideAim).getMinPlacementY());
        assertEquals(65.0, CrystalAura2Interaction.placementTarget(base, topAim).getMinPlacementY());
    }

    @Test
    void acceptedCrystalHitsMayLandOnAnotherPointOfTheChosenFace() {
        BlockPos base = new BlockPos(3, 64, -2);
        BlockHitResult hit = new BlockHitResult(
            new Vec3(4.0, 64.25, -1.5), Direction.EAST, base, false, false
        );

        assertEquals(true, CrystalAura2Interaction.isClickOnSupport(hit, base, Direction.EAST));
    }

    @Test
    void rejectedCrystalHitsCannotUseAnotherSupportBlockOrFace() {
        BlockPos base = new BlockPos(3, 64, -2);

        assertEquals(false, CrystalAura2Interaction.isClickOnSupport(
            new BlockHitResult(new Vec3(4.0, 65.0, -2.0), Direction.EAST, base.above(), false, false),
            base, Direction.EAST
        ));
        assertEquals(false, CrystalAura2Interaction.isClickOnSupport(
            new BlockHitResult(new Vec3(4.0, 65.0, -2.0), Direction.UP, base, false, false),
            base, Direction.EAST
        ));
    }

    @Test
    void crystalPlacementAcceptsAnyFaceOfTheSameBase() {
        BlockPos base = new BlockPos(3, 64, -2);
        BlockHitResult hit = new BlockHitResult(
            new Vec3(3.5, 65.0, -1.5), Direction.UP, base, false, false
        );

        assertEquals(true, CrystalAura2Interaction.isHitOnCrystalBase(hit, base, false, true));
    }

    @Test
    void crystalPlacementStillRejectsAnotherBlockAndInvalidSupports() {
        BlockPos base = new BlockPos(3, 64, -2);

        assertEquals(false, CrystalAura2Interaction.isHitOnCrystalBase(
            new BlockHitResult(new Vec3(3.5, 65.0, -1.5), Direction.UP, base.above(), false, false),
            base, false, true
        ));
        assertEquals(false, CrystalAura2Interaction.isHitOnCrystalBase(
            new BlockHitResult(new Vec3(3.5, 65.0, -1.5), Direction.UP, base, false, false),
            base, true, true
        ));
    }
}
