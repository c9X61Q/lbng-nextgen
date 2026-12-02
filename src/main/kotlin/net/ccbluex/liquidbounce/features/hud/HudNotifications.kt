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
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleUiTheme
import net.ccbluex.liquidbounce.integration.screen.nativeui.Strings
import net.ccbluex.liquidbounce.integration.screen.nativeui.moduleDisplayName
import net.ccbluex.liquidbounce.integration.screen.nativeui.ui
import net.ccbluex.liquidbounce.render.drawRoundedRect
import net.ccbluex.liquidbounce.render.engine.type.Color4b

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
        if (entries.isEmpty()) return
        val settings = ModuleHud.notificationSettings
        val lifetime = settings.duration.toLong()
        entries.removeIf { now - it.born > lifetime + SLIDE_MILLIS }
        val bottom = paint.screenHeight - paint.px(42f)
        val visible = entries.take(settings.maximum)
        val cardHeight = paint.px(OriginalHudMetrics.NOTIFICATION_HEIGHT)
        val gap = paint.px(10f)
        val firstTop = bottom - visible.size * cardHeight - (visible.size - 1) * gap
        visible.forEachIndexed { index, entry ->
            val age = now - entry.born
            val present = when {
                age < SLIDE_MILLIS -> age.toFloat() / SLIDE_MILLIS
                age > lifetime -> 1f - (age - lifetime).toFloat() / SLIDE_MILLIS
                else -> 1f
            }.coerceIn(0f, 1f)
            if (present <= 0.01f) return@forEachIndexed
            val top = firstTop + index * (cardHeight + gap)
            if (top < 0f) return@forEachIndexed
            val right = paint.screenWidth - paint.px(6f) + (1f - present) * paint.px(30f)
            val left = right - paint.px(OriginalHudMetrics.NOTIFICATION_OUTER_WIDTH)
            paint.panel(left, top, right, top + cardHeight, radius = paint.px(5f),
                tint = OriginalHudPalette.panel.fade(present))
            val iconColor = severityColor(entry.severity).fade(present)
            paint.graphics.drawRoundedRect(left + paint.px(10f), top + paint.px(10f),
                left + paint.px(50f), top + paint.px(50f), paint.px(4f), iconColor)
            drawIcon(paint, entry.severity, left + paint.px(10f), top + paint.px(10f), present)
            paint.text(paint.fit(entry.title, paint.px(250f)), left + paint.px(60f), top + paint.px(10f),
                SimpleUiTheme.text.fade(present))
            paint.text(paint.fit(entry.message, paint.px(250f), MESSAGE_SCALE), left + paint.px(60f),
                top + paint.px(33f), SimpleUiTheme.secondary.fade(present), MESSAGE_SCALE)
        }
    }

    private fun drawIcon(paint: HudPaint, severity: NotificationEvent.Severity, x: Float, y: Float, alpha: Float) {
        val ink = SimpleUiTheme.text.fade(alpha)
        val icon = when (severity) {
            NotificationEvent.Severity.SUCCESS -> Icon("notification-success", 17f, 12f)
            NotificationEvent.Severity.ERROR -> Icon("notification-error", 14f, 12f)
            NotificationEvent.Severity.INFO -> Icon("notification-info", 7f, 17f)
            NotificationEvent.Severity.ENABLED, NotificationEvent.Severity.DISABLED ->
                Icon("notification-toggle", 18f, 10f)
        }
        paint.artwork(icon.name, x + paint.px(40f - icon.width) / 2f,
            y + paint.px(40f - icon.height) / 2f, paint.px(icon.width), paint.px(icon.height), ink)
        if (severity == NotificationEvent.Severity.ENABLED || severity == NotificationEvent.Severity.DISABLED) {
            val fraction = if (severity == NotificationEvent.Severity.ENABLED) 0.62f else 0.38f
            val centreX = x + paint.px(40f) * fraction
            paint.graphics.drawRoundedRect(centreX - paint.px(5f), y + paint.px(15f),
                centreX + paint.px(5f), y + paint.px(25f), paint.px(5f), ink)
        }
    }

    private data class Icon(val name: String, val width: Float, val height: Float)

    private fun severityColor(severity: NotificationEvent.Severity): Color4b = when (severity) {
        NotificationEvent.Severity.SUCCESS, NotificationEvent.Severity.ENABLED -> SimpleUiTheme.success
        NotificationEvent.Severity.ERROR, NotificationEvent.Severity.DISABLED -> SimpleUiTheme.error
        NotificationEvent.Severity.INFO -> SimpleUiTheme.accent
    }

    private const val SLIDE_MILLIS = 160L
    private const val MESSAGE_SCALE = 12f / 14f
}
