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
package net.ccbluex.liquidbounce.features.module.modules.world;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;

final class TellyMovementPrediction {
    private static final double FOOTING_DEPTH = 0.08;
    private static final double EPSILON = 1.0E-5;

    private TellyMovementPrediction() {
    }

    static boolean wouldFallAfterOneBlock(LocalPlayer player, Vec3 direction) {
        Level level = player.level();
        AABB body = player.getBoundingBox();
        Vec3 step = direction.normalize();
        Vec3 reachable = Entity.collideBoundingBox(player, step, body, level, List.of());
        if (reachable.horizontalDistanceSqr() < EPSILON) {
            return false;
        }

        // Sample the sweep as well as the end, since there can be support on the other side of a hole.
        for (int sample = 1; sample <= 4; sample++) {
            AABB destination = body.move(reachable.scale(sample / 4.0));
            AABB footing = new AABB(
                destination.minX + EPSILON, destination.minY - FOOTING_DEPTH, destination.minZ + EPSILON,
                destination.maxX - EPSILON, destination.minY, destination.maxZ - EPSILON
            );
            if (!level.getBlockCollisions(player, footing).iterator().hasNext()) {
                return true;
            }
        }
        return false;
    }
}
