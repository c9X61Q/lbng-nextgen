/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.module.modules.combat;

import net.ccbluex.liquidbounce.config.types.list.Tagged;
import net.minecraft.world.entity.player.Inventory;

import java.util.function.IntFunction;

public final class QuickSwapRules {
    private QuickSwapRules() {}

    public enum Weapon implements Tagged {
        Off, Sword, Mace, Spear, EmptyHand, Axe;

        @Override
        public String getTag() {
            return name();
        }
    }

    /** Off as a source denotes a non-weapon. Only an unconfigured source inherits Any. */
    static int select(int selected, Weapon exact, Weapon fallback, IntFunction<Weapon> slots) {
        Weapon destination = exact == Weapon.Off ? fallback : exact;
        if (destination == Weapon.Off || destination == slots.apply(selected)) return -1;
        for (int slot = 0; slot < Inventory.SELECTION_SIZE; slot++) {
            if (slots.apply(slot) == destination) return slot;
        }
        return -1;
    }
}
