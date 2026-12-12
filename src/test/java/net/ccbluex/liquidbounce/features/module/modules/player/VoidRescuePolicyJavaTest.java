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
package net.ccbluex.liquidbounce.features.module.modules.player;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class VoidRescuePolicyJavaTest {
    @Test
    void blockRescueWinsOverPearlAndFreeze() {
        assertEquals(VoidRescueMethod.BLOCK, VoidRescuePolicy.selectVoidRescueMethod(
            true, true, true, true, true
        ));
    }

    @Test
    void pearlIsUsedOnlyWhenBlockRescueIsUnavailable() {
        assertEquals(VoidRescueMethod.PEARL, VoidRescuePolicy.selectVoidRescueMethod(
            false, true, true, true, true
        ));
    }

    @Test
    void freezeIsTheLastResort() {
        assertEquals(VoidRescueMethod.FREEZE, VoidRescuePolicy.selectVoidRescueMethod(
            false, false, true, true, true
        ));
        assertNull(VoidRescuePolicy.selectVoidRescueMethod(
            false, false, true, true, false
        ));
    }
}
