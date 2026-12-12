package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrystalAura2DamagePredictionTest {
    private static final Vec3 EXPLOSION = new Vec3(0.5, 65.0, 0.5);

    @Test
    void usesTheWorseOfCurrentAndPredictedPositions() {
        AABB current = new AABB(1.0, 65.0, 0.0, 1.6, 66.8, 0.6);
        AABB future = new AABB(5.0, 65.0, 0.0, 5.6, 66.8, 0.6);

        assertEquals(
            CrystalAura2DamagePrediction.efficiency(EXPLOSION, future),
            CrystalAura2DamagePrediction.conservativeEfficiency(EXPLOSION, current, future),
            0.0001f
        );
    }

    @Test
    void aPredictionOutsideTheBlastStillInvalidatesTheCandidate() {
        AABB current = new AABB(0.0, 65.0, 0.0, 0.6, 66.8, 0.6);
        AABB future = new AABB(20.0, 65.0, 0.0, 20.6, 66.8, 0.6);

        assertTrue(CrystalAura2DamagePrediction.conservativeEfficiency(EXPLOSION, current, future) < 0.0f);
    }
}
