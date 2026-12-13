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

import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.features.module.modules.player.ModuleAutoGapple
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.integration.screen.nativeui.moduleDisplayName
import net.ccbluex.liquidbounce.render.drawQuad
import kotlin.math.exp
import net.ccbluex.liquidbounce.features.hud.AmberHudPalette as Colors

internal object HudArraylist {
    @JvmStatic
    var panelBottom: Float = 8f
        private set

    private val presence = HashMap<String, Float>()
    private var lastFrame = 0L

    fun render(paint: HudPaint, now: Long) {
        val settings = ModuleHud.arrayListSettings
        val delta = if (lastFrame == 0L) 0f else ((now - lastFrame) / 1000f).coerceIn(0f, 0.1f)
        lastFrame = now
        val running = ModuleManager.filter { it.enabled && it.running && !it.hidden }
        val activeNames = running.mapTo(HashSet()) { it.name }
        presence.keys.toList().forEach { name ->
            val target = if (name in activeNames) 1f else 0f
            presence[name] = approach(presence[name] ?: 0f, target, delta)
        }
        running.forEach { module -> if (!presence.containsKey(module.name)) presence[module.name] = 0f }
        presence.entries.removeIf { (name, value) -> value <= 0.01f && name !in activeNames }

        val modules = ModuleManager.filter { module ->
            !module.hidden && (module.name in activeNames || (presence[module.name] ?: 0f) > 0.01f)
        }.map {
            ArrayListItem(it.name, moduleDisplayName(it.name), it.tag?.takeIf { tag ->
                settings.showTags && tag.isNotBlank()
            })
        }
        val inset = paint.px(12f)
        val defaultTop = paint.px(16f)
        val defaultRight = paint.screenWidth - inset
        val rows = originalArrayListRows(
            modules,
            right = defaultRight,
            top = defaultTop,
            lineHeight = paint.lineHeight,
            scale = paint.userScale,
            maximumWidth = minOf(paint.px(210f), paint.screenWidth - inset * 2f),
            rowSpacing = settings.spacing.toFloat(),
        ) { item ->
            paint.width(item.label) + (item.tag?.let { paint.px(6f) + paint.width(it, TAG_SCALE) } ?: 0f)
        }.take(settings.maximumRows).takeWhile { it.bottom - defaultTop <= paint.screenHeight }
        val width = rows.firstOrNull()?.width ?: paint.px(140f)
        val height = rows.lastOrNull()?.let { it.bottom - defaultTop } ?: paint.px(25f)
        val origin = ClientHudElement.ARRAY_LIST.place(paint, HudBounds(defaultRight - width, defaultTop, width, height))
        val dx = origin.right - defaultRight
        val dy = origin.top - defaultTop
        panelBottom = if (rows.isEmpty()) origin.top else origin.bottom
        val autoGapple = ModuleAutoGapple.INSTANCE
        val appleProgress = autoGapple.eatingProgress()
        rows.forEach { original ->
            val row = original.copy(
                left = original.left + dx, right = original.right + dx,
                top = original.top + dy, bottom = original.bottom + dy,
            )
            val present = presence[row.item.moduleName] ?: 0f
            if (present <= 0.01f || row.top >= paint.screenHeight) return@forEach
            val slide = (1f - present) * paint.px(24f)
            val left = row.left + slide
            val right = row.right + slide
            paint.panel(left, row.top, right, row.bottom, paint.px(6f),
                Colors.PANEL.fade(present * ModuleHud.panelOpacity), Colors.BORDER.fade(present * ModuleHud.panelOpacity))
            if (settings.showMarkers) {
                paint.dot(left + paint.px(10f), (row.top + row.bottom) / 2f, paint.px(2f),
                    ModuleHud.accent.fade(present))
            }
            if (row.item.moduleName == autoGapple.name && appleProgress >= 0f) {
                drawAppleProgress(paint, left, row.width, row.bottom, appleProgress, present)
            }
            val textY = row.top + paint.px(5f)
            val tag = row.item.tag?.let { paint.fit(it, row.width * 0.33f, TAG_SCALE) }
            val tagWidth = tag?.let { paint.px(6f) + paint.width(it, TAG_SCALE) } ?: 0f
            val name = paint.fit(row.item.label, row.width - paint.px(30f) - tagWidth)
            paint.text(name, left + paint.px(19f), textY, Colors.TEXT.fade(present))
            if (tag != null) {
                paint.textRight(tag, right - paint.px(11f), textY + paint.px(2f),
                    Colors.MUTED_TEXT.fade(present), TAG_SCALE)
            }
        }
    }

    private fun drawAppleProgress(
        paint: HudPaint,
        left: Float,
        width: Float,
        bottom: Float,
        progress: Float,
        opacity: Float,
    ) {
        val barLeft = left + paint.px(10f)
        val barWidth = width - paint.px(20f)
        if (barWidth <= 0f) return
        val barBottom = bottom - paint.px(2f)
        val barTop = barBottom - paint.px(2f).coerceAtLeast(1f)
        paint.graphics.drawQuad(barLeft, barTop, barLeft + barWidth, barBottom, Colors.AMBER_CHIP.fade(opacity))
        if (progress > 0f) {
            paint.graphics.drawQuad(barLeft, barTop, barLeft + barWidth * progress, barBottom,
                ModuleHud.accent.fade(opacity))
        }
    }

    private fun approach(current: Float, target: Float, delta: Float): Float {
        val speed = if (target > current) 16f else 12f
        return (current + (target - current) * (1f - exp(-speed * delta))).coerceIn(0f, 1f)
    }

    private const val TAG_SCALE = 0.82f
}
