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

import net.ccbluex.fastutil.enumSetOf
import net.ccbluex.liquidbounce.utils.client.RangedValueProvider
import net.ccbluex.liquidbounce.utils.combat.TargetTracker
import net.ccbluex.liquidbounce.utils.combat.Targets

/**
 * The module's own target choice, as two switches: players and monsters.
 *
 * The project keeps target kinds in one global multi-select that has no page of its own, so a player who wants to
 * fight only players - or only mobs - has nowhere to say so, and a global set that lost `Players` makes the module look
 * broken while nothing on its page explains why. Two switches answer the only question a crystal aura is asked in
 * practice, and they sit where the module is.
 *
 * Both are on by default, which matches the global combat set for the enemies this module can fight.
 */
internal class CrystalAura2TargetTracker(rangeValue: RangedValueProvider) :
    TargetTracker(rangeValue = rangeValue) {

    internal val players = boolean("Players", true)

    internal val monsters = boolean("Monsters", true)

    /**
     * How recently an enemy may have been hit and still be picked, in ticks.
     *
     * The shared selector defaults to 10, which keeps an enemy out of the list for half a second every time anything
     * touches it - for the module whose whole job is hitting an enemy with crystals, that reads as the aura stalling.
     * Crystal placement and detonation have their own delays, so the tracker does not add another one.
     */
    override val hurtTime by int("HurtTime", 0, 0..10)

    override fun enemyConfiguration(): Set<Targets> {
        val selected = enumSetOf<Targets>()
        if (players.get()) selected += Targets.PLAYERS
        if (monsters.get()) {
            selected += Targets.HOSTILE
            selected += Targets.ANGERABLE
        }
        // Invisible enemies are a property, not a kind: an invisible player is still the player the switches named.
        selected += Targets.INVISIBLE
        return selected
    }

    internal fun enemyKindsForTest(): Set<Targets> = enemyConfiguration()

    internal fun selectTargetsForTest(targetPlayers: Boolean, targetMonsters: Boolean) {
        players.set(targetPlayers)
        monsters.set(targetMonsters)
    }
}
