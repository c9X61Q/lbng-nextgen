package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import net.ccbluex.liquidbounce.utils.aiming.data.Rotation;
import net.minecraft.util.Mth;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrystalAura2RotationProcessorTest {

    @Test
    void consecutiveStepsDoNotRepeatTheSameVectorAngle() {
        var processor = new CrystalAura2RotationProcessor(120.0f, 60.0f);
        var target = new Rotation(100.0f, 50.0f);

        var first = processor.process(null, new Rotation(0.0f, 0.0f), target);
        var second = processor.process(null, first, target);

        assertTrue(first.yaw() > 0.0f && first.pitch() > 0.0f);
        assertTrue(first.yaw() <= 120.0f && first.pitch() <= 60.0f);
        assertNotEquals(angle(first), angle(second), 0.0001,
            "Constant-step interpolation produces the exact repeated angle flagged by aim heuristics");
    }

    @Test
    void reachesTargetWithoutOvershoot() {
        var processor = new CrystalAura2RotationProcessor(120.0f, 60.0f);
        var target = new Rotation(100.0f, 50.0f);
        var current = new Rotation(0.0f, 0.0f);

        for (var tick = 0; tick < 40; tick++) {
            current = processor.process(null, current, target);
        }

        assertEquals(100.0f, current.yaw(), 0.0001);
        assertEquals(50.0f, current.pitch(), 0.0001);
    }

    @Test
    void aSubThresholdDeltaStillMovesTheRotation() {
        var processor = new CrystalAura2RotationProcessor(120.0f, 60.0f);
        var current = new Rotation(10.0f, 10.0f);
        var target = new Rotation(10.00001f, 10.00001f);

        var next = processor.process(null, current, target);

        assertNotEquals(current, next);
    }

    @Test
    void largeTurnConvergesWithinThreeTicks() {
        var processor = new CrystalAura2RotationProcessor(120.0f, 60.0f);
        var target = new Rotation(150.0f, 70.0f);
        var current = new Rotation(0.0f, 0.0f);

        for (var tick = 0; tick < 3; tick++) {
            current = processor.process(null, current, target);
        }

        assertTrue(Math.abs(Mth.wrapDegrees(target.yaw() - current.yaw())) < 1.0f);
        assertTrue(Math.abs(target.pitch() - current.pitch()) < 1.0f);
    }

    private static double angle(Rotation rotation) {
        return Math.toDegrees(Math.atan2(rotation.yaw(), rotation.pitch()));
    }
}
