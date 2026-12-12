package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class CrystalAura2ActionControllerTest {

    @Test
    void keepsUnconfirmedPlacementDuringTheConfirmationWindow() {
        assertFalse(CrystalAura2ActionController.shouldInvalidateUnconfirmedPlacement(0));
        assertFalse(CrystalAura2ActionController.shouldInvalidateUnconfirmedPlacement(9));
    }

    @Test
    void invalidatesUnconfirmedPlacementAfterTheConfirmationWindow() {
        assertTrue(CrystalAura2ActionController.shouldInvalidateUnconfirmedPlacement(10));
    }
}
