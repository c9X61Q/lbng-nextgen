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

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class CrystalAura2DamagePrediction {
    private static final double CRYSTAL_DIAMETER = 12.0;
    private static final double DAMAGE_SCALE = 8.0;
    private static final double MAX_RAW_DAMAGE = DAMAGE_SCALE * CRYSTAL_DIAMETER + 1.0;

    private CrystalAura2DamagePrediction() {
    }

    static float conservativeEfficiency(Vec3 explosion, AABB... boxes) {
        float minimum = Float.POSITIVE_INFINITY;
        for (AABB box : boxes) {
            float efficiency = efficiency(explosion, box);
            if (efficiency <= 0.0f) return efficiency;
            minimum = Math.min(minimum, efficiency);
        }
        return minimum;
    }

    static float efficiency(Vec3 explosion, AABB box) {
        Vec3 centre = box.getCenter();
        double normalized = Math.sqrt(centre.distanceToSqr(explosion)) / CRYSTAL_DIAMETER;
        if (normalized > 1.0) return -1.0f;

        double density = 1.0;
        double impact = (1.0 - normalized) * density;
        double damage = (impact * impact + impact) / 2.0 * DAMAGE_SCALE * CRYSTAL_DIAMETER + 1.0;
        return (float) (damage / MAX_RAW_DAMAGE);
    }
}
