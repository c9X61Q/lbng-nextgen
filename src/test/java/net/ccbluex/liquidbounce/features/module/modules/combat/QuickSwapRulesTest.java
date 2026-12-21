package net.ccbluex.liquidbounce.features.module.modules.combat;

import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static net.ccbluex.liquidbounce.features.module.modules.combat.QuickSwapRules.Weapon.*;
import static org.junit.jupiter.api.Assertions.*;

class QuickSwapRulesTest {
    private final QuickSwapRules.Weapon[] slots = {Sword, Axe, Mace, Spear, EmptyHand, Sword, Off, Off, Off};

    private int pick(int selected, QuickSwapRules.Weapon exact, QuickSwapRules.Weapon fallback) {
        return QuickSwapRules.select(selected, exact, fallback, i -> slots[i]);
    }

    @Test
    void allTwentyDirectedPairsSelectTheFirstMatchingSlotOnly() {
        for (int from = 0; from < 5; from++) {
            for (int to = 0; to < 5; to++) {
                assertEquals(from == to ? -1 : to, pick(from, slots[to], Sword));
            }
        }
    }

    @Test
    void fallbackCoversUnconfiguredWeaponsAndOtherItemsButNeverSwapsToItself() {
        assertEquals(2, pick(6, Off, Mace));
        assertEquals(3, pick(4, Off, Spear));
        assertEquals(-1, pick(0, Off, Sword));
        assertEquals(-1, pick(0, Off, Off));
    }

    @Test
    void missingExactWeaponOrEmptySlotLeavesTheAttackAlone() {
        Arrays.fill(slots, Axe);
        assertEquals(-1, pick(0, EmptyHand, Sword));
        slots[1] = Sword;
        assertEquals(-1, pick(0, Mace, Sword));
        assertEquals(-1, pick(0, Off, EmptyHand));
        slots[8] = EmptyHand;
        assertEquals(8, pick(0, EmptyHand, Off));
    }
}
