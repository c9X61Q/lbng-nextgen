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

@file:Suppress("FunctionName", "NOTHING_TO_INLINE")

package net.ccbluex.liquidbounce.additions

import net.minecraft.client.MouseHandler

interface MouseHandlerAddition {

    fun `liquidbounce$setPosition`(x: Double, y: Double)

    fun `liquidbounce$isMouseGrabbed`(): Boolean

    /**
     * Grabs the mouse without closing the open screen, so the world ClickGUI can keep turning the camera.
     */
    fun `liquidbounce$forceGrabMouse`()

    /** Feeds a synthetic press into the open screen through the stock click path. */
    fun `liquidbounce$simulateScreenPress`(x: Double, y: Double, button: Int)

    /** Feeds a synthetic drag with the given pixel delta into the open screen through the stock drag path. */
    fun `liquidbounce$simulateScreenDrag`(deltaX: Double, deltaY: Double)

    /** Feeds a synthetic release into the open screen through the stock click path. */
    fun `liquidbounce$simulateScreenRelease`()

}

inline fun MouseHandler.`liquidbounce$isMouseGrabbed`() =
    (this as MouseHandlerAddition).`liquidbounce$isMouseGrabbed`()

inline fun MouseHandler.`liquidbounce$forceGrabMouse`() =
    (this as MouseHandlerAddition).`liquidbounce$forceGrabMouse`()

inline fun MouseHandler.`liquidbounce$simulateScreenPress`(x: Double, y: Double, button: Int) =
    (this as MouseHandlerAddition).`liquidbounce$simulateScreenPress`(x, y, button)

inline fun MouseHandler.`liquidbounce$simulateScreenDrag`(deltaX: Double, deltaY: Double) =
    (this as MouseHandlerAddition).`liquidbounce$simulateScreenDrag`(deltaX, deltaY)

inline fun MouseHandler.`liquidbounce$simulateScreenRelease`() =
    (this as MouseHandlerAddition).`liquidbounce$simulateScreenRelease`()

inline fun MouseHandler.setPosition(x: Double = this.xpos(), y: Double = this.ypos()) =
    (this as MouseHandlerAddition).`liquidbounce$setPosition`(x, y)
