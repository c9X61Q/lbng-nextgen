package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import kotlin.Pair;
import net.ccbluex.liquidbounce.utils.aiming.data.RotationWithVector;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.phys.Vec3;

final class CrystalAura2ActionCandidate {
    private EndCrystal targetEntity;
    private CrystalAura2Action action = CrystalAura2Action.PLACING_CRYSTAL;
    private final Vec3 position;
    private final float damage;
    BlockPos directionalPosition;
    int facingIndex;
    Pair<RotationWithVector, Direction> placementAim;
    Vec3 obsidianPoint;
    BlockPos obsidianPlaced;

    CrystalAura2ActionCandidate(BlockPos directionalPosition, int facingIndex, Vec3 position, float damage) {
        this.directionalPosition = directionalPosition;
        this.facingIndex = facingIndex;
        this.position = position;
        this.damage = damage;
    }

    EndCrystal getTargetEntity() {
        return targetEntity;
    }

    void setTargetEntity(EndCrystal targetEntity) {
        this.targetEntity = targetEntity;
    }

    CrystalAura2Action getAction() {
        return action;
    }

    void setAction(CrystalAura2Action action) {
        this.action = action;
    }

    float getDamage() {
        return damage;
    }

    Vec3 getPosition() {
        return position;
    }
}
