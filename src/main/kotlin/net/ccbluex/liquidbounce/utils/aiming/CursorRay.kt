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
package net.ccbluex.liquidbounce.utils.aiming

import net.minecraft.world.phys.Vec3
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

/** The world's up axis, which the camera's own right and up axes are built from. */
private val UP = Vec3(0.0, 1.0, 0.0)

/**
 * The direction a camera looks, from its yaw and pitch.
 *
 * Spelled out rather than taken from `Rotation.viewVector` for a practical reason: that accessor goes through
 * `Entity.calculateViewVector`, and touching `Entity` initialises the whole game class graph - which cannot happen in a
 * unit test. Keeping the trigonometry here is also what lets it be checked without a client, and the convention is
 * pinned by [CursorRayTest]: yaw 0 looks along +z, and a positive pitch looks *down*.
 */
internal fun lookVector(yRot: Float, xRot: Float): Vec3 {
    val yaw = Math.toRadians(yRot.toDouble())
    val pitch = Math.toRadians(xRot.toDouble())
    val horizontal = cos(pitch)
    return Vec3(
        horizontal * sin(-yaw),
        -sin(pitch),
        horizontal * cos(yaw),
    )
}

/**
 * The world direction a point on the screen looks along.
 *
 * A cursor sits in normalised device coordinates - `(-1, -1)` bottom-left, `(1, 1)` top-right, `(0, 0)` in the middle -
 * and the direction is that point pushed out through the camera's field of view and then turned by the camera's own
 * orientation.
 *
 * The orientation comes from [Rotation.viewVector] and two cross products rather than from a rotation matrix written
 * out by hand. That is not a style choice: this game's pitch is positive when the player looks *down*, the opposite of
 * a textbook rotation, and a hand-derived matrix that assumes the textbook sign sends the ray at the sky when the
 * player is looking at the ground. Building the basis from the game's own look vector cannot make that mistake.
 *
 * @param ndcX horizontal position, `-1` left edge, `1` right edge.
 * @param ndcY vertical position, `-1` bottom edge, `1` top edge.
 * @param aspect the viewport's width divided by its height, which is what makes the horizontal field round.
 * @param fovDegrees the vertical field of view.
 * @param yRot the camera's yaw, in the game's convention.
 * @param xRot the camera's pitch, in the game's convention - positive looking down.
 */
internal fun cursorRay(
    ndcX: Double,
    ndcY: Double,
    aspect: Double,
    fovDegrees: Double,
    yRot: Float,
    xRot: Float,
): Vec3 {
    val tanHalf = tan(Math.toRadians(fovDegrees / 2.0))
    val forward = lookVector(yRot, xRot)
    val right = forward.cross(UP).normalize()
    val up = right.cross(forward).normalize()
    return right.scale(ndcX * aspect * tanHalf)
        .add(up.scale(ndcY * tanHalf))
        .add(forward)
        .normalize()
}
