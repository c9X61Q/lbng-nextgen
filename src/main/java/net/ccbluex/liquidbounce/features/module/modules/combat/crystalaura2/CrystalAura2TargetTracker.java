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
package net.ccbluex.liquidbounce.features.module.modules.combat.crystalaura2;

import net.ccbluex.liquidbounce.config.types.Value;
import net.ccbluex.liquidbounce.utils.client.RangedValueProvider;
import net.ccbluex.liquidbounce.utils.combat.TargetPriority;
import net.ccbluex.liquidbounce.utils.combat.TargetTracker;
import net.ccbluex.liquidbounce.utils.combat.Targets;

import java.util.EnumSet;
import java.util.Set;

public final class CrystalAura2TargetTracker extends TargetTracker {
    public final Value<Boolean> players = bool("Players", true);
    public final Value<Boolean> monsters = bool("Monsters", true);

    public CrystalAura2TargetTracker(RangedValueProvider rangeValue) {
        super(TargetPriority.HEALTH, rangeValue);
    }

    @Override
    protected Set<Targets> enemyConfiguration() {
        EnumSet<Targets> selected = EnumSet.noneOf(Targets.class);
        if (players.get()) {
            selected.add(Targets.PLAYERS);
        }
        if (monsters.get()) {
            selected.add(Targets.HOSTILE);
            selected.add(Targets.ANGERABLE);
        }
        selected.add(Targets.INVISIBLE);
        return selected;
    }

    public Set<Targets> enemyKindsForTest() {
        return enemyConfiguration();
    }

    public void selectTargetsForTest(boolean targetPlayers, boolean targetMonsters) {
        players.set(targetPlayers);
        monsters.set(targetMonsters);
    }
}
