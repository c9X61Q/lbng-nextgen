package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrystalAura2InteractionPositionUpdateTest {

    @Test
    void doesNotForceFullMoveWhenRotationIsUnchanged() {
        var update = new CrystalAura2PositionUpdate();
        update.request();

        assertFalse(update.consume(false));
    }

    @Test
    void forcesFullMoveWhenRotationChanged() {
        var update = new CrystalAura2PositionUpdate();
        update.request();

        assertTrue(update.consume(true));
        assertFalse(update.consume(true));
    }
}
