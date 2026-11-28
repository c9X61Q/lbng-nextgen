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
import kotlin.test.Test
import kotlin.test.assertEquals

class WorldLyricsPlacementTest {

    @Test
    fun `follow mode places lyrics in front of the player eyes`() {
        val position = WorldLyricsPlacement.resolve(
            followPlayer = true,
            eyePosition = Vec3(10.0, 65.0, -4.0),
            lookDirection = Vec3(0.0, 0.0, -1.0),
            fixedPosition = Vec3.ZERO,
            distance = 6.0,
            verticalOffset = 0.5,
        )

        assertEquals(Vec3(10.0, 65.5, -10.0), position)
    }

    @Test
    fun `fixed mode never moves the world anchor with the camera`() {
        val fixed = Vec3(120.5, 72.0, -30.5)
        val position = WorldLyricsPlacement.resolve(
            followPlayer = false,
            eyePosition = Vec3.ZERO,
            lookDirection = Vec3.X_AXIS,
            fixedPosition = fixed,
            distance = 6.0,
            verticalOffset = 2.0,
        )

        assertEquals(fixed, position)
    }
}
