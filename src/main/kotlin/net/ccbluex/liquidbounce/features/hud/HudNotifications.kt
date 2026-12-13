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
package net.ccbluex.liquidbounce.features.hud

import net.ccbluex.liquidbounce.event.events.NotificationEvent
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.integration.screen.nativeui.Strings
import net.ccbluex.liquidbounce.integration.screen.nativeui.moduleDisplayName
import net.ccbluex.liquidbounce.integration.screen.nativeui.ui
import net.ccbluex.liquidbounce.render.engine.type.Color4b
import net.ccbluex.liquidbounce.features.hud.AmberHudPalette as Colors

internal object HudNotifications {
    private class Entry(
        val title: String,
        val message: String,
        val severity: NotificationEvent.Severity,
        val born: Long,
    )

    private val entries = ArrayDeque<Entry>()

    fun push(title: String, message: String, severity: NotificationEvent.Severity) {
        val settings = ModuleHud.notificationSettings
        val localizedTitle = when (severity) {
            NotificationEvent.Severity.ENABLED -> ui(Strings.ENABLED)
            NotificationEvent.Severity.DISABLED -> ui(Strings.DISABLED)
            else -> title
        }
        val localizedMessage = when (severity) {
            NotificationEvent.Severity.ENABLED, NotificationEvent.Severity.DISABLED -> moduleDisplayName(message)
            else -> message
        }
        if (severity == NotificationEvent.Severity.ENABLED || severity == NotificationEvent.Severity.DISABLED) {
            entries.removeIf { it.message == localizedMessage }
        }
        entries.addFirst(Entry(localizedTitle, localizedMessage, severity, System.currentTimeMillis()))
        while (entries.size > settings.maximum) entries.removeLast()
    }

    fun render(paint: HudPaint, now: Long) {
        val settings = ModuleHud.notificationSettings
        val lifetime = settings.duration.toLong()
        entries.removeIf { now - it.born > lifetime + SLIDE_MILLIS }
        val bottom = paint.screenHeight - paint.px(42f)
        val visible = entries.take(settings.maximum)
        val cardHeight = paint.px(HudMetrics.NOTIFICATION_HEIGHT)
        val gap = paint.px(settings.spacing.toFloat())
        val padding = paint.px(HudMetrics.NOTIFICATION_PADDING)
        val iconSize = paint.px(HudMetrics.NOTIFICATION_ICON)
        val inset = paint.px(12f)
        val width = minOf(paint.px(HudMetrics.NOTIFICATION_WIDTH), paint.screenWidth - 2f * inset)
        val count = visible.size.coerceAtLeast(1)
        val height = count * cardHeight + (count - 1) * gap
        val origin = ClientHudElement.NOTIFICATIONS.place(
            paint, HudBounds(paint.screenWidth - inset - width, bottom - height, width, height),
        )
        visible.forEachIndexed { index, entry ->
            val age = now - entry.born
            val progress = when {
                age < SLIDE_MILLIS -> age.toFloat() / SLIDE_MILLIS
                age > lifetime -> 1f - (age - lifetime).toFloat() / SLIDE_MILLIS
                else -> 1f
            }.coerceIn(0f, 1f)
            val present = progress * progress * (3f - 2f * progress)
            if (present <= 0.01f) return@forEachIndexed
            val top = origin.top + index * (cardHeight + gap)
            if (top < 0f) return@forEachIndexed
            val right = origin.right + if (settings.slide) (1f - present) * paint.px(24f) else 0f
            val left = right - width
            paint.panel(left, top, right, top + cardHeight, paint.px(8f),
                Colors.PANEL.fade(present * ModuleHud.panelOpacity), Colors.BORDER.fade(present * ModuleHud.panelOpacity))
            val colors = severityColors(entry.severity)
            val iconX = left + padding
            val iconY = top + (cardHeight - iconSize) / 2f
            paint.panel(iconX, iconY, iconX + iconSize, iconY + iconSize, paint.px(6f), colors.fill.fade(present))
            drawIcon(paint, entry.severity, iconX, iconY, colors.ink.fade(present))
            val textX = iconX + iconSize + padding
            val available = right - textX - padding
            paint.text(paint.fit(entry.title, available), textX, top + paint.px(8f), Colors.TEXT.fade(present))
            paint.text(paint.fit(entry.message, available, MESSAGE_SCALE), textX, top + paint.px(29f),
                Colors.MUTED_TEXT.fade(present), MESSAGE_SCALE)
        }
    }

    private fun drawIcon(paint: HudPaint, severity: NotificationEvent.Severity, x: Float, y: Float, ink: Color4b) {
        val icon = when (severity) {
            NotificationEvent.Severity.SUCCESS -> Icon("notification-success", 17f, 12f)
            NotificationEvent.Severity.ERROR -> Icon("notification-error", 14f, 12f)
            NotificationEvent.Severity.INFO -> Icon("notification-info", 7f, 17f)
            NotificationEvent.Severity.ENABLED, NotificationEvent.Severity.DISABLED ->
                Icon("notification-toggle", 18f, 10f)
        }
        val size = HudMetrics.NOTIFICATION_ICON
        paint.artwork(icon.name, x + paint.px(size - icon.width) / 2f,
            y + paint.px(size - icon.height) / 2f, paint.px(icon.width), paint.px(icon.height), ink)
        if (severity == NotificationEvent.Severity.ENABLED || severity == NotificationEvent.Severity.DISABLED) {
            val fraction = if (severity == NotificationEvent.Severity.ENABLED) 0.62f else 0.38f
            val centreX = x + paint.px(size) * fraction
            paint.dot(centreX, y + paint.px(size) / 2f, paint.px(4.5f), ink)
        }
    }

    private data class Icon(val name: String, val width: Float, val height: Float)

    private data class SeverityColors(val ink: Color4b, val fill: Color4b)

    private fun severityColors(severity: NotificationEvent.Severity): SeverityColors = when (severity) {
        NotificationEvent.Severity.SUCCESS, NotificationEvent.Severity.ENABLED ->
            SeverityColors(Colors.GREEN, Colors.GREEN_CHIP)
        NotificationEvent.Severity.ERROR, NotificationEvent.Severity.DISABLED ->
            SeverityColors(Colors.CORAL, Colors.CORAL_CHIP)
        NotificationEvent.Severity.INFO -> SeverityColors(ModuleHud.accent, Colors.AMBER_CHIP)
    }

    private const val SLIDE_MILLIS = 160L
    private const val MESSAGE_SCALE = 12f / 14f
}
