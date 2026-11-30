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
package net.ccbluex.liquidbounce.features.module.modules.render

import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.HudKeystrokes
import net.ccbluex.liquidbounce.features.hud.HudPaint
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.mc

/**
 * Keystrokes
 *
 * Shows the movement keys on screen and sinks each one while it is held, so a recording of a session shows what the
 * player was doing at every moment without a second overlay.
 *
 * The cluster is drawn from the game's own key mappings, not from raw key codes: a player who rebound `W` to `Z` sees
 * `W` in the pane move with the key they actually press, and nothing here has to know about their layout.
 */
object ModuleKeystrokes : ClientModule("Keystrokes", ModuleCategories.RENDER) {

    /** Where the cluster sits by default, and how big it is, shared by the drawing and the position editor. */
    private const val CLUSTER_LEFT = 8f
    private const val CLUSTER_BOTTOM = 24f
    private const val CLUSTER_WIDTH = 72f
    private const val CLUSTER_HEIGHT = 88f

    /** Room to move the cluster anywhere on a screen at GUI scale 1. */
    private const val OFFSET_LIMIT = 4096f

    /** How far the cluster is pushed away from the bottom-left corner, in GUI units. */
    private val offsetXValue = float("OffsetX", 0f, -OFFSET_LIMIT..OFFSET_LIMIT).notAnOption()
    private val offsetYValue = float("OffsetY", 0f, -OFFSET_LIMIT..OFFSET_LIMIT).notAnOption()

    /** The wide bar under the cluster. Off leaves just the three movement keys. */
    private val spaceBar by boolean("Space", true)

    /** Sneak and sprint above the cluster. */
    private val modifiers by boolean("Modifiers", true)

    /**
     * The cluster's box on a screen of the given size, in GUI units.
     *
     * The cluster is drawn upward from its bottom edge, so the rectangle has to be built the same way: a box measured
     * downward from the anchor would sit below the keys that are actually drawn.
     */
    internal fun keyClusterRect(guiWidth: Float, guiHeight: Float): FloatArray {
        @Suppress("UNUSED_EXPRESSION") guiWidth
        val left = CLUSTER_LEFT + offsetXValue.get()
        val bottom = guiHeight - CLUSTER_BOTTOM + offsetYValue.get()
        return floatArrayOf(left, bottom - CLUSTER_HEIGHT, left + CLUSTER_WIDTH, bottom)
    }

    /** Puts the cluster's top-left corner at ([left], [top]). */
    internal fun moveKeyCluster(left: Float, top: Float, guiWidth: Float, guiHeight: Float) {
        val x = left.coerceIn(0f, (guiWidth - CLUSTER_WIDTH).coerceAtLeast(0f))
        val y = top.coerceIn(0f, (guiHeight - CLUSTER_HEIGHT).coerceAtLeast(0f))
        offsetXValue.set(x - CLUSTER_LEFT)
        offsetYValue.set(y + CLUSTER_HEIGHT - (guiHeight - CLUSTER_BOTTOM))
    }

    /** Sends the cluster back to the bottom-left corner. */
    internal fun resetKeyCluster() {
        offsetXValue.set(0f)
        offsetYValue.set(0f)
    }

    private val renderHandler = handler<OverlayRenderEvent> { event ->
        if (!running || !inGame || mc.gui.hud.isHidden) return@handler
        val paint = HudPaint(event.context, 1f)
        HudKeystrokes.render(
            paint,
            left = CLUSTER_LEFT + offsetXValue.get(),
            bottom = paint.screenHeight - CLUSTER_BOTTOM + offsetYValue.get(),
            showSpace = spaceBar,
            showModifiers = modifiers,
        )
    }
}
