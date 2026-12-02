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
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleUiTheme
import net.ccbluex.liquidbounce.integration.screen.nativeui.moduleDisplayName
import kotlin.math.exp

internal object HudArraylist {
    @JvmStatic
    var panelBottom: Float = 8f
        private set

    private val presence = HashMap<String, Float>()
    private var lastFrame = 0L

    fun render(paint: HudPaint, now: Long) {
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
        }.associateBy { it.name }
        val modulesByDisplayName = modules.values.associateBy { moduleDisplayName(it.name) }
        val rows = originalArrayListRows(
            modules.values.map { moduleDisplayName(it.name) to it.tag },
            right = paint.screenWidth,
            top = paint.px(16f),
            lineHeight = paint.lineHeight,
            scale = paint.userScale,
            measure = paint::width,
        )
        panelBottom = rows.lastOrNull()?.bottom ?: paint.px(16f)
        rows.forEach { row ->
            val module = modulesByDisplayName[row.name] ?: return@forEach
            val present = presence[module.name] ?: 0f
            val slide = (1f - present) * paint.px(50f)
            val left = row.left + slide
            val right = row.right + slide
            paint.arrayListSurface(left, row.top, right, row.bottom,
                OriginalHudPalette.panel.fade(present), SimpleUiTheme.accent.fade(present))
            val name = moduleDisplayName(module.name)
            val textY = row.top + paint.px(6.5f)
            paint.text(name, left + paint.px(12f), textY, SimpleUiTheme.text.fade(present))
            if (row.tag != null) {
                val tagX = left + paint.px(12f) + paint.width("$name ")
                paint.text(row.tag, tagX, textY, SimpleUiTheme.tag.fade(present))
            }
        }
    }

    private fun approach(current: Float, target: Float, delta: Float): Float {
        val speed = if (target > current) 16f else 12f
        return (current + (target - current) * (1f - exp(-speed * delta))).coerceIn(0f, 1f)
    }
}
