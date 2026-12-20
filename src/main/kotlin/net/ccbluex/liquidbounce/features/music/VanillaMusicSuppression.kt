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
package net.ccbluex.liquidbounce.features.music

/** Keeps the vanilla music channel silent while the client's own music player is enabled. */
object VanillaMusicSuppression {
    @Volatile
    private var suppressed = false

    @JvmStatic
    fun isSuppressed(): Boolean = suppressed

    @JvmStatic
    fun setSuppressed(value: Boolean) {
        suppressed = value
    }
}
