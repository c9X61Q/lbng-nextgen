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
import net.ccbluex.liquidbounce.features.hud.ClientHudElement
import net.ccbluex.liquidbounce.features.hud.HudKeybinds
import net.ccbluex.liquidbounce.features.hud.HudNotifications
import net.ccbluex.liquidbounce.features.hud.HudPaint
import net.ccbluex.liquidbounce.features.hud.VanillaHudLayout
import net.ccbluex.liquidbounce.features.misc.SelfDestruct.isDestructed
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleCategories
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.utils.client.inGame
import net.ccbluex.liquidbounce.utils.client.mc
import net.minecraft.client.gui.GuiGraphicsExtractor

/**
 * HUD
 *
 * The client's in-game dashboard, drawn natively.
 *
 * [HudArraylist] lists running modules, [HudKeybinds] shows the keys bound to them, and
 * [HudNotifications] displays client events. All use the matte HUD palette.
 */
object ModuleHud : ClientModule("HUD", ModuleCategories.RENDER, state = true, hide = true) {

    override val running: Boolean
        get() = enabled && !isDestructed

    override val baseKey: String
        get() = "${ConfigSystem.KEY_PREFIX}.module.hud"

    private val arraylistValue = boolean("Arraylist", true)
    private val keybindsValue = boolean("Keybinds", true)
    private val notificationsValue = boolean("Notifications", true)
    internal val arraylist by arraylistValue
    internal val keybinds by keybindsValue
    internal val notifications by notificationsValue

    internal val scale by float("Scale", 0.7f, 0.6f..1.6f, "x")
    internal val panelOpacity by float("PanelOpacity", 1f, 0f..1f)
    internal val accent by color("AccentColor", Color4b(0xFFEFC282.toInt()))
    internal val arrayListSettings = tree(ArrayListSettings())
    internal val keybindSettings = tree(KeybindSettings())

    internal val notificationSettings: NotificationSettings = tree(NotificationSettings())

    init {
        val elements = tree(ValueGroup("ClientLayout"))
        ClientHudElement.entries.forEach { elements.tree(it.layout) }
        val vanilla = tree(ValueGroup("VanillaLayout"))
        VanillaHudLayout.Element.entries.forEach { vanilla.tree(it.layout) }
    }

    private fun visibility(element: ClientHudElement) = when (element) {
        ClientHudElement.ARRAY_LIST -> arraylistValue
        ClientHudElement.KEYBINDS -> keybindsValue
        ClientHudElement.NOTIFICATIONS -> notificationsValue
    }

    internal fun isDisplayed(element: ClientHudElement) = visibility(element).get()

    internal fun setDisplayed(element: ClientHudElement, displayed: Boolean) = visibility(element).set(displayed)

    /** Whether the native HUD has a visible component in the current game view. */
    val isVisible: Boolean
        get() = running && inGame && !mc.gui.hud.isHidden && (arraylist || keybinds || notifications)

    /** Settings of the notification queue, kept in a tree so the rest of the module stays flat. */
    class NotificationSettings : ValueGroup("Notifications") {
        val duration by int("Duration", 4200, 1500..12000, "ms")
        val maximum by int("Maximum", 3, 1..6)
        val spacing by int("Spacing", 7, 0..24, "px")
        val slide by boolean("SlideAnimation", true)
    }

    class ArrayListSettings : ValueGroup("ArrayListStyle") {
        val showTags by boolean("ShowTags", true)
        val showMarkers by boolean("ShowMarkers", true)
        val maximumRows by int("MaximumRows", 30, 1..60)
        val spacing by int("RowSpacing", 3, 0..16, "px")
    }

    class KeybindSettings : ValueGroup("KeybindsStyle") {
        val onlyActive by boolean("OnlyActive", false)
        val maximumRows by int("MaximumRows", 20, 1..40)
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
        val now = System.currentTimeMillis()
        if (arraylist) HudArraylist.render(HudPaint(graphics, scale * ClientHudElement.ARRAY_LIST.layout.scale), now)
        if (keybinds) HudKeybinds.render(HudPaint(graphics, scale * ClientHudElement.KEYBINDS.layout.scale), now)
        if (notifications) {
            val paint = HudPaint(graphics, scale * ClientHudElement.NOTIFICATIONS.layout.scale)
            HudNotifications.render(paint, now)
        }
    }

}
