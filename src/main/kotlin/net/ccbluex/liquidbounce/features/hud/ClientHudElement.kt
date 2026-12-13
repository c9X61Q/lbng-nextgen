/*
 * This file is part of LiquidBounce (https://github.com/CCBlueX/LiquidBounce)
 *
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package net.ccbluex.liquidbounce.features.hud

import net.ccbluex.liquidbounce.features.module.modules.render.ModuleHud

internal enum class ClientHudElement(val label: String, val chinese: String) {
    ARRAY_LIST("ArrayList", "模块列表"),
    KEYBINDS("Keybinds", "按键"),
    NOTIFICATIONS("Notifications", "通知");

    val layout = HudElementLayout(label, showVisibility = false)
    private var measurement: Measurement? = null

    fun place(paint: HudPaint, default: HudBounds): HudBounds {
        measurement = Measurement(default, paint.screenWidth, paint.screenHeight, paint.userScale)
        return layout.position(default, paint.screenWidth, paint.screenHeight)
    }

    /** Use actual dimensions when rendered, and a one-row preview for an empty or disabled widget. */
    fun bounds(width: Float, height: Float): HudBounds {
        val scale = ModuleHud.scale * layout.scale
        val last = measurement?.takeIf { it.width == width && it.height == height && it.scale == scale }
        val default = last?.bounds ?: preview(width, height, scale)
        return layout.position(default, width, height)
    }

    private fun preview(width: Float, height: Float, scale: Float): HudBounds {
        fun px(value: Float) = originalHudPx(value, scale)
        return when (this) {
            ARRAY_LIST -> HudBounds(width - px(152f), px(16f), px(140f), px(25f))
            KEYBINDS -> HudBounds(px(16f), (height - px(64f)) / 2f, px(164f), px(64f))
            NOTIFICATIONS -> HudBounds(width - px(290f), height - px(94f), px(278f), px(52f))
        }
    }

    private data class Measurement(val bounds: HudBounds, val width: Float, val height: Float, val scale: Float)
}
