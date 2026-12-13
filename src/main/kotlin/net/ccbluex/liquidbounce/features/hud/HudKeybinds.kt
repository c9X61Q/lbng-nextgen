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

import com.mojang.blaze3d.platform.InputConstants
import net.ccbluex.liquidbounce.features.module.ClientModule
import net.ccbluex.liquidbounce.features.module.ModuleManager
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguage
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguageChoice
import net.ccbluex.liquidbounce.integration.screen.nativeui.moduleDisplayName
import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud
import net.ccbluex.liquidbounce.features.hud.AmberHudPalette as Colors

internal object HudKeybinds {
    @JvmStatic
    var collapsed: Boolean = false
        private set

    @JvmStatic
    var lastHeight: Float = 0f
        private set

    fun render(paint: HudPaint, @Suppress("UNUSED_PARAMETER") now: Long) {
        val settings = ModuleHud.keybindSettings
        val capacity = ((paint.screenHeight - paint.px(42f)) / paint.px(22f)).toInt().coerceAtLeast(1)
        val rows = ModuleManager.asSequence().filter {
            !it.hidden && it.bind.boundKey != InputConstants.UNKNOWN && (!settings.onlyActive || it.running)
        }.take(minOf(capacity, settings.maximumRows))
            .map { module ->
                val key = module.bind.boundKey.displayName.string
                val label = when {
                    key.equals("Right Shift", ignoreCase = true) -> "R Shift"
                    key.equals("Left Shift", ignoreCase = true) -> "L Shift"
                    else -> key
                }
                Row(module, moduleDisplayName(module.name), module.bind.modifiers.map { it.platformRenderName } + label)
            }.toList()
        collapsed = false
        val height = originalKeybindHeight(rows.size, paint.userScale)
        val widest = rows.maxOfOrNull { row ->
            paint.width(row.name) + capsTextWidth(paint, row.keys, KEY_SCALE) +
                capsPadding(paint, row.keys.size) + paint.px(44f)
        } ?: 0f
        val width = maxOf(paint.px(164f), widest).coerceAtMost(paint.px(218f))
        val origin = ClientHudElement.KEYBINDS.place(
            paint, HudBounds(paint.px(16f), (paint.screenHeight - height) / 2f, width, height),
        )
        val left = origin.left
        val top = origin.top
        val right = left + width
        lastHeight = height
        val headerHeight = paint.px(30f)
        paint.panel(left, top, right, top + height, paint.px(9f), Colors.PANEL.fade(ModuleHud.panelOpacity),
            Colors.BORDER.fade(ModuleHud.panelOpacity))
        paint.panel(left + paint.px(9f), top + paint.px(6f), left + paint.px(28f), top + paint.px(24f),
            paint.px(4f), Colors.CHIP)
        paint.artwork("keybinds", left + paint.px(12f), top + paint.px(8f), paint.px(13f), paint.px(13f),
            Colors.MUTED_TEXT)
        paint.text(if (UILanguage.current == UILanguageChoice.CHINESE) "按键" else "Keybinds",
            left + paint.px(35f), top + paint.px(7.5f), Colors.TEXT)
        paint.divider(left + paint.px(9f), right - paint.px(9f), top + headerHeight)

        var y = top + headerHeight + paint.px(7.5f)
        if (rows.isEmpty()) {
            paint.text(if (UILanguage.current == UILanguageChoice.CHINESE) "无按键绑定" else "No key bindings",
                left + paint.px(10f), y, Colors.MUTED_TEXT)
            return
        }
        rows.forEach { row ->
            val active = row.module.running
            val padding = capsPadding(paint, row.keys.size)
            val textWidth = capsTextWidth(paint, row.keys, 1f)
            val keyScale = minOf(KEY_SCALE, (width * 0.67f - padding).coerceAtLeast(1f) / textWidth.coerceAtLeast(1f))
            val capsWidth = padding + textWidth * keyScale
            val availableName = width - capsWidth - paint.px(42f)
            paint.dot(left + paint.px(12f), y + paint.px(7f), paint.px(1.8f),
                if (active) ModuleHud.accent else Colors.STATE_OFF)
            paint.text(paint.fit(row.name, availableName), left + paint.px(20f), y,
                if (active) Colors.TEXT else Colors.MUTED_TEXT)
            drawKeycaps(paint, row.keys, right - paint.px(10f), y, keyScale, active)
            y += paint.px(22f)
        }
    }

    private fun drawKeycaps(
        paint: HudPaint,
        keys: List<String>,
        right: Float,
        y: Float,
        scale: Float,
        active: Boolean,
    ) {
        var edge = right
        keys.asReversed().forEach { key ->
            val left = edge - paint.width(key, scale) - paint.px(CAP_PADDING)
            paint.panel(left, y - paint.px(2f), edge, y + paint.px(16f), paint.px(4f),
                if (active) Colors.AMBER_CHIP else Colors.CHIP,
                if (active) Colors.AMBER_BORDER else Colors.BORDER)
            paint.textCentred(key, (left + edge) / 2f, y + paint.px(1f),
                if (active) ModuleHud.accent else Colors.MUTED_TEXT, scale)
            edge = left - paint.px(CAP_GAP)
        }
    }

    private fun capsTextWidth(paint: HudPaint, keys: List<String>, scale: Float): Float =
        keys.sumOf { paint.width(it, scale).toDouble() }.toFloat()

    private fun capsPadding(paint: HudPaint, count: Int): Float =
        paint.px(CAP_PADDING * count + CAP_GAP * (count - 1))

    private class Row(val module: ClientModule, val name: String, val keys: List<String>)

    private const val KEY_SCALE = 11f / 14f
    private const val CAP_PADDING = 10f
    private const val CAP_GAP = 4f
}
