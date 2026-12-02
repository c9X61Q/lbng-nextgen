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
import net.ccbluex.liquidbounce.utils.client.FloatValueProvider
import net.ccbluex.liquidbounce.utils.combat.Targets
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * The two target switches have to produce exactly the target kinds they name.
 *
 * The selector asks `shouldBeAttacked` with this set, so a set that silently loses `PLAYERS` hides every player on a
 * server while the switch in the UI still looks on - the exact failure this test exists to prevent.
 */
class CrystalAura2TargetTest {

    @BeforeTest
    fun bootstrapMinecraft() {
        MinecraftBootstrap.ensureInitialized()
    }

    private fun tracker() = CrystalAura2TargetTracker(FloatValueProvider("Range", 8f, 3f..16f))

    @Test
    fun `target tracker exposes one hurt time setting`() {
        val tracker = tracker()

        assertEquals(1, tracker.inner.count { it.name == "HurtTime" })
    }

    @Test
    fun `both switches are on by default`() {
        val tracker = tracker()
        assertTrue(tracker.players.get(), "Players should be targetable by default")
        assertTrue(tracker.monsters.get(), "Monsters should be targetable by default")

        val kinds = tracker.enemyKindsForTest()
        assertTrue(Targets.PLAYERS in kinds)
        assertTrue(Targets.HOSTILE in kinds)
        assertTrue(Targets.ANGERABLE in kinds)
    }

    @Test
    fun `players switch controls players only`() {
        val tracker = tracker()
        tracker.selectTargetsForTest(targetPlayers = false, targetMonsters = true)

        val kinds = tracker.enemyKindsForTest()
        assertFalse(Targets.PLAYERS in kinds, "Turning Players off left players targetable")
        assertTrue(Targets.HOSTILE in kinds, "Turning Players off also removed monsters")
    }

    @Test
    fun `monsters switch controls monsters only`() {
        val tracker = tracker()
        tracker.selectTargetsForTest(targetPlayers = true, targetMonsters = false)

        val kinds = tracker.enemyKindsForTest()
        assertTrue(Targets.PLAYERS in kinds, "Turning Monsters off also removed players")
        assertFalse(Targets.HOSTILE in kinds, "Turning Monsters off left hostile mobs targetable")
        assertFalse(Targets.ANGERABLE in kinds, "Turning Monsters off left neutral mobs targetable")
    }

    @Test
    fun `both switches off leaves no enemy kind`() {
        val tracker = tracker()
        tracker.selectTargetsForTest(targetPlayers = false, targetMonsters = false)
        assertEquals(emptySet(), tracker.enemyKindsForTest() - Targets.INVISIBLE)
    }
}
