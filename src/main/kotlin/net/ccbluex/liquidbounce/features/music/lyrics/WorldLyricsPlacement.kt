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
package net.ccbluex.liquidbounce.features.music.lyrics

import net.minecraft.world.phys.Vec3

object WorldLyricsPlacement {
    fun resolve(
        followPlayer: Boolean,
        eyePosition: Vec3,
        lookDirection: Vec3,
        fixedPosition: Vec3,
        distance: Double,
        verticalOffset: Double,
        sideSign: Float = 0f,
    ): Vec3 {
        if (!followPlayer) return fixedPosition
        val forward = lookDirection.normalize()
        val anchor = eyePosition.add(forward.scale(distance)).add(0.0, verticalOffset, 0.0)
        if (sideSign == 0f) return anchor

        // The lateral axis is the view's own right vector, flattened onto the ground plane: sliding along it keeps the
        // hologram at the requested distance from the player instead of pushing it further away when they look up.
        val right = Vec3(-forward.z, 0.0, forward.x).let { if (it.lengthSqr() < 1.0E-6) Vec3.ZERO else it.normalize() }
        return anchor.add(right.scale(distance * SIDE_FRACTION * sideSign))
    }

    /** How far off the view axis a side placement sits, as a fraction of the distance. */
    private const val SIDE_FRACTION = 0.55
}
