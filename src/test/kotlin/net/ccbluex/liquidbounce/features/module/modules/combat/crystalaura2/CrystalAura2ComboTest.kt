/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * Copyright (c) 2015 - 2026 CCBlueX
 *
 * LiquidBounce is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * LiquidBounce is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with LiquidBounce. If not, see <https://www.gnu.org/licenses/>.
 */
package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2

import net.ccbluex.liquidbounce.test.MinecraftBootstrap
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.Vec3
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CrystalAura2ComboTest {

    @BeforeTest
    fun bootstrapMinecraft() {
        MinecraftBootstrap.ensureInitialized()
    }

    @Test
    fun `combo has a configurable 500 ms default budget`() {
        val budget = ModuleCrystalAura2.INSTANCE.Combo.containedValues.firstOrNull { it.name == "MaxDuration" }

        assertTrue(budget != null, "Combo.MaxDuration is missing")
        assertEquals("500", budget.get().toString())
        val configured = ModuleCrystalAura2.INSTANCE.Combo.containedValues
            .first { it.name == "MaxDuration" }
        assertEquals("500", configured.get().toString())
    }

    @Test
    fun `guard is on the direction from the anchor to the player`() {
        val anchor = BlockPos(2, -60, 0)
        val player = Vec3(0.5, -60.0, 0.5)

        assertEquals(Direction.WEST, CrystalAura2Spots.guardDirection(anchor, player))
    }

    @Test
    fun `diagonal guard uses the dominant horizontal direction`() {
        val anchor = BlockPos(2, -60, 0)

        assertEquals(Direction.NORTH, CrystalAura2Spots.guardDirection(anchor, Vec3(2.7, -60.0, -3.0)))
        assertEquals(Direction.EAST, CrystalAura2Spots.guardDirection(anchor, Vec3(6.0, -60.0, 0.8)))
    }
}
