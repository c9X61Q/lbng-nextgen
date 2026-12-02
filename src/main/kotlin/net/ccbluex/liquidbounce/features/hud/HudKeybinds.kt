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
import net.ccbluex.liquidbounce.integration.screen.nativeui.SimpleUiTheme
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguage
import net.ccbluex.liquidbounce.integration.screen.nativeui.UILanguageChoice
import net.ccbluex.liquidbounce.integration.screen.nativeui.moduleDisplayName
import net.ccbluex.liquidbounce.render.drawRoundedRect

internal object HudKeybinds {
    @JvmStatic
    var collapsed: Boolean = false
        private set

    @JvmStatic
    var lastHeight: Float = 0f
        private set

    fun render(paint: HudPaint, @Suppress("UNUSED_PARAMETER") now: Long) {
        val rows = ModuleManager.filter { !it.hidden && it.bind.boundKey != InputConstants.UNKNOWN }
            .map { module ->
                val modifiers = module.bind.modifiers.joinToString("+") { it.platformRenderName }
                val key = buildString {
                    if (modifiers.isNotEmpty()) append(modifiers).append('+')
                    append(module.bind.boundKey.displayName.string.uppercase())
                }
                Row(module, moduleDisplayName(module.name), "[$key]")
            }
        collapsed = false
        val height = originalKeybindHeight(rows.size, paint.userScale)
        val widest = rows.maxOfOrNull { row ->
            paint.width(row.name) + paint.width(row.key, KEY_SCALE) + paint.px(32f)
        } ?: 0f
        val width = maxOf(paint.px(150f), widest).coerceAtMost(paint.px(200f))
        val left = paint.px(16f)
        val top = (paint.screenHeight - height) / 2f
        val right = left + width
        lastHeight = height
        val headerHeight = paint.px(30f)
        paint.panel(left, top, right, top + height, radius = paint.px(5f), tint = OriginalHudPalette.panel)
        paint.graphics.drawRoundedRect(left, top + headerHeight, right, top + height, paint.px(5f),
            OriginalHudPalette.secondaryPanel)
        paint.graphics.drawRoundedRect(left, top + headerHeight, right, top + height - paint.px(5f), 0f,
            OriginalHudPalette.secondaryPanel)
        paint.text(if (UILanguage.current == UILanguageChoice.CHINESE) "按键" else "Binds",
            left + paint.px(10f), top + paint.px(6.5f), SimpleUiTheme.text)
        paint.artwork("keybinds", right - paint.px(26f), top + paint.px(7f), paint.px(16f), paint.px(16f))

        var y = top + headerHeight + paint.px(7.5f)
        if (rows.isEmpty()) {
            paint.text(if (UILanguage.current == UILanguageChoice.CHINESE) "无按键绑定" else "No key bindings",
                left + paint.px(10f), y, SimpleUiTheme.muted)
            return
        }
        rows.forEach { row ->
            val active = row.module.running
            val key = paint.fit(row.key, paint.px(136f), KEY_SCALE)
            val availableName = width - paint.width(key, KEY_SCALE) - paint.px(32f)
            paint.text(paint.fit(row.name, availableName), left + paint.px(10f), y,
                if (active) SimpleUiTheme.success else SimpleUiTheme.text)
            paint.textRight(key, right - paint.px(10f), y + paint.px(3f),
                if (active) SimpleUiTheme.accent else SimpleUiTheme.muted, KEY_SCALE)
            y += paint.px(22f)
        }
    }

    private class Row(val module: ClientModule, val name: String, val key: String)

    private const val KEY_SCALE = 11f / 14f
}
