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
package net.ccbluex.liquidbounce.integration.screen.nativeui

import net.minecraft.world.phys.Vec3
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

internal data class WorldCardDragPose(val centre: Vec3, val yawDegrees: Float)

internal object WorldCardDrag {
    private val up = Vec3(0.0, 1.0, 0.0)

    fun solve(
        eye: Vec3,
        direction: Vec3,
        distance: Double,
        grabX: Float,
        grabY: Float,
        designWidth: Float,
        designHeight: Float,
        worldHeight: Float,
        fallbackYaw: Float,
    ): WorldCardDragPose {
        val ray = direction.normalize()
        val horizontal = Vec3(-ray.x, 0.0, -ray.z)
        val normal = if (horizontal.lengthSqr() > 1.0E-8) {
            horizontal.normalize()
        } else {
            val fallback = Math.toRadians(fallbackYaw.toDouble())
            Vec3(cos(fallback), 0.0, sin(fallback))
        }
        val right = up.cross(normal).normalize()
        val unit = worldHeight / designHeight
        val grabbedPoint = eye.add(ray.scale(distance))
        val centre = grabbedPoint
            .subtract(right.scale((grabX - designWidth / 2f) * unit.toDouble()))
            .subtract(0.0, (designHeight / 2f - grabY) * unit.toDouble(), 0.0)
        val yaw = Math.toDegrees(atan2(normal.z, normal.x)).toFloat()
        return WorldCardDragPose(centre, yaw)
    }
}

internal const val MIN_CARD_SCALE = 0.65f
internal const val MAX_CARD_SCALE = 1.6f

internal fun resizedCardScale(initialScale: Float, initialDistance: Double, currentDistance: Double): Float {
    if (initialDistance < 1.0E-4) return initialScale
    return (initialScale * currentDistance / initialDistance).toFloat()
        .coerceIn(MIN_CARD_SCALE, MAX_CARD_SCALE)
}
