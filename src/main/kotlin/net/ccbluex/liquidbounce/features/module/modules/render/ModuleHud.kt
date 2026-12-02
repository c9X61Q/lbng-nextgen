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

import net.ccbluex.liquidbounce.config.ConfigSystem
import net.ccbluex.liquidbounce.config.types.group.ValueGroup
import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.event.events.OverlayRenderEvent
import net.ccbluex.liquidbounce.event.handler
import net.ccbluex.liquidbounce.features.hud.HudArraylist
import net.ccbluex.liquidbounce.features.hud.HudKeybinds
import net.ccbluex.liquidbounce.features.hud.HudNotifications
import net.ccbluex.liquidbounce.features.hud.HudPaint
import net.ccbluex.liquidbounce.features.misc.SelfDestruct.isDestructed
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * HUD
 *
 * The client's in-game dashboard, drawn natively.
 *
 * The native HUD reproduces the original LiquidBounce components without a browser or a second settings system.
 *
 * Three elements:
 * - [HudArraylist] lists running modules in independent, right-aligned rows.
 * - [HudKeybinds] lists bound modules and their keys.
 * - [HudNotifications] surfaces client events in the original icon-and-text layout.
 */
object ModuleHud : ClientModule("HUD", ModuleCategories.RENDER, state = true, hide = true) {

    override val running: Boolean
        get() = enabled && !isDestructed

    override val baseKey: String
        get() = "${ConfigSystem.KEY_PREFIX}.module.hud"

    internal val arraylist by boolean("Arraylist", true)
    internal val keybinds by boolean("Keybinds", true)
    internal val notifications by boolean("Notifications", true)

    /** Multiplies every size; the layout is computed in GUI units, so this is the only scale knob needed. */
    internal val scale by float("Scale", 1f, 0.6f..1.6f, "x")

    internal val notificationSettings: NotificationSettings = tree(NotificationSettings())

    /**
     * `true` while anything of the HUD is on screen.
     *
     * The glass backdrop is captured for exactly these frames, so a client with the HUD off pays nothing for it.
     */
    val isVisible: Boolean
        get() = running && inGame && !mc.gui.hud.isHidden && (arraylist || keybinds || notifications)

    /** Settings of the notification queue, kept in a tree so the rest of the module stays flat. */
    class NotificationSettings : ValueGroup("Notifications") {
        val duration by int("Duration", 4200, 1500..12000, "ms")
        val maximum by int("Maximum", 3, 1..6)
    }

    private val renderHandler = handler<OverlayRenderEvent> { event ->
        render(event.context)
    }

    private val notificationHandler = handler<NotificationEvent> { event ->
        if (!running || !notifications) return@handler
        HudNotifications.push(event.title, event.message, event.severity)
    }

    private fun render(graphics: GuiGraphicsExtractor) {
        if (!isVisible) return
        val paint = HudPaint(graphics, scale)
        val now = System.currentTimeMillis()
        if (arraylist) HudArraylist.render(paint, now)
        if (keybinds) HudKeybinds.render(paint, now)
        if (notifications) HudNotifications.render(paint, now)
    }

}
